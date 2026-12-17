package dev.ocder.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ocder.app.termux.Termux

const val ALLOW_CMD =
    "mkdir -p ~/.termux && grep -q '^allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || " +
        "echo 'allow-external-apps=true' >> ~/.termux/termux.properties; termux-reload-settings"

private data class SetupStep(val title: String, val text: String)

private val steps = listOf(
    SetupStep("Termux'u kur", "Ajanlar Termux'ta çalışır. F-Droid ya da GitHub sürümünü kur; Play Store sürümü eskidir ve çalışmaz."),
    SetupStep("Termux'ta izni aç", "Kopyaladığın tek satırı Termux'a yapıştırıp Enter'a bas, sonra Ocder'a dön."),
    SetupStep("Kur ve bağla", "Java, git, gh ve OpenCode Termux'a kurulur; indirilenlerin özeti doğrulanır. Birkaç dakika sürebilir."),
    SetupStep("Daemon'u başlat", "Her şey kurulu, yalnızca arka plandaki servis kapalı."),
)

/** Bağlantı kurulana kadar gösterilen kurulum ekranı: her durumda yalnızca bir ana düğme vardır. */
@Composable
fun SetupScreen(vm: OcderViewModel, st: UiState, modifier: Modifier = Modifier, onHelp: () -> Unit = {}) {
    val ctx = LocalContext.current
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.check()
        if (granted) vm.installOrPair()
    }
    val done = setupDone(st.conn)
    val progress by animateFloatAsState(done / 4f, tween(700), label = "setup")
    fun openTermux() { ctx.packageManager.getLaunchIntentForPackage(Termux.PKG)?.let { ctx.startActivity(it) } }
    fun copyAllowCmd() { copyText(ctx, "termux", ALLOW_CMD); vm.markAllowCmdCopied(); openTermux() }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(size = 28.dp, intro = true)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onHelp) { Text("Yardım") }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Ocder'i kuralım", style = MaterialTheme.typography.displaySmall)
            Text("$done/4 adım tamam", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(
            progress = { progress }, modifier = Modifier.fillMaxWidth(),
            trackColor = MaterialTheme.colorScheme.outlineVariant, drawStopIndicator = {}, gapSize = 0.dp,
        )

        steps.forEachIndexed { i, s -> StepRow(i, s, done = i < done, current = i == done) }

        AnimatedVisibility(st.busy != null) {
            OcderCard {
                Text(st.busy.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Termux açık kalsın; bitince burası kendiliğinden ilerler.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Ana düğme: durumdan tek bir sonraki adım çıkar.
        val idle = st.busy == null
        AnimatedContent(st.conn to st.allowCmdCopied, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "primary") { (conn, copied) ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (conn) {
                    Conn.NO_TERMUX -> {
                        PrimaryButton("Termux'u indir (F-Droid)", idle) { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/"))) }
                        Text("Kurduktan sonra Termux'u bir kez açıp kapatman yeter.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Conn.NO_PERMISSION -> {
                        if (!copied) PrimaryButton("Komutu kopyala ve Termux'u aç", idle, ::copyAllowCmd)
                        else PrimaryButton("İzin ver ve kur", idle) { perm.launch(Termux.PERMISSION) }
                        SelectionContainer {
                            Text(
                                ALLOW_CMD, fontFamily = OcderMono, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small).padding(10.dp),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (copied) TextButton(onClick = ::copyAllowCmd) { Text("Komutu tekrar kopyala") }
                            Spacer(Modifier.weight(1f))
                            InfoButton("Bu komut ne yapar?", "Bu satır yalnızca izin verdiğin uygulamaların Termux'ta komut çalıştırmasını açar. Başka bir ayarı değiştirmez.")
                        }
                    }
                    Conn.NOT_PAIRED -> {
                        PrimaryButton("Kur ve bağla", idle) { vm.installOrPair() }
                        TextButton(enabled = idle, onClick = { vm.startDaemonAndPair() }) { Text("Zaten kurulu: yalnızca başlat ve bağla") }
                    }
                    Conn.OFFLINE -> {
                        if (st.authFailed) {
                            Text(
                                "Daemon çalışıyor ama bu uygulamanın anahtarını kabul etmiyor (uygulama yeniden kurulmuş olabilir). Yeniden eşleştirmek daemon'u yeniden başlatır.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            PrimaryButton("Yeniden eşleştir", idle) { vm.startDaemonAndPair() }
                        } else PrimaryButton("Daemon'u başlat", idle) { vm.startDaemonAndPair() }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(enabled = idle, onClick = { vm.installOrPair() }) { Text("Yeniden kur") }
                            TextButton(onClick = { vm.unpair() }) { Text("Eşleşmeyi sil") }
                            Spacer(Modifier.weight(1f))
                            InfoButton("Daemon neden kapalı?", "Ocder daemon'u kendisi de yeniden başlatmayı dener. Olmazsa sebebi aşağıdaki kayıtta yazar.")
                        }
                    }
                    Conn.ONLINE -> PrimaryButton("Bağlandı", false) {}
                }
            }
        }
        OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { vm.recheck() }, enabled = st.busy == null, modifier = Modifier.fillMaxWidth()) { Text("Yeniden kontrol et") }

        if (done >= 1) OcderCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Arka planda kapanmasın", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                InfoButton(
                    "Arka planda kapanmasın",
                    "Bazı telefonlar Termux'u pil tasarrufu için kapatır. Termux'un uygulama bilgisinde pil kullanımını \"Kısıtlanmamış\" yap.",
                )
            }
            TextButton(onClick = {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${Termux.PKG}"))) }
            }) { Text("Termux ayarlarını aç") }
        }

        if (st.log.isNotBlank()) OcderCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Kayıt", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { copyText(ctx, "ocder-log", st.log) }) { Text("Kopyala") }
                TextButton(onClick = { shareText(ctx, "Ocder kurulum kaydı", st.log) }) { Icon(OcderIcons.Share, null); Spacer(Modifier.width(4.dp)); Text("Paylaş") }
            }
            SelectionContainer { Text(st.log, fontFamily = OcderMono, style = MaterialTheme.typography.bodySmall) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(shape = MaterialTheme.shapes.small, onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(text) }
}

@Composable
private fun StepRow(i: Int, s: SetupStep, done: Boolean, current: Boolean) {
    val green = Tone.SUCCESS.color()
    val ring = when { done -> green; current -> MaterialTheme.colorScheme.onSurface; else -> MaterialTheme.colorScheme.outline }
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(if (done) green else Color.Transparent).border(1.5.dp, ring, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(done, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) }, label = "step") { d ->
                if (d) Icon(OcderIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                else Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = ring)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(top = 3.dp)) {
            Text(
                s.title, style = MaterialTheme.typography.titleMedium,
                color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AnimatedVisibility(current) {
                Text(s.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
