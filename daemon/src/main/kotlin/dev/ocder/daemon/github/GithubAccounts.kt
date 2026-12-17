package dev.ocder.daemon.github

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.Log
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.Proc
import dev.ocder.daemon.REPO_RX
import dev.ocder.daemon.newId
import dev.ocder.daemon.secureDir
import dev.ocder.shared.GithubAccountDto
import dev.ocder.shared.GithubState
import dev.ocder.shared.NewRepo
import dev.ocder.shared.OcderJson
import dev.ocder.shared.ReleaseAssetDto
import dev.ocder.shared.ReleaseDto
import dev.ocder.shared.RepoDto
import dev.ocder.shared.WorkflowRunDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.minutes

/**
 * Birden çok GitHub hesabı. Her hesap kendi `GH_CONFIG_DIR`'ini kullanır; token `gh`'nin
 * kendi deposunda kalır, daemon onu okumaz. Giriş GitHub cihaz akışıyla yapılır.
 */
class GithubAccounts(
    private val paths: OcderPaths,
    db: Db,
    private val events: EventBus,
    private val scope: CoroutineScope,
    private val ghCmd: () -> String = { "gh" },
) {
    val table = db.table("github_accounts", GithubAccountDto.serializer()) { it.id }
    private val logins = ConcurrentHashMap<String, Process>()
    private var repoCache: Pair<Long, List<RepoDto>>? = null

    fun list() = table.all()

    fun env(accountId: String?): Map<String, String> {
        if (accountId == null) return emptyMap()
        return mapOf("GH_CONFIG_DIR" to paths.githubConfig(accountId).path, "GH_PROMPT_DISABLED" to "1", "GH_NO_UPDATE_NOTIFIER" to "1")
    }

    /** git'in bu hesabın kimliğiyle çalışması için `-c` argümanları. */
    fun gitCredentialArgs(accountId: String): List<String> {
        val dir = paths.githubConfig(accountId).path
        require(!dir.contains('\'')) { "geçersiz yol" }
        return listOf("-c", "credential.https://github.com.helper=", "-c", "credential.https://github.com.helper=!GH_CONFIG_DIR='$dir' ${ghCmd()} auth git-credential")
    }

    /** Cihaz akışını başlatır; kod ve adres `github.login` olayıyla panele gider. */
    fun startLogin(): GithubAccountDto {
        val id = newId()
        secureDir(paths.githubConfig(id))
        val acc = table.put(GithubAccountDto(id = id, state = GithubState.PENDING))
        val pb = ProcessBuilder(ghCmd(), "auth", "login", "--hostname", "github.com", "--git-protocol", "https", "--web", "--skip-ssh-key", "--scopes", "repo,workflow,read:org")
            .redirectErrorStream(true)
        pb.environment().putAll(env(id))
        pb.environment()["BROWSER"] = "true" // tarayıcıyı panel açar
        pb.environment()["GH_BROWSER"] = "true"
        val p = try { pb.start() } catch (e: Exception) {
            return table.put(acc.copy(state = GithubState.ERROR, error = "gh çalıştırılamadı: ${e.message}"))
        }
        logins[id] = p
        p.outputStream.let { s -> runCatching { s.write("\n".toByteArray()); s.flush() } }
        thread(isDaemon = true) {
            p.inputStream.bufferedReader().forEachLine { line ->
                parseDeviceCode(line)?.let { code ->
                    table.update(id) { it.copy(deviceCode = code, verificationUrl = "https://github.com/login/device") }
                    events.emit("github.login", "id" to id, "code" to code, "url" to "https://github.com/login/device")
                }
                runCatching { p.outputStream.write("\n".toByteArray()); p.outputStream.flush() }
            }
        }
        scope.launch(Dispatchers.IO) {
            val done = p.waitFor(15, TimeUnit.MINUTES)
            logins.remove(id)
            if (!done) { Proc.kill(p); table.update(id) { it.copy(state = GithubState.ERROR, deviceCode = null, error = "giriş zaman aşımına uğradı") }; return@launch }
            val login = runCatching { gh(id, "api", "user", "--jq", ".login").trim() }.getOrNull()
            if (p.exitValue() == 0 && !login.isNullOrBlank()) {
                table.update(id) { it.copy(state = GithubState.ACTIVE, login = login, deviceCode = null, verificationUrl = null, error = null) }
                repoCache = null
                events.emit("github.active", "id" to id, "login" to login)
            } else {
                table.update(id) { it.copy(state = GithubState.ERROR, deviceCode = null, error = "giriş tamamlanmadı") }
                events.emit("github.error", "id" to id)
            }
        }
        return acc
    }

    fun cancelLogin(id: String) { logins.remove(id)?.let { Proc.kill(it) } }

    suspend fun remove(id: String) {
        cancelLogin(id)
        runCatching { gh(id, "auth", "logout", "--hostname", "github.com") }
        table.delete(id)
        paths.githubConfig(id).deleteRecursively()
        repoCache = null
        events.emit("github.removed", "id" to id)
    }

    private suspend fun gh(accountId: String, vararg args: String): String {
        val r = Proc.run(listOf(ghCmd()) + args, env = env(accountId), timeout = 2.minutes)
        if (!r.ok) throw IllegalStateException("gh ${args.take(2).joinToString(" ")}: ${r.output.take(300)}")
        return r.stdout
    }

    /** 3.6-3.10 PR işlemleri için ham `gh` çağrısı (gövde stdin'den, UTF-8). */
    suspend fun ghRaw(accountId: String, args: List<String>, stdin: String?): dev.ocder.daemon.ProcResult {
        require(table.get(accountId) != null) { "bilinmeyen GitHub hesabı" }
        return Proc.run(listOf(ghCmd()) + args, env = env(accountId), timeout = 3.minutes, stdin = stdin)
    }

    /** Tüm hesapların depoları tek listede (5 dk önbellek). */
    suspend fun repos(refresh: Boolean = false): List<RepoDto> {
        repoCache?.let { (t, v) -> if (!refresh && System.currentTimeMillis() - t < 5 * 60_000) return v }
        val out = mutableListOf<RepoDto>()
        for (acc in table.all().filter { it.state == GithubState.ACTIVE }) {
            runCatching {
                val raw = gh(acc.id, "api", "--paginate", "/user/repos?per_page=100&sort=updated&affiliation=owner,collaborator,organization_member",
                    "--jq", ".[] | {full_name, private, default_branch, updated_at, description}")
                raw.lineSequence().filter { it.isNotBlank() }.forEach { line ->
                    val o = OcderJson.parseToJsonElement(line).jsonObject
                    out += RepoDto(
                        fullName = o.str("full_name")!!, private = o["private"]?.jsonPrimitive?.boolean ?: true,
                        defaultBranch = o.str("default_branch") ?: "main", updatedAt = o.str("updated_at") ?: "",
                        accountId = acc.id, accountLogin = acc.login ?: "?", description = o.str("description"),
                    )
                }
            }.onFailure { Log.warn("depolar alınamadı (${acc.login}): ${it.message}") }
        }
        val sorted = out.sortedByDescending { it.updatedAt }
        repoCache = System.currentTimeMillis() to sorted
        return sorted
    }

    suspend fun createRepo(req: NewRepo): RepoDto {
        require(Regex("^[A-Za-z0-9_.-]{1,100}$").matches(req.name)) { "geçersiz depo adı" }
        val args = mutableListOf("api", "-X", "POST", "user/repos", "-f", "name=${req.name}", "-F", "private=${req.private}")
        req.description?.let { args += listOf("-f", "description=$it") }
        val o = OcderJson.parseToJsonElement(gh(req.accountId, *args.toTypedArray())).jsonObject
        repoCache = null
        val acc = table.get(req.accountId)
        return RepoDto(o.str("full_name")!!, o["private"]?.jsonPrimitive?.boolean ?: true, o.str("default_branch") ?: "main", o.str("updated_at") ?: "", req.accountId, acc?.login ?: "?")
    }

    /** Depoyu bu hesabın kimliğiyle klonlar ve depo yapılandırmasına kalıcı kimlik yardımcısı yazar. */
    suspend fun clone(accountId: String, fullName: String, dest: File) {
        require(REPO_RX.matches(fullName)) { "geçersiz depo adı" }
        val cred = gitCredentialArgs(accountId)
        val r = Proc.run(listOf("git") + cred + listOf("clone", "https://github.com/$fullName.git", dest.path),
            env = env(accountId) + ("GIT_TERMINAL_PROMPT" to "0"), timeout = 30.minutes)
        if (!r.ok) throw IllegalStateException("klonlanamadı: ${r.output.take(300)}")
        val dir = paths.githubConfig(accountId).path
        Proc.run(listOf("git", "-C", dest.path, "config", "credential.https://github.com.helper", ""))
        Proc.run(listOf("git", "-C", dest.path, "config", "--add", "credential.https://github.com.helper", "!GH_CONFIG_DIR='$dir' ${ghCmd()} auth git-credential"))
    }

    suspend fun runs(accountId: String, fullName: String): List<WorkflowRunDto> {
        require(REPO_RX.matches(fullName))
        val o = OcderJson.parseToJsonElement(gh(accountId, "api", "repos/$fullName/actions/runs?per_page=20")).jsonObject
        return o["workflow_runs"]?.jsonArray?.map { it.jsonObject }?.map { r ->
            WorkflowRunDto(r["id"]!!.jsonPrimitive.long, r.str("name") ?: "", r.str("status") ?: "", r.str("conclusion"), r.str("head_branch"), r.str("created_at") ?: "", r.str("html_url") ?: "")
        } ?: emptyList()
    }

    /** Bir Actions çalışmasının başarısız işlerinin log özeti. */
    suspend fun runLog(accountId: String, fullName: String, runId: Long): String {
        require(REPO_RX.matches(fullName))
        val r = Proc.run(listOf(ghCmd(), "run", "view", runId.toString(), "--repo", fullName, "--log-failed"), env = env(accountId), timeout = 2.minutes)
        return r.output.takeLast(20_000)
    }

    suspend fun releases(accountId: String, fullName: String): List<ReleaseDto> {
        require(REPO_RX.matches(fullName))
        val arr = OcderJson.parseToJsonElement(gh(accountId, "api", "repos/$fullName/releases?per_page=10")) as JsonArray
        return arr.map { it.jsonObject }.map { r ->
            ReleaseDto(r.str("tag_name") ?: "", r.str("name"), r.str("published_at"),
                r["assets"]?.jsonArray?.map { it.jsonObject }?.map { a -> ReleaseAssetDto(a.str("name") ?: "", a["size"]?.jsonPrimitive?.long ?: 0, a.str("browser_download_url") ?: "") } ?: emptyList())
        }
    }

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull

    companion object {
        private val CODE_RX = Regex("\\b([A-Z0-9]{4}-[A-Z0-9]{4})\\b")
        fun parseDeviceCode(line: String): String? = if (line.contains("code", ignoreCase = true)) CODE_RX.find(line)?.groupValues?.get(1) else null
    }
}
