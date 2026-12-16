package dev.ocder.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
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
    Text("API anahtarları", style = MaterialTheme.typography.titleMedium)
    if (st.keys.isEmpty()) Text("Henüz anahtar yok. Gemini, ChatGPT ya da Claude ajanı için önce anahtar ekle.", style = MaterialTheme.typography.bodySmall)
    st.keys.forEach { k ->
        val users = st.agents.filter { k.id in it.keyIds }.joinToString { it.name }
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${k.label} · ${kindLabel(k.provider)}", style = MaterialTheme.typography.bodyMedium)
                    Text("${k.hint} · ${k.requestsPerMin} istek/dk · ${k.tokensPerMin} token/dk" + limits(k.dailyTokenLimit, k.dailyCostLimit), style = MaterialTheme.typography.labelSmall)
                    if (users.isNotEmpty()) Text("Kullanan: $users", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(enabled = users.isEmpty(), onClick = { vm.deleteKey(k.id) }) { Text("Sil") }
            }
        }
    }
    OutlinedButton(onClick = { adding = true }) { Text("+ Anahtar ekle") }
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
private fun AddKeyDialog(onAdd: (NewApiKey) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var kind by remember { mutableStateOf(AgentKind.GEMINI) }
    var label by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var rpm by remember { mutableStateOf("60") }
    var tpm by remember { mutableStateOf("1000000") }
    var dayTokens by remember { mutableStateOf("") }
    var dayCost by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("API anahtarı ekle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                KindPicker(kind, apiOnly = true) { kind = it }
                keyPage(kind)?.let { url ->
                    TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                        Text("Anahtarı sağlayıcının sitesinden al")
                    }
                }
                OutlinedTextField(label, { label = it.take(40) }, label = { Text("Ad (ör. kişisel)") }, singleLine = true)
                OutlinedTextField(
                    value, { value = it.trim().take(500) }, label = { Text("Anahtar") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                )
                Row {
                    OutlinedTextField(rpm, { rpm = it.filter(Char::isDigit).take(6) }, label = { Text("İstek/dk") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(tpm, { tpm = it.filter(Char::isDigit).take(9) }, label = { Text("Token/dk") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row {
                    OutlinedTextField(dayTokens, { dayTokens = it.filter(Char::isDigit).take(12) }, label = { Text("Günlük token") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(dayCost, { dayCost = it.take(10) }, label = { Text("Günlük $") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Text(
                    "Anahtar bir kez gönderilir, daemon'da şifreli saklanır ve bir daha okunamaz. Birden çok hesabı yalnızca ücretsiz kotayı " +
                        "aşmak için kullanmak sağlayıcının koşullarına aykırı olabilir; sorumluluk sende.",
                    style = MaterialTheme.typography.bodySmall,
                )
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

/** 2.6-2.8 Yönlendirme tablosu: her rol için sıralı ajan listesi (yukarı/aşağı ile sıralanır). */
@Composable
fun RoutingSection(vm: OcderViewModel, st: UiState) {
    var newRole by remember { mutableStateOf(false) }
    Text("Yönlendirme tablosu", style = MaterialTheme.typography.titleMedium)
    Text("Görev rolüne düşünce listedeki ilk müsait ajan kullanılır (boşta, sınırda değil, bütçesi var). Liste boşsa hedefin üyeleri kullanılır.", style = MaterialTheme.typography.bodySmall)
    st.roles.forEach { r ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (!r.builtIn) TextButton(onClick = { vm.deleteRole(r.id) }) { Text("Sil") }
                }
                r.agentIds.forEachIndexed { i, id ->
                    val a = st.agents.firstOrNull { it.id == id }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}. ${a?.name ?: id}" + (a?.let { " · ${kindLabel(it.kind)}" } ?: ""), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(enabled = i > 0, onClick = { vm.setRoleAgents(r.id, r.agentIds.toMutableList().apply { add(i - 1, removeAt(i)) }) }) { Icon(Icons.Default.KeyboardArrowUp, "yukarı") }
                        IconButton(enabled = i < r.agentIds.size - 1, onClick = { vm.setRoleAgents(r.id, r.agentIds.toMutableList().apply { add(i + 1, removeAt(i)) }) }) { Icon(Icons.Default.KeyboardArrowDown, "aşağı") }
                        IconButton(onClick = { vm.setRoleAgents(r.id, r.agentIds - id) }) { Icon(Icons.Default.Close, "çıkar") }
                    }
                }
                AgentAdder(st.agents.filter { it.id !in r.agentIds }) { vm.setRoleAgents(r.id, r.agentIds + it) }
            }
        }
    }
    OutlinedButton(onClick = { newRole = true }) { Text("+ Rol ekle") }
    if (newRole) NewRoleDialog(onCreate = { id, n -> vm.createRole(id, n); newRole = false }, onDismiss = { newRole = false })
}

@Composable
private fun AgentAdder(agents: List<AgentDto>, onAdd: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (agents.isEmpty()) return
    Box {
        TextButton(onClick = { open = true }) { Text("+ Ajan ekle"); Icon(Icons.Default.ArrowDropDown, null) }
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
    Text("Kullanım ve bütçe", style = MaterialTheme.typography.titleMedium)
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
