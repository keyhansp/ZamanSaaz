package ir.zamansaz.pro.video

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Real-time PCM Audio Delay / A-V Sync Processor (-500ms .. +500ms) for Media3 ExoPlayer.
 * - Positive delayMs: delays audio behind video using a lightweight ring buffer.
 * - Negative delayMs: advances audio ahead of video by trimming initial audio frames.
 */
@UnstableApi
class AudioDelayProcessor : BaseAudioProcessor() {
    @Volatile
    private var delayMs: Int = 0

    private var bytesPerMs: Int = 0
    private var ringBuffer: ByteArray = ByteArray(0)
    private var writePos: Int = 0
    private var readPos: Int = 0
    private var bufferedBytes: Int = 0
    private var skipRemainingBytes: Int = 0

    fun setDelayMs(ms: Int) {
        val clamped = ms.coerceIn(-500, 500)
        if (clamped == delayMs) return
        delayMs = clamped
        reconfigureBuffers()
    }

    fun getDelayMs(): Int = delayMs

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            bytesPerMs = 0
            return AudioProcessor.AudioFormat.NOT_SET
        }
        bytesPerMs = ((inputAudioFormat.sampleRate * inputAudioFormat.channelCount * 2) / 1000).coerceAtLeast(1)
        reconfigureBuffers()
        return inputAudioFormat
    }

    private fun reconfigureBuffers() {
        val bpm = bytesPerMs
        if (bpm <= 0) return
        val d = delayMs
        if (d > 0) {
            val target = (bpm * d).coerceAtLeast(4)
            ringBuffer = ByteArray(target)
            writePos = 0
            readPos = 0
            bufferedBytes = 0
            skipRemainingBytes = 0
        } else if (d < 0) {
            ringBuffer = ByteArray(0)
            writePos = 0
            readPos = 0
            bufferedBytes = 0
            skipRemainingBytes = bpm * (-d)
        } else {
            ringBuffer = ByteArray(0)
            writePos = 0
            readPos = 0
            bufferedBytes = 0
            skipRemainingBytes = 0
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val d = delayMs
        if (d == 0 || bytesPerMs <= 0) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        if (d < 0) {
            if (skipRemainingBytes > 0) {
                val toSkip = minOf(remaining, skipRemainingBytes)
                inputBuffer.position(inputBuffer.position() + toSkip)
                skipRemainingBytes -= toSkip
            }
            val left = inputBuffer.remaining()
            if (left > 0) {
                val out = replaceOutputBuffer(left)
                out.put(inputBuffer)
                out.flip()
            }
            return
        }

        // Positive delay: push into ring buffer and pop delayed bytes (or silence while priming)
        val buf = ringBuffer
        val cap = buf.size
        if (cap <= 0) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        val out = replaceOutputBuffer(remaining)
        for (i in 0 until remaining) {
            val incoming = inputBuffer.get()
            if (bufferedBytes < cap) {
                buf[writePos] = incoming
                writePos = (writePos + 1) % cap
                bufferedBytes++
                out.put(0.toByte())
            } else {
                val delayed = buf[readPos]
                buf[writePos] = incoming
                readPos = (readPos + 1) % cap
                writePos = (writePos + 1) % cap
                out.put(delayed)
            }
        }
        out.flip()
    }

    override fun onFlush() {
        reconfigureBuffers()
    }

    override fun onReset() {
        ringBuffer = ByteArray(0)
        writePos = 0
        readPos = 0
        bufferedBytes = 0
        skipRemainingBytes = 0
        bytesPerMs = 0
    }
}
