package dev.ocder.app.data

import dev.ocder.shared.AgentDto
import dev.ocder.shared.ApiKeyDto
import dev.ocder.shared.ApiKeyPatch
import dev.ocder.shared.AutonomyDto
import dev.ocder.shared.BudgetStatusDto
import dev.ocder.shared.NewApiKey
import dev.ocder.shared.NewPlaybook
import dev.ocder.shared.NewRole
import dev.ocder.shared.PlaybookDraftDto
import dev.ocder.shared.PlaybookDraftRequest
import dev.ocder.shared.PlaybookDto
import dev.ocder.shared.RoleDto
import dev.ocder.shared.RolePatch
import dev.ocder.shared.RunDto
import dev.ocder.shared.AgentPatch
import dev.ocder.shared.ApprovalDecision
import dev.ocder.shared.ApprovalDto
import dev.ocder.shared.ChatEntryDto
import dev.ocder.shared.RuleDto
import dev.ocder.shared.RuleInput
import dev.ocder.shared.RulesMapDto
import dev.ocder.shared.ChatRequest
import dev.ocder.shared.CloneRequest
import dev.ocder.shared.DAEMON_PORT
import dev.ocder.shared.ErrorDto
import dev.ocder.shared.EventDto
import dev.ocder.shared.ExecRequest
import dev.ocder.shared.ExecResult
import dev.ocder.shared.GithubAccountDto
import dev.ocder.shared.GoalDto
import dev.ocder.shared.HandoffDto
import dev.ocder.shared.HealthDto
import dev.ocder.shared.NewAgent
import dev.ocder.shared.NewGoal
import dev.ocder.shared.NewRepo
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.OcderJson
import dev.ocder.shared.PlanDto
import dev.ocder.shared.ReleaseDto
import dev.ocder.shared.RepoDto
import dev.ocder.shared.TaskDraft
import dev.ocder.shared.TaskDto
import dev.ocder.shared.TaskPatch
import dev.ocder.shared.WorkflowRunDto
import dev.ocder.shared.WorkspaceDto
import dev.ocder.shared.WorkspacePatch
import dev.ocder.shared.CommentRequest
import dev.ocder.shared.McpInfoDto
import dev.ocder.shared.MergeMethod
import dev.ocder.shared.MergeRequest
import dev.ocder.shared.PrDetailDto
import dev.ocder.shared.PullRequestDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class DaemonException(val code: Int, msg: String) : Exception(msg)

