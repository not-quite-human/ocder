package dev.ocder.app.termux

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class TermuxResult(val stdout: String, val stderr: String, val exitCode: Int, val error: String?) {
    val ok get() = error == null && exitCode == 0
}

/**
 * Termux RUN_COMMAND köprüsü. Termux'ta `allow-external-apps=true` ve Ocder'a
 * "Termux: komut çalıştır" izni gerekir. Sonuçlar tek kullanımlık rastgele nonce ile eşleştirilir.
 */
object Termux {
    const val PKG = "com.termux"
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    private const val HOME = "/data/data/com.termux/files/home"
    private const val BASH = "/data/data/com.termux/files/usr/bin/bash"

    private class Pending(val nonce: String, val result: CompletableDeferred<TermuxResult>)
    private val pending = ConcurrentHashMap<Int, Pending>()
    private val counter = AtomicInteger(1000)
    private val rnd = SecureRandom()

    fun installed(ctx: Context): Boolean = runCatching { ctx.packageManager.getPackageInfo(PKG, 0); true }.getOrDefault(false)

    internal fun deliver(id: Int, nonce: String?, r: TermuxResult) {
        val p = pending[id] ?: return
        if (p.nonce != nonce) return
        pending.remove(id)
        p.result.complete(r)
    }

    private fun intent(args: List<String>, background: Boolean, pi: PendingIntent?): Intent =
        Intent("com.termux.RUN_COMMAND").apply {
            setClassName(PKG, "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", BASH)
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", args.toTypedArray())
            putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME)
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", background)
            if (!background) putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            if (pi != null) putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pi)
        }

    /** `bash -c <script> <name> <args...>` olarak arka planda çalıştırır ve sonucu bekler. */
    suspend fun script(ctx: Context, script: String, name: String, vararg args: String, timeoutMs: Long = 5 * 60_000L): TermuxResult =
        exec(ctx, listOf("-c", script, name) + args, timeoutMs)

    suspend fun exec(ctx: Context, args: List<String>, timeoutMs: Long): TermuxResult {
        if (!installed(ctx)) return TermuxResult("", "", -1, "Termux yüklü değil.")
        val id = counter.incrementAndGet()
        val nonce = ByteArray(16).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val d = CompletableDeferred<TermuxResult>()
        pending[id] = Pending(nonce, d)
        val resultIntent = Intent(ctx, TermuxResultReceiver::class.java).putExtra("ocder_id", id).putExtra("ocder_nonce", nonce)
        // Termux sonucu bu PendingIntent'e eklemek zorunda olduğu için MUTABLE; hedef açık bileşen.
        val pi = PendingIntent.getBroadcast(ctx, id, resultIntent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE)
        try {
            ctx.startForegroundService(intent(args, true, pi))
        } catch (e: Exception) {
            pending.remove(id)
            return TermuxResult("", "", -1, "Termux'a ulaşılamadı (${e.message}). İzni ve allow-external-apps ayarını kontrol et.")
        }
        return withTimeoutOrNull(timeoutMs) { d.await() } ?: run { pending.remove(id); TermuxResult("", "", -1, "Zaman aşımı.") }
    }

    /** Termux'ta görünür (etkileşimli) bir oturum açar ve Termux'u öne getirir. */
    fun openSession(ctx: Context, script: String, name: String, vararg args: String): String? {
        if (!installed(ctx)) return "Termux yüklü değil."
        return try {
            ctx.startForegroundService(intent(listOf("-c", script, name) + args, false, null))
            ctx.packageManager.getLaunchIntentForPackage(PKG)?.let { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(it) }
            null
        } catch (e: Exception) {
            "Termux oturumu açılamadı: ${e.message}"
        }
    }
}

class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val b = intent.getBundleExtra("result")
        Termux.deliver(
            intent.getIntExtra("ocder_id", -1),
            intent.getStringExtra("ocder_nonce"),
            TermuxResult(
                stdout = b?.getString("stdout") ?: "",
                stderr = b?.getString("stderr") ?: "",
                exitCode = b?.getInt("exitCode", -1) ?: -1,
                error = if (b == null) "Termux sonuç döndürmedi." else b.getString("errmsg")?.takeIf { it.isNotBlank() },
            ),
        )
    }
}
