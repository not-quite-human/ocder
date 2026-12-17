package dev.ocder.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.NewApiKey
import dev.ocder.shared.UsageScope
import java.util.Locale

/** 2.5 API anahtarları: bir kez girilir, daemon'da şifreli durur; burada yalnızca son 4 hane görünür. */
@Composable
fun KeysSection(vm: OcderViewModel, st: UiState) {
    var adding by remember { mutableStateOf(false) }
    if (st.keys.isEmpty()) Text("Henüz anahtar yok. Gemini, ChatGPT ya da Claude ajanı için önce anahtar ekle.", style = MaterialTheme.typography.bodySmall)
    st.keys.forEach { k ->
        val users = st.agents.filter { k.id in it.keyIds }.joinToString { it.name }
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${k.label} · ${kindLabel(k.provider)}", style = MaterialTheme.typography.bodyMedium)
                    Text("${k.hint} · ${k.requestsPerMin} istek/dk · ${k.tokensPerMin} token/dk" + limits(k.dailyTokenLimit, k.dailyCostLimit), style = MaterialTheme.typography.labelSmall)
                    if (users.isNotEmpty()) Text("Kullanan: $users", style = MaterialTheme.typography.labelSmall)
                }
                if (k.provider == AgentKind.GEMINI) TextButton(onClick = { vm.loadKeyModels(k.id) }) { Text("Dene") }
                TextButton(enabled = users.isEmpty(), onClick = { vm.deleteKey(k.id) }) { Text("Sil") }
            }
        }
    }
    OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { adding = true }) { Text("+ Anahtar ekle") }
    if (adding) AddKeyDialog(onAdd = { vm.addKey(it); adding = false }, onDismiss = { adding = false })
}

private fun limits(tokens: Long, cost: Double) = buildString {
    if (tokens > 0) append(" · günde $tokens token")
    if (cost > 0) append(" · günde $" + String.format(Locale.US, "%.2f", cost))
}

private fun keyPage(k: AgentKind) = when (k) {
    AgentKind.GEMINI -> "https://aistudio.google.com/apikey"
    AgentKind.OPENAI -> "https://platform.openai.com/api-keys"
    AgentKind.ANTHROPIC -> "https://platform.claude.com/settings/keys"
    else -> null
}