/** Daemon'un yerel HTTP API'si. Adres sabit 127.0.0.1; her istekte Bearer token. */
class DaemonClient(private val token: () -> String?) {
    private val base = "http://127.0.0.1:$DAEMON_PORT"
    private val json = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.MINUTES) // sohbet yanıtları uzun sürebilir
        .callTimeout(40, TimeUnit.MINUTES)
        .build()
    private val sseHttp = http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).callTimeout(0, TimeUnit.MILLISECONDS).build()

    private fun req(path: String) = Request.Builder().url(base + path).header("Authorization", "Bearer ${token() ?: ""}")

    private suspend fun <T> call(r: Request, ser: KSerializer<T>?): T? = withContext(Dispatchers.IO) {
        http.newCall(r).execute().use { resp -> parse(resp, ser) }
    }

    private fun <T> parse(resp: Response, ser: KSerializer<T>?): T? {
        val body = resp.body.string()
        if (!resp.isSuccessful) {
            val msg = runCatching { OcderJson.decodeFromString(ErrorDto.serializer(), body).error }.getOrDefault("HTTP ${resp.code}")
            throw DaemonException(resp.code, msg)
        }
        return if (ser == null || body.isBlank()) null else OcderJson.decodeFromString(ser, body)
    }

    private suspend fun <T> get(path: String, ser: KSerializer<T>): T = call(req(path).get().build(), ser)!!
    private suspend fun <B, T> post(path: String, body: B?, bser: KSerializer<B>?, ser: KSerializer<T>?): T? {
        val rb = if (body != null && bser != null) OcderJson.encodeToString(bser, body).toRequestBody(json) else "".toRequestBody(json)
        return call(req(path).post(rb).build(), ser)
    }
    private suspend fun postEmpty(path: String) { post<Unit, Unit>(path, null, null, null) }
    private suspend fun delete(path: String) { call<Unit>(req(path).delete().build(), null) }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    suspend fun health() = get("/health", HealthDto.serializer())

    // ajanlar
    suspend fun agents() = get("/agents", ListSerializer(AgentDto.serializer()))
    suspend fun createAgent(a: NewAgent) = post("/agents", a, NewAgent.serializer(), AgentDto.serializer())!!
    suspend fun updateAgent(id: String, p: AgentPatch) =
        call(req("/agents/$id").patch(OcderJson.encodeToString(AgentPatch.serializer(), p).toRequestBody(json)).build(), AgentDto.serializer())!!
    suspend fun deleteAgent(id: String) = delete("/agents/$id")
    suspend fun startAgent(id: String) = postEmpty("/agents/$id/start")
    suspend fun stopAgent(id: String) = postEmpty("/agents/$id/stop")
    suspend fun chat(id: String, text: String, newSession: Boolean) = post("/agents/$id/chat", ChatRequest(text, newSession), ChatRequest.serializer(), ExecResult.serializer())!!
    suspend fun abortChat(id: String) = postEmpty("/agents/$id/abort")
    suspend fun transcript(id: String, before: Long? = null, limit: Int = 150) =
        get("/agents/$id/transcript?limit=$limit" + (before?.let { "&before=$it" } ?: ""), ListSerializer(ChatEntryDto.serializer()))
    suspend fun clearTranscript(id: String) = delete("/agents/$id/transcript")
    suspend fun exec(id: String, cmd: String) = post("/agents/$id/exec", ExecRequest(cmd), ExecRequest.serializer(), ExecResult.serializer())!!

    // çalışma alanları
    suspend fun workspaces() = get("/workspaces", ListSerializer(WorkspaceDto.serializer()))
    suspend fun createWorkspace(w: NewWorkspace) = post("/workspaces", w, NewWorkspace.serializer(), WorkspaceDto.serializer())!!
    suspend fun deleteWorkspace(id: String) = delete("/workspaces/$id")
    suspend fun patchWorkspace(id: String, p: WorkspacePatch) = patchJson("/workspaces/$id", p, WorkspacePatch.serializer(), WorkspaceDto.serializer())

    // GitHub
    suspend fun githubAccounts() = get("/github/accounts", ListSerializer(GithubAccountDto.serializer()))
    suspend fun addGithub() = post<Unit, GithubAccountDto>("/github/accounts", null, null, GithubAccountDto.serializer())!!
    suspend fun removeGithub(id: String) = delete("/github/accounts/$id")
    suspend fun repos(refresh: Boolean) = get("/github/repos" + if (refresh) "?refresh=1" else "", ListSerializer(RepoDto.serializer()))
    suspend fun createRepo(r: NewRepo) = post("/github/repos", r, NewRepo.serializer(), RepoDto.serializer())!!
    suspend fun clone(r: CloneRequest) = post("/github/repos/clone", r, CloneRequest.serializer(), WorkspaceDto.serializer())!!
    suspend fun runs(account: String, repo: String) = get("/github/repos/$repo/runs?account=${enc(account)}", ListSerializer(WorkflowRunDto.serializer()))
    suspend fun runLog(account: String, repo: String, run: Long) = get("/github/repos/$repo/runs/$run/log?account=${enc(account)}", ExecResult.serializer())
    // 3.10 PR'lar
    private fun pullsPath(account: String, repo: String, rest: String = "") = "/github/repos/$repo/pulls$rest?account=${enc(account)}"
    suspend fun pulls(account: String, repo: String, state: String = "open") =
        get(pullsPath(account, repo) + "&state=${enc(state)}", ListSerializer(PullRequestDto.serializer()))
    suspend fun pull(account: String, repo: String, n: Int) = get(pullsPath(account, repo, "/$n"), PrDetailDto.serializer())
    suspend fun mergePull(account: String, repo: String, n: Int, method: MergeMethod) {
        post<MergeRequest, Unit>(pullsPath(account, repo, "/$n/merge"), MergeRequest(method), MergeRequest.serializer(), null)
    }
    suspend fun closePull(account: String, repo: String, n: Int) = postEmpty(pullsPath(account, repo, "/$n/close"))
    suspend fun commentPull(account: String, repo: String, n: Int, body: String) {
        post<CommentRequest, Unit>(pullsPath(account, repo, "/$n/comments"), CommentRequest(body), CommentRequest.serializer(), null)
    }
    suspend fun pullFailedLog(account: String, repo: String, n: Int) = get(pullsPath(account, repo, "/$n/failed-log"), ExecResult.serializer())
    suspend fun mcpInfo() = get("/mcp-info", McpInfoDto.serializer())
    suspend fun doctor() = get("/doctor", dev.ocder.shared.DoctorDto.serializer())

    suspend fun releases(account: String, repo: String) = get("/github/repos/$repo/releases?account=${enc(account)}", ListSerializer(ReleaseDto.serializer()))

    // pano
    suspend fun goals() = get("/goals", ListSerializer(GoalDto.serializer()))
    suspend fun createGoal(g: NewGoal) = post("/goals", g, NewGoal.serializer(), GoalDto.serializer())!!
    suspend fun plan(goalId: String) = postEmpty("/goals/$goalId/plan")
    suspend fun draft(goalId: String) = get("/goals/$goalId/plan", PlanDto.serializer())
    suspend fun approve(p: PlanDto) = post("/goals/${p.goalId}/approve", p, PlanDto.serializer(), GoalDto.serializer())!!
    suspend fun stopGoal(id: String) = postEmpty("/goals/$id/stop")
    suspend fun cancelGoal(id: String) = post<Unit, GoalDto>("/goals/$id/cancel", null, null, GoalDto.serializer())
    suspend fun resumeGoal(id: String) = post<Unit, GoalDto>("/goals/$id/resume", null, null, GoalDto.serializer())
    suspend fun addTask(goalId: String, d: TaskDraft) = post("/goals/$goalId/tasks", d, TaskDraft.serializer(), TaskDto.serializer())!!
    suspend fun tasks() = get("/tasks", ListSerializer(TaskDto.serializer()))
    suspend fun patchTask(id: String, p: TaskPatch) =
        call(req("/tasks/$id").patch(OcderJson.encodeToString(TaskPatch.serializer(), p).toRequestBody(json)).build(), TaskDto.serializer())!!
    suspend fun retryTask(id: String) = post<Unit, TaskDto>("/tasks/$id/retry", null, null, TaskDto.serializer())
    suspend fun cancelTask(id: String) = post<Unit, TaskDto>("/tasks/$id/cancel", null, null, TaskDto.serializer())

    // onaylar ve devir
    suspend fun approvals() = get("/approvals", ListSerializer(ApprovalDto.serializer()))
    suspend fun decide(id: String, allow: Boolean) { post<ApprovalDecision, Unit>("/approvals/$id", ApprovalDecision(allow), ApprovalDecision.serializer(), null) }
    suspend fun handoff(taskId: String) = get("/handoff/$taskId", HandoffDto.serializer())

    // Faz 2: anahtarlar, yönlendirme, bütçe, playbook'lar
    private suspend fun <B, T> patchJson(path: String, body: B, bser: KSerializer<B>, ser: KSerializer<T>): T =
        call(req(path).patch(OcderJson.encodeToString(bser, body).toRequestBody(json)).build(), ser)!!
    private suspend fun <B, T> putJson(path: String, body: B, bser: KSerializer<B>, ser: KSerializer<T>): T =
        call(req(path).put(OcderJson.encodeToString(bser, body).toRequestBody(json)).build(), ser)!!

    suspend fun keys() = get("/keys", ListSerializer(ApiKeyDto.serializer()))
    suspend fun addKey(k: NewApiKey) = post("/keys", k, NewApiKey.serializer(), ApiKeyDto.serializer())!!
    suspend fun updateKey(id: String, p: ApiKeyPatch) = patchJson("/keys/$id", p, ApiKeyPatch.serializer(), ApiKeyDto.serializer())
    suspend fun deleteKey(id: String) = delete("/keys/$id")

    suspend fun modelChain(id: String) = get("/agents/$id/model-chain", dev.ocder.shared.ModelChainDto.serializer())
    suspend fun agentModels(id: String) = get("/agents/$id/models", ListSerializer(String.serializer()))
    suspend fun keyModels(id: String) = get("/keys/$id/models", ListSerializer(String.serializer()))
    suspend fun rules() = get("/rules", ListSerializer(RuleDto.serializer()))
    suspend fun rulesMap() = get("/rules/map", RulesMapDto.serializer())
    suspend fun createRule(r: RuleInput) = post("/rules", r, RuleInput.serializer(), RuleDto.serializer())!!
    suspend fun updateRule(id: String, r: RuleInput) = putJson("/rules/$id", r, RuleInput.serializer(), RuleDto.serializer())
    suspend fun deleteRule(id: String) = delete("/rules/$id")
    suspend fun roles() = get("/roles", ListSerializer(RoleDto.serializer()))
    suspend fun createRole(r: NewRole) = post("/roles", r, NewRole.serializer(), RoleDto.serializer())!!
    suspend fun updateRole(id: String, p: RolePatch) = patchJson("/roles/$id", p, RolePatch.serializer(), RoleDto.serializer())
    suspend fun deleteRole(id: String) = delete("/roles/$id")

    suspend fun usage(days: Int = 14) = get("/usage?days=$days", BudgetStatusDto.serializer())
    suspend fun clearCache() = delete("/cache")

    suspend fun playbooks() = get("/playbooks", ListSerializer(PlaybookDto.serializer()))
    suspend fun createPlaybook(p: NewPlaybook) = post("/playbooks", p, NewPlaybook.serializer(), PlaybookDto.serializer())!!
    suspend fun updatePlaybook(id: String, p: NewPlaybook) = putJson("/playbooks/$id", p, NewPlaybook.serializer(), PlaybookDto.serializer())
    suspend fun deletePlaybook(id: String) = delete("/playbooks/$id")
    /** Yapay zekâya playbook yazdırır; birkaç dakika sürebilir, sonuç kaydedilmez. */
    suspend fun draftPlaybook(r: PlaybookDraftRequest) = post("/playbooks/draft", r, PlaybookDraftRequest.serializer(), PlaybookDraftDto.serializer())!!
    suspend fun runPlaybook(id: String) = post<Unit, RunDto>("/playbooks/$id/run", null, null, RunDto.serializer())!!
    suspend fun playbookRuns() = get("/runs", ListSerializer(RunDto.serializer()))
    suspend fun stopRun(id: String) = postEmpty("/runs/$id/stop")

    suspend fun develop() = get("/develop", dev.ocder.shared.DevelopDto.serializer())
    suspend fun putDevelop(d: dev.ocder.shared.DevelopDto) = putJson("/develop", d, dev.ocder.shared.DevelopDto.serializer(), dev.ocder.shared.DevelopDto.serializer())
    suspend fun runDevelop(d: dev.ocder.shared.DevelopDto) = post("/develop/run", d, dev.ocder.shared.DevelopDto.serializer(), RunDto.serializer())!!

    suspend fun autonomy() = get("/autonomy", AutonomyDto.serializer())
    suspend fun putAutonomy(a: AutonomyDto) = putJson("/autonomy", a, AutonomyDto.serializer(), AutonomyDto.serializer())

    suspend fun settings() = get("/settings", MapSerializer(String.serializer(), String.serializer()))
    suspend fun putSettings(s: Map<String, String>) {
        call<Unit>(req("/settings").put(OcderJson.encodeToString(MapSerializer(String.serializer(), String.serializer()), s).toRequestBody(json)).build(), null)
    }

    /** Canlı olay akışı (SSE). Kopunca akış kapanır; çağıran yeniden bağlanır. */
    fun events(since: Long?): Flow<EventDto> = callbackFlow {
        val r = req("/events" + (since?.let { "?since=$it" } ?: "")).header("Accept", "text/event-stream").build()
        val es = EventSources.createFactory(sseHttp).newEventSource(r, object : EventSourceListener() {
            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                runCatching { OcderJson.decodeFromString(EventDto.serializer(), data) }.getOrNull()?.let { trySend(it) }
            }
            override fun onClosed(eventSource: EventSource) { close() }
            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                close(t ?: DaemonException(response?.code ?: -1, "olay akışı koptu"))
            }
        })
        awaitClose { es.cancel() }
    }
}
