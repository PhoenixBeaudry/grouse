// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.gauvin.grouse.ui.theme.statusColors
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.delay
import uniffi.grouse_core.AgentWorker
import uniffi.grouse_core.ComputeJob
import uniffi.grouse_core.ComputeSample
import uniffi.grouse_core.ComputeSnapshot

internal fun ComputeJob.activeJob() = state == "queued" || state == "running"

internal fun orderedJobs(jobs: List<ComputeJob>): List<ComputeJob> = jobs.sortedWith(
    compareBy<ComputeJob> { when (it.state) { "running" -> 0; "queued" -> 1; else -> 2 } }
        .thenBy { if (it.state == "queued") it.position ?: Long.MAX_VALUE else 0L }
        .thenByDescending { it.endedAt ?: it.startedAt ?: it.queuedAt },
)

internal fun jobOwner(sessionId: String, job: ComputeJob, workers: List<AgentWorker>): String {
    val wireId = ConnectionManager.roamPeer(sessionId)?.let { sessionId.removePrefix("roam:$it:") } ?: sessionId
    if (job.sessionId == wireId || job.sessionId == sessionId) return "Coordinator"
    return (workers.find { it.id == job.sessionId }?.title?.takeIf(String::isNotBlank)
        ?: "Agent ${job.sessionId}").runText()
}

internal fun computeMemory(mib: Long): String = when {
    mib < 0 -> "Unknown"
    mib < 1024 -> "$mib MiB"
    else -> String.format(Locale.getDefault(), "%.1f GiB", mib / 1024.0)
}

internal fun usageFraction(used: Long, total: Long): Float =
    if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f

internal fun elapsedJobTime(job: ComputeJob, now: Long): String {
    val started = job.startedAt ?: job.queuedAt
    val end = job.endedAt ?: now.takeIf { job.activeJob() } ?: return "—"
    val seconds = (end - started).coerceAtLeast(0)
    val time = when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds / 3600}h ${seconds / 60 % 60}m"
    }
    return if (job.startedAt == null) "$time in queue" else time
}

@Composable
internal fun ComputePanel(
    compute: ComputeSnapshot,
    workers: List<AgentWorker>,
    sessionId: String,
    enabled: Boolean,
    cancelling: String?,
    cancelError: String?,
    onCancel: (String) -> Unit,
) {
    var expandedId by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    var confirmingId by remember(sessionId, enabled) { mutableStateOf<String?>(null) }
    val jobs = remember(compute.jobs) { orderedJobs(compute.jobs) }
    val queue = jobs.count { it.state == "queued" }
    val running = jobs.count { it.state == "running" }
    val active = queue + running
    val now by produceState(Instant.now().epochSecond, enabled, active > 0) {
        while (enabled && active > 0) {
            value = Instant.now().epochSecond
            delay(1_000L)
        }
    }
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { MachineUsage(compute) }
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("This chat", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text("$running running · $queue queued", style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant)
            }
        }
        if (!cancelError.isNullOrBlank()) item {
            Text(cancelError.runText(), color = colors.error, style = MaterialTheme.typography.bodySmall)
        }
        if (jobs.isEmpty()) item {
            Text(
                "No jobs in this chat. The hardware totals include other work on the server.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            )
        }
        items(jobs, key = { it.id }) { job ->
            val expanded = expandedId == job.id
            JobCard(
                job = job, owner = jobOwner(sessionId, job, workers), now = now,
                expanded = expanded, onExpand = { expandedId = if (expanded) null else job.id },
                enabled = enabled && cancelling == null, stopping = cancelling == job.id,
                onStop = { confirmingId = job.id },
            )
        }
    }
    // Resolve against the latest snapshot so a completion while the dialog is open cannot be cancelled.
    jobs.firstOrNull { it.id == confirmingId && it.activeJob() }?.let { job ->
        val queued = job.state == "queued"
        AlertDialog(
            onDismissRequest = { confirmingId = null },
            title = { Text(if (queued) "Remove queued job?" else "Stop this job?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(job.label.runText(), style = MaterialTheme.typography.titleMedium)
                    Text(jobOwner(sessionId, job, workers), color = colors.onSurfaceVariant)
                    Text(if (queued) "This job will be removed from the queue." else
                        "This stops the job and its child processes. Unsaved results may be lost.")
                }
            },
            dismissButton = { TextButton(onClick = { confirmingId = null }) { Text("Keep job") } },
            confirmButton = {
                TextButton(
                    enabled = enabled && cancelling == null,
                    onClick = { confirmingId = null; onCancel(job.id) },
                ) {
                    Text(if (queued) "Remove job" else "Stop job", color = colors.error)
                }
            },
        )
    }
}

