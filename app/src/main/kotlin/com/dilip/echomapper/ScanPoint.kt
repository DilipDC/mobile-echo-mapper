package com.dilip.echomapper

data class ScanPoint(
    val angleDegrees: Float,
    val distanceMeters: Float,
    val confidence: Float,
    val timestampMillis: Long,
    val inputLevelDb: Float
)

data class EchoMeasurement(
    val distanceMeters: Float?,
    val confidence: Float,
    val sampleRate: Int,
    val inputLevelDb: Float,
    val directStrength: Float,
    val echoStrength: Float,
    val diagnostic: String
)
