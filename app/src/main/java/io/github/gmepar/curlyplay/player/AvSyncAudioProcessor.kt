package io.github.gmepar.curlyplay.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Ultra-lightweight low-RAM Media3 BaseAudioProcessor for real-time per-channel A/V sync offset.
 * - Positive offsets (+50ms..+500ms): delays PCM audio smoothly via a bounded ring buffer
 *   (strictly capped at 500ms / <= 512 KB RAM) without restarting the live stream.
 * - Negative offsets (-50ms..-500ms): trims a bounded frame-aligned burst safely within
 *   AudioTrack buffer headroom without touching fragile AOSP 9 MediaCodec video timestamps.
 */
@OptIn(UnstableApi::class)
class AvSyncAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var offsetMs: Int = 0

    @Volatile
    private var pendingNegativeDeltaMs: Int = 0

    private var bytesPerFrame: Int = 0
    private var sampleRateHz: Int = 0
    private var maxDelayBytes: Int = 0
    private var ringBuffer: ByteArray = ByteArray(0)
    private var ringHead: Int = 0
    private var ringCount: Int = 0
    private var pendingSkipBytes: Int = 0

    fun getOffsetMs(): Int = offsetMs

    /**
     * Updates A/V sync offset. Returns true if the active/bypass state transitioned
     * between 0ms (zero-overhead AudioFormat.NOT_SET bypass) and a non-zero offset.
     */
    fun setOffsetMs(newOffsetMs: Int): Boolean {
        val clamped = newOffsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)
        val prev = offsetMs
        offsetMs = clamped
        if (clamped < prev && clamped < 0) {
            val delta = (prev.coerceAtMost(0) - clamped).coerceAtLeast(0)
            if (delta > 0) {
                pendingNegativeDeltaMs = (pendingNegativeDeltaMs + delta).coerceAtMost(MAX_OFFSET_MS)
            }
        } else if (clamped >= 0) {
            pendingNegativeDeltaMs = 0
        }
        return (prev == 0) != (clamped == 0)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        // 100% zero-overhead hardware bypass when A/V sync offset is 0ms (default)
        if (offsetMs == 0) {
            ringBuffer = ByteArray(0)
            ringHead = 0
            ringCount = 0
            maxDelayBytes = 0
            pendingSkipBytes = 0
            return AudioProcessor.AudioFormat.NOT_SET
        }
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.sampleRate <= 0 ||
            inputAudioFormat.channelCount <= 0
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        bytesPerFrame = inputAudioFormat.bytesPerFrame.coerceAtLeast(inputAudioFormat.channelCount * 2)
        sampleRateHz = inputAudioFormat.sampleRate

        val rawMax = ((sampleRateHz.toLong() * bytesPerFrame.toLong() * MAX_OFFSET_MS) / 1_000L)
            .coerceAtMost(MAX_RING_BUFFER_BYTES.toLong())
            .toInt()
        maxDelayBytes = alignToFrame(rawMax)
        ringBuffer = if (maxDelayBytes > 0) ByteArray(maxDelayBytes) else ByteArray(0)
        ringHead = 0
        ringCount = 0
        pendingSkipBytes = 0
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val currentOffset = offsetMs
        val negDelta = pendingNegativeDeltaMs
        if (negDelta > 0 && sampleRateHz > 0 && bytesPerFrame > 0) {
            pendingNegativeDeltaMs = 0
            val extraSkip = alignToFrame(
                ((sampleRateHz.toLong() * bytesPerFrame.toLong() * negDelta) / 1_000L)
                    .coerceAtMost(MAX_RING_BUFFER_BYTES.toLong())
                    .toInt()
            )
            pendingSkipBytes = (pendingSkipBytes + extraSkip).coerceAtMost(maxDelayBytes)
        }

        // Fast zero-overhead passthrough when offset is 0ms and ring buffer is empty
        if (currentOffset == 0 && ringCount == 0 && pendingSkipBytes == 0) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        // Negative offset: safely skip bounded frame-aligned samples without MediaCodec crash
        if (currentOffset < 0) {
            ringHead = 0
            ringCount = 0
            if (pendingSkipBytes > 0) {
                val toDrop = alignToFrame(minOf(pendingSkipBytes, remaining))
                if (toDrop > 0) {
                    inputBuffer.position(inputBuffer.position() + toDrop)
                    pendingSkipBytes = (pendingSkipBytes - toDrop).coerceAtLeast(0)
                }
            }
            val left = inputBuffer.remaining()
            if (left > 0) {
                val out = replaceOutputBuffer(left)
                out.put(inputBuffer)
                out.flip()
            }
            return
        }

        // Positive offset (> 0ms): delay PCM via bounded ring buffer
        pendingSkipBytes = 0
        val targetDelayBytes = if (currentOffset > 0 && maxDelayBytes > 0) {
            alignToFrame(
                ((sampleRateHz.toLong() * bytesPerFrame.toLong() * currentOffset) / 1_000L)
                    .coerceAtMost(maxDelayBytes.toLong())
                    .toInt()
            )
        } else {
            0
        }

        if (targetDelayBytes == 0) {
            ringHead = 0
            ringCount = 0
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        // If user lowered delay, discard oldest excess buffered samples cleanly
        if (ringCount > targetDelayBytes) {
            val excess = alignToFrame(ringCount - targetDelayBytes)
            advanceHead(excess)
        }

        // If user raised delay, prepend silence frames cleanly until target delay is filled
        if (ringCount < targetDelayBytes) {
            val neededSilence = alignToFrame(targetDelayBytes - ringCount)
            enqueueSilence(neededSilence)
        }

        val out = replaceOutputBuffer(remaining)
        var bytesLeft = remaining
        val cap = ringBuffer.size

        while (bytesLeft > 0) {
            val chunk = minOf(bytesLeft, cap)
            // Pop oldest delayed bytes from ring buffer into output
            var popped = 0
            while (popped < chunk && ringCount > 0) {
                val contiguous = minOf(chunk - popped, ringCount, cap - ringHead)
                out.put(ringBuffer, ringHead, contiguous)
                ringHead = (ringHead + contiguous) % cap
                ringCount -= contiguous
                popped += contiguous
            }
            // Push incoming live bytes into ring buffer tail
            var pushed = 0
            while (pushed < chunk) {
                val tail = (ringHead + ringCount) % cap
                val contiguous = minOf(chunk - pushed, cap - tail)
                inputBuffer.get(ringBuffer, tail, contiguous)
                ringCount += contiguous
                pushed += contiguous
            }
            bytesLeft -= chunk
        }
        out.flip()
    }

    override fun onFlush() {
        ringHead = 0
        ringCount = 0
        pendingSkipBytes = 0
        pendingNegativeDeltaMs = 0
    }

    override fun onReset() {
        ringBuffer = ByteArray(0)
        ringHead = 0
        ringCount = 0
        maxDelayBytes = 0
        bytesPerFrame = 0
        sampleRateHz = 0
        pendingSkipBytes = 0
        pendingNegativeDeltaMs = 0
    }

    private fun alignToFrame(bytes: Int): Int {
        val frame = bytesPerFrame
        if (frame <= 1 || bytes <= 0) return bytes.coerceAtLeast(0)
        return (bytes / frame) * frame
    }

    private fun advanceHead(count: Int) {
        val cap = ringBuffer.size
        if (cap == 0 || count <= 0) return
        val drop = minOf(count, ringCount)
        ringHead = (ringHead + drop) % cap
        ringCount -= drop
    }

    private fun enqueueSilence(count: Int) {
        val cap = ringBuffer.size
        if (cap == 0 || count <= 0) return
        var left = minOf(count, cap - ringCount)
        while (left > 0) {
            val tail = (ringHead + ringCount) % cap
            val contiguous = minOf(left, cap - tail)
            ringBuffer.fill(0.toByte(), tail, tail + contiguous)
            ringCount += contiguous
            left -= contiguous
        }
    }

    companion object {
        const val MIN_OFFSET_MS = -500
        const val MAX_OFFSET_MS = 500
        const val STEP_MS = 50
        private const val MAX_RING_BUFFER_BYTES = 512 * 1024
    }
}
