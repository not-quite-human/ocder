package dev.ocder.daemon.playbook

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.Log
import dev.ocder.daemon.board.Board
import dev.ocder.daemon.newId
import dev.ocder.shared.GoalState
import dev.ocder.shared.NewGoal
import dev.ocder.shared.NewPlaybook
import dev.ocder.shared.OnErrorKind
import dev.ocder.shared.PlaybookDto
import dev.ocder.shared.PlaybookStepDto
import dev.ocder.shared.RunDto
import dev.ocder.shared.RunState
import dev.ocder.shared.StepConditionDto
import dev.ocder.shared.StepRunDto
import dev.ocder.shared.StepRunState
import dev.ocder.shared.TargetKind
import dev.ocder.shared.TaskState
import dev.ocder.shared.TriggerDto
import dev.ocder.shared.TriggerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap

data class PlaybookConfig(
    val tickMs: Long = 30_000,
    val pollMs: Long = 2_000,
    /** catchUp kapalıyken bundan eski kaçmış tetikler atlanır. */
    val graceMs: Long = 120_000,
)

/**
 * 2.14-2.19 Playbook'lar: sıralı prompt adımları, zamanlı ve olaylı tetikleyiciler, koşullar,
 * değişkenler ve hata politikası. Zamanlayıcı daemon içindedir; her adım panoya görev olarak girer,
 * böylece izin, yönlendirme, sınır ve bütçe kuralları aynen uygulanır.
 */
