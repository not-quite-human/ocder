package dev.ocder.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBarDefaults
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

enum class Tab(val label: String, val icon: ImageVector, val inBar: Boolean = true) {
    HOME("Özet", Icons.Default.Home),
    BOARD("Pano", Icons.Default.CheckCircle),
    AGENT("Hesap", Icons.Default.Person),
    REPOS("Depolar", Icons.AutoMirrored.Filled.List),
    AUTOMATION("Otomasyon", Icons.Default.DateRange),
    // Alt çubukta değil, üst menüden açılır (alt çubuk 5 sekmeyle sade kalsın).
    TERMINAL("Terminal", Icons.Default.Build, inBar = false),
    SETTINGS("Ayarlar", Icons.Default.Settings, inBar = false),
    HELP("Yardım", Icons.Default.Info, inBar = false),
}

/** Ana sayfadaki hızlı işlemlerin başka sekmede açtırdığı pencere. */
enum class QuickIntent { NEW_GOAL, ADD_FOLDER }

private enum class Stage { WELCOME, SETUP, MAIN }

@Composable
fun OcderRoot(vm: OcderViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    // Bir kez bağlandıktan sonra kısa kopmalarda kurulum ekranına atlamayız; üstte bir şerit gösteririz.
    var wasOnline by rememberSaveable { mutableStateOf(false) }
    var forceSetup by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(st.conn) { if (st.conn == Conn.ONLINE) { wasOnline = true; forceSetup = false } else if (st.conn != Conn.OFFLINE) wasOnline = false }

    val stage = when {
        !st.onboarded -> Stage.WELCOME
        st.conn == Conn.ONLINE -> Stage.MAIN
        st.conn == Conn.OFFLINE && wasOnline && !forceSetup -> Stage.MAIN
        else -> Stage.SETUP
    }
    Crossfade(stage, animationSpec = tween(400), label = "stage") { s ->
        when (s) {
            Stage.WELCOME -> WelcomeScreen(onDone = { vm.setOnboarded(true) })
            Stage.SETUP -> SetupStage(vm, st, snack)
            Stage.MAIN -> MainStage(vm, st, snack, onOpenSetup = { forceSetup = true })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupStage(vm: OcderViewModel, st: UiState, snack: SnackbarHostState) {
    var help by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = help) { help = false }
    Scaffold(
        topBar = {
            if (help) TopAppBar(
                title = { Text("Yardım") },
                navigationIcon = { IconButton(onClick = { help = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { p ->
        if (help) HelpScreen(vm, st, online = false, onReplayIntro = { vm.setOnboarded(false) }, modifier = Modifier.padding(p))
        else SetupScreen(vm, st, Modifier.padding(p), onHelp = { help = true })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainStage(vm: OcderViewModel, st: UiState, snack: SnackbarHostState, onOpenSetup: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var intent by remember { mutableStateOf<QuickIntent?>(null) }
    var newAccount by remember { mutableStateOf(false) }
    var warn by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    fun askNewAccount() { if (st.agents.isNotEmpty() && vm.warnSecondAccount) warn = true else newAccount = true }
    BackHandler(enabled = tab != Tab.HOME) { tab = Tab.HOME }
    val attention = st.approvals.size + needsAttention(st.tasks).size

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (!tab.inBar) IconButton(onClick = { tab = Tab.HOME }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri") }
                    else BrandMark(Modifier.padding(start = 12.dp, end = 4.dp), size = 30.dp)
                },
                title = {
                    if (tab.inBar) AccountSwitcher(st.agents, st.selectedAgent, onSelect = { vm.select(it); tab = Tab.AGENT }, onNew = ::askNewAccount)
                    else Text(tab.label)
                },
                actions = {
                    IconButton(onClick = { tab = Tab.SETTINGS }) { Icon(Icons.Default.Settings, "Ayarlar") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Diğer") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Terminal") }, leadingIcon = { Icon(Icons.Default.Build, null) }, onClick = { menu = false; tab = Tab.TERMINAL })
                            DropdownMenuItem(text = { Text("Yardım ve sistem kontrolü") }, leadingIcon = { Icon(Icons.Default.Info, null) }, onClick = { menu = false; tab = Tab.HELP })
                            DropdownMenuItem(text = { Text("Yenile") }, leadingIcon = { Icon(Icons.Default.Refresh, null) }, onClick = { menu = false; vm.refresh() })
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Tab.entries.filter { it.inBar }.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = {
                            if (t == Tab.BOARD && attention > 0) BadgedBox(badge = { Badge { Text("$attention") } }) { Icon(t.icon, null) }
                            else Icon(t.icon, null)
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { p ->
        Column(Modifier.padding(p).fillMaxSize()) {
            AnimatedVisibility(st.conn != Conn.ONLINE, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PulseDot(MaterialTheme.colorScheme.error, pulsing = true, size = 8.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Daemon'a bağlanılamıyor, yeniden deneniyor…", Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = onOpenSetup) { Text("Kurulum") }
                }
            }
            AnimatedVisibility(st.busy != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column {
                    Text(st.busy.orEmpty(), Modifier.padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            AnimatedContent(
                targetState = tab,
                transitionSpec = { (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 30 }) togetherWith fadeOut(tween(120)) },
                label = "tab",
                modifier = Modifier.weight(1f),
            ) { t ->
                when (t) {
                    Tab.HOME -> HomeScreen(
                        vm, st, onNavigate = { tab = it }, onNewAccount = ::askNewAccount,
                        onIntent = { i -> intent = i; tab = if (i == QuickIntent.NEW_GOAL) Tab.BOARD else Tab.REPOS },
                    )
                    Tab.BOARD -> BoardScreen(vm, st, startNewGoal = intent == QuickIntent.NEW_GOAL, onIntentUsed = { intent = null }, onGoRepos = { tab = Tab.REPOS }, onNewAccount = ::askNewAccount)
                    Tab.AGENT -> AgentScreen(vm, st, onNew = ::askNewAccount)
                    Tab.REPOS -> ReposScreen(vm, st, startAddLocal = intent == QuickIntent.ADD_FOLDER, onIntentUsed = { intent = null })
                    Tab.AUTOMATION -> PlaybooksScreen(vm, st)
                    Tab.TERMINAL -> TerminalScreen(vm, st)
                    Tab.SETTINGS -> SettingsScreen(vm, st)
                    Tab.HELP -> HelpScreen(vm, st, online = true, onReplayIntro = { vm.setOnboarded(false) })
                }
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
            cur?.let { PulseDot(agentTone(it.state).color(), pulsing = it.state == AgentState.BUSY, size = 8.dp); Spacer(Modifier.width(8.dp)) }
            Text(cur?.name ?: "Hesap yok", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            agents.forEach { a ->
                DropdownMenuItem(
                    text = { Row(verticalAlignment = Alignment.CenterVertically) { Text(a.name, Modifier.weight(1f, fill = false)); Spacer(Modifier.width(8.dp)); StateDot(a.state) } },
                    onClick = { open = false; onSelect(a.id) },
                )
            }
            if (agents.isNotEmpty()) HorizontalDivider()
            DropdownMenuItem(text = { Text("Yeni hesap") }, leadingIcon = { Icon(Icons.Default.Add, null) }, onClick = { open = false; onNew() })
        }
    }
}

@Composable
fun StateDot(s: AgentState) = StatusChip(agentLabel(s), agentTone(s), pulsing = s == AgentState.BUSY || s == AgentState.STARTING)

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
