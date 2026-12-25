package ir.zamansaz.pro.service

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.random.Random

enum class FocusSoundMode(val label: String) {
    OFF("سکوت کامل"),
    PINK("نویز صورتی (باران)"),
    BROWN("نویز قهوه‌ای (آبشار)")
}

/**
 * 100% Offline procedural Pink & Brown Noise synthesizer using Android AudioTrack.
 * Grounded in Nigg et al. (2024) JAACAP meta-analysis on white/pink noise for attention:
 * optional toggle because it helps attention-struggling brains (g = 0.249) while others prefer silence.
 */
object FocusNoisePlayer {
    @Volatile private var isPlaying = false
    @Volatile private var currentMode = FocusSoundMode.OFF
    private var workerThread: Thread? = null

    fun setMode(mode: FocusSoundMode) {
        if (mode == currentMode && (mode == FocusSoundMode.OFF || isPlaying)) return
        stop()
        currentMode = mode
        if (mode != FocusSoundMode.OFF) {
            start(mode)
        }
    }

    private fun start(mode: FocusSoundMode) {
        isPlaying = true
        workerThread = thread(isDaemon = true, name = "FocusNoiseAudio") {
            val sampleRate = 22050
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (_: Exception) {
                isPlaying = false
                return@thread
            }

            val buffer = ShortArray(minBuf / 2)
            var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
            var lastBrown = 0.0

            try {
                track.play()
                while (isPlaying) {
                    for (i in buffer.indices) {
                        val white = Random.nextDouble(-1.0, 1.0)
                        val sample = if (mode == FocusSoundMode.PINK) {
                            b0 = 0.99765 * b0 + white * 0.0990460
                            b1 = 0.96300 * b1 + white * 0.2965164
                            b2 = 0.57000 * b2 + white * 1.0526913
                            ((b0 + b1 + b2 + white * 0.1848) * 0.09)
                        } else {
                            lastBrown = (lastBrown + 0.02 * white) / 1.02
                            (lastBrown * 1.6)
                        }
                        val clamped = (sample.coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt()
                        buffer[i] = clamped.toShort()
                    }
                    track.write(buffer, 0, buffer.size)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun stop() {
        isPlaying = false
        currentMode = FocusSoundMode.OFF
        workerThread?.interrupt()
        workerThread = null
    }
}
