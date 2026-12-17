package dev.ocder.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.ocder.app.BuildConfig
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext

@Composable
fun SettingsScreen(vm: OcderViewModel, st: UiState) {
    LaunchedEffect(Unit) { vm.loadSettings() }
    var oc by remember(st.settings) { mutableStateOf(st.settings["opencodeCmd"] ?: "opencode") }
    var gh by remember(st.settings) { mutableStateOf(st.settings["ghCmd"] ?: "gh") }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Ayarlar", style = MaterialTheme.typography.titleLarge)
        Text("Panel ${BuildConfig.VERSION_NAME} · daemon ${st.health?.version ?: "-"} · OpenCode ${st.health?.opencodeVersion ?: "bulunamadı"}", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(oc, { oc = it.take(200) }, label = { Text("OpenCode komutu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Termux'ta OpenCode'u hangi komutla çalıştırdığın (ör. opencode ya da bir Termux uyarlamasının yolu).", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(gh, { gh = it.take(200) }, label = { Text("GitHub CLI komutu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = { vm.saveSettings(mapOf("opencodeCmd" to oc.trim(), "ghCmd" to gh.trim())) }) { Text("Kaydet") }
        HorizontalDivider()
        ClaudeCodeSection(vm, st)
        HorizontalDivider()
        KeysSection(vm, st)
        HorizontalDivider()
        RoutingSection(vm, st)
        HorizontalDivider()
        UsageSection(vm, st)
        HorizontalDivider()
        OutlinedButton(onClick = { vm.resetWarnings() }) { Text("Uyarıları yeniden göster") }
        OutlinedButton(onClick = { vm.stopDaemon() }) { Text("Daemon'u durdur") }
        OutlinedButton(onClick = { vm.unpair() }) { Text("Eşleşmeyi sil") }
        Text(
            "Güvenlik: daemon sadece 127.0.0.1'i dinler ve her istekte token ister; token Android Keystore ile şifreli saklanır. " +
                "OpenCode anahtarları OpenCode'un kendi girişinde kalır; Gemini/ChatGPT/Claude anahtarları daemon'da AES-GCM ile şifreli durur ve geri okunamaz. " +
                "Ajanların riskli komutları onayına düşer.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** 3.2-3.4 Claude Code: komut, baş yönetici seçimi ve Ocder MCP sunucusunu Claude Code'a ekleme. */
@Composable
private fun ClaudeCodeSection(vm: OcderViewModel, st: UiState) {
    val ctx = LocalContext.current
    var cmd by remember(st.settings) { mutableStateOf(st.settings["claudeCmd"]?.ifBlank { null } ?: "claude") }
    val manager = st.settings["managerAgentId"].orEmpty()
    var pickOpen by remember { mutableStateOf(false) }
    Text("Claude Code ve MCP", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(cmd, { cmd = it.take(200) }, label = { Text("Claude Code komutu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Button(onClick = { vm.saveSettings(mapOf("claudeCmd" to cmd.trim())) }) { Text("Komutu kaydet") }
    Text(
        "Claude Code hesabı eklemek için Hesaplar > + ile sağlayıcı olarak \"Claude Code\" seç, sonra hesapta \"Termux'ta giriş yap\".",
        style = MaterialTheme.typography.bodySmall,
    )
    Box {
        TextButton(onClick = { pickOpen = true }) {
            Text("Baş yönetici: " + (st.agents.firstOrNull { it.id == manager }?.name ?: "yok"))
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = pickOpen, onDismissRequest = { pickOpen = false }) {
            DropdownMenuItem(text = { Text("yok") }, onClick = { pickOpen = false; vm.saveSettings(mapOf("managerAgentId" to "")) })
            st.agents.forEach { a ->
                DropdownMenuItem(text = { Text("${a.name} (${kindLabel(a.kind)})") }, onClick = { pickOpen = false; vm.saveSettings(mapOf("managerAgentId" to a.id)) })
            }
        }
    }
    Text(
        "Baş yönetici hedefleri planlar, takılan görevleri devralır ve MCP araçlarıyla panoyu yönetir. Tercihen bir Claude Code hesabı seç.",
        style = MaterialTheme.typography.bodySmall,
    )
    val mcp = st.mcp
    if (mcp == null) Text("MCP bilgisi alınamadı.", style = MaterialTheme.typography.bodySmall)
    else {
        Text("MCP adresi: ${mcp.url}", style = MaterialTheme.typography.bodySmall)
        Text(
            "Claude Code'a Ocder araçlarını eklemek için bu komutu Termux'ta bir kez çalıştır. Komut, MCP erişim anahtarını içerir; başkasıyla paylaşma.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(onClick = {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ocder mcp", mcp.addCommand))
            vm.say("Komut kopyalandı.")
        }) { Text("MCP ekleme komutunu kopyala") }
    }
}
