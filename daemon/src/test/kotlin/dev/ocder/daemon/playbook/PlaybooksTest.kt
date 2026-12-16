package dev.ocder.daemon.playbook

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.board.Board
import dev.ocder.daemon.board.BoardConfig
import dev.ocder.daemon.board.Call
import dev.ocder.daemon.board.FakeRuntime
import dev.ocder.daemon.board.Planner
import dev.ocder.daemon.gitRepo
import dev.ocder.daemon.sh
import dev.ocder.daemon.tempDir
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.NewPlaybook
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.OnErrorKind
import dev.ocder.shared.PlaybookStepDto
import dev.ocder.shared.RunState
import dev.ocder.shared.StepConditionDto
import dev.ocder.shared.StepRunState
import dev.ocder.shared.TargetKind
import dev.ocder.shared.TriggerDto
import dev.ocder.shared.TriggerKind
import dev.ocder.shared.WorkspaceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybooksTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val paths = OcderPaths(tempDir("home")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val ws = Workspaces(paths, db, events)
    private val rt = FakeRuntime()
    private val repo = gitRepo()
    private val zone = ZoneId.of("Europe/Istanbul")
    private var now = at("2026-12-16T22:00")
    private val board = Board(db, events, ws, rt, Planner(rt), scope, BoardConfig(tickMs = 50, maxAttempts = 1), agentExists = { it in setOf("a1", "a2") })
    private val pb = Playbooks(
        db, events, board, scope, agentExists = { it in setOf("a1", "a2") }, roleAgents = { null },
        workspaceExists = { ws.get(it) != null }, testCommandOf = { null },
        cfg = PlaybookConfig(tickMs = 3_600_000, pollMs = 50, graceMs = 60_000), zone = { zone }, nowMillis = { now },
    )
    private val wsId by lazy { runBlocking { ws.create(NewWorkspace("proje", WorkspaceType.LOCAL, repo.path)).id } }

    init { board.start() }
    // Arka plan döngüleri bitmeden veritabanı kapatılırsa sızan hata sonraki testi (runTest) düşürür.
    @AfterTest fun tearDown() {
        runBlocking { withTimeoutOrNull(10_000) { scope.coroutineContext[Job]!!.cancelAndJoin() } }
        db.close()
    }

    private fun at(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    private fun commit(c: Call, name: String) {
        File(c.root, name).writeText(c.prompt.take(50))
        sh(c.root, "git", "add", "-A"); sh(c.root, "git", "commit", "-q", "-m", name)
    }

    private suspend fun waitRun(pbId: String, state: RunState) = withTimeout(30_000) {
        while (pb.runs.all().none { it.playbookId == pbId && it.state == state }) { board.kick(); delay(50) }
        pb.runs.all().first { it.playbookId == pbId && it.state == state }
    }

    @Test fun nightlyMaintenanceExampleRunsEndToEnd() = runBlocking {
        rt.default = { c ->
            if (c.agentId == "a1") { commit(c, "deps.txt"); "Bağımlılıklar güncellendi\nOCDER-STATUS: DONE" }
            else { commit(c, "review.txt"); "Risk yok\nOCDER-STATUS: DONE" }
        }
        val p = pb.create(NewPlaybook(
            "Gece bakımı", workspaceId = wsId,
            triggers = listOf(TriggerDto(TriggerKind.CRON, cron = "0 2 * * *")),
            steps = listOf(
                PlaybookStepDto("Bağımlılıkları güncelle, testleri çalıştır.", TargetKind.AGENT, agentId = "a1"),
                PlaybookStepDto("{{adım.1.dal}} dalındaki değişiklikleri incele ({{tarih}}).", TargetKind.AGENT, agentId = "a2", condition = StepConditionDto(status = "DONE")),
                PlaybookStepDto("İnceleme: {{adım.2.sonuç}}", TargetKind.NOTIFY),
            ),
        ))
        now = at("2026-12-17T01:59"); pb.tick()
        assertTrue(pb.runs.all().isEmpty())
        now = at("2026-12-17T02:00") + 20_000; pb.tick()
        val r = waitRun(p.id, RunState.DONE)
        assertTrue(r.trigger.startsWith("zaman"), r.trigger)
        assertEquals(listOf(StepRunState.DONE, StepRunState.DONE, StepRunState.DONE), r.steps.map { it.state })
        val step1Branch = r.steps[0].branch!!
        assertTrue(rt.calls.first { it.agentId == "a2" }.prompt.contains("$step1Branch dalındaki"))
        assertTrue(rt.calls.first { it.agentId == "a2" }.prompt.contains("2026-12-17"))
        assertTrue(events.since(0).any { it.type == "notify" && it.payload.toString().contains("İnceleme: Risk yok") })
        assertTrue(File(repo, "deps.txt").exists() && File(repo, "review.txt").exists(), "adımlar ana dala birleşti")
        pb.tick() // aynı tetik ikinci kez çalışmaz
        assertEquals(1, pb.runs.all().size)
    }

    @Test fun retryThenStopAndConditionSkip() = runBlocking {
        var n = 0
        rt.default = { c -> n++; if (n == 1) throw IllegalStateException("ağ") else { commit(c, "ok$n.txt"); "tamam\nOCDER-STATUS: DONE" } }
        val p = pb.create(NewPlaybook("Tekrar", workspaceId = wsId, steps = listOf(
            PlaybookStepDto("bir", TargetKind.AGENT, agentId = "a1", onError = OnErrorKind.RETRY, retries = 1),
            PlaybookStepDto("hata varsa düzelt", TargetKind.AGENT, agentId = "a1", condition = StepConditionDto(contains = "hata")),
            PlaybookStepDto("son", TargetKind.NOTIFY),
        )))
        val r = waitRun(p.id.also { pb.runNow(it) }, RunState.DONE)
        assertEquals(2, r.steps[0].attempts)
        assertEquals(StepRunState.SKIPPED, r.steps[1].state)
        assertEquals(StepRunState.DONE, r.steps[2].state)

        rt.default = { throw IllegalStateException("kalıcı") }
        val p2 = pb.create(NewPlaybook("Dur", workspaceId = wsId, steps = listOf(
            PlaybookStepDto("bir", TargetKind.AGENT, agentId = "a1"),
            PlaybookStepDto("asla", TargetKind.NOTIFY),
        )))
        pb.runNow(p2.id)
        val r2 = waitRun(p2.id, RunState.FAILED)
        assertEquals(StepRunState.PENDING, r2.steps[1].state)
    }

    @Test fun afterPlaybookTriggerAndMissedPolicy() = runBlocking {
        val first = pb.create(NewPlaybook("İlk", steps = listOf(PlaybookStepDto("ilk bitti", TargetKind.NOTIFY))))
        val second = pb.create(NewPlaybook("İkinci", steps = listOf(PlaybookStepDto("ikinci", TargetKind.NOTIFY)),
            triggers = listOf(TriggerDto(TriggerKind.AFTER_PLAYBOOK, refId = first.id, onStatus = "DONE"))))
        pb.start()
        delay(200)
        pb.runNow(first.id)
        waitRun(second.id, RunState.DONE)

        // Telefon uykudayken kaçan tetik: catchUp kapalıysa ve çok eskiyse atlanır, açıksa bir kez çalışır.
        val skip = pb.create(NewPlaybook("Kaçır", catchUp = false, steps = listOf(PlaybookStepDto("x", TargetKind.NOTIFY)), triggers = listOf(TriggerDto(TriggerKind.CRON, cron = "0 3 * * *"))))
        val once = pb.create(NewPlaybook("Yakala", steps = listOf(PlaybookStepDto("x", TargetKind.NOTIFY)), triggers = listOf(TriggerDto(TriggerKind.CRON, cron = "0 * * * *"))))
        now = at("2026-12-17T09:30"); pb.tick()
        assertNull(pb.runs.all().firstOrNull { it.playbookId == skip.id })
        waitRun(once.id, RunState.DONE)
        assertEquals(1, pb.runs.all().count { it.playbookId == once.id })
    }

    @Test fun validation() {
        fun bad(p: NewPlaybook) = assertFailsWith<IllegalArgumentException> { pb.create(p) }
        bad(NewPlaybook("", steps = listOf(PlaybookStepDto("x", TargetKind.NOTIFY))))
        bad(NewPlaybook("x", steps = emptyList()))
        bad(NewPlaybook("x", steps = listOf(PlaybookStepDto("x", TargetKind.AGENT, agentId = "yok00000"))))
        bad(NewPlaybook("x", steps = listOf(PlaybookStepDto("x", TargetKind.AGENT, agentId = "a1")))) // çalışma alanı yok
        bad(NewPlaybook("x", steps = listOf(PlaybookStepDto("x", TargetKind.NOTIFY)), triggers = listOf(TriggerDto(TriggerKind.CRON, cron = "61 * * * *"))))
        bad(NewPlaybook("x", steps = listOf(PlaybookStepDto("x", TargetKind.NOTIFY)), triggers = listOf(TriggerDto(TriggerKind.AT, at = "yarın"))))
        bad(NewPlaybook("x", steps = listOf(PlaybookStepDto("x", TargetKind.NOTIFY, onError = OnErrorKind.RETRY, retries = 0))))
    }
}
