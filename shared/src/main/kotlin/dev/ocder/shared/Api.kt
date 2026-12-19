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
    /** 3.4 Claude Code ajanlarının son çıktısı (en fazla 2000 karakter). */
    val lastOutput: String? = null,
    /** OpenCode: ana model kotaya ya da hız sınırına takılınca sırayla denenen yedek modeller (`sağlayıcı/model`). */
    val fallbackModels: List<String> = emptyList(),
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
    val fallbackModels: List<String>? = null,
)

/** Model sırası ve şu an kotaya takılıp dinlenen modeller (kalan süre, ms). */
@Serializable
data class ModelChainDto(val models: List<String>, val limited: Map<String, Long> = emptyMap())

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
    /** 3.6 GITHUB çalışma alanında görevler yerel birleştirme yerine PR olarak açılır. */
    val pullRequests: Boolean = true,
    /** 3.8 Daemon'un kendisi birleştirirken (auto-merge kapalıysa) kullanacağı yöntem. */
    val mergeMethod: MergeMethod = MergeMethod.SQUASH,
)

/** 3.8 PR birleştirme yöntemi. */
@Serializable enum class MergeMethod { SQUASH, MERGE, REBASE }

@Serializable
data class WorkspacePatch(
    val testCommand: String? = null,
    val pullRequests: Boolean? = null,
    val mergeMethod: MergeMethod? = null,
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
    val pullRequests: Boolean = true,
    val mergeMethod: MergeMethod = MergeMethod.SQUASH,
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

@Serializable enum class GoalState { DRAFT, PLANNING, AWAITING_APPROVAL, RUNNING, DONE, STOPPED, FAILED, CANCELLED }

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
    /** Akış: koordinatörün (lider ajan) belirlediği roller. Boşsa eski düzen (lider + üyeler). */
    val flow: List<FlowMemberDto> = emptyList(),
)

/**
 * Akıştaki roller. Akışı kullanıcının seçtiği koordinatör yapay zekâ kurar; kimin hangi rolde
 * çalışacağına uygulama değil koordinatör karar verir.
 */
@Serializable enum class FlowRole {
    /** Akışı kurar ve hedefi görevlere böler (kullanıcının seçtiği ajan). */
    COORDINATOR,
    /** Görevlilerin sorularını yanıtlar, tekrar tekrar başarısız olan görevi devralır. */
    MANAGER,
    /** Görevleri yapar. */
    WORKER,
    /** İnceleme ve test görevlerini yapar. */
    REVIEWER,
}

