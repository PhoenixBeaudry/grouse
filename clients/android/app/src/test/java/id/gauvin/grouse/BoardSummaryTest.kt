// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Test

/** The pinned board's three groups, in the server's board order. */
class BoardSummaryTest {
    private fun item(id: String, waiting: String = "", state: String = "open", until: String = "") =
        TaskItem(id = id, kind = "obligation", state = state, title = id, waitingSince = waiting, snoozeUntil = until)

    @Test
    fun rowsSortIntoYourCallWorkingAndWaiting() {
        val now = java.time.Instant.parse("2026-12-13T12:00:00Z").toEpochMilli()
        val board = boardSummary(
            open = listOf(
                item("a"),
                item("w", waiting = "2026-12-12T10:00:00Z"),
                item("asleep", state = "snoozed", until = "2026-12-20T00:00:00Z"),
                item("b"),
            ),
            handed = listOf(
                AgentTask(id = "t1", title = "draft", state = "running"),
                AgentTask(id = "t2", title = "old", state = "done"),
                AgentTask(id = "t3", title = "look", state = "review"),
            ),
            nowMs = now,
        )
        assertEquals(listOf("a", "b"), board.yourCall.map { it.id })
        assertEquals(listOf("t1", "t3"), board.working.map { it.id })
        assertEquals(listOf("w"), board.waiting.map { it.id })
    }
}
