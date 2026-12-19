package com.dilip.echomapper

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.OutputStreamWriter
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : Activity(), SensorEventListener {
    companion object {
        private const val REQUEST_MICROPHONE = 501
        private const val REQUEST_SAVE_CSV = 502
    }

    private lateinit var sensorManager: SensorManager
    private var rotationSensor: Sensor? = null
    @Volatile private var currentAzimuth = 0f
    private var scanStartAzimuth = 0f
    @Volatile private var isScanning = false
    private var scanThread: Thread? = null
    private val scanPoints = mutableListOf<ScanPoint>()
    private val audioEngine = AudioEchoEngine()

    private lateinit var statusText: TextView
    private lateinit var resultText: TextView
    private lateinit var countText: TextView
    private lateinit var radarView: RadarView
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var exportButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(16, 24, 32)
        window.navigationBarColor = Color.rgb(16, 24, 32)
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        buildScreen()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(16, 24, 32))
            isFillViewport = true
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
        }
        scroll.addView(content)
        setContentView(scroll)

        val title = TextView(this).apply {
            text = "MOBILE ECHO MAPPER"
            textSize = 22f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        content.addView(title)

        val subtitle = TextView(this).apply {
            text = "Experimental phone-based acoustic scanning"
            textSize = 13f
            setTextColor(Color.rgb(165, 184, 195))
            setPadding(0, dp(5), 0, dp(12))
        }
        content.addView(subtitle)

        statusText = TextView(this).apply {
            text = "Ready. Microphone permission is required."
            textSize = 14f
            setTextColor(Color.rgb(255, 190, 120))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.rgb(29, 43, 53))
        }
        content.addView(statusText, matchWidthWrap())

        radarView = RadarView(this).apply {
            setBackgroundColor(Color.rgb(19, 30, 39))
            contentDescription = "Top-down radar plot showing detected echo points up to five metres"
        }
        content.addView(radarView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(300)
        ).apply { topMargin = dp(12); bottomMargin = dp(12) })

        resultText = TextView(this).apply {
            text = "No echo measurement yet"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        content.addView(resultText, matchWidthWrap())

        countText = TextView(this).apply {
            text = "Detected points: 0"
            textSize = 13f
            setTextColor(Color.rgb(165, 184, 195))
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }
        content.addView(countText, matchWidthWrap())

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        startButton = Button(this).apply {
            text = "Start 360° scan"
            setOnClickListener { requestAndStart() }
        }
        stopButton = Button(this).apply {
            text = "Stop"
            isEnabled = false
            setOnClickListener { stopScanning("Scan stopped.") }
        }
        controls.addView(startButton, LinearLayout.LayoutParams(0, dp(54), 1f))
        controls.addView(stopButton, LinearLayout.LayoutParams(0, dp(54), 1f))
        content.addView(controls, matchWidthWrap())

        exportButton = Button(this).apply {
            text = "Export CSV"
            isEnabled = false
            setOnClickListener { beginCsvExport() }
        }
        content.addView(exportButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(50)
        ).apply { topMargin = dp(4) })

        val help = TextView(this).apply {
            text = "HOW TO SCAN\nGrant microphone permission, press Start, then rotate slowly in place through one full turn. Keep the speaker and microphone unobstructed. Use a quiet room and a large, hard, flat surface. Results are experimental estimates, not a 3D model or a safety sensor."
            textSize = 13f
            setTextColor(Color.rgb(165, 184, 195))
            setPadding(0, dp(16), 0, 0)
        }
        content.addView(help, matchWidthWrap())
    }

    private fun requestAndStart() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
        } else {
            startScanning()
        }
    }

    private fun startScanning() {
        if (isScanning) return
        scanStartAzimuth = currentAzimuth
        isScanning = true
        startButton.isEnabled = false
        stopButton.isEnabled = true
        statusText.text = "Scanning. Rotate the phone slowly through 360°."
        scanThread = Thread {
            try {
                while (isScanning && !Thread.currentThread().isInterrupted) {
                    val measurement = audioEngine.measure()
                    val relativeAngle = ((currentAzimuth - scanStartAzimuth + 360f) % 360f)
                    val point = measurement.distanceMeters?.let {
                        ScanPoint(relativeAngle, it, measurement.confidence, System.currentTimeMillis())
                    }
                    if (point != null) {
                        synchronized(scanPoints) {
                            scanPoints.add(point)
                        }
                        runOnUiThread {
                            resultText.text = String.format(
                                Locale.US,
                                "Latest echo: %.2f m  |  confidence %.0f%%",
                                point.distanceMeters,
                                point.confidence * 100f
                            )
                            refreshPlot()
                        }
                    } else {
                        runOnUiThread {
                            resultText.text = "No reliable echo detected. Try a closer, flat surface."
                        }
                    }
                    Thread.sleep(200)
                }
            } catch (_: InterruptedException) {
                // Normal when the user stops a scan.
            } catch (error: Exception) {
                runOnUiThread {
                    statusText.text = "Audio error: " + (error.message ?: "unknown error")
                }
            } finally {
                isScanning = false
                runOnUiThread {
                    startButton.isEnabled = true
                    stopButton.isEnabled = false
                    exportButton.isEnabled = synchronized(scanPoints) { scanPoints.isNotEmpty() }
                    if (statusText.text.startsWith("Scanning")) {
                        statusText.text = "Ready. Rotate slowly for better heading coverage."
                    }
                }
            }
        }.apply {
            name = "EchoScanThread"
            start()
        }
    }

    private fun stopScanning(message: String) {
        isScanning = false
        scanThread?.interrupt()
        startButton.isEnabled = true
        stopButton.isEnabled = false
        statusText.text = message
        exportButton.isEnabled = synchronized(scanPoints) { scanPoints.isNotEmpty() }
    }

    private fun refreshPlot() {
        val snapshot = synchronized(scanPoints) { scanPoints.toList() }
        radarView.setPoints(snapshot)
        countText.text = "Detected points: " + snapshot.size
        exportButton.isEnabled = snapshot.isNotEmpty()
    }

    private fun beginCsvExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/csv"
            putExtra(Intent.EXTRA_TITLE, "mobile_echo_scan.csv")
        }
        startActivityForResult(intent, REQUEST_SAVE_CSV)
    }

    @Deprecated("Uses the platform activity-result callback for compatibility with the minimum SDK.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SAVE_CSV && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                val points = synchronized(scanPoints) { scanPoints.toList() }
                contentResolver.openOutputStream(uri)?.use { output ->
                    OutputStreamWriter(output).use { writer ->
                        writer.write("angle_degrees,distance_meters,confidence,timestamp_millis\n")
                        points.forEach { point ->
                            writer.write(
                                String.format(
                                    Locale.US,
                                    "%.2f,%.3f,%.4f,%d\n",
                                    point.angleDegrees,
                                    point.distanceMeters,
                                    point.confidence,
                                    point.timestampMillis
                                )
                            )
                        }
                    }
                }
                statusText.text = "CSV export completed."
            } catch (error: Exception) {
                statusText.text = "CSV export failed: " + (error.message ?: "unknown error")
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MICROPHONE) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startScanning()
            } else {
                statusText.text = "Microphone permission denied. Scanning cannot start."
            }
        }
    }

    override fun onResume() {
        super.onResume()
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        stopScanning("Scan paused.")
        sensorManager.unregisterListener(this)
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ROTATION_VECTOR) return
        val rotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientation)
        currentAzimuth = (Math.toDegrees(orientation[0].toDouble()).toFloat() + 360f) % 360f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun matchWidthWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
