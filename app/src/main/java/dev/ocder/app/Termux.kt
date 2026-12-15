package dev.ocder.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class TermuxResult(
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val error: String?
)

/** Termux RUN_COMMAND köprüsü. Termux'ta `allow-external-apps=true` gerekir. */
object Termux {
    const val PKG = "com.termux"
    private const val HOME = "/data/data/com.termux/files/home"
    private const val BASH = "/data/data/com.termux/files/usr/bin/bash"

    private val pending = ConcurrentHashMap<Int, CompletableDeferred<TermuxResult>>()
    private val counter = AtomicInteger(100)

    fun installed(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PKG, 0); true
    } catch (e: Exception) {
        false
    }

    fun deliver(id: Int, r: TermuxResult) {
        pending.remove(id)?.complete(r)
    }

    private fun buildIntent(args: List<String>, background: Boolean, pi: PendingIntent?): Intent =
        Intent("com.termux.RUN_COMMAND").apply {
            setClassName(PKG, "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", BASH)
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", args.toTypedArray())
            putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME)
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", background)
            if (!background) putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            if (pi != null) putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pi)
        }

    /** Arka planda çalıştırır, stdout/stderr ile birlikte sonucu bekler. */
    suspend fun exec(ctx: Context, args: List<String>, timeoutMs: Long = 30 * 60_000L): TermuxResult {
        if (!installed(ctx)) return TermuxResult("", "", -1, "Termux yüklü değil.")
        val id = counter.incrementAndGet()
        val d = CompletableDeferred<TermuxResult>()
        pending[id] = d
        val resultIntent = Intent(ctx, TermuxResultReceiver::class.java).putExtra("ocder_id", id)
        val pi = PendingIntent.getBroadcast(
            ctx, id, resultIntent,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE
        )
        try {
            ctx.startForegroundService(buildIntent(args, true, pi))
        } catch (e: Exception) {
            pending.remove(id)
            return TermuxResult(
                "", "", -1,
                "Termux'a ulaşılamadı (${e.message}). RUN_COMMAND iznini ve ~/.termux/termux.properties içindeki allow-external-apps=true ayarını kontrol et."
            )
        }
        val r = withTimeoutOrNull(timeoutMs) { d.await() }
        if (r == null) {
            pending.remove(id)
            return TermuxResult("", "", -1, "Zaman aşımı.")
        }
        return r
    }

    /** Termux'ta görünür (etkileşimli) bir oturum açar. */
    fun openSession(ctx: Context, args: List<String>): String? {
        if (!installed(ctx)) return "Termux yüklü değil."
        return try {
            ctx.startForegroundService(buildIntent(args, false, null))
            ctx.packageManager.getLaunchIntentForPackage(PKG)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(it)
            }
            null
        } catch (e: Exception) {
            "Termux oturumu açılamadı: ${e.message}"
        }
    }
}

class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("ocder_id", -1)
        val b = intent.getBundleExtra("result")
        val err = if (b == null) "Termux sonuç döndürmedi." else b.getString("errmsg")?.takeIf { it.isNotBlank() }
        Termux.deliver(
            id,
            TermuxResult(
                stdout = b?.getString("stdout") ?: "",
                stderr = b?.getString("stderr") ?: "",
                exitCode = b?.getInt("exitCode", -1) ?: -1,
                error = err
            )
        )
    }
}
