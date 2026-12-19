package dev.ocder.daemon.opencode

import dev.ocder.daemon.ChatSession
import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.Log
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.Proc
import dev.ocder.daemon.newId
import dev.ocder.daemon.randomSecret
import dev.ocder.daemon.secureDir
import dev.ocder.daemon.writeSecret
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.Decision
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.policy.PermissionRequest
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.AgentPatch
import dev.ocder.shared.AgentState
import dev.ocder.shared.ModelChainDto
import dev.ocder.daemon.provider.AllKeysLimitedException
import dev.ocder.shared.NewAgent
import dev.ocder.shared.OcderJson
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap

/** Görev ve sohbetleri çalıştıran ajan çalışma zamanı (Faz 1: OpenCode; Faz 2'de diğer sağlayıcılar). */
interface AgentRuntime {
    /** Ajanı `root` dizininde, verilen görev için çalıştırır; yanıt tamamlanınca döner. */
    suspend fun run(agentId: String, root: File, title: String, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean = false): PromptResult
    suspend fun abort(taskId: String)
}

private data class Running(val process: Process, val port: Int, val client: OpenCodeClient, val events: Job, var failures: Int = 0)
private data class SessionCtx(val agentId: String, val root: File, val taskId: String?, val readOnly: Boolean = false)

/**
 * OpenCode hesapları: her biri ayrı XDG dizinleri, ayrı `opencode serve` süreci
 * (127.0.0.1, boş port, rastgele parola ile Basic auth).
 */
/** OpenCode hesabının Ocder MCP'ye bağlanma bilgisi. */
data class McpAccess(val url: String, val token: String)

