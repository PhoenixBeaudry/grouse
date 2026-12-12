package id.gauvin.grouse

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** A row the user has already acted on is still open; the label is what stops it reading
 *  as one that needs them. */
class WaitingLabelTest {
    private val zone = ZoneId.of("UTC")
    private val now = Instant.parse("2026-12-12T18:00:00Z")

    @Test fun saysSinceWhenInTheSameAgesAsTheOtherStamps() {
        assertEquals("Waiting on them since 17:32", waitingLabel("2026-12-12T17:32:02Z", now, zone))
        assertEquals("Waiting on them since yesterday", waitingLabel("2026-12-11T09:00:00Z", now, zone))
    }

    @Test fun aRowThatIsTheUsersMoveSaysNothing() {
        assertEquals("", waitingLabel("", now, zone))
        assertEquals("", waitingLabel("not a date", now, zone))
    }
}
