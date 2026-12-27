// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import org.json.JSONObject

private const val PREFIX = "https://192.168.1.100:9420/clip/"
private val urlPattern = Regex.escape(PREFIX) + """[A-Za-z0-9_-]{43}\.mp4"""
private val clipUrl = Regex(urlPattern)

internal fun isSkycamClipUrl(url: String): Boolean = clipUrl.matches(url)

// The title is model-written. Only a completed tool's JSON output identifies a clip.
internal fun skycamToolUrl(message: ChatMessage): String? {
    if (message.role != "tool" || message.status != "completed" || PREFIX !in message.output) return null
    val url = try {
        JSONObject(message.output).optString("url")
    } catch (_: org.json.JSONException) {
        return null
    }
    return url.takeIf(::isSkycamClipUrl)
}

internal data class SkycamMarkdown(val text: String, val clips: Map<String, String>)

// Markdownish has already separated fenced blocks. Leave inline code and unrelated
// links to RichText, including links that just contain a clip URL in their query.
private val clipLink = Regex(
    """`+[^`\n]*`+|!?\[([^\[\]\n]*)\]\(($urlPattern)\)|<($urlPattern)>|(?<!\S)($urlPattern)(?=[.,!?;:]?(?:\s|$))"""
)

internal fun skycamMarkdown(text: String): SkycamMarkdown? {
    if (PREFIX !in text) return null
    val trimmed = text.trim()
    val clips = linkedMapOf<String, String>()
    val body = clipLink.replace(text) { match ->
        val url = match.groups[2]?.value ?: match.groups[3]?.value ?: match.groups[4]?.value
            ?: return@replace match.value
        val title = match.groupValues[1].trim().takeUnless {
            it.isBlank() || it == url || it.equals("Download SkyCam clip", ignoreCase = true)
        }
        val label = clips.getOrPut(url) { title ?: "SkyCam clip ${clips.size + 1}" }
        if (trimmed == match.value) "" else label
    }
    if (clips.isEmpty()) return null
    return SkycamMarkdown(body, clips.mapValues { (_, label) ->
        if (clips.size == 1 && label == "SkyCam clip 1") "Play SkyCam clip" else label
    })
}
