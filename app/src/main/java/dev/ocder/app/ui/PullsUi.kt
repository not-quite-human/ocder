package dev.ocder.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ocder.shared.CheckState
import dev.ocder.shared.MergeMethod
import dev.ocder.shared.Mergeable
import dev.ocder.shared.PrDetailDto
import dev.ocder.shared.PrState
import dev.ocder.shared.PullRequestDto
import dev.ocder.shared.WorkspaceDto
import dev.ocder.shared.WorkspacePatch
import dev.ocder.shared.WorkspaceType

/** 3.10 PR ekranları: depo başına açık PR listesi, ayrıntı (kontroller, dosyalar, yorumlar) ve işlemler. */

fun checksLabel(c: CheckState?) = when (c) {
    CheckState.SUCCESS -> "✓ yeşil"
    CheckState.FAILURE -> "✗ kırmızı"
    CheckState.PENDING -> "… sürüyor"
    CheckState.NONE, null -> "kontrol yok"
}

@Composable
fun checksColor(c: CheckState?): Color = when (c) {
    CheckState.SUCCESS -> LocalStatusColors.current.success
    CheckState.PENDING -> LocalStatusColors.current.warning
    CheckState.FAILURE -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

fun methodLabel(m: MergeMethod) = when (m) {
    MergeMethod.SQUASH -> "Tek commit (squash)"
    MergeMethod.MERGE -> "Birleştirme commit'i"
    MergeMethod.REBASE -> "Rebase"
}

/** Güvenli bir GitHub adresini tarayıcıda açar; başka adreslere gitmez. */
fun openGithub(ctx: android.content.Context, url: String?) {
    val u = url?.takeIf { it.startsWith("https://github.com/") } ?: return
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }
}

@Composable
fun MergeMethodPicker(selected: MergeMethod, onPick: (MergeMethod) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("Yöntem: ${methodLabel(selected)}"); Icon(Icons.Default.ArrowDropDown, null) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MergeMethod.entries.forEach { m -> DropdownMenuItem(text = { Text(methodLabel(m)) }, onClick = { open = false; onPick(m) }) }
        }
    }
}

