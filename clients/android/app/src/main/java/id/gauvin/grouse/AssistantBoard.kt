// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** The board pinned above the Assistant chat, in the three groups he reads it by. */
internal data class BoardSummary(
    /** Rows that need him NOW (see [needsYou]); the rest of the board is behind "All". */
    val yourCall: List<TaskItem>,
    /** Work the assistant is doing or has finished for him to look at. */
    val working: List<AgentTask>,
    /** Rows he has acted on, now waiting on someone else. */
    val waiting: List<TaskItem>,
)

/** How far either side of today a due date makes a row "now". Older overdue rows are
 *  mostly stale obligations; they stay on the full list, not in the count. */
internal const val DUE_PAST_DAYS = 2L
internal const val DUE_AHEAD_DAYS = 3L

/** `due_at` as a date: a bare date, an offset datetime or a naive one. */
internal fun dueDate(iso: String): LocalDate? {
    if (iso.isBlank()) return null
    return runCatching { LocalDate.parse(iso.take(10)) }
        .recoverCatching { java.time.OffsetDateTime.parse(iso).toLocalDate() }
        .getOrNull()
}

/** A row needs him now when it asks him something (an open decision), has his reply
 *  ready (current prepared work), or falls due within a few days of [today]. */
internal fun needsYou(t: TaskItem, today: LocalDate): Boolean {
    if (t.decision?.state == "open") return true
    val p = t.prepared
    if (p != null && p.state == "ready" && !p.stale) return true
    val due = dueDate(t.dueAt) ?: return false
    return !due.isBefore(today.minusDays(DUE_PAST_DAYS)) && !due.isAfter(today.plusDays(DUE_AHEAD_DAYS))
}

/** Pure, so the grouping is unit-tested: the board order the server sent is kept. */
internal fun boardSummary(
    open: List<TaskItem>,
    handed: List<AgentTask>,
    nowMs: Long,
    today: LocalDate = LocalDate.now(),
): BoardSummary {
    val awake = open.filter { !it.isSnoozedAt(nowMs) }
    return BoardSummary(
        yourCall = awake.filter { it.waitingSince.isBlank() && needsYou(it, today) },
        working = handed.filter { it.state == "running" || it.state == "review" },
        waiting = awake.filter { it.waitingSince.isNotBlank() },
    )
}

/** The one line the board collapses to: only the groups that have something in them. */
internal fun boardLine(b: BoardSummary): String {
    val parts = listOfNotNull(
        "${b.yourCall.size} need you".takeIf { b.yourCall.isNotEmpty() },
        "${b.working.size} in progress".takeIf { b.working.isNotEmpty() },
        "${b.waiting.size} waiting on others".takeIf { b.waiting.isNotEmpty() },
    )
    return if (parts.isEmpty()) "Nothing needs you" else parts.joinToString(" · ")
}

/** How many of "Your call" the expanded board lists. */
internal const val BOARD_TOP = 3

/**
 * The board at the top of the Assistant chat: ONE slim line by default (what needs him,
 * what is in progress, what is waiting on others, and "All"). Tapping the line lists the
 * rows that need him; "All" opens the full list. Kept small on purpose: the chat is what
 * is being read.
 */
@Composable
internal fun AssistantBoard(cm: ConnectionManager, onAll: () -> Unit) {
    // The board is read when the chat opens: the rows may be a cached paint until then.
    LaunchedEffect(Unit) { cm.refreshTasks() }
    val board = boardSummary(cm.openTasks.value, cm.handedTasks.value, System.currentTimeMillis())
    var open by rememberSaveable { mutableStateOf(false) }
    val expandable = board.yourCall.isNotEmpty()
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(enabled = expandable) { open = !open }
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    boardLine(board),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (board.yourCall.isNotEmpty()) FontWeight.Medium else FontWeight.Normal,
                    color = if (board.yourCall.isNotEmpty()) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (expandable) {
                    Icon(
                        if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (open) "collapse" else "expand",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    "All",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onAll).padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            if (open && expandable) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp)) {
                    board.yourCall.take(BOARD_TOP).forEach { t ->
                        Text(
                            t.title,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                                .clickable { cm.discussItem(t) }
                                .padding(vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}
