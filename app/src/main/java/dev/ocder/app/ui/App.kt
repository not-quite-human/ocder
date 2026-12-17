package dev.ocder.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.ApiKeyDto
import dev.ocder.shared.NewAgent
import dev.ocder.shared.AgentState
import dev.ocder.shared.WorkspaceDto

enum class Tab(val label: String, val icon: ImageVector) {
    BOARD("Pano", Icons.Default.Home),
    AGENT("Hesap", Icons.Default.Person),
    REPOS("Depolar", Icons.Default.List),
    AUTOMATION("Otomasyon", Icons.Default.DateRange),
    TERMINAL("Terminal", Icons.Default.Build),
    SETTINGS("Ayarlar", Icons.Default.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcderRoot(vm: OcderViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

    if (st.conn != Conn.ONLINE) {
        Scaffold(snackbarHost = { SnackbarHost(snack) }) { p -> SetupScreen(vm, st, Modifier.padding(p)) }
        return
    }

    var tab by rememberSaveable { mutableStateOf(Tab.BOARD) }
    var newAccount by remember { mutableStateOf(false) }
    var warn by remember { mutableStateOf(false) }

    fun askNewAccount() { if (st.agents.isNotEmpty() && vm.warnSecondAccount) warn = true else newAccount = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { AccountSwitcher(st.agents, st.selectedAgent, onSelect = { vm.select(it); tab = Tab.AGENT }, onNew = ::askNewAccount) },
                actions = { st.health?.let { Text("${it.busy}/${it.agents} meşgul", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(end = 12.dp)) } },
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = {
                            if (t == Tab.BOARD && st.approvals.isNotEmpty()) BadgedBox(badge = { Badge { Text("${st.approvals.size}") } }) { Icon(t.icon, null) }
                            else Icon(t.icon, null)
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { p ->
        Column(Modifier.padding(p).fillMaxSize()) {
            st.busy?.let { Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            when (tab) {
                Tab.BOARD -> BoardScreen(vm, st)
                Tab.AGENT -> AgentScreen(vm, st, onNew = ::askNewAccount)
                Tab.REPOS -> ReposScreen(vm, st)
                Tab.AUTOMATION -> PlaybooksScreen(vm, st)
                Tab.TERMINAL -> TerminalScreen(vm, st)
                Tab.SETTINGS -> SettingsScreen(vm, st)
            }
        }
    }

    if (warn) SecondAccountWarning(
        onContinue = { dontShow -> if (dontShow) vm.hideMultiWarning(); warn = false; newAccount = true },
        onCancel = { warn = false },
    )
    if (newAccount) NewAccountDialog(st.workspaces, st.keys, onCreate = { a -> vm.createAgent(a); newAccount = false }, onDismiss = { newAccount = false })
}

@Composable
private fun AccountSwitcher(agents: List<AgentDto>, selected: String?, onSelect: (String) -> Unit, onNew: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val cur = agents.firstOrNull { it.id == selected }
    Box {
        TextButton(onClick = { open = true }) {
            Text(cur?.name ?: "Hesap yok", maxLines = 1, overflow = TextOverflow.Ellipsis)
            cur?.let { Spacer(Modifier.width(6.dp)); StateDot(it.state) }
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            agents.forEach { a ->
                DropdownMenuItem(
                    text = { Row(verticalAlignment = Alignment.CenterVertically) { Text(a.name); Spacer(Modifier.width(8.dp)); StateDot(a.state) } },
                    onClick = { open = false; onSelect(a.id) },
                )
            }
            if (agents.isNotEmpty()) HorizontalDivider()
            DropdownMenuItem(text = { Text("+ Yeni hesap") }, leadingIcon = { Icon(Icons.Default.Add, null) }, onClick = { open = false; onNew() })
        }
    }
}

@Composable
fun StateDot(s: AgentState) {
    val (label, color) = when (s) {
        AgentState.IDLE -> "hazır" to MaterialTheme.colorScheme.primary
        AgentState.BUSY -> "çalışıyor" to MaterialTheme.colorScheme.secondary
        AgentState.STARTING -> "açılıyor" to MaterialTheme.colorScheme.secondary
        AgentState.ERROR -> "hata" to MaterialTheme.colorScheme.error
        AgentState.STOPPED -> "kapalı" to MaterialTheme.colorScheme.outline
    }
    Text("● $label", color = color, style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun SecondAccountWarning(onContinue: (Boolean) -> Unit, onCancel: () -> Unit) {
    var dontShow by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Hesaplarınız tehlikede olabilir") },
        text = {
            Column {
                Text(
                    "Aynı cihazda birden fazla OpenCode hesabını aynı anda çalıştırmak, sağlayıcıların kullanım koşullarına " +
                        "aykırı sayılabilir ve hesaplarınız kısıtlanabilir. Sorumluluk size aittir."
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = dontShow, onCheckedChange = { dontShow = it })
                    Text("Bir daha gösterme")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onContinue(dontShow) }) { Text("Devam et") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Vazgeç") } },
    )
}

@Composable
private fun NewAccountDialog(workspaces: List<WorkspaceDto>, keys: List<ApiKeyDto>, onCreate: (NewAgent) -> Unit, onDismiss: () -> Unit) {
    var kind by remember { mutableStateOf(AgentKind.OPENCODE) }
    var name by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var ws by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(listOf<String>()) }
    var inPrice by remember { mutableStateOf("") }
    var outPrice by remember { mutableStateOf("") }
    var tokenLimit by remember { mutableStateOf("") }
    var costLimit by remember { mutableStateOf("") }
    val api = kind != AgentKind.OPENCODE && kind != AgentKind.CLAUDE_CODE
    val kindKeys = keys.filter { it.provider == kind }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yeni hesap") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                KindPicker(kind) { kind = it; picked = emptyList() }
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Ad") }, singleLine = true)
                OutlinedTextField(model, { model = it.take(120) }, label = { Text(modelHint(kind)) }, singleLine = true)
                WorkspacePicker(workspaces, ws) { ws = it }
                if (api) {
                    Text("Bağlı anahtarlar (sırayla denenir; sınıra takılan atlanır):", style = MaterialTheme.typography.labelMedium)
                    if (kindKeys.isEmpty()) Text("Bu sağlayıcı için anahtar yok. Ayarlar > API anahtarları'ndan ekle.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    kindKeys.forEach { k ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = k.id in picked, onCheckedChange = { on -> picked = if (on) picked + k.id else picked - k.id })
                            Text("${k.label} ${k.hint}")
                        }
                    }
                    Row {
                        OutlinedTextField(inPrice, { inPrice = it.take(10) }, label = { Text("Girdi $/1M") }, singleLine = true, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(6.dp))
                        OutlinedTextField(outPrice, { outPrice = it.take(10) }, label = { Text("Çıktı $/1M") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                Row {
                    OutlinedTextField(tokenLimit, { tokenLimit = it.filter(Char::isDigit).take(12) }, label = { Text("Günlük token") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(costLimit, { costLimit = it.take(10) }, label = { Text("Günlük $") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Text(
                    if (api) "Anahtarlar daemon'da şifreli durur; panel yalnızca son 4 haneyi görür. Boş sınır = sınırsız."
                    else if (kind == AgentKind.CLAUDE_CODE) "Her Claude Code hesabı kendi girişini Termux'ta tutar: oluşturduktan sonra " +
                        "\"Termux'ta giriş yap\" ile Claude Code açılır, /login ile girersin. Model boşsa Claude Code'un varsayılanı kullanılır."
                    else "Her hesap ayrı bir OpenCode örneğidir. API anahtarını Ocder'a yazmazsın: oluşturduktan sonra " +
                        "\"Termux'ta giriş yap\" ile anahtar doğrudan OpenCode'a girilir.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && (!api || (model.isNotBlank() && picked.isNotEmpty())), onClick = {
                onCreate(NewAgent(
                    name, model, ws, kind, picked,
                    inputPricePerM = inPrice.replace(',', '.').toDoubleOrNull() ?: 0.0,
                    outputPricePerM = outPrice.replace(',', '.').toDoubleOrNull() ?: 0.0,
                    dailyTokenLimit = tokenLimit.toLongOrNull() ?: 0,
                    dailyCostLimit = costLimit.replace(',', '.').toDoubleOrNull() ?: 0.0,
                ))
            }) { Text("Oluştur") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

fun kindLabel(k: AgentKind) = when (k) {
    AgentKind.OPENCODE -> "OpenCode"
    AgentKind.GEMINI -> "Gemini"
    AgentKind.OPENAI -> "ChatGPT (OpenAI API)"
    AgentKind.ANTHROPIC -> "Claude API"
    AgentKind.CLAUDE_CODE -> "Claude Code"
}

private fun modelHint(k: AgentKind) = when (k) {
    AgentKind.OPENCODE -> "Model (ör. deepseek/deepseek-chat)"
    AgentKind.GEMINI -> "Model (ör. gemini-3-pro)"
    AgentKind.OPENAI -> "Model (ör. gpt-5)"
    AgentKind.ANTHROPIC -> "Model (ör. claude-opus-5-5)"
    AgentKind.CLAUDE_CODE -> "Model (boş = varsayılan, ör. opus)"
}

@Composable
fun KindPicker(selected: AgentKind, apiOnly: Boolean = false, onPick: (AgentKind) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("Sağlayıcı: ${kindLabel(selected)}"); Icon(Icons.Default.ArrowDropDown, null) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(AgentKind.OPENCODE, AgentKind.CLAUDE_CODE, AgentKind.GEMINI, AgentKind.OPENAI, AgentKind.ANTHROPIC)
                .filter { !apiOnly || (it != AgentKind.OPENCODE && it != AgentKind.CLAUDE_CODE) }.forEach { k ->
                DropdownMenuItem(text = { Text(kindLabel(k)) }, onClick = { open = false; onPick(k) })
            }
        }
    }
}

@Composable
fun WorkspacePicker(workspaces: List<WorkspaceDto>, selected: String?, label: String = "Çalışma alanı", onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("$label: " + (workspaces.firstOrNull { it.id == selected }?.name ?: "yok"))
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("yok") }, onClick = { open = false; onPick(null) })
            workspaces.forEach { w -> DropdownMenuItem(text = { Text(w.name) }, onClick = { open = false; onPick(w.id) }) }
        }
    }
}
