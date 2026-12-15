package dev.ocder.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun OcderTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (dark) darkColorScheme(primary = Color(0xFF7FD6C2))
        else lightColorScheme(primary = Color(0xFF006B5B)),
        content = content
    )
}

private sealed interface Dlg {
    data object None : Dlg
    data object Warn : Dlg
    data object New : Dlg
    data class Edit(val acc: Account) : Dlg
    data class Delete(val acc: Account) : Dlg
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcderApp(vm: OcderViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var dlg by remember { mutableStateOf<Dlg>(Dlg.None) }
    val tabs = listOf(
        "Sohbet" to Icons.Default.Email,
        "Terminal" to Icons.Default.Build,
        "Ekip" to Icons.Default.Share,
        "Ayarlar" to Icons.Default.Settings
    )

    Scaffold(
        topBar = {
            TopAppBar(title = {
                AccountSwitcher(vm) {
                    // İkinci (ve sonraki) hesap açılırken uyarı göster
                    dlg = if (vm.accounts.isNotEmpty() && !vm.settings.warnHidden) Dlg.Warn else Dlg.New
                }
            })
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(icon, label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { pad ->
        when (tab) {
            0 -> ChatScreen(vm, pad)
            1 -> TermScreen(vm, pad)
            2 -> TeamScreen(vm, pad)
            else -> SettingsScreen(vm, pad, { dlg = Dlg.Edit(it) }, { dlg = Dlg.Delete(it) })
        }
    }

    when (val d = dlg) {
        Dlg.None -> {}
        Dlg.Warn -> WarnDialog(
            onContinue = { hide ->
                if (hide) vm.updateSettings(vm.settings.copy(warnHidden = true))
                dlg = Dlg.New
            },
            onDismiss = { dlg = Dlg.None }
        )
        Dlg.New -> AccountDialog(
            initial = null, defaultDir = vm.settings.defaultDir,
            onSave = { n, m, w, k -> vm.addAccount(n, m, w, k); dlg = Dlg.None },
            onDismiss = { dlg = Dlg.None }
        )
        is Dlg.Edit -> AccountDialog(
            initial = d.acc, defaultDir = vm.settings.defaultDir,
            onSave = { n, m, w, k -> vm.updateAccount(d.acc.id, n, m, w, k); dlg = Dlg.None },
            onDismiss = { dlg = Dlg.None }
        )
        is Dlg.Delete -> AlertDialog(
            onDismissRequest = { dlg = Dlg.None },
            title = { Text("Hesabı sil") },
            text = { Text("\"${d.acc.name}\" hesabı ve Termux'taki OpenCode verileri (giriş bilgileri, oturumlar) silinecek.") },
            confirmButton = { TextButton({ vm.deleteAccount(d.acc.id); dlg = Dlg.None }) { Text("Sil") } },
            dismissButton = { TextButton({ dlg = Dlg.None }) { Text("Vazgeç") } }
        )
    }
}

@Composable
fun AccountSwitcher(vm: OcderViewModel, onNew: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(vm.active?.name ?: "Hesap yok", style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            vm.accounts.forEach { a ->
                DropdownMenuItem(
                    text = { Text((if (vm.isBusy(a.id)) "● " else "") + a.name) },
                    onClick = { vm.select(a.id); open = false }
                )
            }
            if (vm.accounts.isNotEmpty()) HorizontalDivider()
            DropdownMenuItem(text = { Text("+ Yeni hesap") }, onClick = { open = false; onNew() })
        }
    }
}

@Composable
fun WarnDialog(onContinue: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var hide by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dikkat") },
        text = {
            Column {
                Text(
                    "Birden fazla OpenCode hesabı kullanmak hesaplarınızı tehlikeye atabilir " +
                        "(sağlayıcı kullanım koşulları, ücretsiz kota kısıtları, hesabın askıya alınması). " +
                        "Sorumluluk size aittir."
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 12.dp).clickable { hide = !hide }
                ) {
                    Checkbox(checked = hide, onCheckedChange = { hide = it })
                    Text("Bir daha gösterme")
                }
            }
        },
        confirmButton = { TextButton({ onContinue(hide) }) { Text("Devam") } },
        dismissButton = { TextButton(onDismiss) { Text("Vazgeç") } }
    )
}

@Composable
fun AccountDialog(
    initial: Account?,
    defaultDir: String,
    onSave: (String, String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var model by remember { mutableStateOf(initial?.model ?: "") }
    var dir by remember { mutableStateOf(initial?.workdir ?: defaultDir) }
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Yeni hesap" else "Hesabı düzenle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Ad (harf, rakam, - _)") }, singleLine = true)
                OutlinedTextField(model, { model = it }, label = { Text("Model (boş = varsayılan, örn. sağlayıcı/model)") })
                OutlinedTextField(dir, { dir = it }, label = { Text("Proje klasörü") })
                OutlinedTextField(
                    key, { key = it },
                    label = { Text(if (initial?.hasKey == true) "API anahtarı (boş = değişmez)" else "OpenCode API anahtarı") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation()
                )
                Text(
                    "Anahtarı girmezsen Terminal sekmesindeki \"Giriş\" ile Termux'ta oturum açabilirsin.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = { TextButton({ onSave(name, model, dir, key) }, enabled = name.isNotBlank()) { Text("Kaydet") } },
        dismissButton = { TextButton(onDismiss) { Text("Vazgeç") } }
    )
}

@Composable
private fun NoAccount(pad: PaddingValues) {
    Box(Modifier.padding(pad).fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text("Henüz hesap yok. Sol üstteki hesap menüsünden \"+ Yeni hesap\" ile başla.")
    }
}

// ------------------------------------------------------------------ Sohbet

@Composable
fun Bubble(l: ChatLine) {
    val cs = MaterialTheme.colorScheme
    val (bg, align) = when (l.role) {
        Role.USER -> cs.primaryContainer to Alignment.End
        Role.AGENT -> cs.surfaceVariant to Alignment.Start
        Role.ROUTED -> cs.tertiaryContainer to Alignment.End
        Role.SYSTEM -> cs.secondaryContainer to Alignment.CenterHorizontally
        Role.ERROR -> cs.errorContainer to Alignment.Start
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = align) {
        Surface(color = bg, shape = RoundedCornerShape(12.dp), modifier = Modifier.widthIn(max = 340.dp)) {
            SelectionContainer {
                Text(
                    (if (l.role == Role.ROUTED) "↪ ${l.from}\n" else "") + l.text,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
fun ChatScreen(vm: OcderViewModel, pad: PaddingValues) {
    val acc = vm.active
    if (acc == null) { NoAccount(pad); return }
    val lines: List<ChatLine> = vm.chats[acc.id] ?: emptyList()
    val state = rememberLazyListState()
    var input by remember(acc.id) { mutableStateOf("") }
    LaunchedEffect(lines.size, acc.id) {
        if (lines.isNotEmpty()) state.animateScrollToItem(lines.size - 1)
    }
    Column(Modifier.padding(pad).fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                (acc.model.ifBlank { "varsayılan model" }) + " · " + acc.workdir,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)
            )
            TextButton({ vm.newSession(acc.id) }) { Text("Yeni oturum") }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = state,
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
        ) { items(lines) { Bubble(it) } }
        if (vm.isBusy(acc.id)) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                input, { input = it }, modifier = Modifier.weight(1f),
                placeholder = { Text("${acc.name} için mesaj…") }, maxLines = 5
            )
            Button(
                onClick = { vm.send(acc.id, input.trim()); input = "" },
                enabled = input.isNotBlank(), modifier = Modifier.padding(start = 8.dp)
            ) { Text("Gönder") }
        }
    }
}

// ------------------------------------------------------------------ Terminal

@Composable
fun TermScreen(vm: OcderViewModel, pad: PaddingValues) {
    val acc = vm.active
    if (acc == null) { NoAccount(pad); return }
    var cmd by remember { mutableStateOf("") }
    val state = rememberLazyListState()
    LaunchedEffect(vm.term.size) { if (vm.term.isNotEmpty()) state.animateScrollToItem(vm.term.size - 1) }
    Column(Modifier.padding(pad).fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ vm.check() }) { Text("Kurulum") }
            OutlinedButton({ vm.login() }) { Text("Giriş") }
            OutlinedButton({ vm.openInteractive() }) { Text("Termux'ta aç") }
        }
        Text(
            "Komutlar \"${acc.name}\" hesabının OpenCode ortamında ve ${acc.workdir} içinde çalışır. " +
                "Örn: opencode models, ls, git status",
            style = MaterialTheme.typography.bodySmall
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state) {
            items(vm.term) {
                SelectionContainer { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                cmd, { cmd = it }, modifier = Modifier.weight(1f), singleLine = true,
                placeholder = { Text("komut") }
            )
            Button(
                onClick = { vm.runShell(cmd.trim()); cmd = "" },
                enabled = cmd.isNotBlank(), modifier = Modifier.padding(start = 8.dp)
            ) { Text("Çalıştır") }
        }
    }
}

// ------------------------------------------------------------------ Ekip

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TeamScreen(vm: OcderViewModel, pad: PaddingValues) {
    if (vm.accounts.isEmpty()) { NoAccount(pad); return }
    var goal by remember { mutableStateOf("") }
    val sel = remember { mutableStateListOf<String>() }
    Column(Modifier.padding(pad).fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Ekip üyeleri (ilk seçilen lider görevi alır)", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            vm.accounts.forEach { a ->
                FilterChip(
                    selected = a.id in sel,
                    onClick = { if (a.id in sel) sel.remove(a.id) else sel.add(a.id) },
                    label = { Text((if (vm.isBusy(a.id)) "● " else "") + a.name) }
                )
            }
        }
        OutlinedTextField(
            goal, { goal = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("Ortak görev") }, minLines = 2, maxLines = 6
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.startTeam(goal.trim(), sel.toList()) },
                enabled = sel.isNotEmpty() && goal.isNotBlank() && !vm.anyBusy
            ) { Text("Başlat") }
            OutlinedButton({ vm.stopTeam() }, enabled = vm.anyBusy) { Text("Durdur") }
            TextButton({ vm.clearChannel() }) { Text("Kanalı temizle") }
        }
        if (vm.anyBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val state = rememberLazyListState()
        LaunchedEffect(vm.channel.size) { if (vm.channel.isNotEmpty()) state.animateScrollToItem(vm.channel.size - 1) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(vm.channel) { l ->
                if (l.role == Role.ROUTED) {
                    Card(Modifier.fillMaxWidth()) {
                        SelectionContainer {
                            Text("${l.from} → ${l.to}\n${l.text}", Modifier.padding(10.dp))
                        }
                    }
                } else {
                    Text(l.text, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Ayarlar

@Composable
fun SettingsScreen(vm: OcderViewModel, pad: PaddingValues, onEdit: (Account) -> Unit, onDelete: (Account) -> Unit) {
    var cmd by remember { mutableStateOf(vm.settings.ocCmd) }
    var dir by remember { mutableStateOf(vm.settings.defaultDir) }
    var hops by remember { mutableStateOf(vm.settings.maxHops.toString()) }
    Column(
        Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Hesaplar", style = MaterialTheme.typography.titleMedium)
        if (vm.accounts.isEmpty()) Text("Hesap yok.")
        vm.accounts.forEach { a ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(a.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        (a.model.ifBlank { "varsayılan model" }) + " · " + a.workdir +
                            (if (a.hasKey) " · anahtar var" else ""),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row {
                        TextButton({ onEdit(a) }) { Text("Düzenle") }
                        TextButton({ vm.clearChat(a.id) }) { Text("Sohbeti temizle") }
                        TextButton({ onDelete(a) }) { Text("Sil") }
                    }
                }
            }
        }
        HorizontalDivider()
        Text("Genel", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            cmd, { cmd = it; vm.updateSettings(vm.settings.copy(ocCmd = it.trim().ifBlank { "opencode" })) },
            label = { Text("OpenCode komutu") }, modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        OutlinedTextField(
            dir, { dir = it; vm.updateSettings(vm.settings.copy(defaultDir = it.trim())) },
            label = { Text("Yeni hesaplar için varsayılan proje klasörü") }, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            hops, { v ->
                hops = v
                v.toIntOrNull()?.takeIf { it in 1..200 }?.let { vm.updateSettings(vm.settings.copy(maxHops = it)) }
            },
            label = { Text("Ekip: en fazla mesaj atlaması") }, modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable {
            vm.updateSettings(vm.settings.copy(warnHidden = !vm.settings.warnHidden))
        }) {
            Checkbox(vm.settings.warnHidden, { vm.updateSettings(vm.settings.copy(warnHidden = it)) })
            Text("Çoklu hesap uyarısını gösterme")
        }
        HorizontalDivider()
        Text("Termux kurulumu", style = MaterialTheme.typography.titleMedium)
        SelectionContainer {
            Text(
                "1) Termux'ta bir kez çalıştır:\n" +
                    "   mkdir -p ~/.termux && echo \"allow-external-apps=true\" >> ~/.termux/termux.properties\n" +
                    "   termux-setup-storage\n" +
                    "   (sonra Termux'u tamamen kapatıp aç)\n" +
                    "2) Ocder'a \"Termux: komut çalıştır\" iznini ver.\n" +
                    "3) OpenCode'u Termux'a kur; Terminal sekmesindeki \"Kurulum\" ile doğrula.",
                fontFamily = FontFamily.Monospace, fontSize = 12.sp
            )
        }
    }
}
