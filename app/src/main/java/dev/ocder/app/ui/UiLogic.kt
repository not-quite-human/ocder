package dev.ocder.app.ui

import dev.ocder.shared.AgentState
import dev.ocder.shared.FlowMemberDto
import dev.ocder.shared.FlowRole
import dev.ocder.shared.GoalState
import dev.ocder.shared.RepoDto
import dev.ocder.shared.TaskDto
import dev.ocder.shared.TaskState

/** Ekranlardan bağımsız, birim testli küçük kurallar (renk değil, anlam). */

/** Bir durumun görsel tonu; renge `Tone.color()` ile çevrilir. */
enum class Tone { NEUTRAL, ACTIVE, SUCCESS, WARNING, DANGER }

fun greeting(hour: Int): String = when (hour) {
    in 5..11 -> "Günaydın"
    in 12..17 -> "İyi günler"
    in 18..22 -> "İyi akşamlar"
    else -> "İyi geceler"
}

val taskLabels: Map<TaskState, String> = mapOf(
    TaskState.QUEUED to "sırada", TaskState.ASSIGNED to "atandı", TaskState.RUNNING to "çalışıyor", TaskState.DONE to "bitti",
    TaskState.BLOCKED to "takıldı", TaskState.QUESTION to "soru", TaskState.FAILED to "başarısız", TaskState.MERGING to "birleştiriliyor",
    TaskState.MERGED to "birleşti", TaskState.CANCELLED to "iptal", TaskState.PR_OPEN to "PR açık",
)

fun taskTone(s: TaskState): Tone = when (s) {
    TaskState.QUEUED, TaskState.CANCELLED -> Tone.NEUTRAL
    TaskState.ASSIGNED, TaskState.RUNNING, TaskState.MERGING, TaskState.PR_OPEN -> Tone.ACTIVE
    TaskState.DONE, TaskState.MERGED -> Tone.SUCCESS
    TaskState.BLOCKED, TaskState.QUESTION -> Tone.WARNING
    TaskState.FAILED -> Tone.DANGER
}

val goalLabels: Map<GoalState, String> = mapOf(
    GoalState.DRAFT to "taslak", GoalState.PLANNING to "planlanıyor", GoalState.AWAITING_APPROVAL to "onay bekliyor",
    GoalState.RUNNING to "çalışıyor", GoalState.DONE to "bitti", GoalState.STOPPED to "durduruldu", GoalState.FAILED to "başarısız",
)

fun goalTone(s: GoalState): Tone = when (s) {
    GoalState.DRAFT, GoalState.STOPPED -> Tone.NEUTRAL
    GoalState.PLANNING, GoalState.RUNNING -> Tone.ACTIVE
    GoalState.AWAITING_APPROVAL -> Tone.WARNING
    GoalState.DONE -> Tone.SUCCESS
    GoalState.FAILED -> Tone.DANGER
}

val flowRoleLabels: Map<FlowRole, String> = mapOf(
    FlowRole.COORDINATOR to "Koordinatör", FlowRole.MANAGER to "Yönetici", FlowRole.WORKER to "Görevli", FlowRole.REVIEWER to "İnceleyici",
)

/** Akışın tek satırlık özeti, rol sırasıyla: "Koordinatör: A · Yönetici: B · Görevli: C, D". Akış yoksa null. */
fun flowSummary(flow: List<FlowMemberDto>, name: (String) -> String): String? {
    if (flow.isEmpty()) return null
    return FlowRole.entries.mapNotNull { r ->
        flow.filter { it.role == r }.takeIf { it.isNotEmpty() }?.let { ms -> "${flowRoleLabels[r]}: ${ms.joinToString(", ") { name(it.agentId) }}" }
    }.joinToString(" · ")
}

fun agentLabel(s: AgentState): String = when (s) {
    AgentState.IDLE -> "hazır"
    AgentState.BUSY -> "çalışıyor"
    AgentState.STARTING -> "açılıyor"
    AgentState.ERROR -> "hata"
    AgentState.STOPPED -> "kapalı"
}

fun agentTone(s: AgentState): Tone = when (s) {
    AgentState.IDLE -> Tone.SUCCESS
    AgentState.BUSY, AgentState.STARTING -> Tone.ACTIVE
    AgentState.ERROR -> Tone.DANGER
    AgentState.STOPPED -> Tone.NEUTRAL
}

private val ACTIVE = setOf(TaskState.QUEUED, TaskState.ASSIGNED, TaskState.RUNNING, TaskState.MERGING, TaskState.PR_OPEN)
private val ATTENTION = setOf(TaskState.QUESTION, TaskState.BLOCKED, TaskState.FAILED)

