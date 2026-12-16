package dev.ocder.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Panel ile daemon arasındaki tüm HTTP/SSE gövdeleri bu modelleri kullanır. */
val OcderJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

const val DAEMON_PORT = 7420
const val API_VERSION = 1

@Serializable enum class AgentKind { OPENCODE, GEMINI, OPENAI, ANTHROPIC, CLAUDE_CODE }
@Serializable enum class AgentState { STOPPED, STARTING, IDLE, BUSY, ERROR }

@Serializable
data class AgentDto(
    val id: String,
    val name: String,
    val kind: AgentKind = AgentKind.OPENCODE,
    val model: String = "",
    val workspaceId: String? = null,
    val state: AgentState = AgentState.STOPPED,
    val lastError: String? = null,
    /** API sağlayıcılı ajanlarda (Gemini/OpenAI/Anthropic) bağlı anahtarlar, sırayla denenir. */
    val keyIds: List<String> = emptyList(),
    /** 2.12 Maliyet hesabı için model fiyatı (USD / 1M token). OpenCode maliyeti kendisi bildirir. */
    val inputPricePerM: Double = 0.0,
    val outputPricePerM: Double = 0.0,
    /** 2.12 Günlük sınırlar; 0 = sınırsız. */
    val dailyTokenLimit: Long = 0,
    val dailyCostLimit: Double = 0.0,
)

@Serializable
data class NewAgent(
    val name: String,
    val model: String = "",
    val workspaceId: String? = null,
    val kind: AgentKind = AgentKind.OPENCODE,
    val keyIds: List<String> = emptyList(),
    val inputPricePerM: Double = 0.0,
    val outputPricePerM: Double = 0.0,
    val dailyTokenLimit: Long = 0,
    val dailyCostLimit: Double = 0.0,
)

@Serializable
data class AgentPatch(
    val name: String? = null,
    val model: String? = null,
    val workspaceId: String? = null,
    val keyIds: List<String>? = null,
    val inputPricePerM: Double? = null,
    val outputPricePerM: Double? = null,
    val dailyTokenLimit: Long? = null,
    val dailyCostLimit: Double? = null,
)

/** 2.5 Sağlayıcı API anahtarı: değer daemon'da şifreli durur, panele yalnızca ipucu (son 4 hane) gelir. */
@Serializable
data class ApiKeyDto(
    val id: String,
    val provider: AgentKind,
    val label: String,
    val hint: String,
    /** Dakikada istek ve token sınırı (token bucket). */
    val requestsPerMin: Int = 60,
    val tokensPerMin: Int = 1_000_000,
    val createdAt: Long = 0,
    /** 2.12 Günlük sınırlar; 0 = sınırsız. */
    val dailyTokenLimit: Long = 0,
    val dailyCostLimit: Double = 0.0,
)

@Serializable
data class NewApiKey(
    val provider: AgentKind,
    val label: String,
    /** Anahtarın kendisi: yalnızca bir kez gönderilir, hiçbir uç nokta geri döndürmez. */
    val value: String,
    val requestsPerMin: Int = 60,
    val tokensPerMin: Int = 1_000_000,
    val dailyTokenLimit: Long = 0,
    val dailyCostLimit: Double = 0.0,
)

@Serializable
data class ApiKeyPatch(
    val label: String? = null,
    val requestsPerMin: Int? = null,
    val tokensPerMin: Int? = null,
    val dailyTokenLimit: Long? = null,
    val dailyCostLimit: Double? = null,
)

@Serializable enum class UsageScope { AGENT, KEY }

/** 2.12 Günlük kullanım satırı (telefonun saat diliminde gün). */
@Serializable
data class UsageDto(
    val id: String,
    val day: String,
    val scope: UsageScope,
    val ref: String,
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val cost: Double = 0.0,
    val requests: Long = 0,
) {
    val tokens get() = inputTokens + outputTokens
}

@Serializable
data class BudgetStatusDto(
    val day: String,
    val usage: List<UsageDto>,
    /** Bütçesi dolmuş ajan ve anahtar kimlikleri. */
    val exhausted: List<String>,
)

@Serializable enum class WorkspaceType { LOCAL, GITHUB }

@Serializable
data class WorkspaceDto(
    val id: String,
    val name: String,
    val type: WorkspaceType,
    val path: String,
    val repo: String? = null,
    val branch: String = "main",
    val githubAccountId: String? = null,
    val testCommand: String? = null,
)

@Serializable
data class NewWorkspace(
    val name: String,
    val type: WorkspaceType,
    /** LOCAL için klasör yolu; GITHUB için boş bırakılır, daemon klonlar. */
    val path: String = "",
    val repo: String? = null,
    val branch: String = "main",
    val githubAccountId: String? = null,
    val testCommand: String? = null,
    /** LOCAL klasör git deposu değilse `git init` yapılsın mı. */
    val initGit: Boolean = false,
)

