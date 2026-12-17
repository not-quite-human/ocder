package dev.ocder.app.notify

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dev.ocder.app.ocder
import dev.ocder.app.termux.Installer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Uygulama kapalıyken de onay isteklerini ve uyarıları bildirim olarak gösterebilmek için
 * daemon'un olay akışını izler. İş yürütmez; işler Termux'taki daemon'dadır.
 */
class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notifier.channels(this)
        val n = NotificationCompat.Builder(this, Notifier.CH_WATCH)
            .setSmallIcon(dev.ocder.app.R.drawable.ic_notification).setColor(0xFF3CCB7F.toInt())
            .setContentTitle("Ocder izliyor").setContentText("Onay istekleri ve uyarılar için")
            .setOngoing(true).build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, n, type)
        if (scope.coroutineContext[kotlinx.coroutines.Job]?.children?.any() != true) scope.launch { watch() }
        return START_STICKY
    }

    private suspend fun watch() {
        var last: Long? = ocder.prefs.getLong("lastSeq", -1).takeIf { it >= 0 }
        while (scope.isActive) {
            runCatching {
                ocder.client.events(last).collect { e ->
                    last = e.seq
                    ocder.prefs.edit().putLong("lastSeq", e.seq).apply()
                    Notifier.onEvent(this, e)
                }
            }
            keepAlive()
            delay(5_000)
        }
    }

    private var failures = 0
    private var lastStart = 0L

    /** Daemon art arda yanıt vermezse Termux'ta yeniden başlatır (2 dakikada en çok bir kez). */
    private suspend fun keepAlive() {
        if (runCatching { ocder.client.health() }.isSuccess) { failures = 0; return }
        failures++
        val installer = Installer(this)
        val now = System.currentTimeMillis()
        if (failures < 2 || now - lastStart < 120_000 || !ocder.hasToken() || !installer.permissionGranted()) return
        lastStart = now
        runCatching { installer.start() }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        fun start(ctx: Context) = runCatching { ctx.startForegroundService(Intent(ctx, WatchService::class.java)) }
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, WatchService::class.java))
    }
}
