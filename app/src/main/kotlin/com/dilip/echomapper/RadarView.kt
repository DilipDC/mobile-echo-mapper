package com.dilip.echomapper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class RadarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    companion object {
        private const val SECTOR_COUNT = 16
    }

    private var scanPoints: List<ScanPoint> = emptyList()
    private var attempts = IntArray(SECTOR_COUNT)
    private var hits = IntArray(SECTOR_COUNT)
    private var headingDegrees = 0f

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(56, 76, 88)
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(160, 180, 190)
        textSize = 11f * resources.displayMetrics.scaledDensity
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 158, 76)
        style = Paint.Style.FILL
    }
    private val hitSectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(48, 68, 210, 158)
        style = Paint.Style.FILL
    }
    private val triedSectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(25, 140, 165, 180)
        style = Paint.Style.FILL
    }
    private val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(80, 220, 174)
        strokeWidth = 3f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(80, 220, 174)
        style = Paint.Style.FILL
    }
    private val circle = RectF()

    fun setScanData(
        points: List<ScanPoint>,
        attemptsBySector: IntArray,
        hitsBySector: IntArray,
        heading: Float
    ) {
        scanPoints = points.toList()
        attempts = attemptsBySector.copyOf()
        hits = hitsBySector.copyOf()
        headingDegrees = heading
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) * 0.39f
        if (radius <= 0f) return

        circle.set(cx - radius, cy - radius, cx + radius, cy + radius)

        for (sector in 0 until SECTOR_COUNT) {
            val paint = when {
                hits.getOrElse(sector) { 0 } > 0 -> hitSectorPaint
                attempts.getOrElse(sector) { 0 } > 0 -> triedSectorPaint
                else -> null
            }
            if (paint != null) {
                val start = sector * 360f / SECTOR_COUNT - 90f
                val path = Path().apply {
                    moveTo(cx, cy)
                    arcTo(circle, start, 360f / SECTOR_COUNT, false)
                    close()
                }
                canvas.drawPath(path, paint)
            }
        }

        for (ring in 1..5) {
            val ringRadius = radius * ring / 5f
            canvas.drawCircle(cx, cy, ringRadius, gridPaint)
            canvas.drawText(
                ring.toString() + " m",
                cx + 5f,
                cy - ringRadius + textPaint.textSize,
                textPaint
            )
        }

        for (bearing in 0 until SECTOR_COUNT) {
            val radians = Math.toRadians((bearing * 360.0 / SECTOR_COUNT) - 90.0)
            val x = (cx + cos(radians) * radius).toFloat()
            val y = (cy + sin(radians) * radius).toFloat()
            canvas.drawLine(cx, cy, x, y, gridPaint)
        }

        canvas.drawText("N", cx - textPaint.textSize / 2f, cy - radius - dp(7), textPaint)
        canvas.drawText("E", cx + radius + dp(5), cy + textPaint.textSize / 3f, textPaint)
        canvas.drawText("S", cx - textPaint.textSize / 2f, cy + radius + textPaint.textSize + dp(4), textPaint)
        canvas.drawText("W", cx - radius - dp(15), cy + textPaint.textSize / 3f, textPaint)

        scanPoints.forEach { point ->
            val fraction = (point.distanceMeters / EchoProcessor.MAX_RANGE_METERS).coerceIn(0f, 1f)
            val radians = Math.toRadians(point.angleDegrees.toDouble() - 90.0)
            val x = cx + cos(radians).toFloat() * radius * fraction
            val y = cy + sin(radians).toFloat() * radius * fraction
            pointPaint.alpha = (125 + 130 * point.confidence).toInt().coerceIn(125, 255)
            canvas.drawCircle(x, y, dp(4).toFloat(), pointPaint)
        }

        val headingRadians = Math.toRadians(headingDegrees.toDouble() - 90.0)
        val tipX = cx + cos(headingRadians).toFloat() * radius * 0.84f
        val tipY = cy + sin(headingRadians).toFloat() * radius * 0.84f
        canvas.drawLine(cx, cy, tipX, tipY, headingPaint)
        val arrowSide = dp(9).toFloat()
        val left = Math.toRadians(headingDegrees.toDouble() - 90.0 + 150.0)
        val right = Math.toRadians(headingDegrees.toDouble() - 90.0 - 150.0)
        val arrow = Path().apply {
            moveTo(tipX, tipY)
            lineTo(tipX + cos(left).toFloat() * arrowSide, tipY + sin(left).toFloat() * arrowSide)
            lineTo(tipX + cos(right).toFloat() * arrowSide, tipY + sin(right).toFloat() * arrowSide)
            close()
        }
        canvas.drawPath(arrow, centerPaint)
        canvas.drawCircle(cx, cy, dp(5).toFloat(), centerPaint)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
