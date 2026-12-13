// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Prepared work on a My Day row: the reply, steps or options the assistant left there.
 *
 * The card's Copy and Dismiss record a verdict against the hash of the text shown, so a
 * row without that hash must not draw a card at all.
 */
class PreparedTest {
    private fun parse(json: String) = preparedFrom(Json.parseToJsonElement(json))

    @Test
    fun `a prepared reply is read with its text and the hash a verdict quotes`() {
        val p = parse(
            """{"id":"prp_1","kind":"reply","title":"A reply to Sam","body":"Hi Sam,\n\n[which one?]",
               "hash":"abc123","state":"ready","stale":false,"odd_request":false}""",
        )!!
        assertEquals("reply", p.kind)
        assertEquals("A reply to Sam", p.title)
        assertEquals("abc123", p.hash)
        assertTrue(p.body.contains("[which one?]"))
        assertFalse(p.stale)
        assertFalse(p.oddRequest)
    }

    @Test
    fun `no text or no hash is no card`() {
        assertNull(parse("""{"kind":"reply","title":"x","body":"","hash":"h"}"""))
        assertNull(parse("""{"kind":"reply","title":"x","body":"text"}"""))
        assertNull(preparedFrom(null))
        assertNull(parse("""["not","an","object"]"""))
    }

    @Test
    fun `the flags a card warns with are read`() {
        val p = parse("""{"kind":"steps","body":"1. Go.","hash":"h","state":"used","stale":true,"odd_request":true}""")!!
        assertEquals("used", p.state)
        assertTrue(p.stale)
        assertTrue(p.oddRequest)
    }

    @Test
    fun `a sendable reply names who it goes to`() {
        val p = parse(
            """{"kind":"reply","body":"Hi Pat","hash":"h","can_send":true,
               "send":{"to":"pat@lab.example","cc":"sam@lab.example","subject":"Re: Pixel size"}}""",
        )!!
        assertTrue(p.canSend)
        assertEquals("pat@lab.example", p.sendTo)
        assertEquals("sam@lab.example", p.sendCc)
        assertEquals("Re: Pixel size", p.sendSubject)
        val plain = parse("""{"kind":"reply","body":"b","hash":"h"}""")!!
        assertEquals(false, plain.canSend)
        assertEquals("", plain.sendTo)
    }

    @Test
    fun `the label says what it is and what became of it`() {
        fun label(kind: String, state: String = "ready", stale: Boolean = false) =
            preparedLabel(Prepared(kind = kind, title = "", body = "b", hash = "h", state = state, stale = stale))
        assertEquals("Draft reply", label("reply"))
        assertEquals("Steps", label("steps"))
        assertEquals("Options", label("options"))
        assertEquals("Prepared", label("something-new"))
        assertEquals("Draft reply · copied", label("reply", state = "used"))
        assertEquals("Draft reply · sending…", label("reply", state = "sending"))
        assertEquals("Options · written before the latest news", label("options", stale = true))
    }
}
