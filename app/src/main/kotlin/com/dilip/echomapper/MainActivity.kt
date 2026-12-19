package com.dilip.echomapper

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.OutputStreamWriter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.roundToInt

class MainActivity : Activity(), SensorEventListener {
    companion object {
        private const val REQUEST_MICROPHONE = 501
        private const val REQUEST_SAVE_CSV = 502
        private const val SECTOR_COUNT = 16
    }

    private lateinit var sensorManager: SensorManager
    private var rotationSensor: Sensor? = null
    private var accelerometer: Sensor? = null
    private var magnetometer: Sensor? = null
    private val gravityValues = FloatArray(3)
    private val magneticValues = FloatArray(3)
    private var hasGravity = false
    private var hasMagnetic = false

    @Volatile private var currentHeading = 0f
    @Volatile private var hasOrientation = false
    @Volatile private var phoneHeldCorrectly = false
    @Volatile private var relativeHeading = 0f
    @Volatile private var scanRunning = false

    private var scanStartHeading = 0f
    private var lastHeading = Float.NaN
    private var lastSensorUiUpdate = 0L
    private var turnDirection = "TURN CLOCKWISE  →"
    private var scanThread: Thread? = null

    private val scanLock = Any()
    private val scanPoints = mutableListOf<ScanPoint>()
    private val attempts = IntArray(SECTOR_COUNT)
    private val hits = IntArray(SECTOR_COUNT)
    private val audioEngine by lazy { AudioEchoEngine(this) }

