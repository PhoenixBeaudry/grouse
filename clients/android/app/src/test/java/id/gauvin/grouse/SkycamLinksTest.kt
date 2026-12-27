// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkycamLinksTest {
    private val url = "https://192.168.1.100:9420/clip/" + "_".repeat(42) + "-.mp4"

    @Test fun onlyExactPrivateClipLinksArePlayable() {
        assertTrue(isSkycamClipUrl(url))
        for (other in listOf(
            url.replace("https:", "http:"), url.replace("9420", "9421"),
            url.replace("192.168.1.100", "elsewhere.test"), url.replace("://", "://user@"),
            url.replace("/clip/", "/other/../clip/"), url.replace("-.mp4", ".mp4"),
            "$url?download", "$url#fragment", "https://example.org/?redirect=$url"
        )) {
            assertFalse(isSkycamClipUrl(other))
            assertNull(skycamMarkdown("[Watch]($other)"))
        }
    }

    @Test fun rendersBareAndMarkdownLinksOnceAndLeavesOtherTextAndCodeAlone() {
        val other = url.replace('_', 'z')
        val reply = skycamMarkdown("First [Cat on the wheel]($url), then $other. See <$url> and [notes](https://example.org).")!!
        assertEquals(listOf(url, other), reply.clips.keys.toList())
        assertEquals("Cat on the wheel", reply.clips[url])
        assertEquals("First Cat on the wheel, then SkyCam clip 2. See Cat on the wheel and [notes](https://example.org).", reply.text)
        assertEquals("Play SkyCam clip", skycamMarkdown("[Download SkyCam clip]($url)")!!.clips[url])
        assertEquals("", skycamMarkdown("![Cat]($url)")!!.text)
        assertNull(skycamMarkdown("Try `[watch]($url)`"))
    }

    @Test fun completedToolJsonWorksWithoutAnAssistantLink() {
        val message = ChatMessage("tool", "Checking footage", status = "completed",
            output = """{"url":"$url","playback":"[Download SkyCam clip]($url)"}""")
        assertEquals(url, skycamToolUrl(message))
        assertNull(skycamToolUrl(message.copy(status = "failed")))
        assertNull(skycamToolUrl(message.copy(output = "plain text $url")))
        assertNull(skycamToolUrl(message.copy(output = """{"url":"$url?key=other"}""")))
    }
}
