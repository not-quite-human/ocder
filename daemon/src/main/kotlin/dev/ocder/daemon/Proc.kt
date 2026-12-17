package dev.ocder.daemon

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

data class ProcResult(val exit: Int, val stdout: String, val stderr: String, val timedOut: Boolean = false) {
    val ok get() = exit == 0 && !timedOut
    val output get() = listOf(stdout, stderr).filter { it.isNotBlank() }.joinToString("\n").trimEnd()
}

/**
 * Süreçleri **argüman listesiyle** çalıştırır; kabuk yorumlaması yoktur.
 * Çıktılar sınırlıdır, zaman aşımında süreç ağacı öldürülür.
 */
object Proc {
    const val MAX_BYTES = 2 * 1024 * 1024

    suspend fun run(
        argv: List<String>,
        cwd: File? = null,
        env: Map<String, String> = emptyMap(),
        timeout: Duration = 2.minutes,
        stdin: String? = null,
        onLine: ((String) -> Unit)? = null,
    ): ProcResult = withContext(Dispatchers.IO) {
        require(argv.isNotEmpty())
        val pb = ProcessBuilder(argv)
        cwd?.let { pb.directory(it) }
        pb.environment().putAll(env)
        val p = try { pb.start() } catch (e: Exception) {
            return@withContext ProcResult(127, "", "çalıştırılamadı: ${argv.first()} (${e.message})")
        }
        if (stdin != null) p.outputStream.use { it.write(stdin.toByteArray(Charsets.UTF_8)) } else p.outputStream.close()
        val out = StringBuilder(); val err = StringBuilder()
        val t1 = drain(p.inputStream, out, onLine)
        val t2 = drain(p.errorStream, err, onLine)
        val finished = p.waitFor(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        if (!finished) kill(p)
        t1.join(2000); t2.join(2000)
        ProcResult(if (finished) p.exitValue() else -1, out.toString(), err.toString(), !finished)
    }

    fun kill(p: Process) {
        p.descendants().forEach { it.destroyForcibly() }
        p.destroyForcibly()
    }

    private fun drain(s: InputStream, sb: StringBuilder, onLine: ((String) -> Unit)?) = thread(isDaemon = true) {
        s.bufferedReader().useLines { lines ->
            for (l in lines) {
                if (sb.length < MAX_BYTES) sb.append(l).append('\n')
                onLine?.invoke(l)
            }
        }
    }
}
