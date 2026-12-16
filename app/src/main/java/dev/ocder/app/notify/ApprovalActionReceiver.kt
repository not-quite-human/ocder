package dev.ocder.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import dev.ocder.app.ocder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Bildirimdeki "İzin ver / Reddet" düğmeleri. Sadece uygulamanın kendi PendingIntent'leri tetikler. */
class ApprovalActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val allow = intent.getBooleanExtra("allow", false)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runCatching { context.ocder.client.decide(id, allow) }
                NotificationManagerCompat.from(context).cancel(id.hashCode())
            } finally { pending.finish() }
        }
    }
}
