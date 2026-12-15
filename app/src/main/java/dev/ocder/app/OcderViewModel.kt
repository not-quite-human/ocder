package dev.ocder.app

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.UUID

class OcderViewModel(app: Application) : AndroidViewModel(app) {

    private val store = Store(app)
    private val envSh: String = app.assets.open("env.sh").bufferedReader().use { it.readText() }

    val accounts = mutableStateListOf<Account>()
    val chats = mutableStateMapOf<String, SnapshotStateList<ChatLine>>()
    val channel = mutableStateListOf<ChatLine>()
    val term = mutableStateListOf<String>()
    val busy = mutableStateMapOf<String, Int>()
    var settings by mutableStateOf(Settings())
        private set
    var activeId by mutableStateOf<String?>(null)
        private set

    private var stopped = false
    private var totalBusy = 0
    private val mutexes = HashMap<String, Mutex>()

    val active: Account? get() = accounts.firstOrNull { it.id == activeId }
    val anyBusy: Boolean get() = busy.values.any { it > 0 }
    fun isBusy(id: String) = (busy[id] ?: 0) > 0

    init {
        val s = store.load()
        settings = s.settings
        accounts.addAll(s.accounts)
        s.chats.forEach { (k, v) -> chats[k] = mutableStateListOf<ChatLine>().also { it.addAll(v) } }
        channel.addAll(s.channel)
        activeId = s.active?.takeIf { id -> accounts.any { it.id == id } } ?: accounts.firstOrNull()?.id
    }

    // ---------------------------------------------------------------- kalıcılık

    private fun persist() {
        val snap = Snap(
            settings, accounts.toList(),
            chats.mapValues { it.value.takeLast(300) },
            channel.takeLast(500), activeId
        )
        viewModelScope.launch(Dispatchers.IO) { store.save(snap) }
    }

    private fun now() = System.currentTimeMillis()

    private fun log(id: String, line: ChatLine) {
        chats.getOrPut(id) { mutableStateListOf<ChatLine>() }.add(line)
        persist()
    }

    private fun sys(id: String, text: String, role: Role = Role.SYSTEM) = log(id, ChatLine(now(), role, text))

    // ---------------------------------------------------------------- hesaplar

    fun select(id: String) {
        activeId = id
        persist()
    }

