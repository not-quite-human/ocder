package dev.ocder.daemon.board

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.github.FailedCheck
import dev.ocder.daemon.github.PrApi
import dev.ocder.daemon.github.PrRef
import dev.ocder.daemon.github.PrStatus
import dev.ocder.daemon.gitRepo
import dev.ocder.daemon.sh
import dev.ocder.daemon.tempDir
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.CheckState
import dev.ocder.shared.GoalState
import dev.ocder.shared.MergeMethod
import dev.ocder.shared.Mergeable
import dev.ocder.shared.NewGoal
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.WorkspacePatch
import dev.ocder.shared.PlanDto
import dev.ocder.shared.PrDetailDto
import dev.ocder.shared.PrState
import dev.ocder.shared.PullRequestDto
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
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Senaryolu sahte GitHub: PR'lar bellekte, durumlar sırayla döner. */
class FakePrApi : PrApi {
    data class Pr(val number: Int, val branch: String, val base: String, val title: String, val body: String, var state: PrState = PrState.OPEN)

    val prs = CopyOnWriteArrayList<Pr>()
    /** PR numarası → sıradaki durumlar; bitince [default] kullanılır. */
    val script = mutableMapOf<Int, ArrayDeque<(Pr) -> PrStatus>>()
    var default: (Pr) -> PrStatus = { PrStatus(it.state, Mergeable.MERGEABLE, CheckState.SUCCESS, "sha", false) }
    var autoMergeAllowed = false
    val merges = CopyOnWriteArrayList<Pair<Int, MergeMethod>>()
    var failedLogText = "log yok"

    fun queue(n: Int, vararg s: (Pr) -> PrStatus) = synchronized(script) { script.getOrPut(n) { ArrayDeque() }.addAll(s) }

    override suspend fun findOpen(accountId: String, repo: String, branch: String) =
        prs.firstOrNull { it.branch == branch && it.state == PrState.OPEN }?.let { PrRef(it.number, "https://example.invalid/pull/${it.number}") }

    override suspend fun create(accountId: String, repo: String, branch: String, base: String, title: String, body: String): PrRef {
        val p = Pr(prs.size + 1, branch, base, title, body); prs += p
        return PrRef(p.number, "https://example.invalid/pull/${p.number}")
    }

    override suspend fun status(accountId: String, repo: String, number: Int): PrStatus {
        val p = prs.first { it.number == number }
        val f = synchronized(script) { script[number]?.removeFirstOrNull() } ?: default
        return f(p)
    }

    override suspend fun enableAutoMerge(accountId: String, repo: String, number: Int, method: MergeMethod) = autoMergeAllowed

    override suspend fun merge(accountId: String, repo: String, number: Int, method: MergeMethod, sha: String?): String? {
        merges += number to method
        prs.first { it.number == number }.state = PrState.MERGED
        return null
    }

    override suspend fun failedLog(accountId: String, repo: String, failed: List<FailedCheck>) = failedLogText
    override suspend fun list(accountId: String, repo: String, state: String) = emptyList<PullRequestDto>()
    override suspend fun detail(accountId: String, repo: String, number: Int): PrDetailDto = throw NotImplementedError()
    override suspend fun close(accountId: String, repo: String, number: Int) { prs.first { it.number == number }.state = PrState.CLOSED }
    override suspend fun comment(accountId: String, repo: String, number: Int, body: String) {}
}

class PrPipelineTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val paths = OcderPaths(tempDir("home")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val bare: File = tempDir("remote").also { sh(it.parentFile, "git", "clone", "-q", "--bare", gitRepo().path, it.path) }
    private val ws = Workspaces(paths, db, events, clone = { _, _, dest -> sh(dest.parentFile, "git", "clone", "-q", bare.path, dest.path) })
    private val rt = FakeRuntime()
    private val api = FakePrApi()

    @AfterTest fun tearDown() {
        runBlocking { withTimeoutOrNull(10_000) { scope.coroutineContext[Job]!!.cancelAndJoin() } }
        db.close()
    }

    private fun board() = Board(db, events, ws, rt, Planner(rt), scope, BoardConfig(tickMs = 50),
        prs = PrPipeline(api, ws, events, PrConfig(listOf(20L, 40L))))

    private fun write(call: Call, name: String, content: String) {
        File(call.root, name).writeText(content)
        sh(call.root, "git", "add", "-A"); sh(call.root, "git", "commit", "-q", "-m", name)
    }

    private suspend fun waitFor(b: Board, cond: () -> Boolean) = withTimeout(20_000) { while (!cond()) { b.kick(); delay(30) } }

    private suspend fun setup(b: Board, vararg tasks: TaskDraft): String {
        val w = ws.create(NewWorkspace("uzak", WorkspaceType.GITHUB, repo = "sahip/depo", githubAccountId = "acc"))
        val g = b.createGoal(NewGoal("Hedef", "yap", w.id, "a1", listOf("a1")))
        b.approve(PlanDto(g.id, tasks.toList()))
        return g.id
    }

    @Test fun pushesOpensPrAndMergesWhenGreen() = runBlocking {
        rt.default = { c -> write(c, "a.txt", "merhaba"); "ok\nOCDER-STATUS: DONE" }
        api.queue(1, { PrStatus(PrState.OPEN, Mergeable.MERGEABLE, CheckState.PENDING, "s1", false) })
        val b = board(); b.start()
        val gid = setup(b, TaskDraft("t1", "Selam dosyası", "a.txt yaz"))
        waitFor(b) { b.goals.get(gid)?.state == GoalState.DONE }
        val t = b.tasks.all().single()
        assertEquals(TaskState.MERGED, t.state)
        assertEquals(1, t.prNumber)
        assertEquals(1, api.prs.size)
        val pr = api.prs.single()
        assertEquals("ocder/${t.id}", pr.branch)
        assertEquals("main", pr.base)
        assertTrue(pr.body.contains(t.id), pr.body)
        assertEquals(listOf(1 to MergeMethod.SQUASH), api.merges.toList())
        // Dal gerçekten uzak depoya gitti.
        assertEquals("merhaba", sh(bare, "git", "show", "ocder/${t.id}:a.txt"))
    }

    @Test fun autoMergeLeavesMergingToGithub() = runBlocking {
        rt.default = { c -> write(c, "b.txt", "x"); "ok\nOCDER-STATUS: DONE" }
        api.autoMergeAllowed = true
        var polls = 0
        api.default = { p -> polls++; if (polls >= 3) p.state = PrState.MERGED; PrStatus(p.state, Mergeable.MERGEABLE, CheckState.SUCCESS, "s", true) }
        val b = board(); b.start()
        val gid = setup(b, TaskDraft("t1", "Görev", "b.txt"))
        waitFor(b) { b.goals.get(gid)?.state == GoalState.DONE }
        assertTrue(api.merges.isEmpty(), "auto-merge açıkken daemon birleştirmemeli")
        assertTrue(b.tasks.all().single().autoMerge)
    }

    @Test fun redCiGoesBackAsTestFixWithLogAndUpdatesSamePr() = runBlocking {
        var n = 0
        rt.default = { c -> n++; write(c, "c$n.txt", "$n"); "ok\nOCDER-STATUS: DONE" }
        api.failedLogText = "BÜYÜK HATA: AssertionError in FooTest"
        api.queue(1, { PrStatus(PrState.OPEN, Mergeable.MERGEABLE, CheckState.FAILURE, "s1", false, listOf(FailedCheck("check", null, 7))) })
        val b = board(); b.start()
        val gid = setup(b, TaskDraft("t1", "Görev", "c"))
        waitFor(b) { b.goals.get(gid)?.state == GoalState.DONE }
        val t = b.tasks.all().single()
        assertEquals("test_fix", t.role)
        assertEquals(1, t.attempts)
        assertEquals(1, api.prs.size, "ikinci denemede aynı PR güncellenmeli")
        val second = rt.calls.filter { !it.readOnly }[1].prompt
        assertTrue(second.contains("BÜYÜK HATA") && second.contains("PR #1 kırmızı"), second)
        assertEquals("2", sh(bare, "git", "show", "ocder/${t.id}:c2.txt"))
    }

    @Test fun conflictGoesBackToSameAgentWithMergeInstruction() = runBlocking {
        var n = 0
        rt.default = { c -> n++; write(c, "d$n.txt", "$n"); "ok\nOCDER-STATUS: DONE" }
        api.queue(1, { PrStatus(PrState.OPEN, Mergeable.CONFLICTING, CheckState.SUCCESS, "s1", false) })
        val b = board(); b.start()
        val gid = setup(b, TaskDraft("t1", "Görev", "d"))
        waitFor(b) { b.goals.get(gid)?.state == GoalState.DONE }
        val prompts = rt.calls.filter { !it.readOnly }.map { it.prompt }
        assertTrue(prompts[1].contains("git merge origin/main"), prompts[1])
        assertEquals("a1", b.tasks.all().single().preferAgentId)
    }

    @Test fun closedPrFailsTheTask() = runBlocking {
        rt.default = { c -> write(c, "e.txt", "x"); "ok\nOCDER-STATUS: DONE" }
        api.default = { p -> p.state = PrState.CLOSED; PrStatus(PrState.CLOSED, Mergeable.UNKNOWN, CheckState.NONE, "s", false) }
        val b = board(); b.start()
        setup(b, TaskDraft("t1", "Görev", "e"))
        waitFor(b) { b.tasks.all().singleOrNull()?.state == TaskState.FAILED }
        assertTrue(b.tasks.all().single().lastStatus!!.contains("kapatıldı"))
    }

    @Test fun nothingCommittedMeansNoPr() = runBlocking {
        rt.default = { "değişiklik gerekmedi\nOCDER-STATUS: DONE" }
        val b = board(); b.start()
        val gid = setup(b, TaskDraft("t1", "Görev", "boş"))
        waitFor(b) { b.goals.get(gid)?.state == GoalState.DONE }
        assertTrue(api.prs.isEmpty())
        assertNull(b.tasks.all().single().prNumber)
    }

    @Test fun pollIntervalGrowsAndCaps() {
        val c = PrConfig()
        assertEquals(30_000, c.interval(0))
        assertEquals(60_000, c.interval(1))
        assertEquals(600_000, c.interval(99))
    }

    @Test fun workspacePatchTogglesPrModeAndClearsTestCommand() = runBlocking {
        val w = ws.create(NewWorkspace("uzak2", WorkspaceType.GITHUB, repo = "sahip/depo", githubAccountId = "acc", testCommand = "true"))
        assertTrue(ws.usesPullRequests(w))
        val off = ws.patch(w.id, WorkspacePatch(pullRequests = false, mergeMethod = MergeMethod.REBASE))
        assertEquals(false, ws.usesPullRequests(off))
        assertEquals(MergeMethod.REBASE, off.mergeMethod)
        assertEquals("true", off.testCommand)
        assertNull(ws.patch(w.id, WorkspacePatch(testCommand = "  ")).testCommand)
    }
}
