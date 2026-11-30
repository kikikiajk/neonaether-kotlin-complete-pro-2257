package com.karrar.neonaether

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class SoundEngine {
    var muted: Boolean = false
    private val sampleRate = 22050

    fun playLaser(powerLevel: Int = 1) {
        if (muted) return
        val startFreq = 880.0 + (powerLevel * 120.0)
        val endFreq = 220.0
        playSweep(startFreq, endFreq, 0.08, 0.16)
    }

    fun playExplosion(big: Boolean = false) {
        if (muted) return
        val duration = if (big) 0.35 else 0.16
        val vol = if (big) 0.32 else 0.20
        thread(start = true) {
            try {
                val numSamples = (sampleRate * duration).toInt()
                val buffer = ShortArray(numSamples)
                var seed = System.nanoTime().toInt()
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / numSamples
                    val envelope = exp(-5.5 * t)
                    seed = seed * 1664525 + 1013904223
                    val noise = ((seed shr 16) and 0xFFFF) / 32768.0 - 1.0
                    val lowBoom = sin(2.0 * PI * (95.0 * (1.0 - t * 0.7)) * (i.toDouble() / sampleRate))
                    val sample = ((noise * 0.65 + lowBoom * 0.55) * envelope * vol * Short.MAX_VALUE).toInt()
                    buffer[i] = sample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                playBuffer(buffer)
            } catch (_: Exception) {
            }
        }
    }

    fun playPowerUp() {
        if (muted) return
        thread(start = true) {
            try {
                val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
                val stepSamples = (sampleRate * 0.055).toInt()
                val buffer = ShortArray(stepSamples * notes.size)
                for (n in notes.indices) {
                    val freq = notes[n]
                    for (i in 0 until stepSamples) {
                        val env = 1.0 - (i.toDouble() / stepSamples) * 0.4
                        val s = sin(2.0 * PI * freq * (i.toDouble() / sampleRate)) * env * 0.22 * Short.MAX_VALUE
                        buffer[n * stepSamples + i] = s.toInt().toShort()
                    }
                }
                playBuffer(buffer)
            } catch (_: Exception) {
            }
        }
    }

    fun playDash() {
        if (muted) return
        playSweep(240.0, 920.0, 0.14, 0.22)
    }

    fun playHit() {
        if (muted) return
        playSweep(190.0, 65.0, 0.22, 0.30)
    }

    private fun playSweep(startFreq: Double, endFreq: Double, duration: Double, volume: Double) {
        thread(start = true) {
            try {
                val numSamples = (sampleRate * duration).toInt()
                val buffer = ShortArray(numSamples)
                var phase = 0.0
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / numSamples
                    val freq = startFreq + (endFreq - startFreq) * t
                    val envelope = (1.0 - t)
                    phase += 2.0 * PI * freq / sampleRate
                    val s = sin(phase) * envelope * volume * Short.MAX_VALUE
                    buffer[i] = s.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                playBuffer(buffer)
            } catch (_: Exception) {
            }
        }
    }

    private fun playBuffer(buffer: ShortArray) {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val sizeInBytes = maxOf(buffer.size * 2, minBuf)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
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
            .setBufferSizeInBytes(sizeInBytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.write(buffer, 0, buffer.size)
        track.play()
        Thread.sleep(((buffer.size.toDouble() / sampleRate) * 1000).toLong() + 30)
        track.stop()
        track.release()
    }
}
