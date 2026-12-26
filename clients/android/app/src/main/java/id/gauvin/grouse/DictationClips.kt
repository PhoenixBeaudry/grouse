// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** One recording can span many dictation RPCs. Silence only helps choose a
 *  boundary near the end of a clip, never whether to end the recording. */
internal class DictationClips(private val emit: (ByteArray) -> Unit) {
    private companion object {
        const val RATE = 16_000
        const val PREFER_BREAK_AFTER = 14 * RATE
        const val PAUSE = RATE / 4
        // 20 s of mono PCM16 stays under a 1 MiB Roam frame even after base64.
        const val MAX_SAMPLES = 20 * RATE
        const val SILENCE_RMS = 16.0
    }

    private val pcm = ShortArray(MAX_SAMPLES)
    private var size = 0
    private var trailingQuiet = 0

    fun add(frame: ShortArray, count: Int): Float {
        require(count in 0..frame.size && count <= MAX_SAMPLES)
        if (count == 0) return 0f
        if (size + count > MAX_SAMPLES) finish()

        var energy = 0L
        for (i in 0 until count) {
            val sample = frame[i].toInt()
            energy += sample * sample
        }
        val rms = sqrt(energy.toDouble() / count)
        frame.copyInto(pcm, size, 0, count)
        size += count
        trailingQuiet = if (rms < SILENCE_RMS) trailingQuiet + count else 0
        if (size == MAX_SAMPLES || (size >= PREFER_BREAK_AFTER && trailingQuiet >= PAUSE)) {
            finish()
        }
        return (rms / 3500.0).coerceAtMost(1.0).toFloat()
    }

    fun finish() {
        if (size > trailingQuiet) emit(wav())
        size = 0
        trailingQuiet = 0
    }

    private fun wav(): ByteArray {
        val bytes = size * 2
        val out = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray())
        out.putInt(36 + bytes)
        out.put("WAVEfmt ".toByteArray())
        out.putInt(16)
        out.putShort(1)
        out.putShort(1)
        out.putInt(RATE)
        out.putInt(RATE * 2)
        out.putShort(2)
        out.putShort(16)
        out.put("data".toByteArray())
        out.putInt(bytes)
        out.asShortBuffer().put(pcm, 0, size)
        return out.array()
    }
}
