package dev.ocder.app.termux

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dev.ocder.app.BuildConfig

/** Termux tarafı kurulum, başlatma ve eşleştirme. Betikler APK'nın assets klasöründedir. */
class Installer(private val ctx: Context) {
    private fun asset(name: String) = ctx.assets.open(name).bufferedReader().use { it.readText() }

    fun termuxInstalled() = Termux.installed(ctx)
    fun permissionGranted() = ContextCompat.checkSelfPermission(ctx, Termux.PERMISSION) == PackageManager.PERMISSION_GRANTED
    val canInstallFromRelease get() = BuildConfig.DAEMON_SHA256.length == 64

    suspend fun install(): TermuxResult {
        if (!canInstallFromRelease) return TermuxResult("", "", -1, "Bu derlemede daemon özeti yok (yerel derleme). Release APK'sını kullan.")
        return Termux.script(ctx, asset("install.sh"), "ocder-install", BuildConfig.DAEMON_URL, BuildConfig.DAEMON_SHA256, timeoutMs = 30 * 60_000L)
    }

    suspend fun start() = Termux.script(ctx, asset("start.sh"), "ocder-start", timeoutMs = 60_000L)
    suspend fun stop() = Termux.script(ctx, asset("stop.sh"), "ocder-stop", timeoutMs = 30_000L)

    /** Daemon token'ını alır (sadece Termux'un sonuç kanalıyla gelir). */
    suspend fun pair(): Result<String> {
        val r = Termux.script(ctx, asset("pair.sh"), "ocder-pair", timeoutMs = 60_000L)
        val token = r.stdout.trim()
        return if (r.ok && token.matches(Regex("^[A-Za-z0-9_-]{40,}$"))) Result.success(token)
        else Result.failure(IllegalStateException(r.error ?: r.stderr.ifBlank { "eşleştirme başarısız" }))
    }

    fun openAccount(mode: String, accountId: String, opencodeCmd: String): String? =
        Termux.openSession(ctx, asset("account.sh"), "ocder-account", mode, accountId, opencodeCmd)
}
