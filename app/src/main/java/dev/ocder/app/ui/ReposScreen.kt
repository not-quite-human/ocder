package dev.ocder.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ocder.shared.GithubAccountDto
import dev.ocder.shared.GithubState
import dev.ocder.shared.NewRepo
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.RepoDto
import dev.ocder.shared.WorkspaceType

/** GitHub hesapları, tüm depoları tek listede (aranabilir), ve ajanların çalıştığı çalışma alanları. */
@Composable
fun ReposScreen(vm: OcderViewModel, st: UiState, startAddLocal: Boolean = false, onIntentUsed: () -> Unit = {}) {
    var addLocal by remember { mutableStateOf(false) }
    var newRepo by remember { mutableStateOf(false) }
    var runsOf by remember { mutableStateOf<RepoDto?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var account by rememberSaveable { mutableStateOf<String?>(null) }
    // 3.10 PR listesi açık olan depo: (hesap, sahip/depo)
    var pullsOf by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun showPulls(account: String, repo: String) { pullsOf = account to repo; vm.loadPulls(account, repo) }
    val ghActive = st.github.filter { it.state == GithubState.ACTIVE }
    val shown = filterRepos(st.repos, query, account)
    LaunchedEffect(startAddLocal) { if (startAddLocal) { addLocal = true; onIntentUsed() } }
    // GitHub bağlıysa ve liste boşsa depoları bir kez kendiliğinden getir.
    LaunchedEffect(ghActive.size) { if (ghActive.isNotEmpty() && st.repos.isEmpty()) vm.loadRepos(false) }

    LazyColumn(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            ScreenHeader("Depolar", "Çalışma alanları ve GitHub") {
                FilledTonalButton(onClick = { addLocal = true }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Klasör") }
            }
        }
        item { SectionTitle("Çalışma alanları") { StatusChip("${st.workspaces.size}", Tone.NEUTRAL) } }
        if (st.workspaces.isEmpty()) item {
            EmptyState(
                Icons.AutoMirrored.Filled.List, "Çalışma alanı yok",
                "Ajanların çalışacağı bir klasör ekle ya da aşağıdan bir GitHub deposunu çalışma alanı yap.",
                "Klasör ekle",
            ) { addLocal = true }
        }
        items(st.workspaces, key = { "w" + it.id }) { w ->
            OcderCard(Modifier.animateItem()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(w.name, style = MaterialTheme.typography.titleSmall)
                        Text((w.repo ?: w.path) + " · ${w.branch}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val users = st.agents.filter { it.workspaceId == w.id }.joinToString { it.name }
                        if (users.isNotEmpty()) Text("Hesaplar: $users", style = MaterialTheme.typography.labelSmall)
                    }
                    StatusChip(if (w.type == WorkspaceType.LOCAL) "yerel" else "GitHub", Tone.NEUTRAL)
                }
                var settings by remember { mutableStateOf(false) }
                Row {
                    if (w.repo != null && w.githubAccountId != null) TextButton(onClick = { showPulls(w.githubAccountId!!, w.repo!!) }) { Text("PR'lar") }
                    TextButton(onClick = { settings = !settings }) { Text(if (settings) "Ayarları gizle" else "Ayarlar") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { vm.deleteWorkspace(w.id) }) { Text("Kaldır", color = MaterialTheme.colorScheme.error) }
                }
                AnimatedVisibility(settings) { Column { WorkspacePrSettings(vm, w) } }
            }
        }
        item {
            SectionTitle("GitHub hesapları") { TextButton(onClick = { vm.addGithub() }) { Icon(Icons.Default.Add, null); Text("Bağla") } }
        }
        if (st.github.isEmpty()) item {
            Text(
                "GitHub hesabı bağlarsan depolarını buradan çalışma alanı yapabilir, PR ve derlemeleri izleyebilirsin.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(st.github, key = { "gh" + it.id }) { g -> GithubCard(g, onRemove = { vm.removeGithub(g.id) }) }
        if (ghActive.isNotEmpty()) {
            item {
                SectionTitle("Depolar") {
                    TextButton(onClick = { newRepo = true }) { Text("Yeni") }
                    IconButton(onClick = { vm.loadRepos(true) }) { Icon(Icons.Default.Refresh, "Yenile") }
                }
            }
            item {
                OutlinedTextField(
                    query, { query = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Temizle") } },
                    placeholder = { Text("Depo ara") },
                )
                if (ghActive.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(account == null, { account = null }, label = { Text("Tümü") })
                    ghActive.forEach { a -> FilterChip(account == a.id, { account = if (account == a.id) null else a.id }, label = { Text("@${a.login}") }) }
                }
            }
            if (shown.isEmpty()) item {
                Text(
                    if (st.repos.isEmpty()) "Depo listesi boş. Yenile'ye dokun." else "Aramana uyan depo yok.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(if (ghActive.isEmpty()) emptyList() else shown, key = { "r" + it.accountId + it.fullName }) { r ->
            OcderCard(Modifier.animateItem()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.fullName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (r.private) Icon(Icons.Default.Lock, "Gizli", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("@${r.accountLogin} · ${r.defaultBranch} · ${r.updatedAt.take(10)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                r.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Row {
                    val cloned = st.workspaces.any { it.repo == r.fullName }
                    TextButton(enabled = !cloned, onClick = { vm.clone(r.accountId, r.fullName) }) { Text(if (cloned) "Klonlandı" else "Çalışma alanı yap") }
                    TextButton(onClick = { runsOf = r; vm.loadRuns(r.accountId, r.fullName) }) { Text("Derlemeler") }
                    TextButton(onClick = { showPulls(r.accountId, r.fullName) }) { Text("PR'lar") }
                }
            }
        }
    }

    if (addLocal) AddLocalDialog(onAdd = { vm.createWorkspace(it); addLocal = false }, onDismiss = { addLocal = false })
    if (newRepo) NewRepoDialog(ghActive, onCreate = { vm.createRepo(it); newRepo = false }, onDismiss = { newRepo = false })
    pullsOf?.let { (acc, repo) ->
        val d = st.pullDetail
        if (d != null) PullDetailDialog(vm, st, acc, repo, d)
        else PullListDialog(vm, st, acc, repo, onDismiss = { pullsOf = null })
    }
    runsOf?.let { r ->
        AlertDialog(
            onDismissRequest = { runsOf = null },
            title = { Text("${r.fullName} derlemeleri") },
            text = {
                LazyColumn {
                    items(st.runs) { run ->
                        Text("${run.conclusion ?: run.status} · ${run.name} · ${run.branch ?: ""} · ${run.createdAt.take(16)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { runsOf = null }) { Text("Kapat") } },
        )
    }
}

@Composable
private fun GithubCard(g: GithubAccountDto, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    OcderCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.login?.let { "@$it" } ?: "Giriş bekleniyor", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = onRemove) { Text("Çıkar") }
            }
            when (g.state) {
                GithubState.PENDING -> g.deviceCode?.let { code ->
                    Text("Kod: $code", style = MaterialTheme.typography.headlineSmall)
                    Text("GitHub'da sadece bu kodu girip onayla; gerisi Ocder içinden yapılır.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("kod", code))
                        val url = g.verificationUrl?.takeIf { it.startsWith("https://github.com/") } ?: "https://github.com/login/device"
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }) { Text("Kodu kopyala ve GitHub'ı aç") }
                }
                GithubState.ERROR -> Text(g.error ?: "hata", color = MaterialTheme.colorScheme.error)
                GithubState.ACTIVE -> StatusChip("bağlı", Tone.SUCCESS)
            }
        }
    }
}

@Composable
private fun AddLocalDialog(onAdd: (NewWorkspace) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var path by remember { mutableStateOf("~/storage/downloads/") }
    var test by remember { mutableStateOf("") }
    var init by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yerel klasör") },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Ad") }, singleLine = true)
                OutlinedTextField(path, { path = it.take(300) }, label = { Text("Termux'taki yol") }, singleLine = true)
                OutlinedTextField(test, { test = it.take(300) }, label = { Text("Test komutu (isteğe bağlı)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(init, { init = it }); Text("Git deposu değilse oluştur") }
                Text("İndirilenler klasörü için Termux'ta bir kez `termux-setup-storage` çalıştır.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && path.isNotBlank(), onClick = {
                onAdd(NewWorkspace(name.trim(), WorkspaceType.LOCAL, path.trim(), testCommand = test.trim().ifBlank { null }, initGit = init))
            }) { Text("Ekle") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
private fun NewRepoDialog(accounts: List<GithubAccountDto>, onCreate: (NewRepo) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var acc by remember { mutableStateOf(accounts.firstOrNull()?.id) }
    var priv by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yeni depo") },
        text = {
            Column {
                OutlinedTextField(name, { name = it.filter { c -> c.isLetterOrDigit() || c in "-_." }.take(100) }, label = { Text("Ad") }, singleLine = true)
                accounts.forEach { a -> Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(acc == a.id, { acc = a.id }); Text("@${a.login}") } }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(priv, { priv = it }); Text("Gizli") }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank() && acc != null, onClick = { onCreate(NewRepo(acc!!, name, priv)) }) { Text("Oluştur") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}
