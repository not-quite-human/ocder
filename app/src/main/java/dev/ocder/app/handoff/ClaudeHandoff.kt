package dev.ocder.app.handoff

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dev.ocder.shared.HandoffDto

data class ShareTarget(val packageName: String, val label: String)

/**
 * Görevin devir paketini telefondaki bir Claude uygulamasına gönderir (ACTION_SEND, text/plain).
 * Hedef uygulama paylaşımı kabul etmezse metin panoya kopyalanır ve uygulama açılır.
 */
object ClaudeHandoff {
    fun targets(ctx: Context): List<ShareTarget> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_SEND).setType("text/plain")
        return pm.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY)
            .map { ShareTarget(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .distinctBy { it.packageName }
            .filter { it.packageName != ctx.packageName }
            .sortedWith(compareByDescending<ShareTarget> { it.label.contains("Claude", true) }.thenBy { it.label })
    }

    /** null dönerse gönderildi; aksi halde kullanıcıya gösterilecek açıklama. */
    fun send(ctx: Context, target: String?, h: HandoffDto): String? {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, h.title).putExtra(Intent.EXTRA_TEXT, h.body)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (target != null) send.setPackage(target)
        return try {
            if (target == null) ctx.startActivity(Intent.createChooser(send, "Claude'a gönder").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else ctx.startActivity(send)
            null
        } catch (_: Exception) {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(h.title, h.body))
            target?.let { ctx.packageManager.getLaunchIntentForPackage(it) }?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "Uygulama paylaşımı kabul etmedi; metin panoya kopyalandı."
        }
    }
}
