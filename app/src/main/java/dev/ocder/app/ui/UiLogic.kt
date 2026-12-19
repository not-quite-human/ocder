package dev.ocder.app.ui

import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentState
import dev.ocder.shared.AutonomyDto
import dev.ocder.shared.ChatEntryDto
import dev.ocder.shared.ChatKind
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
    GoalState.CANCELLED to "iptal edildi",
)

fun goalTone(s: GoalState): Tone = when (s) {
    GoalState.DRAFT, GoalState.STOPPED, GoalState.CANCELLED -> Tone.NEUTRAL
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

// --- Sohbet ekranı ---

/** Sohbet kaydı sayfa boyu. */
const val CHAT_PAGE = 150

/** Yeni gelen satırları kayda katar: aynı `seq` bir kez, eskiden yeniye sıralı; bellekte en çok [max] satır. */
fun mergeChat(cur: List<ChatEntryDto>, add: List<ChatEntryDto>, max: Int = 1_000): List<ChatEntryDto> =
    (cur + add).associateBy { it.seq }.values.sortedBy { it.seq }.takeLast(max)

/** Hesabın o an ne yaptığını anlatan kısa satır (ör. "bash çalışıyor"). */
fun activityLabel(tool: String?, status: String?): String {
    val t = tool?.takeIf { it.isNotBlank() } ?: "araç"
    return when (status) {
        "pending" -> "$t hazırlanıyor"
        "running" -> "$t çalışıyor"
        "completed" -> "$t bitti"
        "error" -> "$t hata verdi"
        else -> t
    }
}

/** Sohbet ekranındaki süzgeç: hepsi, yalnızca senin sohbetin ya da yalnızca panonun verdiği işler. */
enum class ChatFilter(val label: String) { ALL("Tümü"), CHAT("Sohbet"), WORK("Pano işleri") }

/** Panonun (plan, görev, yönetici) verdiği işe ait satır mı. Doğrudan sohbette `taskId` ve başlık yoktur ("Yeni oturum" dışında). */
fun isWork(e: ChatEntryDto): Boolean = e.kind == ChatKind.TASK || e.taskId != null || (e.kind == ChatKind.AGENT && e.title != null)

fun ChatFilter.accepts(e: ChatEntryDto): Boolean = when (this) {
    ChatFilter.ALL -> true
    ChatFilter.CHAT -> !isWork(e)
    ChatFilter.WORK -> isWork(e)
}

/** Ekrandaki bir sohbet öğesi: tek satır ya da art arda gelen araç adımlarının tek grubu. */
sealed interface ChatItem {
    val key: Long
    data class One(val e: ChatEntryDto) : ChatItem { override val key get() = e.seq }
    data class Tools(val steps: List<ChatEntryDto>) : ChatItem { override val key get() = steps.first().seq }
}

/** Art arda gelen araç adımlarını gruplar; böylece uzun işler sohbeti boğmaz. */
fun groupChat(entries: List<ChatEntryDto>): List<ChatItem> {
    val out = mutableListOf<ChatItem>()
    val tools = mutableListOf<ChatEntryDto>()
    fun flush() { if (tools.isNotEmpty()) { out += ChatItem.Tools(tools.toList()); tools.clear() } }
    entries.forEach { e -> if (e.kind == ChatKind.TOOL) tools += e else { flush(); out += ChatItem.One(e) } }
    flush()
    return out
}

/** Araç grubunun özeti: "4 adım · bash, edit, read". Aynı araç bir kez yazılır. */
fun toolSummary(steps: List<ChatEntryDto>): String {
    val names = steps.map { it.text }.distinct()
    val shown = names.take(4).joinToString(", ") + if (names.size > 4) " +${names.size - 4}" else ""
    val errors = steps.count { it.error }
    return "${steps.size} adım · $shown" + if (errors > 0) " · $errors hata" else ""
}

/** Yanıt metninin blokları: düz paragraf, başlık, madde, alıntı ya da kod bloğu. */
sealed interface MdBlock {
    data class Para(val text: String) : MdBlock
    data class Heading(val text: String) : MdBlock
    data class Bullet(val text: String, val mark: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Code(val code: String, val lang: String) : MdBlock
}

private val bulletRe = Regex("^\\s*([-*•]|\\d+[.)])\\s+(.*)$")

/** Yapay zekâ yanıtlarındaki sade Markdown'ı bloklara ayırır. Kapanmayan kod bloğu metnin sonuna kadar sürer. */
fun parseMarkdown(text: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val para = mutableListOf<String>()
    fun flush() { if (para.isNotEmpty()) { out += MdBlock.Para(para.joinToString("\n")); para.clear() } }
    val lines = text.replace("\r\n", "\n").lines()
    var i = 0
    while (i < lines.size) {
        val l = lines[i]
        val t = l.trimStart()
        when {
            t.startsWith("```") -> {
                flush()
                val lang = t.removePrefix("```").trim()
                val code = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) { code += lines[i]; i++ }
                out += MdBlock.Code(code.joinToString("\n"), lang)
            }
            t.startsWith("#") && t.trimStart('#').startsWith(" ") -> { flush(); out += MdBlock.Heading(t.trimStart('#').trim()) }
            t.startsWith(">") -> { flush(); out += MdBlock.Quote(t.removePrefix(">").trim()) }
            bulletRe.matches(l) -> {
                flush()
                val m = bulletRe.find(l)!!
                val mark = m.groupValues[1].let { if (it.first().isDigit()) it else "•" }
                out += MdBlock.Bullet(m.groupValues[2], mark)
            }
            t.isBlank() -> flush()
            else -> para += l
        }
        i++
    }
    flush()
    return out
}

/** Satır içi parça: düz, kalın ya da `kod`. */
data class Span(val text: String, val bold: Boolean = false, val code: Boolean = false)

private val inlineRe = Regex("`([^`\n]+)`|\\*\\*([^*\n]+)\\*\\*")

fun inlineSpans(text: String): List<Span> {
    val out = mutableListOf<Span>()
    var at = 0
    inlineRe.findAll(text).forEach { m ->
        if (m.range.first > at) out += Span(text.substring(at, m.range.first))
        out += if (m.groups[1] != null) Span(m.groupValues[1], code = true) else Span(m.groupValues[2], bold = true)
        at = m.range.last + 1
    }
    if (at < text.length) out += Span(text.substring(at))
    return out
}

/** Uzun yanıtlar ilk açılışta kısaltılır; "Devamını göster" tamamını açar. */
fun isLongReply(text: String): Boolean = text.length > 1_500 || text.count { it == '\n' } > 30

// --- Ortak kurallar ---

/** "git, Commit ,  pr" → ["git", "commit", "pr"]; virgül ya da satır sonuyla ayrılır, tekrar edenler bir kez. */
fun parseKeywords(s: String): List<String> =
    s.split(',', '\n').map { it.trim().lowercase(java.util.Locale.forLanguageTag("tr")) }.filter { it.isNotEmpty() }.distinct()

/** Kuralın ne zaman eklendiğini anlatan kısa etiket. */
fun ruleScope(always: Boolean, keywords: List<String>): String = when {
    always -> "Her işe eklenir"
    keywords.isNotEmpty() -> "Şu kelimeler geçince: " + keywords.joinToString(", ")
    else -> "Yalnızca haritada"
}

// --- İptal ---

/** Birleşmiş ya da zaten iptal edilmiş görev dışında her görev iptal edilebilir. */
fun canCancelTask(s: TaskState): Boolean = s != TaskState.MERGED && s != TaskState.CANCELLED

/** Bitmiş ya da zaten iptal edilmiş hedef dışında her hedef iptal edilebilir. */
fun canCancelGoal(s: GoalState): Boolean = s != GoalState.DONE && s != GoalState.CANCELLED

// --- Model seçimi ---

/** Aramaya uyan modeller (büyük/küçük harf fark etmez; boşlukla ayrılan her parça geçmeli). */
fun filterModels(models: List<String>, query: String): List<String> {
    val parts = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return if (parts.isEmpty()) models else models.filter { m -> parts.all { m.lowercase().contains(it) } }
}

/** "sağlayıcı/model" biçimindeki modeller sağlayıcıya göre gruplanır; öneki olmayanlar tek grupta ("" başlıklı). */
fun groupModels(models: List<String>): List<Pair<String, List<String>>> =
    models.groupBy { if ('/' in it) it.substringBefore('/') else "" }.toList()


/** Otonom modda depo izni aç/kapa. Son depo da çıkarılırsa mod kapanır (izinli depo olmadan otonom mod olmaz). */
fun toggleAutonomyRepo(a: AutonomyDto, workspaceId: String): AutonomyDto {
    val ids = if (workspaceId in a.workspaceIds) a.workspaceIds - workspaceId else a.workspaceIds + workspaceId
    return a.copy(workspaceIds = ids, enabled = a.enabled && ids.isNotEmpty())
}

/** Otonom mod açılabilir mi: en az bir depo seçilmiş olmalı. */
fun canEnableAutonomy(a: AutonomyDto): Boolean = a.workspaceIds.isNotEmpty()

/** Otonom modun tek satırlık özeti. */
fun autonomySummary(a: AutonomyDto?): String = when {
    a == null || !a.enabled -> "Kapalı: riskli işlemler sana sorulur"
    else -> "Açık: ${a.workspaceIds.size} depoda soru sormadan çalışır"
}

/** Hesabın model sırası: ana model (boşsa yok sayılır) ve yedekler, tekrarsız. */
fun modelOrder(model: String, fallbacks: List<String>): List<String> =
    (listOf(model) + fallbacks).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/** Listede bir öğeyi bir basamak yukarı (-1) ya da aşağı (+1) taşır; sınırda değişmez. */
fun <T> moveItem(list: List<T>, index: Int, delta: Int): List<T> {
    val to = index + delta
    if (index !in list.indices || to !in list.indices) return list
    return list.toMutableList().apply { add(to, removeAt(index)) }
}

/** Dinlenme süresi kısa metin: "12 dk", "3 sa". */
fun cooldownLabel(ms: Long): String = when {
    ms >= 3_600_000 -> "${(ms + 1_800_000) / 3_600_000} sa"
    else -> "${((ms + 59_999) / 60_000).coerceAtLeast(1)} dk"
}

// --- Geliştir (ana ekran) ---

/** Güç çubuğuna dokunma: aynı güce yeniden dokunmak alanı kapatır (0), başka güç onu seçer. */
fun tapPower(current: Int, tapped: Int): Int = if (current == tapped) 0 else tapped.coerceIn(0, dev.ocder.shared.DEV_MAX_POWER)

fun setPower(d: dev.ocder.shared.DevelopDto, f: dev.ocder.shared.DevFocus, power: Int): dev.ocder.shared.DevelopDto =
    d.copy(focus = (d.focus + (f to power)).filterValues { it > 0 })

/** Geliştir düğmesine basmadan önce eksik olan ilk şey; hazırsa null. */
fun developMissing(d: dev.ocder.shared.DevelopDto, agents: List<AgentDto>, workspaces: List<dev.ocder.shared.WorkspaceDto>): String? = when {
    agents.isEmpty() -> "Önce bir hesap bağla."
    d.agentId == null || agents.none { it.id == d.agentId } -> "Geliştirecek hesabı seç."
    workspaces.isEmpty() -> "Önce bir depo ekle."
    d.workspaceId == null || workspaces.none { it.id == d.workspaceId } -> "Geliştirilecek depoyu seç."
    d.focus.values.none { it > 0 } -> "En az bir alan seç."
    else -> null
}

/** Boş ayarı ilk hesap ve depoyla doldurur (kullanıcı tek hesapla seçim yapmak zorunda kalmasın). */
fun developDefaults(d: dev.ocder.shared.DevelopDto, agents: List<AgentDto>, workspaces: List<dev.ocder.shared.WorkspaceDto>): dev.ocder.shared.DevelopDto = d.copy(
    agentId = d.agentId?.takeIf { id -> agents.any { it.id == id } } ?: agents.singleOrNull()?.id,
    workspaceId = d.workspaceId?.takeIf { id -> workspaces.any { it.id == id } } ?: workspaces.singleOrNull()?.id,
)

/** Ana ekrandaki tek satırlık durum. */
fun developStatus(d: dev.ocder.shared.DevelopDto?, running: Boolean): String = when {
    d == null -> "Daemon güncel değil; Geliştir için güncelle."
    running -> "Şu an geliştiriyor."
    !d.enabled || d.schedule == dev.ocder.shared.DevSchedule.MANUAL -> "Yalnızca sen deyince geliştirir."
    d.schedule == dev.ocder.shared.DevSchedule.DAILY -> "Her gün %02d.00'te kendiliğinden geliştirir.".format(d.hour)
    d.schedule == dev.ocder.shared.DevSchedule.TWICE_DAILY -> "Her gün %02d.00 ve %02d.00'te geliştirir.".format(minOf(d.hour, (d.hour + 12) % 24), maxOf(d.hour, (d.hour + 12) % 24))
    else -> "${d.schedule.label} kendiliğinden geliştirir."
}
