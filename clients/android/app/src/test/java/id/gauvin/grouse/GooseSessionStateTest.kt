// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.grouse_core.AgentActivity
import uniffi.grouse_core.AgentTeam
import uniffi.grouse_core.SessionControl
import uniffi.grouse_core.InterruptedRun
import uniffi.grouse_core.TimedGoal

class GooseSessionStateTest {
    private val alpha = TeamQuery("chat", "alpha")
    private val beta = TeamQuery("chat", "beta")
    private val other = TeamQuery("roam:peer:chat", "alpha")
    private val activity = AgentActivity("1", "message", "Reviewing", "now", null, null)
    private val team = AgentTeam(
        emptyList(), listOf(activity), true, null,
        control = null, effects = emptyList(), workerTotal = 0uL, rosterTruncated = false, activityTruncated = false,
    )

    @Test
    fun liveControlOverridesOlderPollAndStaysScopedToOneChat() {
        val state = GooseSessionState()
        val observer = SessionControl("observer", "handoff")
        assertTrue(state.begin(alpha))
        state.updateControl(alpha.sessionId, observer)
        state.receive(alpha, team.copy(control = SessionControl("controller", null)), null)
        assertTrue(state.observing(alpha.sessionId))
        assertFalse(state.observing(other.sessionId))
        assertTrue(observer.canClaim)
        assertFalse(SessionControl("observer", null).canClaim)
        assertTrue(SessionControl("available", null).canClaim)
        assertTrue(state.begin(alpha))
        state.receive(alpha, team.copy(control = SessionControl("controller", null)), null)
        assertFalse(state.observing(alpha.sessionId))
        state.updateControl(other.sessionId, observer)
        state.forgetMainServer()
        assertNull(state.control(alpha.sessionId))
        assertTrue(state.observing(other.sessionId))
        state.forget(other.sessionId)
        assertFalse(state.observing(other.sessionId))
    }

    @Test
    fun `choosing a duration edits an existing draft once without losing its objective`() {
        assertEquals("/goal 10h ", timedGoalDraft("", "10h"))
        assertEquals("/goal 4h test\nmore", timedGoalDraft("/goal 10h test\nmore", "4h"))
        assertEquals("/goal 30m test", timedGoalDraft("/GOAL for the next 2 hours test", "30m"))
        assertEquals("/goal 30m Research 10h workloads", timedGoalDraft("Research 10h workloads", "30m"))
        assertEquals("/goal 1h test", timedGoalDraft("/goal test", "1h"))
    }

    @Test
    fun `incomplete and attachment carrying goal drafts stay in the composer`() {
        assertNotNull(timedGoalProblem("/goal 10h ", false))
        assertNotNull(timedGoalProblem("/goal 10h research this", true))
        assertNull(timedGoalProblem("/goal 10h research this", false))
        assertNull(timedGoalProblem("What is /goal 10h?", true))
        assertNull(timedGoalProblem("/goal status", false))
        assertNull(timedGoalProblem("/goalship 10h", false))
    }

    @Test
    fun `ready rejoins a server turn instead of draining the queue into it`() {
        assertEquals(ReadyAction.REJOIN, readyAction(true, false, false))
        assertEquals(ReadyAction.REJOIN, readyAction(false, true, false))
        assertEquals(ReadyAction.REJOIN, readyAction(true, true, true))
        assertEquals(ReadyAction.REVIEW, readyAction(false, false, true))
        assertEquals(ReadyAction.DRAIN, readyAction(false, false, false))
    }

    @Test
    fun `interrupted followups are held across subsequent turns without affecting other chats`() {
        val prompt = ConnectionManager.PendingSend("publish", emptyList(), sessionId = "one", steering = true)
        assertTrue(prompt.canDrainInto("one"))
        assertFalse(prompt.canDrainInto("two"))
        assertEquals(prompt, prompt.holdForReview("two"))
        val held = prompt.holdForReview("one")
        assertFalse(held.steering)
        assertTrue(held.held)
        assertFalse(held.canDrainInto("one"))
        assertEquals("publish", held.text)
    }

    @Test
    fun `one in flight request and a late answer cannot cross chats or workers`() {
        val state = GooseSessionState()
        assertTrue(state.begin(alpha))
        assertFalse(state.begin(beta))
        state.receive(beta, team, null)
        assertEquals(alpha, state.pending)
        state.receive(alpha, team, null)
        val snapshot = state.snapshot("chat")!!
        assertEquals(team, snapshot.forWorker("alpha"))
        assertTrue(snapshot.forWorker("beta")!!.activity.isEmpty())
        assertFalse(snapshot.forWorker("beta")!!.truncated)
        assertNull(state.snapshot("roam:peer:chat"))

        assertTrue(state.begin(beta))
        state.display(other.sessionId)
        assertTrue(state.begin(other))
        state.receive(beta, team, null)
        assertEquals(other, state.pending)
        state.disconnected(null)
        assertEquals(other, state.pending)
        state.disconnected("peer")
        assertNull(state.pending)
    }

