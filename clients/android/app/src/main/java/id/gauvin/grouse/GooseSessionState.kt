// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import uniffi.grouse_core.AgentTeam
import uniffi.grouse_core.SessionControl
import uniffi.grouse_core.InterruptedRun
import uniffi.grouse_core.TimedGoal

internal enum class ReadyAction { REJOIN, REVIEW, DRAIN }

internal fun readyAction(coreInFlight: Boolean, activeRun: Boolean, interrupted: Boolean) = when {
    coreInFlight || activeRun -> ReadyAction.REJOIN
    interrupted -> ReadyAction.REVIEW
    else -> ReadyAction.DRAIN
}

internal data class TeamQuery(val sessionId: String, val workerId: String?)

internal data class TeamSnapshot(
    val query: TeamQuery,
    val team: AgentTeam?,
    val error: String?,
) {
    val unsupported get() = team == null && error == null

    // The roster is shared between workers. The activity feed is private to the selection.
    fun forWorker(id: String?): AgentTeam? =
        if (id == query.workerId) team else team?.copy(activity = emptyList(), truncated = false, activityTruncated = false)
}

internal data class ComputeAction(val sessionId: String, val jobId: String)

internal val SessionControl.canClaim get() = mode == "available" || (mode == "observer" && !transferId.isNullOrBlank())

internal class GooseSessionState {
    private val controls = mutableStateMapOf<String, SessionControl>()
    private var controlChangedDuringPoll = false

    fun control(sessionId: String?) = sessionId?.let { controls[it] }
    fun observing(sessionId: String?) = control(sessionId)?.mode?.let { it != "controller" } ?: false

    fun updateControl(sessionId: String, control: SessionControl) {
        if (pending?.sessionId == sessionId) controlChangedDuringPoll = true
        controls[sessionId] = control
    }

    var cancelling by mutableStateOf<ComputeAction?>(null)
        private set
    var cancelError by mutableStateOf<String?>(null)
        private set

    fun beginCancel(action: ComputeAction): Boolean {
        val current = snapshot(action.sessionId) ?: return false
        if (observing(action.sessionId) || cancelling != null || current.error != null ||
            current.team?.compute?.jobs.orEmpty().none { it.id == action.jobId && it.activeJob() }) return false
        cancelling = action
        cancelError = null
        return true
    }

    fun cancelResult(action: ComputeAction, error: String?) {
        if (cancelling != action) return
        cancelling = null
        cancelError = error
        refreshTeam()
    }

    private fun clearCancel() {
        cancelling = null
        cancelError = null
    }

    private val goals = mutableStateMapOf<String, TimedGoal>()
    private val interruptions = mutableStateMapOf<String, InterruptedRun>()
    private var snapshot by mutableStateOf<TeamSnapshot?>(null)
    var pending by mutableStateOf<TeamQuery?>(null)
        private set
    var refresh by mutableStateOf(0)
        private set
    private var lastSteer by mutableStateOf<Pair<TeamQuery, Int>?>(null)

    fun acknowledgeSteer(query: TeamQuery) {
        lastSteer = query to ((lastSteer?.second ?: 0) + 1)
    }

    fun steerAcknowledgement(query: TeamQuery): Int = lastSteer?.takeIf { it.first == query }?.second ?: 0

    fun goal(sessionId: String?) = sessionId?.let { goals[it] }
    fun interruption(sessionId: String?) = sessionId?.let { interruptions[it] }
    fun snapshot(sessionId: String?) = snapshot?.takeIf { it.query.sessionId == sessionId }

    fun updateGoal(sessionId: String, goal: TimedGoal?) {
        if (goal == null) goals.remove(sessionId) else goals[sessionId] = goal
    }

    fun updateInterruption(sessionId: String, interruption: InterruptedRun?) {
        if (interruption == null) interruptions.remove(sessionId) else interruptions[sessionId] = interruption
    }

    // The Rust core suppresses replies for chats that are no longer on screen.
    fun display(sessionId: String) {
        if (snapshot?.query?.sessionId != sessionId) clearCancel()
        if (pending?.sessionId != sessionId) pending = null
    }

