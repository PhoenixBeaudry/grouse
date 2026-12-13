// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The board pinned above the Assistant chat, in the three groups he reads it by. */
internal data class BoardSummary(
    /** Open, awake rows whose next move is his: a decision, a draft, a deadline. */
    val yourCall: List<TaskItem>,
    /** Work the assistant is doing or has finished for him to look at. */
    val working: List<AgentTask>,
    /** Rows he has acted on, now waiting on someone else. */
    val waiting: List<TaskItem>,
)

/** Pure, so the grouping is unit-tested: the board order the server sent is kept. */
internal fun boardSummary(open: List<TaskItem>, handed: List<AgentTask>, nowMs: Long): BoardSummary {
    val awake = open.filter { !it.isSnoozedAt(nowMs) }
    return BoardSummary(
        yourCall = awake.filter { it.waitingSince.isBlank() },
        working = handed.filter { it.state == "running" || it.state == "review" },
        waiting = awake.filter { it.waitingSince.isNotBlank() },
    )
}

/** How many of "Your call" the pinned board shows before "All". */
internal const val BOARD_TOP = 3

/**
 * The compact board at the top of the Assistant chat: three counts, the top of "Your
 * call", and "All" for the full list one tap deeper. Collapsible, because the chat is
 * still the thing being read; the counts stay visible either way.
 */
@Composable
internal fun AssistantBoard(cm: ConnectionManager, onAll: () -> Unit) {
    // The board is read when the chat opens: the rows may be a cached paint until then.
    LaunchedEffect(Unit) { cm.refreshTasks() }
    val board = boardSummary(cm.openTasks.value, cm.handedTasks.value, System.currentTimeMillis())
    var open by rememberSaveable { mutableStateOf(true) }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Count("Your call", board.yourCall.size, Modifier.weight(1f))
                Count("Working on it", board.working.size, Modifier.weight(1f))
                Count("Waiting on them", board.waiting.size, Modifier.weight(1f))
            }
            if (open) {
                board.yourCall.take(BOARD_TOP).forEach { t ->
                    Text(
                        t.title,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { cm.discussItem(t) }
                            .padding(vertical = 4.dp),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onAll) { Text("All") }
                }
            }
        }
    }
}

@Composable
private fun Count(label: String, n: Int, modifier: Modifier) {
    Column(modifier) {
        Text("$n", style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
    }
}
