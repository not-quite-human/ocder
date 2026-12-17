package dev.ocder.daemon.claude

import dev.ocder.daemon.ChatSession
import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.Proc
import dev.ocder.daemon.mcp.McpCaller
import dev.ocder.daemon.mcp.McpScope
import dev.ocder.daemon.mcp.McpServer
import dev.ocder.daemon.newId
import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.daemon.opencode.PromptResult
import dev.ocder.daemon.secureDir
import dev.ocder.daemon.writeSecret
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentState
import dev.ocder.shared.OcderJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 3.4 Claude Code ajanları. Her çalıştırma başsız bir `claude -p` sürecidir:
 * - Hesap başına ayrı `CLAUDE_CONFIG_DIR` (giriş Termux'ta, Claude Code'un kendi deposunda; Ocder görmez).
 * - İstem stdin'den gider (argümanda sır ya da uzun metin yok).
 * - Ocder'ın MCP sunucusuna yalnızca bu çalıştırmaya özel, kısa ömürlü bir token'la bağlanır.
 * - Her araç izni `--permission-prompt-tool` ile Ocder'a sorulur, 1.20 izin politikası karar verir.
 * - Baş yönetici ajan LEAD kapsamında pano araçlarını da görür; diğerleri yalnızca izin aracını.
 */