@Composable
fun AddKeyDialog(onAdd: (NewApiKey) -> Unit, onDismiss: () -> Unit, initialKind: AgentKind = AgentKind.GEMINI) {
    var kind by remember { mutableStateOf(initialKind) }
    var label by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var rpm by remember { mutableStateOf("60") }
    var tpm by remember { mutableStateOf("1000000") }
    var dayTokens by remember { mutableStateOf("") }
    var dayCost by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { TitleWithInfo("API anahtarı ekle", "API anahtarı", KEY_DIALOG_INFO) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                KindPicker(kind, apiOnly = true) { kind = it }
                FormField(label, { label = it.take(40) }, "Ad", placeholder = "ör. kişisel", infoTitle = "Ad",
                    info = "Anahtarı listede tanıman için kısa bir ad. Yalnızca sende görünür.")
                FormField(
                    value, { value = it.trim().take(500) }, "Anahtar", infoTitle = "Anahtar nereden alınır?",
                    info = "Anahtarı sağlayıcının sitesinde oluşturup buraya yapıştır. Bir kez gönderilir, daemon'da şifreli saklanır ve bir daha okunamaz; " +
                        "panelde yalnızca son 4 hanesi görünür.",
                    infoLink = keyPage(kind)?.let { "Siteyi aç" to it },
                    visual = PasswordVisualTransformation(),
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                )
                GroupHeader("Hız sınırı", "Hız sınırı",
                    "Sağlayıcının bu anahtar için izin verdiği dakikalık istek ve token sayısı. Ocder bu sınıra yaklaşınca anahtarı bir süre dinlendirir. " +
                        "Emin değilsen varsayılanları bırak.")
                FieldPair(rpm, { rpm = it.filter(Char::isDigit).take(6) }, "İstek/dk", tpm, { tpm = it.filter(Char::isDigit).take(9) }, "Token/dk")
                GroupHeader("Günlük sınır (isteğe bağlı)", "Günlük sınır",
                    "Bu anahtarla bir günde harcanabilecek en fazla token ve dolar. Boş bırakırsan sınır yoktur.")
                FieldPair(dayTokens, { dayTokens = it.filter(Char::isDigit).take(12) }, "Token", dayCost, { dayCost = it.take(10) }, "Dolar", decimal = true)
            }
        },
        confirmButton = {
            TextButton(enabled = label.isNotBlank() && value.length >= 8, onClick = {
                onAdd(NewApiKey(kind, label.trim(), value, rpm.toIntOrNull() ?: 60, tpm.toIntOrNull() ?: 1_000_000,
                    dayTokens.toLongOrNull() ?: 0, dayCost.replace(',', '.').toDoubleOrNull() ?: 0.0))
            }) { Text("Kaydet") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

private const val KEY_DIALOG_INFO =
    "Gemini, ChatGPT ya da Claude API hesapları bu anahtarlarla çalışır.\n\n" +
        "1. Sağlayıcıyı seç ve anahtarı sağlayıcının sitesinden al (Anahtar alanındaki i düğmesi siteyi açar).\n" +
        "2. Anahtarı yapıştır ve kaydet.\n" +
        "3. Yeni hesap eklerken bu anahtarı işaretle.\n\n" +
        "Birden çok hesabı yalnızca ücretsiz kotayı aşmak için kullanmak sağlayıcının koşullarına aykırı olabilir; sorumluluk sende."

/** 2.6-2.8 Yönlendirme tablosu: her rol için sıralı ajan listesi (yukarı/aşağı ile sıralanır). */
@Composable
fun RoutingSection(vm: OcderViewModel, st: UiState) {
    var newRole by remember { mutableStateOf(false) }
    GroupHeader("Roller", "Yönlendirme nasıl çalışır?",
        "Görev bir role düşünce o rolün listesindeki ilk müsait hesap kullanılır: boşta, sınırda değil ve bütçesi var. Liste boşsa hedefin üyeleri kullanılır.")
    st.roles.forEach { r ->
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (!r.builtIn) TextButton(onClick = { vm.deleteRole(r.id) }) { Text("Sil") }
                }
                r.agentIds.forEachIndexed { i, id ->
                    val a = st.agents.firstOrNull { it.id == id }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}. ${a?.name ?: id}" + (a?.let { " · ${kindLabel(it.kind)}" } ?: ""), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(enabled = i > 0, onClick = { vm.setRoleAgents(r.id, r.agentIds.toMutableList().apply { add(i - 1, removeAt(i)) }) }) { Icon(OcderIcons.ChevronUp, "yukarı") }
                        IconButton(enabled = i < r.agentIds.size - 1, onClick = { vm.setRoleAgents(r.id, r.agentIds.toMutableList().apply { add(i + 1, removeAt(i)) }) }) { Icon(OcderIcons.ChevronDown, "aşağı") }
                        IconButton(onClick = { vm.setRoleAgents(r.id, r.agentIds - id) }) { Icon(OcderIcons.Close, "çıkar") }
                    }
                }
                AgentAdder(st.agents.filter { it.id !in r.agentIds }) { vm.setRoleAgents(r.id, r.agentIds + it) }
            }
        }
    }
    OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { newRole = true }) { Text("+ Rol ekle") }
    if (newRole) NewRoleDialog(onCreate = { id, n -> vm.createRole(id, n); newRole = false }, onDismiss = { newRole = false })
}

@Composable
private fun AgentAdder(agents: List<AgentDto>, onAdd: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (agents.isEmpty()) return
    Box {
        TextButton(onClick = { open = true }) { Text("+ Ajan ekle"); Icon(OcderIcons.ChevronDown, null) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            agents.forEach { a -> DropdownMenuItem(text = { Text("${a.name} · ${kindLabel(a.kind)}") }, onClick = { open = false; onAdd(a.id) }) }
        }
    }
}