@Composable
private fun MachineUsage(compute: ComputeSnapshot) {
    val colors = MaterialTheme.colorScheme
    val text = MaterialTheme.typography
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Dns, null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Text(
                    compute.host.runText().ifBlank { "Server resources" },
                    style = text.titleMedium, modifier = Modifier.semantics { heading() },
                )
            }
            val gpu = compute.gpu
            if (gpu != null) {
                Text(gpu.name.runText(), style = text.bodyMedium)
                UsageBar("VRAM", gpu.usedMib, gpu.totalMib, colors.primary)
                Text(
                    (if (gpu.busy) "GPU busy" else "GPU available") + " · ${gpu.utilizationPct.toInt()}% utilization",
                    color = colors.onSurfaceVariant, style = text.bodySmall,
                )
            } else {
                Text("No GPU reported", style = text.bodySmall, color = colors.onSurfaceVariant)
            }
            HorizontalDivider()
            UsageBar(
                "RAM", (compute.ramTotalMib - compute.ramAvailableMib).coerceAtLeast(0),
                compute.ramTotalMib, colors.tertiary,
            )
            val pressure = String.format(Locale.getDefault(), "%.1f%%", compute.pressurePct)
            Text(
                "${computeMemory(compute.ramAvailableMib)} available · ${computeMemory(compute.swapUsedMib)} swap used",
                color = colors.onSurfaceVariant, style = text.bodySmall,
            )
            Text("Memory stalls · $pressure over 10 s", color = colors.onSurfaceVariant, style = text.bodySmall)
        }
    }
}

@Composable
private fun UsageBar(label: String, used: Long, total: Long, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Text("${computeMemory(used)} / ${computeMemory(total)}", style = MaterialTheme.typography.labelMedium)
    }
    LinearProgressIndicator(
        progress = { usageFraction(used, total) }, modifier = Modifier.fillMaxWidth().height(7.dp),
        color = tint, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
}

@Composable
private fun JobCard(
    job: ComputeJob, owner: String, now: Long, expanded: Boolean, onExpand: () -> Unit,
    enabled: Boolean, stopping: Boolean, onStop: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val text = MaterialTheme.typography
    val (icon, tint) = when (job.state) {
        "running" -> Icons.Filled.PlayCircle to colors.primary
        "queued" -> Icons.Filled.Schedule to colors.tertiary
        "failed" -> Icons.Filled.ErrorOutline to colors.error
        "interrupted" -> Icons.Filled.PauseCircle to colors.error
        "succeeded" -> Icons.Filled.CheckCircle to MaterialTheme.statusColors.online
        else -> Icons.Filled.Cancel to colors.onSurfaceVariant
    }
    val status = if (job.state == "queued" && job.position != null) "Queued · #${job.position}"
        else job.state.runText().replaceFirstChar { it.uppercase() }
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().clickable(onClick = onExpand)
                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
                    Text(status, style = text.labelMedium, color = tint, modifier = Modifier.weight(1f))
                    Text(if (job.gpu) "GPU" else "CPU", style = text.labelMedium)
                    Text(elapsedJobTime(job, now), style = text.labelMedium, color = colors.onSurfaceVariant)
                    Icon(
                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        null, Modifier.size(18.dp), tint = colors.onSurfaceVariant,
                    )
                }
                Text(
                    job.label.runText().ifBlank { "Job ${job.id.runText()}" }, style = text.titleSmall,
                    maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                )
                Text(owner, style = text.bodySmall, color = colors.onSurfaceVariant)
                if (job.state == "running") {
                    Text(
                        "RAM ${computeMemory(job.ramMib)}" + if (job.gpu) " · VRAM ${computeMemory(job.vramMib)}" else "",
                        style = text.labelMedium,
                    )
                }
                job.reason?.takeIf { it.isNotBlank() }?.let {
                    Text(it.runText(), style = text.bodySmall, color = tint,
                        maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                }
            }
            if (expanded) {
                HorizontalDivider()
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (job.requestedRamMib > 0) {
                        Text("Requested RAM · ${computeMemory(job.requestedRamMib)}", style = text.bodySmall)
                    }
                    if (job.state != "queued") {
                        JobHistory(job.history, job.peakRamMib, if (job.gpu) job.peakVramMib else null)
                    }
                    if (job.activeJob()) {
                        OutlinedButton(
                            onClick = onStop, modifier = Modifier.fillMaxWidth(), enabled = enabled,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                        ) {
                            Text(when {
                                stopping -> "Requesting cancellation…"
                                job.state == "queued" -> "Remove from queue"
                                else -> "Stop job"
                            })
                        }
                    }
                    job.log?.takeIf { it.isNotBlank() }?.let { log ->
                        Text("Recent output", style = text.labelMedium)
                        SelectionContainer {
                            Text(log.runText(), style = text.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JobHistory(history: List<ComputeSample>, peakRam: Long, peakVram: Long?) {
    val cpu = MaterialTheme.colorScheme.tertiary
    val gpu = MaterialTheme.colorScheme.primary
    Text("Peak RAM · ${computeMemory(peakRam)}", color = cpu, style = MaterialTheme.typography.labelMedium)
    if (peakVram != null) {
        Text("Peak VRAM · ${computeMemory(peakVram)}", color = gpu, style = MaterialTheme.typography.labelMedium)
    }
    if (history.size < 2) return
    val maximum = maxOf(1L, peakRam, peakVram ?: 0L)
    val description = "Last ${history.size} memory samples from oldest to newest, scaled to ${computeMemory(maximum)}"
    Canvas(Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = description }) {
        val dx = size.width / (history.size - 1)
        fun curve(color: Color, value: (ComputeSample) -> Long) {
            var previous: Offset? = null
            history.forEachIndexed { i, sample ->
                val point = Offset(dx * i, size.height * (1f - usageFraction(value(sample), maximum)))
                previous?.let { drawLine(color, it, point, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round) }
                previous = point
            }
        }
        curve(cpu) { sample -> sample.ramMib }
        if (peakVram != null) curve(gpu) { sample -> sample.vramMib }
    }
}

