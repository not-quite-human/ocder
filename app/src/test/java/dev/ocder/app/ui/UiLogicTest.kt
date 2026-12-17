package dev.ocder.app.ui

import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentState
import dev.ocder.shared.FlowMemberDto
import dev.ocder.shared.FlowRole
import dev.ocder.shared.GoalDto
import dev.ocder.shared.GoalState
import dev.ocder.shared.RepoDto
import dev.ocder.shared.TaskDto
import dev.ocder.shared.TaskState
import dev.ocder.shared.WorkspaceDto
import dev.ocder.shared.WorkspaceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiLogicTest {
    private fun task(id: String, s: TaskState, at: Long = 0) = TaskDto(id = id, goalId = "g", title = id, body = "", state = s, updatedAt = at)
    private fun repo(name: String, acc: String, desc: String? = null) =
        RepoDto(fullName = name, private = false, defaultBranch = "main", updatedAt = "2026-01-01", accountId = acc, accountLogin = "u$acc", description = desc)

    @Test fun greetingFollowsTheClock() {
        assertEquals("Günaydın", greeting(8))
        assertEquals("İyi günler", greeting(14))
        assertEquals("İyi akşamlar", greeting(20))
        assertEquals("İyi geceler", greeting(2))
    }

    @Test fun flowSummaryListsRolesInOrder() {
        val flow = listOf(
            FlowMemberDto("w2", FlowRole.WORKER), FlowMemberDto("c", FlowRole.COORDINATOR), FlowMemberDto("m", FlowRole.MANAGER), FlowMemberDto("w1", FlowRole.WORKER),
        )
        assertEquals("Koordinatör: C · Yönetici: M · Görevli: W2, W1", flowSummary(flow) { it.uppercase() })
        assertEquals(null, flowSummary(emptyList()) { it })
        FlowRole.entries.forEach { assertTrue("rol: $it", flowRoleLabels[it]?.isNotBlank() == true) }
    }

    @Test fun everyStateHasALabel() {
        TaskState.entries.forEach { assertTrue("görev: $it", taskLabels[it]?.isNotBlank() == true) }
        GoalState.entries.forEach { assertTrue("hedef: $it", goalLabels[it]?.isNotBlank() == true) }
        AgentState.entries.forEach { assertTrue("hesap: $it", agentLabel(it).isNotBlank()) }
    }

    @Test fun tonesMatchMeaning() {
        assertEquals(Tone.DANGER, taskTone(TaskState.FAILED))
        assertEquals(Tone.WARNING, taskTone(TaskState.QUESTION))
        assertEquals(Tone.SUCCESS, taskTone(TaskState.MERGED))
        assertEquals(Tone.WARNING, goalTone(GoalState.AWAITING_APPROVAL))
        assertEquals(Tone.ACTIVE, agentTone(AgentState.BUSY))
    }

    @Test fun attentionIsNewestFirstAndOnlyDecisions() {
        val l = listOf(task("a", TaskState.RUNNING, 5), task("b", TaskState.QUESTION, 1), task("c", TaskState.FAILED, 9), task("d", TaskState.BLOCKED, 3))
        assertEquals(listOf("c", "d", "b"), needsAttention(l).map { it.id })
        assertEquals(1, activeTasks(l))
    }

    @Test fun progressIgnoresCancelled() {
        assertEquals(0f, goalProgress(emptyList()), 0f)
        val l = listOf(task("a", TaskState.DONE), task("b", TaskState.MERGED), task("c", TaskState.RUNNING), task("d", TaskState.CANCELLED))
        assertEquals(2f / 3f, goalProgress(l), 0.0001f)
    }

    @Test fun repoSearchMatchesNameDescriptionAndAccount() {
        val l = listOf(repo("me/ocder", "1", "Android panel"), repo("me/site", "1"), repo("work/api", "2", "Backend"))
        assertEquals(3, filterRepos(l, "  ").size)
        assertEquals(listOf("me/ocder"), filterRepos(l, "OCDER").map { it.fullName })
        assertEquals(listOf("me/ocder"), filterRepos(l, "panel").map { it.fullName })
        assertEquals(listOf("work/api"), filterRepos(l, "u2").map { it.fullName })
        assertEquals(listOf("work/api"), filterRepos(l, "", "2").map { it.fullName })
        assertTrue(filterRepos(l, "api", "1").isEmpty())
    }

    @Test fun gettingStartedTicksFromState() {
        val empty = gettingStarted(UiState())
        assertEquals(4, empty.size)
        assertTrue(empty.none { it.done })
        val st = UiState(
            agents = listOf(AgentDto(id = "a", name = "A", state = AgentState.IDLE)),
            workspaces = listOf(WorkspaceDto(id = "w", name = "W", type = WorkspaceType.LOCAL, path = "~/x")),
            goals = listOf(GoalDto("g", "G", "t", "w", "a", listOf("a"), GoalState.RUNNING)),
        )
        assertTrue(gettingStarted(st).all { it.done })
        val stopped = st.copy(agents = listOf(AgentDto(id = "a", name = "A", state = AgentState.STOPPED)))
        assertFalse(gettingStarted(stopped)[1].done)
    }

    @Test fun setupStepsCountUp() {
        assertEquals(listOf(0, 1, 2, 3, 4), Conn.entries.map { setupDone(it) })
    }

    @Test fun relativeTimeIsShortAndTurkish() {
        val now = 10_000_000_000L
        assertEquals("", relativeTime(now, 0))
        assertEquals("az önce", relativeTime(now, now - 5_000))
        assertEquals("3 dk önce", relativeTime(now, now - 3 * 60_000))
        assertEquals("2 sa önce", relativeTime(now, now - 2 * 3_600_000))
        assertEquals("4 gün önce", relativeTime(now, now - 4 * 86_400_000L))
        assertEquals("az önce", relativeTime(now, now + 60_000)) // saat kayması: gelecekteyse "az önce"
    }

    @Test fun quickCommandsAreReadOnly() {
        val risky = listOf("rm ", "push", "reset", "checkout", "> ", "sudo")
        quickCommands.forEach { c -> risky.forEach { r -> assertFalse("$c içinde $r", c.contains(r)) } }
    }

    @Test fun daemonVersionComparison() {
        assertEquals(DaemonVersion.OLDER, compareDaemon("1.1.30", "1.1.16"))
        assertEquals(DaemonVersion.OLDER, compareDaemon("1.2.0", "1.1.99"))
        assertEquals(DaemonVersion.SAME, compareDaemon("1.1.30", "1.1.30"))
        assertEquals(DaemonVersion.SAME, compareDaemon("1.1", "1.1.0"))
        assertEquals(DaemonVersion.NEWER, compareDaemon("1.1.16", "1.1.30"))
        assertEquals(DaemonVersion.UNKNOWN, compareDaemon("0.0.0-dev", "1.1.16"))
        assertEquals(DaemonVersion.UNKNOWN, compareDaemon("1.1.30", "0.0.0-dev"))
        assertEquals(DaemonVersion.UNKNOWN, compareDaemon("1.1.30", null))
        assertEquals(DaemonVersion.UNKNOWN, compareDaemon("1.1.30", "garip"))
    }
}