@Serializable
data class FlowMemberDto(
    val agentId: String,
    val role: FlowRole,
    /** Koordinatörün bu ajana yazdığı kısa kişilik/sorumluluk tanımı; görev isteminin başına eklenir. */
    val persona: String = "",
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
enum class TaskState { QUEUED, ASSIGNED, RUNNING, DONE, BLOCKED, QUESTION, FAILED, MERGING, MERGED, CANCELLED,
    /** 3.6-3.8 Görevin PR'ı açık; daemon kontrolleri izliyor ve yeşil olunca birleşmesini bekliyor. */
    PR_OPEN,
}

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
    /** Ajanın son yanıtı (en fazla 8000 karakter); playbook değişkenleri için. */
    val result: String? = null,
    /** 3.5 Baş yöneticiye danışılan soru sayısı (görev başına en fazla 2). */
    val escalations: Int = 0,
    /** 3.5 Tekrarlanan başarısızlıktan sonra baş yöneticiye devredildi mi. */
    val handedOff: Boolean = false,
    /** 3.6 Görevin PR'ı (GITHUB çalışma alanlarında). */
    val prNumber: Int? = null,
    val prUrl: String? = null,
    /** 3.7 Son görülen kontrol durumu ve bir sonraki sorgu zamanı (aralık her sorguda artar). */
    val checks: CheckState? = null,
    val nextPollAt: Long = 0,
    val pollStep: Int = 0,
    /** 3.8 PR'da auto-merge (ya da merge queue) açık mı; değilse daemon kendisi birleştirir. */
    val autoMerge: Boolean = false,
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
data class PlanDto(val goalId: String, val tasks: List<TaskDraft>, val flow: List<FlowMemberDto> = emptyList())

@Serializable
data class TaskPatch(val title: String? = null, val body: String? = null, val answer: String? = null)

/**
 * Otonom mod: açıkken kullanıcıya izin, plan onayı ya da soru gitmez. Ajanlar yalnızca [workspaceIds]
 * çalışma alanlarında çalışır; başka her yerde her işlem reddedilir.
 */
@Serializable
data class AutonomyDto(val enabled: Boolean = false, val workspaceIds: List<String> = emptyList())

/** "Geliştir" akışında emeğin gidebileceği alanlar. */
@Serializable
enum class DevFocus(val label: String) {
    ANIMATION("Animasyon"),
    THEME("Tema"),
    LOGO("Logo"),
    VISUALS("Görseller"),
    TESTS("Testler"),
    DEBUGGING("Hata ayıklama"),
    PERFORMANCE("Performans"),
    FEATURES("Yeni özellik"),
    DOCS("Belgeler"),
}

/** Tek çalıştırmada harcanacak emek: görev sayısı ve derinlik. */
@Serializable
enum class DevLevel(val label: String, val maxTasks: Int) {
    LOW("Low", 1),
    MID("Mid", 2),
    HIGH("High", 3),
    XHIGH("XHigh", 5),
    MAX("Max", 8),
    INSANE("Insane", 12),
    EXTREME("Extreme", 20),
}

/** Geliştirmenin kendiliğinden ne sıklıkla çalışacağı. */
@Serializable
enum class DevSchedule(val label: String) {
    MANUAL("Yalnızca ben deyince"),
    DAILY("Her gece"),
    TWICE_DAILY("Günde iki kez"),
    EVERY_6H("6 saatte bir"),
    HOURLY("Saatte bir"),
}

/** Gücün üst sınırı: 5x o alana bütün emek gider, 0 kapalı demektir. */
const val DEV_MAX_POWER = 5

/**
 * Tek ekranlı "Geliştir" ayarı: hangi hesap hangi depoyu, hangi alanlara ne güçte (0-5), hangi seviyede ve ne sıklıkla
 * geliştirsin. Daemon bunu yönetilen bir playbook'a çevirir; kullanıcı ayrıntıyı görmek zorunda değildir.
 */
@Serializable
data class DevelopDto(
    val enabled: Boolean = false,
    val agentId: String? = null,
    val workspaceId: String? = null,
    val focus: Map<DevFocus, Int> = emptyMap(),
    val level: DevLevel = DevLevel.MID,
    val schedule: DevSchedule = DevSchedule.DAILY,
    /** DAILY ve TWICE_DAILY için başlangıç saati (0-23). */
    val hour: Int = 3,
    /** Daemon'un yönettiği playbook (yalnızca okunur). */
    val playbookId: String? = null,
)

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

/**
 * Claude Code'un `--model` için kabul ettiği takma adlar (code.claude.com/docs/en/model-config). Tam model adı da yazılabilir.
 * Boş model hesabın varsayılanıdır.
 */
val CLAUDE_CODE_MODELS: List<String> = listOf("opus", "sonnet", "haiku", "fable", "best", "opusplan", "opus[1m]", "sonnet[1m]", "default")

@Serializable
data class ChatRequest(val text: String, val newSession: Boolean = false)

/**
 * Kullanıcının bütün yapay zekâlara ve projelere geçerli ortak kuralı. Her yapay zekâ hepsini okumasın diye kurallar
 * haritalanır: `always` olanlar her işe eklenir, diğerleri işin metninde `keywords`'ten biri geçerse eklenir; geri
 * kalanlar yalnızca haritada bir satır olarak (başlık ve `whenToUse`) görünür.
 */
@Serializable
data class RuleDto(
    val id: String,
    val title: String,
    val body: String,
    val whenToUse: String = "",
    val keywords: List<String> = emptyList(),
    val always: Boolean = false,
    val updatedAt: Long = 0,
)

@Serializable
data class RuleInput(
    val title: String,
    val body: String,
    val whenToUse: String = "",
    val keywords: List<String> = emptyList(),
    val always: Boolean = false,
)

/** Yapay zekâya giden kural metninin önizlemesi ve kural dosyalarının klasörü. */
@Serializable
data class RulesMapDto(val map: String, val dir: String)

/** Sohbet kaydındaki satırın türü: senin mesajın, hesabın yanıtı, araç adımı, ona verilen iş (pano, plan, yönetici) ya da durum notu. */
@Serializable enum class ChatKind { USER, AGENT, TOOL, TASK, SYSTEM }

/**
 * Hesabın sohbet kaydındaki bir satır. Doğrudan sohbet, panodan gelen işler ve araç adımları aynı kayda yazılır;
 * böylece her hesabın ne yaptığı tek ekranda görünür. `title` işin başlığıdır (ör. görev adı, "Plan: …").
 */
@Serializable
data class ChatEntryDto(
    val seq: Long,
    val agentId: String,
    val ts: Long,
    val kind: ChatKind,
    val text: String,
    val title: String? = null,
    val taskId: String? = null,
    val error: Boolean = false,
)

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

// ============================================================================ PR'lar (3.6-3.10)

/** Bir PR'ın kontrollerinin birleşik durumu. NONE: hiç kontrol yok. */
@Serializable enum class CheckState { PENDING, SUCCESS, FAILURE, NONE }

@Serializable enum class PrState { OPEN, CLOSED, MERGED }

/** GitHub'ın `mergeable` bilgisi; UNKNOWN: henüz hesaplanmadı. */
@Serializable enum class Mergeable { MERGEABLE, CONFLICTING, UNKNOWN }

@Serializable
data class PullRequestDto(
    val number: Int,
    val title: String,
    val state: PrState,
    val url: String,
    val headRef: String,
    val baseRef: String,
    val author: String = "",
    val draft: Boolean = false,
    val updatedAt: String = "",
    val checks: CheckState = CheckState.NONE,
    val mergeable: Mergeable = Mergeable.UNKNOWN,
    val autoMerge: Boolean = false,
    val additions: Int = 0,
    val deletions: Int = 0,
    val changedFiles: Int = 0,
    /** Ocder görevinin PR'ıysa görev kimliği (dal `ocder/<id>`). */
    val taskId: String? = null,
)

@Serializable
data class CheckDto(val name: String, val state: CheckState, val url: String? = null)

@Serializable
data class PrFileDto(val path: String, val status: String, val additions: Int, val deletions: Int)

@Serializable
data class PrCommentDto(val author: String, val body: String, val createdAt: String, val path: String? = null, val kind: String = "comment")

@Serializable
data class PrDetailDto(
    val pr: PullRequestDto,
    val body: String = "",
    val checks: List<CheckDto> = emptyList(),
    val files: List<PrFileDto> = emptyList(),
    val comments: List<PrCommentDto> = emptyList(),
)

@Serializable
data class MergeRequest(val method: MergeMethod = MergeMethod.SQUASH)

@Serializable
data class CommentRequest(val body: String)

/** Sistem kontrolü (`doctor`): Termux'taki araçların varlığı ve sürümleri. */
@Serializable
data class DoctorCheckDto(
    val name: String,
    val ok: Boolean,
    /** Zorunlu araç eksikse kurulum tamamlanmamıştır; isteğe bağlılar sadece uyarıdır. */
    val required: Boolean,
    val detail: String,
    /** Eksikse ne yapılmalı (kısa, Türkçe). */
    val hint: String? = null,
)

@Serializable
data class DoctorDto(val checks: List<DoctorCheckDto>) {
    val ok get() = checks.none { it.required && !it.ok }
}

/** 3.1 Claude Code'u daemon'un MCP sunucusuna bağlamak için. */
@Serializable
data class McpInfoDto(
    val url: String,
    val token: String,
    /** Termux'ta çalıştırılacak `claude mcp add …` komutu. */
    val addCommand: String,
    val managerAgentId: String? = null,
)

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

// ============================================================================ Playbook'lar (2.14-2.20)

/** Adımın hedefi: belirli ajan, yönlendirme rolü, "hedefe dönüştür" (görevlere bölünür) ya da bildirim. */
@Serializable enum class TargetKind { AGENT, ROLE, GOAL, NOTIFY }

/** Playbook'u başlatan tetikleyiciler; elle başlatma her zaman mümkün. */
@Serializable enum class TriggerKind { CRON, AT, AFTER_PLAYBOOK, AFTER_GOAL, AFTER_TASK }

@Serializable
data class TriggerDto(
    val kind: TriggerKind,
    /** CRON: 5 alanlı ifade, telefonun saat diliminde. */
    val cron: String? = null,
    /** AT: tek seferlik yerel saat, ör. `2026-12-17T02:00`. */
    val at: String? = null,
    /** AFTER_*: izlenen playbook, hedef ya da görev. */
    val refId: String? = null,
    /** AFTER_*: yalnızca bu sonuçta (DONE / FAILED); boşsa her bitişte. */
    val onStatus: String? = null,
)

/** 2.16 Önceki adımın sonucuna bağlı koşul; alanların hepsi sağlanmalı. Sağlanmazsa adım atlanır. */
@Serializable
data class StepConditionDto(
    val status: String? = null,
    val contains: String? = null,
    val notContains: String? = null,
    val testsPassed: Boolean? = null,
)

@Serializable enum class OnErrorKind { STOP, SKIP, RETRY }

@Serializable
data class PlaybookStepDto(
    val prompt: String,
    val target: TargetKind,
    val title: String? = null,
    val agentId: String? = null,
    val role: String? = null,
    /** Boşsa playbook'un çalışma alanı. */
    val workspaceId: String? = null,
    val condition: StepConditionDto? = null,
    val onError: OnErrorKind = OnErrorKind.STOP,
    /** RETRY için tekrar sayısı (1-10). */
    val retries: Int = 0,
    /** GOAL hedefinde plan kullanıcı onayı beklemeden onaylansın mı. */
    val autoApprove: Boolean = false,
)

@Serializable
data class PlaybookDto(
    val id: String,
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
    val workspaceId: String? = null,
    val steps: List<PlaybookStepDto> = emptyList(),
    val triggers: List<TriggerDto> = emptyList(),
    /** Telefon uykudayken kaçan zamanlı tetik uyanınca bir kez çalışsın mı. */
    val catchUp: Boolean = true,
    val createdAt: Long = 0,
)

@Serializable
data class NewPlaybook(
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
    val workspaceId: String? = null,
    val steps: List<PlaybookStepDto> = emptyList(),
    val triggers: List<TriggerDto> = emptyList(),
    val catchUp: Boolean = true,
)

/** Depo için "Ortamı geliştir" playbook'u; [agentId] boşsa daemon koordinatörü kendisi seçer. */
@Serializable
data class SelfImproveRequest(val workspaceId: String, val agentId: String? = null)

/** Yapay zekâya playbook yazdırma isteği: ne istendiği, yazacak hesap ve (düzenleme için) var olan playbook. */
@Serializable
data class PlaybookDraftRequest(
    val description: String,
    val agentId: String,
    val workspaceId: String? = null,
    val playbookId: String? = null,
)

/** Yapay zekânın yazdığı, doğrulanmış ama kaydedilmemiş playbook; kullanıcı bakıp kaydeder. */
@Serializable
data class PlaybookDraftDto(val playbook: NewPlaybook, val note: String? = null)

@Serializable enum class RunState { RUNNING, DONE, FAILED, STOPPED }
@Serializable enum class StepRunState { PENDING, RUNNING, WAITING, DONE, FAILED, SKIPPED }

@Serializable
data class StepRunDto(
    val index: Int,
    val state: StepRunState = StepRunState.PENDING,
    val attempts: Int = 0,
    val taskId: String? = null,
    val goalId: String? = null,
    val text: String = "",
    val branch: String? = null,
    val testsPassed: Boolean? = null,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
)

@Serializable
data class RunDto(
    val id: String,
    val playbookId: String,
    val playbookName: String,
    /** Neyle başladı: "elle", "cron 0 2 * * *", "playbook xyz bitti" … */
    val trigger: String,
    val startedAt: Long,
    val state: RunState = RunState.RUNNING,
    val steps: List<StepRunDto> = emptyList(),
    val finishedAt: Long? = null,
    val note: String? = null,
)
