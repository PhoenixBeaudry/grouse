// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.grouse_core.AgentTeam
import uniffi.grouse_core.SessionControl
import uniffi.grouse_core.ComputeJob
import uniffi.grouse_core.ComputeSnapshot

class ComputePanelTest {
    private val query = TeamQuery("chat", null)
    private val job = ComputeJob(
        id = "run", sessionId = "chat", label = "Train", state = "running", gpu = true,
        ramMib = 3, vramMib = 4, peakRamMib = 5, peakVramMib = 6, requestedRamMib = 8,
        queuedAt = 100, startedAt = 105, endedAt = null, position = null, reason = null,
        log = null, history = emptyList(),
    )
    private val queued = job.copy(id = "wait", state = "queued", position = 2, startedAt = null)
    private val done = job.copy(id = "done", state = "succeeded", endedAt = 124)
    private val compute = ComputeSnapshot("Server", 1024, 512, 0, 0.1, null, listOf(job, queued, done))
    private val team = AgentTeam(
        emptyList(), emptyList(), false, compute,
        control = null, effects = emptyList(), workerTotal = 0uL, rosterTruncated = false, activityTruncated = false,
    )
    private val stop = ComputeAction("chat", "run")

    private fun GooseSessionState.report(value: AgentTeam? = team, error: String? = null) {
        assertTrue(begin(query))
        receive(query, value, error)
    }

    @Test
    fun observerCanInspectJobsButCannotCancelUntilTakingControl() {
        val state = GooseSessionState()
        state.report(team.copy(control = SessionControl("observer", "transfer")))
        assertEquals(job.id, state.snapshot("chat")?.team?.compute?.jobs?.first()?.id)
        assertFalse(state.beginCancel(stop))
        assertNull(state.cancelling)
        state.updateControl("chat", SessionControl("controller", null))
        assertTrue(state.beginCancel(stop))
    }

    @Test
    fun `the foreground polls coordinator jobs with no agents and sleeps when idle`() {
        val snapshot = TeamSnapshot(query, team, null)
        fun poll(s: TeamSnapshot, open: Boolean = false) = teamRefreshDelayMs(s, false, open, 0)
        assertEquals(1500L, poll(snapshot))
        val idle = snapshot.copy(team = team.copy(compute = compute.copy(jobs = listOf(done))))
        assertNull(poll(idle))
        assertEquals(3000L, poll(idle, open = true))
        val older = snapshot.copy(team = team.copy(compute = null))
        assertNull(poll(older))
        assertEquals(5000L, poll(older, open = true))
        assertEquals(compute, snapshot.forWorker("agent")?.compute)
    }

    @Test
    fun `only this chat's live jobs can be stopped and callbacks match both identifiers`() {
        val state = GooseSessionState()
        state.report()
        assertFalse(state.beginCancel(stop.copy(sessionId = "other")))
        assertFalse(state.beginCancel(stop.copy(jobId = done.id)))
        assertFalse(state.beginCancel(stop.copy(jobId = "missing")))
        assertTrue(state.beginCancel(stop))
        assertFalse(state.beginCancel(stop))
        state.cancelResult(stop.copy(sessionId = "other"), null)
        state.cancelResult(stop.copy(jobId = queued.id), null)
        assertEquals(stop, state.cancelling)
        assertEquals(0, state.refresh)
        state.cancelResult(stop, "Rejected")
        assertEquals("Rejected", state.cancelError)
        assertEquals(1, state.refresh)
        assertTrue(state.beginCancel(stop.copy(jobId = queued.id)))
        assertNull(state.cancelError)
        state.disconnected(null)
        assertNull(state.cancelling)
    }

    @Test
    fun `stale or missing resource snapshots are read only and chat changes clear pending actions`() {
        val state = GooseSessionState()
        state.report()
        state.report(null, "Offline")
        assertEquals(compute, state.snapshot(query.sessionId)?.team?.compute)
        assertFalse(state.beginCancel(stop))
        state.report(team.copy(compute = null))
        assertFalse(state.beginCancel(stop))
        state.report()
        assertTrue(state.beginCancel(stop))
        state.display("next")
        state.cancelResult(stop, "Late")
        assertNull(state.cancelling)
        assertNull(state.cancelError)
        assertEquals(0, state.refresh)
    }

    @Test
    fun `live jobs sort before queue positions and recent results`() {
        val jobs = listOf(done, queued, done.copy(id = "new", endedAt = 130), job,
            queued.copy(id = "first", position = 1))
        assertEquals(listOf("run", "first", "wait", "new", "done"), orderedJobs(jobs).map { it.id })
        assertFalse(job.copy(state = "unknown").activeJob())
        assertFalse(job.copy(state = "interrupted").activeJob())
    }

    @Test
    fun `time uses server seconds freezes after completion and never goes negative`() {
        assertEquals("0s", elapsedJobTime(job, 99))
        assertEquals("5s in queue", elapsedJobTime(queued, 105))
        assertEquals("1h 2m", elapsedJobTime(job, 3825))
        assertEquals("19s", elapsedJobTime(done, 2000))
        assertEquals("—", elapsedJobTime(done.copy(endedAt = null), 2000))
    }

    @Test
    fun `remote owners use wire IDs and bars handle unknown totals`() {
        assertEquals("Coordinator", jobOwner("roam:peer:chat", job, emptyList()))
        assertEquals("Agent child", jobOwner("chat", job.copy(sessionId = "child"), emptyList()))
        assertEquals(0f, usageFraction(50, 0))
        assertEquals(0.5f, usageFraction(50, 100))
        assertEquals(1f, usageFraction(200, 100))
    }
}
