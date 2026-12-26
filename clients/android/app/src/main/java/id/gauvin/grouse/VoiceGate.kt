// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

internal fun voicePermits(unlocked: Boolean, foreground: Boolean, permissionGranted: Boolean): Boolean =
    unlocked && foreground && permissionGranted

/** User-visible text for a voice stop/reason. Null means the stop is silent. */
internal fun voiceNoticeFor(reason: String): String? = when (reason) {
    "permission-denied" -> "Microphone permission is off — enable it in Android settings"
    "microphone" -> "Microphone unavailable — check permissions and try again"
    "gated" -> "Voice needs the app open and the phone unlocked"
    "offline" -> "Connect to a chat before dictating"
    "transcription" -> "Some audio couldn’t be transcribed. Check your draft before sending."
    "backlog" -> "Transcription fell behind. Recording stopped and the last part may be missing."
    "empty" -> "Didn't catch that — try again"
    "wire-lost" -> "Connection lost — voice stopped"
    "locked" -> "Voice stopped while the phone was locked"
    "background" -> "Voice stopped while the app was in the background"
    else -> null
}
