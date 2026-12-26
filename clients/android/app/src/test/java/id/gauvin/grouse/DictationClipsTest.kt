// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationClipsTest {
    private val clips = mutableListOf<ByteArray>()
    private val recorder = DictationClips { clips.add(it) }
    private val quietSpeech = ShortArray(320) { if (it % 2 == 0) 54 else -54 }
    private val silence = ShortArray(320)

    private fun samples(clip: ByteArray): ShortArray {
        val data = ByteBuffer.wrap(clip, 44, clip.size - 44)
            .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(data.remaining()).also { data.get(it) }
    }

    @Test
    fun `stop flushes exactly the samples read in a mono PCM16 WAV`() {
        val frame = shortArrayOf(Short.MIN_VALUE, -301, 0, 257, Short.MAX_VALUE, 111)
        assertEquals(1f, recorder.add(frame, 5), 0f)
        recorder.finish()
        recorder.finish()

        val wav = clips.single()
        val header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(54, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals(wav.size - 8, header.getInt(4))
        assertEquals("WAVEfmt ", String(wav, 8, 8))
        assertEquals(16, header.getInt(16))
        assertEquals(1, header.getShort(20).toInt())
        assertEquals(1, header.getShort(22).toInt())
        assertEquals(16_000, header.getInt(24))
        assertEquals(32_000, header.getInt(28))
        assertEquals(2, header.getShort(32).toInt())
        assertEquals(16, header.getShort(34).toInt())
        assertEquals("data", String(wav, 36, 4))
        assertEquals(wav.size - 44, header.getInt(40))
        assertArrayEquals(frame.copyOf(5), samples(wav))
    }

    @Test
    fun `quiet speech survives a four second thinking pause without an early request`() {
        assertTrue(recorder.add(quietSpeech, 320) in 0.001f..1f)
        repeat(200) { recorder.add(silence, 320) }
        recorder.add(quietSpeech, 128)
        assertTrue(clips.isEmpty())
        recorder.finish()

        val expected = quietSpeech + ShortArray(4 * 16_000) + quietSpeech.copyOf(128)
        assertArrayEquals(expected, samples(clips.single()))
    }

    @Test
    fun `empty input and silent clips never reach the transcriber`() {
        assertEquals(0f, recorder.add(quietSpeech, 0), 0f)
        repeat(1800) { assertEquals(0f, recorder.add(silence, 320), 0f) }
        recorder.finish()
        assertTrue(clips.isEmpty())
    }

    @Test
    fun `a natural pause near the limit separates clips and recording continues`() {
        repeat(750) { recorder.add(quietSpeech, 320) }
        assertTrue(clips.isEmpty())
        repeat(20) { recorder.add(silence, 320) }
        assertEquals(1, clips.size)
        recorder.add(quietSpeech, 320)
        recorder.finish()

        val expected = ShortArray(750 * 320) { quietSpeech[it % 320] } +
            ShortArray(20 * 320) + quietSpeech
        assertEquals(2, clips.size)
        assertArrayEquals(expected, samples(clips[0]) + samples(clips[1]))
    }

    @Test
    fun `continuous speech never exceeds twenty seconds or drops a short final word`() {
        val frame = ShortArray(320) { (it - 160).toShort() }
        repeat(1000) { recorder.add(frame, 320) }
        assertEquals(44 + 20 * 32_000, clips.single().size)
        recorder.add(frame, 173)
        recorder.finish()

        assertEquals(2, clips.size)
        assertArrayEquals(ShortArray(320_000) { frame[it % 320] }, samples(clips[0]))
        assertArrayEquals(frame.copyOf(173), samples(clips[1]))
    }

    @Test
    fun `a short read before the hard boundary does not split or duplicate the next frame`() {
        recorder.add(quietSpeech, 37)
        repeat(1000) { recorder.add(quietSpeech, 320) }
        recorder.finish()

        assertEquals(2, clips.size)
        assertTrue(clips.all { it.size <= 44 + 20 * 32_000 })
        val expected = quietSpeech.copyOf(37) + ShortArray(320_000) { quietSpeech[it % 320] }
        assertArrayEquals(expected, samples(clips[0]) + samples(clips[1]))
    }
}