class Playbooks(
    db: Db,
    private val events: EventBus,
    private val board: Board,
    private val scope: CoroutineScope,
    private val agentExists: (String) -> Boolean,
    /** Rolün sıralı ajan listesi (yönlendirme tablosu). */
    private val roleAgents: (String) -> List<String>?,
    private val workspaceExists: (String) -> Boolean,
    private val testCommandOf: (String) -> String?,
    private val cfg: PlaybookConfig = PlaybookConfig(),
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val nowMillis: () -> Long = System::currentTimeMillis,
    /** Daemon'un verdiği ek değişkenler (ör. `{{son_istekler}}`); adım çalışırken hesaplanır. */
    private val extraVars: () -> Map<String, String> = { emptyMap() },
) {
    val playbooks = db.table("playbooks", PlaybookDto.serializer()) { it.id }
    val runs = db.table("playbook_runs", RunDto.serializer()) { it.id }
    private val settings = db
    private val jobs = ConcurrentHashMap<String, Job>()

    // ------------------------------------------------------------------ CRUD

    fun list(): List<PlaybookDto> = playbooks.all()

    fun create(req: NewPlaybook): PlaybookDto {
        val p = validate(PlaybookDto(newId(), req.name.trim(), req.description.trim(), req.enabled, req.workspaceId, req.steps, req.triggers, req.catchUp, nowMillis()))
        playbooks.put(p)
        markChecked(p.id, nowMillis())
        events.emit("playbook.updated", "id" to p.id)
        return p
    }

    fun update(id: String, req: NewPlaybook): PlaybookDto {
        val cur = playbooks.get(id) ?: throw NoSuchElementException("playbook yok")
        val p = validate(cur.copy(name = req.name.trim(), description = req.description.trim(), enabled = req.enabled, workspaceId = req.workspaceId, steps = req.steps, triggers = req.triggers, catchUp = req.catchUp))
        playbooks.put(p)
        // Değişen zamanlama geçmişe dönük tetik üretmesin.
        if (cur.triggers != p.triggers || (!cur.enabled && p.enabled)) markChecked(id, nowMillis())
        events.emit("playbook.updated", "id" to id)
        return p
    }

    fun delete(id: String) {
        playbooks.get(id) ?: throw NoSuchElementException("playbook yok")
        runs.all().filter { it.playbookId == id && it.state == RunState.RUNNING }.forEach { stop(it.id) }
        playbooks.delete(id)
        events.emit("playbook.deleted", "id" to id)
    }

    /** Kaydetmeden doğrular (yapay zekânın yazdığı taslak için). */
    fun check(req: NewPlaybook) {
        validate(PlaybookDto("taslak00", req.name.trim(), req.description.trim(), req.enabled, req.workspaceId, req.steps, req.triggers, req.catchUp, nowMillis()))
    }

    fun validate(p: PlaybookDto): PlaybookDto {
        require(p.name.length in 1..60) { "ad 1-60 karakter olmalı" }
        require(p.description.length <= 2000) { "açıklama çok uzun" }
        require(p.steps.size in 1..50) { "1-50 adım olmalı" }
        require(p.triggers.size <= 20) { "en fazla 20 tetikleyici" }
        p.workspaceId?.let { require(workspaceExists(it)) { "çalışma alanı yok" } }
        p.steps.forEachIndexed { i, s ->
            val n = i + 1
            require(s.prompt.isNotBlank() && s.prompt.length <= 20_000) { "adım $n: prompt 1-20000 karakter olmalı" }
            when (s.target) {
                TargetKind.AGENT -> require(s.agentId != null && agentExists(s.agentId!!)) { "adım $n: ajan yok" }
                TargetKind.ROLE -> require(s.role != null && roleAgents(s.role!!) != null) { "adım $n: rol yok" }
                TargetKind.GOAL -> require((s.agentId != null && agentExists(s.agentId!!)) || (s.role != null && roleAgents(s.role!!) != null)) { "adım $n: hedefe dönüştürmek için lider ajan ya da rol gerekli" }
                TargetKind.NOTIFY -> Unit
            }
            if (s.target != TargetKind.NOTIFY) {
                val ws = s.workspaceId ?: p.workspaceId
                require(ws != null && workspaceExists(ws)) { "adım $n: çalışma alanı gerekli" }
            }
            if (s.onError == OnErrorKind.RETRY) require(s.retries in 1..10) { "adım $n: tekrar sayısı 1-10" }
            s.condition?.status?.let { require(it in setOf("DONE", "FAILED", "SKIPPED")) { "adım $n: koşul durumu DONE/FAILED/SKIPPED" } }
        }
        p.triggers.forEach { t ->
            when (t.kind) {
                TriggerKind.CRON -> Cron.parse(t.cron ?: throw IllegalArgumentException("cron ifadesi gerekli"))
                TriggerKind.AT -> parseAt(t.at ?: throw IllegalArgumentException("saat gerekli"))
                TriggerKind.AFTER_PLAYBOOK, TriggerKind.AFTER_GOAL, TriggerKind.AFTER_TASK -> require(t.refId?.matches(Regex("^[a-z0-9]{8}$")) == true) { "izlenecek kimlik gerekli" }
            }
            t.onStatus?.let { require(it in setOf("DONE", "FAILED")) { "tetik durumu DONE ya da FAILED" } }
            if (t.kind == TriggerKind.AFTER_PLAYBOOK) require(t.refId != p.id) { "playbook kendini tetikleyemez" }
        }
        return p
    }

    private fun parseAt(s: String): LocalDateTime = runCatching { LocalDateTime.parse(s) }.getOrElse { throw IllegalArgumentException("saat biçimi: 2026-12-17T02:00") }

    // ------------------------------------------------------------------ zamanlayıcı

    fun start(): Job {
        recover()
        scope.launch { listenEvents() }
        return scope.launch {
            while (isActive) {
                runCatching { tick() }.onFailure { Log.error("playbook zamanlayıcı", it) }
                delay(cfg.tickMs)
            }
        }
    }

    private fun lastChecked(id: String): Long? = settings.setting("pb.checked.$id")?.toLongOrNull()
    private fun markChecked(id: String, t: Long) = settings.setSetting("pb.checked.$id", t.toString())

    /** 2.15 + 2.19 Zamanlı tetikler. Uykuda kaçan tetik uyanınca bir kez çalışır (catchUp). */
    fun tick() {
        val now = nowMillis()
        val z = zone()
        val nowZ = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), z)
        for (p in playbooks.all().filter { it.enabled }) {
            val last = lastChecked(p.id) ?: p.createdAt
            val lastZ = ZonedDateTime.ofInstant(Instant.ofEpochMilli(last), z)
            var due: Pair<String, Long>? = null
            for (t in p.triggers) {
                val at: ZonedDateTime? = when (t.kind) {
                    TriggerKind.CRON -> runCatching { Cron.parse(t.cron!!).next(lastZ) }.getOrNull()
                    TriggerKind.AT -> runCatching { parseAt(t.at!!).atZone(z) }.getOrNull()?.takeIf { it.isAfter(lastZ) }
                    else -> null
                }
                if (at != null && !at.isAfter(nowZ)) {
                    val label = if (t.kind == TriggerKind.CRON) "zaman: ${t.cron}" else "saat: ${t.at}"
                    if (due == null || at.toInstant().toEpochMilli() > due.second) due = label to at.toInstant().toEpochMilli()
                }
            }
            markChecked(p.id, now)
            val d = due ?: continue
            if (!p.catchUp && now - d.second > cfg.graceMs) {
                events.emit("playbook.missed", "id" to p.id, "trigger" to d.first)
                continue
            }
            launchRun(p, d.first)
        }
    }

    /** 2.15 "Şu bitince" tetikleri: playbook, hedef ya da görev bitişleri. */
    private suspend fun listenEvents() { events.flow.collect { e -> onEvent(e) } }

    private fun onEvent(e: dev.ocder.shared.EventDto) {
        val kind = when (e.type) {
            "playbook.finished" -> TriggerKind.AFTER_PLAYBOOK
            "goal.state" -> TriggerKind.AFTER_GOAL
            "task.state" -> TriggerKind.AFTER_TASK
            else -> return
        }
        val ref = e.payload["id"]?.jsonPrimitive?.contentOrNull ?: return
        val raw = e.payload["state"]?.jsonPrimitive?.contentOrNull ?: return
        val status = when (raw) {
            "DONE", "MERGED" -> "DONE"
            "FAILED", "STOPPED", "CANCELLED" -> "FAILED"
            else -> return
        }
        if (kind == TriggerKind.AFTER_TASK && raw == "DONE") return // görev ancak birleşince biter
        onFinished(kind, ref, status)
    }

    fun onFinished(kind: TriggerKind, ref: String, status: String) {
        for (p in playbooks.all().filter { it.enabled }) {
            val t = p.triggers.firstOrNull { it.kind == kind && it.refId == ref && (it.onStatus == null || it.onStatus == status) } ?: continue
            launchRun(p, "${kind.name.lowercase()} $ref $status".also { Log.info("playbook ${p.name}: $it") }.let { "bitince: $it" })
        }
    }

    // ------------------------------------------------------------------ çalıştırma

    /** Elle ya da tetikle başlatır. Aynı playbook'un çalışan bir koşusu varsa yenisi başlamaz. */
    fun launchRun(p: PlaybookDto, trigger: String): RunDto? {
        if (runs.all().any { it.playbookId == p.id && it.state == RunState.RUNNING }) {
            events.emit("playbook.skipped", "id" to p.id, "reason" to "zaten çalışıyor")
            return null
        }
        val r = runs.put(RunDto(newId(), p.id, p.name, trigger, nowMillis(), steps = p.steps.indices.map { StepRunDto(it) }))
        events.emit("playbook.run", "id" to r.id, "playbookId" to p.id, "trigger" to trigger)
        jobs[r.id] = scope.launch { try { execute(r.id) } finally { jobs.remove(r.id) } }
        return r
    }

    fun runNow(id: String): RunDto {
        val p = playbooks.get(id) ?: throw NoSuchElementException("playbook yok")
        return launchRun(p, "elle") ?: throw IllegalStateException("bu playbook zaten çalışıyor")
    }

    fun stop(runId: String) {
        val r = runs.get(runId) ?: throw NoSuchElementException("çalıştırma yok")
        jobs.remove(runId)?.cancel()
        r.steps.filter { it.state == StepRunState.RUNNING || it.state == StepRunState.WAITING }.forEach { s ->
            s.goalId?.let { g -> scope.launch { runCatching { board.stop(g) } } }
        }
        finish(runId, RunState.STOPPED, "durduruldu")
    }

    /** Daemon yeniden başladıysa yarım kalan koşular kaldıkları adımdan sürer. */
    fun recover() {
        runs.all().filter { it.state == RunState.RUNNING && !jobs.containsKey(it.id) }.forEach { r ->
            jobs[r.id] = scope.launch { try { execute(r.id) } finally { jobs.remove(r.id) } }
        }
    }

    private suspend fun execute(runId: String) {
        val r0 = runs.get(runId) ?: return
        val p = playbooks.get(r0.playbookId) ?: return finish(runId, RunState.FAILED, "playbook silinmiş")
        for (i in p.steps.indices) {
            val cur = runs.get(runId) ?: return
            if (cur.state != RunState.RUNNING) return
            val sr = cur.steps.getOrNull(i) ?: StepRunDto(i)
            if (sr.state in setOf(StepRunState.DONE, StepRunState.SKIPPED)) continue
            if (sr.state == StepRunState.FAILED) return finish(runId, RunState.FAILED, "adım ${i + 1} başarısız")
            val step = p.steps[i]
            val prev = outcomes(cur).lastOrNull()
            if (sr.state == StepRunState.PENDING && step.condition != null && !condition(step.condition!!).test(prev)) {
                setStep(runId, i) { it.copy(state = StepRunState.SKIPPED, finishedAt = nowMillis(), text = "koşul sağlanmadı") }
                continue
            }
            var attempt = sr
            while (true) {
                val result = runStep(runId, p, i, step, attempt)
                if (result.state == StepRunState.DONE) break
                val failures = result.attempts
                when (onError(step).decide(failures)) {
                    OnError.Decision.RETRY -> { attempt = setStep(runId, i) { it.copy(state = StepRunState.PENDING, taskId = null, goalId = null) } ; continue }
                    OnError.Decision.SKIP -> { setStep(runId, i) { it.copy(state = StepRunState.SKIPPED) }; break }
                    OnError.Decision.STOP -> return finish(runId, RunState.FAILED, "adım ${i + 1} başarısız: ${result.text.take(300)}")
                }
            }
        }
        finish(runId, RunState.DONE, null)
    }

    /** Tek adım; sonuç DONE ya da FAILED (deneme sayısı artmış hâliyle). */
    private suspend fun runStep(runId: String, p: PlaybookDto, i: Int, step: PlaybookStepDto, sr0: StepRunDto): StepRunDto {
        var sr = sr0
        val cur = runs.get(runId)!!
        val ws = step.workspaceId ?: p.workspaceId
        val vars = Template.vars(outcomes(cur), mapOf(
            "tarih" to Instant.ofEpochMilli(nowMillis()).atZone(zone()).toLocalDate().toString(),
            "çalışma_alanı" to (ws ?: ""),
            "görev.dal" to (cur.steps.take(i).lastOrNull { it.branch != null }?.branch ?: ""),
            "playbook" to p.name,
        ) + runCatching { extraVars() }.getOrDefault(emptyMap()))
        val prompt = Template.render(step.prompt, vars)
        val title = Template.render(step.title ?: "${p.name} · adım ${i + 1}", vars).take(200)
        if (sr.taskId == null && sr.goalId == null) {
            sr = setStep(runId, i) { it.copy(state = StepRunState.RUNNING, attempts = it.attempts + 1, startedAt = nowMillis()) }
            when (step.target) {
                TargetKind.NOTIFY -> {
                    events.emit("notify", "level" to "info", "text" to prompt.take(2000))
                    return setStep(runId, i) { it.copy(state = StepRunState.DONE, text = prompt, finishedAt = nowMillis()) }
                }
                TargetKind.AGENT, TargetKind.ROLE -> {
                    val members = if (step.target == TargetKind.AGENT) listOf(step.agentId!!) else emptyList()
                    if (step.target == TargetKind.ROLE && roleAgents(step.role!!).isNullOrEmpty()) return fail(runId, i, "'${step.role}' rolünde ajan yok")
                    val (g, t) = runCatching { board.createStepGoal(title, prompt, ws!!, members, step.role, step.agentId) }.getOrElse { return fail(runId, i, it.message ?: "görev oluşturulamadı") }
                    sr = setStep(runId, i) { it.copy(goalId = g.id, taskId = t.id) }
                }
                TargetKind.GOAL -> {
                    val members = step.agentId?.let { listOf(it) } ?: roleAgents(step.role!!).orEmpty()
                    if (members.isEmpty()) return fail(runId, i, "'${step.role}' rolünde ajan yok")
                    val g = runCatching { board.createGoal(NewGoal(title, prompt, ws!!, members.first(), members)) }.getOrElse { return fail(runId, i, it.message ?: "hedef oluşturulamadı") }
                    sr = setStep(runId, i) { it.copy(goalId = g.id) }
                    runCatching { board.plan(g.id) }.onFailure { return fail(runId, i, it.message ?: "planlanamadı") }
                }
            }
        }
        return if (sr.taskId != null) awaitTask(runId, i, sr.taskId!!) else awaitGoal(runId, i, sr.goalId!!, step.autoApprove)
    }

    private suspend fun awaitTask(runId: String, i: Int, taskId: String): StepRunDto {
        while (true) {
            val t = board.tasks.get(taskId) ?: return fail(runId, i, "görev silinmiş")
            val g = board.goals.get(t.goalId)
            when {
                t.state == TaskState.MERGED -> {
                    val ws = g?.workspaceId
                    return setStep(runId, i) {
                        it.copy(state = StepRunState.DONE, text = t.result ?: "", branch = t.branch, testsPassed = ws?.let { w -> testCommandOf(w) != null }, finishedAt = nowMillis())
                    }
                }
                t.state == TaskState.FAILED || t.state == TaskState.CANCELLED -> return fail(runId, i, t.lastStatus ?: t.state.name, t.result, t.branch)
                g?.state == GoalState.STOPPED || g?.state == GoalState.CANCELLED -> return fail(runId, i, "hedef durduruldu")
                t.state == TaskState.QUESTION || t.state == TaskState.BLOCKED -> setStepIfChanged(runId, i, StepRunState.WAITING)
                else -> setStepIfChanged(runId, i, StepRunState.RUNNING)
            }
            delay(cfg.pollMs)
        }
    }

    private suspend fun awaitGoal(runId: String, i: Int, goalId: String, autoApprove: Boolean): StepRunDto {
        while (true) {
            val g = board.goals.get(goalId) ?: return fail(runId, i, "hedef silinmiş")
            when (g.state) {
                GoalState.DONE -> {
                    val ts = board.tasks.all().filter { it.goalId == goalId }
                    val text = ts.joinToString("\n") { "- ${it.title}: ${it.result?.lineSequence()?.firstOrNull { l -> l.isNotBlank() } ?: it.state.name}" }
                    return setStep(runId, i) { it.copy(state = StepRunState.DONE, text = text, branch = ts.lastOrNull()?.branch, finishedAt = nowMillis()) }
                }
                GoalState.FAILED, GoalState.STOPPED, GoalState.CANCELLED -> return fail(runId, i, g.note ?: "hedef ${g.state.name}")
                GoalState.DRAFT -> if (g.note != null) return fail(runId, i, g.note!!.take(500))
                GoalState.AWAITING_APPROVAL -> if (autoApprove) {
                    runCatching { board.approve(board.draft(goalId)) }.onFailure { return fail(runId, i, "plan onaylanamadı: ${it.message}") }
                } else setStepIfChanged(runId, i, StepRunState.WAITING)
                else -> setStepIfChanged(runId, i, StepRunState.RUNNING)
            }
            delay(cfg.pollMs)
        }
    }

    private fun fail(runId: String, i: Int, why: String, text: String? = null, branch: String? = null): StepRunDto =
        setStep(runId, i) { it.copy(state = StepRunState.FAILED, text = (text?.let { t -> "$t\n\n" } ?: "") + "HATA: $why", branch = branch ?: it.branch, finishedAt = nowMillis()) }

    private fun setStepIfChanged(runId: String, i: Int, s: StepRunState) {
        if (runs.get(runId)?.steps?.getOrNull(i)?.state != s) setStep(runId, i) { it.copy(state = s) }
    }

    private fun setStep(runId: String, i: Int, f: (StepRunDto) -> StepRunDto): StepRunDto {
        var out: StepRunDto? = null
        runs.update(runId) { r ->
            val steps = r.steps.toMutableList()
            while (steps.size <= i) steps += StepRunDto(steps.size)
            steps[i] = f(steps[i]).also { out = it }
            r.copy(steps = steps)
        }
        events.emit("playbook.step", "runId" to runId, "index" to i.toString(), "state" to out?.state?.name)
        return out!!
    }

    private fun finish(runId: String, state: RunState, note: String?) {
        val r = runs.update(runId) { if (it.state == RunState.RUNNING) it.copy(state = state, finishedAt = nowMillis(), note = note) else it } ?: return
        if (r.state != state) return
        events.emit("playbook.finished", "id" to r.playbookId, "runId" to runId, "state" to (if (state == RunState.DONE) "DONE" else "FAILED"))
        val level = if (state == RunState.DONE) "info" else "error"
        events.emit("notify", "level" to level, "text" to "Playbook ${if (state == RunState.DONE) "bitti" else if (state == RunState.STOPPED) "durduruldu" else "başarısız"}: ${r.playbookName}${note?.let { " ($it)" } ?: ""}".take(500))
    }

    /** Biten adımların sonuçları, sırayla (atlanan adımlar SKIPPED olarak). */
    private fun outcomes(r: RunDto): List<StepOutcome> = r.steps.takeWhile { it.state in setOf(StepRunState.DONE, StepRunState.FAILED, StepRunState.SKIPPED) }.map { s ->
        val st = when (s.state) { StepRunState.DONE -> StepStatus.DONE; StepRunState.FAILED -> StepStatus.FAILED; else -> StepStatus.SKIPPED }
        StepOutcome(st, s.text, summary = s.text.lineSequence().firstOrNull { it.isNotBlank() && !it.startsWith("OCDER-STATUS") }, branch = s.branch, testsPassed = s.testsPassed)
    }

    companion object {
        fun condition(c: StepConditionDto): Condition = Condition.All(listOfNotNull(
            c.status?.let { Condition.StatusIs(StepStatus.valueOf(it)) },
            c.contains?.let { Condition.Contains(it) },
            c.notContains?.let { Condition.Contains(it, negate = true) },
            c.testsPassed?.let { want -> if (want) Condition.TestsPassed else Condition.Not(Condition.TestsPassed) },
        ))

        fun onError(s: PlaybookStepDto): OnError = when (s.onError) {
            OnErrorKind.STOP -> OnError.Stop
            OnErrorKind.SKIP -> OnError.Skip
            OnErrorKind.RETRY -> OnError.Retry(s.retries.coerceIn(1, 10))
        }
    }
}
