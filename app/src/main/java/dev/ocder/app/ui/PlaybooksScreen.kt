package dev.ocder.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.ocder.shared.NewPlaybook
import dev.ocder.shared.OnErrorKind
import dev.ocder.shared.PlaybookDto
import dev.ocder.shared.PlaybookStepDto
import dev.ocder.shared.RunDto
import dev.ocder.shared.RunState
import dev.ocder.shared.StepConditionDto
import dev.ocder.shared.StepRunState
import dev.ocder.shared.TargetKind
import dev.ocder.shared.TriggerDto
import dev.ocder.shared.TriggerKind
import java.text.DateFormat
import java.util.Date

/** 2.20 Playbook listesi, düzenleyici, zamanlama, çalıştırma geçmişi, elle başlat/durdur. */
@Composable
fun PlaybooksScreen(vm: OcderViewModel, st: UiState) {
    var editing by remember { mutableStateOf<PlaybookDto?>(null) }
    var creating by remember { mutableStateOf(false) }
    var openRun by remember { mutableStateOf<String?>(null) }

    var deleting by remember { mutableStateOf<PlaybookDto?>(null) }
    // Yapay zekâya yazdırma: null kapalı; Unit yeni playbook; PlaybookDto var olanı değiştirme.
    var asking by remember { mutableStateOf<Any?>(null) }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            ScreenHeader("Otomasyon", "Sıralı prompt'lar: saatte, bir iş bitince ya da elle çalışır") {
                TextButton(enabled = st.agents.isNotEmpty(), onClick = { asking = Unit }) { Icon(OcderIcons.Edit, null); Spacer(Modifier.width(4.dp)); Text("Yazdır") }
                Button(shape = MaterialTheme.shapes.small, onClick = { creating = true }) { Icon(OcderIcons.Add, null); Spacer(Modifier.width(4.dp)); Text("Yeni") }
            }
        }
        if (st.playbooks.isEmpty()) item {
            EmptyState(
                OcderIcons.Automation, "Henüz playbook yok",
                "Örneğin her sabah testleri çalıştırıp sonucu özetleyen bir playbook yazabilirsin. Her adım Pano'ya görev olarak girer.",
                "İlk playbook'u yaz",
            ) { creating = true }
        }
        items(st.playbooks, key = { it.id }) { p ->
            val running = st.playbookRuns.any { it.playbookId == p.id && it.state == RunState.RUNNING }
            OcderCard(Modifier.animateItem()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium)
                        if (p.description.isNotBlank()) Text(p.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = p.enabled, onCheckedChange = { vm.setPlaybookEnabled(p, it) })
                }
                Text("${p.steps.size} adım · " + (p.triggers.joinToString { triggerLabel(it, st) }.ifEmpty { "yalnızca elle" }), style = MaterialTheme.typography.labelSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (running) StatusChip("çalışıyor", Tone.ACTIVE, pulsing = true)
                    else FilledTonalButton(shape = MaterialTheme.shapes.small, onClick = { vm.runPlaybook(p.id) }) { Icon(OcderIcons.Play, null); Spacer(Modifier.width(4.dp)); Text("Çalıştır") }
                    Spacer(Modifier.weight(1f))
                    TextButton(enabled = st.agents.isNotEmpty(), onClick = { asking = p }) { Text("Değiştir") }
                    TextButton(onClick = { editing = p }) { Text("Düzenle") }
                    TextButton(onClick = { deleting = p }) { Text("Sil", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        item { SectionTitle("Son çalıştırmalar") }
        if (st.playbookRuns.isEmpty()) item { Text("Henüz çalıştırma yok.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(st.playbookRuns.take(30), key = { "run-" + it.id }) { r -> RunCard(r, expanded = openRun == r.id, onToggle = { openRun = if (openRun == r.id) null else r.id }, onStop = { vm.stopRun(r.id) }) }
    }

    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("${p.name} silinsin mi?") },
            text = { Text("Playbook ve zamanlaması silinir; geçmiş çalıştırmalar listede kalır.") },
            confirmButton = { TextButton(onClick = { vm.deletePlaybook(p.id); deleting = null }) { Text("Sil") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Vazgeç") } },
        )
    }
    if (creating) PlaybookEditor(null, st, onSave = { vm.savePlaybook(null, it); creating = false }, onDismiss = { creating = false })
    editing?.let { p -> PlaybookEditor(p, st, onSave = { vm.savePlaybook(p.id, it); editing = null }, onDismiss = { editing = null }) }

    val draft = st.playbookDraft
    if (draft == null) asking?.let { a ->
        AskPlaybookDialog(a as? PlaybookDto, st, onAsk = { text, agent, ws -> vm.draftPlaybook(text, agent, ws, (a as? PlaybookDto)?.id) }, onDismiss = { asking = null })
    } else {
        // Taslak düzenleyicide açılır; kullanıcı bakıp kaydeder. Var olanı değiştirdiyse onun yerine kaydedilir.
        val forId = st.playbookDraftFor
        val d = draft.playbook
        val close = { vm.clearPlaybookDraft(); asking = null }
        PlaybookEditor(
            PlaybookDto(forId.orEmpty(), d.name, d.description, d.enabled, d.workspaceId, d.steps, d.triggers, d.catchUp), st,
            heading = "Yapay zekânın taslağı", note = draft.note,
            onSave = { vm.savePlaybook(forId, it); close() }, onDismiss = close,
        )
    }
}

/** Ne istendiğini ve yazacak hesabı sorar; yazma sürerken düğme kapalı kalır. */
@Composable
private fun AskPlaybookDialog(existing: PlaybookDto?, st: UiState, onAsk: (String, String, String?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var agent by remember { mutableStateOf(st.selectedAgent?.takeIf { id -> st.agents.any { it.id == id } } ?: st.agents.firstOrNull()?.id) }
    var ws by remember { mutableStateOf(existing?.workspaceId ?: st.workspaces.firstOrNull()?.id) }
    val working = st.busy != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { TitleWithInfo(
            if (existing == null) "Yapay zekâya yazdır" else "${existing.name}: yapay zekâyla değiştir", "Yapay zekâya yazdırma",
            "Seçtiğin hesap isteğini adımlara ve tetiklere çevirir; dosyalara dokunmaz. Taslak düzenleyicide açılır, " +
                "bakıp kaydedersin. Birkaç dakika sürebilir.",
        ) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    text, { text = it.take(20_000) }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (existing == null) "Ne yapsın? (ör. her sabah 9'da testleri çalıştırıp özetlesin)" else "Ne değişsin?") },
                )
                Picker("Yazacak hesap", st.agents.firstOrNull { it.id == agent }?.name ?: "seç", st.agents.map { it.id to it.name }) { agent = it }
                WorkspacePicker(st.workspaces, ws) { ws = it }
                if (working) Text(st.busy.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = !working && text.isNotBlank() && agent != null, onClick = { onAsk(text.trim(), agent!!, ws) }) { Text("Yaz") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

private fun stateMark(s: StepRunState) = when (s) {
    StepRunState.PENDING -> "○"; StepRunState.RUNNING -> "▶"; StepRunState.WAITING -> "?"
    StepRunState.DONE -> "✓"; StepRunState.FAILED -> "✗"; StepRunState.SKIPPED -> "–"
}

private fun runLabel(s: RunState) = when (s) { RunState.RUNNING -> "çalışıyor"; RunState.DONE -> "bitti"; RunState.FAILED -> "başarısız"; RunState.STOPPED -> "durduruldu" }

@Composable
private fun RunCard(r: RunDto, expanded: Boolean, onToggle: () -> Unit, onStop: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = onToggle), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${r.playbookName} · ${runLabel(r.state)}", style = MaterialTheme.typography.bodyMedium,
                        color = if (r.state == RunState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(r.startedAt)) + " · " + r.trigger + " · " +
                        r.steps.joinToString(" ") { stateMark(it.state) }, style = MaterialTheme.typography.labelSmall)
                    r.note?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                }
                if (r.state == RunState.RUNNING) TextButton(onClick = onStop) { Text("Durdur") }
            }
            if (expanded) r.steps.forEach { s ->
                Text("${s.index + 1}. ${stateMark(s.state)} " + (if (s.attempts > 1) "(${s.attempts}. deneme) " else "") + (s.branch ?: ""), style = MaterialTheme.typography.labelMedium)
                if (s.state == StepRunState.WAITING) Text("Panoda soru ya da onay bekliyor.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                if (s.text.isNotBlank()) SelectionContainer { Text(s.text.take(1500), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

private fun triggerLabel(t: TriggerDto, st: UiState): String {
    val ref = t.refId?.let { id -> st.playbooks.firstOrNull { it.id == id }?.name ?: st.goals.firstOrNull { it.id == id }?.title ?: st.tasks.firstOrNull { it.id == id }?.title ?: id }
    val on = when (t.onStatus) { "DONE" -> " başarılıysa"; "FAILED" -> " başarısızsa"; else -> "" }
    return when (t.kind) {
        TriggerKind.CRON -> "zaman: ${t.cron}"
        TriggerKind.AT -> "saat: ${t.at?.replace('T', ' ')}"
        TriggerKind.AFTER_PLAYBOOK -> "\"$ref\" playbook'u bitince$on"
        TriggerKind.AFTER_GOAL -> "\"$ref\" hedefi bitince$on"
        TriggerKind.AFTER_TASK -> "\"$ref\" görevi bitince$on"
    }
}

/** Düzenleyicide adımın değiştirilebilir kopyası. */
private class StepDraft(s: PlaybookStepDto) {
    var prompt by mutableStateOf(s.prompt)
    var title by mutableStateOf(s.title ?: "")
    var target by mutableStateOf(s.target)
    var agentId by mutableStateOf(s.agentId)
    var role by mutableStateOf(s.role)
    var workspaceId by mutableStateOf(s.workspaceId)
    var condStatus by mutableStateOf(s.condition?.status)
    var contains by mutableStateOf(s.condition?.contains ?: "")
    var notContains by mutableStateOf(s.condition?.notContains ?: "")
    var onError by mutableStateOf(s.onError)
    var retries by mutableStateOf(s.retries.coerceAtLeast(1).toString())
    var autoApprove by mutableStateOf(s.autoApprove)

    fun build() = PlaybookStepDto(
        prompt = prompt.trim(), target = target, title = title.trim().ifEmpty { null },
        agentId = agentId.takeIf { target == TargetKind.AGENT || target == TargetKind.GOAL },
        role = role.takeIf { target == TargetKind.ROLE || (target == TargetKind.GOAL && agentId == null) },
        workspaceId = workspaceId,
        condition = if (condStatus == null && contains.isBlank() && notContains.isBlank()) null
        else StepConditionDto(condStatus, contains.trim().ifEmpty { null }, notContains.trim().ifEmpty { null }),
        onError = onError, retries = if (onError == OnErrorKind.RETRY) retries.toIntOrNull()?.coerceIn(1, 10) ?: 1 else 0,
        autoApprove = autoApprove && target == TargetKind.GOAL,
    )
}

private class TriggerDraft(t: TriggerDto) {
    var kind by mutableStateOf(t.kind)
    var cron by mutableStateOf(t.cron ?: "0 2 * * *")
    var at by mutableStateOf(t.at ?: "")
    var refId by mutableStateOf(t.refId)
    var onStatus by mutableStateOf(t.onStatus)
    fun build() = TriggerDto(
        kind, cron = cron.trim().takeIf { kind == TriggerKind.CRON }, at = at.trim().replace(' ', 'T').takeIf { kind == TriggerKind.AT },
        refId = refId.takeIf { kind in setOf(TriggerKind.AFTER_PLAYBOOK, TriggerKind.AFTER_GOAL, TriggerKind.AFTER_TASK) },
        onStatus = onStatus.takeIf { kind in setOf(TriggerKind.AFTER_PLAYBOOK, TriggerKind.AFTER_GOAL, TriggerKind.AFTER_TASK) },
    )
}

@Composable
private fun PlaybookEditor(
    p: PlaybookDto?, st: UiState, onSave: (NewPlaybook) -> Unit, onDismiss: () -> Unit,
    heading: String? = null, note: String? = null,
) {
    var name by remember { mutableStateOf(p?.name ?: "") }
    var desc by remember { mutableStateOf(p?.description ?: "") }
    var ws by remember { mutableStateOf(p?.workspaceId ?: st.workspaces.firstOrNull()?.id) }
    var catchUp by remember { mutableStateOf(p?.catchUp ?: true) }
    val steps = remember { mutableStateListOf<StepDraft>().apply { addAll((p?.steps ?: listOf(PlaybookStepDto("", TargetKind.ROLE, role = "routine"))).map(::StepDraft)) } }
    val triggers = remember { mutableStateListOf<TriggerDraft>().apply { addAll(p?.triggers.orEmpty().map(::TriggerDraft)) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(12.dp),
        title = { Text(heading ?: if (p == null) "Yeni playbook" else "Playbook'u düzenle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Ad (ör. Gece bakımı)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it.take(2000) }, label = { Text("Açıklama") }, modifier = Modifier.fillMaxWidth())
                WorkspacePicker(st.workspaces, ws) { ws = it }

                HorizontalDivider()
                TitleWithInfo("Ne zaman çalışsın", "Tetikler", "Hiç tetik yoksa playbook yalnızca elle çalışır.", style = MaterialTheme.typography.titleSmall)
                triggers.forEachIndexed { i, t -> TriggerEditor(t, st, p?.id, onRemove = { triggers.removeAt(i) }) }
                TextButton(onClick = { triggers.add(TriggerDraft(TriggerDto(TriggerKind.CRON))) }) { Text("+ Tetik ekle") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(catchUp, { catchUp = it })
                    Text("Kaçan tetiği telafi et", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    InfoButton("Kaçan tetik", "Telefon uykudayken kaçan zamanlı tetik, telefon uyanınca bir kez çalışır.")
                }

                HorizontalDivider()
                TitleWithInfo(
                    "Adımlar", "Adımlar ve değişkenler",
                    "Adımlar sırayla çalışır; biri bitince sonraki başlar. İstemlerde şu değişkenler kullanılabilir:\n\n" +
                        "{{önceki.özet}}, {{önceki.durum}}, {{adım.1.sonuç}}, {{adım.1.dal}}, {{görev.dal}}, {{tarih}}, {{çalışma_alanı}}",
                    style = MaterialTheme.typography.titleSmall,
                )
                steps.forEachIndexed { i, s ->
                    StepEditor(i, s, st,
                        onUp = if (i > 0) ({ steps.add(i - 1, steps.removeAt(i)) }) else null,
                        onDown = if (i < steps.size - 1) ({ steps.add(i + 1, steps.removeAt(i)) }) else null,
                        onRemove = if (steps.size > 1) ({ steps.removeAt(i) }) else null)
                }
                TextButton(onClick = { steps.add(StepDraft(PlaybookStepDto("", TargetKind.ROLE, role = "routine"))) }) { Text("+ Adım ekle") }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && steps.all { it.prompt.isNotBlank() }, onClick = {
                onSave(NewPlaybook(name.trim(), desc.trim(), p?.enabled ?: true, ws, steps.map { it.build() }, triggers.map { it.build() }, catchUp))
            }) { Text("Kaydet") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
private fun <T> Picker(label: String, current: String, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    // Diğer kutularla aynı boyda açılır alan; seçenek adları gösterilir.
    PickerField(label, current, options.map { it.second }, display = { it }) { picked ->
        options.firstOrNull { it.second == picked }?.let { onPick(it.first) }
    }
}

private val TRIGGER_KINDS = listOf(
    TriggerKind.CRON to "Zamanlama (cron)", TriggerKind.AT to "Tek seferlik saat",
    TriggerKind.AFTER_PLAYBOOK to "Başka playbook bitince", TriggerKind.AFTER_GOAL to "Bir hedef bitince", TriggerKind.AFTER_TASK to "Bir görev bitince",
)

@Composable
private fun TriggerEditor(t: TriggerDraft, st: UiState, selfId: String?, onRemove: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Picker("Tür", TRIGGER_KINDS.first { it.first == t.kind }.second, TRIGGER_KINDS) { t.kind = it } }
                IconButton(onClick = onRemove) { Icon(OcderIcons.Close, "kaldır") }
            }
            when (t.kind) {
                TriggerKind.CRON -> {
                    FormField(
                        t.cron, { t.cron = it.take(100) }, "Cron", placeholder = "0 2 * * *", infoTitle = "Cron nasıl yazılır?",
                        info = "Beş alan sırayla: dakika saat gün ay haftagünü.\n\n0 2 * * *  her gece 02:00\n*/30 * * * *  yarım saatte bir\n0 9 * * 1-5  hafta içi 09:00",
                    )
                }
                TriggerKind.AT -> OutlinedTextField(t.at, { t.at = it.take(20) }, label = { Text("Saat (2026-12-17 02:00)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                else -> {
                    val opts: List<Pair<String?, String>> = when (t.kind) {
                        TriggerKind.AFTER_PLAYBOOK -> st.playbooks.filter { it.id != selfId }.map { it.id to it.name }
                        TriggerKind.AFTER_GOAL -> st.goals.map { it.id to it.title }
                        else -> st.tasks.takeLast(50).map { it.id to it.title }
                    }
                    Picker("Hangisi", opts.firstOrNull { it.first == t.refId }?.second ?: "seç", opts) { t.refId = it }
                    Picker("Sonuç", when (t.onStatus) { "DONE" -> "başarılıysa"; "FAILED" -> "başarısızsa"; else -> "her durumda" },
                        listOf<Pair<String?, String>>(null to "her durumda", "DONE" to "başarılıysa", "FAILED" to "başarısızsa")) { t.onStatus = it }
                }
            }
        }
    }
}

private val TARGETS = listOf(TargetKind.ROLE to "Rol (yönlendirme tablosu)", TargetKind.AGENT to "Belirli ajan", TargetKind.GOAL to "Hedefe dönüştür", TargetKind.NOTIFY to "Bildirim")
private val ERRORS = listOf(OnErrorKind.STOP to "Dur", OnErrorKind.SKIP to "Atla", OnErrorKind.RETRY to "Tekrar dene")

@Composable
private fun StepEditor(i: Int, s: StepDraft, st: UiState, onUp: (() -> Unit)?, onDown: (() -> Unit)?, onRemove: (() -> Unit)?) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. adım", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                IconButton(enabled = onUp != null, onClick = { onUp?.invoke() }) { Icon(OcderIcons.ChevronUp, "yukarı") }
                IconButton(enabled = onDown != null, onClick = { onDown?.invoke() }) { Icon(OcderIcons.ChevronDown, "aşağı") }
                IconButton(enabled = onRemove != null, onClick = { onRemove?.invoke() }) { Icon(OcderIcons.Close, "sil") }
            }
            Picker("Hedef", TARGETS.first { it.first == s.target }.second, TARGETS) { s.target = it }
            when (s.target) {
                TargetKind.AGENT -> Picker("Ajan", st.agents.firstOrNull { it.id == s.agentId }?.name ?: "seç", st.agents.map { it.id to "${it.name} · ${kindLabel(it.kind)}" }) { s.agentId = it }
                TargetKind.ROLE -> Picker("Rol", st.roles.firstOrNull { it.id == s.role }?.name ?: "seç", st.roles.map { it.id to it.name }) { s.role = it }
                TargetKind.GOAL -> {
                    val leaders: List<Pair<Pair<String?, String?>, String>> =
                        st.agents.map { Pair<String?, String?>(it.id, null) to it.name } + st.roles.map { Pair<String?, String?>(null, it.id) to "rol: ${it.name}" }
                    val cur = st.agents.firstOrNull { it.id == s.agentId }?.name ?: st.roles.firstOrNull { it.id == s.role }?.let { "rol: ${it.name}" } ?: "seç"
                    Picker("Lider", cur, leaders) { (a, r) -> s.agentId = a; s.role = r }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(s.autoApprove, { s.autoApprove = it }); Text("Planı beklemeden onayla", style = MaterialTheme.typography.bodySmall) }
                }
                TargetKind.NOTIFY -> Unit
            }
            OutlinedTextField(s.prompt, { s.prompt = it.take(20_000) }, label = { Text(if (s.target == TargetKind.NOTIFY) "Bildirim metni" else "Prompt") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            if (s.target != TargetKind.NOTIFY) {
                OutlinedTextField(s.title, { s.title = it.take(200) }, label = { Text("Görev başlığı (isteğe bağlı)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                WorkspacePicker(st.workspaces, s.workspaceId, label = "Çalışma alanı (boşsa playbook'unki)") { s.workspaceId = it }
            }
            Text("Koşul (önceki adıma göre; sağlanmazsa adım atlanır)", style = MaterialTheme.typography.labelMedium)
            Picker("Durum", when (s.condStatus) { "DONE" -> "başarılıysa"; "FAILED" -> "başarısızsa"; else -> "fark etmez" },
                listOf<Pair<String?, String>>(null to "fark etmez", "DONE" to "başarılıysa", "FAILED" to "başarısızsa")) { s.condStatus = it }
            Row {
                OutlinedTextField(s.contains, { s.contains = it.take(200) }, label = { Text("Metinde geçerse") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                OutlinedTextField(s.notContains, { s.notContains = it.take(200) }, label = { Text("Geçmezse") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Picker("Hata olursa", ERRORS.first { it.first == s.onError }.second, ERRORS) { s.onError = it }
                if (s.onError == OnErrorKind.RETRY) OutlinedTextField(s.retries, { s.retries = it.filter(Char::isDigit).take(2) }, label = { Text("Kaç kez") }, singleLine = true, modifier = Modifier.width(90.dp))
            }
        }
    }
}
