package dev.ocder.daemon.board

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.claude.Manager
import dev.ocder.daemon.gitRepo
import dev.ocder.daemon.routing.Router
import dev.ocder.daemon.tempDir
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.FlowMemberDto
import dev.ocder.shared.FlowRole
import dev.ocder.shared.NewGoal
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.PlanDto
import dev.ocder.shared.TaskDraft
import dev.ocder.shared.TaskDto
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 3.2 / 3.5: baş yöneticiye danışma ve devir kuralları. */
class EscalationTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val paths = OcderPaths(tempDir("home")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val ws = Workspaces(paths, db, events)
    private val rt = FakeRuntime()
    private val repo = gitRepo()
    private var managerId: String? = "boss"

    @AfterTest fun tearDown() {
        runBlocking { withTimeoutOrNull(10_000) { scope.coroutineContext[Job]!!.cancelAndJoin() } }
        db.close()
    }

    private fun board(): Board {
        val router = Router(db, events, agentExists = { true }, manager = { managerId })
        return Board(db, events, ws, rt, Planner(rt), scope, BoardConfig(tickMs = 50, maxAttempts = 3, handoffAfter = 2), router = router,
            escalation = Manager(rt, events, manager = { managerId }))
    }

    private suspend fun waitFor(b: Board, cond: () -> Boolean) = withTimeout(20_000) { while (!cond()) { b.kick(); delay(50) } }

    private suspend fun setup(b: Board, tasks: List<TaskDraft>): String {
        val w = ws.create(NewWorkspace("proje", WorkspaceType.LOCAL, repo.path))
        val g = b.createGoal(NewGoal("Hedef", "bir şey yap", w.id, "a1", listOf("a1")))
        b.approve(PlanDto(g.id, tasks))
        return g.id
    }

    @Test fun managerAnswersWorkerQuestionAndTaskResumes() = runBlocking {
        var asked = false
        rt.default = { c ->
            when {
                c.agentId == "boss" -> { assertTrue(c.readOnly); assertTrue(c.prompt.contains("Hangi veritabanı?")); "SQLite kullan, şema db/ altında.\nOCDER-STATUS: DONE" }
                !asked -> { asked = true; "OCDER-STATUS: QUESTION: Hangi veritabanı?" }
                else -> { assertTrue(c.prompt.contains("SQLite kullan")); "OCDER-STATUS: DONE" }
            }
        }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("t1", "Kayıt", "kayıt ekle")))
        waitFor(b) { b.tasks.all().firstOrNull { it.goalId == gid }?.state == TaskState.MERGED }
        val t = b.tasks.all().first { it.goalId == gid }
        assertEquals(1, t.escalations)
        assertTrue(t.body.contains("Baş yöneticinin yanıtı"))
        assertEquals(1, rt.calls.count { it.agentId == "boss" })
    }

    @Test fun managerUndecidedGoesToUserWithHandoffNotice() = runBlocking {
        rt.default = { c -> if (c.agentId == "boss") "Bu ürün kararı.\nOCDER-STATUS: QUESTION: Ücretli mi olsun?" else "OCDER-STATUS: BLOCKED: lisans belirsiz" }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("t1", "Lisans", "lisans ekle")))
        waitFor(b) { events.since(0).any { it.type == "notify" && it.payload["action"]?.toString()?.contains("handoff") == true } }
        val t = b.tasks.all().first { it.goalId == gid }
        assertEquals(TaskState.BLOCKED, t.state)
    }

    @Test fun repeatedFailureIsHandedOffToManagerOnce() = runBlocking {
        rt.default = { c -> if (c.agentId == "boss") "OCDER-STATUS: DONE" else throw IllegalStateException("model çöktü") }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("t1", "Zor", "zor iş")))
        waitFor(b) { b.tasks.all().firstOrNull { it.goalId == gid }?.state == TaskState.MERGED }
        val t = b.tasks.all().first { it.goalId == gid }
        assertTrue(t.handedOff)
        assertEquals("boss", t.preferAgentId)
        assertEquals(2, rt.calls.count { it.agentId == "a1" })
    }

    @Test fun hardAndBigTasksRouteToManagerWhenHardRoleEmpty() {
        val router = Router(db, events, agentExists = { true }, manager = { managerId })
        val hard = TaskDto("x", "g", "t", "", type = "hard")
        val big = TaskDto("y", "g", "t", "", files = (1..12).map { "f$it.kt" })
        val small = TaskDto("z", "g", "t", "")
        assertEquals(listOf("boss"), router.candidates(hard, listOf("a1")))
        assertEquals(listOf("boss"), router.candidates(big, listOf("a1")))
        assertEquals(listOf("a1"), router.candidates(small, listOf("a1")))
        managerId = null
        assertEquals(listOf("a1"), router.candidates(hard, listOf("a1")))
    }

    @Test fun flowManagerChosenByCoordinatorAnswersInsteadOfGlobalManager() = runBlocking {
        var asked = false
        rt.default = { c ->
            when {
                c.agentId == "y1" -> { assertTrue(c.prompt.contains("akışın yöneticisisin") && c.prompt.contains("titiz")); "Postgres kullan.\nOCDER-STATUS: DONE" }
                c.agentId == "boss" -> error("akışta yönetici varken genel yöneticiye gidilmemeli")
                !asked -> {
                    assertTrue(c.prompt.contains("Rolün: Görevli · hızlı yazar") && c.prompt.contains("Yönetici: y1"), c.prompt)
                    asked = true; "OCDER-STATUS: QUESTION: Hangi veritabanı?"
                }
                else -> "OCDER-STATUS: DONE"
            }
        }
        val b = board(); b.start()
        val w = ws.create(NewWorkspace("proje", WorkspaceType.LOCAL, repo.path))
        val g = b.createGoal(NewGoal("Hedef", "bir şey yap", w.id, "koord", listOf("a1", "y1")))
        val flow = listOf(FlowMemberDto("y1", FlowRole.MANAGER, "titiz"), FlowMemberDto("a1", FlowRole.WORKER, "hızlı yazar"))
        val running = b.approve(PlanDto(g.id, listOf(TaskDraft("t1", "Kayıt", "kayıt ekle", preferAgentId = "a1")), flow))
        assertEquals(listOf("a1"), running.memberIds)
        assertEquals(FlowRole.COORDINATOR, running.flow.first().role)
        waitFor(b) { b.tasks.all().firstOrNull { it.goalId == g.id }?.state == TaskState.MERGED }
        assertEquals(1, rt.calls.count { it.agentId == "y1" })
    }

    @Test fun managerAnswerParsing() {
        assertEquals("Şunu yap.", Manager.answerOf("Şunu yap.\nOCDER-STATUS: DONE"))
        assertNull(Manager.answerOf("Bilmiyorum\nOCDER-STATUS: QUESTION: kullanıcıya sor"))
        assertNull(Manager.answerOf("durum satırı yok"))
    }
}
