// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private suspend fun GooseSessionState.awaitTeam() {
    val outstanding = pending ?: return
    val completed = withTimeoutOrNull(20_000) {
        snapshotFlow { pending }.first { it == null }
        true
    }
    if (completed == null) receive(outstanding, null, "Agents took too long to respond.")
}

/** Refresh the roster only in a visible chat. One active request across the roster and all
 * worker details keeps slow replies from overwriting another selection's activity. */
@Composable
internal fun TeamWorkspace(cm: ConnectionManager, open: Boolean, onDismiss: () -> Unit) {
    val sid = cm.currentSession.value
    if (sid == null) {
        if (open) ActivitySheet(cm, onDismiss)
        return
    }
    val goose = cm.goose
    var selected by rememberSaveable(sid, open) { mutableStateOf<String?>(null) }
    val query = TeamQuery(sid, selected)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val ready = cm.chatReady
    val busy = cm.busy.value || cm.observing
    val snapshot = cm.teamSnapshot
    val unsupported = snapshot?.unsupported == true
    LaunchedEffect(lifecycle, ready, query, busy, open, goose.refresh, unsupported) {
        if (!ready || unsupported) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var failures = 0
            goose.display(sid)
            goose.awaitTeam()
            while (cm.requestTeam(query)) {
                goose.awaitTeam()
                val result = goose.snapshot(sid)
                val wait = teamRefreshDelayMs(result, busy, open, failures) ?: break
                failures = if (result?.error == null) 0 else failures + 1
                delay(wait)
            }
        }
    }
    val cancelling = goose.cancelling
    LaunchedEffect(cancelling) {
        if (cancelling != null) {
            delay(20_000)
            goose.cancelResult(cancelling, "No cancellation confirmation. Check the latest job status before retrying.")
        }
    }
    if (!open) return
    if (unsupported || (!ready && snapshot == null)) {
        ActivitySheet(cm, onDismiss)
        return
    }
    key(sid) {
        TeamPanel(
            team = snapshot?.forWorker(selected),
            sessionId = sid,
            onCancelJob = { cm.cancelCompute(sid, it) },
            cancellingJob = goose.cancelling?.takeIf { it.sessionId == sid }?.jobId,
            cancelError = goose.cancelError,
            selectedWorkerId = selected,
            onSelect = { selected = it },
            onSteer = { workerId, text -> cm.controlWorker(sid, workerId, text) },
            onStop = { workerId -> cm.controlWorker(sid, workerId, null) },
            onDismiss = onDismiss,
            error = if (ready) snapshot?.error else "Waiting to reconnect. Showing the last known activity.",
            onRefresh = goose::refreshTeam,
            enabled = ready,
            observing = cm.observing,
            steerAcknowledgement = goose.steerAcknowledgement(query),
            loadingActivity = selected != null && snapshot?.query?.workerId != selected &&
                snapshot?.error == null && ready,
        )
    }
}

@Composable
internal fun GoalAndRecovery(cm: ConnectionManager, draftEmpty: Boolean, onDraft: (String) -> Unit) {
    val sid = cm.currentSession.value ?: return
    val goal = cm.goose.goal(sid)
    val interruption = cm.goose.interruption(sid)
    key(sid) {
        val control = cm.goose.control(sid)
        if (control != null && cm.observing) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            control.mode == "available" -> "View only. Control is available."
                            control.canClaim -> "View only. Another device has control."
                            else -> "View only until this run ends."
                        },
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    )
                    if (control.canClaim) {
                        TextButton(enabled = cm.chatReady, onClick = { cm.takeControl(sid, control) }) {
                            Text("Take control")
                        }
                    }
                }
            }
        }
        if (interruption != null && !cm.busy.value) {
            var showDetails by rememberSaveable(interruption.runId) { mutableStateOf(false) }
            if (showDetails) {
                val started = runCatching { Instant.ofEpochSecond(interruption.startedAt).runTime() }
                    .getOrElse { interruption.startedAt.toString() }
                val backend = ConnectionManager.roamPeer(sid) ?: cm.store.host
                AlertDialog(
                    title = { Text("Interrupted run") },
                    text = {
                        SelectionContainer {
                            Column {
                                Text(interruptedRunTitle(interruption.reason), style = MaterialTheme.typography.titleSmall)
                                Text("Server · ${backend.runText()}", Modifier.padding(top = 12.dp))
                                Text("Started · $started")
                                Text("Session · ${sid.runText()}")
                                Text("Run · ${interruption.runId.runText()}")
                            }
                        }
                    },
                    onDismissRequest = { showDetails = false },
                    confirmButton = { TextButton(onClick = { showDetails = false }) { Text("Close") } },
                )
            }
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Row(Modifier.padding(12.dp)) {
                    Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(interruptedRunTitle(interruption.reason), style = MaterialTheme.typography.titleSmall)
                        Text("Check saved progress before continuing.", style = MaterialTheme.typography.bodySmall)
                        if (cm.queuedCount.value > 0) {
                            Text("Review queued messages before restarting.", style = MaterialTheme.typography.bodySmall)
                        }
                        if (!cm.observing && draftEmpty && (goal == null || goal.status == "completed")) {
                            TextButton(
                                onClick = {
                                    onDraft("Review the saved progress and current files. Continue unfinished work. " +
                                        "Ask me before repeating any action with external effects.")
                                },
                                modifier = Modifier.align(Alignment.End),
                            ) { Text("Draft continuation") }
                        }
                    }
                    IconButton(onClick = { showDetails = true }) {
                        Icon(Icons.Filled.Info, contentDescription = "Interrupted run details")
                    }
                }
            }
        }
        if (goal != null) {
            GoalProgress(
                goal = goal,
                busy = cm.busy.value,
                onPause = { cm.goalCommand(sid, "/goal pause") },
                onCommand = { cm.goalCommand(sid, it) },
                enabled = cm.chatReady && !cm.observing,
                queuedCount = cm.queuedCount.value,
            )
        }
    }
}

@Composable
internal fun QuestionDeadline(expiresAt: Long) {
    fun remaining() = ((expiresAt - android.os.SystemClock.elapsedRealtime() + 999) / 1_000).coerceAtLeast(0)
    val seconds by produceState(remaining(), expiresAt) {
        while (true) {
            value = remaining()
            if (value == 0L) break
            delay(1_000L)
        }
    }
    Text(
        if (seconds > 0) "Time to answer · %d:%02d".format(seconds / 60, seconds % 60) else "Time expired",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun QuestionAnswer(question: AgentQuestion, value: String, onChange: (String) -> Unit) {
    question.workerId?.let {
        Text("Agent · ${it.runText()}", style = MaterialTheme.typography.labelMedium)
    }
    Text(
        question.rationale.runText(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    question.options.forEachIndexed { index, option ->
        FilterChip(
            selected = option == value,
            onClick = { onChange(if (option == value) "" else option) },
            label = {
                Column(Modifier.padding(vertical = 4.dp)) {
                    if (index == 0) Text("Recommended", style = MaterialTheme.typography.labelSmall)
                    Text(option.runText(), style = MaterialTheme.typography.bodyMedium)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text("Your answer") },
        placeholder = { if (question.options.isNotEmpty()) Text("Choose above or write your own") },
        maxLines = 5,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}