fun activeTasks(tasks: List<TaskDto>) = tasks.count { it.state in ACTIVE }

/** Kullanıcıdan yanıt ya da karar bekleyen görevler, en yenisi önce. */
fun needsAttention(tasks: List<TaskDto>) = tasks.filter { it.state in ATTENTION }.sortedByDescending { it.updatedAt }

/** Hedefin ilerlemesi: biten/birleşen görevlerin oranı (görev yoksa 0). */
fun goalProgress(tasks: List<TaskDto>): Float {
    val counted = tasks.filter { it.state != TaskState.CANCELLED }
    if (counted.isEmpty()) return 0f
    return counted.count { it.state == TaskState.DONE || it.state == TaskState.MERGED }.toFloat() / counted.size
}

/** Depo araması: ad, açıklama ve hesap adında, büyük/küçük harf duyarsız; hesap seçiliyse yalnızca o hesap. */
fun filterRepos(repos: List<RepoDto>, query: String, accountId: String? = null): List<RepoDto> {
    val q = query.trim()
    return repos.filter { r ->
        (accountId == null || r.accountId == accountId) &&
            (q.isEmpty() || r.fullName.contains(q, true) || r.description?.contains(q, true) == true || r.accountLogin.contains(q, true))
    }
}

data class GuideStep(val title: String, val hint: String, val done: Boolean)

/** Ana sayfadaki "Başlarken" listesi: durumdan kendiliğinden işaretlenir. */
fun gettingStarted(st: UiState): List<GuideStep> = listOf(
    GuideStep("Bir hesap ekle", "OpenCode, Claude Code ya da bir API hesabı", st.agents.isNotEmpty()),
    GuideStep("Hesabı başlat", "Hesap sekmesinde Başlat'a dokun", st.agents.any { it.state == AgentState.IDLE || it.state == AgentState.BUSY }),
    GuideStep("Çalışma alanı ekle", "Depolar sekmesinden bir klasör ya da GitHub deposu", st.workspaces.isNotEmpty()),
    GuideStep("İlk hedefini ver", "Pano'da ne yapılacağını yaz, planı onayla", st.goals.isNotEmpty()),
)

/** Kurulum sihirbazında kaç adım bitti (0-4). */
fun setupDone(conn: Conn): Int = when (conn) {
    Conn.NO_TERMUX -> 0
    Conn.NO_PERMISSION -> 1
    Conn.NOT_PAIRED -> 2
    Conn.OFFLINE -> 3
    Conn.ONLINE -> 4
}

fun relativeTime(nowMs: Long, thenMs: Long): String {
    if (thenMs <= 0) return ""
    val s = ((nowMs - thenMs) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "az önce"
        s < 3600 -> "${s / 60} dk önce"
        s < 86_400 -> "${s / 3600} sa önce"
        else -> "${s / 86_400} gün önce"
    }
}

/** Terminalde tek dokunuşla çalıştırılabilecek güvenli, salt okunur komutlar. */
val quickCommands = listOf("git status", "git log --oneline -10", "git diff --stat", "ls -la", "git branch -a")

/** Sohbette hazır istemler: kullanıcı dokununca kutuya yazılır, gönderme yine kullanıcının. */
val quickPrompts = listOf(
    "Bu projeyi kısaca özetle.",
    "Testleri çalıştır, kırılanları düzelt.",
    "Son değişiklikleri açıkla ve riskleri listele.",
    "README'yi güncel hale getir.",
)

/** Daemon ile panel sürümü arasındaki ilişki. */
enum class DaemonVersion { SAME, OLDER, NEWER, UNKNOWN }

/**
 * Çalışan daemon sürümünü panelinkiyle karşılaştırır ("1.1.16" < "1.1.30"). Geliştirme derlemeleri ("-dev") ve
 * çözülemeyen sürümler UNKNOWN döner: o durumda hiçbir şey otomatik yapılmaz.
 */
fun compareDaemon(app: String, daemon: String?): DaemonVersion {
    fun parse(v: String?): List<Int>? =
        v?.trim()?.takeIf { it.isNotEmpty() && !it.endsWith("-dev") }?.split('.')?.map { it.toIntOrNull() ?: return null }
    val a = parse(app) ?: return DaemonVersion.UNKNOWN
    val d = parse(daemon) ?: return DaemonVersion.UNKNOWN
    for (i in 0 until maxOf(a.size, d.size)) {
        val c = d.getOrElse(i) { 0 }.compareTo(a.getOrElse(i) { 0 })
        if (c != 0) return if (c < 0) DaemonVersion.OLDER else DaemonVersion.NEWER
    }
    return DaemonVersion.SAME
}
