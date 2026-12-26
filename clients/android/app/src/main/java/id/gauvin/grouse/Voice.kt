// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.Executors

/** A single owner starts, reads and releases AudioRecord, even on a rapid cancel/retake. */
internal class VoiceRecorder(
    private val onClip: (ByteArray) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onClosed: (String?) -> Unit,
) {
    private companion object {
        val capture = Executors.newSingleThreadExecutor { Thread(it, "grouse-mic") }
        const val SAMPLE_RATE = 16_000
    }

    @Volatile private var stopped = false
    @Volatile private var discarded = false

    fun start() = capture.execute {
        if (stopped) {
            onClosed(null)
            return@execute
        }
        val clips = DictationClips(onClip)
        var rec: AudioRecord? = null
        var error: String? = null
        try {
            rec = openMicrophone()
            if (!stopped) {
                rec.startRecording()
                check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                read(rec, clips)
            }
        } catch (_: Exception) {
            error = "microphone"
        } finally {
            rec?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            if (!discarded) clips.finish()
            onClosed(error)
        }
    }

    fun stop() { stopped = true }

    fun discard() {
        discarded = true
        stop()
    }

    // Permission is checked by the composer and again before capture in ConnectionManager.
    @SuppressLint("MissingPermission")
    private fun openMicrophone(): AudioRecord {
        val min = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(min > 0)
        return AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(min, SAMPLE_RATE / 2))
    }

    private fun read(rec: AudioRecord, clips: DictationClips) {
        val frame = ShortArray(SAMPLE_RATE / 50)
        var samples = 0
        while (!stopped) {
            // Never wait on a stalled input device to release the mic or finish a draft.
            val n = rec.read(frame, 0, frame.size, AudioRecord.READ_NON_BLOCKING)
            check(n >= 0)
            if (n == 0) {
                Thread.sleep(10)
                continue
            }
            val level = clips.add(frame, n)
            samples += n
            if (samples >= SAMPLE_RATE / 12) {
                onLevel(level)
                samples = 0
            }
        }
    }
}