    private fun uniqueName(raw: String, ignoreId: String? = null): String {
        val base = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "-").ifBlank { "hesap" }
        var n = base
        var i = 2
        while (accounts.any { it.name.equals(n, true) && it.id != ignoreId }) {
            n = "$base-$i"; i++
        }
        return n
    }

    private fun replace(id: String, f: (Account) -> Account) {
        val i = accounts.indexOfFirst { it.id == id }
        if (i >= 0) accounts[i] = f(accounts[i])
    }

    fun addAccount(name: String, model: String, workdir: String, key: String) {
        val acc = Account(
            id = UUID.randomUUID().toString().take(8),
            name = uniqueName(name),
            model = model.trim(),
            workdir = workdir.trim().ifBlank { settings.defaultDir },
            hasKey = key.isNotBlank()
        )
        accounts.add(acc)
        activeId = acc.id
        persist()
        if (key.isNotBlank()) saveKey(acc, key)
    }

    fun updateAccount(id: String, name: String, model: String, workdir: String, key: String) {
        replace(id) {
            it.copy(
                name = uniqueName(name, id),
                model = model.trim(),
                workdir = workdir.trim().ifBlank { settings.defaultDir },
                hasKey = it.hasKey || key.isNotBlank()
            )
        }
        persist()
        val acc = accounts.firstOrNull { it.id == id } ?: return
        if (key.isNotBlank()) saveKey(acc, key)
    }

    fun deleteAccount(id: String) {
        val acc = accounts.firstOrNull { it.id == id } ?: return
        accounts.removeAll { it.id == id }
        chats.remove(id)
        if (activeId == id) activeId = accounts.firstOrNull()?.id
        persist()
        viewModelScope.launch { Termux.exec(getApplication(), args(acc, "wipe")) }
    }

    fun clearChat(id: String) {
        chats[id]?.clear()
        persist()
    }

    fun newSession(id: String) {
        replace(id) { it.copy(hasSession = false) }
        sys(id, "Yeni oturum: bir sonraki mesaj önceki konuşmayı sürdürmeden başlar.")
    }

    fun updateSettings(s: Settings) {
        settings = s
        persist()
    }

    private fun saveKey(acc: Account, key: String) {
        val json = JSONObject()
            .put("opencode", JSONObject().put("type", "api").put("key", key.trim()))
            .toString()
        viewModelScope.launch {
            val r = Termux.exec(getApplication(), args(acc, "writekey", json))
            if (r.error == null) {
                replace(acc.id) { it.copy(hasKey = true) }
                persist()
                sys(acc.id, "API anahtarı bu hesabın OpenCode ortamına yazıldı.")
            } else {
                sys(acc.id, "Anahtar yazılamadı: ${r.error}", Role.ERROR)
            }
        }
    }

    // ---------------------------------------------------------------- Termux

    private fun args(acc: Account, cmd: String, vararg rest: String): List<String> =
        listOf("-c", envSh, "ocder", cmd, acc.id, acc.workdir) + rest.toList()

    private val ansi = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
    private fun clean(s: String) = s.replace(ansi, "").replace("\r", "")

    private fun busyInc(id: String) {
        busy[id] = (busy[id] ?: 0) + 1
        if (totalBusy++ == 0) {
            val app = getApplication<Application>()
            runCatching {
                ContextCompat.startForegroundService(app, Intent(app, KeepAliveService::class.java))
            }
        }
    }

    private fun busyDec(id: String) {
        busy[id] = ((busy[id] ?: 1) - 1).coerceAtLeast(0)
        if (--totalBusy <= 0) {
            totalBusy = 0
            val app = getApplication<Application>()
            app.stopService(Intent(app, KeepAliveService::class.java))
        }
    }

    // ---------------------------------------------------------------- sohbet + ekip

    private val routeRx = Regex("@ocder->(\\S+)[ \\t]*\\r?\\n(.*?)\\r?\\n@end", RegexOption.DOT_MATCHES_ALL)

    private fun teamHeader(acc: Account, team: List<String>): String {
        val names = team.mapNotNull { id -> accounts.firstOrNull { it.id == id }?.name }
        return "Sen Ocder ekibinde \"${acc.name}\" hesabısın. Ekip: ${names.joinToString(", ")}.\n" +
            "Başka bir ekip üyesine mesaj göndermek için yanıtında şu bloğu yaz (her satır ayrı satırda):\n" +
            "@ocder->HESAP_ADI\nmesajın\n@end\n" +
            "Herkese göndermek için HESAP_ADI yerine all yaz. Blok yazmazsan kimseye mesaj gitmez; " +
            "yanıtının geri kalanını kullanıcı görür.\n" +
            "Aynı proje klasöründe diğer üyelerle aynı anda çalışıyorsun: görevleri bölüş, " +
            "başkasının üstünde çalıştığı dosyaya dokunmadan önce ona yaz. Gereksiz mesaj döngüsü başlatma."
    }

    fun send(id: String, text: String, from: String? = null, hop: Int = 0, team: List<String>? = null) {
        if (accounts.none { it.id == id }) return
        log(id, ChatLine(now(), if (from == null) Role.USER else Role.ROUTED, text, from ?: ""))
        viewModelScope.launch {
            mutexes.getOrPut(id) { Mutex() }.withLock {
                if (from != null && stopped) return@withLock
                val acc = accounts.firstOrNull { it.id == id } ?: return@withLock
                busyInc(id)
                try {
                    val body = (if (from != null) "[$from] " else "") + text
                    val prompt = if (team != null) teamHeader(acc, team) + "\n\n" + body else text
                    val rest = mutableListOf(settings.ocCmd)
                    if (acc.model.isNotBlank()) { rest += "-m"; rest += acc.model }
                    if (acc.hasSession) rest += "-c"
                    rest += prompt
                    val r = Termux.exec(getApplication(), args(acc, "run", *rest.toTypedArray()))
                    val out = clean(r.stdout).trim()
                    if (r.error != null || (r.exitCode != 0 && out.isBlank())) {
                        val msg = listOf(r.error, clean(r.stderr).trim())
                            .filter { !it.isNullOrBlank() }.joinToString("\n")
                            .ifBlank { "Çıkış kodu ${r.exitCode}" }
                        log(id, ChatLine(now(), Role.ERROR, msg))
                    } else {
                        replace(id) { it.copy(hasSession = true) }
                        log(id, ChatLine(now(), Role.AGENT, out.ifBlank { "(boş yanıt)" }))
                        if (team != null) route(acc, out, team, hop)
                    }
                } finally {
                    busyDec(id)
                }
                Unit
            }
        }
    }

    private fun route(from: Account, out: String, team: List<String>, hop: Int) {
        for (m in routeRx.findAll(out)) {
            val target = m.groupValues[1]
            val body = m.groupValues[2].trim()
            if (body.isBlank()) continue
            val targets = if (target.equals("all", true)) {
                team.filter { it != from.id }
            } else {
                team.filter { it != from.id && accounts.firstOrNull { a -> a.id == it }?.name.equals(target, true) }
            }
            for (t in targets) {
                if (hop + 1 > settings.maxHops) {
                    channel.add(ChatLine(now(), Role.SYSTEM, "Atlama sınırına (${settings.maxHops}) ulaşıldı, yönlendirme durdu."))
                    persist()
                    return
                }
                val toName = accounts.firstOrNull { it.id == t }?.name ?: t
                channel.add(ChatLine(now(), Role.ROUTED, body, from.name, toName))
                persist()
                send(t, body, from.name, hop + 1, team)
            }
        }
    }

    fun startTeam(goal: String, members: List<String>) {
        if (members.isEmpty() || goal.isBlank()) return
        stopped = false
        val lead = accounts.firstOrNull { it.id == members.first() }?.name ?: ""
        channel.add(ChatLine(now(), Role.SYSTEM, "Görev ($lead lider): $goal"))
        persist()
        send(members.first(), goal, null, 0, members)
    }

    fun stopTeam() {
        stopped = true
        channel.add(ChatLine(now(), Role.SYSTEM, "Durduruldu: çalışan işlemler bitince yeni yönlendirme yapılmayacak."))
        persist()
    }

    fun clearChannel() {
        channel.clear()
        persist()
    }

    // ---------------------------------------------------------------- terminal

    fun runShell(cmd: String) {
        val acc = active ?: return
        term.add("[${acc.name}] $ $cmd")
        viewModelScope.launch {
            val r = Termux.exec(getApplication(), args(acc, "shell", settings.ocCmd, cmd), 10 * 60_000L)
            val text = listOf(clean(r.stdout), clean(r.stderr), r.error ?: "")
                .filter { it.isNotBlank() }.joinToString("\n").trimEnd()
            term.add(text.ifBlank { "(çıktı yok, kod ${r.exitCode})" })
        }
    }

    fun check() {
        val acc = active ?: return
        term.add("[${acc.name}] kurulum kontrolü")
        viewModelScope.launch {
            val r = Termux.exec(getApplication(), args(acc, "check", settings.ocCmd), 60_000L)
            val text = listOf(clean(r.stdout), clean(r.stderr), r.error ?: "")
                .filter { it.isNotBlank() }.joinToString("\n").trimEnd()
            term.add(text.ifBlank { "(çıktı yok)" })
        }
    }

    fun login() {
        val acc = active ?: return
        Termux.openSession(getApplication(), args(acc, "login", settings.ocCmd))?.let { term.add(it) }
    }

    fun openInteractive() {
        val acc = active ?: return
        Termux.openSession(getApplication(), args(acc, "interactive"))?.let { term.add(it) }
    }
}
