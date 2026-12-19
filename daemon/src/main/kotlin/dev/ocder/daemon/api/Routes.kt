package dev.ocder.daemon.api

import dev.ocder.daemon.Daemon
import dev.ocder.daemon.Log
import dev.ocder.daemon.Proc
import dev.ocder.shared.ApprovalDecision
import dev.ocder.shared.ChatKind
import dev.ocder.shared.RuleInput
import dev.ocder.shared.RulesMapDto
import dev.ocder.shared.ChatRequest
import dev.ocder.shared.CloneRequest
import dev.ocder.shared.ErrorDto
import dev.ocder.shared.ExecRequest
import dev.ocder.shared.ExecResult
import dev.ocder.shared.HealthDto
import dev.ocder.shared.NewAgent
import dev.ocder.shared.NewGoal
import dev.ocder.shared.NewRepo
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.AgentPatch
import dev.ocder.shared.AgentKind
import dev.ocder.shared.ApiKeyPatch
import dev.ocder.shared.NewApiKey
import dev.ocder.shared.NewRole
import dev.ocder.shared.NewPlaybook
import dev.ocder.shared.RolePatch
import dev.ocder.shared.AgentState
import dev.ocder.shared.OcderJson
import dev.ocder.shared.PlanDto
import dev.ocder.shared.TaskDraft
import dev.ocder.shared.TaskPatch
import dev.ocder.shared.WorkspaceType
import dev.ocder.shared.mask
import dev.ocder.shared.MergeRequest
import dev.ocder.shared.CommentRequest
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.http.ContentType
import dev.ocder.shared.McpInfoDto
import dev.ocder.daemon.mcpAddCommand
import dev.ocder.daemon.mcpUrl
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.sse.SSE
import io.ktor.server.sse.sse
import io.ktor.sse.ServerSentEvent
import kotlinx.serialization.json.JsonObject
import java.io.File
import kotlin.time.Duration.Companion.minutes

private val BearerAuth = createApplicationPlugin("BearerAuth", ::AuthConfig) {
    val check = pluginConfig.check
    onCall { call ->
        // 3.1 MCP ucu kendi token'ıyla doğrulanır (McpServer.authenticate).
        if (call.request.path() == "/mcp") return@onCall
        if (!check(call.request.headers["Authorization"])) call.respond(HttpStatusCode.Unauthorized, ErrorDto("yetkisiz"))
    }
}

class AuthConfig { var check: (String?) -> Boolean = { false } }

private fun ApplicationCall.id(name: String = "id"): String =
    parameters[name]?.takeIf { it.matches(Regex("^[A-Za-z0-9_-]{1,64}$")) } ?: throw IllegalArgumentException("geçersiz kimlik")