    private lateinit var statusText: TextView
    private lateinit var headingText: TextView
    private lateinit var holdText: TextView
    private lateinit var turnText: TextView
    private lateinit var gridText: TextView
    private lateinit var latestText: TextView
    private lateinit var diagnosticsText: TextView
    private lateinit var radarView: RadarView
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var clearButton: Button
    private lateinit var exportButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(12, 19, 27)
        window.navigationBarColor = Color.rgb(12, 19, 27)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        buildScreen()
        updateRadar()
        updateMotionUi()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(12, 19, 27))
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(24))
        }
        scroll.addView(root)
        setContentView(scroll)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val title = TextView(this).apply {
            text = "ECHO MAPPER"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        val subtitle = TextView(this).apply {
            text = "Acoustic scan • 360° direction grid"
            textSize = 13f
            setTextColor(Color.rgb(143, 164, 180))
            setPadding(0, dp(4), 0, dp(12))
        }
        header.addView(title)
        header.addView(subtitle)
        root.addView(header)

        val motionCard = newCard()
        addSectionLabel(motionCard, "PHONE POSITION")
        headingText = makeText("Heading: waiting for sensors", 19f, Color.WHITE, true)
        holdText = makeText("Hold phone upright, screen facing outward.", 14f, Color.rgb(255, 190, 115), false)
        turnText = makeText("TURN CLOCKWISE  →", 14f, Color.rgb(85, 224, 178), true)
        motionCard.addView(headingText)
        motionCard.addView(holdText, wrapParams().apply { topMargin = dp(7) })
        motionCard.addView(turnText, wrapParams().apply { topMargin = dp(7) })
        root.addView(motionCard, cardParams())

        val radarCard = newCard()
        val radarHeader = makeText("SURROUNDING AREA", 13f, Color.rgb(143, 164, 180), true)
        radarCard.addView(radarHeader)
        radarView = RadarView(this).apply {
            setBackgroundColor(Color.rgb(16, 28, 38))
            contentDescription = "360 degree echo grid with detected reflection points and phone heading arrow"
        }
        radarCard.addView(radarView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(290)
        ).apply { topMargin = dp(10) })
        gridText = makeText("GRID COVERAGE  0 / 16 sectors   •   0 points", 13f, Color.rgb(176, 193, 205), true)
        radarCard.addView(gridText, wrapParams().apply { topMargin = dp(10) })
        root.addView(radarCard, cardParams())

        val measurementCard = newCard()
        addSectionLabel(measurementCard, "LATEST MEASUREMENT")
        latestText = makeText("No reflection measured yet", 18f, Color.WHITE, true)
        diagnosticsText = makeText(
            "For best results, face a large, flat wall from 0.5–2 m away.",
            13f,
            Color.rgb(158, 178, 191),
            false
        )
        statusText = makeText("READY  •  Grant microphone permission to scan", 13f, Color.rgb(255, 190, 115), true)
        measurementCard.addView(latestText)
        measurementCard.addView(diagnosticsText, wrapParams().apply { topMargin = dp(7) })
        measurementCard.addView(statusText, wrapParams().apply { topMargin = dp(9) })
        root.addView(measurementCard, cardParams())

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        startButton = makeButton("START SCAN", Color.rgb(255, 139, 62)) { requestAndStart() }
        stopButton = makeButton("STOP", Color.rgb(54, 75, 89)) { stopScanning("SCAN STOPPED") }
        controls.addView(startButton, LinearLayout.LayoutParams(0, dp(54), 1f).apply { rightMargin = dp(5) })
        controls.addView(stopButton, LinearLayout.LayoutParams(0, dp(54), 1f).apply { leftMargin = dp(5) })
        root.addView(controls, wrapParams().apply { topMargin = dp(12) })

        val secondary = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        clearButton = makeButton("CLEAR GRID", Color.rgb(38, 53, 65)) { clearScan() }
        exportButton = makeButton("EXPORT CSV", Color.rgb(38, 53, 65)) { beginCsvExport() }
        exportButton.isEnabled = false
        secondary.addView(clearButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(5) })
        secondary.addView(exportButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(5) })
        root.addView(secondary, wrapParams().apply { topMargin = dp(8) })

        val howTo = newCard()
        addSectionLabel(howTo, "HOW TO HOLD AND SCAN")
        val instruction = makeText(
            "1  Hold the phone upright in portrait position.\n" +
                "2  Keep the top edge pointing up and the screen facing the area you want to measure.\n" +
                "3  Keep the phone at chest height with the speaker and microphone uncovered.\n" +
                "4  Press START, then turn your body slowly clockwise through one full circle.\n" +
                "5  The 16 grid sectors fill as each direction is measured. Orange dots are echo estimates.",
            13f,
            Color.rgb(176, 193, 205),
            false
        )
        howTo.addView(instruction)
        root.addView(howTo, cardParams())

        val limitation = makeText(
            "EXPERIMENTAL: phone sensors track orientation, not your walking position. Phone speakers and microphones are not calibrated sonar; some rooms and phones may produce no usable reflections. This is not a complete 3D scanner or a safety sensor.",
            11f,
            Color.rgb(117, 139, 154),
            false
        )
        limitation.setPadding(dp(3), dp(12), dp(3), 0)
        root.addView(limitation)
    }

    private fun requestAndStart() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
            return
        }
        startScanning()
    }

    private fun startScanning() {
        if (scanRunning) return
        if (hasOrientation && !phoneHeldCorrectly) {
            statusText.text = "ADJUST PHONE  •  Hold it upright with the screen facing outward."
            holdText.setTextColor(Color.rgb(255, 174, 96))
            return
        }

        clearScanData()
        scanStartHeading = currentHeading
        relativeHeading = 0f
        scanRunning = true
        startButton.isEnabled = false
        stopButton.isEnabled = true
        statusText.text = "SCANNING  •  Turn clockwise slowly →"
        diagnosticsText.text = if (hasOrientation) {
            "Follow the heading arrow. Sweep one full circle without changing the phone height."
        } else {
            "Compass sensor unavailable. Points cannot be placed reliably around the direction grid."
        }
        updateRadar()

        scanThread = Thread {
            try {
                while (scanRunning && !Thread.currentThread().isInterrupted) {
                    val measurement = audioEngine.measure()
                    val angle = if (hasOrientation) wrap360(currentHeading - scanStartHeading) else 0f
                    relativeHeading = angle
                    val sector = (floor(angle / (360f / SECTOR_COUNT)).toInt()).coerceIn(0, SECTOR_COUNT - 1)
                    val point = measurement.distanceMeters?.let {
                        ScanPoint(
                            angle,
                            it,
                            measurement.confidence,
                            System.currentTimeMillis(),
                            measurement.inputLevelDb
                        )
                    }

                    synchronized(scanLock) {
                        attempts[sector] += 1
                        if (point != null) {
                            scanPoints.add(point)
                            hits[sector] += 1
                        }
                    }

                    runOnUiThread {
                        if (point != null) {
                            latestText.text = String.format(
                                Locale.US,
                                "%.2f m   •   %.0f%% match",
                                point.distanceMeters,
                                point.confidence * 100f
                            )
                            diagnosticsText.text = String.format(
                                Locale.US,
                                "Mic %.0f dBFS  •  chirp %.2f  •  reflection %.2f",
                                measurement.inputLevelDb,
                                measurement.directStrength,
                                measurement.echoStrength
                            )
                        } else {
                            latestText.text = String.format(
                                Locale.US,
                                "NO CLEAR REFLECTION   •   MIC %.0f dBFS",
                                measurement.inputLevelDb
                            )
                            diagnosticsText.text = measurement.diagnostic
                        }
                        updateRadar()
                    }

                    Thread.sleep(120)
                }
            } catch (_: InterruptedException) {
                // Normal when stopping the scan.
            } catch (error: Exception) {
                runOnUiThread {
                    statusText.text = "AUDIO ERROR  •  " + (error.message ?: "Unknown audio problem")
                    diagnosticsText.text = "Check microphone permission and phone audio output."
                }
            } finally {
                scanRunning = false
                runOnUiThread {
                    startButton.isEnabled = true
                    stopButton.isEnabled = false
                    if (statusText.text.startsWith("SCANNING")) {
                        statusText.text = "SCAN COMPLETE  •  Review the 16 direction sectors."
                    }
                    updateRadar()
                }
            }
        }.apply {
            name = "EchoMapperScan"
            start()
        }
    }

    private fun stopScanning(message: String) {
        scanRunning = false
        scanThread?.interrupt()
        if (::startButton.isInitialized) startButton.isEnabled = true
        if (::stopButton.isInitialized) stopButton.isEnabled = false
        if (::statusText.isInitialized) statusText.text = message
    }

    private fun clearScan() {
        if (scanRunning) {
            statusText.text = "STOP THE SCAN BEFORE CLEARING THE GRID."
            return
        }
        clearScanData()
        latestText.text = "No reflection measured yet"
        diagnosticsText.text = "For best results, face a large, flat wall from 0.5–2 m away."
        statusText.text = "GRID CLEARED  •  Ready for a new scan"
        updateRadar()
    }

    private fun clearScanData() {
        synchronized(scanLock) {
            scanPoints.clear()
            attempts.fill(0)
            hits.fill(0)
        }
    }

    private fun updateRadar() {
        if (!::radarView.isInitialized) return
        val points: List<ScanPoint>
        val attemptCopy: IntArray
        val hitCopy: IntArray
        synchronized(scanLock) {
            points = scanPoints.toList()
            attemptCopy = attempts.copyOf()
            hitCopy = hits.copyOf()
        }
        radarView.setScanData(points, attemptCopy, hitCopy, relativeHeading)
        val covered = attemptCopy.count { it > 0 }
        gridText.text = "GRID COVERAGE  " + covered + " / " + SECTOR_COUNT +
            " sectors   •   " + points.size + " echo points"
        exportButton.isEnabled = points.isNotEmpty()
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
                val points = synchronized(scanLock) { scanPoints.toList() }
                contentResolver.openOutputStream(uri)?.use { output ->
                    OutputStreamWriter(output).use { writer ->
                        writer.write("angle_degrees,distance_meters,confidence,mic_level_dbfs,timestamp_millis\n")
                        points.forEach { point ->
                            writer.write(
                                String.format(
                                    Locale.US,
                                    "%.2f,%.3f,%.4f,%.1f,%d\n",
                                    point.angleDegrees,
                                    point.distanceMeters,
                                    point.confidence,
                                    point.inputLevelDb,
                                    point.timestampMillis
                                )
                            )
                        }
                    }
                }
                statusText.text = "CSV EXPORT COMPLETE"
            } catch (error: Exception) {
                statusText.text = "CSV EXPORT FAILED  •  " + (error.message ?: "Unknown error")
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
                statusText.text = "MICROPHONE PERMISSION DENIED"
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
        } else {
            accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
            magnetometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        }
    }

    override fun onPause() {
        stopScanning("SCAN PAUSED")
        sensorManager.unregisterListener(this)
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                val matrix = FloatArray(9)
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                updateDeviceOrientation(matrix)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, gravityValues, 0, 3)
                hasGravity = true
                updateFromFallbackSensors()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magneticValues, 0, 3)
                hasMagnetic = true
                updateFromFallbackSensors()
            }
        }
    }

    private fun updateFromFallbackSensors() {
        if (!hasGravity || !hasMagnetic) return
        val matrix = FloatArray(9)
        if (SensorManager.getRotationMatrix(matrix, null, gravityValues, magneticValues)) {
            updateDeviceOrientation(matrix)
        }
    }

    private fun updateDeviceOrientation(matrix: FloatArray) {
        val east = matrix[2]
        val north = matrix[5]
        if (abs(east) + abs(north) > 0.15f) {
            currentHeading = wrap360(Math.toDegrees(atan2(east.toDouble(), north.toDouble())).toFloat())
            hasOrientation = true
        }

        val screenNormalVertical = abs(matrix[8])
        val topEdgeVertical = matrix[7]
        phoneHeldCorrectly = screenNormalVertical < 0.40f && topEdgeVertical > 0.60f

        val now = SystemClock.elapsedRealtime()
        if (now - lastSensorUiUpdate < 120L) return
        lastSensorUiUpdate = now

        if (!lastHeading.isNaN()) {
            val difference = wrapSigned(currentHeading - lastHeading)
            if (difference > 0.7f) turnDirection = "CLOCKWISE  →"
            if (difference < -0.7f) turnDirection = "←  COUNTER-CLOCKWISE"
        }
        lastHeading = currentHeading

        if (::headingText.isInitialized) {
            runOnUiThread { updateMotionUi() }
        }
    }

    private fun updateMotionUi() {
        if (!::headingText.isInitialized) return
        if (!hasOrientation) {
            headingText.text = "HEADING  •  SENSOR UNAVAILABLE"
            holdText.text = "This phone has no usable rotation sensor. Direction mapping may not work."
            turnText.text = "ROTATION GRID UNAVAILABLE"
            return
        }

        val direction = headingName(currentHeading)
        headingText.text = String.format(
            Locale.US,
            "AIM  %03.0f°  %s",
            currentHeading,
            direction
        )
        holdText.text = if (phoneHeldCorrectly) {
            "HOLD OK  •  Screen outward, top edge up"
        } else if (abs(lastHeading - currentHeading) < 0.1f) {
            "ADJUST  •  Keep phone upright and top edge pointing up"
        } else {
            "ADJUST  •  Face the screen outward; keep it vertical"
        }
        holdText.setTextColor(
            if (phoneHeldCorrectly) Color.rgb(80, 220, 174) else Color.rgb(255, 180, 104)
        )
        turnText.text = if (scanRunning) turnDirection else "TURN CLOCKWISE  →"
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun headingName(degrees: Float): String {
        val labels = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val index = ((degrees + 22.5f) / 45f).toInt() % labels.size
        return labels[index]
    }

    private fun wrap360(value: Float): Float = ((value % 360f) + 360f) % 360f

    private fun wrapSigned(value: Float): Float {
        var result = wrap360(value)
        if (result > 180f) result -= 360f
        return result
    }

    private fun newCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = GradientDrawable().apply {
            setColor(Color.rgb(23, 36, 47))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.rgb(38, 55, 68))
        }
    }

    private fun addSectionLabel(parent: LinearLayout, label: String) {
        parent.addView(makeText(label, 12f, Color.rgb(143, 164, 180), true))
    }

    private fun makeText(value: String, size: Float, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(dp(3).toFloat(), 1f)
        }

    private fun makeButton(label: String, color: Int, action: () -> Unit) =
        Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (color == Color.rgb(255, 139, 62)) Color.rgb(22, 27, 31) else Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(color)
            setOnClickListener { action() }
        }

    private fun cardParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(10) }

    private fun wrapParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
