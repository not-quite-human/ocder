package dev.ocder.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.ocder.app.termux.Termux

private const val ALLOW_CMD =
    "mkdir -p ~/.termux && grep -q '^allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || " +
        "echo 'allow-external-apps=true' >> ~/.termux/termux.properties; termux-reload-settings"

/** Bağlantı kurulana kadar gösterilen kurulum sihirbazı. Her adım bir öncekine bağlıdır. */
@Composable
fun SetupScreen(vm: OcderViewModel, st: UiState, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.check() }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Ocder kurulumu", style = MaterialTheme.typography.headlineSmall)
        Text("Ajanlar telefonundaki Termux'ta çalışır. Ocder sadece onları yöneten paneldir.", style = MaterialTheme.typography.bodyMedium)
        st.busy?.let { Text(it); LinearProgressIndicator(Modifier.fillMaxWidth()) }

        Step("1. Termux", done = st.conn != Conn.NO_TERMUX) {
            Text("Termux'u F-Droid'den ya da GitHub sürümünden kur (Play Store sürümü eskidir ve çalışmaz).")
            Button(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/"))) }) { Text("F-Droid'de aç") }
        }
        Step("2. Dış uygulamalara izin ver", done = st.conn.ordinal > Conn.NO_PERMISSION.ordinal) {
            Text("Termux'u aç, aşağıdaki satırı yapıştırıp çalıştır. Bu, sadece izin verdiğin uygulamaların Termux'ta komut çalıştırmasını sağlar.")
            SelectionContainer { Text(ALLOW_CMD, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            OutlinedButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("termux", ALLOW_CMD))
                ctx.packageManager.getLaunchIntentForPackage(Termux.PKG)?.let { ctx.startActivity(it) }
            }) { Text("Kopyala ve Termux'u aç") }
            Button(enabled = st.conn == Conn.NO_PERMISSION, onClick = { perm.launch(Termux.PERMISSION) }) { Text("Ocder'a izin ver") }
        }
        Step("3. Daemon'u kur ve eşleştir", done = st.conn == Conn.ONLINE) {
            Text(
                "Java, git ve gh Termux'a kurulur; daemon bu sürümün GitHub Release'inden indirilip SHA-256 özeti doğrulanır. " +
                    "OpenCode da (resmî sürüm, SHA-512 doğrulamalı) glibc-runner ile çalışacak şekilde kurulur; istersen Ayarlar'dan başka bir komut verebilirsin."
            )
            Button(enabled = st.busy == null && st.conn.ordinal >= Conn.NOT_PAIRED.ordinal, onClick = { vm.install() }) { Text("Kur") }
            OutlinedButton(enabled = st.busy == null && st.conn.ordinal >= Conn.NOT_PAIRED.ordinal, onClick = { vm.startDaemonAndPair() }) {
                Text(if (st.conn == Conn.OFFLINE) "Daemon'u başlat" else "Zaten kurulu: başlat ve eşleştir")
            }
            if (st.conn == Conn.OFFLINE) {
                Text("Daemon çalışmıyor; Ocder onu kendisi yeniden başlatmayı deniyor. Olmazsa sebebi aşağıdaki kayıtta yazar.", color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { vm.unpair() }) { Text("Eşleşmeyi sil") }
            }
        }
        OutlinedButton(onClick = { vm.check() }) { Text("Yeniden kontrol et") }
        if (st.log.isNotBlank()) Card { SelectionContainer { Text(st.log, Modifier.padding(8.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) } }
    }
}

@Composable
private fun Step(title: String, done: Boolean, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text((if (done) "✓ " else "") + title, style = MaterialTheme.typography.titleMedium)
            if (!done) content()
        }
    }
}
