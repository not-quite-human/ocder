package dev.ocder.app.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.ocder.app.MainActivity
import dev.ocder.shared.EventDto
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

object Notifier {
    const val CH_ALERTS = "ocder.alerts"
    const val CH_WATCH = "ocder.watch"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_ALERTS, "Onaylar ve uyarılar", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_WATCH, "Arka plan izleme", NotificationManager.IMPORTANCE_MIN))
    }

    private fun canPost(ctx: Context) =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun open(ctx: Context, taskId: String? = null): PendingIntent =
        PendingIntent.getActivity(ctx, (taskId ?: "main").hashCode(),
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("taskId", taskId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun action(ctx: Context, approvalId: String, allow: Boolean): PendingIntent =
        PendingIntent.getBroadcast(ctx, (approvalId + allow).hashCode(),
            Intent(ctx, ApprovalActionReceiver::class.java).putExtra("id", approvalId).putExtra("allow", allow),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Olaydan kullanıcıya bildirim üretir (gerekenler için). */
    fun onEvent(ctx: Context, e: EventDto) {
        if (!canPost(ctx)) return
        fun s(k: String) = e.payload[k]?.jsonPrimitive?.contentOrNull
        val nm = NotificationManagerCompat.from(ctx)
        val b = NotificationCompat.Builder(ctx, CH_ALERTS).setSmallIcon(dev.ocder.app.R.drawable.ic_notification).setColor(0xFF3CCB7F.toInt()).setAutoCancel(true)
        try {
            when (e.type) {
                "approval.requested" -> {
                    val id = s("id") ?: return
                    nm.notify(id.hashCode(), b.setContentTitle("Onay gerekiyor: ${s("kind")}")
                        .setContentText(s("detail")).setStyle(NotificationCompat.BigTextStyle().bigText(s("detail")))
                        .setContentIntent(open(ctx, s("taskId")))
                        .addAction(0, "İzin ver", action(ctx, id, true))
                        .addAction(0, "Reddet", action(ctx, id, false)).build())
                }
                "approval.resolved" -> s("id")?.let { nm.cancel(it.hashCode()) }
                "notify" -> nm.notify(e.seq.toInt(), b.setContentTitle("Ocder").setContentText(s("text"))
                    .setContentIntent(open(ctx, s("taskId"))).build())
                "github.login" -> nm.notify(("gh" + s("id")).hashCode(), b.setContentTitle("GitHub giriş kodu: ${s("code")}")
                    .setContentText("github.com/login/device adresinde bu kodu gir").setContentIntent(open(ctx)).build())
                "github.active" -> nm.cancel(("gh" + s("id")).hashCode())
            }
        } catch (_: SecurityException) { }
    }
}