    fun begin(query: TeamQuery): Boolean {
        if (pending != null) return false
        controlChangedDuringPoll = false
        pending = query
        return true
    }

    fun receive(query: TeamQuery, team: AgentTeam?, error: String?) {
        if (pending != query) return
        pending = null
        // A takeover notification on the live wire supersedes a poll sent before it.
        if (!controlChangedDuringPoll) team?.control?.let { updateControl(query.sessionId, it) }
        val previous = snapshot(query.sessionId)
        snapshot = if (error != null && previous?.team != null) {
            previous.copy(error = error)
        } else {
            TeamSnapshot(query, team, error)
        }
    }

    fun refreshTeam() { refresh++ }

    fun disconnected(peer: String?) {
        if (ConnectionManager.roamPeer(snapshot?.query?.sessionId) == peer) clearCancel()
        if (pending?.let { ConnectionManager.roamPeer(it.sessionId) == peer } == true) pending = null
        // On reconnect probe even a previously unsupported server. Keep the most recent
        // successful roster read-only until the fresh response arrives.
        snapshot?.let {
            if (it.unsupported && ConnectionManager.roamPeer(it.query.sessionId) == peer) snapshot = null
        }
    }

    fun forget(sessionId: String) {
        if (snapshot?.query?.sessionId == sessionId) clearCancel()
        if (pending?.sessionId == sessionId) pending = null
        if (snapshot?.query?.sessionId == sessionId) snapshot = null
        controls.remove(sessionId)
        goals.remove(sessionId)
        interruptions.remove(sessionId)
    }

    fun forgetMainServer() {
        if (snapshot?.query?.sessionId?.startsWith("roam:") == false) clearCancel()
        if (lastSteer?.first?.sessionId?.startsWith("roam:") == false) lastSteer = null
        controls.keys.filterNot { it.startsWith("roam:") }.forEach { controls.remove(it) }
        goals.keys.filterNot { it.startsWith("roam:") }.forEach { goals.remove(it) }
        interruptions.keys.filterNot { it.startsWith("roam:") }.forEach { interruptions.remove(it) }
        if (pending?.sessionId?.startsWith("roam:") == false) pending = null
        if (snapshot?.query?.sessionId?.startsWith("roam:") == false) snapshot = null
    }
}

internal fun teamRefreshDelayMs(
    snapshot: TeamSnapshot?,
    busy: Boolean,
    panelOpen: Boolean,
    failures: Int,
): Long? = when {
    snapshot == null || snapshot.unsupported -> null
    snapshot.error != null -> if (busy || panelOpen) 2_000L shl failures.coerceIn(0, 4) else null
    snapshot.team?.compute?.jobs?.any { it.activeJob() } == true -> 1_500L
    snapshot.team?.workers?.any { it.isActive() } == true -> 1_500L
    panelOpen && snapshot.team?.compute != null -> 3_000L
    busy -> 3_000L
    panelOpen -> 5_000L
    else -> null
}

private val goalPrefix = Regex(
    """^/goal(?:\s+(?:for\s+(?:the\s+next\s+)?)?[+-]?\d+(?:\.\d+)?\s*(?:minutes?|hours?|days?|m|h|d))?(?:\s+|$)""",
    RegexOption.IGNORE_CASE,
)

internal fun timedGoalDraft(input: String, duration: String): String {
    val objective = input.trimStart().replaceFirst(goalPrefix, "")
    return "/goal $duration $objective"
}

internal fun timedGoalProblem(input: String, hasAttachments: Boolean): String? {
    val text = input.trim()
    val prefix = goalPrefix.find(text)?.value?.trim() ?: return null
    if (prefix.equals("/goal", ignoreCase = true)) return null
    return when {
        text == prefix -> "Add an objective after the duration."
        hasAttachments -> "Send attachments separately before starting a timed goal."
        else -> null
    }
}

internal fun interruptedRunTitle(reason: String): String = when (reason) {
    "out_of_memory" -> "The server ran out of memory."
    "server_restarted" -> "The server restarted."
    else -> "The run stopped unexpectedly."
}
