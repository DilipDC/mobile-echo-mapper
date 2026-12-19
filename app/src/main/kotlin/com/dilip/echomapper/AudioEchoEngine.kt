package com.dilip.echomapper

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.math.max

class AudioEchoEngine(context: Context) {
    companion object {
        private val SAMPLE_RATES = intArrayOf(48_000, 44_100, 32_000, 24_000, 22_050)
        private const val CAPTURE_MILLIS = 520
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun measure(): EchoMeasurement {
        val sampleRate = chooseSampleRate()
        val chirp = EchoProcessor.createChirp(sampleRate)
        val capture = ShortArray(sampleRate * CAPTURE_MILLIS / 1000)

        val inputMin = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val outputMin = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (inputMin <= 0 || outputMin <= 0) {
            throw IllegalStateException("The phone does not support a compatible microphone/speaker audio format.")
        }

        val recorder = createRecorder(sampleRate, max(inputMin * 2, capture.size * 2))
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
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(max(outputMin * 2, chirp.size * 2))
            .build()

        if (recorder.state != AudioRecord.STATE_INITIALIZED || player.state != AudioTrack.STATE_INITIALIZED) {
            recorder.release()
            player.release()
            throw IllegalStateException("Could not initialize the phone audio hardware.")
        }

        try {
            val written = player.write(chirp, 0, chirp.size, AudioTrack.WRITE_BLOCKING)
            if (written != chirp.size) {
                throw IllegalStateException("Could not queue the complete sound pulse.")
            }

            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("Microphone did not start recording.")
            }

            player.setVolume(0.62f)
            player.play()

            var captured = 0
            while (captured < capture.size) {
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedException("Scan stopped.")
                }
                val read = recorder.read(
                    capture,
                    captured,
                    capture.size - captured,
                    AudioRecord.READ_BLOCKING
                )
                if (read < 0) {
                    throw IllegalStateException("Microphone read failed: " + read)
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

        return EchoProcessor.analyze(capture, chirp, sampleRate)
    }

    private fun chooseSampleRate(): Int {
        for (rate in SAMPLE_RATES) {
            val input = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val output = AudioTrack.getMinBufferSize(
                rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (input > 0 && output > 0) return rate
        }
        throw IllegalStateException("No supported mono PCM sample rate was found on this phone.")
    }

    private fun createRecorder(sampleRate: Int, bufferBytes: Int): AudioRecord {
        val supportsUnprocessed =
            audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED).toBoolean()
        val preferredSource = if (supportsUnprocessed) {
            MediaRecorder.AudioSource.UNPROCESSED
        } else {
            MediaRecorder.AudioSource.MIC
        }

        val preferred = AudioRecord.Builder()
            .setAudioSource(preferredSource)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .build()

        if (preferred.state == AudioRecord.STATE_INITIALIZED) return preferred
        preferred.release()

        if (preferredSource == MediaRecorder.AudioSource.MIC) {
            throw IllegalStateException("The microphone could not be initialized.")
        }

        return AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .build()
    }
}
