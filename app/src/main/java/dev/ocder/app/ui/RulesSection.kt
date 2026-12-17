package dev.ocder.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ocder.shared.RuleDto
import dev.ocder.shared.RuleInput

/**
 * Ortak kurallar: bütün yapay zekâlara ve bütün projelere geçerli. Her yapay zekâ hepsini okumasın diye kurallar
 * haritalanır; "her zaman" olanlar her işe, diğerleri anahtar kelimeleri geçince eklenir.
 */
@Composable
fun RulesSection(vm: OcderViewModel, st: UiState) {
    var editing by remember { mutableStateOf<RuleDto?>(null) }
    var adding by remember { mutableStateOf(false) }
    var showMap by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<RuleDto?>(null) }

    TitleWithInfo(
        "Kuralların", "Kurallar nasıl haritalanır?", style = MaterialTheme.typography.titleMedium, info =
        "Burada yazdığın kurallar Ocder'ın çalıştırdığı bütün yapay zekâlara (OpenCode, Claude Code, Gemini, OpenAI, Anthropic) " +
            "ve bütün projelere geçer: pano görevleri, planlar, yönetici soruları ve doğrudan sohbet.\n\n" +
            "Her yapay zekâ hepsini okumasın diye kurallar haritalanır. \"Her işe ekle\" açık olan kurallar her işin başına tam metniyle konur; " +
            "bunları kısa tut. Diğerleri işin metninde anahtar kelimelerinden biri geçerse eklenir (kelime başında aranır, Türkçe ekler tutar). " +
            "Eklenmeyen kurallar yapay zekâya yalnızca haritada tek satır olarak görünür; işi o konuya dokunursa kuralı dosyadan ya da " +
            "Ocder MCP'deki read_rule aracıyla okur.\n\n" +
            "Doğrudan sohbette kurallar oturumun başında ve kurallar değişince bir kez gönderilir. Dosyalar ~/.ocder/kurallar/ altında da durur.",
    )
    if (st.rules.isEmpty()) Text("Henüz kural yok.", style = MaterialTheme.typography.bodySmall)
    st.rules.forEach { r ->
        Panel(onClick = { editing = r }) {
            Text(r.title, style = MaterialTheme.typography.titleSmall)
            if (r.whenToUse.isNotBlank()) Text(r.whenToUse, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(ruleScope(r.always, r.keywords), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { adding = true }) { Icon(OcderIcons.Add, null); Spacer(Modifier.width(4.dp)); Text("Kural ekle") }
        if (st.rules.isNotEmpty()) TextButton(onClick = { showMap = true; vm.loadRulesMap() }) { Text("Haritayı gör") }
    }

    if (adding || editing != null) RuleDialog(
        editing,
        onSave = { input -> vm.saveRule(editing?.id, input); adding = false; editing = null },
        onDelete = editing?.let { r -> { confirmDelete = r; editing = null } },
        onDismiss = { adding = false; editing = null },
    )
    confirmDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("\"${r.title}\" silinsin mi?") },
            text = { Text("Kural bütün yapay zekâlardan kalkar. Geri alınamaz.") },
            confirmButton = { TextButton(onClick = { vm.deleteRule(r.id); confirmDelete = null }) { Text("Sil") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Vazgeç") } },
        )
    }
    if (showMap) AlertDialog(
        onDismissRequest = { showMap = false },
        title = { Text("Kural haritası") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SelectionContainer {
                    Text(
                        st.rulesMap?.map ?: "Yükleniyor…",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = OcderMono),
                    )
                }
                st.rulesMap?.dir?.let { Text("Dosyalar: $it", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        confirmButton = { TextButton(onClick = { showMap = false }) { Text("Kapat") } },
    )
}

@Composable
private fun RuleDialog(rule: RuleDto?, onSave: (RuleInput) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(rule?.title ?: "") }
    var whenToUse by remember { mutableStateOf(rule?.whenToUse ?: "") }
    var keywords by remember { mutableStateOf(rule?.keywords?.joinToString(", ") ?: "") }
    var always by remember { mutableStateOf(rule?.always ?: false) }
    var body by remember { mutableStateOf(rule?.body ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (rule == null) "Yeni kural" else "Kuralı düzenle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FormField(title, { title = it.take(80) }, "Başlık", placeholder = "ör. Commit ve PR")
                OutlinedTextField(
                    body, { body = it.take(20_000) }, Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    label = { Text("Kural") }, placeholder = { Text("Yapay zekânın uyacağı kural") }, shape = MaterialTheme.shapes.medium,
                )
                Row(
                    Modifier.fillMaxWidth().toggleable(always, role = Role.Switch, onValueChange = { always = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Her işe ekle")
                        Text("Kısa ve her işte geçerli kurallar için", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = always, onCheckedChange = null)
                }
                if (!always) {
                    FormField(
                        keywords, { keywords = it.take(400) }, "Anahtar kelimeler", placeholder = "ör. commit, pr, git",
                        infoTitle = "Anahtar kelimeler", info = "Virgülle ayır. İşin metninde bunlardan biri geçerse kural tam metniyle eklenir. Boş bırakırsan kural yalnızca haritada görünür.",
                    )
                    FormField(
                        whenToUse, { whenToUse = it.take(200) }, "Ne zaman okunmalı", placeholder = "ör. commit atarken ya da PR açarken",
                        infoTitle = "Ne zaman okunmalı", info = "Haritada kuralın yanına yazılan tek cümle. Yapay zekâ işine uyuyorsa kuralı kendisi açıp okur.",
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank() && body.isNotBlank(), onClick = {
                onSave(RuleInput(title.trim(), body.trim(), whenToUse.trim(), if (always) emptyList() else parseKeywords(keywords), always))
            }) { Text("Kaydet") }
        },
        dismissButton = {
            Row {
                onDelete?.let { TextButton(onClick = it) { Text("Sil", color = MaterialTheme.colorScheme.error) } }
                TextButton(onClick = onDismiss) { Text("Vazgeç") }
            }
        },
    )
}
