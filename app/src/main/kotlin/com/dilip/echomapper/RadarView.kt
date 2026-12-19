package com.dilip.echomapper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class RadarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var scanPoints: List<ScanPoint> = emptyList()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(55, 75, 87)
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(160, 180, 190)
        textSize = 11f * resources.displayMetrics.scaledDensity
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 138, 50)
        style = Paint.Style.FILL
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(80, 210, 170)
        style = Paint.Style.FILL
    }

    fun setPoints(points: List<ScanPoint>) {
        scanPoints = points.toList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) * 0.40f
        if (radius <= 0f) return

        for (ring in 1..5) {
            val ringRadius = radius * ring / 5f
            canvas.drawCircle(cx, cy, ringRadius, gridPaint)
            canvas.drawText(ring.toString() + " m", cx + 5f, cy - ringRadius + textPaint.textSize, textPaint)
        }
        for (bearing in 0..7) {
            val radians = Math.toRadians((bearing * 45).toDouble())
            val x = (cx + sin(radians) * radius).toFloat()
            val y = (cy - cos(radians) * radius).toFloat()
            canvas.drawLine(cx, cy, x, y, gridPaint)
        }

        canvas.drawCircle(cx, cy, 6f * resources.displayMetrics.density, centerPaint)
        val density = resources.displayMetrics.density
        scanPoints.forEach { point ->
            val fraction = (point.distanceMeters / EchoProcessor.MAX_RANGE_METERS).coerceIn(0f, 1f)
            val radians = Math.toRadians(point.angleDegrees.toDouble())
            val x = cx + sin(radians).toFloat() * radius * fraction
            val y = cy - cos(radians).toFloat() * radius * fraction
            pointPaint.alpha = (150 + 105 * point.confidence).toInt().coerceIn(150, 255)
            canvas.drawCircle(x, y, 4f * density, pointPaint)
        }
    }
}
