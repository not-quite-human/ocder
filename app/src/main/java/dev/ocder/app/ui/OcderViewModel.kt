package dev.ocder.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.ocder.app.data.DaemonException
import dev.ocder.app.notify.WatchService
import dev.ocder.app.ocder
import dev.ocder.app.termux.Installer
import dev.ocder.shared.AgentDto
import dev.ocder.shared.ChatEntryDto
import dev.ocder.shared.RuleDto
import dev.ocder.shared.RuleInput
import dev.ocder.shared.RulesMapDto
import dev.ocder.shared.OcderJson
import dev.ocder.shared.ApiKeyDto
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
import dev.ocder.shared.ApprovalDto
import dev.ocder.shared.CloneRequest
import dev.ocder.shared.GithubAccountDto
import dev.ocder.shared.GoalDto
import dev.ocder.shared.HandoffDto
import dev.ocder.shared.HealthDto
import dev.ocder.shared.NewAgent
import dev.ocder.shared.NewGoal
import dev.ocder.shared.NewRepo
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.PlanDto
import dev.ocder.shared.RepoDto
import dev.ocder.shared.TaskDto
import dev.ocder.shared.TaskPatch
import dev.ocder.shared.WorkflowRunDto
import dev.ocder.shared.WorkspaceDto
import dev.ocder.shared.WorkspacePatch
import dev.ocder.shared.McpInfoDto
import dev.ocder.shared.DoctorDto
import dev.ocder.shared.MergeMethod
import dev.ocder.shared.PrDetailDto
import dev.ocder.shared.PullRequestDto
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

enum class Conn { NO_TERMUX, NO_PERMISSION, NOT_PAIRED, OFFLINE, ONLINE }

data class TermLine(val command: String, val output: String, val exitCode: Int)

data class UiState(
    val conn: Conn = Conn.OFFLINE,
    val busy: String? = null,
    val health: HealthDto? = null,
    val agents: List<AgentDto> = emptyList(),
    val selectedAgent: String? = null,
    val workspaces: List<WorkspaceDto> = emptyList(),
    val goals: List<GoalDto> = emptyList(),
    val tasks: List<TaskDto> = emptyList(),
    val approvals: List<ApprovalDto> = emptyList(),
    val github: List<GithubAccountDto> = emptyList(),
    val repos: List<RepoDto> = emptyList(),
    val runs: List<WorkflowRunDto> = emptyList(),
    /** Hesap kimliğine göre sohbet kaydı (eskiden yeniye) ve daha eskisinin olup olmadığı. */
    val chats: Map<String, List<ChatEntryDto>> = emptyMap(),
    val chatHasMore: Map<String, Boolean> = emptyMap(),
    /** Ortak kurallar ve yapay zekâya giden haritanın önizlemesi. */
    val rules: List<RuleDto> = emptyList(),
    /** Anahtar kimliğine göre anahtarın erişebildiği modeller (Gemini / AI Studio: "Dene" ya da "Modelleri getir"). */
    val keyModels: Map<String, List<String>> = emptyMap(),
    /** Hesap kimliğine göre platformun modelleri (model seçme ekranı) ve yüklenmekte olan hesap. */
    val agentModels: Map<String, List<String>> = emptyMap(),
    /** Hesabın şu an kotaya takılıp dinlenen modelleri (kalan süre, ms). */
    val limitedModels: Map<String, Map<String, Long>> = emptyMap(),
    val modelsLoading: String? = null,
    val rulesMap: RulesMapDto? = null,
    val terminal: Map<String, List<TermLine>> = emptyMap(),
    val activity: Map<String, String> = emptyMap(),
    val draft: PlanDto? = null,
    val settings: Map<String, String> = emptyMap(),
    val autonomy: dev.ocder.shared.AutonomyDto? = null,
    /** Ana ekrandaki tek düğmeli "Geliştir" ayarı (daemon eskiyse null). */
    val develop: dev.ocder.shared.DevelopDto? = null,
    val log: String = "",
    val keys: List<ApiKeyDto> = emptyList(),
    val roles: List<RoleDto> = emptyList(),
    val usage: BudgetStatusDto? = null,
    val playbooks: List<PlaybookDto> = emptyList(),
    val playbookRuns: List<RunDto> = emptyList(),
    /** Yapay zekânın yazdığı, henüz kaydedilmemiş playbook ve (düzenlemeyse) hangi playbook'un yerine geçeceği. */
    val playbookDraft: PlaybookDraftDto? = null,
    val playbookDraftFor: String? = null,
    /** 3.10 Depo adına göre açık PR'lar ve açık olan PR ayrıntısı. */
    val pulls: Map<String, List<PullRequestDto>> = emptyMap(),
    val pullDetail: PrDetailDto? = null,
    val pullLog: String? = null,
    val mcp: McpInfoDto? = null,
    /** Sistem kontrolü sonucu (Yardım ekranı). */
    val doctor: DoctorDto? = null,
    // Görünüm ve kolaylık tercihleri (cihazda, SharedPreferences'ta).
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = false,
    val secureScreen: Boolean = false,
    val onboarded: Boolean = true,
    val guideHidden: Boolean = false,
    /** Kurulumda Termux izin komutu kopyalandı mı (tek düğmeli akışta sıradaki adımı seçmek için). */
    val allowCmdCopied: Boolean = false,
    /** Daemon çalışıyor ama kayıtlı anahtarı kabul etmiyor (401): "ulaşılamıyor"dan ayrı gösterilir. */
    val authFailed: Boolean = false,
    /** Daemon'a son bağlanma denemesinin hatası (kısa); bağlantı yokken üst şeritte gösterilir. */
    val lastError: String? = null,
    /** Termux'ta bu uygulamadan farklı (eski) bir daemon sürümü çalışıyorsa onun sürümü. */
    val daemonOutdated: String? = null,
)

