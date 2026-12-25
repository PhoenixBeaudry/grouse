// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import uniffi.grouse_core.TimedGoal
import java.time.Instant
import java.util.Locale

@Composable
internal fun TimedGoalMenu(onDuration: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.Timer, "Set a timed goal")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                "Set a timed goal",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            for ((duration, label) in listOf(
                "30m" to "30 minutes", "1h" to "1 hour", "4h" to "4 hours", "10h" to "10 hours",
            )) {
                DropdownMenuItem(
                    text = { Text(label) },
                    trailingIcon = { Text("/goal $duration", fontFamily = FontFamily.Monospace) },
                    onClick = {
                        open = false
                        onDuration(duration)
                    },
                )
            }
            HorizontalDivider()
            Text(
                "Goose works in rounds, then summarizes. Edit the duration in your draft " +
                    "(1m to 7d). Long runs can use many tokens.",
                Modifier.widthIn(max = 264.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// The server's deadline keeps advancing through sleep and interrupted runs. A pause freezes it.
@Composable
private fun remainingTime(goal: TimedGoal): Long {
    if (goal.status != "running" && goal.status != "interrupted") return goal.remainingSecs.coerceAtLeast(0)
    fun remaining() = (goal.deadline.coerceAtLeast(0) - Instant.now().epochSecond).coerceAtLeast(0)
    var left by remember(goal.deadline) { mutableLongStateOf(remaining()) }
    LaunchedEffect(goal.deadline) {
        while (left > 0) {
            delay(1000)
            left = remaining()
        }
    }
    return left
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalProgress(
    goal: TimedGoal,
    busy: Boolean,
    onPause: () -> Unit,
    onCommand: (String) -> Unit,
    enabled: Boolean = true,
    queuedCount: Int = 0,
) {
    var open by rememberSaveable(goal.objective) { mutableStateOf(false) }
    var clearing by remember(goal.objective, goal.status) { mutableStateOf(false) }
    var pausing by remember(goal.objective, goal.status) { mutableStateOf(false) }
    val left = remainingTime(goal)
    val running = goal.status == "running"
    val complete = goal.status == "completed"
    val canResume = !running && !complete && goal.status != "expired" && left > 0
    val objective = remember(goal.objective) { goal.objective.runText() }
    val status = when {
        goal.status == "expired" || (goal.status == "interrupted" && left == 0L) -> "Time up"
        else -> goal.status.runText().replaceFirstChar { it.uppercase() }
    }
    val clock = String.format(Locale.getDefault(), "%02d:%02d:%02d left", left / 3600, left / 60 % 60, left % 60)
    val caption = if (complete) status else "$status · $clock"
    val duration = maxOf(goal.durationSecs, goal.remainingSecs, 1L)
    val progress = (1f - left.toFloat() / duration).coerceIn(0f, 1f)
    val rounds = if (goal.rounds == 1L) "1 round" else "${goal.rounds} rounds"
    fun submit(command: String) {
        open = false
        onCommand(command)
    }
    fun pause() {
        if (queuedCount > 0 && !pausing) {
            pausing = true
        } else {
            pausing = false
            open = false
            onPause()
        }
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable(onClickLabel = "View goal and checkpoints") { open = true }
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.Timer, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        objective, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "$caption · $rounds", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!complete) {
                        LinearProgressIndicator(
                            progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                    }
                }
                Icon(Icons.Filled.ExpandMore, "Goal details", modifier = Modifier.size(20.dp))
            }
            when {
                running -> IconButton(enabled = enabled && busy, onClick = { pause() }) {
                    Icon(Icons.Filled.Pause, "Pause goal")
                }
                canResume -> IconButton(enabled = enabled && !busy, onClick = { submit("/goal resume") }) {
                    Icon(Icons.Filled.PlayArrow, "Resume goal")
                }
                else -> Spacer(Modifier.width(12.dp))
            }
        }
    }

    if (pausing) {
        AlertDialog(
            onDismissRequest = { pausing = false },
            title = { Text("Pause this goal?") },
            text = {
                val count = if (queuedCount == 1) "1 queued message" else "$queuedCount queued messages"
                Text("Pausing will also discard $count in this chat.")
            },
            confirmButton = {
                TextButton(enabled = enabled && busy, onClick = { pause() }) { Text("Pause and discard") }
            },
            dismissButton = { TextButton(onClick = { pausing = false }) { Text("Keep running") } },
        )
    }
    if (!open) return
    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        onDismissRequest = { open = false },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Timed goal", style = MaterialTheme.typography.titleLarge)
                Text(caption, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = { open = false }) { Icon(Icons.Filled.Close, "Close goal details") }
        }
        LazyColumn(
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SelectionContainer { Text(objective, style = MaterialTheme.typography.bodyLarge) }
                Text(
                    listOf(rounds, goal.phase.runText()).filter { it.isNotBlank() }.joinToString(" · "),
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                goal.reason?.takeIf { it.isNotBlank() }?.let {
                    Text(it.runText(), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
                }
            }
            item {
                if (running) {
                    FilledTonalButton(
                        onClick = { pause() },
                        enabled = enabled && busy, modifier = Modifier.fillMaxWidth(),
                    ) { Text("Pause goal") }
                } else {
                    if (canResume) {
                        Button(
                            onClick = { submit("/goal resume") },
                            enabled = enabled && !busy, modifier = Modifier.fillMaxWidth(),
                        ) { Text("Resume goal") }
                    }
                    if (!complete) {
                        FilledTonalButton(
                            onClick = { submit("/goal finish") },
                            enabled = enabled && !busy, modifier = Modifier.fillMaxWidth(),
                        ) { Text("Finish and summarize") }
                    }
                    TextButton(
                        onClick = { clearing = true },
                        enabled = enabled && !busy, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Clear goal") }
                }
            }
            item {
                Text(
                    "RECENT CHECKPOINTS", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (goal.checkpoints.isEmpty()) {
                item { Text("No checkpoints yet.", style = MaterialTheme.typography.bodyMedium) }
            }
            items(goal.checkpoints.asReversed()) { checkpoint ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val at = remember(checkpoint.at) {
                            runCatching { Instant.ofEpochSecond(checkpoint.at).runTime() }.getOrNull()
                        }
                        Text(
                            listOfNotNull("Round ${checkpoint.round}", checkpoint.phase.runText(), at)
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                        )
                        SelectionContainer { Text(checkpoint.summary.runText(), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }

    if (clearing && !running) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Clear this goal?") },
            text = { Text("This removes the goal and its checkpoints from the chat controls. The conversation stays here.") },
            confirmButton = {
                TextButton(enabled = enabled && !busy, onClick = {
                    clearing = false
                    submit("/goal clear")
                }) { Text("Clear goal", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Keep goal") } },
        )
    }
}
