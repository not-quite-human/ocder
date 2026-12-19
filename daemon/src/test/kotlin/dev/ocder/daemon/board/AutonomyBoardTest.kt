package dev.ocder.daemon.board

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.gitRepo
import dev.ocder.daemon.policy.AutonomyScope
import dev.ocder.daemon.tempDir
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.GoalState
import dev.ocder.shared.NewGoal
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.TaskDraft
import dev.ocder.shared.TaskState
import dev.ocder.shared.WorkspaceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Otonom mod panoda: plan kendiliğinden onaylanır, sorulara kullanıcı beklenmez, izinsiz depoda iş açılmaz. */
class AutonomyBoardTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val paths = OcderPaths(tempDir("home")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val ws = Workspaces(paths, db, events)
    private val rt = FakeRuntime()
    private val allowed = mutableSetOf<String>()

    @AfterTest fun tearDown() {
        runBlocking { withTimeoutOrNull(10_000) { scope.coroutineContext[Job]!!.cancelAndJoin() } }
        db.close()
    }

    private fun board() = Board(db, events, ws, rt, Planner(rt), scope, BoardConfig(tickMs = 50, maxAttempts = 3),
        autonomy = { if (it in allowed) AutonomyScope.ALLOWED else AutonomyScope.FORBIDDEN })

    private suspend fun waitFor(b: Board, cond: () -> Boolean) = withTimeout(20_000) { while (!cond()) { b.kick(); delay(50) } }

    @Test fun forbiddenRepoGetsNoGoal() = runBlocking {
        val b = board()
        val w = ws.create(NewWorkspace("izinsiz", WorkspaceType.LOCAL, gitRepo().path))
        assertFailsWith<IllegalArgumentException> { b.createGoal(NewGoal("H", "x", w.id, "a1", listOf("a1"))) }
        assertFailsWith<IllegalArgumentException> { b.createStepGoal("H", "x", w.id, emptyList(), null, null) }
        Unit
    }

    @Test fun planRunsWithoutApprovalAndQuestionsAreAnsweredAutonomously() = runBlocking {
        var asked = false
        rt.default = { c ->
            if (!asked) {
                assertTrue(c.prompt.contains("OTONOM MOD"), c.prompt)
                asked = true; "OCDER-STATUS: QUESTION: Hangi renk?"
            } else {
                assertTrue(c.prompt.contains("Otonom mod"), c.prompt)
                "OCDER-STATUS: DONE"
            }
        }
        val b = board(); b.start()
        val w = ws.create(NewWorkspace("izinli", WorkspaceType.LOCAL, gitRepo().path))
        allowed += w.id
        val g = b.createGoal(NewGoal("H", "x", w.id, "a1", listOf("a1")))
        val after = b.setDraft(g.id, listOf(TaskDraft("t1", "Renk", "renk seç")))
        assertEquals(GoalState.RUNNING, after.state)
        waitFor(b) { b.tasks.all().firstOrNull { it.goalId == g.id }?.state == TaskState.MERGED }
        assertTrue(events.since(0).none { it.type == "notify" && it.payload["level"]?.toString()?.contains("attention") == true })
    }
}
