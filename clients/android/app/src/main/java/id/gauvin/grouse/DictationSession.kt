// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

internal enum class VoiceState { IDLE, LISTENING, TRANSCRIBING }

internal fun appendDictation(draft: String, transcript: String): String {
    val text = transcript.trim()
    if (text.isEmpty()) return draft
    if (draft.isEmpty() || draft.last().isWhitespace() || text.first() in ".,!?;:") return draft + text
    return "$draft $text"
}

/**
 * Goose calls the listener synchronously inside dictationTranscribe, with no id.
 * Collect its result on the calling thread, before posting anything to the UI.
 * A disconnected core can return without either callback.
 */
internal class DictationRpc {
    private val result = ThreadLocal<Result<String>>()

    fun transcript(text: String) = result.set(Result.success(text))
    fun error() = result.set(Result.failure(IllegalStateException("Transcription failed")))

    fun call(request: () -> Unit): Result<String> {
        result.remove()
        return try {
            request()
            result.get() ?: Result.failure(IllegalStateException("No transcription response"))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            result.remove()
        }
    }
}

/** Main-thread ordering for one recording. Only a closed recorder AND an empty queue finish it. */
internal class DictationSession(
    val sessionId: String,
    private val transcribe: (ByteArray, (Result<String>) -> Unit) -> Unit,
    private val preview: (String) -> Unit,
    private val complete: (String, String?) -> Unit,
) {
    private val waiting = ArrayDeque<ByteArray>()
    private var pending = false
    private var closed = false
    private var ended = false
    private var text = ""
    private var problem: String? = null

    fun offer(wav: ByteArray): Boolean {
        if (closed || ended) return false
        // A stalled provider must not let hours of unprocessed PCM fill the heap.
        if (waiting.size >= 6) {
            problem = "backlog"
            return false
        }
        waiting.addLast(wav)
        drain()
        return true
    }

    fun close(reason: String? = null) {
        if (closed || ended) return
        closed = true
        if (reason != null) problem = reason
        drain()
    }

    /** An involuntary interruption can still recover completed clips in this chat. */
    fun interrupt(reason: String) {
        if (ended) return
        discard()
        complete(text, reason)
    }

    fun discard() {
        ended = true
        waiting.clear()
    }

    private fun drain() {
        if (ended || pending) return
        val wav = waiting.removeFirstOrNull()
        if (wav == null) {
            if (closed) {
                ended = true
                complete(text, problem ?: if (text.isBlank()) "empty" else null)
            }
            return
        }
        pending = true
        transcribe(wav) { result ->
            if (!ended) {
                pending = false
                result.onSuccess {
                    text = appendDictation(text, it)
                    preview(text)
                }.onFailure {
                    if (problem == null) problem = "transcription"
                }
                drain()
            }
        }
    }
}
