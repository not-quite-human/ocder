package dev.ocder.app.ui

import android.os.Build
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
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
    var confirmUnpair by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppearanceSection(vm, st)

        ExpandableSection("Komutlar", "OpenCode ve GitHub CLI") {
            OutlinedTextField(oc, { oc = it.take(200) }, label = { Text("OpenCode komutu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Termux'ta OpenCode'u hangi komutla çalıştırdığın (ör. opencode ya da bir Termux uyarlamasının yolu).", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(gh, { gh = it.take(200) }, label = { Text("GitHub CLI komutu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = { vm.saveSettings(mapOf("opencodeCmd" to oc.trim(), "ghCmd" to gh.trim())) }) { Text("Kaydet") }
        }
        ExpandableSection("Claude Code ve MCP", "Baş yönetici ve Ocder araçları") { ClaudeCodeSection(vm, st) }
        ExpandableSection("API anahtarları", "Gemini, ChatGPT, Claude API") { KeysSection(vm, st) }
        ExpandableSection("Yönlendirme", "Hangi iş hangi hesaba gider") { RoutingSection(vm, st) }
        ExpandableSection("Kullanım", "Token ve maliyet") { UsageSection(vm, st) }
        ExpandableSection("Daemon ve eşleşme", "Durdur, eşleşmeyi sil, uyarılar") {
            OutlinedButton(onClick = { vm.resetWarnings() }) { Text("Uyarıları yeniden göster") }
            OutlinedButton(onClick = { vm.stopDaemon() }) { Text("Daemon'u durdur") }
            OutlinedButton(onClick = { confirmUnpair = true }) { Text("Eşleşmeyi sil", color = MaterialTheme.colorScheme.error) }
        }
        OcderCard {
            Text("Güvenlik", style = MaterialTheme.typography.titleSmall)
            Text(
                "Daemon sadece 127.0.0.1'i dinler ve her istekte token ister; token Android Keystore ile şifreli saklanır. " +
                    "OpenCode anahtarları OpenCode'un kendi girişinde kalır; Gemini/ChatGPT/Claude anahtarları daemon'da AES-GCM ile şifreli durur ve geri okunamaz. " +
                    "Ajanların riskli komutları onayına düşer.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "Panel ${BuildConfig.VERSION_NAME} · daemon ${st.health?.version ?: "-"} · OpenCode ${st.health?.opencodeVersion ?: "bulunamadı"}",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (confirmUnpair) AlertDialog(
        onDismissRequest = { confirmUnpair = false },
        title = { Text("Eşleşme silinsin mi?") },
        text = { Text("Panel daemon'dan ayrılır ve kurulum ekranına döner. Hesaplar ve görevler daemon'da kalır; yeniden bağlanınca geri gelir.") },
        confirmButton = { TextButton(onClick = { confirmUnpair = false; vm.unpair() }) { Text("Sil") } },
        dismissButton = { TextButton(onClick = { confirmUnpair = false }) { Text("Vazgeç") } },
    )
}

/** Tema, dinamik renk ve ekran görüntüsü engeli: hepsi panelde saklanır, daemon'a gitmez. */
@Composable
private fun AppearanceSection(vm: OcderViewModel, st: UiState) {
    OcderCard {
        Text("Görünüm", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m ->
                FilterChip(
                    selected = st.themeMode == m, onClick = { vm.setThemeMode(m) },
                    label = { Text(m.label, maxLines = 1) },
                    leadingIcon = if (st.themeMode == m) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) } } else null,
                )
            }
        }
        Text("Koyu tema saf siyahtır; AMOLED ekranlarda pil dostudur.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SwitchRow(
            "Duvar kâğıdı renkleri", "Renkleri telefonunun temasından al (zemin yine siyah kalır).", st.dynamicColor, vm::setDynamicColor,
        )
        SwitchRow("Ekran görüntüsünü engelle", "Ocder ekranları ekran görüntüsünde ve son uygulamalarda görünmez.", st.secureScreen, vm::setSecureScreen)
    }
}

@Composable
private fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** 3.2-3.4 Claude Code: komut, baş yönetici seçimi ve Ocder MCP sunucusunu Claude Code'a ekleme. */
@Composable
private fun ClaudeCodeSection(vm: OcderViewModel, st: UiState) {
    val ctx = LocalContext.current
    var cmd by remember(st.settings) { mutableStateOf(st.settings["claudeCmd"]?.ifBlank { null } ?: "claude") }
    val manager = st.settings["managerAgentId"].orEmpty()
    var pickOpen by remember { mutableStateOf(false) }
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
