// SPDX-License-Identifier: AGPL-3.0-or-later
package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The pinned board: what counts as needing him now, the three groups, and its one line. */
class BoardSummaryTest {
    private val today = LocalDate.parse("2026-12-13")
    private val now = java.time.Instant.parse("2026-12-13T12:00:00Z").toEpochMilli()

    private fun item(
        id: String,
        waiting: String = "",
        state: String = "open",
        until: String = "",
        due: String = "",
        decision: Decision? = null,
        prepared: Prepared? = null,
    ) = TaskItem(
        id = id, kind = "obligation", state = state, title = id, waitingSince = waiting,
        snoozeUntil = until, dueAt = due, decision = decision, prepared = prepared,
    )

    @Test
    fun onlyRowsThatNeedHimNowAreHisCall() {
        val ask = Decision(id = "d1", question = "Which?", options = emptyList(), state = "open")
        val draft = Prepared(kind = "reply", title = "t", body = "b", hash = "h")
        val board = boardSummary(
            open = listOf(
                item("decision", decision = ask),
                item("draft", prepared = draft),
                item("stale-draft", prepared = draft.copy(stale = true)),
                item("due-soon", due = "2026-12-15"),
                item("due-yesterday", due = "2026-12-12T09:00:00Z"),
                item("long-overdue", due = "2026-10-01"),
                item("far-off", due = "2027-02-01"),
                item("undated"),
                item("waiting", waiting = "2026-12-12T10:00:00Z", due = "2026-12-14"),
                item("asleep", state = "snoozed", until = "2026-12-20T00:00:00Z", decision = ask),
            ),
            handed = listOf(
                AgentTask(id = "t1", title = "draft", state = "running"),
                AgentTask(id = "t2", title = "old", state = "done"),
            ),
            nowMs = now,
            today = today,
        )
        assertEquals(listOf("decision", "draft", "due-soon", "due-yesterday"), board.yourCall.map { it.id })
        assertEquals(listOf("t1"), board.working.map { it.id })
        assertEquals(listOf("waiting"), board.waiting.map { it.id })
        assertEquals("4 need you · 1 in progress · 1 waiting on others", boardLine(board))
    }

    @Test
    fun anEmptyBoardSaysSoAndZeroGroupsAreLeftOut() {
        val empty = BoardSummary(emptyList(), emptyList(), emptyList())
        assertEquals("Nothing needs you", boardLine(empty))
        val onlyWaiting = BoardSummary(emptyList(), emptyList(), listOf(item("w", waiting = "x")))
        assertEquals("1 waiting on others", boardLine(onlyWaiting))
    }
}
