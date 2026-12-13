// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Test

/** The phone must spell an issue chat's label exactly as the core does, or the panel
 *  above an issue chat never finds its item. Cases are the core's own
 *  (`tasks::issue_tests::an_issue_label_is_in_the_maps_own_spelling`). */
class IssueLabelTest {
    @Test
    fun theLabelMatchesTheCoreSpelling() {
        assertEquals("issue-itm-20261213t1854-7f3a9c", issueLabel("itm_20261213T1854_7f3a9c"))
        assertEquals("issue-itm-x-y", issueLabel("  itm__x--y_ "))
    }
}