/** Ekranların tek durum kaynağı. İş yapmaz: her şey daemon'a iletilir, sonuç olaylarla gelir. */
@OptIn(FlowPreview::class)
class OcderViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.ocder
    private val api get() = ctx.client
    val installer = Installer(app)

    private val _state = MutableStateFlow(
        UiState(
            selectedAgent = ctx.prefs.getString("selectedAgent", null),
            themeMode = runCatching { ThemeMode.valueOf(ctx.prefs.getString("themeMode", null) ?: "DARK") }.getOrDefault(ThemeMode.DARK),
            dynamicColor = ctx.prefs.getBoolean("dynamicColor", false),
            secureScreen = ctx.prefs.getBoolean("secureScreen", false),
            onboarded = ctx.prefs.getBoolean("onboarded", ctx.hasToken()), // eşleşmiş eski kurulumlarda tanıtım atlanır
            guideHidden = ctx.prefs.getBoolean("guideHidden", false),
            allowCmdCopied = ctx.prefs.getBoolean("allowCmdCopied", false),
        )
    )
    val state: StateFlow<UiState> = _state
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val refreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var stream: Job? = null

    init {
        viewModelScope.launch { refreshRequests.debounce(300).collect { refreshAll() } }
        check()
    }

    fun say(msg: String) { messages.tryEmit(msg) }

    private fun conn(): Conn = when {
        !installer.termuxInstalled() -> Conn.NO_TERMUX
        !installer.permissionGranted() -> Conn.NO_PERMISSION
        !ctx.hasToken() -> Conn.NOT_PAIRED
        else -> Conn.OFFLINE
    }

    /** Kurulum durumunu yeniden değerlendirir ve mümkünse daemon'a bağlanır. */
    fun check() {
        val c = conn()
        if (c == Conn.OFFLINE) {
            // Kurulum tamam: bağlıysak durumu bozma, değilsek bağlanmayı dene.
            if (_state.value.conn != Conn.ONLINE) _state.update { it.copy(conn = Conn.OFFLINE) }
            connect()
        } else {
            stream?.cancel()
            _state.update { it.copy(conn = c) }
        }
    }

    private fun connect() {
        if (stream?.isActive == true) return
        stream = viewModelScope.launch {
            while (isActive) {
                val res = runCatching { api.health() }
                    .onSuccess { h -> authFails = 0; _state.update { it.copy(health = h, conn = Conn.ONLINE, authFailed = false, lastError = null) } }
                if (res.isFailure) {
                    val c = conn()
                    val e = res.exceptionOrNull()
                    val unauthorized = (e as? DaemonException)?.code == 401
                    _state.update { it.copy(conn = c, authFailed = unauthorized && c == Conn.OFFLINE, lastError = e?.let(::describe)) }
                    if (c != Conn.OFFLINE) return@launch
                    if (unauthorized) autoRepair() else autoStart()
                    delay(3_000); continue
                }
                if (checkDaemonVersion()) { delay(1_000); continue }
                refreshAll()
                WatchService.start(getApplication())
                val since = ctx.prefs.getLong("lastSeq", -1).let { if (it < 0) null else (it - 300).coerceAtLeast(0) }
                runCatching {
                    api.events(since).collect { e ->
                        fun s(k: String) = e.payload[k]?.jsonPrimitive?.contentOrNull
                        when (e.type) {
                            "chat.entry" -> {
                                val entry = runCatching { OcderJson.decodeFromJsonElement(ChatEntryDto.serializer(), e.payload) }.getOrNull() ?: return@collect
                                // Yalnızca kaydı yüklenmiş hesaplara eklenir; diğerleri açılınca baştan yüklenir.
                                _state.update { st ->
                                    val cur = st.chats[entry.agentId] ?: return@update st
                                    st.copy(chats = st.chats + (entry.agentId to mergeChat(cur, listOf(entry))))
                                }
                            }
                            "agent.activity" -> {
                                val id = s("id") ?: return@collect
                                _state.update { st -> st.copy(activity = st.activity + (id to activityLabel(s("tool"), s("status")))) }
                            }
                            "goal.state" -> { s("error")?.let { say("Planlama başarısız: $it") }; refreshRequests.tryEmit(Unit) }
                            "notify" -> { s("text")?.let(::say); refreshRequests.tryEmit(Unit) }
                            else -> refreshRequests.tryEmit(Unit)
                        }
                    }
                }
                _state.update { it.copy(conn = Conn.OFFLINE) }
                delay(3_000)
            }
        }
    }

    private var lastAutoStart = 0L
    private var upgradeTried = false

    /**
     * Uygulama güncellendiğinde Termux'ta eski daemon kalmışsa kendiliğinden düzeltir: APK'daki JAR'ı Termux'a
     * verir (veri, anahtar ve ayarlar kalır), start.sh eski süreci kapatıp yenisini açar, sonra yeniden eşleştirir.
     * Her açılışta ve her bağlanmada bakılır; oturum başına bir kez dener. Bir şey yaptıysa true döner.
     */
    private suspend fun checkDaemonVersion(): Boolean {
        val running = _state.value.health?.version
        val older = compareDaemon(dev.ocder.app.BuildConfig.VERSION_NAME, running) == DaemonVersion.OLDER
        _state.update { it.copy(daemonOutdated = if (older) running else null) }
        if (!older || upgradeTried || _state.value.busy != null) return false
        upgradeTried = true
        _state.update { it.copy(busy = "Termux'taki eski daemon ($running) güncelleniyor…") }
        try {
            val u = installer.upgrade()
            if (!u.ok) {
                _state.update { it.copy(log = (it.log + "\nGüncelleme: " + (u.error ?: (u.stdout + "\n" + u.stderr))).trim().takeLast(8_000)) }
                return false
            }
            val r = installer.start()
            if (!r.ok) _state.update { it.copy(log = (it.log + "\n" + (r.error ?: (r.stdout + "\n" + r.stderr))).trim().takeLast(8_000)) }
            installer.pair().onSuccess { ctx.setToken(it) }
            say("Daemon ${dev.ocder.app.BuildConfig.VERSION_NAME} sürümüne güncellendi.")
        } finally {
            _state.update { it.copy(busy = null) }
        }
        return true
    }

    private fun describe(e: Throwable): String = when {
        e is DaemonException && e.code == 401 -> "daemon anahtarı reddetti (401)"
        e is DaemonException -> "daemon hata verdi: ${e.code} ${e.message.orEmpty()}".trim()
        e is java.net.ConnectException -> "127.0.0.1:7420'de dinleyen yok"
        e is java.net.SocketTimeoutException -> "daemon zamanında yanıt vermedi"
        else -> (e.message ?: e.javaClass.simpleName).take(200)
    }

    /**
     * "Yeniden kontrol et": durumu baştan değerlendirir, bağlantıyı yeniden kurar ve sonucu kısa bir mesajla söyler.
     * Eşleşme yoksa ya da daemon anahtarı reddediyorsa eşleştirir; gerekirse daemon'u yeniden başlatır.
     */
    fun recheck() = run("Kontrol ediliyor…") {
        stream?.cancel()
        lastAutoStart = 0L; lastAutoRepair = 0L
        when (val c = conn()) {
            Conn.NO_TERMUX -> say("Termux kurulu değil.")
            Conn.NO_PERMISSION -> say("Ocder'ın Termux'ta komut çalıştırma izni yok.")
            Conn.NOT_PAIRED -> { _state.update { it.copy(busy = "Daemon başlatılıyor ve eşleştiriliyor…") }; startAndPair(restart = false) }
            else -> {
                var r = runCatching { api.health() }
                if ((r.exceptionOrNull() as? DaemonException)?.code == 401) {
                    _state.update { it.copy(busy = "Daemon yeniden eşleştiriliyor…") }
                    installer.pair().onSuccess { ctx.setToken(it) }
                    r = runCatching { api.health() }
                    if ((r.exceptionOrNull() as? DaemonException)?.code == 401) { startAndPair(restart = true); r = runCatching { api.health() } }
                }
                r.onSuccess { h -> _state.update { it.copy(conn = Conn.ONLINE, health = h, authFailed = false, lastError = null) }; say("Bağlandı (daemon ${h.version}).") }
                    .onFailure { e ->
                        val m = describe(e)
                        _state.update { it.copy(conn = c, lastError = m, log = (it.log + "\nKontrol: " + m).trim().takeLast(8_000)) }
                        say("Daemon'a bağlanılamadı: $m")
                    }
            }
        }
        check()
    }
    private var lastAutoRepair = 0L
    private var authFails = 0

    /**
     * Daemon yanıt veriyor ama anahtarı reddediyor (401): uygulama yeniden kurulmuş ya da daemon'un anahtarı
     * değişmiş. Önce anahtar yeniden alınır; yine reddedilirse daemon, dosyadaki anahtarla açılsın diye
     * yeniden başlatılıp tekrar eşleştirilir. Dakikada en çok bir kez.
     */
    private suspend fun autoRepair() {
        val now = System.currentTimeMillis()
        if (_state.value.busy != null || now - lastAutoRepair < 60_000) return
        lastAutoRepair = now
        authFails++
        _state.update { it.copy(busy = "Daemon yeniden eşleştiriliyor…") }
        try {
            if (authFails > 1) { installer.stop(); installer.start() }
            installer.pair().onSuccess { ctx.setToken(it) }
                .onFailure { e -> _state.update { it.copy(log = (it.log + "\nEşleştirme: " + (e.message ?: e)).trim().takeLast(8_000)) } }
        } finally {
            _state.update { it.copy(busy = null) }
        }
    }

    /** Eşleşme var ama daemon yanıt vermiyor: kullanıcıya komut yazdırmadan Termux'ta yeniden başlat (dakikada en çok bir kez). */
    private suspend fun autoStart() {
        val now = System.currentTimeMillis()
        if (_state.value.busy != null || now - lastAutoStart < 60_000) return
        lastAutoStart = now
        _state.update { it.copy(busy = "Daemon başlatılıyor…") }
        try {
            val r = installer.start()
            if (!r.ok) _state.update { it.copy(log = (r.error ?: (r.stdout + "\n" + r.stderr)).trim().takeLast(4_000)) }
        } finally {
            _state.update { it.copy(busy = null) }
        }
    }

    fun refresh() { refreshRequests.tryEmit(Unit) }

    private suspend fun refreshAll() {
        runCatching {
            val agents = api.agents()
            val sel = _state.value.selectedAgent?.takeIf { id -> agents.any { it.id == id } } ?: agents.firstOrNull()?.id
            _state.update {
                it.copy(
                    health = api.health(), agents = agents, selectedAgent = sel,
                    workspaces = api.workspaces(), goals = api.goals(), tasks = api.tasks(),
                    approvals = api.approvals(), github = api.githubAccounts(),
                    keys = api.keys(), roles = api.roles(), playbooks = api.playbooks(), playbookRuns = api.playbookRuns(),
                    rules = api.rules(),
                )
            }
            // Eski daemon bu ucu bilmez; ana ekran o zaman güncelleme ister.
            runCatching { api.develop() }.onSuccess { d -> _state.update { it.copy(develop = d) } }
        }.onFailure { e -> _state.update { it.copy(conn = Conn.OFFLINE, lastError = describe(e)) }; connect() }
    }

    /** Uzun işlemleri tek bir yerden çalıştırır; hatayı kullanıcıya iletir. */
    private fun run(label: String?, block: suspend () -> Unit) = viewModelScope.launch {
        if (label != null) _state.update { it.copy(busy = label) }
        try { block() } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            say(msg)
            // Kısa süreli bildirim kaybolsa da hata kurulum ekranındaki kayıtta kalsın.
            _state.update { it.copy(log = (it.log + "\nHATA: " + msg).trim().takeLast(8_000)) }
        }
        finally { if (label != null) _state.update { it.copy(busy = null) } }
    }

    // --- Kurulum ---
    fun install() = run("Termux'a kuruluyor (birkaç dakika sürebilir)…") {
        val r = installer.install()
        _state.update { it.copy(log = (r.stdout + "\n" + r.stderr).trim().takeLast(8_000)) }
        if (!r.ok) throw IllegalStateException(r.error ?: "Kurulum başarısız (çıkış ${r.exitCode}).")
        // Eski sürüm hâlâ çalışıyor olabilir: yeni JAR'ın açılması için durdurup yeniden başlat, sonra her zaman eşleştir.
        _state.update { it.copy(busy = "Daemon yeniden başlatılıyor ve eşleştiriliyor…") }
        startAndPair(restart = true)
    }

    fun startDaemonAndPair() = run("Daemon başlatılıyor ve eşleştiriliyor…") { startAndPair(restart = _state.value.authFailed) }

    private suspend fun startAndPair(restart: Boolean) {
        stream?.cancel()
        if (restart) installer.stop()
        val s = installer.start()
        if (!s.ok) throw IllegalStateException(s.error ?: s.stdout.ifBlank { "Başlatılamadı." })
        val t = installer.pair().getOrThrow()
        ctx.setToken(t)
        authFails = 0
        upgradeTried = false
        _state.update { it.copy(authFailed = false) }
        delay(1_500)
        check()
    }

    /** Tek düğmeli kurulum: daemon APK'nın içinden kurulur, sonra başlatılıp eşleştirilir. */
    fun installOrPair() { install() }

    fun stopDaemon() = run("Daemon durduruluyor…") { installer.stop(); WatchService.stop(getApplication()); check() }

    fun unpair() { ctx.setToken(null); WatchService.stop(getApplication()); stream?.cancel(); check() }

    // --- Hesaplar (OpenCode ajanları) ---
    fun select(id: String) { ctx.prefs.edit().putString("selectedAgent", id).apply(); _state.update { it.copy(selectedAgent = id) } }

    val warnSecondAccount get() = !ctx.prefs.getBoolean("hideMultiWarning", false)
    fun hideMultiWarning() { ctx.prefs.edit().putBoolean("hideMultiWarning", true).apply() }
    fun resetWarnings() { ctx.prefs.edit().remove("hideMultiWarning").apply() }

    fun createAgent(name: String, model: String, workspaceId: String?) = createAgent(NewAgent(name.trim(), model.trim(), workspaceId))
    fun createAgent(a: NewAgent) = run("Hesap oluşturuluyor…") {
        val created = api.createAgent(a.copy(name = a.name.trim(), model = a.model.trim()))
        select(created.id); refreshAll()
    }
    fun updateAgent(id: String, p: AgentPatch) = run(null) { api.updateAgent(id, p); refreshAll() }
    fun deleteAgent(id: String) = run(null) { api.deleteAgent(id); refreshAll() }
    fun startAgent(id: String) = run(null) { api.startAgent(id); refreshAll() }
    fun stopAgent(id: String) = run(null) { api.stopAgent(id); refreshAll() }

    /** OpenCode girişini (API anahtarı vb.) Termux'ta, hesabın kendi ortamında açar. Anahtar Ocder'dan geçmez. */
    fun loginInTermux(id: String) = run(null) {
        val cmd = runCatching { api.settings()["opencodeCmd"] }.getOrNull() ?: "opencode"
        installer.openAccount("login", id, cmd)?.let(::say)
    }
    /** Claude Code hesabının girişi: Termux'ta hesabın kendi CLAUDE_CONFIG_DIR'ında `claude` açılır, /login ile girilir. */
    fun claudeLoginInTermux(id: String) = run(null) {
        val cmd = runCatching { api.settings()["claudeCmd"] }.getOrNull()?.ifBlank { null } ?: "claude"
        installer.openAccount("claude-login", id, cmd)?.let(::say)
    }
    fun shellInTermux(id: String) = run(null) {
        val cmd = runCatching { api.settings()["opencodeCmd"] }.getOrNull() ?: "opencode"
        installer.openAccount("shell", id, cmd)?.let(::say)
    }

    fun chat(id: String, text: String, newSession: Boolean) = run(null) {
        _state.update { it.copy(activity = it.activity + (id to "düşünüyor…")) }
        try { api.chat(id, text, newSession) } finally { _state.update { it.copy(activity = it.activity - id) } }
    }
    fun abortChat(id: String) = run(null) { api.abortChat(id) }

    /** Hesabın sohbet kaydını baştan yükler (ekran açılınca ve bağlantı dönünce). */
    fun loadChat(id: String) = run(null) {
        val page = api.transcript(id, limit = CHAT_PAGE)
        _state.update { st -> st.copy(chats = st.chats + (id to mergeChat(st.chats[id].orEmpty(), page)), chatHasMore = st.chatHasMore + (id to (page.size >= CHAT_PAGE))) }
    }
    /** Daha eski satırlar. */
    fun loadOlderChat(id: String) = run(null) {
        val first = _state.value.chats[id]?.firstOrNull()?.seq ?: return@run
        val page = api.transcript(id, before = first, limit = CHAT_PAGE)
        _state.update { st -> st.copy(chats = st.chats + (id to mergeChat(st.chats[id].orEmpty(), page)), chatHasMore = st.chatHasMore + (id to (page.size >= CHAT_PAGE))) }
    }
    fun clearChat(id: String) = run(null) {
        api.clearTranscript(id)
        _state.update { st -> st.copy(chats = st.chats + (id to emptyList()), chatHasMore = st.chatHasMore - id) }
    }

    fun exec(id: String, command: String) = run(null) {
        val r = api.exec(id, command)
        _state.update { st -> st.copy(terminal = st.terminal + (id to ((st.terminal[id] ?: emptyList()) + TermLine(command, r.output, r.exitCode)).takeLast(100))) }
    }
    fun clearTerminal(id: String) { _state.update { it.copy(terminal = it.terminal - id) } }

    // --- Çalışma alanları ve GitHub ---
    fun createWorkspace(w: NewWorkspace) = run("Çalışma alanı hazırlanıyor…") { api.createWorkspace(w); refreshAll() }
    fun deleteWorkspace(id: String) = run(null) { api.deleteWorkspace(id); refreshAll() }
    fun addGithub() = run("GitHub girişi başlatılıyor…") { api.addGithub(); refreshAll() }
    fun removeGithub(id: String) = run(null) { api.removeGithub(id); refreshAll() }
    fun loadRepos(refresh: Boolean) = run("Depolar alınıyor…") { val r = api.repos(refresh); _state.update { it.copy(repos = r) } }
    fun createRepo(r: NewRepo) = run("Depo oluşturuluyor…") { api.createRepo(r); loadRepos(true) }
    fun clone(account: String, fullName: String) = run("Klonlanıyor…") { api.clone(CloneRequest(account, fullName)); refreshAll(); say("$fullName çalışma alanı olarak eklendi.") }
    fun loadRuns(account: String, repo: String) = run("Derlemeler alınıyor…") { val r = api.runs(account, repo); _state.update { it.copy(runs = r) } }

    fun patchWorkspace(id: String, p: WorkspacePatch) = run(null) { api.patchWorkspace(id, p); refreshAll() }

    // --- 3.10 PR'lar ---
    fun loadPulls(account: String, repo: String) = run("PR'lar alınıyor…") {
        val l = api.pulls(account, repo); _state.update { it.copy(pulls = it.pulls + (repo to l)) }
    }
    fun openPull(account: String, repo: String, n: Int) = run("PR alınıyor…") {
        val d = api.pull(account, repo, n); _state.update { it.copy(pullDetail = d, pullLog = null) }
    }
    fun closePullDetail() { _state.update { it.copy(pullDetail = null, pullLog = null) } }
    fun mergePull(account: String, repo: String, n: Int, method: MergeMethod) = run("Birleştiriliyor…") {
        api.mergePull(account, repo, n, method)
        _state.update { it.copy(pullDetail = null, pullLog = null) }
        say("PR #$n birleştirildi."); loadPullsNow(account, repo); refreshAll()
    }
    fun closePull(account: String, repo: String, n: Int) = run(null) {
        api.closePull(account, repo, n)
        _state.update { it.copy(pullDetail = null, pullLog = null) }
        say("PR #$n kapatıldı."); loadPullsNow(account, repo); refreshAll()
    }
    fun commentPull(account: String, repo: String, n: Int, body: String) = run(null) {
        api.commentPull(account, repo, n, body)
        val d = api.pull(account, repo, n); _state.update { it.copy(pullDetail = d) }
    }
    fun loadPullLog(account: String, repo: String, n: Int) = run("Hata özeti alınıyor…") {
        val r = api.pullFailedLog(account, repo, n)
        _state.update { it.copy(pullLog = r.output.ifBlank { "Başarısız kontrol yok." }) }
    }
    private suspend fun loadPullsNow(account: String, repo: String) {
        runCatching { api.pulls(account, repo) }.onSuccess { l -> _state.update { it.copy(pulls = it.pulls + (repo to l)) } }
    }

    // --- Pano ---
    fun createGoal(g: NewGoal) = run("Hedef oluşturuluyor…") { val created = api.createGoal(g); api.plan(created.id); refreshAll(); say("Koordinatör akışı kuruyor…") }
    fun replan(goalId: String) = run(null) { api.plan(goalId); refreshAll() }
    fun loadDraft(goalId: String) = run("Plan alınıyor…") { val p = api.draft(goalId); _state.update { it.copy(draft = p) } }
    fun closeDraft() { _state.update { it.copy(draft = null) } }
    fun approve(p: PlanDto) = run("Plan onaylanıyor…") { api.approve(p); _state.update { it.copy(draft = null) }; refreshAll() }
    fun stopGoal(id: String) = run(null) { api.stopGoal(id); refreshAll() }
    fun cancelGoal(id: String) = run(null) { api.cancelGoal(id); refreshAll(); say("Hedef iptal edildi.") }
    fun resumeGoal(id: String) = run(null) { api.resumeGoal(id); refreshAll() }
    fun answer(taskId: String, text: String) = run(null) { api.patchTask(taskId, TaskPatch(answer = text)); refreshAll() }
    fun retry(taskId: String) = run(null) { api.retryTask(taskId); refreshAll() }
    fun cancel(taskId: String) = run(null) { api.cancelTask(taskId); refreshAll() }
    fun decide(id: String, allow: Boolean) = run(null) { api.decide(id, allow); refreshAll() }

    suspend fun handoff(taskId: String): HandoffDto? = runCatching { api.handoff(taskId) }.onFailure { say(it.message ?: "devir hazırlanamadı") }.getOrNull()

    // --- Faz 2: anahtarlar, yönlendirme, bütçe ---
    fun addKey(k: NewApiKey) = run("Anahtar kaydediliyor…") { api.addKey(k); refreshAll(); say("Anahtar şifreli olarak kaydedildi.") }
    fun deleteKey(id: String) = run(null) { api.deleteKey(id); refreshAll() }
    fun loadModelChain(id: String) = run(null) {
        val c = api.modelChain(id); _state.update { it.copy(limitedModels = it.limitedModels + (id to c.limited)) }
    }
    /** Model sırasını kaydeder: ilk model ana model, gerisi yedek. */
    fun saveModelOrder(id: String, order: List<String>) =
        updateAgent(id, AgentPatch(model = order.firstOrNull() ?: "", fallbackModels = order.drop(1)))
    /** Hesabın platformuna göre seçilebilecek modeller. */
    fun loadAgentModels(id: String) = run(null) {
        _state.update { it.copy(modelsLoading = id) }
        try {
            val models = api.agentModels(id)
            _state.update { it.copy(agentModels = it.agentModels + (id to models)) }
        } finally { _state.update { it.copy(modelsLoading = null) } }
    }

    /** Anahtarı dener ve erişebildiği modelleri getirir; hata olursa sebebi gösterilir. */
    fun loadKeyModels(id: String) = run("Anahtar deneniyor…") {
        val models = api.keyModels(id)
        _state.update { it.copy(keyModels = it.keyModels + (id to models)) }
        say(if (models.isEmpty()) "Anahtar çalışıyor ama kullanılabilir model yok." else "Anahtar çalışıyor: ${models.size} model.")
    }
    fun setRoleAgents(id: String, agents: List<String>) = run(null) { api.updateRole(id, RolePatch(agentIds = agents)); refreshAll() }
    // --- Ortak kurallar ---
    fun loadRulesMap() = run(null) { val m = api.rulesMap(); _state.update { it.copy(rulesMap = m) } }
    fun saveRule(id: String?, r: RuleInput) = run(null) {
        if (id == null) api.createRule(r) else api.updateRule(id, r)
        val list = api.rules(); val m = api.rulesMap()
        _state.update { it.copy(rules = list, rulesMap = m) }
    }
    fun deleteRule(id: String) = run(null) {
        api.deleteRule(id)
        val list = api.rules(); val m = api.rulesMap()
        _state.update { it.copy(rules = list, rulesMap = m) }
    }

    fun createRole(id: String, name: String) = run(null) { api.createRole(NewRole(id, name)); refreshAll() }
    fun deleteRole(id: String) = run(null) { api.deleteRole(id); refreshAll() }
    fun loadUsage() = run(null) { val u = api.usage(14); _state.update { it.copy(usage = u) } }
    fun clearCache() = run(null) { api.clearCache(); say("Önbellek temizlendi.") }

    // --- Playbook'lar ---
    fun savePlaybook(id: String?, p: NewPlaybook) = run("Playbook kaydediliyor…") {
        if (id == null) api.createPlaybook(p) else api.updatePlaybook(id, p)
        refreshAll()
    }
    fun draftPlaybook(description: String, agentId: String, workspaceId: String?, playbookId: String?) = run("Yapay zekâ playbook yazıyor…") {
        val d = api.draftPlaybook(PlaybookDraftRequest(description, agentId, workspaceId, playbookId))
        _state.update { it.copy(playbookDraft = d, playbookDraftFor = playbookId) }
    }
    fun clearPlaybookDraft() = _state.update { it.copy(playbookDraft = null, playbookDraftFor = null) }
    fun setPlaybookEnabled(p: PlaybookDto, enabled: Boolean) = run(null) {
        api.updatePlaybook(p.id, NewPlaybook(p.name, p.description, enabled, p.workspaceId, p.steps, p.triggers, p.catchUp)); refreshAll()
    }
    fun deletePlaybook(id: String) = run(null) { api.deletePlaybook(id); refreshAll() }
    fun runPlaybook(id: String) = run(null) { api.runPlaybook(id); refreshAll(); say("Playbook başlatıldı.") }
    fun stopRun(id: String) = run(null) { api.stopRun(id); refreshAll() }

    // --- Görünüm ve kolaylık tercihleri ---
    fun setThemeMode(m: ThemeMode) { ctx.prefs.edit().putString("themeMode", m.name).apply(); _state.update { it.copy(themeMode = m) } }
    fun setDynamicColor(on: Boolean) { ctx.prefs.edit().putBoolean("dynamicColor", on).apply(); _state.update { it.copy(dynamicColor = on) } }
    fun setSecureScreen(on: Boolean) { ctx.prefs.edit().putBoolean("secureScreen", on).apply(); _state.update { it.copy(secureScreen = on) } }
    fun setOnboarded(done: Boolean) { ctx.prefs.edit().putBoolean("onboarded", done).apply(); _state.update { it.copy(onboarded = done) } }
    fun setGuideHidden(hidden: Boolean) { ctx.prefs.edit().putBoolean("guideHidden", hidden).apply(); _state.update { it.copy(guideHidden = hidden) } }
    fun markAllowCmdCopied() { ctx.prefs.edit().putBoolean("allowCmdCopied", true).apply(); _state.update { it.copy(allowCmdCopied = true) } }

    /** Termux'taki araçları denetler (java, git, gh, opencode, claude, izinler, depolama). */
    fun runDoctor() = run("Sistem kontrol ediliyor…") { val d = api.doctor(); _state.update { it.copy(doctor = d) } }

    // --- Ayarlar ---
    fun loadSettings() = run(null) {
        val s = api.settings(); _state.update { it.copy(settings = s) }
        runCatching { api.mcpInfo() }.onSuccess { m -> _state.update { it.copy(mcp = m) } }
        runCatching { api.autonomy() }.onSuccess { a -> _state.update { it.copy(autonomy = a) } }
    }
    /** Geliştir ayarını hemen kaydeder (ekranda görünen değer anında değişir). */
    fun saveDevelop(d: dev.ocder.shared.DevelopDto) {
        _state.update { it.copy(develop = d) }
        run(null) { val n = api.putDevelop(d); _state.update { it.copy(develop = n) } }
    }
    /** "Geliştir" düğmesi: ayarı açar ve hemen bir çalıştırma başlatır. */
    fun runDevelop(d: dev.ocder.shared.DevelopDto) = run("Geliştirme başlıyor…") {
        api.runDevelop(d); say("Geliştirme başladı. Ayrıntı için Akış'a bakabilirsin.")
    }
    fun saveAutonomy(a: dev.ocder.shared.AutonomyDto) = run(null) {
        val n = api.putAutonomy(a); _state.update { it.copy(autonomy = n) }
    }
    fun saveSettings(s: Map<String, String>) = run(null) { api.putSettings(s); loadSettings(); say("Kaydedildi.") }
}
