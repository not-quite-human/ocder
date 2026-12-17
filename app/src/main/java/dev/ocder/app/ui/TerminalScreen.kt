package dev.ocder.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

/**
 * Seçili hesabın çalışma alanında tek seferlik komut çalıştırır (Termux benzeri).
 * Uzun/etkileşimli işler için gerçek Termux oturumu açılır.
 */
@Composable
fun TerminalScreen(vm: OcderViewModel, st: UiState) {
    val a = st.agents.firstOrNull { it.id == st.selectedAgent }
    if (a == null) { EmptyState(Icons.Default.Build, "Önce bir hesap seç", "Terminal, seçili hesabın çalışma alanında komut çalıştırır."); return }
    var cmd by remember(a.id) { mutableStateOf("") }
    val lines = st.terminal[a.id].orEmpty()
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.animateScrollToItem(lines.size - 1) }
    fun send() { if (cmd.isNotBlank()) { vm.exec(a.id, cmd.trim()); cmd = "" } }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${a.name} · ${st.workspaces.firstOrNull { it.id == a.workspaceId }?.name ?: "~/.ocder"}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = { vm.clearTerminal(a.id) }) { Text("Temizle") }
            TextButton(onClick = { vm.shellInTermux(a.id) }) { Text("Termux'ta aç") }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, MaterialTheme.shapes.medium).padding(10.dp),
            state = list, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (lines.isEmpty()) item {
                Text("Henüz komut yok. Aşağıdan bir hazır komuta dokunabilirsin.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(lines) { l ->
                SelectionContainer {
                    Column(Modifier.horizontalScroll(rememberScrollState())) {
                        Text("$ ${l.command}", fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                        Text(l.output, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        if (l.exitCode != 0) Text("[çıkış ${l.exitCode}]", fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            quickCommands.forEach { c -> AssistChip(onClick = { cmd = c }, label = { Text(c, fontFamily = FontFamily.Monospace) }) }
        }
        OutlinedTextField(
            cmd, { cmd = it }, Modifier.fillMaxWidth(), singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            placeholder = { Text("komut (ör. git status)") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            trailingIcon = { IconButton(enabled = cmd.isNotBlank(), onClick = ::send) { Icon(Icons.Default.PlayArrow, "Çalıştır") } },
        )
        Text("Çıktıdaki anahtarlar otomatik maskelenir.", style = MaterialTheme.typography.labelSmall)
    }
}
