// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * The per-message stats line reports generation speed, not wall time.
 *
 * goose's elapsedMs covers the whole provider call, so tok/s must divide by
 * elapsedMs - ttftMs (otherwise the first-token wait is counted as generation).
 */
class UsageLineTest {

    private lateinit var was: Locale

    @Before
    fun pinLocale() {
        was = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(was)
    }

    @Test
    fun rateSubtractsTimeToFirstToken() {
        // 120 tokens over 3400ms elapsed with 220ms TTFT -> 120 / 3.18s = 37.7 tok/s.
        val line = usageLine(AcpEvent.MessageUsage(120, 3400, 220, 0.0042))
        assertEquals("37.7 tok/s  ·  120 tokens  ·  TTFT 220ms  ·  $0.0042", line)
    }

    @Test
    fun bogusTtftFallsBackToElapsed() {
        // A missing TTFT (0) leaves the rate unchanged.
        assertEquals("35.3 tok/s  ·  120 tokens", usageLine(AcpEvent.MessageUsage(120, 3400, 0, null)))
        // TTFT >= elapsed cannot yield a negative duration; keep the full elapsed.
        assertEquals("100.0 tok/s  ·  100 tokens  ·  TTFT 1500ms",
            usageLine(AcpEvent.MessageUsage(100, 1000, 1500, null)))
    }
}
