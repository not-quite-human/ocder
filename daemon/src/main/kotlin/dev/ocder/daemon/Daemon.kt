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
import dev.ocder.shared.ChatKind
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
    /** Her hesabın sohbet kaydı; araç adımlarını olaylardan kendisi toplar. */
    val transcript = dev.ocder.daemon.chat.Transcript(db, events).also { t -> events.listen(t::onEvent) }
    /** Kullanıcının bütün yapay zekâlara geçerli ortak kuralları (haritalı). */
    val rules = dev.ocder.daemon.rules.Rules(db, events, paths.rules)
    val http = HttpClient(CIO) {
        install(HttpTimeout) { requestTimeoutMillis = 60_000; connectTimeoutMillis = 10_000 }
        expectSuccess = false
    }
    /** HTTP portu (MCP adresi için; `serve` ayarlar). */
    @Volatile var port: Int = dev.ocder.shared.DAEMON_PORT
    /** Otonom mod: soru yok, ajanlar yalnızca izin verilen depolarda çalışır. */
    val autonomy = dev.ocder.daemon.policy.Autonomy(db, events)
    var policy = PermissionPolicy(autonomy = { autonomyScope(it) })
    val approvals = Approvals(db, events, scope)
    val github = GithubAccounts(paths, db, events, scope, ghCmd = { db.setting("ghCmd") ?: "gh" })
    /** 3.6-3.10 PR işlemleri (gh REST). */
    val prApi: dev.ocder.daemon.github.PrApi = dev.ocder.daemon.github.GhPrApi { acc, args, stdin -> github.ghRaw(acc, args, stdin) }
    val workspaces = Workspaces(paths, db, events, Git(), githubEnv = { github.env(it) }, clone = { a, r, d -> github.clone(a, r, d) })
    val mcp = dev.ocder.daemon.mcp.McpServer(paths.mcpToken, version) {
        dev.ocder.daemon.mcp.OcderTools.build(this) + dev.ocder.daemon.claude.PermissionTool.build({ policy }, approvals) { c, detail ->
            events.emit("permission.denied", "agentId" to c.agentId, "taskId" to c.taskId, "detail" to detail)
        }
    }
    val secrets = SecretStore(paths.secrets)
    val keys: KeyRing = KeyRing(db, secrets, events, usable = { budget.keyOk(it) })
    val opencode = OpenCodeManager(
        paths, db, events, { policy }, approvals, http, scope,
        opencodeCmd = { opencodeCommand().split(' ').filter { it.isNotBlank() } },
        workspaceRoot = { workspaces.root(it) },
        checkKeys = { k, ids -> keys.validate(k, ids) },
        geminiKey = { a -> a.keyIds.firstOrNull()?.let { keys.value(it) } },
        mcpAccess = { id -> dev.ocder.daemon.opencode.McpAccess(mcpUrl(port), opencodeMcpToken(id)) },
    )
    /** OpenCode hesaplarının Ocder MCP token'ları: daemon açık kaldıkça aynı kalır (çalışan OpenCode eskisini kullanır). */
    private val opencodeMcpTokens = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Hesap silinince MCP token'ı da geçersiz olur. */
    fun forgetOpencodeMcp(agentId: String) { opencodeMcpTokens.remove(agentId)?.let { mcp.revoke(it) } }
    private fun opencodeMcpToken(agentId: String): String = opencodeMcpTokens.getOrPut(agentId) {
        mcp.issue(dev.ocder.daemon.mcp.McpCaller(dev.ocder.daemon.mcp.McpScope.LEAD, agentId))
    }
    /** API sağlayıcı istemcileri (Gemini / Google AI Studio, OpenAI, Anthropic); model listesi için de kullanılır. */
    val llm: Map<AgentKind, dev.ocder.daemon.provider.LlmClient> =
        mapOf(AgentKind.GEMINI to GeminiClient(http), AgentKind.OPENAI to OpenAiClient(http), AgentKind.ANTHROPIC to AnthropicClient(http))
    val api = ApiRuntime(
        opencode.agents, keys,
        llm,
        { policy }, approvals, events, scope,
        onUsage = { agentId, keyId, _, u -> budget.record(agentId, keyId, u.inputTokens, u.outputTokens) },
        agentOk = { budget.agentOk(it) },
    )
    /** 3.4 Claude Code ajanları (başsız `claude -p`). */
    val claude = dev.ocder.daemon.claude.ClaudeCodeRuntime(
        paths, db, opencode.agents, events, mcp, mcpUrl = { mcpUrl(port) },
        claudeCmd = { claudeCommand().split(' ').filter { it.isNotBlank() } },
        isManager = { it == managerAgentId() },
        workspaceRoot = { workspaces.root(it) },
        onUsage = { id, r -> budget.record(id, null, r.inputTokens, r.outputTokens, r.cost) },
    )
    val budget: Budget = Budget(db, events, agent = { opencode.agents.get(it) }, key = { keys.get(it) })
    val cache = ResponseCache(db)
    /** Ajanın türüne göre OpenCode ya da API çalışma zamanı; salt okunur işler önbellekten, OpenCode kullanımı bütçeye. */
    val runtime = AgentRuntimes(
        { opencode.agents.get(it) }, opencode, api, cache, claude = claude,
        recordOpenCode = { id, r -> budget.record(id, null, r.inputTokens, r.outputTokens, r.cost) },
        transcript = transcript,
        rules = rules,
    )
    val router = Router(db, events, agentExists = { opencode.agents.get(it) != null }, available = { apiAgentReady(it) && budget.agentOk(it) }, manager = { managerAgentId() })
    /** 3.2/3.5 Baş yönetici kuralları (özet tembel: pano oluştuktan sonra). */
    private val manager = dev.ocder.daemon.claude.Manager(runtime, events, summary = { summary }, manager = { managerAgentId() })
    val board: Board = Board(
        db, events, workspaces, runtime, Planner(runtime), scope, agentExists = { opencode.agents.get(it) != null }, router = router,
        needsContext = { opencode.agents.get(it)?.kind?.let { k -> k != AgentKind.OPENCODE && k != AgentKind.CLAUDE_CODE } ?: false },
        escalation = manager,
        prs = dev.ocder.daemon.board.PrPipeline(prApi, workspaces, events),
        roster = { opencode.list() },
        autonomy = { autonomy.scope(it) },
    )

    /** Dizinin otonom moddaki yeri: çalışma alanının kendisi ya da bir görevin worktree'si izinli depoya ait olmalı. */
    fun autonomyScope(root: java.io.File?): dev.ocder.daemon.policy.AutonomyScope {
        if (!autonomy.get().enabled) return dev.ocder.daemon.policy.AutonomyScope.OFF
        return autonomy.scope(root?.let { workspaceOf(it) })
    }

    /** Dizinin ait olduğu çalışma alanı (worktree ise görevin hedefinden); bulunamazsa null. */
    fun workspaceOf(root: java.io.File): String? {
        workspaces.list().firstOrNull { isInside(java.io.File(it.path), root) }?.let { return it.id }
        val wts = paths.worktrees.absoluteFile.normalize()
        var f: java.io.File? = root.absoluteFile.normalize()
        while (f?.parentFile != null) {
            if (f.parentFile == wts) return board.tasks.get(f.name)?.let { t -> board.goals.get(t.goalId)?.workspaceId }
            f = f.parentFile
        }
        return null
    }

    /** API ajanı: bağlı anahtarlarından biri kısa süre içinde kullanılabilir mi. OpenCode hesapları her zaman evet. */
    private fun apiAgentReady(agentId: String): Boolean {
        val a = opencode.agents.get(agentId) ?: return false
        if (a.kind == AgentKind.OPENCODE || a.kind == AgentKind.CLAUDE_CODE) return true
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
        extraVars = { mapOf(dev.ocder.daemon.playbook.SelfImprove.VAR to dev.ocder.daemon.playbook.SelfImprove.render(transcript.recentUser(20))) },
    )

    /** Tek düğmeli "Geliştir" akışı: ayarı yönetilen playbook'a çevirir (ana ekran). */
    val develop = dev.ocder.daemon.playbook.Develop(
        db, events, playbooks, autonomy,
        agentExists = { opencode.agents.get(it) != null },
        workspaceExists = { workspaces.get(it) != null },
    )

    /**
     * Depo için "Ortamı geliştir" playbook'unu kurar (varsa olanı döndürür). Koordinatör: verilen hesap, yoksa baş yönetici,
     * o da yoksa ilk OpenCode hesabı.
     */
    fun addSelfImprove(workspaceId: String, agentId: String?): dev.ocder.shared.PlaybookDto {
        require(workspaces.get(workspaceId) != null) { "çalışma alanı yok" }
        playbooks.list().firstOrNull { it.name == dev.ocder.daemon.playbook.SelfImprove.NAME && it.workspaceId == workspaceId }?.let { return it }
        val lead = agentId?.takeIf { opencode.agents.get(it) != null } ?: managerAgentId()
            ?: opencode.list().firstOrNull { it.kind == AgentKind.OPENCODE }?.id
            ?: throw IllegalArgumentException("önce bir OpenCode hesabı ekle")
        return playbooks.create(dev.ocder.daemon.playbook.SelfImprove.playbook(workspaceId, lead))
    }

    /** Yapay zekâya playbook yazdırma (panelde "Yapay zekâya yazdır"). */
    val playbookWriter = dev.ocder.daemon.playbook.PlaybookWriter(
        runtime, validate = { playbooks.check(it) }, agents = { opencode.list() }, roles = { router.list() }, workspaces = { workspaces.list() },
    )

    val summary: dev.ocder.daemon.mcp.Summary = dev.ocder.daemon.mcp.Summary(board, workspaces, agents = { opencode.list() }, pendingApprovals = { approvals.list().size })

    /** Anahtarın erişebildiği modeller (anahtarı da dener). */
    suspend fun keyModels(keyId: String): List<String> {
        val k = keys.get(keyId) ?: throw NoSuchElementException("anahtar yok")
        val client = llm[k.provider] ?: throw IllegalArgumentException("bu sağlayıcı için model listesi yok")
        val value = keys.value(k.id) ?: throw NoSuchElementException("anahtar yok")
        return try { client.listModels(value) } catch (e: dev.ocder.daemon.provider.ProviderException) {
            throw IllegalStateException("anahtar denenemedi: ${e.message}")
        }
    }

    /**
     * Hesabın platformuna göre seçilebilecek modeller: OpenCode `opencode models` (hesabın girişleri ve bağlı Gemini
     * anahtarıyla), Claude Code takma adları, API hesaplarında ilk anahtarın sağlayıcıdan aldığı liste.
     */
    suspend fun agentModels(agentId: String): List<String> {
        val a = opencode.agents.get(agentId) ?: throw NoSuchElementException("ajan yok")
        return when (a.kind) {
            AgentKind.CLAUDE_CODE -> dev.ocder.shared.CLAUDE_CODE_MODELS
            AgentKind.OPENCODE -> {
                opencode.writeConfig(agentId)
                val r = Proc.run(opencodeCommand().split(' ').filter { it.isNotBlank() } + "models", env = opencode.env(agentId), timeout = kotlin.time.Duration.parse("2m"), cwd = null)
                check(r.ok) { "OpenCode modelleri alınamadı: ${(r.stderr.ifBlank { r.stdout }).take(300)}" }
                parseOpenCodeModels(r.stdout)
            }
            else -> keyModels(a.keyIds.firstOrNull() ?: throw IllegalStateException("hesaba bağlı anahtar yok"))
        }
    }

    /** 3.2 Baş yönetici ajan (Ayarlar'da seçilir); silinmişse null. */
    fun managerAgentId(): String? = db.setting("managerAgentId")?.takeIf { it.isNotBlank() && opencode.agents.get(it) != null }

    /** Ayar yoksa kurulumun yazdığı Ubuntu başlatıcısı (~/.ocder/bin/opencode), o da yoksa PATH'teki opencode. */
    fun opencodeCommand(): String = db.setting("opencodeCmd") ?: defaultOpencode(paths)

    /** 3.4 Claude Code komutu: ayar, yoksa ~/.ocder/bin/claude (Ubuntu başlatıcısı), o da yoksa PATH'teki claude. */
    fun claudeCommand(): String = db.setting("claudeCmd")
        ?: java.io.File(paths.root, "bin/claude").takeIf { it.canExecute() }?.path ?: "claude"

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
    private val claude: AgentRuntime? = null,
    private val recordOpenCode: (String, PromptResult) -> Unit = { _, _ -> },
    private val headOf: suspend (java.io.File) -> String = { dir -> Proc.run(listOf("git", "rev-parse", "HEAD"), cwd = dir).stdout.trim() },
    /** Panonun, planlayıcının ve yöneticinin verdiği işler hesabın sohbet kaydına da yazılır. */
    private val transcript: dev.ocder.daemon.chat.Transcript? = null,
    /** Ortak kurallar her işin başına (haritalı) eklenir. */
    private val rules: dev.ocder.daemon.rules.Rules? = null,
) : AgentRuntime {
    override suspend fun run(agentId: String, root: java.io.File, title: String, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean): PromptResult {
        val a = agentOf(agentId)
        val isOpenCode = (a?.kind ?: AgentKind.OPENCODE) == AgentKind.OPENCODE
        // 2.11: yalnızca salt okunur işler (planlama, özet) önbelleğe girer; anahtar depo durumunu (HEAD) da içerir.
        transcript?.add(agentId, ChatKind.TASK, prompt, title = title, taskId = taskId)
        // Ortak kurallar işin başına eklenir; önbellek anahtarı da kurallı metinden (kurallar değişince önbellek geçersiz).
        val full = rules?.apply(prompt, title) ?: prompt
        val key = if (readOnly && cache != null && a != null) ResponseCache.key(a.kind.name, a.model, agentId, root.path, headOf(root), full) else null
        key?.let { k ->
            cache!!.get(k)?.let {
                transcript?.add(agentId, ChatKind.AGENT, it, title = "$title (önbellekten)", taskId = taskId)
                return PromptResult(it)
            }
        }
        val rt = when {
            isOpenCode -> opencode
            a?.kind == AgentKind.CLAUDE_CODE && claude != null -> claude
            else -> api
        }
        val r = rt.run(agentId, root, title, full, taskId, timeoutMs, readOnly)
        if (isOpenCode) recordOpenCode(agentId, r)
        transcript?.add(agentId, ChatKind.AGENT, replyText(r), title = title, taskId = taskId, error = r.error != null)
        if (key != null && r.error == null) cache!!.put(key, r.text)
        return r
    }

    override suspend fun abort(taskId: String) { opencode.abort(taskId); api.abort(taskId); claude?.abort(taskId) }
}

/** Yanıt metni; hata varsa sonuna eklenir. Sohbet kaydında ve panelde aynı biçimde görünür. */
fun replyText(r: PromptResult): String = when {
    r.error == null -> r.text
    r.text.isBlank() -> "Hata: ${r.error}"
    else -> "${r.text}\n\nHata: ${r.error}"
}

/** `opencode models` çıktısı: satır başına `sağlayıcı/model`; diğer satırlar (uyarı, ilerleme) atlanır. */
fun parseOpenCodeModels(out: String): List<String> =
    out.lineSequence().map { it.trim() }.filter { OPENCODE_MODEL_RX.matches(it) }.distinct().toList()

private val OPENCODE_MODEL_RX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.:@\\[\\]/-]+$")
