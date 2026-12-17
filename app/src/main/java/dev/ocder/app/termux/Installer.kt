package dev.ocder.app.termux

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/**
 * Termux tarafı kurulum, başlatma ve eşleştirme. Betikler ve daemon JAR'ı APK'nın assets klasöründedir;
 * kurulum için hiçbir şey GitHub'dan indirilmez.
 */
class Installer(private val ctx: Context) {
    private fun asset(name: String) = ctx.assets.open(name).bufferedReader().use { it.readText() }

    fun termuxInstalled() = Termux.installed(ctx)
    fun permissionGranted() = ContextCompat.checkSelfPermission(ctx, Termux.PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Gömülü JAR'ı 127.0.0.1 üzerinden Termux'a verir; betik SHA-256'yı doğrulayıp kurar. */
    suspend fun install(): TermuxResult = serveJar("install.sh", "ocder-install", 30 * 60_000L)

    /**
     * Yalnızca daemon JAR'ını APK'daki sürümle değiştirir (paket kurmaz, ~/.ocder'daki veriye dokunmaz).
     * Uygulama güncellenip Termux'ta eski daemon kaldığında kendiliğinden çalışır; ardından [start] eski süreci kapatır.
     */
    suspend fun upgrade(): TermuxResult = serveJar("upgrade.sh", "ocder-upgrade", 5 * 60_000L)

    private suspend fun serveJar(script: String, name: String, timeoutMs: Long): TermuxResult = withContext(Dispatchers.IO) {
        val (sha, size) = runCatching { digest() }.getOrElse {
            return@withContext TermuxResult("", "", -1, "Daemon bu APK'da bulunamadı (${it.message}).")
        }
        JarServer({ ctx.assets.open(DAEMON_ASSET) }, size).use { srv ->
            Termux.script(ctx, asset(script), name, srv.url, sha, timeoutMs = timeoutMs)
        }
    }

    private fun digest(): Pair<String, Long> {
        val md = MessageDigest.getInstance("SHA-256")
        var n = 0L
        ctx.assets.open(DAEMON_ASSET).use { inp ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = inp.read(buf)
                if (r < 0) break
                md.update(buf, 0, r); n += r
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) } to n
    }

    suspend fun start() = Termux.script(ctx, asset("start.sh"), "ocder-start", timeoutMs = 60_000L)
    suspend fun stop() = Termux.script(ctx, asset("stop.sh"), "ocder-stop", timeoutMs = 30_000L)

    /** Daemon token'ını alır (sadece Termux'un sonuç kanalıyla gelir). */
    suspend fun pair(): Result<String> {
        val r = Termux.script(ctx, asset("pair.sh"), "ocder-pair", timeoutMs = 60_000L)
        // Java bazen çıktıya uyarı satırları ekler: anahtar biçimine uyan son satırı al.
        val token = r.stdout.lines().map { it.trim() }.lastOrNull { it.matches(TOKEN) }
        return if (r.ok && token != null) Result.success(token)
        else Result.failure(IllegalStateException(r.error ?: r.stderr.ifBlank { "eşleştirme başarısız" }))
    }

    fun openAccount(mode: String, accountId: String, opencodeCmd: String): String? =
        Termux.openSession(ctx, asset("account.sh"), "ocder-account", mode, accountId, opencodeCmd)

    private companion object {
        const val DAEMON_ASSET = "ocder-daemon.jar"
        val TOKEN = Regex("^[A-Za-z0-9_-]{40,}$")
    }
}
