package dev.ocder.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Surface
import dev.ocder.shared.AgentKind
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
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
            EmptyState(
                Icons.Default.Person, "Henüz hesap yok",
                "Hesap, işi yapan kodlama ajanıdır: OpenCode, Claude Code ya da bir API hesabı olabilir. Birden fazla ekleyip birlikte çalıştırabilirsin.",
                "Hesap ekle", onNew,
            )
        }
        return
    }
    var input by remember(a.id) { mutableStateOf("") }
    var edit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val lines = st.chats[a.id].orEmpty()
    val list = rememberLazyListState()
    val busy = a.state == AgentState.BUSY
    LaunchedEffect(lines.size, busy) { if (lines.isNotEmpty()) list.animateScrollToItem(lines.size - 1 + if (busy) 1 else 0) }
    val canSend = input.isNotBlank() && a.state == AgentState.IDLE

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OcderCard(Modifier.padding(top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${kindLabel(a.kind)} · ${a.model.ifBlank { "varsayılan model" }} · ${st.workspaces.firstOrNull { it.id == a.workspaceId }?.name ?: "çalışma alanı yok"}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Hesap işlemleri") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (a.kind == AgentKind.OPENCODE) DropdownMenuItem(text = { Text("Termux'ta giriş yap") }, onClick = { menu = false; vm.loginInTermux(a.id) })
                        if (a.kind == AgentKind.CLAUDE_CODE) DropdownMenuItem(text = { Text("Termux'ta giriş yap") }, onClick = { menu = false; vm.claudeLoginInTermux(a.id) })
                        DropdownMenuItem(text = { Text("Düzenle") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; edit = true })
                        DropdownMenuItem(text = { Text("Sil") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menu = false; confirmDelete = true })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateDot(a.state)
                Spacer(Modifier.weight(1f))
                if (a.state == AgentState.STOPPED || a.state == AgentState.ERROR) Button(onClick = { vm.startAgent(a.id) }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Başlat") }
                else OutlinedButton(onClick = { vm.stopAgent(a.id) }) { Text("Kapat") }
            }
            a.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list,
            verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            if (lines.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrandMark(size = 64.dp, animated = busy)
                    Text("Bu hesaba bir şey sor ya da iş ver", style = MaterialTheme.typography.titleSmall)
                    Text("Bir öneriye dokunursan kutuya yazılır; göndermek senin elinde.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(lines) { l -> Bubble(l) }
            if (busy) item { TypingIndicator(st.activity[a.id]) }
        }
        if (input.isBlank()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            quickPrompts.forEach { p -> AssistChip(onClick = { input = p }, label = { Text(p, maxLines = 1) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                input, { input = it }, Modifier.weight(1f),
                placeholder = { Text(if (a.state == AgentState.IDLE) "Bu hesaba yaz…" else "Hesap hazır olunca yazabilirsin") },
                maxLines = 5, shape = MaterialTheme.shapes.extraLarge,
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(enabled = canSend, onClick = { vm.chat(a.id, input.trim(), false); input = "" }) {
                Icon(Icons.AutoMirrored.Filled.Send, "Gönder")
            }
        }
        Row {
            if (busy) TextButton(onClick = { vm.abortChat(a.id) }) { Text("Yanıtı durdur") }
            TextButton(enabled = canSend, onClick = { vm.chat(a.id, input.trim(), true); input = "" }) { Text("Yeni oturumda gönder") }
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

@Composable
private fun Bubble(l: ChatLine) {
    val shape = if (l.fromUser) RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
    val bg = when {
        l.error -> MaterialTheme.colorScheme.errorContainer
        l.fromUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fg = when {
        l.error -> MaterialTheme.colorScheme.onErrorContainer
        l.fromUser -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (l.fromUser) Arrangement.End else Arrangement.Start) {
        Surface(shape = shape, color = bg, modifier = Modifier.fillMaxWidth(0.88f).wrapContentWidth(if (l.fromUser) Alignment.End else Alignment.Start)) {
            SelectionContainer { Text(l.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = fg) }
        }
    }
}

/** Hesap çalışırken üç nokta sırayla parlar; altında ne yaptığı yazar. */
@Composable
private fun TypingIndicator(activity: String?) {
    val t = rememberInfiniteTransition(label = "typing")
    val phase by t.animateFloat(0f, 3f, infiniteRepeatable(tween(1_200, easing = LinearEasing)), label = "typing")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(3) { i ->
                    val on = phase.toInt() == i
                    Box(Modifier.size(7.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = if (on) 1f else 0.3f), CircleShape))
                }
            }
        }
        activity?.let {
            Spacer(Modifier.width(10.dp))
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}
