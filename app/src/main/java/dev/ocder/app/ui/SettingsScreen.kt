package dev.ocder.app.ui

import android.os.Build
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
        ExpandableSection("Otonom mod", autonomySummary(st.autonomy)) { AutonomySection(vm, st) }

        ExpandableSection("Komutlar", "OpenCode ve GitHub CLI") {
            FormField(oc, { oc = it.take(200) }, "OpenCode komutu", infoTitle = "OpenCode komutu",
                info = "Termux'ta OpenCode'u hangi komutla çalıştırdığın: ör. opencode ya da bir Termux uyarlamasının yolu.")
            FormField(gh, { gh = it.take(200) }, "GitHub CLI komutu", infoTitle = "GitHub CLI komutu",
                info = "Termux'ta GitHub CLI'ı çalıştıran komut. Genellikle gh.")
            Button(shape = MaterialTheme.shapes.small, onClick = { vm.saveSettings(mapOf("opencodeCmd" to oc.trim(), "ghCmd" to gh.trim())) }) { Text("Kaydet") }
        }
        ExpandableSection("Claude Code ve MCP", "Baş yönetici ve Ocder araçları") { ClaudeCodeSection(vm, st) }
        ExpandableSection("Ortak kurallar", "Bütün yapay zekâlara ve projelere") { RulesSection(vm, st) }
        ExpandableSection("API anahtarları", "Gemini, ChatGPT, Claude API") { KeysSection(vm, st) }
        ExpandableSection("Yönlendirme", "Hangi iş hangi hesaba gider") { RoutingSection(vm, st) }
        ExpandableSection("Kullanım", "Token ve maliyet") { UsageSection(vm, st) }
        ExpandableSection("Daemon ve eşleşme", "Durdur, eşleşmeyi sil, uyarılar") {
            OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { vm.resetWarnings() }) { Text("Uyarıları yeniden göster") }
            OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { vm.stopDaemon() }) { Text("Daemon'u durdur") }
            OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { confirmUnpair = true }) { Text("Eşleşmeyi sil", color = MaterialTheme.colorScheme.error) }
        }
        OcderCard {
            TitleWithInfo(
                "Güvenlik", "Güvenlik", style = MaterialTheme.typography.titleMedium, info =
                "Daemon sadece 127.0.0.1'i dinler ve her istekte token ister; token Android Keystore ile şifreli saklanır. " +
                    "OpenCode anahtarları OpenCode'un kendi girişinde kalır; Gemini/ChatGPT/Claude anahtarları daemon'da AES-GCM ile şifreli durur ve geri okunamaz. " +
                    "Ajanların riskli komutları onayına düşer.",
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

/** Otonom mod: açıkken soru yok, ajanlar yalnızca seçilen depolarda çalışır. */
@Composable
private fun AutonomySection(vm: OcderViewModel, st: UiState) {
    val a = st.autonomy ?: dev.ocder.shared.AutonomyDto()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(a.enabled, enabled = a.enabled || canEnableAutonomy(a), role = Role.Switch) { vm.saveAutonomy(a.copy(enabled = it)) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Otonom mod", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false))
        InfoButton(
            "Otonom mod",
            "Açıkken Ocder sana izin, plan onayı ya da soru sormaz. Planlar kendiliğinden onaylanır; takılan görevi önce yönetici ya da " +
                "koordinatör yanıtlar, o da yanıtlayamazsa görevli kendi kararını verir. Ajanlar bilgi için web'e (ör. Wikipedia) bakabilir.\n\n" +
                "Sınır: yalnızca aşağıda seçtiğin depolarda çalışır. Başka her depoda ve klasörde her işlem reddedilir. Depo dışına yazma, " +
                "push, curl/wget, paket kurma, sudo ve benzeri komutlar otonom modda hiç çalışmaz.",
        )
        Spacer(Modifier.weight(1f))
        Switch(checked = a.enabled, onCheckedChange = null, enabled = a.enabled || canEnableAutonomy(a))
    }
    Text("İzin verilen depolar", style = MaterialTheme.typography.titleSmall)
    if (st.workspaces.isEmpty()) Text("Önce Depolar'dan bir çalışma alanı ekle.", style = MaterialTheme.typography.bodySmall)
    st.workspaces.forEach { w ->
        val on = w.id in a.workspaceIds
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Checkbox) { vm.saveAutonomy(toggleAutonomyRepo(a, w.id)) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(w.repo ?: w.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            androidx.compose.material3.Checkbox(checked = on, onCheckedChange = null)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(shape = MaterialTheme.shapes.small, enabled = a.workspaceIds.isNotEmpty(), onClick = { vm.addSelfImprove(a.workspaceIds) }) {
            Text("Her gece kendini geliştirsin")
        }
        InfoButton(
            "Ortamı geliştir",
            "Seçili her depo için \"Ortamı geliştir\" otomasyonu kurulur. Her gece 03.00'te koordinatör senin son mesajlarına bakar, " +
                "bu depoda yapılacak en faydalı 1-3 geliştirmeyi planlar ve görevliler yapar. Plan beklemeden onaylanır. " +
                "Saati ve istemi Otomasyon ekranından değiştirebilir, kapatabilirsin.",
        )
    }
}

/** Tema, dinamik renk ve ekran görüntüsü engeli: hepsi panelde saklanır, daemon'a gitmez. */
@Composable
private fun AppearanceSection(vm: OcderViewModel, st: UiState) {
    OcderCard {
        TitleWithInfo("Görünüm", "Koyu tema", "Koyu tema saf siyahtır; AMOLED ekranlarda pil dostudur.", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m ->
                FilterChip(
                    selected = st.themeMode == m, onClick = { vm.setThemeMode(m) },
                    label = { Text(m.label, maxLines = 1) },
                    leadingIcon = if (st.themeMode == m) { { Icon(OcderIcons.Check, null, Modifier.size(16.dp)) } } else null,
                )
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SwitchRow(
            "Duvar kâğıdı renkleri", "Renkleri telefonunun temasından al (zemin yine siyah kalır).", st.dynamicColor, vm::setDynamicColor,
        )
        SwitchRow("Ekran görüntüsünü engelle", "Ocder ekranları ekran görüntüsünde ve son uygulamalarda görünmez.", st.secureScreen, vm::setSecureScreen)
    }
}

/** Anahtarlı satır: kısa başlık ekranda, açıklaması "i" düğmesinde. Satırın tamamı dokunulabilir. */
@Composable
private fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false))
        InfoButton(title, text)
        Spacer(Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** 3.2-3.4 Claude Code: komut, baş yönetici seçimi ve Ocder MCP sunucusunu Claude Code'a ekleme. */
@Composable
private fun ClaudeCodeSection(vm: OcderViewModel, st: UiState) {
    val ctx = LocalContext.current
    var cmd by remember(st.settings) { mutableStateOf(st.settings["claudeCmd"]?.ifBlank { null } ?: "claude") }
    val manager = st.settings["managerAgentId"].orEmpty()
    var pickOpen by remember { mutableStateOf(false) }
    FormField(
        cmd, { cmd = it.take(200) }, "Claude Code komutu", infoTitle = "Claude Code hesabı",
        info = "Claude Code hesabı eklemek için Hesaplar > + ile sağlayıcı olarak \"Claude Code\" seç, sonra hesapta \"Termux'ta giriş yap\".",
    )
    Button(shape = MaterialTheme.shapes.small, onClick = { vm.saveSettings(mapOf("claudeCmd" to cmd.trim())) }) { Text("Komutu kaydet") }
    Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.weight(1f, fill = false)) {
        TextButton(onClick = { pickOpen = true }) {
            Text("Baş yönetici: " + (st.agents.firstOrNull { it.id == manager }?.name ?: "yok"))
            Icon(OcderIcons.ChevronDown, null)
        }
        DropdownMenu(expanded = pickOpen, onDismissRequest = { pickOpen = false }) {
            DropdownMenuItem(text = { Text("yok") }, onClick = { pickOpen = false; vm.saveSettings(mapOf("managerAgentId" to "")) })
            st.agents.forEach { a ->
                DropdownMenuItem(text = { Text("${a.name} (${kindLabel(a.kind)})") }, onClick = { pickOpen = false; vm.saveSettings(mapOf("managerAgentId" to a.id)) })
            }
        }
    }
        InfoButton("Baş yönetici", "Baş yönetici hedefleri planlar, takılan görevleri devralır ve MCP araçlarıyla panoyu yönetir. Tercihen bir Claude Code hesabı seç.")
    }
    val mcp = st.mcp
    if (mcp == null) Text("MCP bilgisi alınamadı.", style = MaterialTheme.typography.bodySmall)
    else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MCP adresi: ${mcp.url}", style = MaterialTheme.typography.bodySmall.copy(fontFamily = OcderMono), modifier = Modifier.weight(1f))
            InfoButton(
                "MCP ekleme komutu",
                "Claude Code'a Ocder araçlarını eklemek için bu komutu Termux'ta bir kez çalıştır. Komut, MCP erişim anahtarını içerir; başkasıyla paylaşma.",
            )
        }
        OutlinedButton(shape = MaterialTheme.shapes.small, onClick = {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ocder mcp", mcp.addCommand))
            vm.say("Komut kopyalandı.")
        }) { Text("MCP ekleme komutunu kopyala") }
    }
}
