package com.dilip.echomapper

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

object EchoProcessor {
    private const val SPEED_OF_SOUND_METERS_PER_SECOND = 343.0f
    const val MAX_RANGE_METERS = 5.0f
    private const val MIN_RANGE_METERS = 0.25f

    fun createChirp(sampleRate: Int, durationMillis: Int = 90): ShortArray {
        val count = sampleRate * durationMillis / 1000
        val startFrequency = 5_000.0
        val endFrequency = 15_000.0
        val durationSeconds = count.toDouble() / sampleRate.toDouble()
        val slope = (endFrequency - startFrequency) / durationSeconds
        val fadeSamples = max(1, sampleRate / 400)

        return ShortArray(count) { index ->
            val time = index.toDouble() / sampleRate.toDouble()
            val phase = 2.0 * PI * (startFrequency * time + 0.5 * slope * time * time)
            val fadeIn = (index.toDouble() / fadeSamples).coerceIn(0.0, 1.0)
            val fadeOut = ((count - 1 - index).toDouble() / fadeSamples).coerceIn(0.0, 1.0)
            val envelope = minOf(fadeIn, fadeOut)
            val sample = sin(phase) * envelope * cos(0.0) * 0.58
            (sample * Short.MAX_VALUE).toInt().toShort()
        }
    }

    fun findEcho(
        recording: ShortArray,
        chirp: ShortArray,
        sampleRate: Int
    ): Pair<Float, Float>? {
        if (recording.size <= chirp.size || chirp.isEmpty()) return null

        val reference = FloatArray(chirp.size) { chirp[it].toFloat() / Short.MAX_VALUE }
        val referenceEnergy = reference.sumOf { (it * it).toDouble() }.toFloat()
        if (referenceEnergy <= 0f) return null

        val baselineCount = minOf(recording.size, sampleRate / 40)
        var baseline = 0.0
        for (i in 0 until baselineCount) baseline += recording[i].toDouble()
        baseline /= max(1, baselineCount).toDouble()

        val minLag = (2.0 * MIN_RANGE_METERS / SPEED_OF_SOUND_METERS_PER_SECOND * sampleRate).toInt()
        val maxLag = minOf(
            recording.size - chirp.size,
            (2.0 * MAX_RANGE_METERS / SPEED_OF_SOUND_METERS_PER_SECOND * sampleRate).toInt()
        )

        var bestLag = -1
        var bestScore = 0.0f

        for (lag in minLag..maxLag) {
            var dot = 0.0
            var frameEnergy = 0.0
            for (i in reference.indices) {
                val value = (recording[lag + i].toDouble() - baseline) / Short.MAX_VALUE
                val refValue = reference[i].toDouble()
                dot += value * refValue
                frameEnergy += value * value
            }
            if (frameEnergy <= 1.0e-10) continue
            val score = (abs(dot) / sqrt(referenceEnergy.toDouble() * frameEnergy)).toFloat()
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }

        if (bestLag < 0 || bestScore < 0.10f) return null
        val distance = bestLag.toFloat() * SPEED_OF_SOUND_METERS_PER_SECOND /
            (2.0f * sampleRate.toFloat())
        return distance to bestScore.coerceIn(0f, 1f)
    }
}
