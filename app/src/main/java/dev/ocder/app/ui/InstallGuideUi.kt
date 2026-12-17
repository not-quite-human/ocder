package dev.ocder.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ocder.shared.AgentKind
import kotlinx.coroutines.delay

/** Komut kutusu: tek başına seçilebilen mono metin ve Kopyala düğmesi. */
@Composable
fun CommandBox(command: String) {
    val ctx = LocalContext.current
    var copied by remember(command) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f)) {
                Text(command, fontFamily = OcderMono, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { copyText(ctx, "komut", command); copied = true }) { Text(if (copied) "Kopyalandı" else "Kopyala") }
        }
    }
}

/** Bir aracın rehberi: destek durumu, kısa özet, adımlar, not ve resmî kaynak. */
@Composable
fun InstallGuideBody(guide: InstallGuide) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusChip(guide.support.label, guide.support.tone)
        Text(guide.summary, style = MaterialTheme.typography.bodyMedium)
        guide.steps.forEachIndexed { i, step ->
            Text("${i + 1}. ${step.text}", style = MaterialTheme.typography.bodyMedium)
            step.command?.let { CommandBox(it) }
        }
        guide.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        TextButton(onClick = {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(guide.source)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }) { Text("Resmî kaynağı aç") }
    }
}

/** Seçili sağlayıcının kurulum rehberini açan "i" düğmesi. */
@Composable
fun InstallGuideButton(kind: AgentKind) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(OcderIcons.Info, "${kindLabel(kind)} kurulum rehberi", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
    if (open) InstallGuideDialog(kind) { open = false }
}

@Composable
fun InstallGuideDialog(kind: AgentKind, onDismiss: () -> Unit) {
    val guides = guidesFor(kind)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${kindLabel(kind)} kurulumu", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                guideIntro(kind)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                guides.forEach { g ->
                    if (guides.size > 1 || guideIntro(kind) != null) Text(g.name, style = MaterialTheme.typography.titleMedium)
                    InstallGuideBody(g)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tamam") } },
    )
}

/** Yardım ekranındaki tam liste: her araç açılır bir bölüm. */
@Composable
fun InstallGuideList() {
    installGuides.forEach { g ->
        ExpandableSection(g.name, g.support.label) { InstallGuideBody(g) }
    }
}