class ClaudeCodeRuntime(
    private val paths: OcderPaths,
    private val db: Db,
    private val agents: Db.Table<AgentDto>,
    private val events: EventBus,
    private val mcp: McpServer,
    private val mcpUrl: () -> String,
    private val claudeCmd: () -> List<String> = { listOf("claude") },
    private val isManager: (String) -> Boolean = { false },
    private val workspaceRoot: (String?) -> File? = { null },
    /** Bitince kullanım ve maliyet (bütçeye). */
    private val onUsage: (agentId: String, PromptResult) -> Unit = { _, _ -> },
) : AgentRuntime {
    private val procs = ConcurrentHashMap<String, Process>() // taskId ya da "chat.<agentId>" → süreç

    /** Claude Code'un hesap dizini (giriş bilgileri burada). */
    fun configDir(agentId: String) = File(paths.account(agentId), "claude")

    fun env(agentId: String): Map<String, String> = mapOf(
        "CLAUDE_CONFIG_DIR" to configDir(agentId).path,
        // İzin isteği kullanıcı onayına düşerse (en fazla 15 dk) MCP çağrısı beklemeli.
        "MCP_TOOL_TIMEOUT" to (16 * 60_000).toString(),
        "DISABLE_AUTOUPDATER" to "1",
        "OCDER_ACCOUNT" to agentId,
    )

    fun prepare(agentId: String) { secureDir(paths.account(agentId)); secureDir(configDir(agentId)) }

    override suspend fun run(agentId: String, root: File, title: String, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean): PromptResult {
        val r = exec(agentId, root, prompt, taskId, timeoutMs, readOnly, resume = null, key = taskId ?: "run.${newId()}")
        return r.first
    }

    override suspend fun abort(taskId: String) { procs.remove(taskId)?.let { Proc.kill(it) } }

    /** Doğrudan sohbet: Claude Code oturumu `--resume` ile sürer. */
    suspend fun chat(agentId: String, text: String, newSession: Boolean): PromptResult {
        val a = agents.get(agentId) ?: throw NoSuchElementException("ajan yok")
        val root = workspaceRoot(a.workspaceId)?.takeIf { it.isDirectory } ?: File(System.getProperty("user.home"))
        val key = "cc.chat.$agentId"
        // Claude Code oturumları klasöre bağlıdır: çalışma alanı değiştiyse --resume yerine yeni oturum açılır.
        val resume = ChatSession.forDir(db.setting(key), root.path)?.takeIf { !newSession }
        val (r, sid) = exec(agentId, root, text, null, 30 * 60_000L, readOnly = false, resume = resume, key = "chat.$agentId")
        sid?.let { db.setSetting(key, ChatSession.encode(it, root.path)) }
        return r
    }

    fun abortChat(agentId: String) { procs.remove("chat.$agentId")?.let { Proc.kill(it) } }

    fun isRunning(agentId: String) = procs.containsKey("chat.$agentId")

    private suspend fun exec(agentId: String, root: File, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean, resume: String?, key: String): Pair<PromptResult, String?> {
        val a = agents.get(agentId) ?: throw NoSuchElementException("ajan yok")
        prepare(agentId)
        val scope = if (isManager(agentId)) McpScope.LEAD else McpScope.WORKER
        val token = mcp.issue(McpCaller(scope, agentId, root, taskId, readOnly))
        val cfg = File(paths.account(agentId), "mcp-${newId()}.json")
        writeSecret(cfg, mcpConfig(mcpUrl(), token).toString())
        val argv = claudeCmd() + args(cfg.path, a.model, resume)
        setState(agentId, AgentState.BUSY)
        try {
            val out = withContext(Dispatchers.IO) {
                val pb = ProcessBuilder(argv).directory(root).redirectError(ProcessBuilder.Redirect.appendTo(File(paths.logs, "claude-$agentId.log")))
                pb.environment().putAll(env(agentId))
                val p = try { pb.start() } catch (e: Exception) {
                    return@withContext StreamResult(error = "claude çalıştırılamadı (Ubuntu'da kurulu mu? Yardım > Sistem kontrolü): ${e.message}")
                }
                procs[key] = p
                runCatching { p.outputStream.use { it.write(prompt.toByteArray()) } }
                val parser = StreamParser { tool -> events.emit("agent.activity", "id" to agentId, "taskId" to taskId, "tool" to tool, "status" to "running") }
                val reader = Thread { runCatching { p.inputStream.bufferedReader().forEachLine { parser.line(it) } } }.apply { isDaemon = true; start() }
                val finished = try { runInterruptible { p.waitFor(timeoutMs, TimeUnit.MILLISECONDS) } } catch (e: CancellationException) { Proc.kill(p); throw e }
                if (!finished) Proc.kill(p)
                reader.join(5_000)
                val killed = procs[key] !== p // abort() süreci listeden çıkarır
                parser.result(timedOut = !finished, aborted = killed && finished, exit = if (finished) p.exitValue() else -1)
            }
            val r = PromptResult(out.text, out.error, out.inputTokens, out.outputTokens, out.cost)
            onUsage(agentId, r)
            agents.update(agentId) { it.copy(lastOutput = (out.error?.let { e -> "[$e] " } ?: "") + out.text.takeLast(2000)) }
            return r to out.sessionId
        } finally {
            procs.remove(key)
            mcp.revoke(token)
            cfg.delete()
            if (agents.get(agentId) != null) setState(agentId, AgentState.IDLE)
        }
    }

    private fun setState(id: String, s: AgentState) {
        agents.update(id) { it.copy(state = s) }
        events.emit("agent.state", "id" to id, "state" to s.name)
    }

    data class StreamResult(
        val text: String = "",
        val error: String? = null,
        val sessionId: String? = null,
        val inputTokens: Long = 0,
        val outputTokens: Long = 0,
        val cost: Double = 0.0,
    )

    /** `--output-format stream-json` satırlarını okur: araç kullanımları etkinlik olur, `result` satırı sonuçtur. */
    class StreamParser(private val onTool: (String) -> Unit = {}) {
        private var final: JsonObject? = null
        private val texts = StringBuilder()
        private var session: String? = null

        fun line(l: String) {
            val o = runCatching { OcderJson.parseToJsonElement(l).jsonObject }.getOrNull() ?: return
            o.s("session_id")?.let { session = it }
            when (o.s("type")) {
                "assistant" -> (o["message"] as? JsonObject)?.get("content")?.let { c ->
                    (c as? JsonArray)?.forEach { part ->
                        val p = part as? JsonObject ?: return@forEach
                        when (p.s("type")) {
                            "tool_use" -> p.s("name")?.let(onTool)
                            "text" -> p.s("text")?.let { if (texts.length < 200_000) texts.appendLine(it) }
                        }
                    }
                }
                "result" -> final = o
            }
        }

        fun result(timedOut: Boolean = false, aborted: Boolean = false, exit: Int = 0): StreamResult {
            val f = final
            val usage = f?.get("usage") as? JsonObject
            val input = listOf("input_tokens", "cache_creation_input_tokens", "cache_read_input_tokens").sumOf { (usage?.get(it) as? JsonPrimitive)?.longOrNull ?: 0L }
            val output = (usage?.get("output_tokens") as? JsonPrimitive)?.longOrNull ?: 0L
            val text = f?.s("result") ?: texts.toString().trim()
            val isError = (f?.get("is_error") as? JsonPrimitive)?.booleanOrNull == true
            val error = when {
                aborted -> "durduruldu"
                timedOut -> "zaman aşımı"
                f == null -> "Claude Code sonuç vermedi (çıkış $exit; giriş yapıldı mı? log: ~/.ocder/logs)"
                isError -> f.s("subtype")?.let { "Claude Code hatası: $it" } ?: "Claude Code hatası"
                else -> null
            }
            return StreamResult(text, error, f?.s("session_id") ?: session, input, output, (f?.get("total_cost_usd") as? JsonPrimitive)?.doubleOrNull ?: 0.0)
        }

        private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    }

    companion object {
        const val PERMISSION_TOOL = "permission_check"

        fun args(mcpConfigPath: String, model: String, resume: String?): List<String> = buildList {
            addAll(listOf("-p", "--output-format", "stream-json", "--verbose"))
            addAll(listOf("--mcp-config", mcpConfigPath, "--strict-mcp-config"))
            addAll(listOf("--permission-mode", "default", "--permission-prompt-tool", "mcp__${McpServer.SERVER_NAME}__$PERMISSION_TOOL"))
            // Ocder'ın kendi araçları sorulmaz; kapsamı MCP token'ı belirler.
            addAll(listOf("--allowedTools", "mcp__${McpServer.SERVER_NAME}"))
            if (model.isNotBlank()) addAll(listOf("--model", model))
            if (resume != null) addAll(listOf("--resume", resume))
        }

        fun mcpConfig(url: String, token: String) = buildJsonObject {
            putJsonObject("mcpServers") {
                putJsonObject(McpServer.SERVER_NAME) {
                    put("type", "http"); put("url", url)
                    putJsonObject("headers") { put("Authorization", "Bearer $token") }
                }
            }
        }
    }
}
