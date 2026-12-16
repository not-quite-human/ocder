package dev.ocder.daemon.workspace

import dev.ocder.daemon.Proc
import dev.ocder.daemon.ProcResult
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** git çağrıları: etkileşimsiz, depoya özel `safe.directory`, isteğe bağlı GitHub hesabı kimliği. */
class Git(private val extraEnv: Map<String, String> = emptyMap()) {
    suspend fun run(dir: File, vararg args: String, env: Map<String, String> = emptyMap(), timeout: Duration = 5.minutes): ProcResult =
        Proc.run(
            listOf("git", "-c", "safe.directory=${dir.absolutePath}", "-c", "safe.directory=*") + args,
            cwd = dir,
            env = mapOf("GIT_TERMINAL_PROMPT" to "0", "GIT_EDITOR" to "true", "LC_ALL" to "C.UTF-8") + extraEnv + env,
            timeout = timeout,
        )

    suspend fun ok(dir: File, vararg args: String, env: Map<String, String> = emptyMap(), timeout: Duration = 5.minutes): String {
        val r = run(dir, *args, env = env, timeout = timeout)
        if (!r.ok) throw GitException("git ${args.firstOrNull() ?: ""}: ${r.output.take(500)}")
        return r.stdout.trim()
    }

    /**
     * Commit/birleştirme mesajını dosyayla geçirir: süreç argümanları JVM yerel ayarına göre
     * kodlandığından Türkçe karakterler argümanda bozulabilir.
     */
    suspend fun <R> withMessage(message: String, block: suspend (path: String) -> R): R {
        val f = File.createTempFile("ocder-msg", ".txt")
        return try { f.writeText(message, Charsets.UTF_8); block(f.path) } finally { f.delete() }
    }

    suspend fun isRepo(dir: File) = run(dir, "rev-parse", "--is-inside-work-tree").let { it.ok && it.stdout.trim() == "true" }
    suspend fun hasCommits(dir: File) = run(dir, "rev-parse", "--verify", "HEAD").ok
    suspend fun currentBranch(dir: File) = run(dir, "symbolic-ref", "--short", "HEAD").stdout.trim().ifEmpty { null }
    suspend fun isClean(dir: File) = run(dir, "status", "--porcelain").let { it.ok && it.stdout.isBlank() }
    suspend fun branchExists(dir: File, b: String) = run(dir, "rev-parse", "--verify", "--quiet", "refs/heads/$b").ok
}

class GitException(msg: String) : Exception(msg)
