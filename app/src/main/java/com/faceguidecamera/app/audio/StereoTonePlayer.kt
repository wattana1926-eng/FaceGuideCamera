package com.faceguidecamera.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Low-latency stereo PCM audio cue synthesizer using Android AudioTrack.
 * Provides equal-power Left/Right stereo panning for intuitive spatial face guidance.
 */
class StereoTonePlayer {

    private val executor = Executors.newSingleThreadExecutor()
    private val released = AtomicBoolean(false)

    fun playDirectionalBeep(
        pan: Float,
        verticalOffset: Float,
        proximity: Float,
        volume: Float
    ) {
        if (released.get() || volume <= 0.01f) return
        // Higher pitch if camera needs to move UP (verticalOffset < 0),
        // lower pitch if camera needs to move DOWN (verticalOffset > 0).
        val baseFreq = (520.0 - verticalOffset.coerceIn(-1f, 1f) * 140.0 + proximity * 100.0)
            .coerceIn(340.0, 860.0)
        val durationMs = 75
        playSequence(
            notes = listOf(ToneNote(freqHz = baseFreq, durationMs = durationMs, pan = pan)),
            volume = volume * 0.72f
        )
    }

    fun playAlignedChime(volume: Float) {
        if (released.get() || volume <= 0.01f) return
        playSequence(
            notes = listOf(
                ToneNote(freqHz = 587.33, durationMs = 95, pan = 0f),  // D5
                ToneNote(freqHz = 880.00, durationMs = 140, pan = 0f)  // A5
            ),
            volume = volume
        )
    }

    fun playCountdownTick(volume: Float) {
        if (released.get() || volume <= 0.01f) return
        playSequence(
            notes = listOf(ToneNote(freqHz = 1046.5, durationMs = 55, pan = 0f)), // C6
            volume = volume * 0.85f
        )
    }

    fun playShutterSuccessChime(volume: Float) {
        if (released.get() || volume <= 0.01f) return
        playSequence(
            notes = listOf(
                ToneNote(freqHz = 523.25, durationMs = 70, pan = 0f),  // C5
                ToneNote(freqHz = 659.25, durationMs = 70, pan = 0f),  // E5
                ToneNote(freqHz = 1046.50, durationMs = 170, pan = 0f) // C6
            ),
            volume = volume
        )
    }

    fun playActionClick(volume: Float) {
        if (released.get() || volume <= 0.01f) return
        playSequence(
            notes = listOf(ToneNote(freqHz = 740.0, durationMs = 55, pan = 0f)),
            volume = volume * 0.75f
        )
    }

    fun playErrorTone(volume: Float) {
        if (released.get() || volume <= 0.01f) return
        playSequence(
            notes = listOf(
                ToneNote(freqHz = 330.0, durationMs = 110, pan = 0f),
                ToneNote(freqHz = 247.0, durationMs = 160, pan = 0f)
            ),
            volume = volume
        )
    }

    fun playStereoDemo(volume: Float) {
        if (released.get() || volume <= 0.01f) return
        playSequence(
            notes = listOf(
                ToneNote(freqHz = 520.0, durationMs = 220, pan = -1.0f, gapAfterMs = 120),
                ToneNote(freqHz = 660.0, durationMs = 220, pan = 0.0f, gapAfterMs = 120),
                ToneNote(freqHz = 520.0, durationMs = 220, pan = 1.0f, gapAfterMs = 0)
            ),
            volume = volume
        )
    }

    private fun playSequence(notes: List<ToneNote>, volume: Float) {
        val clampedVol = volume.coerceIn(0f, 1f)
        if (clampedVol <= 0.01f) return
        executor.execute {
            if (released.get()) return@execute
            try {
                val pcm = synthesizeStereoPcm(notes, clampedVol)
                val byteCount = pcm.size * 2
                if (byteCount <= 0) return@execute

                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()

                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()

                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(byteCount)
                    .build()

                try {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    val totalMs = notes.sumOf { it.durationMs + it.gapAfterMs } + 35
                    Thread.sleep(totalMs.toLong())
                } finally {
                    try {
                        track.stop()
                    } catch (_: IllegalStateException) {
                    }
                    track.release()
                }
            } catch (_: Throwable) {
                // Ignore transient audio device errors
            }
        }
    }

    private fun synthesizeStereoPcm(notes: List<ToneNote>, volume: Float): ShortArray {
        val totalSamplesPerChannel = notes.sumOf {
            ((it.durationMs + it.gapAfterMs) * SAMPLE_RATE) / 1000
        }
        val output = ShortArray(totalSamplesPerChannel * 2)
        var frameOffset = 0

        for (note in notes) {
            val toneFrames = (note.durationMs * SAMPLE_RATE) / 1000
            val gapFrames = (note.gapAfterMs * SAMPLE_RATE) / 1000
            val fadeFrames = (toneFrames / 6).coerceAtLeast(1).coerceAtMost(350)

            // Equal-power stereo panning: pan in [-1, +1] -> angle in [0, pi/2]
            val angle = ((note.pan.coerceIn(-1f, 1f) + 1f) * 0.5f) * (PI / 2.0)
            val leftGain = cos(angle) * volume * 0.58
            val rightGain = sin(angle) * volume * 0.58

            val twoPiFreq = 2.0 * PI * note.freqHz / SAMPLE_RATE.toDouble()
            for (i in 0 until toneFrames) {
                val env = when {
                    i < fadeFrames -> 0.5 * (1.0 - cos(PI * i / fadeFrames))
                    i >= toneFrames - fadeFrames -> 0.5 * (1.0 - cos(PI * (toneFrames - 1 - i) / fadeFrames))
                    else -> 1.0
                }
                // Warm sine with gentle 2nd harmonic
                val sample = (0.85 * sin(twoPiFreq * i) + 0.15 * sin(2.0 * twoPiFreq * i)) * env
                val idx = (frameOffset + i) * 2
                if (idx + 1 < output.size) {
                    output[idx] = (sample * leftGain * Short.MAX_VALUE)
                        .toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    output[idx + 1] = (sample * rightGain * Short.MAX_VALUE)
                        .toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
            }
            frameOffset += toneFrames + gapFrames
        }
        return output
    }

    fun release() {
        if (released.compareAndSet(false, true)) {
            executor.shutdownNow()
        }
    }

    private data class ToneNote(
        val freqHz: Double,
        val durationMs: Int,
        val pan: Float,
        val gapAfterMs: Int = 20
    )

    companion object {
        private const val SAMPLE_RATE = 44100
    }
}
