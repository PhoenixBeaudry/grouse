// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.gauvin.grouse.ui.theme.statusColors
import uniffi.grouse_core.AgentActivity
import uniffi.grouse_core.AgentTeam
import uniffi.grouse_core.AgentWorker
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// Keep directional overrides in tool output from reordering surrounding labels or file extensions.
private val directionalControls = Regex("[\u061C\u200E\u200F\u202A-\u202E\u2066-\u2069]")
internal fun String.runText() = replace(directionalControls) { "\\u%04X".format(it.value[0].code) }

internal fun Instant.runTime(): String {
    val local = atZone(ZoneId.systemDefault())
    val format = if (local.toLocalDate() == LocalDate.now()) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM)
    } else {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
    }
    return format.format(local)
}

private fun String.localTime() = runCatching { Instant.parse(this).runTime() }.getOrElse { runText() }

internal fun AgentWorker.isActive(): Boolean = when (status) {
    "running", "queued", "waiting", "blocked" -> true
    else -> false
}

// A blocked worker can still start. A blocked outcome, even on a completed worker, is final.
private val AgentWorker.state: String
    get() = when (status) {
        "blocked" -> "pending"
        "completed" -> outcome ?: "unverified"
        "failed" -> if (outcome == "blocked") "blocked" else status
        else -> status
    }

private val AgentWorker.needsAttention: Boolean
    get() = when (state) {
        "waiting", "interrupted", "partial", "blocked", "failed" -> true
        else -> false
    }

