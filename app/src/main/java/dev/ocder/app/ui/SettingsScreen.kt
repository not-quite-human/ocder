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
