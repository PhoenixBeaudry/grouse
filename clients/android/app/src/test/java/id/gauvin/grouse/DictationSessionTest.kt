// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationSessionTest {
    private val requests = mutableListOf<Byte>()
    private val replies = ArrayDeque<(Result<String>) -> Unit>()
    private val previews = mutableListOf<String>()
    private val drafts = mutableListOf<Pair<String, String?>>()
    private fun recording() = DictationSession(
        sessionId = "chat",
        transcribe = { bytes, done ->
            requests.add(bytes.single())
            replies.addLast(done)
        },
        preview = { previews.add(it) },
        complete = { text, issue -> drafts.add(text to issue) },
    )

    private fun reply(text: String) = replies.removeFirst()(Result.success(text))

    @Test
    fun `several pauses and even spoken commands stay in preview until stop`() {
        val run = recording()
        run.offer(byteArrayOf(1))
        reply("Send this.")
        run.offer(byteArrayOf(2))
        reply("Cancel and submit.")
        assertEquals("Send this. Cancel and submit.", previews.last())
        assertTrue(drafts.isEmpty())
        run.close()
        run.close()
        assertEquals("Send this. Cancel and submit." to null, drafts.single())
        assertFalse(run.offer(byteArrayOf(3)))
    }

    @Test
    fun `stop waits for in-flight transcription plus the last partial clip`() {
        val run = recording()
        run.offer(byteArrayOf(1))
        run.offer(byteArrayOf(2))
        run.close()
        assertEquals(listOf<Byte>(1), requests)
        reply("One")
        assertTrue(drafts.isEmpty())
        assertEquals(listOf<Byte>(1, 2), requests)
        reply(" two. ")
        assertEquals("One two." to null, drafts.single())
    }

    @Test
    fun `discard or chat switch invalidates the old recording even during a retake`() {
        val old = recording()
        old.offer(byteArrayOf(1))
        old.offer(byteArrayOf(2))
        old.close()
        old.discard()
        val next = recording()
        next.offer(byteArrayOf(3))
        reply("stale")
        assertTrue(previews.isEmpty())
        assertTrue(drafts.isEmpty())
        assertEquals(listOf<Byte>(1, 3), requests)
        next.close()
        reply("new")
        assertEquals("new" to null, drafts.single())
    }

    @Test
    fun `an interruption preserves completed clips and ignores the late tail`() {
        val run = recording()
        run.offer(byteArrayOf(1))
        reply("Keep")
        run.offer(byteArrayOf(2))
        run.close()
        run.interrupt("wire-lost")
        reply("Late")
        run.interrupt("background")
        assertEquals("Keep" to "wire-lost", drafts.single())
    }

    @Test
    fun `a failed clip keeps the good words and flags the gap`() {
        val run = recording()
        repeat(3) { run.offer(byteArrayOf(it.toByte())) }
        run.close()
        reply("First.")
        replies.removeFirst()(Result.failure(IllegalStateException()))
        reply("Last.")
        assertEquals("First. Last." to "transcription", drafts.single())
    }

    @Test
    fun `a slow provider has a bounded queue and an explicit warning`() {
        val run = recording()
        repeat(7) { assertTrue(run.offer(byteArrayOf(it.toByte()))) }
        assertFalse(run.offer(byteArrayOf(8)))
        run.close()
        repeat(7) { reply("word") }
        assertEquals("backlog", drafts.single().second)
    }

    @Test
    fun `empty take and microphone failure leave the draft alone`() {
        recording().close()
        recording().close("microphone")
        assertEquals(listOf("" to "empty", "" to "microphone"), drafts)
    }

    @Test
    fun `append respects typed whitespace punctuation and later edits`() {
        assertEquals("hello", appendDictation("", " hello "))
        assertEquals("Title\n  body", appendDictation("Title\n  ", "body"))
        assertEquals("one, two", appendDictation("one", ", two"))
        assertEquals("a  ", appendDictation("a  ", " "))
        assertEquals("added while recording end", appendDictation("added while recording", "end"))
    }

    @Test
    fun `only a callback during this RPC can supply the result`() {
        val rpc = DictationRpc()
        assertEquals("yes", rpc.call { rpc.transcript("yes") }.getOrThrow())
        assertTrue(rpc.call {}.isFailure)
        assertTrue(rpc.call { rpc.error() }.isFailure)
        assertTrue(rpc.call { throw IllegalStateException() }.isFailure)
        rpc.transcript("late")
        assertTrue(rpc.call {}.isFailure)
        assertEquals("next", rpc.call { rpc.transcript("next") }.getOrThrow())
    }
}
