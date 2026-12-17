package dev.ocder.daemon

import dev.ocder.daemon.board.Board
import dev.ocder.daemon.board.Planner
import dev.ocder.daemon.github.GithubAccounts
import dev.ocder.daemon.handoff.Handoff
import dev.ocder.daemon.opencode.OpenCodeManager
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.provider.AnthropicClient
import dev.ocder.daemon.provider.ApiRuntime
import dev.ocder.daemon.provider.GeminiClient
import dev.ocder.daemon.provider.KeyRing
import dev.ocder.daemon.provider.OpenAiClient
import dev.ocder.daemon.provider.SecretStore
import dev.ocder.daemon.routing.Router
import dev.ocder.daemon.budget.Budget
import dev.ocder.daemon.playbook.Playbooks
import dev.ocder.daemon.budget.ResponseCache
import dev.ocder.shared.AgentDto
import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.daemon.opencode.PromptResult
import dev.ocder.shared.AgentKind
import dev.ocder.daemon.workspace.Git
import dev.ocder.daemon.workspace.Workspaces
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import java.io.Closeable

/** Tüm servislerin bağlandığı yer. */
class Daemon(val paths: OcderPaths, val version: String) : Closeable {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = Db(paths.db)
    val tokens = TokenStore(paths.token)
    val events = EventBus(db)
    val http = HttpClient(CIO) {
        install(HttpTimeout) { requestTimeoutMillis = 60_000; connectTimeoutMillis = 10_000 }
        expectSuccess = false
    }
    var policy = PermissionPolicy()
    val approvals = Approvals(db, events, scope)
    val github = GithubAccounts(paths, db, events, scope, ghCmd = { db.setting("ghCmd") ?: "gh" })
    val workspaces = Workspaces(paths, db, events, Git(), githubEnv = { github.env(it) }, clone = { a, r, d -> github.clone(a, r, d) })
    val secrets = SecretStore(paths.secrets)
    val keys: KeyRing = KeyRing(db, secrets, events, usable = { budget.keyOk(it) })
    val opencode = OpenCodeManager(
        paths, db, events, { policy }, approvals, http, scope,
        opencodeCmd = { opencodeCommand().split(' ').filter { it.isNotBlank() } },
        workspaceRoot = { workspaces.root(it) },
        checkKeys = { k, ids -> keys.validate(k, ids) },
    )
    val api = ApiRuntime(
        opencode.agents, keys,
        mapOf(AgentKind.GEMINI to GeminiClient(http), AgentKind.OPENAI to OpenAiClient(http), AgentKind.ANTHROPIC to AnthropicClient(http)),
        { policy }, approvals, events, scope,
        onUsage = { agentId, keyId, _, u -> budget.record(agentId, keyId, u.inputTokens, u.outputTokens) },
        agentOk = { budget.agentOk(it) },
    )
    val budget: Budget = Budget(db, events, agent = { opencode.agents.get(it) }, key = { keys.get(it) })
    val cache = ResponseCache(db)
    /** Ajanın türüne göre OpenCode ya da API çalışma zamanı; salt okunur işler önbellekten, OpenCode kullanımı bütçeye. */
    val runtime = AgentRuntimes(
        { opencode.agents.get(it) }, opencode, api, cache,
        recordOpenCode = { id, r -> budget.record(id, null, r.inputTokens, r.outputTokens, r.cost) },
    )
    val router = Router(db, events, agentExists = { opencode.agents.get(it) != null }, available = { apiAgentReady(it) && budget.agentOk(it) })
    val board = Board(
        db, events, workspaces, runtime, Planner(runtime), scope, agentExists = { opencode.agents.get(it) != null }, router = router,
        needsContext = { opencode.agents.get(it)?.kind?.let { k -> k != AgentKind.OPENCODE } ?: false },
    )

    /** API ajanı: bağlı anahtarlarından biri kısa süre içinde kullanılabilir mi. OpenCode hesapları her zaman evet. */
    private fun apiAgentReady(agentId: String): Boolean {
        val a = opencode.agents.get(agentId) ?: return false
        if (a.kind == AgentKind.OPENCODE) return true
        val w = keys.waitMillis(a.keyIds) ?: return false
        return w <= 20_000
    }
    val handoff = Handoff(board, workspaces)
    val playbooks = Playbooks(
        db, events, board, scope,
        agentExists = { opencode.agents.get(it) != null },
        roleAgents = { router.roles.get(it)?.agentIds },
        workspaceExists = { workspaces.get(it) != null },
        testCommandOf = { workspaces.get(it)?.testCommand?.takeIf { c -> c.isNotBlank() } },
    )

    val summary = dev.ocder.daemon.mcp.Summary(board, workspaces, agents = { opencode.list() }, pendingApprovals = { approvals.list().size })
    val mcp = dev.ocder.daemon.mcp.McpServer(paths.mcpToken, version) { dev.ocder.daemon.mcp.OcderTools.build(this) }

    /** 3.2 Baş yönetici ajan (Ayarlar'da seçilir); silinmişse null. */
    fun managerAgentId(): String? = db.setting("managerAgentId")?.takeIf { it.isNotBlank() && opencode.agents.get(it) != null }

    /** Ayar yoksa kurulumun yazdığı grun sarmalayıcısı (~/.ocder/bin/opencode), o da yoksa PATH'teki opencode. */
    fun opencodeCommand(): String = db.setting("opencodeCmd") ?: defaultOpencode(paths)

    fun start() {
        runCatching { budget.prune() }
        board.recover()
        board.start()
        playbooks.start()
        opencode.startHealthMonitor()
        events.emit("daemon.started", "version" to version)
    }

    override fun close() {
        opencode.stopAll()
        scope.cancel()
        http.close()
        db.close()
    }
}

fun defaultOpencode(paths: OcderPaths): String =
    java.io.File(paths.root, "bin/opencode").takeIf { it.canExecute() }?.path ?: "opencode"

class AgentRuntimes(
    private val agentOf: (String) -> AgentDto?,
    private val opencode: AgentRuntime,
    private val api: AgentRuntime,
    private val cache: ResponseCache? = null,
    private val recordOpenCode: (String, PromptResult) -> Unit = { _, _ -> },
    private val headOf: suspend (java.io.File) -> String = { dir -> Proc.run(listOf("git", "rev-parse", "HEAD"), cwd = dir).stdout.trim() },
) : AgentRuntime {
    override suspend fun run(agentId: String, root: java.io.File, title: String, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean): PromptResult {
        val a = agentOf(agentId)
        val isOpenCode = (a?.kind ?: AgentKind.OPENCODE) == AgentKind.OPENCODE
        // 2.11: yalnızca salt okunur işler (planlama, özet) önbelleğe girer; anahtar depo durumunu (HEAD) da içerir.
        val key = if (readOnly && cache != null && a != null) ResponseCache.key(a.kind.name, a.model, agentId, root.path, headOf(root), prompt) else null
        key?.let { k -> cache!!.get(k)?.let { return PromptResult(it) } }
        val r = (if (isOpenCode) opencode else api).run(agentId, root, title, prompt, taskId, timeoutMs, readOnly)
        if (isOpenCode) recordOpenCode(agentId, r)
        if (key != null && r.error == null) cache!!.put(key, r.text)
        return r
    }

    override suspend fun abort(taskId: String) { opencode.abort(taskId); api.abort(taskId) }
}
