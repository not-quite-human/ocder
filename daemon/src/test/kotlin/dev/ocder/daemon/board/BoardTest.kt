package dev.ocder.daemon.board

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.gitRepo
import dev.ocder.daemon.sh
import dev.ocder.daemon.tempDir
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.GoalState
import dev.ocder.shared.NewGoal
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.PlanDto
import dev.ocder.shared.TaskDraft
import dev.ocder.shared.TaskPatch
import dev.ocder.shared.TaskState
import dev.ocder.shared.WorkspaceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoardTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val paths = OcderPaths(tempDir("home")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val ws = Workspaces(paths, db, events)
    private val rt = FakeRuntime()
    private val repo = gitRepo()

    // Arka plan döngüleri bitmeden veritabanı kapatılırsa sızan hata sonraki testi (runTest) düşürür.
    @AfterTest fun tearDown() {
        runBlocking { withTimeoutOrNull(10_000) { scope.coroutineContext[Job]!!.cancelAndJoin() } }
        db.close()
    }

    private fun board(maxAttempts: Int = 3) =
        Board(db, events, ws, rt, Planner(rt), scope, BoardConfig(tickMs = 50, maxAttempts = maxAttempts))

    private fun write(call: Call, name: String, content: String) {
        File(call.root, name).writeText(content)
        sh(call.root, "git", "add", "-A"); sh(call.root, "git", "commit", "-q", "-m", name)
    }

    private suspend fun waitFor(b: Board, msg: String, cond: () -> Boolean) = withTimeout(20_000) {
        while (!cond()) { b.kick(); delay(50) }
    }

    private suspend fun retryGit(block: () -> Unit) {
        repeat(20) { i -> try { block(); return } catch (e: IllegalStateException) { if (i == 19) throw e; delay(100) } }
    }

    private suspend fun setup(b: Board, tasks: List<TaskDraft>, members: List<String> = listOf("a1", "a2")): String {
        val w = ws.create(NewWorkspace("proje", WorkspaceType.LOCAL, repo.path))
        val g = b.createGoal(NewGoal("Hedef", "bir şey yap", w.id, members.first(), members))
        b.approve(PlanDto(g.id, tasks))
        return g.id
    }

    @Test fun runsTasksInDependencyOrderAndMerges() = runBlocking {
        rt.default = { c -> write(c, (c.taskId ?: "x") + ".txt", c.prompt.lineSequence().first()); "ok\nOCDER-STATUS: DONE" }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("t1", "Birinci", "1"), TaskDraft("t2", "İkinci", "2", deps = listOf("t1")), TaskDraft("t3", "Üçüncü", "3")))
        waitFor(b, "bitiş") { b.goals.get(gid)?.state == GoalState.DONE }
        val ts = b.tasks.all()
        assertTrue(ts.all { it.state == TaskState.MERGED }, ts.toString())
        // t2, t1 birleşmeden başlamamalı: t2'nin worktree'sinde t1'in dosyası bulunmalı.
        val t1 = ts.first { it.title == "Birinci" }; val t2 = ts.first { it.title == "İkinci" }
        val t2call = rt.calls.first { it.taskId == t2.id }
        assertTrue(File(repo, "${t1.id}.txt").exists(), repo.list()!!.toList().toString())
        assertTrue(rt.calls.indexOfFirst { it.taskId == t1.id } < rt.calls.indexOf(t2call), rt.calls.toString())
        assertEquals("main", sh(repo, "git", "symbolic-ref", "--short", "HEAD"))
        val log = sh(repo, "git", "log", "--oneline"); assertTrue(log.contains("Ocder: İkinci"), log)
    }

    @Test fun parallelTasksUseDifferentAgents() = runBlocking {
        val seen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        rt.default = { c -> seen += c.agentId; Thread.sleep(300); write(c, c.taskId + ".txt", "x"); "OCDER-STATUS: DONE" }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("a", "A", ""), TaskDraft("b", "B", "")))
        waitFor(b, "bitiş") { b.goals.get(gid)?.state == GoalState.DONE }
        assertEquals(setOf("a1", "a2"), seen)
    }

    @Test fun missingStatusGetsOneReminderThenQuestion() = runBlocking {
        rt.default = { "durum yazmayı unuttum" }
        val b = board(); b.start()
        setup(b, listOf(TaskDraft("a", "A", "")), listOf("a1"))
        waitFor(b, "soru") { b.tasks.all().single().state == TaskState.QUESTION }
        assertEquals(2, rt.calls.size)
        assertTrue(rt.calls[1].prompt.contains("durum satırı yok"))
    }

    @Test fun reminderCanRecoverStatus() = runBlocking {
        rt.script += { c -> write(c, "f.txt", "x"); "unuttum" }
        rt.script += { "OCDER-STATUS: DONE" }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("a", "A", "")), listOf("a1"))
        waitFor(b, "bitiş") { b.goals.get(gid)?.state == GoalState.DONE }
    }

    @Test fun answerRequeuesQuestion() = runBlocking {
        rt.script += { "OCDER-STATUS: QUESTION: Hangi renk?" }
        rt.default = { c -> write(c, "renk.txt", "mavi"); assertTrue(c.prompt.contains("mavi olsun")); "OCDER-STATUS: DONE" }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("a", "A", "")), listOf("a1"))
        waitFor(b, "soru") { b.tasks.all().single().state == TaskState.QUESTION }
        assertEquals("Hangi renk?", b.tasks.all().single().lastStatus)
        b.patch(b.tasks.all().single().id, TaskPatch(answer = "mavi olsun"))
        waitFor(b, "bitiş") { b.goals.get(gid)?.state == GoalState.DONE }
    }

    @Test fun conflictSendsTaskBackThenMerges() = runBlocking {
        // İki görev aynı dosyayı değiştiriyor; ikincisi çakışmayla geri dönmeli, sonra çözülmeli.
        var attempt = 0
        rt.default = { c ->
            if (c.prompt.contains("çakışma")) {
                sh(c.root, "git", "merge", "main", "-X", "theirs", "-q", "-m", "çöz")
                "OCDER-STATUS: DONE"
            } else { attempt++; write(c, "README.md", "değişiklik ${c.taskId}\n"); Thread.sleep(200); "OCDER-STATUS: DONE" }
        }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("a", "A", ""), TaskDraft("b", "B", "")))
        waitFor(b, "bitiş") { b.goals.get(gid)?.state == GoalState.DONE }
        assertTrue(rt.calls.any { it.prompt.contains("çakışma") })
        assertTrue(b.tasks.all().all { it.state == TaskState.MERGED })
    }

    @Test fun failingTestsRetryThenFail() = runBlocking {
        var n = 0
        rt.default = { c -> write(c, "x.txt", "x${n++}"); "OCDER-STATUS: DONE" }
        val w = ws.create(NewWorkspace("proje", WorkspaceType.LOCAL, repo.path, testCommand = "exit 3"))
        val b = Board(db, events, ws, rt, Planner(rt), scope, BoardConfig(tickMs = 50, maxAttempts = 2)); b.start()
        val g = b.createGoal(NewGoal("H", "h", w.id, "a1", listOf("a1")))
        b.approve(PlanDto(g.id, listOf(TaskDraft("a", "A", ""))))
        waitFor(b, "başarısız") { b.tasks.all().single().state == TaskState.FAILED }
        assertTrue(b.tasks.all().single().lastStatus!!.contains("Testler başarısız"))
        assertEquals("ilk", sh(repo, "git", "log", "-1", "--format=%s"))
    }

    @Test fun dirtyWorkspaceBlocksMergeWithoutLosingWork() = runBlocking {
        rt.default = { c -> write(c, "x.txt", "x"); "OCDER-STATUS: DONE" }
        File(repo, "README.md").appendText("kullanıcının kaydedilmemiş değişikliği\n")
        val b = board(); b.start()
        setup(b, listOf(TaskDraft("a", "A", "")), listOf("a1"))
        delay(1500)
        assertTrue(b.tasks.all().single().state in setOf(TaskState.DONE, TaskState.MERGING))
        assertTrue(File(repo, "README.md").readText().contains("kaydedilmemiş"))
        // Pano aynı anda git çalıştırabilir (index.lock); kısa bir yeniden deneme yarışı önler.
        retryGit { sh(repo, "git", "checkout", "README.md") }
        waitFor(b, "birleşme") { b.tasks.all().single().state == TaskState.MERGED }
    }

    @Test fun stopAbortsAndRequeues() = runBlocking {
        rt.default = { Thread.sleep(1500); "OCDER-STATUS: DONE" }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("a", "A", "")), listOf("a1"))
        waitFor(b, "çalışıyor") { b.tasks.all().single().state == TaskState.RUNNING }
        b.stop(gid)
        assertEquals(TaskState.QUEUED, b.tasks.all().single().state)
        assertTrue(rt.aborted.isNotEmpty())
        delay(2000)
        assertEquals(TaskState.QUEUED, b.tasks.all().single().state) // durdurulmuş hedefte sonuç yok sayılır
    }

    @Test fun cancelStopsRunningTaskAndKeepsItCancelled() = runBlocking {
        rt.default = { Thread.sleep(1500); "OCDER-STATUS: DONE" }
        val b = board(); b.start()
        setup(b, listOf(TaskDraft("a", "A", ""), TaskDraft("b", "B", "", deps = listOf("a"))), listOf("a1"))
        waitFor(b, "çalışıyor") { b.tasks.all().any { it.state == TaskState.RUNNING } }
        val running = b.tasks.all().single { it.state == TaskState.RUNNING }
        val queued = b.tasks.all().single { it.id != running.id }
        b.cancel(running.id)
        assertTrue(running.id in rt.aborted)
        // Kuyruktaki görev de iptal edilebilir.
        assertEquals(TaskState.CANCELLED, b.cancel(queued.id).state)
        delay(2000)
        assertEquals(TaskState.CANCELLED, b.tasks.get(running.id)!!.state, "ajan bitse de iptal kalır")
        assertEquals(TaskState.CANCELLED, b.tasks.get(queued.id)!!.state, "iptal edilen görev bir daha alınmaz")
    }

    @Test fun cancelGoalCancelsEveryUnmergedTask() = runBlocking {
        rt.default = { Thread.sleep(1500); "OCDER-STATUS: DONE" }
        val b = board(); b.start()
        val gid = setup(b, listOf(TaskDraft("a", "A", ""), TaskDraft("b", "B", "")), listOf("a1"))
        waitFor(b, "çalışıyor") { b.tasks.all().any { it.state == TaskState.RUNNING } }
        assertEquals(dev.ocder.shared.GoalState.CANCELLED, b.cancelGoal(gid).state)
        delay(2000)
        assertTrue(b.tasks.all().all { it.state == TaskState.CANCELLED }, b.tasks.all().map { it.state }.toString())
        assertTrue(runCatching { b.approve(PlanDto(gid, listOf(TaskDraft("c", "C", "")))) }.isFailure)
    }

    @Test fun recoverRequeuesInterruptedTasks() = runBlocking {
        rt.default = { Thread.sleep(100_000); "" }
        val b = board(); b.start()
        setup(b, listOf(TaskDraft("a", "A", "")), listOf("a1"))
        waitFor(b, "çalışıyor") { b.tasks.all().single().state == TaskState.RUNNING }
        val b2 = Board(db, events, ws, FakeRuntime(), Planner(rt), CoroutineScope(Dispatchers.Default), BoardConfig(tickMs = 50))
        b2.recover()
        assertEquals(TaskState.QUEUED, b2.tasks.all().single().state)
    }

    @Test fun rateLimitedAgentFallsBackToNextOptionWithoutLosingTask() = runBlocking {
        val router = dev.ocder.daemon.routing.Router(db, events, { it in setOf("a1", "a2") })
        router.update("routine", dev.ocder.shared.RolePatch(agentIds = listOf("a1", "a2")))
        rt.default = { c ->
            if (c.agentId == "a1") throw dev.ocder.daemon.provider.AllKeysLimitedException(600_000, "sınır")
            write(c, "x.txt", "x"); "ok\nOCDER-STATUS: DONE"
        }
        val b = Board(db, events, ws, rt, Planner(rt), scope, BoardConfig(tickMs = 50, maxAttempts = 1), router = router)
        b.start()
        val gid = setup(b, listOf(TaskDraft("t1", "Bir", "1")), members = listOf("a1"))
        waitFor(b, "bitiş") { b.goals.get(gid)?.state == GoalState.DONE }
        val t = b.tasks.all().single()
        assertEquals(TaskState.MERGED, t.state)
        assertEquals(0, t.attempts)
        assertEquals(listOf("a1", "a2"), rt.calls.map { it.agentId }.distinct())
    }

    @Test fun apiAgentsGetDeterministicRepoSummary() = runBlocking {
        rt.default = { c -> write(c, "y.txt", "y"); "ok\nOCDER-STATUS: DONE" }
        val b = Board(db, events, ws, rt, Planner(rt), scope, BoardConfig(tickMs = 50), needsContext = { it == "a1" })
        b.start()
        val gid = setup(b, listOf(TaskDraft("t1", "Bir", "1")), members = listOf("a1"))
        waitFor(b, "bitiş") { b.goals.get(gid)?.state == GoalState.DONE }
        val p = rt.calls.first().prompt
        assertTrue(p.contains("DEPO ÖZETİ") && p.contains("README.md"), p)
    }
}
