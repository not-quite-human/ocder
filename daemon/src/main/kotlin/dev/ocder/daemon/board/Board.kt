package dev.ocder.daemon.board

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.Log
import dev.ocder.daemon.newId
import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.daemon.policy.AutonomyScope
import dev.ocder.daemon.provider.AllKeysLimitedException
import dev.ocder.daemon.routing.Router
import dev.ocder.daemon.workspace.MergeResult
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentStatus
import dev.ocder.shared.CheckState
import dev.ocder.shared.FlowMemberDto
import dev.ocder.shared.FlowRole
import dev.ocder.shared.GoalDto
import dev.ocder.shared.GoalState
import dev.ocder.shared.NewGoal
import dev.ocder.shared.PlanDto
import dev.ocder.shared.STATUS_INSTRUCTION
import dev.ocder.shared.TaskDraft
import dev.ocder.shared.TaskDto
import dev.ocder.shared.TaskPatch
import dev.ocder.shared.TaskState
import dev.ocder.shared.parseStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class BoardConfig(
    val taskTimeoutMs: Long = 45 * 60_000L,
    val maxAttempts: Int = 3,
    val tickMs: Long = 10_000L,
    /** 3.5 Bu kadar başarısız denemeden sonra görev baş yöneticiye devredilir (yönetici varsa). */
    val handoffAfter: Int = 2,
    /** 3.5 Görev başına yöneticiye en fazla kaç soru danışılır. */
    val maxEscalations: Int = 2,
    /** Otonom modda yönetici yanıtlayamayınca görevliye "kendin karar ver" yanıtı en fazla bu kadar daha verilir. */
    val autoAnswers: Int = 3,
)

/**
 * Görev kuyruğu ve durum makinesi. Tüm kararlar burada, deterministik olarak verilir:
 * dağıtım, hatırlatma, yeniden deneme, zaman aşımı ve birleştirme sırası.
 *
 * QUEUED → ASSIGNED → RUNNING → DONE | BLOCKED | QUESTION | FAILED → MERGING → MERGED
 */
