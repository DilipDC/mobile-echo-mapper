package com.dilip.echomapper

data class ScanPoint(
    val angleDegrees: Float,
    val distanceMeters: Float,
    val confidence: Float,
    val timestampMillis: Long
)

data class EchoMeasurement(
    val distanceMeters: Float?,
    val confidence: Float,
    val sampleRate: Int
)
