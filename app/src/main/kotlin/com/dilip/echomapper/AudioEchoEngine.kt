package com.dilip.echomapper

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.math.max
import kotlin.math.min

class AudioEchoEngine {
    companion object {
        const val SAMPLE_RATE = 44_100
        private const val CAPTURE_MILLIS = 600
        private const val CHUNK_SAMPLES = 1024
    }

    fun measure(): EchoMeasurement {
        val chirp = EchoProcessor.createChirp(SAMPLE_RATE)
        val capture = ShortArray(SAMPLE_RATE * CAPTURE_MILLIS / 1000)

        val inputMin = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val outputMin = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (inputMin <= 0 || outputMin <= 0) {
            throw IllegalStateException("This device does not support the required 44.1 kHz audio mode.")
        }

        val recorder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(max(inputMin * 2, SAMPLE_RATE / 5 * 2))
            .build()

        val player = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(outputMin * 2, SAMPLE_RATE / 5 * 2))
            .build()

        try {
            recorder.startRecording()
            player.setVolume(0.75f)
            player.play()

            var captured = 0
            var sent = 0
            while (captured < capture.size) {
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedException("Scan stopped")
                }

                if (sent < chirp.size) {
                    val count = min(CHUNK_SAMPLES, chirp.size - sent)
                    val written = player.write(chirp, sent, count, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) {
                        throw IllegalStateException("Speaker playback failed: " + written)
                    }
                    sent += written
                }

                val count = min(CHUNK_SAMPLES, capture.size - captured)
                val read = recorder.read(capture, captured, count, AudioRecord.READ_BLOCKING)
                if (read < 0) {
                    throw IllegalStateException("Microphone recording failed: " + read)
                }
                if (read > 0) captured += read
            }
        } finally {
            try {
                if (player.playState == AudioTrack.PLAYSTATE_PLAYING) player.stop()
            } catch (_: Exception) {
            }
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            } catch (_: Exception) {
            }
            player.release()
            recorder.release()
        }

        val detection = EchoProcessor.findEcho(capture, chirp, SAMPLE_RATE)
        return EchoMeasurement(
            distanceMeters = detection?.first,
            confidence = detection?.second ?: 0f,
            sampleRate = SAMPLE_RATE
        )
    }
}