class Board(
    db: Db,
    private val events: EventBus,
    private val workspaces: Workspaces,
    private val runtime: AgentRuntime,
    private val planner: Planner,
    private val scope: CoroutineScope,
    private val cfg: BoardConfig = BoardConfig(),
    private val agentExists: (String) -> Boolean = { true },
    /** Faz 2 yönlendirme tablosu; yoksa hedefin üyeleri sırayla kullanılır. */
    private val router: Router? = null,
    /** 2.13: depoyu kendisi gezemeyen (API) ajanlara deterministik bağlam özeti eklenir. */
    private val needsContext: (String) -> Boolean = { false },
    /** 3.2/3.5 Baş yönetici: soruları yanıtlar, tekrarlanan başarısızlıkları devralır. */
    private val escalation: dev.ocder.daemon.claude.Escalation? = null,
    /** 3.6-3.9 GITHUB çalışma alanlarında görevler PR olarak ilerler; yoksa yerel birleştirme. */
    private val prs: PrPipeline? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Akış: koordinatöre gösterilecek ajanlar (id, ad, tür, model). Boşsa plan akışsız (eski düzen) yapılır. */
    private val roster: () -> List<AgentDto> = { emptyList() },
    /** Otonom mod: çalışma alanının yeri (izinli depoda soru ve plan onayı yok, izinsiz depoda iş yok). */
    private val autonomy: (String) -> AutonomyScope = { AutonomyScope.OFF },
) {
    val goals = db.table("goals", GoalDto.serializer()) { it.id }
    val tasks = db.table("tasks", TaskDto.serializer()) { it.id }
    private val drafts = ConcurrentHashMap<String, FlowPlan>()
    private val busyAgents = ConcurrentHashMap.newKeySet<String>()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val kicks = Channel<Unit>(Channel.CONFLATED)
    private val polling = ConcurrentHashMap.newKeySet<String>()
    /** tick ile durdur/iptal aynı anda çalışmasın: yoksa tick'in eski hedef listesi, az önce kuyruğa dönen görevi yeniden atayabilir. */
    private val loop = Mutex()

    /** Daemon yeniden başladığında yarım kalan işleri kuyruğa geri koyar. */
    fun recover() {
        tasks.all().filter { it.state == TaskState.ASSIGNED || it.state == TaskState.RUNNING }.forEach { t ->
            tasks.put(t.copy(state = TaskState.QUEUED, agentId = null, updatedAt = now()))
        }
        tasks.all().filter { it.state == TaskState.MERGING }.forEach { t -> tasks.put(t.copy(state = TaskState.DONE, updatedAt = now())) }
        // 3.7 Açık PR'lar hemen yeniden sorgulanır.
        tasks.all().filter { it.state == TaskState.PR_OPEN }.forEach { t -> tasks.put(t.copy(nextPollAt = 0)) }
        goals.all().filter { it.state == GoalState.PLANNING }.forEach { g -> goals.put(g.copy(state = GoalState.DRAFT, note = "planlama yarıda kaldı")) }
    }

    fun start(): Job = scope.launch {
        while (isActive) {
            runCatching { tick() }.onFailure { Log.error("pano", it) }
            withTimeoutOrNull(cfg.tickMs) { kicks.receive() }
        }
    }

    fun kick() { kicks.trySend(Unit) }

    // ------------------------------------------------------------------ hedefler

    fun createGoal(req: NewGoal): GoalDto {
        require(req.title.isNotBlank() && req.text.isNotBlank()) { "başlık ve hedef metni gerekli" }
        require(workspaces.get(req.workspaceId) != null) { "çalışma alanı yok" }
        requireAllowed(req.workspaceId)
        val members = (listOf(req.leadAgentId) + req.memberIds).distinct()
        require(members.all(agentExists)) { "bilinmeyen ajan" }
        val g = goals.put(GoalDto(newId(), req.title.trim(), req.text.trim(), req.workspaceId, req.leadAgentId, members, GoalState.DRAFT))
        events.emit("goal.created", "id" to g.id, "title" to g.title)
        return g
    }

    /**
     * Playbook adımı için tek görevli, hemen çalışan hedef (2.19: adımlar görev olarak kuyruğa girer,
     * izin, sınır ve bütçe kuralları aynen geçerli). [members] boşsa görev yönlendirme tablosuyla atanır.
     */
    fun createStepGoal(title: String, text: String, workspaceId: String, members: List<String>, role: String?, preferAgentId: String?): Pair<GoalDto, TaskDto> {
        require(workspaces.get(workspaceId) != null) { "çalışma alanı yok" }
        requireAllowed(workspaceId)
        require(members.all(agentExists)) { "bilinmeyen ajan" }
        val lead = preferAgentId ?: members.firstOrNull() ?: ""
        val g = goals.put(GoalDto(newId(), title.take(200), text, workspaceId, lead, members, GoalState.RUNNING))
        val t = tasks.put(TaskDto(newId(), g.id, title.take(200), text, "code", state = TaskState.QUEUED, updatedAt = now(), role = role, preferAgentId = preferAgentId))
        events.emit("goal.created", "id" to g.id, "title" to g.title)
        kick()
        return g to t
    }

    private fun requireAllowed(workspaceId: String) =
        require(autonomy(workspaceId) != AutonomyScope.FORBIDDEN) { "Otonom mod açık ve bu depoya izin verilmedi" }

    private fun autonomous(goalId: String): Boolean = goals.get(goalId)?.let { autonomy(it.workspaceId) == AutonomyScope.ALLOWED } ?: false

    /** Otonom modda plan kullanıcı onayı beklemeden kuyruğa girer; onaylanamazsa onay bekler ve nedeni nota yazılır. */
    private fun autoApprove(goalId: String): GoalDto? {
        if (!autonomous(goalId)) return null
        return runCatching { approve(draft(goalId)) }.getOrElse { e ->
            goals.update(goalId) { it.copy(note = "Otonom onay olmadı: ${e.message?.take(500)}") }
            null
        }
    }

    /** Lider ajana hedefi böldürür; sonuç onay bekler (otonom modda hemen onaylanır). */
    fun plan(goalId: String) {
        val g = goals.get(goalId) ?: throw NoSuchElementException("hedef yok")
        require(g.state == GoalState.DRAFT || g.state == GoalState.AWAITING_APPROVAL || g.state == GoalState.FAILED) { "hedef şu an planlanamaz" }
        val ws = workspaces.get(g.workspaceId) ?: throw NoSuchElementException("çalışma alanı yok")
        goals.put(g.copy(state = GoalState.PLANNING, note = null))
        events.emit("goal.state", "id" to g.id, "state" to "PLANNING")
        scope.launch {
            val tree = runCatching { workspaces.tree(ws) }.getOrDefault("")
            // Akış: koordinatör (lider) hedefin aday ajanları arasından rolleri kendisi dağıtır.
            val candidates = (listOf(g.leadAgentId) + g.memberIds).toSet()
            val team = runCatching { roster() }.getOrDefault(emptyList()).filter { it.id in candidates }
            val r = runCatching { planner.plan(g.leadAgentId, File(ws.path), g.title, g.text, tree, g.id, team).getOrThrow() }
            if (goals.get(g.id)?.state == GoalState.CANCELLED) return@launch // planlanırken iptal edildi
            r.onSuccess { p ->
                drafts[g.id] = p
                goals.update(g.id) { it.copy(state = GoalState.AWAITING_APPROVAL, note = null) }
                events.emit("goal.planned", "id" to g.id, "count" to p.tasks.size.toString())
                autoApprove(g.id)
            }.onFailure { e ->
                goals.update(g.id) { it.copy(state = GoalState.DRAFT, note = "Plan üretilemedi: ${e.message?.take(2000)}") }
                events.emit("goal.state", "id" to g.id, "state" to "DRAFT", "error" to e.message?.take(300))
            }
        }
    }

    /**
     * 3.1 `split_goal`: baş yönetici planı kendisi yazar; doğrulanıp taslak olarak saklanır ve
     * `approve` ile kuyruğa girer (lider ajana ayrıca böldürülmez).
     */
    fun setDraft(goalId: String, list: List<TaskDraft>, flow: List<FlowMemberDto> = emptyList()): GoalDto {
        val g = goals.get(goalId) ?: throw NoSuchElementException("hedef yok")
        require(g.state in setOf(GoalState.DRAFT, GoalState.AWAITING_APPROVAL, GoalState.FAILED)) { "hedef şu an planlanamaz (${g.state})" }
        planner.validate(list)
        list.forEach { d -> d.preferAgentId?.let { require(agentExists(it)) { "bilinmeyen ajan: $it" } } }
        drafts[g.id] = FlowPlan(list, planner.normalizeFlow(flow, g.leadAgentId, agentExists))
        val n = goals.put(g.copy(state = GoalState.AWAITING_APPROVAL, note = null))
        events.emit("goal.planned", "id" to g.id, "count" to list.size.toString())
        return autoApprove(g.id) ?: n
    }

    fun draft(goalId: String): PlanDto = drafts[goalId].let { PlanDto(goalId, it?.tasks ?: emptyList(), it?.flow ?: emptyList()) }

    /** Kullanıcının düzenlediği (ya da elle yazdığı) planı onaylar ve görevleri kuyruğa koyar. */
    fun approve(plan: PlanDto): GoalDto {
        val g = goals.get(plan.goalId) ?: throw NoSuchElementException("hedef yok")
        require(g.state != GoalState.RUNNING) { "hedef zaten çalışıyor" }
        require(g.state != GoalState.CANCELLED) { "iptal edilmiş hedef onaylanamaz" }
        planner.validate(plan.tasks)
        val flow = planner.normalizeFlow(plan.flow, g.leadAgentId, agentExists)
        val idMap = plan.tasks.associate { it.id to newId() }
        plan.tasks.forEach { d ->
            d.preferAgentId?.let { require(agentExists(it)) { "bilinmeyen ajan" } }
            tasks.put(TaskDto(idMap[d.id]!!, g.id, d.title.trim(), d.body.trim(), d.type, d.deps.map { idMap[it]!! }, d.files, TaskState.QUEUED, updatedAt = now(), role = d.role, preferAgentId = d.preferAgentId))
        }
        drafts.remove(g.id)
        // Akış varsa görevleri koordinatörün seçtiği görevli ve inceleyiciler alır.
        val doers = flow.filter { it.role == FlowRole.WORKER || it.role == FlowRole.REVIEWER }.map { it.agentId }
        val ng = goals.put(g.copy(state = GoalState.RUNNING, note = null, flow = flow, memberIds = doers.ifEmpty { g.memberIds }))
        events.emit("goal.state", "id" to g.id, "state" to "RUNNING")
        kick()
        return ng
    }

    /** Durdurulmuş hedefi sürdürür. */
    fun resume(goalId: String): GoalDto {
        val g = goals.update(goalId) { it.copy(state = GoalState.RUNNING, note = null) } ?: throw NoSuchElementException("hedef yok")
        tasks.all().filter { it.goalId == goalId && it.state == TaskState.FAILED }.forEach { tasks.put(it.copy(state = TaskState.QUEUED, attempts = 0, updatedAt = now())) }
        events.emit("goal.state", "id" to goalId, "state" to "RUNNING")
        kick()
        return g
    }

    suspend fun stop(goalId: String): Unit = loop.withLock {
        goals.update(goalId) { it.copy(state = GoalState.STOPPED) } ?: throw NoSuchElementException("hedef yok")
        tasks.all().filter { it.goalId == goalId && it.state in setOf(TaskState.ASSIGNED, TaskState.RUNNING) }.forEach { t ->
            runtime.abort(t.id)
            jobs.remove(t.id)?.cancel()
            t.agentId?.let { busyAgents.remove(it) }
            tasks.put(t.copy(state = TaskState.QUEUED, agentId = null, updatedAt = now()))
        }
        events.emit("goal.state", "id" to goalId, "state" to "STOPPED")
    }

    // ------------------------------------------------------------------ görevler

    fun addTask(goalId: String, d: TaskDraft): TaskDto {
        val g = goals.get(goalId) ?: throw NoSuchElementException("hedef yok")
        require(d.title.isNotBlank()) { "başlık gerekli" }
        val existing = tasks.all().filter { it.goalId == g.id }.map { it.id }.toSet()
        require(d.deps.all { it in existing }) { "bilinmeyen bağımlılık" }
        d.preferAgentId?.let { require(agentExists(it)) { "bilinmeyen ajan" } }
        val t = tasks.put(TaskDto(newId(), g.id, d.title.trim(), d.body.trim(), d.type, d.deps, d.files, TaskState.QUEUED, updatedAt = now(), role = d.role, preferAgentId = d.preferAgentId))
        events.emit("task.state", "id" to t.id, "state" to t.state.name)
        kick()
        return t
    }

    /** Başlık/gövde düzenleme ya da QUESTION/BLOCKED göreve yanıt (görev kuyruğa döner). */
    fun patch(taskId: String, p: TaskPatch): TaskDto {
        val t = tasks.get(taskId) ?: throw NoSuchElementException("görev yok")
        var n = t.copy(title = p.title?.trim() ?: t.title, body = p.body?.trim() ?: t.body, updatedAt = now())
        val answer = p.answer
        if (answer != null) {
            require(t.state in setOf(TaskState.QUESTION, TaskState.BLOCKED, TaskState.FAILED)) { "görev yanıt beklemiyor" }
            n = n.copy(body = n.body + "\n\nYanıt (önceki soru: ${t.lastStatus ?: "-"}):\n" + answer.trim(), state = TaskState.QUEUED, agentId = null)
        }
        tasks.put(n)
        events.emit("task.state", "id" to n.id, "state" to n.state.name)
        kick()
        return n
    }

    fun retry(taskId: String): TaskDto {
        val t = tasks.update(taskId) { it.copy(state = TaskState.QUEUED, agentId = null, attempts = 0, updatedAt = now()) } ?: throw NoSuchElementException("görev yok")
        events.emit("task.state", "id" to t.id, "state" to t.state.name)
        kick()
        return t
    }

    /**
     * Görevi iptal eder: çalışıyorsa ajan durdurulur, kuyruktaysa bir daha alınmaz, bitmiş ama birleşmemişse
     * birleştirilmez. Birleşmiş görev iptal edilemez. Açık PR'ı varsa PR GitHub'da açık kalır, yalnızca izlenmez.
     */
    suspend fun cancel(taskId: String): TaskDto = loop.withLock {
        val t = tasks.get(taskId) ?: throw NoSuchElementException("görev yok")
        check(t.state != TaskState.MERGED) { "birleşmiş görev iptal edilemez" }
        if (t.state == TaskState.CANCELLED) return@withLock t
        val n = cancelLocked(t)
        kick()
        n
    }

    private suspend fun cancelLocked(t: TaskDto): TaskDto {
        runtime.abort(t.id); jobs.remove(t.id)?.cancel(); t.agentId?.let { busyAgents.remove(it) }
        val n = tasks.put(t.copy(state = TaskState.CANCELLED, lastStatus = "İptal edildi", updatedAt = now()))
        events.emit("task.state", "id" to n.id, "state" to n.state.name)
        return n
    }

    /**
     * Hedefi iptal eder: planlama sürüyorsa durdurulur, birleşmemiş bütün görevleri iptal edilir.
     * Birleşmiş görevlere dokunulmaz. İptal edilen hedef yeniden çalıştırılmaz.
     */
    suspend fun cancelGoal(goalId: String): GoalDto = loop.withLock {
        val g = goals.get(goalId) ?: throw NoSuchElementException("hedef yok")
        if (g.state == GoalState.CANCELLED) return@withLock g
        check(g.state != GoalState.DONE) { "bitmiş hedef iptal edilemez" }
        runtime.abort("plan-$goalId".take(40))
        drafts.remove(goalId)
        tasks.all().filter { it.goalId == goalId && it.state != TaskState.MERGED && it.state != TaskState.CANCELLED }.forEach { cancelLocked(it) }
        val n = goals.put(g.copy(state = GoalState.CANCELLED, note = null))
        events.emit("goal.state", "id" to goalId, "state" to "CANCELLED")
        kick()
        n
    }

    // ------------------------------------------------------------------ döngü

    internal suspend fun tick() = loop.withLock { tickLocked() }

    private suspend fun tickLocked() {
        for (g in goals.all().filter { it.state == GoalState.RUNNING }) {
            val gt = tasks.all().filter { it.goalId == g.id }
            val live = gt.filter { it.state != TaskState.CANCELLED }
            if (live.isNotEmpty() && live.all { it.state == TaskState.MERGED }) {
                goals.put(g.copy(state = GoalState.DONE))
                events.emit("goal.state", "id" to g.id, "state" to "DONE")
                events.emit("notify", "level" to "info", "text" to "Hedef tamamlandı: ${g.title}")
                continue
            }
            val ws = workspaces.get(g.workspaceId) ?: continue
            val viaPr = prs != null && workspaces.usesPullRequests(ws)
            // Bitmiş görevleri sırayla birleştir (PR modunda: push + PR).
            for (t in gt.filter { it.state == TaskState.DONE }) {
                tasks.put(t.copy(state = TaskState.MERGING, updatedAt = now()))
                events.emit("task.state", "id" to t.id, "state" to "MERGING")
                scope.launch { try { if (viaPr) applyPr(t.id, ws, prs!!.publish(t, ws, g.title)) else mergeTask(t, ws) } finally { kick() } }
            }
            // 3.7 Açık PR'ların kontrolleri, her görevin kendi (artan) aralığında sorgulanır.
            if (prs != null) for (t in gt.filter { it.state == TaskState.PR_OPEN && it.nextPollAt <= clock() }) {
                if (!polling.add(t.id)) continue
                scope.launch { try { applyPr(t.id, ws, prs.poll(t, ws)) } finally { polling.remove(t.id); kick() } }
            }
            val merged = tasks.all().filter { it.goalId == g.id && (it.state == TaskState.MERGED || it.state == TaskState.CANCELLED) }.map { it.id }.toSet()
            val ready = tasks.all().filter { it.goalId == g.id && it.state == TaskState.QUEUED && it.deps.all { d -> d in merged } }
            for (t in ready) {
                val agent = (router?.pick(t, g.memberIds, busyAgents) ?: g.memberIds.firstOrNull { router == null && agentExists(it) && it !in busyAgents }) ?: continue
                busyAgents += agent
                val assigned = tasks.put(t.copy(state = TaskState.ASSIGNED, agentId = agent, updatedAt = now()))
                events.emit("task.state", "id" to t.id, "state" to "ASSIGNED", "agentId" to agent)
                jobs[t.id] = scope.launch {
                    try { runTask(assigned, ws) } finally { busyAgents.remove(agent); jobs.remove(t.id); kick() }
                }
            }
        }
    }

    private suspend fun runTask(t0: TaskDto, ws: dev.ocder.shared.WorkspaceDto) {
        val agent = t0.agentId!!
        val wt = try { workspaces.worktree(ws, t0.id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            fail(t0, "worktree hazırlanamadı: ${e.message}"); return
        }
        if (cancelled(t0.id)) return // hazırlanırken iptal edildi
        var t = tasks.put(t0.copy(state = TaskState.RUNNING, branch = workspaces.branchFor(t0.id), updatedAt = now()))
        events.emit("task.state", "id" to t.id, "state" to "RUNNING", "agentId" to agent)
        val ctx = if (needsContext(agent)) runCatching { contextSummary(t, ws, wt) }.getOrNull() else null
        val result = runCatching { runtime.run(agent, wt, t.title, taskPrompt(t, ws) + (ctx?.let { "\n\n$it" } ?: ""), t.id, cfg.taskTimeoutMs) }
        if (tasks.get(t.id)?.state != TaskState.RUNNING) return // bu arada durduruldu/iptal edildi
        val r = result.getOrElse { e ->
            if (e is AllKeysLimitedException && router != null) {
                // 2.10: deneme sayılmaz; ajan bir süre atlanır, görev sıradaki seçeneğe gider.
                router.markLimited(agent, e.waitMs)
                tasks.put(t.copy(state = TaskState.QUEUED, agentId = null, lastStatus = "sınır: ${e.message}".take(500), updatedAt = now()))
                events.emit("task.state", "id" to t.id, "state" to "QUEUED", "text" to "sınıra takıldı, başka seçeneğe geçiliyor")
                return
            }
            retryOrFail(t, "ajan hatası: ${e.message}"); return
        }
        if (r.error != null && r.text.isBlank()) { retryOrFail(t, r.error); return }
        var status = parseStatus(r.text)
        if (status == null) {
            val r2 = runCatching {
                runtime.run(agent, wt, t.title, "Yanıtının son satırında durum satırı yok. Görevin durumunu tek satırla bildir: " +
                    "`OCDER-STATUS: DONE`, `OCDER-STATUS: BLOCKED: <neden>` ya da `OCDER-STATUS: QUESTION: <soru>`.", t.id, 5 * 60_000L)
            }.getOrNull()
            status = r2?.let { parseStatus(it.text) } ?: AgentStatus.Question("Ajan durum bildirmedi; inceleme gerekli.")
        }
        t = tasks.get(t.id) ?: return
        when (status) {
            AgentStatus.Done -> {
                tasks.put(t.copy(state = TaskState.DONE, lastStatus = "DONE", result = r.text.takeLast(8000), updatedAt = now()))
                events.emit("task.state", "id" to t.id, "state" to "DONE")
            }
            is AgentStatus.Blocked -> attention(t.copy(result = r.text.takeLast(8000)), TaskState.BLOCKED, status.reason)
            is AgentStatus.Question -> attention(t.copy(result = r.text.takeLast(8000)), TaskState.QUESTION, status.text)
        }
    }

    /** Akışın yöneticisi; akışta yönetici yoksa ayarlardaki baş yönetici. */
    private fun managerFor(goalId: String): String? =
        goals.get(goalId)?.flow?.firstOrNull { it.role == FlowRole.MANAGER }?.agentId?.takeIf(agentExists) ?: escalation?.managerId()

    private fun attention(t: TaskDto, state: TaskState, text: String) {
        val esc = escalation
        val auto = autonomous(t.goalId)
        // Otonom modda yönetici yoksa koordinatör (hedefin lideri) yanıtlar.
        val manager = managerFor(t.goalId) ?: goals.get(t.goalId)?.leadAgentId?.takeIf { auto && it.isNotBlank() && agentExists(it) }
        // 3.5: yönetici varsa (ve soran kendisi değilse) önce ona danışılır; kullanıcıya ancak o da karar veremezse gider.
        val consult = esc != null && manager != null && t.agentId != manager && t.escalations < cfg.maxEscalations
        // Otonom mod: danışılacak kimse yoksa görevli kendi kararını verir.
        val self = !consult && auto && t.escalations < cfg.maxEscalations + cfg.autoAnswers
        val n = tasks.put(t.copy(state = state, lastStatus = text.take(2000), updatedAt = now(), escalations = t.escalations + if (consult || self) 1 else 0))
        events.emit("task.state", "id" to t.id, "state" to state.name, "text" to text.take(500))
        if (self) { answer(n, AUTONOMY_ANSWER, "Otonom mod"); kick(); return }
        if (!consult) { toUser(n, state, text); return }
        scope.launch {
            val g = goals.get(n.goalId) ?: return@launch
            val ws = workspaces.get(g.workspaceId) ?: return@launch
            val root = workspaces.worktreeDir(n.id).takeIf { File(it, ".git").exists() } ?: File(ws.path)
            val q = if (auto) "$text\n\n$AUTONOMY_MANAGER_NOTE" else text
            val answer = runCatching { esc!!.consult(n, g, q, root, manager) }.onFailure { Log.error("yönetici danışması", it) }.getOrNull()
            val cur = tasks.get(n.id) ?: return@launch
            if (cur.state != state) return@launch // yönetici MCP ile zaten yanıtladı ya da kullanıcı müdahale etti
            if (answer != null) {
                answer(cur, answer, "Baş yöneticinin yanıtı")
                events.emit("notify", "level" to "info", "taskId" to cur.id, "text" to "Baş yönetici yanıtladı: ${cur.title}")
            } else if (auto && cur.escalations < cfg.maxEscalations + cfg.autoAnswers) {
                answer(tasks.put(cur.copy(escalations = cur.escalations + 1)), AUTONOMY_ANSWER, "Otonom mod")
            } else {
                events.emit("notify", "level" to "attention", "taskId" to cur.id, "text" to "${if (state == TaskState.BLOCKED) "Takıldı" else "Soru"} (yönetici karar veremedi): ${cur.title}")
                esc!!.handoff(cur, text)
            }
            kick()
        }
    }

    private fun toUser(n: TaskDto, state: TaskState, text: String) {
        val esc = escalation
        if (esc != null) esc.handoff(n, text)
        else events.emit("notify", "level" to "attention", "taskId" to n.id, "text" to "${if (state == TaskState.BLOCKED) "Takıldı" else "Soru"}: ${n.title}")
    }

    private fun answer(t: TaskDto, text: String, who: String): TaskDto {
        val n = tasks.put(t.copy(body = t.body + "\n\n$who (önceki soru: ${t.lastStatus ?: "-"}):\n" + text.trim(), state = TaskState.QUEUED, agentId = null, updatedAt = now()))
        events.emit("task.state", "id" to n.id, "state" to n.state.name)
        return n
    }

    /** 3.6-3.9 PR sonucunu görev durumuna uygular. */
    private suspend fun applyPr(taskId: String, ws: dev.ocder.shared.WorkspaceDto, o: PrOutcome) {
        val t = tasks.get(taskId) ?: return
        if (t.state != TaskState.MERGING && t.state != TaskState.PR_OPEN) return // bu arada iptal edildi
        val p = prs!!
        when (o) {
            is PrOutcome.Opened -> {
                val n = tasks.put(t.copy(state = TaskState.PR_OPEN, prNumber = o.number, prUrl = o.url, autoMerge = o.autoMerge,
                    checks = CheckState.PENDING, pollStep = 0, nextPollAt = clock() + p.cfg.interval(0), updatedAt = now()))
                events.emit("task.state", "id" to n.id, "state" to "PR_OPEN", "pr" to o.number.toString(), "url" to o.url)
                if (t.prNumber != o.number) events.emit("notify", "level" to "info", "taskId" to n.id, "text" to "PR #${o.number} açıldı: ${n.title}")
            }
            PrOutcome.NothingToMerge, PrOutcome.Merged -> {
                if (o == PrOutcome.Merged) runCatching { workspaces.syncBase(ws) }.onFailure { Log.warn("ana dal çekilemedi: ${it.message}") }
                runCatching { workspaces.removeWorktree(ws, t.id) }
                tasks.put(t.copy(state = TaskState.MERGED, checks = if (o == PrOutcome.Merged) CheckState.SUCCESS else t.checks, updatedAt = now()))
                events.emit("task.state", "id" to t.id, "state" to "MERGED", "pr" to t.prNumber?.toString())
            }
            is PrOutcome.Retry -> {
                val routed = when {
                    o.sameAgent -> t.copy(preferAgentId = t.agentId ?: t.preferAgentId)
                    o.role != null -> t.copy(role = o.role, preferAgentId = if (t.handedOff) t.preferAgentId else null)
                    else -> t
                }
                retryOrFail(routed.copy(checks = if (o.role == "test_fix") CheckState.FAILURE else t.checks), o.reason)
            }
            is PrOutcome.Wait -> {
                val changed = o.checks != t.checks
                val step = if (changed) 0 else t.pollStep + 1
                val noteNew = o.note != null && o.note != t.lastStatus
                tasks.put(t.copy(checks = o.checks, autoMerge = o.autoMerge, pollStep = step, nextPollAt = clock() + p.cfg.interval(step),
                    lastStatus = o.note ?: t.lastStatus, updatedAt = if (changed || noteNew) now() else t.updatedAt))
                if (changed) events.emit("task.checks", "id" to t.id, "checks" to o.checks.name, "pr" to t.prNumber?.toString())
                if (noteNew) events.emit("notify", "level" to "attention", "taskId" to t.id, "text" to o.note!!.take(300))
            }
            is PrOutcome.Failed -> fail(t, o.reason)
        }
    }

    private suspend fun mergeTask(t: TaskDto, ws: dev.ocder.shared.WorkspaceDto) {
        when (val m = workspaces.merge(ws, t.id, t.title)) {
            MergeResult.Merged -> {
                workspaces.removeWorktree(ws, t.id)
                tasks.put(t.copy(state = TaskState.MERGED, updatedAt = now()))
                events.emit("task.state", "id" to t.id, "state" to "MERGED")
            }
            is MergeResult.Conflict -> retryOrFail(t, "Ana dalla çakışma: ${m.files.joinToString(", ")}. Çalışma dizininde `git merge ${ws.branch}` yap, çakışmaları çöz ve commit at.")
            is MergeResult.TestsFailed -> retryOrFail(t, "Testler başarısız. Çıktının sonu:\n${m.output}")
            is MergeResult.NotClean -> {
                tasks.put(t.copy(state = TaskState.DONE, updatedAt = now()))
                events.emit("notify", "level" to "attention", "text" to "Birleştirme bekliyor: ${m.reason} (${ws.name})")
            }
            is MergeResult.Error -> retryOrFail(t, "Birleştirme hatası: ${m.message}")
        }
    }

    /** Görevi nedeniyle aynı ajana geri gönderir; deneme sınırı aşılırsa FAILED. */
    private fun retryOrFail(t: TaskDto, reason: String) {
        if (cancelled(t.id)) return
        val attempts = t.attempts + 1
        val manager = managerFor(t.goalId)
        // 3.5: tekrarlanan başarısızlık → baş yönetici görevi kendi ajanıyla devralır (bir kez).
        if (attempts >= cfg.handoffAfter && manager != null && !t.handedOff && t.agentId != manager && agentExists(manager)) {
            tasks.put(t.copy(state = TaskState.QUEUED, attempts = 0, handedOff = true, preferAgentId = manager, agentId = null,
                lastStatus = ("$attempts deneme başarısız, baş yöneticiye devredildi. Son hata: $reason").take(4000), updatedAt = now()))
            events.emit("task.state", "id" to t.id, "state" to "QUEUED", "text" to "baş yöneticiye devredildi")
            events.emit("notify", "level" to "info", "taskId" to t.id, "text" to "Baş yöneticiye devredildi: ${t.title}")
            return
        }
        if (attempts >= cfg.maxAttempts) {
            fail(t.copy(attempts = attempts), reason)
            escalation?.handoff(t, reason)
            return
        }
        tasks.put(t.copy(state = TaskState.QUEUED, attempts = attempts, lastStatus = reason.take(4000), updatedAt = now()))
        events.emit("task.state", "id" to t.id, "state" to "QUEUED", "text" to reason.take(300))
    }

    private fun cancelled(id: String) = tasks.get(id)?.state == TaskState.CANCELLED

    private fun fail(t: TaskDto, reason: String) {
        if (cancelled(t.id)) return // iptal edilen görev başarısız sayılmaz
        tasks.put(t.copy(state = TaskState.FAILED, lastStatus = reason.take(4000), updatedAt = now()))
        events.emit("task.state", "id" to t.id, "state" to "FAILED", "text" to reason.take(300))
        events.emit("notify", "level" to "error", "taskId" to t.id, "text" to "Görev başarısız: ${t.title}")
    }

    /**
     * 2.13 Bağlam disiplini: tam depo yerine kısa, deterministik özet: dosya ağacı (en fazla 300 satır),
     * yeniden denemede dalın diff istatistiği. Son hata zaten görev metninde.
     */
    internal suspend fun contextSummary(t: TaskDto, ws: dev.ocder.shared.WorkspaceDto, wt: File): String = buildString {
        appendLine("DEPO ÖZETİ (daemon tarafından üretildi; dosyaları araçlarla aç):")
        appendLine(workspaces.tree(ws.copy(path = wt.path)).take(12_000))
        if (t.attempts > 0) {
            val stat = workspaces.diffStat(ws, t.id)
            if (stat.isNotBlank()) { appendLine(); appendLine("Bu dalda şimdiye kadarki değişiklikler (${ws.branch}...${workspaces.branchFor(t.id)}):"); appendLine(stat) }
        }
    }.trimEnd()

    private fun taskPrompt(t: TaskDto, ws: dev.ocder.shared.WorkspaceDto): String = buildString {
        goals.get(t.goalId)?.let { g -> flowContext(g, t.agentId)?.let { appendLine(it); appendLine() } }
        appendLine("GÖREV: ${t.title}")
        appendLine()
        appendLine(t.body)
        if (t.files.isNotEmpty()) { appendLine(); appendLine("İlgili dosyalar: ${t.files.joinToString(", ")}") }
        if (t.attempts > 0 && t.lastStatus != null) { appendLine(); appendLine("ÖNCEKİ DENEMEDEN NOT: ${t.lastStatus}") }
        appendLine()
        appendLine("Çalışma dizinin, '${ws.branch}' dalından açılmış '${workspaces.branchFor(t.id)}' dalıdır. Başka dala geçme, push yapma.")
        if (autonomy(ws.id) == AutonomyScope.ALLOWED) appendLine(AUTONOMY_WORKER_NOTE)
        append(STATUS_INSTRUCTION)
    }

    /** Görevi yapan ajana akıştaki yerini söyler: rolü, koordinatörün yazdığı tanım ve diğer roller. */
    internal fun flowContext(g: GoalDto, agentId: String?): String? {
        if (g.flow.isEmpty() || agentId == null) return null
        val mine = g.flow.filter { it.agentId == agentId && it.role != FlowRole.COORDINATOR }.firstOrNull()
            ?: g.flow.firstOrNull { it.agentId == agentId } ?: return null
        val names = runCatching { roster() }.getOrDefault(emptyList()).associate { it.id to it.name }
        return buildString {
            appendLine("AKIŞ: \"${g.title}\". Akışı koordinatör ${names[g.leadAgentId] ?: g.leadAgentId} kurdu.")
            append("Rolün: ${flowRoleName(mine.role)}")
            if (mine.persona.isNotBlank()) append(" · ${mine.persona}")
            appendLine()
            g.flow.filter { it.agentId != agentId }.forEach { m -> appendLine("- ${flowRoleName(m.role)}: ${names[m.agentId] ?: m.agentId}") }
        }.trimEnd()
    }

    private fun now() = System.currentTimeMillis()
}

/** Otonom modda görevliye: kullanıcı yok, karar onda. */
const val AUTONOMY_WORKER_NOTE = "OTONOM MOD: Kullanıcı yok, soru sorma. Belirsiz noktada en makul seçeneği seç, kararını kısaca yaz ve devam et. " +
    "Bilgi gerekirse webfetch ile güvenilir kaynaklara (ör. Wikipedia, resmî belgeler) bak. Yalnızca bu çalışma dizininde çalışabilirsin."

/** Otonom modda yöneticiye: kullanıcıya soru gitmez. */
const val AUTONOMY_MANAGER_NOTE = "(Otonom mod: kullanıcıya soru gitmez. QUESTION yazma; gerekirse webfetch ile güvenilir kaynaklara bak ve kararı sen ver.)"

/** Otonom modda kimse yanıtlayamayınca görevliye giden yanıt. */
const val AUTONOMY_ANSWER = "Kullanıcı yok ve yanıt gelmeyecek. En makul seçeneği kendin seç, gerekirse webfetch ile güvenilir kaynaklara " +
    "(ör. Wikipedia, resmî belgeler) bak, kararını yanıtında belirt ve görevi bitir. Gerçekten imkânsızsa nedenini yazıp BLOCKED bildir."

fun flowRoleName(r: FlowRole): String = when (r) {
    FlowRole.COORDINATOR -> "Koordinatör"
    FlowRole.MANAGER -> "Yönetici"
    FlowRole.WORKER -> "Görevli"
    FlowRole.REVIEWER -> "İnceleyici"
}
