package dev.ocder.daemon.provider

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.Log
import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.daemon.opencode.PromptResult
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.AgentState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Bağlı anahtarların hepsi sınırda (2.10: yönlendirme bir sonraki seçeneğe geçer). */
class AllKeysLimitedException(val waitMs: Long, msg: String) : Exception(msg)

data class ApiRuntimeConfig(
    val maxTurns: Int = 60,
    /** Bir anahtar sınırdayken beklenecek en uzun süre; daha uzunsa [AllKeysLimitedException]. */
    val maxKeyWaitMs: Long = 20_000,
    val maxTransientRetries: Int = 3,
    val maxTokens: Int = 16_000,
)

/**
 * 2.1 Gemini/OpenAI/Anthropic ajanlarının çalışma zamanı: araç döngüsünü daemon yürütür,
 * her araç çağrısı izin politikasından geçer. Anahtarlar ajana bağlı sırayla denenir;
 * 429'da anahtar soğumaya alınır ve sıradakine geçilir.
 */
class ApiRuntime(
    private val agents: Db.Table<AgentDto>,
    private val keys: KeyRing,
    private val clients: Map<AgentKind, LlmClient>,
    private val policy: () -> PermissionPolicy,
    private val approvals: Approvals,
    private val events: EventBus,
    private val scope: CoroutineScope,
    private val cfg: ApiRuntimeConfig = ApiRuntimeConfig(),
    /** Her başarılı çağrıdan sonra kullanım (2.12 bütçe sayacı buraya bağlanır). */
    private val onUsage: (agentId: String, keyId: String, model: String, usage: Usage) -> Unit = { _, _, _, _ -> },
    /** 2.12: ajanın günlük bütçesi var mı (her turda bakılır). */
    private val agentOk: (String) -> Boolean = { true },
) : AgentRuntime {
    private val tasks = ConcurrentHashMap<String, Deferred<PromptResult>>()
    private val chats = ConcurrentHashMap<String, MutableList<Msg>>()
    private val chatJobs = ConcurrentHashMap<String, Deferred<PromptResult>>()

    override suspend fun run(agentId: String, root: File, title: String, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean): PromptResult {
        val agent = agents.get(agentId) ?: throw NoSuchElementException("ajan yok")
        val history = mutableListOf<Msg>(Msg.User(prompt))
        val job = scope.async { withTimeoutOrNull(timeoutMs) { loop(agent, root, history, taskId, readOnly) } ?: PromptResult(lastText(history), "zaman aşımı") }
        taskId?.let { tasks[it] = job }
        return await(agentId, job) { taskId?.let { tasks.remove(it) } }
    }

    override suspend fun abort(taskId: String) { tasks.remove(taskId)?.cancel() }

    /** Doğrudan sohbet: geçmiş bellekte tutulur (daemon yeniden başlayınca sıfırlanır). */
    suspend fun chat(agentId: String, root: File, text: String, newSession: Boolean): PromptResult {
        val agent = agents.get(agentId) ?: throw NoSuchElementException("ajan yok")
        val history = if (newSession) mutableListOf<Msg>().also { chats[agentId] = it } else chats.getOrPut(agentId) { mutableListOf() }
        synchronized(history) { trim(history); history += Msg.User(text) }
        val job = scope.async { withTimeoutOrNull(30 * 60_000L) { loop(agent, root, history, null, false) } ?: PromptResult(lastText(history), "zaman aşımı") }
        chatJobs[agentId] = job
        return await(agentId, job) { chatJobs.remove(agentId) }
    }

    fun abortChat(agentId: String) { chatJobs.remove(agentId)?.cancel() }

    private suspend fun await(agentId: String, job: Deferred<PromptResult>, done: () -> Unit): PromptResult {
        setState(agentId, AgentState.BUSY)
        return try {
            job.await()
        } catch (e: CancellationException) {
            if (job.isCancelled) PromptResult("", "durduruldu") else throw e
        } finally {
            done()
            if (agents.get(agentId) != null) setState(agentId, AgentState.IDLE)
        }
    }

    private suspend fun loop(agent: AgentDto, root: File, history: MutableList<Msg>, taskId: String?, readOnly: Boolean): PromptResult {
        val client = clients[agent.kind] ?: error("sağlayıcı desteklenmiyor: ${agent.kind}")
        val tools = ToolKit(root, policy(), readOnly, ask = { kind, detail -> approve(agent.id, taskId, kind, detail) }) { d ->
            events.emit("permission.denied", "agentId" to agent.id, "taskId" to taskId, "detail" to d)
        }
        var usage = Usage()
        repeat(cfg.maxTurns) {
            if (!agentOk(agent.id)) throw AllKeysLimitedException(KeyRing.BUDGET_WAIT_MS, "${agent.name}: günlük bütçe doldu")
            val req = LlmRequest(agent.model, systemPrompt(root, readOnly), synchronized(history) { history.toList() }, tools.specs, cfg.maxTokens)
            val (keyId, resp) = callWithKeys(agent, client, req)
            usage += resp.usage
            onUsage(agent.id, keyId, agent.model, resp.usage)
            synchronized(history) { history += resp.message }
            if (resp.stopReason == "refusal") return PromptResult(resp.message.text, "model isteği reddetti", usage.inputTokens, usage.outputTokens)
            if (resp.message.calls.isEmpty()) return PromptResult(resp.message.text, null, usage.inputTokens, usage.outputTokens)
            val results = resp.message.calls.map { c ->
                events.emit("agent.activity", "id" to agent.id, "taskId" to taskId, "tool" to c.name, "status" to "running")
                tools.call(c)
            }
            synchronized(history) { history += Msg.ToolResults(results) }
        }
        return PromptResult(lastText(history), "araç döngüsü ${cfg.maxTurns} turu aştı", usage.inputTokens, usage.outputTokens)
    }

    /** Anahtar seçer, çağırır; 429'da anahtarı soğumaya alıp sıradakine geçer, geçici hatalarda geri çekilir. */
    private suspend fun callWithKeys(agent: AgentDto, client: LlmClient, req: LlmRequest): Pair<String, LlmResponse> {
        val est = estimateTokens(req)
        var transient = 0
        var attempts = 0
        while (true) {
            attempts++
            if (attempts > 50) throw AllKeysLimitedException(60_000, "anahtarlarla istek tamamlanamadı")
            val keyId: String; val value: String
            when (val p = keys.acquire(agent.keyIds, est)) {
                KeyPick.None -> throw IllegalStateException("${agent.name}: kullanılabilir API anahtarı yok")
                is KeyPick.Wait -> {
                    if (p.waitMs > cfg.maxKeyWaitMs) throw AllKeysLimitedException(p.waitMs, "${agent.name}: tüm anahtarlar sınırda (${p.waitMs / 1000} sn)")
                    delay(p.waitMs.coerceAtLeast(50)); continue
                }
                is KeyPick.Got -> { keyId = p.id; value = p.value }
            }
            try {
                val r = client.complete(req, value)
                keys.sync(keyId, r.rate)
                return keyId to r
            } catch (e: ProviderException) {
                when {
                    e.rateLimited -> keys.coolDown(keyId, e.retryAfterMs ?: Backoff.delayMillis(2, baseMs = 5_000).coerceAtLeast(5_000), "429")
                    e.authError -> keys.coolDown(keyId, 3_600_000, "yetki hatası").also { Log.warn("anahtar $keyId reddedildi: ${e.message}") }
                    e.transient && transient < cfg.maxTransientRetries -> delay(Backoff.delayMillis(transient++))
                    else -> throw e
                }
            }
        }
    }

    private suspend fun approve(agentId: String, taskId: String?, kind: String, detail: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        approvals.request(agentId, taskId, kind, detail) { d.complete(it) }
        return d.await()
    }

    private fun setState(id: String, s: AgentState) {
        agents.update(id) { it.copy(state = s, lastError = null) }
        events.emit("agent.state", "id" to id, "state" to s.name)
    }

    private fun lastText(h: List<Msg>) = synchronized(h) { h.filterIsInstance<Msg.Assistant>().lastOrNull()?.text.orEmpty() }

    /** Sohbet geçmişini sınırlar: son 40 mesaj, bir kullanıcı mesajıyla başlayacak şekilde. */
    private fun trim(h: MutableList<Msg>) {
        if (h.size <= 40) return
        val cut = h.size - 40
        val start = (cut until h.size).firstOrNull { h[it] is Msg.User } ?: h.size
        repeat(start) { h.removeAt(0) }
    }

    companion object {
        /** Kaba tahmin: 4 karakter ≈ 1 token. Sayaç için yeterli; sağlayıcı başlıklarıyla eşitlenir. */
        fun estimateTokens(req: LlmRequest): Int {
            val chars = req.system.length + req.messages.sumOf { m ->
                when (m) {
                    is Msg.User -> m.text.length
                    is Msg.Assistant -> m.text.length + m.calls.sumOf { it.args.toString().length }
                    is Msg.ToolResults -> m.results.sumOf { it.content.length }
                }
            } + req.tools.sumOf { it.parameters.toString().length + it.description.length }
            return (chars / 4 + req.maxTokens / 4).coerceAtLeast(1)
        }

        /** Sabit talimat: her turda aynı (prompt önbelleği tutsun diye değişken bilgi içermez, dizin hariç). */
        fun systemPrompt(root: File, readOnly: Boolean) = buildString {
            appendLine("Sen Ocder'ın yönettiği bir yazılım ajanısın. Telefonda Termux içinde, aşağıdaki çalışma dizininde çalışıyorsun.")
            appendLine("Çalışma dizini: ${root.path}")
            appendLine("Dosyalara ve komutlara yalnızca sana verilen araçlarla eriş. Çalışma dizini dışına çıkma; izin verilmeyen işlemler reddedilir ya da kullanıcıya sorulur.")
            if (readOnly) appendLine("Bu oturum salt okunurdur: dosya yazma ve değiştirme yok.")
            else appendLine("Değişikliklerini bitirince ilgili testleri çalıştır ve `git add` + `git commit` ile kaydet. Push yapma.")
            append("Kısa ve net yanıt ver.")
        }
    }
}
