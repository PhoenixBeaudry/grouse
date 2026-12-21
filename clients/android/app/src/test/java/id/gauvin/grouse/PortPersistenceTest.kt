// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Test

/** The saved connection port (grouse#100): a user's explicit 3284 or 3285 must survive a
 *  cold start unchanged. Only an unset port takes the hosted wss default of 443. */
class PortPersistenceTest {
    @Test
    fun `explicitly saved ports are returned verbatim`() {
        assertEquals("3284", portOrDefault("3284"))
        assertEquals("3285", portOrDefault("3285"))
        assertEquals("443", portOrDefault("443"))
    }

    @Test
    fun `an unset port falls back to the wss default`() {
        assertEquals("443", portOrDefault(null))
    }
}
