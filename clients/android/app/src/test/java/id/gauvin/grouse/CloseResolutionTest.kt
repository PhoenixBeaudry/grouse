// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Test

class CloseResolutionTest {
    @Test
    fun aChipANoteOrBothBecomeTheResolution() {
        assertEquals("", closeResolution(null, "  "))
        assertEquals("Just a notification", closeResolution("Just a notification", ""))
        assertEquals("they paid it", closeResolution(null, " they paid it "))
        assertEquals("Not mine — Sam has it", closeResolution("Not mine", "Sam has it"))
    }

    @Test
    fun theChipsAreTheFourTheServerCounts() {
        assertEquals(
            listOf("Not mine", "Already handled", "Just a notification", "Spam or marketing"),
            NOT_REAL_REASONS,
        )
    }
}