/** Çalışma alanı kartındaki PR ayarları: görevler PR olarak mı ilerlesin, birleştirme yöntemi ve test komutu. */
@Composable
fun WorkspacePrSettings(vm: OcderViewModel, w: WorkspaceDto) {
    var test by remember(w.testCommand) { mutableStateOf(w.testCommand.orEmpty()) }
    Column {
        if (w.type == WorkspaceType.GITHUB && w.repo != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Görevler PR olarak açılsın", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Switch(checked = w.pullRequests, onCheckedChange = { vm.patchWorkspace(w.id, WorkspacePatch(pullRequests = it)) })
            }
            if (w.pullRequests) MergeMethodPicker(w.mergeMethod) { vm.patchWorkspace(w.id, WorkspacePatch(mergeMethod = it)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(test, { test = it.take(300) }, label = { Text("Test komutu") }, singleLine = true, modifier = Modifier.weight(1f))
            TextButton(enabled = test.trim() != w.testCommand.orEmpty(), onClick = { vm.patchWorkspace(w.id, WorkspacePatch(testCommand = test.trim())) }) { Text("Kaydet") }
        }
    }
}

@Composable
fun PullListDialog(vm: OcderViewModel, st: UiState, account: String, repo: String, onDismiss: () -> Unit) {
    val list = st.pulls[repo]
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$repo · açık PR'lar") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                when {
                    list == null -> Text("Alınıyor…")
                    list.isEmpty() -> Text("Açık PR yok.")
                    else -> list.forEach { pr ->
                        PullRow(st, pr) { vm.openPull(account, repo, pr.number) }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat") } },
        dismissButton = { TextButton(onClick = { vm.loadPulls(account, repo) }) { Text("Yenile") } },
    )
}

@Composable
private fun PullRow(st: UiState, pr: PullRequestDto, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 6.dp)) {
        Text("#${pr.number} ${pr.title}", style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row {
            Text(checksLabel(pr.checks), color = checksColor(pr.checks), style = MaterialTheme.typography.labelSmall)
            Text(
                "  ·  +${pr.additions} −${pr.deletions} · ${pr.changedFiles} dosya" +
                    (if (pr.draft) " · taslak" else "") + (if (pr.autoMerge) " · auto-merge" else "") +
                    (if (pr.mergeable == Mergeable.CONFLICTING) " · çakışma" else ""),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        val task = pr.taskId?.let { id -> st.tasks.firstOrNull { it.id == id } }
        Text("@${pr.author} · ${pr.headRef} → ${pr.baseRef}" + (task?.let { " · görev: ${it.title}" } ?: ""), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PullDetailDialog(vm: OcderViewModel, st: UiState, account: String, repo: String, d: PrDetailDto) {
    val ctx = LocalContext.current
    val pr = d.pr
    var comment by remember { mutableStateOf("") }
    var method by remember(repo) { mutableStateOf(st.workspaces.firstOrNull { it.repo == repo }?.mergeMethod ?: MergeMethod.SQUASH) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val open = pr.state == PrState.OPEN
    AlertDialog(
        onDismissRequest = { vm.closePullDetail() },
        title = { Text("#${pr.number} ${pr.title}", maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Text(
                    when (pr.state) { PrState.OPEN -> "Açık"; PrState.MERGED -> "Birleştirildi"; PrState.CLOSED -> "Kapatıldı" } +
                        " · ${pr.headRef} → ${pr.baseRef} · +${pr.additions} −${pr.deletions}" +
                        when (pr.mergeable) { Mergeable.CONFLICTING -> " · çakışma var"; Mergeable.MERGEABLE -> " · birleştirilebilir"; Mergeable.UNKNOWN -> "" },
                    style = MaterialTheme.typography.labelMedium,
                )
                if (pr.autoMerge) Text("Auto-merge açık: kontroller yeşil olunca GitHub birleştirir.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { openGithub(ctx, pr.url) }) { Text("GitHub'da aç") }

                Text("Kontroller · ${checksLabel(pr.checks)}", style = MaterialTheme.typography.titleSmall, color = checksColor(pr.checks))
                if (d.checks.isEmpty()) Text("Kontrol yok.", style = MaterialTheme.typography.bodySmall)
                d.checks.forEach { c -> Text("${checksLabel(c.state).take(1)} ${c.name}", color = checksColor(c.state), style = MaterialTheme.typography.bodySmall) }
                if (pr.checks == CheckState.FAILURE) TextButton(onClick = { vm.loadPullLog(account, repo, pr.number) }) { Text("Hata özetini göster") }
                st.pullLog?.let { log ->
                    SelectionContainer { Text(log, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
                }

                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Dosyalar (${d.files.size})", style = MaterialTheme.typography.titleSmall)
                d.files.take(100).forEach { f -> Text("${f.status.take(1).uppercase()} ${f.path}  +${f.additions} −${f.deletions}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }

                if (d.body.isNotBlank()) {
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Text("Açıklama", style = MaterialTheme.typography.titleSmall)
                    SelectionContainer { Text(d.body.take(4_000), style = MaterialTheme.typography.bodySmall) }
                }

                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Yorumlar (${d.comments.size})", style = MaterialTheme.typography.titleSmall)
                d.comments.forEach { c ->
                    Text("@${c.author} · ${c.createdAt.take(16).replace('T', ' ')}" + (c.path?.let { " · $it" } ?: "") + if (c.kind != "comment") " · ${c.kind}" else "", style = MaterialTheme.typography.labelSmall)
                    SelectionContainer { Text(c.body.take(2_000), style = MaterialTheme.typography.bodySmall) }
                }
                if (open) {
                    OutlinedTextField(comment, { comment = it.take(10_000) }, label = { Text("Yorum yaz") }, modifier = Modifier.fillMaxWidth())
                    TextButton(enabled = comment.isNotBlank(), onClick = { vm.commentPull(account, repo, pr.number, comment.trim()); comment = "" }) { Text("Yorumu gönder") }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    MergeMethodPicker(method) { method = it }
                    Row {
                        TextButton(enabled = pr.mergeable != Mergeable.CONFLICTING, onClick = { confirm = "merge" }) { Text("Birleştir") }
                        TextButton(onClick = { confirm = "close" }) { Text("PR'ı kapat", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.closePullDetail() }) { Text("Kapat") } },
    )
    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "merge") "PR #${pr.number} birleştirilsin mi?" else "PR #${pr.number} kapatılsın mı?") },
            text = {
                Text(
                    if (what == "merge") "${pr.headRef} dalı ${pr.baseRef} dalına \"${methodLabel(method)}\" yöntemiyle birleştirilir." +
                        if (pr.checks != CheckState.SUCCESS) " Kontroller yeşil değil (${checksLabel(pr.checks)})." else ""
                    else "PR birleştirilmeden kapatılır; bağlı görev başarısız sayılır.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    if (what == "merge") vm.mergePull(account, repo, pr.number, method) else vm.closePull(account, repo, pr.number)
                }) { Text(if (what == "merge") "Birleştir" else "Kapat") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Vazgeç") } },
        )
    }
}