@Serializable enum class GithubState { PENDING, ACTIVE, ERROR }

@Serializable
data class GithubAccountDto(
    val id: String,
    val login: String? = null,
    val state: GithubState = GithubState.PENDING,
    /** Cihaz akışı sürerken kullanıcıya gösterilecek kod ve adres. */
    val deviceCode: String? = null,
    val verificationUrl: String? = null,
    val error: String? = null,
)

@Serializable
data class RepoDto(
    val fullName: String,
    val private: Boolean,
    val defaultBranch: String,
    val updatedAt: String,
    val accountId: String,
    val accountLogin: String,
    val description: String? = null,
)

@Serializable
data class NewRepo(val accountId: String, val name: String, val private: Boolean = true, val description: String? = null)

@Serializable
data class CloneRequest(val accountId: String, val fullName: String, val workspaceName: String? = null)

@Serializable
data class WorkflowRunDto(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String? = null,
    val branch: String? = null,
    val createdAt: String,
    val url: String,
)

@Serializable
data class ReleaseDto(
    val tag: String,
    val name: String? = null,
    val publishedAt: String? = null,
    val assets: List<ReleaseAssetDto> = emptyList(),
)

@Serializable
data class ReleaseAssetDto(val name: String, val size: Long, val downloadUrl: String)

@Serializable enum class GoalState { DRAFT, PLANNING, AWAITING_APPROVAL, RUNNING, DONE, STOPPED, FAILED }

@Serializable
data class GoalDto(
    val id: String,
    val title: String,
    val text: String,
    val workspaceId: String,
    val leadAgentId: String,
    val memberIds: List<String>,
    val state: GoalState,
    val note: String? = null,
)

@Serializable
data class NewGoal(
    val title: String,
    val text: String,
    val workspaceId: String,
    val leadAgentId: String,
    val memberIds: List<String>,
)

@Serializable
enum class TaskState { QUEUED, ASSIGNED, RUNNING, DONE, BLOCKED, QUESTION, FAILED, MERGING, MERGED, CANCELLED }

@Serializable
data class TaskDto(
    val id: String,
    val goalId: String,
    val title: String,
    val body: String,
    val type: String = "code",
    val deps: List<String> = emptyList(),
    val files: List<String> = emptyList(),
    val state: TaskState = TaskState.QUEUED,
    val agentId: String? = null,
    val branch: String? = null,
    val attempts: Int = 0,
    val lastStatus: String? = null,
    val updatedAt: Long = 0,
    /** 2.6 Yönlendirme rolü; boşsa türünden çıkarılır (code → routine, test → test_fix, …). */
    val role: String? = null,
    /** 2.8 Tek seferlik geçersiz kılma: tablo yerine bu ajan kullanılır. */
    val preferAgentId: String? = null,
)

/** Planlayıcının ürettiği ve kullanıcının onayladığı görev taslağı. */
@Serializable
data class TaskDraft(
    val id: String,
    val title: String,
    val body: String,
    val type: String = "code",
    val deps: List<String> = emptyList(),
    val files: List<String> = emptyList(),
    val role: String? = null,
    val preferAgentId: String? = null,
)

@Serializable
data class PlanDto(val goalId: String, val tasks: List<TaskDraft>)

@Serializable
data class TaskPatch(val title: String? = null, val body: String? = null, val answer: String? = null)

@Serializable
data class ApprovalDto(
    val id: String,
    val agentId: String,
    val taskId: String? = null,
    val kind: String,
    val detail: String,
    val createdAt: Long,
)

@Serializable
data class ApprovalDecision(val allow: Boolean)

@Serializable
data class ChatRequest(val text: String, val newSession: Boolean = false)

@Serializable
data class ExecRequest(val command: String)

@Serializable
data class ExecResult(val exitCode: Int, val output: String)

@Serializable
data class EventDto(val seq: Long, val ts: Long, val type: String, val payload: JsonObject)

@Serializable
data class HandoffDto(val title: String, val body: String)

@Serializable
data class HealthDto(
    val version: String,
    val apiVersion: Int = API_VERSION,
    val opencodeVersion: String? = null,
    val agents: Int = 0,
    val busy: Int = 0,
)

@Serializable
data class ErrorDto(val error: String)

/**
 * 2.6-2.7 Yönlendirme tablosu satırı: bir rol ve sıralı ajan listesi. Görev bu role düşünce
 * listedeki ilk müsait ajan (boşta, sınırda değil, bütçesi var) kullanılır.
 */
@Serializable
data class RoleDto(
    val id: String,
    val name: String,
    val agentIds: List<String> = emptyList(),
    val builtIn: Boolean = false,
)

@Serializable
data class RolePatch(val name: String? = null, val agentIds: List<String>? = null)

@Serializable
data class NewRole(val id: String, val name: String, val agentIds: List<String> = emptyList())
