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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.NavigationBarItemDefaults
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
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
            Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                Tab.entries.filter { it.inBar }.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = {
                            if (t == Tab.BOARD && attention > 0) BadgedBox(badge = { Badge { Text("$attention") } }) { Icon(t.icon, null) }
                            else Icon(t.icon, null)
                        },
                        label = { Text(t.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
            }
        },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { p ->
        Column(Modifier.padding(p).fillMaxSize()) {
            AnimatedVisibility(st.daemonOutdated != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Termux'ta eski daemon (${st.daemonOutdated}) çalışıyor; bu uygulama ${dev.ocder.app.BuildConfig.VERSION_NAME}. Yeniden kurunca güncellenir.",
                        Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.labelMedium,
                    )
                    TextButton(enabled = st.busy == null, onClick = { vm.install() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("Güncelle") }
                }
            }
            AnimatedVisibility(st.conn != Conn.ONLINE && st.daemonOutdated == null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PulseDot(MaterialTheme.colorScheme.error, pulsing = true, size = 8.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (st.authFailed) "Daemon çalışıyor ama bu uygulamayı tanımıyor; yeniden eşleştiriliyor…"
                            else "Daemon'a bağlanılamıyor, yeniden deneniyor…",
                            color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.labelMedium,
                        )
                        st.lastError?.let { Text("Sebep: $it", color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.labelSmall, maxLines = 2) }
                    }
                    TextButton(onClick = onOpenSetup, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("Kurulum") }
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
        TextButton(onClick = { open = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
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
        title = { TitleWithInfo("Yeni hesap", "Hesap nasıl eklenir?", accountInfo(kind)) },
        text = {
            // Tüm alanlar aynı genişlikte ve aynı boyda; açıklamalar ekranda değil, "i" düğmelerinde.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                KindPicker(kind) { kind = it; picked = emptyList() }
                FormField(name, { name = it.take(40) }, "Ad", placeholder = "ör. kişisel", infoTitle = "Ad", info = NAME_INFO)
                FormField(model, { model = it.take(120) }, if (api) "Model" else "Model (isteğe bağlı)", placeholder = modelExample(kind), infoTitle = "Model", info = modelInfo(kind))
                WorkspacePicker(workspaces, ws, info = WORKSPACE_INFO) { ws = it }
                if (api) {
                    GroupHeader("Anahtarlar", "Anahtarlar", KEYS_INFO)
                    if (kindKeys.isEmpty()) Text("Bu sağlayıcı için anahtar yok.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    kindKeys.forEach { k ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = k.id in picked, onCheckedChange = { on -> picked = if (on) picked + k.id else picked - k.id })
                            Text("${k.label} ${k.hint}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    GroupHeader("Fiyat ($ / 1M token)", "Fiyat", PRICE_INFO)
                    FieldPair(
                        inPrice, { inPrice = it.take(10) }, "Girdi",
                        outPrice, { outPrice = it.take(10) }, "Çıktı", decimal = true,
                    )
                }
                GroupHeader("Günlük sınır (isteğe bağlı)", "Günlük sınır", LIMIT_INFO)
                FieldPair(
                    tokenLimit, { tokenLimit = it.filter(Char::isDigit).take(12) }, "Token",
                    costLimit, { costLimit = it.take(10) }, "Dolar", decimal = true,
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

/** Tam genişlikte, tek satırlı metin kutusu; sağında isteğe bağlı bir "i" düğmesi. */
@Composable
fun FormField(
    value: String, onChange: (String) -> Unit, label: String,
    modifier: Modifier = Modifier, placeholder: String? = null, infoTitle: String? = null, info: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions.Default, visual: VisualTransformation = VisualTransformation.None,
    infoLink: Pair<String, String>? = null,
) {
    val hint: (@Composable () -> Unit)? = placeholder?.let { p -> @Composable { Text(p, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    val trailing: (@Composable () -> Unit)? = info?.let { i -> @Composable { InfoButton(infoTitle ?: label, i, link = infoLink) } }
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(),
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        placeholder = hint,
        trailingIcon = trailing,
        singleLine = true, keyboardOptions = keyboard, visualTransformation = visual,
    )
}

/** Yan yana iki eşit kutu (ör. token ve dolar). Etiketler kısa tutulur, kutular hep aynı boyda kalır. */
@Composable
fun FieldPair(
    a: String, onA: (String) -> Unit, labelA: String,
    b: String, onB: (String) -> Unit, labelB: String, decimal: Boolean = false,
) {
    val numbers = KeyboardOptions(keyboardType = KeyboardType.Number)
    val money = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FormField(a, onA, labelA, Modifier.weight(1f), keyboard = numbers)
        FormField(b, onB, labelB, Modifier.weight(1f), keyboard = money)
    }
}

/** Küçük grup başlığı ve "i" düğmesi. */
@Composable
fun GroupHeader(title: String, infoTitle: String, info: String) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        InfoButton(infoTitle, info)
    }
}

private const val NAME_INFO = "Hesabı listede ve üstteki hesap menüsünde tanıman için kısa bir ad. Yalnızca sende görünür; sağlayıcıya gönderilmez."
private const val WORKSPACE_INFO = "Hesabın varsayılan olarak çalışacağı klasör ya da depo. Depolar sekmesinden eklenir. " +
    "Şimdi boş bırakıp sonra hesabı düzenleyerek seçebilirsin."
private const val KEYS_INFO = "İşaretlediğin anahtarlar sırayla denenir; sınıra takılan anahtar atlanır. " +
    "Listede anahtar yoksa önce Ayarlar > API anahtarları'ndan bu sağlayıcı için bir anahtar ekle."
private const val PRICE_INFO = "Sağlayıcının 1 milyon token için girdi ve çıktı fiyatı (dolar). Ocder harcamayı ve günlük dolar sınırını bununla hesaplar. " +
    "Bilmiyorsan boş bırakabilirsin."
private const val LIMIT_INFO = "Bu hesabın bir günde harcayabileceği en fazla token ve dolar. Sınıra ulaşınca o gün hesaba iş yönlendirilmez. " +
    "Boş bırakırsan sınır yoktur."

private fun accountInfo(k: AgentKind) = when (k) {
    AgentKind.OPENCODE ->
        "Her OpenCode hesabı telefonda ayrı bir OpenCode örneği olarak çalışır.\n\n" +
            "1. Adı ve istersen modeli yazıp Oluştur'a dokun.\n" +
            "2. Hesap ekranında ⋮ > Termux'ta giriş yap'a dokun.\n" +
            "3. Açılan OpenCode'da sağlayıcının API anahtarını gir.\n\n" +
            "Anahtar Ocder'a yazılmaz; doğrudan OpenCode'da saklanır."
    AgentKind.CLAUDE_CODE ->
        "Her Claude Code hesabı kendi girişini Termux'ta tutar.\n\n" +
            "1. Adı yazıp Oluştur'a dokun (model boşsa Claude Code'un varsayılanı kullanılır).\n" +
            "2. Hesap ekranında ⋮ > Termux'ta giriş yap'a dokun.\n" +
            "3. Açılan Claude Code'da /login yazıp giriş yap."
    else ->
        "API hesabı, Ocder'a eklediğin anahtarlarla sağlayıcıya doğrudan bağlanır.\n\n" +
            "1. Önce Ayarlar > API anahtarları'ndan bu sağlayıcı için anahtar ekle.\n" +
            "2. Burada model adını yaz ve kullanılacak anahtarları işaretle.\n\n" +
            "Anahtarlar daemon'da şifreli durur; panel yalnızca son 4 haneyi görür."
}

private fun modelInfo(k: AgentKind) = when (k) {
    AgentKind.OPENCODE -> "OpenCode'un kullanacağı model, sağlayıcı/model biçiminde yazılır. Boş bırakırsan OpenCode'un varsayılanı kullanılır."
    AgentKind.CLAUDE_CODE -> "Claude Code'un kullanacağı model (ör. opus ya da sonnet). Boş bırakırsan Claude Code'un varsayılanı kullanılır."
    else -> "Sağlayıcının sitesinde yazan model adı. API hesabı için zorunludur."
}

private fun modelExample(k: AgentKind) = when (k) {
    AgentKind.OPENCODE -> "ör. deepseek/deepseek-chat"
    AgentKind.GEMINI -> "ör. gemini-3-pro"
    AgentKind.OPENAI -> "ör. gpt-5"
    AgentKind.ANTHROPIC -> "ör. claude-sonnet-5-5"
    AgentKind.CLAUDE_CODE -> "ör. opus"
}

fun kindLabel(k: AgentKind) = when (k) {
    AgentKind.OPENCODE -> "OpenCode"
    AgentKind.GEMINI -> "Gemini"
    AgentKind.OPENAI -> "ChatGPT (OpenAI API)"
    AgentKind.ANTHROPIC -> "Claude API"
    AgentKind.CLAUDE_CODE -> "Claude Code"
}

@Composable
fun KindPicker(selected: AgentKind, apiOnly: Boolean = false, onPick: (AgentKind) -> Unit) {
    val kinds = listOf(AgentKind.OPENCODE, AgentKind.CLAUDE_CODE, AgentKind.GEMINI, AgentKind.OPENAI, AgentKind.ANTHROPIC)
        .filter { !apiOnly || (it != AgentKind.OPENCODE && it != AgentKind.CLAUDE_CODE) }
    PickerField("Sağlayıcı", selected, kinds, ::kindLabel, onPick = onPick)
}

@Composable
fun WorkspacePicker(
    workspaces: List<WorkspaceDto>, selected: String?, label: String = "Çalışma alanı", info: String? = null,
    onPick: (String?) -> Unit,
) {
    val options: List<String?> = listOf<String?>(null) + workspaces.map { it.id }
    PickerField(
        label, selected, options, display = { id -> workspaces.firstOrNull { it.id == id }?.name ?: "yok" },
        info = info?.let { label to it }, onPick = onPick,
    )
}
