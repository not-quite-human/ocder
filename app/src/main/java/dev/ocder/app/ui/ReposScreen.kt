package dev.ocder.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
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

/** GitHub hesapları, tüm depoları tek listede, ve ajanların çalıştığı çalışma alanları. */
@Composable
fun ReposScreen(vm: OcderViewModel, st: UiState) {
    var addLocal by remember { mutableStateOf(false) }
    var newRepo by remember { mutableStateOf(false) }
    var runsOf by remember { mutableStateOf<RepoDto?>(null) }
    // 3.10 PR listesi açık olan depo: (hesap, sahip/depo)
    var pullsOf by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun showPulls(account: String, repo: String) { pullsOf = account to repo; vm.loadPulls(account, repo) }

    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Çalışma alanları", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { addLocal = true }) { Text("+ Yerel klasör") }
            }
        }
        items(st.workspaces, key = { "w" + it.id }) { w ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(w.name, style = MaterialTheme.typography.titleSmall)
                            Text((w.repo ?: w.path) + " · ${w.branch}", style = MaterialTheme.typography.bodySmall)
                            val users = st.agents.filter { it.workspaceId == w.id }.joinToString { it.name }
                            if (users.isNotEmpty()) Text("Hesaplar: $users", style = MaterialTheme.typography.labelSmall)
                        }
                        if (w.repo != null && w.githubAccountId != null) TextButton(onClick = { showPulls(w.githubAccountId!!, w.repo!!) }) { Text("PR'lar") }
                        TextButton(onClick = { vm.deleteWorkspace(w.id) }) { Text("Kaldır") }
                    }
                    var settings by remember { mutableStateOf(false) }
                    TextButton(onClick = { settings = !settings }) { Text(if (settings) "Ayarları gizle" else "Ayarlar") }
                    if (settings) WorkspacePrSettings(vm, w)
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("GitHub hesapları", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.addGithub() }) { Text("+ Hesap bağla") }
            }
        }
        items(st.github, key = { "gh" + it.id }) { g -> GithubCard(g, onRemove = { vm.removeGithub(g.id) }) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Depolar", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(enabled = st.github.any { it.state == GithubState.ACTIVE }, onClick = { newRepo = true }) { Text("+ Yeni") }
                TextButton(enabled = st.github.any { it.state == GithubState.ACTIVE }, onClick = { vm.loadRepos(true) }) { Text("Yenile") }
            }
        }
        items(st.repos, key = { "r" + it.accountId + it.fullName }) { r ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(r.fullName + if (r.private) "  🔒" else "", style = MaterialTheme.typography.titleSmall)
                    Text("@${r.accountLogin} · ${r.defaultBranch} · ${r.updatedAt.take(10)}", style = MaterialTheme.typography.labelSmall)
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
    }

    if (addLocal) AddLocalDialog(onAdd = { vm.createWorkspace(it); addLocal = false }, onDismiss = { addLocal = false })
    if (newRepo) NewRepoDialog(st.github.filter { it.state == GithubState.ACTIVE }, onCreate = { vm.createRepo(it); newRepo = false }, onDismiss = { newRepo = false })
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
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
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
                GithubState.ACTIVE -> Text("Bağlı", style = MaterialTheme.typography.labelSmall)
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