fun Application.ocderModule(d: Daemon) {
    install(ContentNegotiation) { json(OcderJson) }
    install(SSE)
    install(BearerAuth) { check = { d.tokens.check(it) } }
    install(StatusPages) {
        exception<Throwable> { call, e ->
            val (code, msg) = when (e) {
                is BadRequestException -> HttpStatusCode.BadRequest to "geçersiz istek gövdesi"
                is IllegalArgumentException -> HttpStatusCode.BadRequest to (e.message ?: "geçersiz istek")
                is NoSuchElementException -> HttpStatusCode.NotFound to (e.message ?: "bulunamadı")
                is IllegalStateException -> HttpStatusCode.Conflict to (e.message ?: "durum uygun değil")
                else -> { Log.error("istek hatası ${call.request.local.uri}", e); HttpStatusCode.InternalServerError to "iç hata" }
            }
            call.respond(code, ErrorDto(mask(msg)))
        }
    }
    routing {
        get("/health") {
            val agents = d.opencode.list()
            call.respond(HealthDto(d.version, opencodeVersion = d.opencode.opencodeVersion, agents = agents.size, busy = agents.count { it.state == AgentState.BUSY }))
        }
        sse("/events") {
            val since = call.request.headers["Last-Event-ID"]?.toLongOrNull() ?: call.request.queryParameters["since"]?.toLongOrNull() ?: Long.MAX_VALUE
            var last = if (since == Long.MAX_VALUE) Long.MAX_VALUE else since
            if (since != Long.MAX_VALUE) d.events.since(since).forEach { e -> send(ServerSentEvent(OcderJson.encodeToString(dev.ocder.shared.EventDto.serializer(), e), event = e.type, id = e.seq.toString())); last = e.seq }
            d.events.flow.collect { e ->
                if (last != Long.MAX_VALUE && e.seq <= last) return@collect
                send(ServerSentEvent(OcderJson.encodeToString(dev.ocder.shared.EventDto.serializer(), e), event = e.type, id = e.seq.toString()))
            }
        }
        mcp(d)
        agents(d)
        keys(d)
        get("/usage") {
            val days = call.request.queryParameters["days"]?.toIntOrNull()?.coerceIn(1, 90) ?: 14
            call.respond(d.budget.status(days, d.opencode.list(), d.keys.list()))
        }
        get("/doctor") {
            call.respond(dev.ocder.daemon.Doctor.run(d.paths, d.opencodeCommand().split(' ').filter { it.isNotBlank() },
                d.claudeCommand().split(' ').filter { it.isNotBlank() }, d.db.setting("ghCmd") ?: "gh"))
        }
        delete("/cache") { d.cache.clear(); call.respond(HttpStatusCode.NoContent) }
        route("/playbooks") {
            get { call.respond(d.playbooks.list()) }
            post { call.respond(HttpStatusCode.Created, d.playbooks.create(call.receive<NewPlaybook>())) }
            // Yapay zekâ anlatılanı playbook'a çevirir; doğrulanır ama kaydedilmez (panel gösterir, kullanıcı kaydeder).
            post("/self-improve") {
                val r = call.receive<dev.ocder.shared.SelfImproveRequest>()
                call.respond(d.addSelfImprove(r.workspaceId, r.agentId))
            }
            post("/draft") {
                val req = call.receive<dev.ocder.shared.PlaybookDraftRequest>()
                val agent = d.opencode.agents.get(req.agentId) ?: throw NoSuchElementException("ajan yok")
                val existing = req.playbookId?.let { d.playbooks.playbooks.get(it) ?: throw NoSuchElementException("playbook yok") }
                val ws = req.workspaceId ?: existing?.workspaceId ?: agent.workspaceId
                val root = d.workspaces.root(ws)?.takeIf { it.isDirectory } ?: File(System.getProperty("user.home"))
                call.respond(d.playbookWriter.draft(req.description, agent.id, root, ws, existing))
            }
            put("/{id}") { call.respond(d.playbooks.update(call.id(), call.receive<NewPlaybook>())) }
            delete("/{id}") { d.playbooks.delete(call.id()); call.respond(HttpStatusCode.NoContent) }
            post("/{id}/run") { call.respond(HttpStatusCode.Created, d.playbooks.runNow(call.id())) }
        }
        route("/runs") {
            get {
                val pb = call.request.queryParameters["playbook"]
                call.respond(d.playbooks.runs.all().filter { pb == null || it.playbookId == pb }.sortedByDescending { it.startedAt }.take(200))
            }
            post("/{id}/stop") { d.playbooks.stop(call.id()); call.respond(HttpStatusCode.NoContent) }
        }
        route("/rules") {
            get { call.respond(d.rules.list()) }
            get("/map") { call.respond(RulesMapDto(d.rules.mapText(), d.rules.dirPath())) }
            post { call.respond(HttpStatusCode.Created, d.rules.create(call.receive<RuleInput>())) }
            put("/{id}") { call.respond(d.rules.update(call.id(), call.receive<RuleInput>())) }
            delete("/{id}") { d.rules.delete(call.id()); call.respond(HttpStatusCode.NoContent) }
        }
        route("/roles") {
            get { call.respond(d.router.list()) }
            post { call.respond(HttpStatusCode.Created, d.router.create(call.receive<NewRole>())) }
            patch("/{id}") { call.respond(d.router.update(call.id(), call.receive<RolePatch>())) }
            delete("/{id}") { d.router.delete(call.id()); call.respond(HttpStatusCode.NoContent) }
        }
        workspaces(d)
        github(d)
        board(d)
        route("/approvals") {
            get { call.respond(d.approvals.list()) }
            post("/{id}") {
                val ok = d.approvals.decide(call.id(), call.receive<ApprovalDecision>().allow)
                if (!ok) throw NoSuchElementException("onay isteği yok ya da süresi doldu")
                call.respond(HttpStatusCode.NoContent)
            }
        }
        route("/develop") {
            get { call.respond(d.develop.get()) }
            put { call.respond(d.develop.set(call.receive<dev.ocder.shared.DevelopDto>())) }
            // Ayarı kaydeder, açar ve hemen bir çalıştırma başlatır.
            post("/run") { call.respond(HttpStatusCode.Created, d.develop.runNow(call.receive<dev.ocder.shared.DevelopDto>())) }
        }
        route("/autonomy") {
            get { call.respond(d.autonomy.get()) }
            put {
                val a = call.receive<dev.ocder.shared.AutonomyDto>()
                require(a.workspaceIds.all { d.workspaces.get(it) != null }) { "bilinmeyen çalışma alanı" }
                require(!a.enabled || a.workspaceIds.isNotEmpty()) { "otonom mod için en az bir depo seç" }
                call.respond(d.autonomy.set(a))
            }
        }
        get("/handoff/{id}") { call.respond(d.handoff.forTask(call.id())) }
        route("/settings") {
            get { call.respond(mapOf("opencodeCmd" to d.opencodeCommand(), "ghCmd" to (d.db.setting("ghCmd") ?: "gh"), "claudeCmd" to d.claudeCommand(), "managerAgentId" to (d.managerAgentId() ?: ""))) }
            put {
                val body = call.receive<Map<String, String>>()
                body["opencodeCmd"]?.let { require(it.matches(Regex("^[A-Za-z0-9_./ -]{1,200}$"))) { "geçersiz komut" }; d.db.setSetting("opencodeCmd", it) }
                body["ghCmd"]?.let { require(it.matches(Regex("^[A-Za-z0-9_./-]{1,200}$"))) { "geçersiz komut" }; d.db.setSetting("ghCmd", it) }
                body["claudeCmd"]?.let { require(it.matches(Regex("^[A-Za-z0-9_./ -]{1,200}$"))) { "geçersiz komut" }; d.db.setSetting("claudeCmd", it) }
                body["managerAgentId"]?.let { require(it.isEmpty() || d.opencode.agents.get(it) != null) { "bilinmeyen ajan" }; d.db.setSetting("managerAgentId", it) }
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

/** 3.1 MCP (Streamable HTTP): yalnızca POST; sunucudan istemciye akış sunulmaz (GET 405). */
private fun Route.mcp(d: Daemon) {
    route("/mcp") {
        post {
            val r = d.mcp.handle(call.request.headers["Authorization"], call.request.headers["Origin"], call.request.headers["MCP-Protocol-Version"], call.receiveText())
            if (r.status == 401) call.response.header("WWW-Authenticate", "Bearer")
            if (r.body == null) call.respond(HttpStatusCode.fromValue(r.status), "")
            else call.respondText(r.body, ContentType.Application.Json, HttpStatusCode.fromValue(r.status))
        }
        get { call.response.header("Allow", "POST"); call.respond(HttpStatusCode.MethodNotAllowed, "") }
        delete { call.response.header("Allow", "POST"); call.respond(HttpStatusCode.MethodNotAllowed, "") }
    }
    // Panel token'ıyla: Claude Code'u bağlamak için adres ve komut.
    get("/mcp-info") {
        val port = call.request.local.localPort
        call.respond(McpInfoDto(mcpUrl(port), d.mcp.token, mcpAddCommand(d.mcp.token, port), d.managerAgentId()))
    }
}

private fun Route.agents(d: Daemon) = route("/agents") {
    get { call.respond(d.opencode.list()) }
    post { call.respond(HttpStatusCode.Created, d.opencode.create(call.receive<NewAgent>())) }
    patch("/{id}") { call.respond(d.opencode.update(call.id(), call.receive<AgentPatch>())) }
    delete("/{id}") { val id = call.id(); d.opencode.delete(id); d.forgetOpencodeMcp(id); d.router.forgetAgent(id); d.transcript.clear(id); call.respond(HttpStatusCode.NoContent) }
    // Sohbet kaydı: eskiden yeniye; `before` ile daha eskisi istenir.
    get("/{id}/transcript") {
        val before = call.request.queryParameters["before"]?.toLongOrNull()
        val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 200
        call.respond(d.transcript.list(call.id(), before, limit))
    }
    get("/{id}/models") { call.respond(d.agentModels(call.id())) }
    get("/{id}/model-chain") { call.respond(d.opencode.modelChain(call.id())) }
    delete("/{id}/transcript") { d.transcript.clear(call.id()); call.respond(HttpStatusCode.NoContent) }
    post("/{id}/start") { d.opencode.start(call.id()); call.respond(HttpStatusCode.NoContent) }
    post("/{id}/stop") { val id = call.id(); d.claude.abortChat(id); d.opencode.stop(id); call.respond(HttpStatusCode.NoContent) }
    post("/{id}/chat") {
        val id = call.id(); val req = call.receive<ChatRequest>()
        require(req.text.isNotBlank()) { "mesaj boş" }
        val agent = d.opencode.agents.get(id) ?: throw NoSuchElementException("ajan yok")
        d.transcript.add(id, ChatKind.USER, req.text.take(20_000), title = if (req.newSession) "Yeni oturum" else null)
        val text = d.rules.forChat(id, req.text, req.newSession)
        val r = if (agent.kind == AgentKind.OPENCODE) d.opencode.chat(id, text, req.newSession).also { d.budget.record(id, null, it.inputTokens, it.outputTokens, it.cost) }
        else if (agent.kind == AgentKind.CLAUDE_CODE) d.claude.chat(id, text, req.newSession)
        else d.api.chat(id, d.workspaces.root(agent.workspaceId)?.takeIf { it.isDirectory } ?: File(System.getProperty("user.home")), text, req.newSession)
        d.transcript.add(id, ChatKind.AGENT, dev.ocder.daemon.replyText(r), error = r.error != null)
        call.respond(ExecResult(if (r.error == null) 0 else 1, r.error?.let { "${r.text}\n[$it]".trim() } ?: r.text))
    }
    post("/{id}/abort") {
        val id = call.id()
        when (d.opencode.agents.get(id)?.kind) {
            AgentKind.OPENCODE -> d.opencode.abortChat(id)
            AgentKind.CLAUDE_CODE -> d.claude.abortChat(id)
            else -> d.api.abortChat(id)
        }
        call.respond(HttpStatusCode.NoContent)
    }
    post("/{id}/exec") {
        // Kullanıcının kendi yazdığı komut: hesabın ortamında ve çalışma alanında çalışır.
        val id = call.id(); val req = call.receive<ExecRequest>()
        val agent = d.opencode.agents.get(id) ?: throw NoSuchElementException("ajan yok")
        require(req.command.isNotBlank() && req.command.length <= 10_000) { "komut boş ya da çok uzun" }
        val cwd = d.workspaces.root(agent.workspaceId)?.takeIf { it.isDirectory } ?: File(System.getProperty("user.home"))
        val env = when (agent.kind) { AgentKind.OPENCODE -> d.opencode.env(id); AgentKind.CLAUDE_CODE -> d.claude.env(id); else -> emptyMap() }
        val r = Proc.run(listOf("bash", "-lc", req.command), cwd = cwd, env = env, timeout = 10.minutes)
        call.respond(ExecResult(r.exit, mask(r.output.takeLast(200_000)) + if (r.timedOut) "\n[zaman aşımı]" else ""))
    }
}

/** 2.5 API anahtarları: değer yalnızca POST ile bir kez gelir; hiçbir yanıt onu içermez. */
private fun Route.keys(d: Daemon) = route("/keys") {
    get { call.respond(d.keys.list()) }
    post { call.respond(HttpStatusCode.Created, d.keys.add(call.receive<NewApiKey>())) }
    patch("/{id}") { call.respond(d.keys.update(call.id(), call.receive<ApiKeyPatch>())) }
    // Anahtarı dener ve erişebildiği modelleri döner (Gemini / Google AI Studio, OpenAI, Anthropic).
    get("/{id}/models") { call.respond(d.keyModels(call.id())) }
    delete("/{id}") {
        val id = call.id()
        val users = d.opencode.list().filter { id in it.keyIds }
        check(users.isEmpty()) { "anahtar şu ajanlarda kullanılıyor: ${users.joinToString { it.name }}" }
        d.keys.delete(id)
        call.respond(HttpStatusCode.NoContent)
    }
}

private fun Route.workspaces(d: Daemon) = route("/workspaces") {
    get { call.respond(d.workspaces.list()) }
    post {
        val req = call.receive<NewWorkspace>()
        if (req.type == WorkspaceType.LOCAL) require(req.path.isNotBlank()) { "klasör yolu gerekli" }
        val ws = d.workspaces.create(req)
        d.opencode.adoptWorkspace(ws.id) { d.workspaces.get(it) != null }
        call.respond(HttpStatusCode.Created, ws)
    }
    patch("/{id}") { call.respond(d.workspaces.patch(call.id(), call.receive<dev.ocder.shared.WorkspacePatch>())) }
    delete("/{id}") { d.workspaces.delete(call.id()); call.respond(HttpStatusCode.NoContent) }
}

private fun Route.github(d: Daemon) = route("/github") {
    get("/accounts") { call.respond(d.github.list()) }
    post("/accounts") { call.respond(HttpStatusCode.Created, d.github.startLogin()) }
    delete("/accounts/{id}") { d.github.remove(call.id()); call.respond(HttpStatusCode.NoContent) }
    get("/repos") { call.respond(d.github.repos(call.request.queryParameters["refresh"] == "1")) }
    post("/repos") { call.respond(HttpStatusCode.Created, d.github.createRepo(call.receive<NewRepo>())) }
    post("/repos/clone") {
        val req = call.receive<CloneRequest>()
        val ws = d.workspaces.create(NewWorkspace(name = req.workspaceName ?: req.fullName.substringAfter('/'), type = WorkspaceType.GITHUB, repo = req.fullName, githubAccountId = req.accountId))
        d.opencode.adoptWorkspace(ws.id) { d.workspaces.get(it) != null }
        call.respond(HttpStatusCode.Created, ws)
    }
    get("/repos/{owner}/{repo}/runs") {
        val full = "${call.parameters["owner"]}/${call.parameters["repo"]}"
        call.respond(d.github.runs(call.request.queryParameters["account"] ?: throw IllegalArgumentException("account gerekli"), full))
    }
    get("/repos/{owner}/{repo}/runs/{run}/log") {
        val full = "${call.parameters["owner"]}/${call.parameters["repo"]}"
        val run = call.parameters["run"]?.toLongOrNull() ?: throw IllegalArgumentException("geçersiz çalışma")
        call.respond(ExecResult(0, mask(d.github.runLog(call.request.queryParameters["account"] ?: throw IllegalArgumentException("account gerekli"), full, run))))
    }
    // 3.10 PR'lar: liste, ayrıntı (kontroller, dosyalar, yorumlar), birleştir, kapat, yorum, başarısız log özeti.
    route("/repos/{owner}/{repo}/pulls") {
        get {
            call.respond(d.prApi.list(call.account(), call.fullRepo(), call.request.queryParameters["state"] ?: "open"))
        }
        get("/{n}") { call.respond(d.prApi.detail(call.account(), call.fullRepo(), call.prNumber())) }
        post("/{n}/merge") {
            val err = d.prApi.merge(call.account(), call.fullRepo(), call.prNumber(), call.receive<MergeRequest>().method)
            if (err != null) throw IllegalStateException(err)
            d.events.emit("pr.merged", "repo" to call.fullRepo(), "number" to call.prNumber().toString())
            d.board.kick()
            call.respond(HttpStatusCode.NoContent)
        }
        post("/{n}/close") { d.prApi.close(call.account(), call.fullRepo(), call.prNumber()); d.board.kick(); call.respond(HttpStatusCode.NoContent) }
        post("/{n}/comments") {
            d.prApi.comment(call.account(), call.fullRepo(), call.prNumber(), call.receive<CommentRequest>().body)
            call.respond(HttpStatusCode.NoContent)
        }
        get("/{n}/failed-log") {
            val acc = call.account(); val repo = call.fullRepo()
            val s = d.prApi.status(acc, repo, call.prNumber())
            call.respond(ExecResult(0, if (s.failed.isEmpty()) "" else d.prApi.failedLog(acc, repo, s.failed)))
        }
    }
    get("/repos/{owner}/{repo}/releases") {
        val full = "${call.parameters["owner"]}/${call.parameters["repo"]}"
        call.respond(d.github.releases(call.request.queryParameters["account"] ?: throw IllegalArgumentException("account gerekli"), full))
    }
}

private fun Route.board(d: Daemon) {
    route("/goals") {
        get { call.respond(d.board.goals.all()) }
        post { call.respond(HttpStatusCode.Created, d.board.createGoal(call.receive<NewGoal>())) }
        post("/{id}/plan") { d.board.plan(call.id()); call.respond(HttpStatusCode.Accepted) }
        get("/{id}/plan") { call.respond(d.board.draft(call.id())) }
        post("/{id}/approve") {
            val plan = call.receive<PlanDto>()
            require(plan.goalId == call.id()) { "hedef uyuşmuyor" }
            call.respond(d.board.approve(plan))
        }
        post("/{id}/stop") { d.board.stop(call.id()); call.respond(HttpStatusCode.NoContent) }
        post("/{id}/cancel") { call.respond(d.board.cancelGoal(call.id())) }
        post("/{id}/resume") { call.respond(d.board.resume(call.id())) }
        post("/{id}/tasks") { call.respond(HttpStatusCode.Created, d.board.addTask(call.id(), call.receive<TaskDraft>())) }
    }
    route("/tasks") {
        get {
            val goal = call.request.queryParameters["goal"]
            call.respond(d.board.tasks.all().filter { goal == null || it.goalId == goal })
        }
        patch("/{id}") { call.respond(d.board.patch(call.id(), call.receive<TaskPatch>())) }
        post("/{id}/retry") { call.respond(d.board.retry(call.id())) }
        post("/{id}/cancel") { call.respond(d.board.cancel(call.id())) }
    }
}

private fun ApplicationCall.account() = request.queryParameters["account"]?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("account gerekli")
private fun ApplicationCall.fullRepo() = "${parameters["owner"]}/${parameters["repo"]}".also { require(dev.ocder.daemon.REPO_RX.matches(it)) { "geçersiz depo adı" } }
private fun ApplicationCall.prNumber() = parameters["n"]?.toIntOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException("geçersiz PR numarası")