@Composable
private fun WorkerStatus(worker: AgentWorker) {
    val colors = MaterialTheme.colorScheme
    val (icon, tint) = when (worker.state) {
        "succeeded" -> Icons.Filled.CheckCircle to MaterialTheme.statusColors.online
        "running" -> Icons.Filled.PlayCircle to colors.primary
        "queued", "pending" -> Icons.Filled.Schedule to colors.onSurfaceVariant
        "waiting" -> Icons.Filled.Help to colors.tertiary
        "interrupted" -> Icons.Filled.PauseCircle to colors.tertiary
        "partial" -> Icons.Filled.Warning to colors.tertiary
        "blocked", "failed" -> Icons.Filled.ErrorOutline to colors.error
        "cancelled" -> Icons.Filled.Cancel to colors.onSurfaceVariant
        else -> Icons.Filled.HelpOutline to colors.onSurfaceVariant
    }
    val label = when (worker.state) {
        "pending" -> "Waiting on dependencies"
        "unverified" -> "Finished · unverified"
        else -> worker.state.runText().replaceFirstChar { it.uppercase() }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, modifier = Modifier.size(16.dp), tint = tint)
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TeamPanel(
    team: AgentTeam?,
    sessionId: String,
    onCancelJob: (String) -> Unit,
    cancellingJob: String?,
    cancelError: String?,
    selectedWorkerId: String?,
    onSelect: (String?) -> Unit,
    onSteer: (String, String) -> Unit,
    onStop: (String) -> Unit,
    onDismiss: () -> Unit,
    error: String? = null,
    onRefresh: () -> Unit = {},
    enabled: Boolean = true,
    observing: Boolean = false,
    steerAcknowledgement: Int = 0,
    loadingActivity: Boolean = false,
) {
    val workers = team?.workers.orEmpty()
    val compute = team?.compute
    var resourcesSelected by rememberSaveable(sessionId, compute != null) {
        mutableStateOf(compute != null && workers.isEmpty())
    }
    val receipts = team?.effects.orEmpty()
    var receiptsSelected by rememberSaveable(sessionId, receipts.isEmpty()) {
        mutableStateOf(workers.isEmpty() && compute == null && receipts.isNotEmpty())
    }
    val showReceipts = receiptsSelected && receipts.isNotEmpty()
    val resources = compute != null && resourcesSelected && !showReceipts
    val canControl = enabled && !observing && error == null
    val worker = workers.find { it.id == selectedWorkerId }
    val roster = rememberLazyListState()
    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        onDismissRequest = onDismiss,
        dragHandle = null,
    ) {
        BackHandler(enabled = selectedWorkerId != null) { onSelect(null) }
        Column(Modifier.fillMaxHeight()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectedWorkerId != null) {
                    IconButton(onClick = { onSelect(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "All agents") }
                } else {
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        worker?.title?.runText()?.ifBlank { "Agent" } ?: if (compute == null) "Agents" else "Background work",
                        modifier = Modifier.semantics { heading() },
                        style = if (worker == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (worker != null) {
                        WorkerStatus(worker)
                    } else if (workers.isNotEmpty()) {
                        val active = workers.count { it.isActive() }
                        val done = workers.count { it.state == "succeeded" }
                        val attention = workers.count { it.needsAttention }
                        Text(
                            "$active active · $done succeeded" + if (attention > 0) " · $attention to review" else "",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onRefresh, enabled = enabled) { Icon(Icons.Filled.Refresh, "Refresh background work") }
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Close background work") }
            }
            if (!error.isNullOrBlank()) {
                Surface(color = MaterialTheme.colorScheme.errorContainer) {
                    Text(
                        error.runText(), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if ((compute != null || receipts.isNotEmpty()) && selectedWorkerId == null) {
                val tab = when {
                    showReceipts -> if (compute == null) 1 else 2
                    resources -> 1
                    else -> 0
                }
                TabRow(selectedTabIndex = tab) {
                    Tab(
                        selected = tab == 0,
                        onClick = {
                            resourcesSelected = false
                            receiptsSelected = false
                        },
                        text = { Text("Agents") },
                    )
                    if (compute != null) {
                        val jobs = compute.jobs.count { it.activeJob() }
                        Tab(
                            selected = resources,
                            onClick = {
                                resourcesSelected = true
                                receiptsSelected = false
                            },
                            text = { Text(if (jobs == 0) "Resources" else "Resources ($jobs)") },
                        )
                    }
                    if (receipts.isNotEmpty()) {
                        Tab(selected = showReceipts, onClick = { receiptsSelected = true }, text = { Text("Receipts") })
                    }
                }
            }
            when {
                team == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (error.isNullOrBlank()) CircularProgressIndicator()
                }
                selectedWorkerId != null && worker == null -> EmptyTeamMessage("Agent unavailable. Return to all agents to choose another.")
                worker != null -> key(worker.id) {
                    WorkerDetails(
                        worker, team, canControl, onSelect, onSteer, onStop,
                        steerAcknowledgement, loadingActivity,
                    )
                }
                showReceipts -> LazyColumn(
                    contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Text("Recent tool calls", style = MaterialTheme.typography.titleMedium)
                        Text("Check unknown outcomes before retrying.", style = MaterialTheme.typography.bodySmall)
                    }
                    items(receipts) { receipt ->
                        val owner = receipt.workerId?.let { id -> workers.find { it.id == id }?.title ?: id }
                        SelectionContainer {
                            Column {
                                Text(
                                    receipt.tool.runText() + " · " + receipt.state.runText(),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(owner?.runText() ?: "Coordinator", style = MaterialTheme.typography.bodyMedium)
                                Text("Call · " + receipt.callId.runText(), style = MaterialTheme.typography.bodySmall)
                                receipt.jobId?.let { Text("Job · " + it.runText(), style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
                resources && compute != null -> ComputePanel(
                    compute, workers, sessionId, canControl, cancellingJob, cancelError, onCancelJob,
                )
                workers.isEmpty() -> EmptyTeamMessage("Agents will appear here when Goose delegates work in this chat.")
                else -> {
                    // Keep active work at the top, newest first within each group.
                    val ordered = workers.asReversed().sortedBy {
                        when {
                            it.status == "waiting" -> 0
                            it.isActive() -> 1
                            it.needsAttention -> 2
                            else -> 3
                        }
                    }
                    LazyColumn(
                        state = roster,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (team.rosterTruncated || (team.truncated && !team.activityTruncated)) {
                            val total = team.workerTotal
                            val label = if (total > workers.size.toULong()) "Showing %d of %s agents.".format(workers.size, total)
                                else "Showing recent agents."
                            item { Text(label, style = MaterialTheme.typography.bodySmall) }
                        }
                        items(ordered, key = { it.id }) { agent ->
                            WorkerCard(agent, workers.find { it.id == agent.parentId }) { onSelect(agent.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyTeamMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WorkerCard(worker: AgentWorker, parent: AgentWorker?, onOpen: () -> Unit) {
    Surface(
        onClick = onOpen, shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                WorkerStatus(worker)
                Text(
                    worker.title.runText().ifBlank { "Agent" }, style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val detail = listOfNotNull(
                    worker.role, worker.activeTool,
                    parent?.let { "From ${it.title}" },
                    worker.dependsOn.size.takeIf { it > 0 }?.let { if (it == 1) "1 dependency" else "$it dependencies" },
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (detail.isNotBlank()) {
                    Text(
                        detail.runText(), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                worker.result?.takeIf { it.isNotBlank() }?.let {
                    Text(it.runText(), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ColumnScope.WorkerDetails(
    worker: AgentWorker,
    team: AgentTeam,
    enabled: Boolean,
    onSelect: (String?) -> Unit,
    onSteer: (String, String) -> Unit,
    onStop: (String) -> Unit,
    steerAcknowledgement: Int,
    loadingActivity: Boolean,
) {
    val result = worker.result?.takeIf { it.isNotBlank() }
    val tabs = listOfNotNull("Activity", "Assignment", result?.let { "Result" })
    var tab by rememberSaveable { mutableIntStateOf(if (result != null && !worker.isActive()) 2 else 0) }
    val current = if (tab in tabs.indices) tab else 0
    val tools = if (worker.toolCount == 1L) "1 tool call" else "${worker.toolCount} tool calls"
    val tokens = NumberFormat.getIntegerInstance().format(worker.tokens)
    Text(
        listOfNotNull(tools, "$tokens tokens", worker.activeTool).joinToString(" · ").runText(),
        Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    TabRow(selectedTabIndex = current) {
        tabs.forEachIndexed { index, title ->
            Tab(selected = current == index, onClick = { tab = index }, text = { Text(title) })
        }
    }
    val tabState = rememberSaveableStateHolder()
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopStart) {
        tabState.SaveableStateProvider(current) {
            when (current) {
                0 -> if (loadingActivity) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                } else {
                    ActivityFeed(team)
                }
                1 -> Assignment(worker, team.workers, onSelect)
                else -> LazyColumn(contentPadding = PaddingValues(20.dp)) {
                    item {
                        WorkerStatus(worker)
                        Spacer(Modifier.height(12.dp))
                        SelectionContainer { Text(result.orEmpty().runText(), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }
    if (worker.canSteer || worker.canCancel) WorkerControls(worker, enabled, onSteer, onStop, steerAcknowledgement)
}

@Composable
private fun Assignment(worker: AgentWorker, workers: List<AgentWorker>, onSelect: (String?) -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { Field("Task", worker.title) }
        item {
            Field(
                "Agent",
                listOf(worker.role, if (worker.external) "External" else "Goose", if (worker.background) "Background" else "Foreground")
                    .filter { it.isNotBlank() }.joinToString(" · "),
            )
        }
        val model = listOf(worker.provider, worker.model).filter { it.isNotBlank() }.joinToString(" / ")
        if (model.isNotBlank()) item { Field("Model", model) }
        item { Field("Worker status", worker.status.replaceFirstChar { it.uppercase() }) }
        worker.outcome?.let { outcome -> item { Field("Task outcome", outcome.replaceFirstChar { it.uppercase() }) } }
        if (worker.acceptance.isNotBlank()) item { Field("Acceptance checks", worker.acceptance) }
        worker.note?.takeIf { it.isNotBlank() }?.let { note -> item { Field("Note", note) } }
        item {
            Section("Delegated by")
            val parent = workers.find { it.id == worker.parentId }
            if (parent == null) Text("Coordinator") else RelatedAgent(parent) { onSelect(parent.id) }
        }
        if (worker.dependsOn.isNotEmpty()) {
            item {
                Section("Depends on")
                for (id in worker.dependsOn) {
                    val dependency = workers.find { it.id == id }
                    if (dependency != null) RelatedAgent(dependency) { onSelect(id) }
                    else Text(id.runText(), fontFamily = FontFamily.Monospace)
                }
            }
        }
        if (worker.files.isNotEmpty()) item { Field("Files", worker.files.joinToString("\n"), code = true) }
        item { Field("Created", worker.createdAt.localTime()) }
        item { Field("Updated", worker.updatedAt.localTime()) }
        item { Field("Session", worker.id, code = true) }
    }
}

@Composable
private fun Section(label: String) {
    Text(
        label.uppercase(), Modifier.padding(bottom = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium,
    )
}

@Composable
private fun Field(label: String, value: String, code: Boolean = false) {
    Section(label)
    SelectionContainer {
        Text(value.runText(), style = MaterialTheme.typography.bodyMedium, fontFamily = if (code) FontFamily.Monospace else null)
    }
}

@Composable
private fun RelatedAgent(worker: AgentWorker, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(worker.title.runText(), style = MaterialTheme.typography.bodyMedium)
                WorkerStatus(worker)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "View agent")
        }
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun ActivityFeed(team: AgentTeam) {
    if (team.activity.isEmpty()) {
        EmptyTeamMessage("No activity yet.")
        return
    }
    val list = rememberLazyListState()
    var following by rememberSaveable { mutableStateOf(true) }
    // A full rolling window changes its newest id without changing its size. While the reader
    // is following, re-pin after that swap, a growing row or a viewport resize.
    LaunchedEffect(list, team.activity.last().id, following) {
        if (!following) return@LaunchedEffect
        snapshotFlow {
            val layout = list.layoutInfo
            Triple(layout.totalItemsCount, layout.viewportSize.height, layout.visibleItemsInfo.firstOrNull { it.index == 0 }?.size)
        }.collect {
            if (!list.isScrollInProgress) list.scrollToItem(0)
        }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { moving ->
            if (!moving) following = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = list,
            reverseLayout = true,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Top),
        ) {
            items(team.activity.asReversed(), key = { it.id }) { ActivityRow(it) }
            if (team.activityTruncated || (team.truncated && !team.rosterTruncated)) item {
                Text("Showing recent activity.", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (!following) {
            SmallFloatingActionButton(
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                onClick = { following = true },
            ) { Icon(Icons.Filled.ArrowDownward, "Jump to latest activity") }
        }
    }
}

@Composable
private fun ActivityRow(activity: AgentActivity) {
    val (icon, label) = when (activity.kind) {
        "user" -> Icons.Filled.Person to "Instruction"
        "assistant" -> Icons.Filled.SmartToy to "Agent"
        "tool" -> Icons.Filled.Terminal to "Tool"
        "result" -> Icons.Filled.Description to "Result"
        "error" -> Icons.Filled.ErrorOutline to "Error"
        "approval" -> Icons.Filled.Lock to "Approval"
        else -> Icons.Filled.Info to "Update"
    }
    val color = when (activity.kind) {
        "error" -> MaterialTheme.colorScheme.error
        "approval" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    val code = activity.kind == "tool" || activity.kind == "result"
    val callId = activity.toolCallId?.takeIf { it.isNotBlank() }
    var showId by rememberSaveable(activity.id) { mutableStateOf(false) }
    var expanded by rememberSaveable(activity.id) { mutableStateOf(false) }
    var clipped by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val details = if (callId == null) Modifier else Modifier
            .clickable(onClickLabel = if (showId) "Hide tool call ID" else "Show tool call ID") { showId = !showId }
            .heightIn(min = 48.dp)
        Row(
            Modifier.fillMaxWidth().then(details), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
            Text(
                listOfNotNull(label, activity.toolName).joinToString(" · ").runText(),
                Modifier.weight(1f), color = color, style = MaterialTheme.typography.labelLarge,
            )
            Text(
                remember(activity.timestamp) { activity.timestamp.localTime() },
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (callId != null) {
                Icon(if (showId) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(20.dp))
            }
        }
        if (showId && callId != null) Field("Tool call ID", callId, code = true)
        SelectionContainer {
            Text(
                remember(activity.text) { activity.text.runText() },
                style = if (code) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                fontFamily = if (code) FontFamily.Monospace else null,
                maxLines = if (code && !expanded) 5 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) clipped = it.hasVisualOverflow },
            )
        }
        if (code && (clipped || expanded)) {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show less" else "Show full output") }
        }
    }
}

@Composable
private fun WorkerControls(
    worker: AgentWorker,
    enabled: Boolean,
    onSteer: (String, String) -> Unit,
    onStop: (String) -> Unit,
    steerAcknowledgement: Int,
) {
    var stopping by remember { mutableStateOf(false) }
    var steering by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(steerAcknowledgement) {
        if (steerAcknowledgement > 0) {
            if (draft == submitted) draft = ""
            submitted = null
        }
    }
    HorizontalDivider()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
    ) {
        if (worker.canCancel) {
            TextButton(
                enabled = enabled, onClick = { stopping = true },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Stop agent") }
        }
        if (worker.canSteer) {
            FilledTonalButton(enabled = enabled, onClick = { steering = true }) { Text("Send guidance") }
        }
    }
    if (stopping && worker.canCancel) {
        AlertDialog(
            onDismissRequest = { stopping = false },
            title = { Text("Stop this agent?") },
            text = { Text(worker.title.runText()) },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    onClick = {
                        stopping = false
                        onStop(worker.id)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Stop agent") }
            },
            dismissButton = { TextButton(onClick = { stopping = false }) { Text("Keep running") } },
        )
    }
    if (steering && worker.canSteer) {
        val tooLong = draft.trim().toByteArray().size > 8192
        AlertDialog(
            onDismissRequest = { steering = false },
            title = { Text("Send guidance") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(worker.title.runText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Instruction for this agent") },
                        minLines = 2, maxLines = 6,
                        isError = tooLong,
                        supportingText = { if (tooLong) Text("Use 8,192 bytes or less.") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = enabled && draft.isNotBlank() && !tooLong,
                    onClick = {
                        steering = false
                        submitted = draft
                        onSteer(worker.id, draft.trim())
                    },
                ) { Text("Send") }
            },
            dismissButton = { TextButton(onClick = { steering = false }) { Text("Cancel") } },
        )
    }
}