class OpenCodeManager(
    private val paths: OcderPaths,
    private val db: Db,
    private val events: EventBus,
    private val policy: () -> PermissionPolicy,
    private val approvals: Approvals,
    private val http: HttpClient,
    private val scope: CoroutineScope,
    private val opencodeCmd: () -> List<String> = { listOf("opencode") },
    private val workspaceRoot: (String?) -> File?,
    /** Faz 2: API ajanlarının anahtarlarını doğrular (sağlayıcı uyumu, varlık). */
    private val checkKeys: (AgentKind, List<String>) -> Unit = { k, ids -> require(k == AgentKind.OPENCODE && ids.isEmpty()) { "API sağlayıcıları desteklenmiyor" } },
    /** Hesaba bağlı Gemini (Google AI Studio) anahtarının değeri; OpenCode'un `google` sağlayıcısına verilir. */
    private val geminiKey: (AgentDto) -> String? = { null },
    /** Ocder MCP'ye bağlanma: adres ve hesaba özel token. null: hesap Ocder araçlarını görmez. */
    private val mcpAccess: (agentId: String) -> McpAccess? = { null },
) : AgentRuntime {
    val agents = db.table("agents", AgentDto.serializer()) { it.id }
    /** Model sırası ve kotaya takılan modellerin dinlenmesi. */
    val models = ModelChain()
    private val running = ConcurrentHashMap<String, Running>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val sessions = ConcurrentHashMap<String, SessionCtx>()
    private val taskSessions = ConcurrentHashMap<String, Pair<String, String>>() // taskId -> (agentId, sessionId)
    @Volatile var opencodeVersion: String? = null; private set

    fun list(): List<AgentDto> = agents.all()

    fun create(req: NewAgent): AgentDto {
        val name = req.name.trim()
        require(name.isNotEmpty() && name.length <= 40) { "ad 1-40 karakter olmalı" }
        require(agents.all().none { it.name.equals(name, true) }) { "bu ad kullanılıyor" }
        checkKeys(req.kind, req.keyIds)
        val api = req.kind != AgentKind.OPENCODE && req.kind != AgentKind.CLAUDE_CODE
        if (api) require(req.model.isNotBlank()) { "model gerekli" }
        checkPrices(req.inputPricePerM, req.outputPricePerM, req.dailyTokenLimit, req.dailyCostLimit)
        val a = AgentDto(
            id = newId(), name = name, kind = req.kind, model = req.model.trim(), workspaceId = req.workspaceId,
            state = if (req.kind == AgentKind.OPENCODE) AgentState.STOPPED else AgentState.IDLE, keyIds = req.keyIds,
            inputPricePerM = req.inputPricePerM, outputPricePerM = req.outputPricePerM,
            dailyTokenLimit = req.dailyTokenLimit, dailyCostLimit = req.dailyCostLimit,
        )
        // 3.4 Claude Code: girişi Termux'ta kendi CLAUDE_CONFIG_DIR'ine yapılır.
        if (req.kind == AgentKind.CLAUDE_CODE) { secureDir(paths.account(a.id)); secureDir(File(paths.account(a.id), "claude")) }
        agents.put(a)
        if (req.kind == AgentKind.OPENCODE) {
            secureDir(paths.account(a.id))
            writeConfig(a.id)
        }
        events.emit("agent.created", "id" to a.id, "name" to a.name)
        return a
    }

    fun update(id: String, patch: AgentPatch): AgentDto {
        patch.name?.let { n -> require(agents.all().none { it.id != id && it.name.equals(n.trim(), true) }) { "bu ad kullanılıyor" } }
        val cur = agents.get(id) ?: throw NoSuchElementException("ajan yok")
        patch.keyIds?.let { checkKeys(cur.kind, it) }
        if (!patch.fallbackModels.isNullOrEmpty()) require(cur.kind == AgentKind.OPENCODE) { "yedek modeller yalnızca OpenCode hesaplarında" }
        if (cur.kind != AgentKind.OPENCODE && cur.kind != AgentKind.CLAUDE_CODE) patch.model?.let { require(it.isNotBlank()) { "model gerekli" } }
        val a = agents.update(id) {
            val n = it.copy(
                name = patch.name?.trim() ?: it.name, model = patch.model?.trim() ?: it.model, workspaceId = patch.workspaceId ?: it.workspaceId, keyIds = patch.keyIds ?: it.keyIds,
                inputPricePerM = patch.inputPricePerM ?: it.inputPricePerM, outputPricePerM = patch.outputPricePerM ?: it.outputPricePerM,
                dailyTokenLimit = patch.dailyTokenLimit ?: it.dailyTokenLimit, dailyCostLimit = patch.dailyCostLimit ?: it.dailyCostLimit,
                fallbackModels = patch.fallbackModels?.let { l -> cleanModels(l) } ?: it.fallbackModels,
            )
            checkPrices(n.inputPricePerM, n.outputPricePerM, n.dailyTokenLimit, n.dailyCostLimit)
            n
        } ?: throw NoSuchElementException("ajan yok")
        if (a.kind == AgentKind.OPENCODE && patch.keyIds != null) writeConfig(id)
        events.emit("agent.updated", "id" to id)
        return a
    }

    /**
     * Yeni eklenen çalışma alanını henüz çalışma alanı olmayan hesaplara verir; böylece klonlanan depo
     * hesabın ev klasörü yerine açılır. Çalışma alanı seçilmiş hesaplara dokunulmaz. Güncellenen hesapları döner.
     */
    fun adoptWorkspace(workspaceId: String, exists: (String) -> Boolean): List<String> =
        agents.all().filter { a -> a.workspaceId?.let(exists) != true }.mapNotNull { a ->
            agents.update(a.id) { it.copy(workspaceId = workspaceId) }?.also { events.emit("agent.updated", "id" to it.id) }?.id
        }

    suspend fun delete(id: String) {
        stop(id)
        agents.delete(id)
        paths.account(id).deleteRecursively()
        events.emit("agent.deleted", "id" to id)
    }

    /** Hesabın OpenCode ortam değişkenleri (sır içermez). */
    fun env(id: String): Map<String, String> {
        val dir = paths.account(id)
        return mapOf(
            "XDG_DATA_HOME" to File(dir, "data").path,
            "XDG_CONFIG_HOME" to File(dir, "config").path,
            "XDG_STATE_HOME" to File(dir, "state").path,
            "XDG_CACHE_HOME" to File(dir, "cache").path,
            "OCDER_ACCOUNT" to id,
        )
    }

    /**
     * Hesabın `opencode.json`'una izin bloğunu yazar; kullanıcının diğer ayarları korunur.
     * Tüm komut ve düzenlemeler "ask" olarak daemon'a gelir, daemon kurallarla yanıtlar;
     * daemon'a ulaşılamazsa hiçbir şey sorulmadan çalışmaz.
     */
    fun writeConfig(id: String) {
        val dir = File(paths.account(id), "config/opencode").also { secureDir(it.parentFile); secureDir(it) }
        listOf("data", "state", "cache").forEach { secureDir(File(paths.account(id), it)) }
        val f = File(dir, "opencode.json")
        val existing: JsonObject = if (f.exists()) runCatching { OcderJson.parseToJsonElement(f.readText()).jsonObject }.getOrElse {
            Log.warn("hesap $id: opencode.json okunamadı, izin bloğu yazılmadı"); return
        } else JsonObject(emptyMap())
        val permission = buildJsonObject {
            put("edit", "ask"); put("bash", "ask"); put("webfetch", "ask")
            put("external_directory", "deny"); put("doom_loop", "ask")
        }
        val merged = JsonObject(
            withOcderMcp(id, withGeminiKey(id, existing)) + ("permission" to permission) + ("autoupdate" to kotlinx.serialization.json.JsonPrimitive(false)),
        )
        f.writeText(OcderJson.encodeToString(JsonObject.serializer(), merged))
    }

    /**
     * Ocder araçları (MCP): OpenCode'daki yapay zekâ plan yükleyebilir (create_goal, split_goal), playbook yazabilir,
     * model sırasını kurabilir. Token hesabın klasöründe 600 izinli dosyada durur, opencode.json `{file:…}` ile okur.
     */
    private fun withOcderMcp(id: String, cfg: JsonObject): JsonObject {
        val file = File(paths.account(id), "ocder-mcp.token")
        val servers = cfg["mcp"] as? JsonObject ?: JsonObject(emptyMap())
        val access = mcpAccess(id)
        if (access == null) {
            file.delete()
            val n = JsonObject(servers - MCP_NAME)
            return JsonObject(if (n.isEmpty()) cfg - "mcp" else cfg + ("mcp" to n))
        }
        writeSecret(file, access.token)
        val ocder = buildJsonObject {
            put("type", "remote")
            put("url", access.url)
            put("enabled", true)
            put("headers", buildJsonObject { put("Authorization", "Bearer {file:${file.path}}") })
        }
        return JsonObject(cfg + ("mcp" to JsonObject(servers + (MCP_NAME to ocder))))
    }

    /**
     * Hesaba Gemini anahtarı bağlıysa anahtar hesabın klasöründe 600 izinli bir dosyaya yazılır ve OpenCode'un
     * `google` sağlayıcısı onu `{file:…}` ile okur (anahtar opencode.json'a düz yazılmaz). Bağ kalkınca dosya da,
     * Ocder'ın yazdığı ayar da silinir; kullanıcının kendi google ayarlarına dokunulmaz.
     */
    private fun withGeminiKey(id: String, cfg: JsonObject): JsonObject {
        val file = File(paths.account(id), "gemini.key")
        val ref = "{file:${file.path}}"
        val key = agents.get(id)?.let(geminiKey)
        val providers = cfg["provider"] as? JsonObject ?: JsonObject(emptyMap())
        val google = providers["google"] as? JsonObject ?: JsonObject(emptyMap())
        val options = google["options"] as? JsonObject ?: JsonObject(emptyMap())
        val newOptions = if (key != null) {
            writeSecret(file, key)
            JsonObject(options + ("apiKey" to kotlinx.serialization.json.JsonPrimitive(ref)))
        } else {
            file.delete()
            if ((options["apiKey"] as? kotlinx.serialization.json.JsonPrimitive)?.content == ref) JsonObject(options - "apiKey") else options
        }
        val newGoogle = JsonObject(google + ("options" to newOptions)).let { g -> if (newOptions.isEmpty() && g.size == 1) null else g }
        val newProviders = JsonObject(if (newGoogle == null) providers - "google" else providers + ("google" to newGoogle))
        return JsonObject(if (newProviders.isEmpty()) cfg - "provider" else cfg + ("provider" to newProviders))
    }

    fun client(id: String): OpenCodeClient? = running[id]?.client

    private fun setState(id: String, state: AgentState, err: String? = null) {
        agents.update(id) { it.copy(state = state, lastError = err) }
        events.emit("agent.state", "id" to id, "state" to state.name, "error" to err)
    }

    suspend fun ensureStarted(id: String): OpenCodeClient = locks.getOrPut(id) { Mutex() }.withLock {
        running[id]?.let { r -> if (r.process.isAlive) return r.client }
        startLocked(id)
    }

    suspend fun start(id: String) {
        val a = agents.get(id) ?: throw NoSuchElementException("ajan yok")
        if (a.kind != AgentKind.OPENCODE) { setState(id, AgentState.IDLE); return } // API ve Claude Code ajanlarının kalıcı süreci yok
        ensureStarted(id)
    }

    private suspend fun startLocked(id: String): OpenCodeClient {
        val agent = agents.get(id) ?: throw NoSuchElementException("ajan yok")
        check(agent.kind == AgentKind.OPENCODE) { "bu ajan bir OpenCode hesabı değil" }
        setState(id, AgentState.STARTING)
        writeConfig(id)
        val port = freePort()
        val password = randomSecret()
        val cwd = workspaceRoot(agent.workspaceId)?.takeIf { it.isDirectory } ?: File(System.getProperty("user.home"))
        val pb = ProcessBuilder(opencodeCmd() + listOf("serve", "--hostname", "127.0.0.1", "--port", port.toString()))
            .directory(cwd)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(File(paths.logs, "opencode-$id.log")))
        pb.environment().putAll(env(id))
        pb.environment()["OPENCODE_SERVER_PASSWORD"] = password
        pb.environment().remove("OPENCODE_SERVER_USERNAME")
        val process = try { pb.start() } catch (e: Exception) {
            setState(id, AgentState.ERROR, "opencode başlatılamadı: ${e.message}")
            throw IllegalStateException("opencode başlatılamadı. Ubuntu'da kurulu mu? Yardım > Sistem kontrolü (${e.message})")
        }
        val client = OpenCodeClient("http://127.0.0.1:$port", password, http)
        var version: String? = null
        repeat(60) {
            if (!process.isAlive) return@repeat
            version = client.health()
            if (version != null) return@repeat
            delay(500)
        }
        if (version == null) {
            Proc.kill(process)
            setState(id, AgentState.ERROR, "opencode sunucusu yanıt vermedi (log: ~/.ocder/logs/opencode-$id.log)")
            throw IllegalStateException("opencode sunucusu başlamadı")
        }
        opencodeVersion = version
        val job = scope.launch { client.globalEvents().collect { onEvent(id, client, it) } }
        running[id] = Running(process, port, client, job)
        setState(id, AgentState.IDLE)
        Log.info("hesap $id başladı: port $port, OpenCode $version")
        return client
    }

    suspend fun stop(id: String) = locks.getOrPut(id) { Mutex() }.withLock {
        running.remove(id)?.let { r -> r.events.cancel(); Proc.kill(r.process) }
        if (agents.get(id) != null) setState(id, AgentState.STOPPED)
    }

    fun stopAll() {
        running.forEach { (_, r) -> r.events.cancel(); Proc.kill(r.process) }
        running.clear()
    }

    /** Çöken sunucuları yeniden başlatır (üstel geri çekilme, 3 denemeden sonra ERROR). */
    fun startHealthMonitor(): Job = scope.launch {
        while (isActive) {
            delay(15_000)
            for ((id, r) in running.toMap()) {
                val healthy = r.process.isAlive && r.client.health() != null
                if (healthy) { r.failures = 0; continue }
                r.failures++
                Log.warn("hesap $id sağlıksız (${r.failures}. kez)")
                if (r.failures >= 3) {
                    running.remove(id); r.events.cancel(); Proc.kill(r.process)
                    setState(id, AgentState.ERROR, "OpenCode sunucusu 3 kez yanıt vermedi")
                    events.emit("notify", "level" to "error", "text" to "${agents.get(id)?.name ?: id} hesabının sunucusu durdu")
                } else {
                    delay(1_000L shl r.failures)
                    runCatching { running.remove(id); r.events.cancel(); Proc.kill(r.process); ensureStarted(id) }
                        .onFailure { Log.error("hesap $id yeniden başlatılamadı", it) }
                }
            }
        }
    }

    override suspend fun run(agentId: String, root: File, title: String, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean): PromptResult {
        val agent = agents.get(agentId) ?: throw NoSuchElementException("ajan yok")
        val client = ensureStarted(agentId)
        setState(agentId, AgentState.BUSY)
        return try {
            // Model sırası: kotaya takılan model dinlenir, iş yeni oturumda sıradaki modelle sürer.
            withModelChain(agent) { model, carried ->
                val sessionId = client.createSession(root.path, title.take(80))
                sessions[sessionId] = SessionCtx(agentId, root, taskId, readOnly)
                taskId?.let { taskSessions[it] = agentId to sessionId }
                val text = if (carried == null) prompt else "$prompt\n\n(Önceki model kotaya takıldı: $carried. Çalışma dizinindeki değişiklikler duruyor; kaldığın yerden sürdür.)"
                client.prompt(sessionId, root.path, text, model.ifBlank { null }, timeoutMs)
            }
        } finally {
            taskId?.let { taskSessions.remove(it) }
            if (running.containsKey(agentId)) setState(agentId, AgentState.IDLE)
        }
    }

    /** Doğrudan sohbet: ajanın kalıcı sohbet oturumu. */
    suspend fun chat(agentId: String, text: String, newSession: Boolean): PromptResult {
        val agent = agents.get(agentId) ?: throw NoSuchElementException("ajan yok")
        val root = workspaceRoot(agent.workspaceId)?.takeIf { it.isDirectory } ?: File(System.getProperty("user.home"))
        val client = ensureStarted(agentId)
        val key = "chat.$agentId"
        // Oturum açıldığı klasöre bağlıdır: çalışma alanı değiştiyse eski klasördeki oturum sürdürülmez.
        val sid = ChatSession.forDir(db.setting(key), root.path)?.takeIf { !newSession }
            ?: client.createSession(root.path, "Ocder sohbet").also { db.setSetting(key, ChatSession.encode(it, root.path)) }
        sessions[sid] = SessionCtx(agentId, root, null)
        setState(agentId, AgentState.BUSY)
        return try {
            try { withModelChain(agent) { model, _ ->
                runCatching { client.prompt(sid, root.path, text, model.ifBlank { null }, 30 * 60_000L) }.getOrElse { e ->
                    // Oturum OpenCode yeniden başladığı için kaybolmuş olabilir: bir kez yenisiyle dene.
                    if (e is OpenCodeException && e.message?.contains("404") == true) {
                        val n = client.createSession(root.path, "Ocder sohbet").also { db.setSetting(key, ChatSession.encode(it, root.path)) }
                        sessions[n] = SessionCtx(agentId, root, null)
                        client.prompt(n, root.path, text, model.ifBlank { null }, 30 * 60_000L)
                    } else throw e
                }
            } } catch (e: AllKeysLimitedException) { PromptResult("", e.message) }
        } finally {
            if (running.containsKey(agentId)) setState(agentId, AgentState.IDLE)
        }
    }

    /**
     * Hesabın model sırasını dener: kota ya da hız sınırı hatasında model dinlenir ve sıradakine geçilir.
     * Hepsi dinlenmedeyse [AllKeysLimitedException]: pano görevi başka hesaba verir.
     */
    internal suspend fun withModelChain(agent: AgentDto, attempt: suspend (model: String, carriedError: String?) -> PromptResult): PromptResult {
        val chain = models.available(agent)
        if (chain.isEmpty()) throw AllKeysLimitedException(models.waitMs(agent), "${agent.name}: bütün modeller kotada")
        var carried: String? = null
        for ((i, m) in chain.withIndex()) {
            val r = try { attempt(m, carried) } catch (e: OpenCodeException) {
                if (ModelChain.cooldownMs(e.message) == null) throw e
                PromptResult("", e.message)
            }
            val cd = if (r.error != null) ModelChain.cooldownMs(r.error) else null
            if (cd == null) return r
            models.markLimited(agent.id, m, cd)
            val next = chain.getOrNull(i + 1)
            events.emit("model.limited", "id" to agent.id, "model" to m.ifBlank { "varsayılan" }, "ms" to cd.toString(), "next" to next)
            events.emit("notify", "level" to "info", "text" to "${agent.name}: ${m.ifBlank { "varsayılan model" }} kotaya takıldı" +
                (next?.let { ", ${it.ifBlank { "varsayılan model" }} ile sürüyor" } ?: ""))
            carried = r.error?.take(200)
        }
        throw AllKeysLimitedException(models.waitMs(agent), "${agent.name}: bütün modeller kotada (${carried ?: "-"})")
    }

    /** Hesabın model sırası ve dinlenen modeller. */
    fun modelChain(agentId: String): ModelChainDto {
        val a = agents.get(agentId) ?: throw NoSuchElementException("ajan yok")
        return ModelChainDto(models.models(a), models.limited(a))
    }

    suspend fun abortChat(agentId: String) {
        val sid = ChatSession.id(db.setting("chat.$agentId")) ?: return
        val ctx = sessions[sid] ?: return
        client(agentId)?.abort(sid, ctx.root.path)
    }

    override suspend fun abort(taskId: String) {
        val (agentId, sid) = taskSessions[taskId] ?: return
        val ctx = sessions[sid] ?: return
        client(agentId)?.abort(sid, ctx.root.path)
    }

    private suspend fun onEvent(agentId: String, client: OpenCodeClient, ev: JsonObject) {
        val payload = ev["payload"]?.jsonObject ?: return
        val type = payload["type"]?.jsonPrimitive?.contentOrNull ?: return
        val props = payload["properties"]?.jsonObject ?: return
        when (type) {
            "permission.asked" -> handlePermission(agentId, client, ev["directory"]?.jsonPrimitive?.contentOrNull, props)
            "message.part.updated" -> {
                val part = props["part"]?.jsonObject ?: return
                val sid = part["sessionID"]?.jsonPrimitive?.contentOrNull ?: return
                val ctx = sessions[sid] ?: return
                val ptype = part["type"]?.jsonPrimitive?.contentOrNull
                if (ptype == "tool") {
                    val tool = part["tool"]?.jsonPrimitive?.contentOrNull
                    val status = part["state"]?.jsonObject?.get("status")?.jsonPrimitive?.contentOrNull
                    events.emit("agent.activity", "id" to agentId, "taskId" to ctx.taskId, "tool" to tool, "status" to status)
                }
            }
        }
    }

    private suspend fun handlePermission(agentId: String, client: OpenCodeClient, directory: String?, props: JsonObject) {
        val requestId = props["id"]?.jsonPrimitive?.contentOrNull ?: return
        val sid = props["sessionID"]?.jsonPrimitive?.contentOrNull
        val ctx = sid?.let { sessions[it] }
        val perm = props["permission"]?.jsonPrimitive?.contentOrNull ?: "?"
        val patterns = (props["patterns"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        val meta = props["metadata"] as? JsonObject
        val req = PermissionRequest(
            permission = perm,
            patterns = patterns,
            command = meta?.get("command")?.jsonPrimitive?.contentOrNull,
            path = (meta?.get("filepath") ?: meta?.get("filePath") ?: meta?.get("path"))?.jsonPrimitive?.contentOrNull,
        )
        val decision = when {
            ctx == null -> policy().decideNoContext()
            ctx.readOnly -> policy().decideReadOnly(req, ctx.root)
            else -> policy().decide(req, ctx.root)
        }
        val detail = "$perm: " + (req.command ?: req.path ?: patterns.joinToString(", ")).take(500)
        when (decision) {
            Decision.ALLOW -> client.replyPermission(requestId, "once", directory)
            Decision.DENY -> {
                client.replyPermission(requestId, "reject", directory)
                events.emit("permission.denied", "agentId" to agentId, "taskId" to ctx?.taskId, "detail" to detail)
            }
            Decision.ASK -> approvals.request(agentId, ctx?.taskId, perm, detail) { allow ->
                client.replyPermission(requestId, if (allow) "once" else "reject", directory)
            }
        }
    }

    companion object {
        const val MCP_NAME = "ocder"

        /** Yedek model listesi: `sağlayıcı/model` biçiminde, tekrarsız, en fazla 20. */
        fun cleanModels(l: List<String>): List<String> {
            val out = l.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            require(out.size <= 20) { "en fazla 20 yedek model" }
            require(out.all { MODEL_RX.matches(it) }) { "model adı sağlayıcı/model biçiminde olmalı" }
            return out
        }
        private val MODEL_RX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.:@\\[\\]/-]+$")

        private fun checkPrices(inP: Double, outP: Double, tok: Long, cost: Double) {
            require(listOf(inP, outP, cost).all { it >= 0.0 && it.isFinite() } && tok >= 0) { "fiyat ve sınırlar negatif olamaz" }
        }

        fun freePort(): Int {
            for (p in (4100..4999).shuffled()) {
                runCatching { ServerSocket(p, 1, InetAddress.getLoopbackAddress()).use { return p } }
            }
            error("boş port bulunamadı")
        }
    }
}
