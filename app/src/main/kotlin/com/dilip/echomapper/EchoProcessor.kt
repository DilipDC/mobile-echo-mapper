package com.dilip.echomapper

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

object EchoProcessor {
    private const val SPEED_OF_SOUND = 343.0f
    const val MAX_RANGE_METERS = 5.0f
    private const val MIN_RANGE_METERS = 0.25f
    private const val DIRECT_SEARCH_MILLIS = 180

    private data class Peak(val lag: Int, val score: Float)

    fun createChirp(sampleRate: Int, durationMillis: Int = 65): ShortArray {
        val count = sampleRate * durationMillis / 1000
        val startFrequency = 3_200.0
        val endFrequency = 9_200.0
        val durationSeconds = count.toDouble() / sampleRate.toDouble()
        val slope = (endFrequency - startFrequency) / durationSeconds
        val denominator = max(1, count - 1)

        return ShortArray(count) { index ->
            val time = index.toDouble() / sampleRate.toDouble()
            val phase = 2.0 * PI * (startFrequency * time + 0.5 * slope * time * time)
            val window = 0.5 - 0.5 * cos(2.0 * PI * index / denominator)
            (sin(phase) * window * 0.62 * Short.MAX_VALUE).toInt().toShort()
        }
    }

    fun analyze(recording: ShortArray, chirp: ShortArray, sampleRate: Int): EchoMeasurement {
        val inputLevel = calculateInputLevelDb(recording)
        if (recording.size <= chirp.size || chirp.isEmpty()) {
            return emptyResult(sampleRate, inputLevel, "Recording was too short.")
        }

        val reference = FloatArray(chirp.size) { chirp[it].toFloat() / Short.MAX_VALUE }
        var referenceMean = 0.0
        for (value in reference) referenceMean += value
        referenceMean /= reference.size.toDouble()

        var referenceEnergy = 0.0
        for (i in reference.indices) {
            reference[i] = (reference[i] - referenceMean).toFloat()
            referenceEnergy += reference[i] * reference[i]
        }
        if (referenceEnergy <= 1.0e-8) {
            return emptyResult(sampleRate, inputLevel, "Chirp reference is invalid.")
        }

        val maxDirectLag = minOf(
            recording.size - reference.size,
            sampleRate * DIRECT_SEARCH_MILLIS / 1000
        )
        val direct = findBestPeak(recording, reference, referenceEnergy.toFloat(), 0, maxDirectLag, sampleRate)
            ?: return emptyResult(sampleRate, inputLevel, "No clear chirp reached the microphone. Check volume and keep the microphone unobstructed.")

        if (direct.score < 0.045f) {
            return EchoMeasurement(
                null, 0f, sampleRate, inputLevel, direct.score, 0f,
                "Microphone signal is too weak. Raise media volume and check that the speaker and microphone are not covered."
            )
        }

        val minDelay = (2.0f * MIN_RANGE_METERS / SPEED_OF_SOUND * sampleRate).toInt()
        val maxDelay = (2.0f * MAX_RANGE_METERS / SPEED_OF_SOUND * sampleRate).toInt()
        val echoStart = direct.lag + minDelay
        val echoEnd = minOf(recording.size - reference.size, direct.lag + maxDelay)

        val echo = if (echoStart <= echoEnd) {
            findBestPeak(recording, reference, referenceEnergy.toFloat(), echoStart, echoEnd, sampleRate)
        } else {
            null
        }

        val minimumEchoScore = max(0.055f, direct.score * 0.035f)
        if (echo == null || echo.score < minimumEchoScore) {
            return EchoMeasurement(
                null, 0f, sampleRate, inputLevel, direct.score, echo?.score ?: 0f,
                "Chirp detected, but no clear reflection. Face a large, flat wall about 0.5–2 m away and try again."
            )
        }

        val deltaSamples = echo.lag - direct.lag
        val distance = deltaSamples.toFloat() * SPEED_OF_SOUND / (2f * sampleRate.toFloat())
        if (distance !in MIN_RANGE_METERS..MAX_RANGE_METERS) {
            return EchoMeasurement(
                null, 0f, sampleRate, inputLevel, direct.score, echo.score,
                "A reflection was found outside the supported range. Try a surface between 0.5 and 5 m away."
            )
        }

        return EchoMeasurement(
            distance,
            echo.score.coerceIn(0f, 1f),
            sampleRate,
            inputLevel,
            direct.score,
            echo.score,
            "Reflection detected. Distance is an experimental estimate."
        )
    }

    private fun findBestPeak(
        recording: ShortArray,
        reference: FloatArray,
        referenceEnergy: Float,
        startLag: Int,
        endLag: Int,
        sampleRate: Int
    ): Peak? {
        if (startLag > endLag || startLag < 0) return null

        var bestLag = -1
        var bestScore = 0f
        val coarseStep = 4
        var lag = startLag
        while (lag <= endLag) {
            val score = normalizedCorrelation(recording, reference, referenceEnergy, lag)
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
            lag += coarseStep
        }

        if (bestLag < 0) return null
        val refineStart = max(startLag, bestLag - coarseStep)
        val refineEnd = minOf(endLag, bestLag + coarseStep)
        for (candidate in refineStart..refineEnd) {
            val score = normalizedCorrelation(recording, reference, referenceEnergy, candidate)
            if (score > bestScore) {
                bestScore = score
                bestLag = candidate
            }
        }
        return Peak(bestLag, bestScore)
    }

    private fun normalizedCorrelation(
        recording: ShortArray,
        reference: FloatArray,
        referenceEnergy: Float,
        lag: Int
    ): Float {
        var sum = 0.0
        var sumSquares = 0.0
        var dot = 0.0
        for (i in reference.indices) {
            val value = recording[lag + i].toDouble() / Short.MAX_VALUE
            sum += value
            sumSquares += value * value
            dot += value * reference[i].toDouble()
        }

        val mean = sum / reference.size.toDouble()
        val centeredEnergy = sumSquares - sum * mean
        if (centeredEnergy <= 1.0e-10) return 0f
        val centeredDot = dot - mean * reference.sum().toDouble()
        return (abs(centeredDot) / sqrt(referenceEnergy.toDouble() * centeredEnergy)).toFloat()
    }

    private fun calculateInputLevelDb(samples: ShortArray): Float {
        if (samples.isEmpty()) return -90f
        var energy = 0.0
        for (sample in samples) {
            val normalized = sample.toDouble() / Short.MAX_VALUE
            energy += normalized * normalized
        }
        val rms = sqrt(energy / samples.size.toDouble()).coerceAtLeast(1.0e-5)
        return (20.0 * kotlin.math.log10(rms)).toFloat().coerceIn(-100f, 0f)
    }

    private fun emptyResult(sampleRate: Int, inputLevel: Float, message: String) =
        EchoMeasurement(null, 0f, sampleRate, inputLevel, 0f, 0f, message)
}