    @Test
    fun `transient errors keep the roster and mark it stale but unsupported servers fall back`() {
        val state = GooseSessionState()
        assertTrue(state.begin(alpha))
        state.receive(alpha, team, null)
        assertNull(teamRefreshDelayMs(state.snapshot("chat"), false, false, 0))
        assertEquals(3_000L, teamRefreshDelayMs(state.snapshot("chat"), true, false, 0))
        assertTrue(state.begin(beta))
        state.receive(beta, null, "offline")
        val stale = state.snapshot("chat")!!
        assertEquals("offline", stale.error)
        assertTrue(stale.forWorker("beta")!!.activity.isEmpty())
        assertEquals(32_000L, teamRefreshDelayMs(stale, true, true, 100))
        assertTrue(state.begin(alpha))
        state.receive(alpha, null, null)
        assertTrue(state.snapshot("chat")!!.unsupported)
        assertNull(teamRefreshDelayMs(state.snapshot("chat"), true, true, 0))
        state.disconnected(null)
        assertNull(state.snapshot("chat"))
    }

    @Test
    fun `goal interruption and control acknowledgements are scoped to the owning chat`() {
        val state = GooseSessionState()
        val goal = TimedGoal("Study", "running", "Explore", 200L, 60L, 45L, 1L, emptyList(), null)
        val interrupted = InterruptedRun("run", 123L, "out_of_memory")
        state.updateGoal(alpha.sessionId, goal)
        state.updateGoal(other.sessionId, goal)
        state.updateInterruption(other.sessionId, interrupted)
        state.acknowledgeSteer(alpha)
        assertTrue(state.steerAcknowledgement(alpha) > 0)
        assertEquals(0, state.steerAcknowledgement(beta))
        assertEquals(0, state.steerAcknowledgement(other))
        assertNull(state.interruption(alpha.sessionId))
        state.forgetMainServer()
        assertNull(state.goal(alpha.sessionId))
        assertEquals(goal, state.goal(other.sessionId))
        assertEquals(interrupted, state.interruption(other.sessionId))
        state.updateGoal(other.sessionId, null)
        state.updateInterruption(other.sessionId, null)
        assertNull(state.goal(other.sessionId))
        assertNull(state.interruption(other.sessionId))
    }

    @Test
    fun `only confirmed memory failures are labeled as such`() {
        assertEquals("The server ran out of memory.", interruptedRunTitle("out_of_memory"))
        assertEquals("The server restarted.", interruptedRunTitle("server_restarted"))
        assertEquals("The run stopped unexpectedly.", interruptedRunTitle("unknown"))
    }

    @Test
    fun `a requester can recommend an answer while the user can still write their own`() {
        assertEquals("example.local · chat", requestOwnerLabel("main", "chat", "example.local"))
        assertEquals("peer lab · roam:lab:chat", requestOwnerLabel("roam", "roam:lab:chat", "example.local"))
        val metadata = Json.parseToJsonElement("""
            {"askUser":{"workerId":"worker-1","rationale":"Which scope?","options":["Small","Full"]}}
        """).jsonObject
        val question = nativeQuestion(metadata)!!
        assertEquals("Small", question.options.first())
        assertEquals("worker-1", question.workerId)
        val fields = listOf(AcpEvent.ElicitField("answer", "string", "Your answer", "", emptyList(), true))
        assertFalse(elicitationComplete(fields, emptyMap()))
        for (reply in listOf(question.options.first(), "Only review the tests")) {
            val input = mapOf("answer" to reply)
            assertTrue(elicitationComplete(fields, input))
            assertEquals(JsonPrimitive(reply), elicitationValues(fields, input, emptyMap())["answer"])
        }
        assertNull(nativeQuestion(Json.parseToJsonElement("""{"title":"A generic form"}""").jsonObject))
    }

    @Test
    fun `an expired clarification cannot consume an answer intended for a reissued form`() {
        val form = PendingElicitation(
            "1", AcpEvent.Elicitation("1", "Proceed?", "Question", emptyList()), "main", "chat", 500L,
        )
        assertFalse(form.expired(499L))
        assertTrue(form.expired(500L))
        assertFalse(form.copy(requestId = "2", expiresAt = 800L).expired(500L))
        assertFalse(form.copy(expiresAt = null).expired(Long.MAX_VALUE))
    }
}
