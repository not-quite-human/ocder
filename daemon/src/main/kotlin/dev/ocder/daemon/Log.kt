package dev.ocder.daemon

import dev.ocder.shared.mask
import java.io.File
import java.time.Instant

/** Tüm log satırları maskelenir; hiçbir sır diske ya da stderr'e yazılmaz. */
object Log {
    @Volatile private var file: File? = null
    fun init(dir: File) { file = File(dir, "daemon.log") }

    @Synchronized private fun write(level: String, msg: String) {
        val line = "${Instant.now()} $level ${mask(msg)}"
        System.err.println(line)
        file?.let { f ->
            if (f.length() > 5_000_000) f.renameTo(File(f.parentFile, "daemon.log.1"))
            f.appendText(line + "\n")
        }
    }

    fun info(msg: String) = write("INFO", msg)
    fun warn(msg: String) = write("WARN", msg)
    fun error(msg: String, t: Throwable? = null) = write("ERROR", msg + (t?.let { ": ${it::class.simpleName}: ${it.message}" } ?: ""))
}
