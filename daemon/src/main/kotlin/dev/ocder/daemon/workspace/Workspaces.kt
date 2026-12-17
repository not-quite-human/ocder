package dev.ocder.daemon.workspace

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.Proc
import dev.ocder.daemon.ProcResult
import dev.ocder.daemon.isInside
import dev.ocder.daemon.newId
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.WorkspaceDto
import dev.ocder.shared.WorkspacePatch
import dev.ocder.shared.WorkspaceType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes

sealed interface MergeResult {
    data object Merged : MergeResult
    data class Conflict(val files: List<String>) : MergeResult
    data class TestsFailed(val output: String) : MergeResult
    data class NotClean(val reason: String) : MergeResult
    data class Error(val message: String) : MergeResult
}

/**
 * Çalışma alanları (yerel klasör ya da klonlanmış GitHub deposu) ve görev başına git worktree.
 * Birleştirmeler çalışma alanı başına tek sırada yapılır.
 */
class Workspaces(
    private val paths: OcderPaths,
    db: Db,
    private val events: EventBus,
    private val git: Git = Git(),
    /** GitHub çalışma alanları için klonlama ve kimlik (GithubAccounts sağlar). */
    private val githubEnv: (String?) -> Map<String, String> = { emptyMap() },
    private val clone: (suspend (accountId: String, fullName: String, dest: File) -> Unit)? = null,
) {
    val table = db.table("workspaces", WorkspaceDto.serializer()) { it.id }
    private val mergeLocks = ConcurrentHashMap<String, Mutex>()

    fun list() = table.all()
    fun get(id: String) = table.get(id)
    fun root(id: String?): File? = id?.let { table.get(it) }?.let { File(it.path) }

    suspend fun create(req: NewWorkspace): WorkspaceDto {
        val name = req.name.trim()
        require(name.isNotEmpty() && name.length <= 60) { "ad 1-60 karakter olmalı" }
        require(req.branch.matches(Regex("^[A-Za-z0-9._/-]{1,100}$")) && !req.branch.contains("..")) { "geçersiz dal adı" }
        val ws = when (req.type) {
            WorkspaceType.LOCAL -> {
                val raw = req.path.trim()
                val dir = (if (raw == "~" || raw.startsWith("~/")) File(System.getProperty("user.home"), raw.removePrefix("~").removePrefix("/")) else File(raw)).canonicalFile
                require(dir.isDirectory) { "klasör bulunamadı: ${dir.path}" }
                // Ocder'ın kendi verisi (token, hesap girişleri) bir ajanın çalışma alanı olamaz.
                require(!isInside(paths.root, dir) && !isInside(dir, paths.root)) { "bu klasör Ocder verisini içeriyor; seçilemez" }
                if (!git.isRepo(dir)) {
                    require(req.initGit) { "klasör bir git deposu değil; initGit=true ile oluşturulabilir" }
                    git.ok(dir, "init", "-b", req.branch)
                }
                ensureIdentity(dir)
                if (!git.hasCommits(dir)) git.withMessage("Ocder: başlangıç") { git.ok(dir, "commit", "--allow-empty", "-F", it) }
                val branch = git.currentBranch(dir) ?: req.branch
                WorkspaceDto(newId(), name, WorkspaceType.LOCAL, dir.path, null, branch, req.githubAccountId, req.testCommand?.trim()?.ifBlank { null }, req.pullRequests, req.mergeMethod)
            }
            WorkspaceType.GITHUB -> {
                val repo = requireNotNull(req.repo) { "repo gerekli" }
                val acc = requireNotNull(req.githubAccountId) { "GitHub hesabı gerekli" }
                val dest = paths.repo(repo)
                if (!File(dest, ".git").exists()) {
                    val c = requireNotNull(clone) { "GitHub desteği yok" }
                    dest.parentFile.mkdirs()
                    c(acc, repo, dest)
                }
                ensureIdentity(dest)
                val branch = git.currentBranch(dest) ?: req.branch
                WorkspaceDto(newId(), name, WorkspaceType.GITHUB, dest.path, repo, branch, acc, req.testCommand?.trim()?.ifBlank { null }, req.pullRequests, req.mergeMethod)
            }
        }
        table.put(ws)
        events.emit("workspace.created", "id" to ws.id, "name" to ws.name)
        return ws
    }

    /** Test komutu, PR modu ve birleştirme yöntemi panelden değiştirilebilir. */
    fun patch(id: String, p: WorkspacePatch): WorkspaceDto {
        val n = table.update(id) { w ->
            w.copy(
                testCommand = p.testCommand.let { tc -> if (tc != null) tc.trim().ifBlank { null } else w.testCommand },
                pullRequests = p.pullRequests ?: w.pullRequests,
                mergeMethod = p.mergeMethod ?: w.mergeMethod,
            )
        } ?: throw NoSuchElementException("çalışma alanı yok")
        events.emit("workspace.updated", "id" to id)
        return n
    }

    /** Bu çalışma alanında görevler PR olarak mı ilerler (3.6). */
    fun usesPullRequests(ws: WorkspaceDto) = ws.type == WorkspaceType.GITHUB && ws.pullRequests && ws.repo != null

    fun delete(id: String) {
        table.delete(id)
        events.emit("workspace.deleted", "id" to id)
    }

    private suspend fun ensureIdentity(dir: File) {
        if (git.run(dir, "config", "user.name").stdout.isBlank()) git.ok(dir, "config", "user.name", "Ocder")
        if (git.run(dir, "config", "user.email").stdout.isBlank()) git.ok(dir, "config", "user.email", "ocder@localhost")
    }

    fun branchFor(taskId: String) = "ocder/$taskId"

    /** Görevin worktree dizini (oluşturmadan). */
    fun worktreeDir(taskId: String): File = paths.worktree(taskId)

    /** Görevin worktree'sini hazırlar (varsa yeniden kullanır). */
    suspend fun worktree(ws: WorkspaceDto, taskId: String): File {
        val repo = File(ws.path)
        val wt = paths.worktree(taskId)
        val branch = branchFor(taskId)
        val env = githubEnv(ws.githubAccountId)
        if (File(wt, ".git").exists()) return wt
        git.run(repo, "worktree", "prune")
        if (git.branchExists(repo, branch)) git.ok(repo, "worktree", "add", wt.path, branch, env = env)
        else {
            // PR modunda görevler uzak ana daldan (en son birleşen PR'lar dahil) açılır.
            val base = if (usesPullRequests(ws) && git.run(repo, "rev-parse", "--verify", "--quiet", "refs/remotes/origin/${ws.branch}").ok) "origin/${ws.branch}" else ws.branch
            git.ok(repo, "worktree", "add", "--no-track", "-b", branch, wt.path, base, env = env)
        }
        return wt
    }

    suspend fun removeWorktree(ws: WorkspaceDto, taskId: String) {
        val wt = paths.worktree(taskId)
        git.run(File(ws.path), "worktree", "remove", "--force", wt.path)
        if (wt.exists()) wt.deleteRecursively()
        git.run(File(ws.path), "worktree", "prune")
    }

    /** Görev dalını ana dala birleştirir: isteğe bağlı test → `merge --no-ff`; çakışmada geri alır. */
    suspend fun merge(ws: WorkspaceDto, taskId: String, title: String): MergeResult = mergeLocks.getOrPut(ws.id) { Mutex() }.withLock {
        val repo = File(ws.path)
        val branch = branchFor(taskId)
        try {
            if (git.currentBranch(repo) != ws.branch) return MergeResult.NotClean("çalışma alanı '${ws.branch}' dalında değil")
            if (!git.isClean(repo)) return MergeResult.NotClean("çalışma alanında kaydedilmemiş değişiklikler var")
            val wt = paths.worktree(taskId)
            if (wt.exists()) {
                commitPending(wt, title)
                ws.testCommand?.let { cmd ->
                    val r = runTest(cmd, wt)
                    if (!r.ok) return MergeResult.TestsFailed(r.output.takeLast(4000))
                }
            }
            val ahead = git.run(repo, "rev-list", "--count", "${ws.branch}..$branch").stdout.trim().toIntOrNull() ?: 0
            if (ahead == 0) return MergeResult.Merged
            val r = git.withMessage("Ocder: $title ($branch)") { git.run(repo, "merge", "--no-ff", "--no-edit", "-F", it, branch) }
            if (r.ok) return MergeResult.Merged
            val conflicts = git.run(repo, "diff", "--name-only", "--diff-filter=U").stdout.lines().filter { it.isNotBlank() }
            git.run(repo, "merge", "--abort")
            if (conflicts.isNotEmpty()) MergeResult.Conflict(conflicts) else MergeResult.Error(r.output.take(500))
        } catch (e: Exception) {
            MergeResult.Error(e.message ?: e::class.simpleName ?: "hata")
        }
    }

    /** Ajan commit etmeyi unuttuysa değişiklikleri kaydeder. */
    suspend fun commitPending(wt: File, title: String) {
        if (!git.isClean(wt)) { git.ok(wt, "add", "-A"); git.withMessage("Ocder: $title (otomatik commit)") { git.ok(wt, "commit", "-F", it) } }
    }

    /**
     * 3.6 PR'a hazırlık: kaydedilmemiş değişiklikleri commit eder, isteğe bağlı testi çalıştırır.
     * Dönen değer: ana dala göre commit sayısı; test başarısızsa [MergeResult.TestsFailed].
     */
    suspend fun prepareForPr(ws: WorkspaceDto, taskId: String, title: String): Pair<Int, MergeResult.TestsFailed?> {
        val wt = paths.worktree(taskId)
        val branch = branchFor(taskId)
        if (wt.exists()) {
            commitPending(wt, title)
            ws.testCommand?.let { cmd ->
                val r = runTest(cmd, wt)
                if (!r.ok) return 0 to MergeResult.TestsFailed(r.output.takeLast(4000))
            }
        }
        val repo = File(ws.path)
        val base = if (git.run(repo, "rev-parse", "--verify", "--quiet", "refs/remotes/origin/${ws.branch}").ok) "origin/${ws.branch}" else ws.branch
        return (git.run(repo, "rev-list", "--count", "$base..$branch").stdout.trim().toIntOrNull() ?: 0) to null
    }

    /**
     * 3.6 Görev dalını o hesabın kimliğiyle `origin`'e gönderir. Dal Ocder'a ait (`ocder/<id>`) olduğu için
     * ajanın geçmişi yeniden yazdığı durumlar `--force-with-lease` ile güvenle güncellenir; başka dala yazılmaz.
     */
    suspend fun push(ws: WorkspaceDto, taskId: String) {
        val branch = branchFor(taskId)
        require(branch.startsWith("ocder/")) { "yalnızca Ocder dalları gönderilir" }
        git.ok(File(ws.path), "push", "--force-with-lease", "origin", "refs/heads/$branch:refs/heads/$branch", env = githubEnv(ws.githubAccountId), timeout = 10.minutes)
    }

    /**
     * Uzak ana dalı çeker; çalışma alanı ana dalda ve temizse ileri sarar. Böylece sonraki görevler ve
     * çakışma çözümleri (`origin/<dal>`) güncel tabandan başlar.
     */
    suspend fun syncBase(ws: WorkspaceDto) {
        val repo = File(ws.path)
        val env = githubEnv(ws.githubAccountId)
        git.run(repo, "fetch", "--prune", "origin", env = env, timeout = 10.minutes)
        if (git.currentBranch(repo) == ws.branch && git.isClean(repo)) git.run(repo, "merge", "--ff-only", "origin/${ws.branch}")
    }

    /** Kullanıcının tanımladığı test komutu (kullanıcının kendi yazdığı komut olduğu için kabukla çalışır). */
    private suspend fun runTest(cmd: String, dir: File): ProcResult =
        Proc.run(listOf("sh", "-c", cmd), cwd = dir, timeout = 30.minutes)

    /** Planlayıcı için dosya ağacı özeti (en fazla 300 satır). */
    suspend fun tree(ws: WorkspaceDto): String {
        val files = git.run(File(ws.path), "ls-files").stdout.lines().filter { it.isNotBlank() }
        val head = files.take(300)
        return head.joinToString("\n") + if (files.size > 300) "\n… (+${files.size - 300} dosya)" else ""
    }

    suspend fun diffStat(ws: WorkspaceDto, taskId: String): String =
        git.run(File(ws.path), "diff", "--stat", "${ws.branch}...${branchFor(taskId)}").stdout.trim().takeLast(2000)

    /** Tek satırlık değişiklik özeti (`3 files changed, 10 insertions(+)`); özetler için. */
    suspend fun shortStat(ws: WorkspaceDto, taskId: String): String =
        git.run(File(ws.path), "diff", "--shortstat", "${ws.branch}...${branchFor(taskId)}").stdout.trim().take(200)
}
