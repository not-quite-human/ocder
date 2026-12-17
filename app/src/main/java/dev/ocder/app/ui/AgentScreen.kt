package dev.ocder.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import dev.ocder.shared.AgentPatch
import dev.ocder.shared.AgentState

/** Seçili hesabın kontrolü: başlat/durdur, giriş, model/çalışma alanı ve doğrudan sohbet. */
@Composable
fun AgentScreen(vm: OcderViewModel, st: UiState, onNew: () -> Unit) {
    val a = st.agents.firstOrNull { it.id == st.selectedAgent }
    if (a == null) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Henüz OpenCode hesabı yok.")
            Button(onClick = onNew) { Text("+ Yeni hesap") }
        }
        return
    }
    var input by remember(a.id) { mutableStateOf("") }
    var edit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val lines = st.chats[a.id].orEmpty()
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.animateScrollToItem(lines.size - 1) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(a.name, style = MaterialTheme.typography.titleLarge)
                Text("${a.model.ifBlank { "varsayılan model" }} · ${st.workspaces.firstOrNull { it.id == a.workspaceId }?.name ?: "çalışma alanı yok"}",
                    style = MaterialTheme.typography.labelMedium)
                StateDot(a.state)
                a.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
            if (a.state == AgentState.STOPPED || a.state == AgentState.ERROR) Button(onClick = { vm.startAgent(a.id) }) { Text("Başlat") }
            else OutlinedButton(onClick = { vm.stopAgent(a.id) }) { Text("Durdur") }
        }
        Row {
            if (a.kind == dev.ocder.shared.AgentKind.OPENCODE) TextButton(onClick = { vm.loginInTermux(a.id) }) { Text("Termux'ta giriş yap") }
            if (a.kind == dev.ocder.shared.AgentKind.CLAUDE_CODE) TextButton(onClick = { vm.claudeLoginInTermux(a.id) }) { Text("Termux'ta giriş yap") }
            TextButton(onClick = { edit = true }) { Text("Düzenle") }
            TextButton(onClick = { confirmDelete = true }) { Text("Sil") }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(lines) { l ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = if (l.fromUser) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth().padding(start = if (l.fromUser) 32.dp else 0.dp, end = if (l.fromUser) 0.dp else 32.dp),
                ) {
                    SelectionContainer {
                        Text(l.text, Modifier.padding(8.dp), color = if (l.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        st.activity[a.id]?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Bu hesaba yaz…") }, maxLines = 5)
            IconButton(enabled = input.isNotBlank() && a.state == AgentState.IDLE, onClick = { vm.chat(a.id, input.trim(), false); input = "" }) {
                Icon(Icons.Default.Send, "Gönder")
            }
        }
        Row {
            TextButton(onClick = { vm.abortChat(a.id) }) { Text("Durdur") }
            TextButton(enabled = input.isNotBlank() && a.state == AgentState.IDLE, onClick = { vm.chat(a.id, input.trim(), true); input = "" }) { Text("Yeni oturumda gönder") }
        }
    }

    if (edit) {
        var name by remember { mutableStateOf(a.name) }
        var model by remember { mutableStateOf(a.model) }
        var ws by remember { mutableStateOf(a.workspaceId) }
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text("Hesabı düzenle") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it.take(40) }, label = { Text("Ad") }, singleLine = true)
                    OutlinedTextField(model, { model = it.take(120) }, label = { Text("Model") }, singleLine = true)
                    WorkspacePicker(st.workspaces, ws) { ws = it }
                    Text("Model ve çalışma alanı değişikliği hesap yeniden başlatılınca geçerli olur.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.updateAgent(a.id, AgentPatch(name.trim(), model.trim(), ws)); edit = false }) { Text("Kaydet") } },
            dismissButton = { TextButton(onClick = { edit = false }) { Text("Vazgeç") } },
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("${a.name} silinsin mi?") },
        text = { Text("Hesabın Ocder kaydı ve OpenCode ortamı (giriş bilgileri dahil) silinir. Geri alınamaz.") },
        confirmButton = { TextButton(onClick = { vm.deleteAgent(a.id); confirmDelete = false }) { Text("Sil") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Vazgeç") } },
    )
}
