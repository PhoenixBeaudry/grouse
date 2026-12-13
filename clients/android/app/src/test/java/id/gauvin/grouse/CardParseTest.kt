// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardParseTest {
    @Test
    fun aCoreCardReadsItsTypeTitleBodyAndIssues() {
        val card = parseCard(
            """{"v":1,"type":"call","id":"crd_1","title":"Sam answered","body":"He can do Tuesday.","at":"","items":[{"id":"itm_s","title":"Book the room"},{"id":"","title":"no id"}]}""",
        )!!
        assertEquals("call", card.type)
        assertEquals("Sam answered", card.title)
        assertEquals("He can do Tuesday.", card.body)
        assertEquals(listOf(CardItemRef("itm_s", "Book the room")), card.items)
    }

    @Test
    fun noCardOrAnUnreadableOneDrawsAsText() {
        assertNull(parseCard(""))
        assertNull(parseCard("not json"))
        assertNull(parseCard("[1,2]"))
    }
}
