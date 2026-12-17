package dev.ocder.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import dev.ocder.shared.AgentKind

/** Platforma göre modelin nereden geldiği (bilgi düğmesinin arkasında). */
fun modelSourceInfo(kind: AgentKind): String = when (kind) {
    AgentKind.OPENCODE -> "Liste OpenCode'un bu hesapta kullanabildiği modellerdir (opencode models): OpenCode'da giriş yaptığın sağlayıcılar, " +
        "bağlı Gemini anahtarı ve OpenCode'un ücretsiz modelleri. Yeni bir sağlayıcıya giriş yaptıysan Yenile'ye dokun."
    AgentKind.CLAUDE_CODE -> "Claude Code'un takma adları. opus, sonnet ve haiku her zaman o ailenin güncel modelini kullanır; " +
        "[1m] olanlar 1 milyon token bağlam penceresi açar, opusplan planlamada opus, uygulamada sonnet kullanır. Tam model adını da yazabilirsin."
    AgentKind.GEMINI -> "Liste, bağlı Google AI Studio anahtarının erişebildiği ve sohbet edebilen Gemini modelleridir."
    AgentKind.OPENAI -> "Liste, bağlı OpenAI anahtarının erişebildiği sohbet modelleridir (gömme, ses ve görüntü modelleri gizlenir)."
    AgentKind.ANTHROPIC -> "Liste, bağlı Anthropic anahtarının erişebildiği Claude modelleridir."
}

/**
 * Platforma özel model seçme ekranı: arama, sağlayıcıya göre gruplar ve elle yazma. [models] null ise henüz
 * yüklenmemiştir; [loading] doğruyken bekleme göstergesi çıkar.
 */
@Composable
fun ModelPickerDialog(
    kind: AgentKind,
    current: String,
    models: List<String>?,
    loading: Boolean,
    onRefresh: (() -> Unit)?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(models, query) { groupModels(filterModels(models.orEmpty(), query)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { TitleWithInfo("${kindLabel(kind)} modeli", "Bu liste nereden geliyor?", modelSourceInfo(kind)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    query, { query = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Ara ya da model adı yaz") }, leadingIcon = { Icon(OcderIcons.Search, null) },
                    shape = MaterialTheme.shapes.medium,
                )
                if (query.isNotBlank() && models?.contains(query.trim()) != true) {
                    TextButton(onClick = { onPick(query.trim()) }) { Text("\"${query.trim()}\" kullan") }
                }
                when {
                    loading -> Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
                    models == null -> Text("Modeller henüz alınmadı.", style = MaterialTheme.typography.bodySmall)
                    models.isEmpty() -> Text("Kullanılabilir model bulunamadı. Girişi ya da anahtarı kontrol et.", style = MaterialTheme.typography.bodySmall)
                    else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                        item {
                            ModelRow("Varsayılan", "Platformun varsayılan modeli", current.isBlank()) { onPick("") }
                        }
                        shown.forEach { (provider, list) ->
                            if (provider.isNotEmpty() && shown.size > 1) item(key = "h-$provider") {
                                Text(provider, Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            items(list, key = { it }) { m ->
                                ModelRow(m.substringAfter('/').takeIf { provider.isNotEmpty() } ?: m, null, m == current) { onPick(m) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat") } },
        dismissButton = onRefresh?.let { r -> { TextButton(enabled = !loading, onClick = r) { Text("Yenile") } } },
    )
}

@Composable
private fun ModelRow(name: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = OcderMono))
            sub?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (selected) Icon(OcderIcons.Check, "Seçili", tint = MaterialTheme.colorScheme.primary)
    }
}
