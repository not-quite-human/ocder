package dev.ocder.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.AgentPatch
import dev.ocder.shared.AgentState
import dev.ocder.shared.ChatEntryDto
import dev.ocder.shared.ChatKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Seçili hesabın kontrolü ve sohbet ekranı. Sohbet kaydında doğrudan sohbetin yanında panonun verdiği işler
 * (plan, görev, yönetici) ve araç adımları da görünür; böylece her yapay zekânın ne yaptığı buradan izlenir.
 */
@Composable
fun AgentScreen(vm: OcderViewModel, st: UiState, onNew: () -> Unit) {
    val a = st.agents.firstOrNull { it.id == st.selectedAgent }
    if (a == null) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
            EmptyState(
                OcderIcons.Account, "Henüz hesap yok",
                "OpenCode, Claude Code ya da bir API hesabı ekle.",
                "Hesap ekle", onNew,
            )
        }
        return
    }
    var input by remember(a.id) { mutableStateOf("") }
    var edit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var pickModel by remember { mutableStateOf(false) }
    var orderOpen by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(ChatFilter.ALL) }
    LaunchedEffect(a.id, st.conn) { if (st.conn == Conn.ONLINE) vm.loadChat(a.id) }
    val all = st.chats[a.id].orEmpty()
    val items = remember(all, filter) { groupChat(all.filter { filter.accepts(it) }) }
    val list = rememberLazyListState()
    val busy = a.state == AgentState.BUSY
    val hasMore = st.chatHasMore[a.id] == true
    // Başta "daha eski" düğmesi varsa öğeler bir kayar.
    val offset = if (hasMore) 1 else 0
    LaunchedEffect(a.id, items.lastOrNull()?.key, busy) {
        if (items.isNotEmpty()) list.animateScrollToItem(items.size - 1 + offset + if (busy) 1 else 0)
    }
    val canSend = input.isNotBlank() && a.state == AgentState.IDLE

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (st.agents.size > 1) AgentStrip(st.agents, a.id, st.activity) { vm.select(it) }
        OcderCard(Modifier.padding(top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "${kindLabel(a.kind)} · ${a.model.ifBlank { "varsayılan model" }}${if (a.fallbackModels.isNotEmpty()) " +${a.fallbackModels.size} yedek" else ""} · ${st.workspaces.firstOrNull { it.id == a.workspaceId }?.name ?: "çalışma alanı yok"}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(OcderIcons.More, "Hesap işlemleri") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (a.kind == AgentKind.OPENCODE) DropdownMenuItem(text = { Text("Termux'ta giriş yap") }, onClick = { menu = false; vm.loginInTermux(a.id) })
                        if (a.kind == AgentKind.OPENCODE) DropdownMenuItem(text = { Text("Model sırası") }, onClick = {
                            menu = false; orderOpen = true; vm.loadModelChain(a.id); if (st.agentModels[a.id] == null) vm.loadAgentModels(a.id)
                        })
                        if (a.kind == AgentKind.CLAUDE_CODE) DropdownMenuItem(text = { Text("Termux'ta giriş yap") }, onClick = { menu = false; vm.claudeLoginInTermux(a.id) })
                        DropdownMenuItem(text = { Text("Düzenle") }, leadingIcon = { Icon(OcderIcons.Edit, null) }, onClick = { menu = false; edit = true })
                        DropdownMenuItem(text = { Text("Sohbeti temizle") }, leadingIcon = { Icon(OcderIcons.Close, null) }, onClick = { menu = false; confirmClear = true })
                        DropdownMenuItem(text = { Text("Sil") }, leadingIcon = { Icon(OcderIcons.Delete, null) }, onClick = { menu = false; confirmDelete = true })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateDot(a.state)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { pickModel = true; if (st.agentModels[a.id] == null) vm.loadAgentModels(a.id) }) {
                    Text(a.model.ifBlank { "Model seç" }, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(OcderIcons.ChevronDown, null)
                }
                if (a.state == AgentState.STOPPED || a.state == AgentState.ERROR) Button(shape = MaterialTheme.shapes.small, onClick = { vm.startAgent(a.id) }) { Icon(OcderIcons.Play, null); Spacer(Modifier.width(4.dp)); Text("Başlat") }
                else OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { vm.stopAgent(a.id) }) { Text("Kapat") }
            }
            a.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ChatFilter.entries.forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) }) }
            Spacer(Modifier.weight(1f))
            InfoButton(
                "Sohbet kaydı",
                "Burada bu hesapla yaptığın sohbetin yanında panonun ona verdiği işler (plan, görev, yönetici soruları) ve " +
                    "çalıştırdığı araç adımları da görünür. Kayıt daemon'da tutulur; uygulamayı kapatsan da kalır. Hesap başına son 1000 satır saklanır.",
            )
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list,
            verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            if (hasMore) item(key = "older") {
                TextButton(onClick = { vm.loadOlderChat(a.id) }, modifier = Modifier.fillMaxWidth()) { Text("Daha eski kayıtlar") }
            }
            if (items.isEmpty()) item(key = "empty") {
                Column(Modifier.fillMaxWidth().padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    BrandMark(size = 40.dp)
                    Text(
                        if (filter == ChatFilter.WORK) "Bu hesaba henüz pano işi verilmedi" else "Bu hesaba bir şey sor ya da iş ver",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            items(items, key = { it.key }) { item ->
                when (item) {
                    is ChatItem.Tools -> ToolSteps(item.steps)
                    is ChatItem.One -> when (item.e.kind) {
                        ChatKind.USER -> UserBubble(item.e)
                        ChatKind.TASK -> TaskCard(item.e)
                        ChatKind.SYSTEM -> SystemLine(item.e)
                        else -> AgentReply(item.e)
                    }
                }
            }
            if (busy) item(key = "typing") { TypingIndicator(st.activity[a.id]) }
        }
        if (input.isBlank()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            quickPrompts.forEach { p -> AssistChip(onClick = { input = p }, label = { Text(p, maxLines = 1) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                input, { input = it }, Modifier.weight(1f),
                placeholder = { Text(if (a.state == AgentState.IDLE) "Bu hesaba yaz…" else if (busy) "Hesap çalışıyor, bitince yazabilirsin" else "Hesap hazır olunca yazabilirsin") },
                maxLines = 5, shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(enabled = canSend, onClick = { vm.chat(a.id, input.trim(), false); input = "" }) {
                Icon(OcderIcons.Send, "Gönder")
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
        var gemKey by remember { mutableStateOf(a.keyIds.firstOrNull()) }
        var addingKey by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { TitleWithInfo("Hesabı düzenle", "Değişiklikler ne zaman geçerli olur?", "Değişiklikler sonraki mesajda geçerli olur. Çalışma alanı değişince sohbet o klasörde yeni bir oturumla başlar; eski klasördeki sohbet sürdürülmez.") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormField(name, { name = it.take(40) }, "Ad")
                    FormField(model, { model = it.take(120) }, "Model")
                    WorkspacePicker(st.workspaces, ws) { ws = it }
                    if (a.kind == AgentKind.OPENCODE) {
                        GeminiKeyPicker(st.keys, gemKey, onAddKey = { addingKey = true }) { gemKey = it }
                    }
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.updateAgent(a.id, AgentPatch(name.trim(), model.trim(), ws, keyIds = if (a.kind == AgentKind.OPENCODE) listOfNotNull(gemKey) else null)); edit = false }) { Text("Kaydet") } },
            dismissButton = { TextButton(onClick = { edit = false }) { Text("Vazgeç") } },
        )
        if (addingKey) AddKeyDialog(onAdd = { vm.addKey(it); addingKey = false }, onDismiss = { addingKey = false })
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("${a.name} silinsin mi?") },
        text = { Text("Hesabın Ocder kaydı ve OpenCode ortamı (giriş bilgileri dahil) silinir. Geri alınamaz.") },
        confirmButton = { TextButton(onClick = { vm.deleteAgent(a.id); confirmDelete = false }) { Text("Sil") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Vazgeç") } },
    )
    if (orderOpen) ModelOrderDialog(
        a.name, modelOrder(a.model, a.fallbackModels), st.limitedModels[a.id].orEmpty(),
        models = st.agentModels[a.id], loading = st.modelsLoading == a.id,
        onRefresh = { vm.loadAgentModels(a.id) },
        onSave = { vm.saveModelOrder(a.id, it); orderOpen = false },
        onDismiss = { orderOpen = false },
    )
    if (pickModel) ModelPickerDialog(
        a.kind, a.model, st.agentModels[a.id], loading = st.modelsLoading == a.id,
        onRefresh = { vm.loadAgentModels(a.id) },
        onPick = { m -> vm.updateAgent(a.id, AgentPatch(model = m)); pickModel = false },
        onDismiss = { pickModel = false },
    )
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("${a.name} sohbeti temizlensin mi?") },
        text = { Text("Bu hesabın sohbet kaydı (pano işleri ve araç adımları dahil) silinir. Hesabın kendi oturumu kalır. Geri alınamaz.") },
        confirmButton = { TextButton(onClick = { vm.clearChat(a.id); confirmClear = false }) { Text("Temizle") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Vazgeç") } },
    )
}

private val clock = SimpleDateFormat("HH:mm", Locale.forLanguageTag("tr"))
private val dayClock = SimpleDateFormat("d MMM HH:mm", Locale.forLanguageTag("tr"))

/** Bugünse saat, değilse gün ve saat. */
private fun timeLabel(ts: Long): String {
    val day = 24 * 60 * 60 * 1000L
    return if (System.currentTimeMillis() - ts < day) clock.format(Date(ts)) else dayClock.format(Date(ts))
}

/** Hesaplar arasında hızlı geçiş: her hesabın durumu ve şu an yaptığı iş. */
@Composable
private fun AgentStrip(agents: List<AgentDto>, selected: String, activity: Map<String, String>, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        agents.forEach { ag ->
            FilterChip(
                selected = ag.id == selected, onClick = { onSelect(ag.id) },
                leadingIcon = { PulseDot(agentTone(ag.state).color(), pulsing = ag.state == AgentState.BUSY, size = 8.dp) },
                label = {
                    Column {
                        Text(ag.name, maxLines = 1)
                        if (ag.state == AgentState.BUSY) activity[ag.id]?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun Meta(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Senin mesajın: sağda, dolgulu yüzeyde. */
@Composable
private fun UserBubble(e: ChatEntryDto) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Surface(
            shape = RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(0.85f).wrapContentWidth(Alignment.End),
        ) { SelectionContainer { Text(e.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) } }
        Meta(listOfNotNull(e.title, timeLabel(e.ts)).joinToString(" · "), Modifier.padding(top = 2.dp, end = 4.dp))
    }
}

/**
 * Hesabın yanıtı: kutusuz, solunda ince bir şerit; Markdown (başlık, madde, kod bloğu) okunur biçimde gösterilir.
 * Pano işinin yanıtıysa üstünde işin adı yazar. Hata yanıtı kırmızı şeritle ayrılır.
 */
@Composable
private fun AgentReply(e: ChatEntryDto) {
    val ctx = LocalContext.current
    val long = remember(e.text) { isLongReply(e.text) }
    var open by remember(e.seq) { mutableStateOf(!long) }
    val rule = if (e.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 12.dp)) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(rule, MaterialTheme.shapes.extraSmall))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).animateContentSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            e.title?.let { Meta("Yanıt · $it") }
            val shown = if (open) e.text else e.text.take(1_200).substringBeforeLast('\n') + "\n…"
            SelectionContainer { Markdown(shown, error = e.error) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Meta(timeLabel(e.ts))
                Spacer(Modifier.weight(1f))
                if (long) TextButton(onClick = { open = !open }) { Text(if (open) "Kısalt" else "Devamını göster") }
                TextButton(onClick = { copyText(ctx, "Yanıt", e.text) }) { Text("Kopyala") }
            }
        }
    }
}

/** Panonun (plan, görev, yönetici) bu hesaba verdiği iş. İş metni uzun olduğu için kapalı gelir. */
@Composable
private fun TaskCard(e: ChatEntryDto) {
    var open by remember(e.seq) { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth(), onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(OcderIcons.Board, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Meta("Pano işi · ${timeLabel(e.ts)}")
                Text(e.title ?: "İş", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(if (open) OcderIcons.ChevronUp else OcderIcons.ChevronDown, if (open) "İş metnini gizle" else "İş metnini göster")
        }
        if (open) SelectionContainer {
            Text(e.text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = OcderMono), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Art arda araç adımları tek satırda özetlenir; dokununca tek tek görünür. */
@Composable
private fun ToolSteps(steps: List<ChatEntryDto>) {
    var open by remember(steps.first().seq) { mutableStateOf(false) }
    val anyError = steps.any { it.error }
    Column(Modifier.fillMaxWidth().padding(start = 14.dp)) {
        Row(Modifier.clickable { open = !open }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(OcderIcons.Terminal, null, Modifier.size(16.dp), tint = if (anyError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(
                toolSummary(steps), style = MaterialTheme.typography.labelMedium.copy(fontFamily = OcderMono),
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Icon(if (open) OcderIcons.ChevronUp else OcderIcons.ChevronDown, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) steps.forEach { s ->
            Row(Modifier.padding(start = 24.dp, top = 2.dp)) {
                Text(
                    s.text, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium.copy(fontFamily = OcderMono),
                    color = if (s.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                Meta(timeLabel(s.ts))
            }
        }
    }
}

@Composable
private fun SystemLine(e: ChatEntryDto) {
    Text(
        e.text, Modifier.fillMaxWidth().padding(vertical = 2.dp), style = MaterialTheme.typography.labelMedium,
        color = if (e.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Yanıttaki sade Markdown: başlık, madde, alıntı, kod bloğu; satır içinde **kalın** ve `kod`. */
@Composable
private fun Markdown(text: String, error: Boolean) {
    val blocks = remember(text) { parseMarkdown(text) }
    val base = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { b ->
            when (b) {
                is MdBlock.Heading -> Text(inline(b.text, codeBg), style = MaterialTheme.typography.titleSmall, color = base)
                is MdBlock.Para -> Text(inline(b.text, codeBg), color = base)
                is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                    Spacer(Modifier.width(8.dp))
                    Text(inline(b.text, codeBg), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is MdBlock.Bullet -> Row {
                    Text(b.mark, Modifier.width(22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(inline(b.text, codeBg), color = base)
                }
                is MdBlock.Code -> Surface(color = codeBg, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        if (b.lang.isNotBlank()) Meta(b.lang)
                        Text(
                            b.code, Modifier.horizontalScroll(rememberScrollState()),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = OcderMono), softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

private fun inline(text: String, codeBg: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    inlineSpans(text).forEach { s ->
        when {
            s.code -> withStyle(SpanStyle(fontFamily = OcderMono, background = codeBg)) { append(s.text) }
            s.bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(s.text) }
            else -> append(s.text)
        }
    }
}

/** Hesap çalışırken üç kısa şerit sırayla yanar (logodaki gibi); yanında ne yaptığı yazar. */
@Composable
private fun TypingIndicator(activity: String?) {
    val t = rememberInfiniteTransition(label = "typing")
    val phase by t.animateFloat(0f, 3f, infiniteRepeatable(tween(1_200, easing = LinearEasing)), label = "typing")
    Row(Modifier.padding(start = 14.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(3) { i ->
                val on = phase.toInt() == i
                Box(Modifier.width(14.dp).height(3.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = if (on) 1f else 0.25f), MaterialTheme.shapes.extraSmall))
            }
        }
        activity?.let {
            Spacer(Modifier.width(12.dp))
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}