@Composable
private fun NewRoleDialog(onCreate: (String, String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val id = name.lowercase(Locale.ROOT).map { c -> when (c) { 'ç' -> 'c'; 'ğ' -> 'g'; 'ı' -> 'i'; 'ö' -> 'o'; 'ş' -> 's'; 'ü' -> 'u'; else -> c } }
        .joinToString("").replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yeni rol") },
        text = { Column { OutlinedTextField(name, { name = it.take(40) }, label = { Text("Rol adı (ör. Güvenlik incelemesi)") }, singleLine = true); Text("Kimlik: ${id.ifEmpty { "-" }}", style = MaterialTheme.typography.labelSmall) } },
        confirmButton = { TextButton(enabled = id.length >= 2, onClick = { onCreate(id, name.trim()) }) { Text("Ekle") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

/** 2.12 Günlük kullanım: son 14 gün toplam token çubukları ve bugünkü ajan/anahtar kullanımı. */
@Composable
fun UsageSection(vm: OcderViewModel, st: UiState) {
    LaunchedEffect(st.agents.size) { vm.loadUsage() }
    val u = st.usage ?: run { Text("Yükleniyor…", style = MaterialTheme.typography.bodySmall); return }
    val days = u.usage.filter { it.scope == UsageScope.AGENT }.groupBy { it.day }.toSortedMap()
    val max = days.values.maxOfOrNull { l -> l.sumOf { it.tokens } }?.coerceAtLeast(1) ?: 1
    if (days.isEmpty()) Text("Henüz kullanım yok.", style = MaterialTheme.typography.bodySmall)
    else Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        days.forEach { (_, l) ->
            val frac = l.sumOf { it.tokens }.toFloat() / max
            Box(Modifier.weight(1f).fillMaxHeight(frac.coerceAtLeast(0.02f)).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(MaterialTheme.colorScheme.primary))
        }
    }
    if (days.isNotEmpty()) Text("${days.firstKey()} – ${days.lastKey()} · günlük toplam token", style = MaterialTheme.typography.labelSmall)
    Text("Bugün (${u.day})", style = MaterialTheme.typography.labelMedium)
    st.agents.forEach { a ->
        val row = u.usage.firstOrNull { it.scope == UsageScope.AGENT && it.ref == a.id && it.day == u.day }
        val ex = a.id in u.exhausted
        Text(
            "${a.name}: ${row?.tokens ?: 0} token · $" + String.format(Locale.US, "%.3f", row?.cost ?: 0.0) + limits(a.dailyTokenLimit, a.dailyCostLimit).replace(" · günde", " / sınır") +
                if (ex) " · BÜTÇE DOLDU" else "",
            color = if (ex) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Row {
        TextButton(onClick = { vm.loadUsage() }) { Text("Yenile") }
        TextButton(onClick = { vm.clearCache() }) { Text("Yanıt önbelleğini temizle") }
    }
}

/**
 * Gemini (Google AI Studio) anahtarı seçimi: tek seçim, "Yok" seçeneğiyle. OpenCode hesabına bağlanan anahtarla
 * OpenCode `google/…` modellerini kullanır. Anahtar yoksa buradan eklenir.
 */
@Composable
fun GeminiKeyPicker(keys: List<dev.ocder.shared.ApiKeyDto>, selected: String?, onAddKey: () -> Unit, onPick: (String?) -> Unit) {
    val gemini = keys.filter { it.provider == AgentKind.GEMINI }
    GroupHeader(
        "Gemini anahtarı (isteğe bağlı)", "Gemini anahtarı",
        "Google AI Studio'dan aldığın Gemini API anahtarı. Bağlarsan bu OpenCode hesabı google/… modellerini " +
            "bu anahtarla kullanır; OpenCode'da ayrıca giriş yapman gerekmez. Anahtar daemon'da şifreli durur ve hesabın klasöründe " +
            "yalnızca OpenCode'un okuyabildiği bir dosyaya yazılır. Değişiklik hesap yeniden başlatılınca geçerli olur.",
    )
    Row(Modifier.fillMaxWidth().clickable { onPick(null) }, verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected == null, onClick = { onPick(null) }); Text("Yok")
    }
    gemini.forEach { k ->
        Row(Modifier.fillMaxWidth().clickable { onPick(k.id) }, verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected == k.id, onClick = { onPick(k.id) }); Text("${k.label} ${k.hint}")
        }
    }
    TextButton(onClick = onAddKey) { Text(if (gemini.isEmpty()) "AI Studio anahtarı ekle" else "Başka anahtar ekle") }
}

/** Anahtarın erişebildiği modeller; dokununca model alanına yazılır. */
@Composable
fun ModelChips(models: List<String>, selected: String, prefix: String = "", onPick: (String) -> Unit) {
    if (models.isEmpty()) return
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        models.forEach { m ->
            val v = prefix + m
            androidx.compose.material3.FilterChip(selected = selected == v, onClick = { onPick(v) }, label = { Text(m, maxLines = 1) })
        }
    }
}
