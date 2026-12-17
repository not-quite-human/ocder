package dev.ocder.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ocder.app.handoff.ClaudeHandoff
import dev.ocder.shared.AgentDto
import dev.ocder.shared.GoalDto
import dev.ocder.shared.GoalState
import dev.ocder.shared.HandoffDto
import dev.ocder.shared.NewGoal
import dev.ocder.shared.FlowRole
import dev.ocder.shared.PlanDto
import dev.ocder.shared.TaskDto
import dev.ocder.shared.TaskState
import dev.ocder.shared.WorkspaceDto
import kotlinx.coroutines.launch

@Composable
fun BoardScreen(
    vm: OcderViewModel, st: UiState,
    startNewGoal: Boolean = false, onIntentUsed: () -> Unit = {},
    onGoRepos: () -> Unit = {}, onNewAccount: () -> Unit = {},
) {
    var newGoal by remember { mutableStateOf(false) }
    var handoff by remember { mutableStateOf<HandoffDto?>(null) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val canCreate = st.agents.isNotEmpty() && st.workspaces.isNotEmpty()
    LaunchedEffect(startNewGoal) { if (startNewGoal) { if (canCreate) newGoal = true; onIntentUsed() } }

    LazyColumn(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            ScreenHeader("Pano", "Hedefler, görevler ve onaylar") {
                Button(shape = MaterialTheme.shapes.small, enabled = canCreate, onClick = { newGoal = true }) { Icon(OcderIcons.Add, null); Spacer(Modifier.width(4.dp)); Text("Hedef") }
            }
        }
        if (!canCreate) item {
            OcderCard {
                Text("Hedef vermek için iki şey gerekir", style = MaterialTheme.typography.titleSmall)
                Requirement("En az bir hesap", st.agents.isNotEmpty(), "Hesap ekle", onNewAccount)
                Requirement("En az bir çalışma alanı", st.workspaces.isNotEmpty(), "Depolara git", onGoRepos)
            }
        }
        if (st.approvals.isNotEmpty()) item { SectionTitle("Onay bekleyenler") { StatusChip("${st.approvals.size}", Tone.WARNING) } }
        items(st.approvals, key = { "a" + it.id }) { a ->
            OcderCard(Modifier.animateItem()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(OcderIcons.Warning, null, tint = Tone.WARNING.color())
                    Spacer(Modifier.width(8.dp))
                    Text("${agentName(st.agents, a.agentId)} · ${a.kind}", style = MaterialTheme.typography.labelLarge)
                }
                Text(a.detail, style = MaterialTheme.typography.bodySmall, fontFamily = OcderMono)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(shape = MaterialTheme.shapes.small, onClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); vm.decide(a.id, true) }) { Text("İzin ver") }
                    OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { vm.decide(a.id, false) }) { Text("Reddet") }
                }
            }
        }
        if (st.goals.isNotEmpty()) item { SectionTitle("Hedefler") }
        items(st.goals.reversed(), key = { "g" + it.id }) { g ->
            Box(Modifier.animateItem()) {
                GoalCard(vm, st, g, st.tasks.filter { it.goalId == g.id }) { taskId -> scope.launch { handoff = vm.handoff(taskId) } }
            }
        }
        if (st.goals.isEmpty() && canCreate) item {
            EmptyState(
                OcderIcons.Done, "Henüz hedef yok",
                "Ne yapılmasını istediğini yaz. Seçtiğin koordinatör akışı kurar, sen onaylarsın.",
                "İlk hedefi ver",
            ) { newGoal = true }
        }
    }

    if (newGoal) NewGoalDialog(st.agents, st.workspaces, onCreate = { vm.createGoal(it); newGoal = false }, onDismiss = { newGoal = false })
    st.draft?.let { PlanEditor(it, st.agents, onApprove = vm::approve, onDismiss = vm::closeDraft) }
    handoff?.let { HandoffDialog(it) { handoff = null } }
}

@Composable
private fun Requirement(text: String, ok: Boolean, action: String, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) OcderIcons.Done else OcderIcons.Add, null, tint = if (ok) Tone.SUCCESS.color() else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(text, Modifier.weight(1f))
        if (!ok) TextButton(onClick = onAction) { Text(action) }
    }
}

private fun agentName(agents: List<AgentDto>, id: String?) = agents.firstOrNull { it.id == id }?.name ?: id ?: "-"

@Composable
private fun GoalCard(vm: OcderViewModel, st: UiState, g: GoalDto, tasks: List<TaskDto>, onHandoff: (String) -> Unit) {
    val progress by animateFloatAsState(goalProgress(tasks), tween(700), label = "goal")
    var open by rememberSaveable(g.id) { mutableStateOf(g.state != GoalState.DONE) }
    var confirmCancelGoal by remember { mutableStateOf(false) }
    OcderCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(g.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusChip(goalLabels[g.state].orEmpty(), goalTone(g.state), pulsing = g.state == GoalState.RUNNING || g.state == GoalState.PLANNING)
        }
        val done = tasks.count { it.state == TaskState.MERGED || it.state == TaskState.DONE }
        Text("Koordinatör: ${agentName(st.agents, g.leadAgentId)} · $done/${tasks.size} görev bitti", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        flowSummary(g.flow.filter { it.role != FlowRole.COORDINATOR }) { agentName(st.agents, it) }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (tasks.isNotEmpty()) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        g.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (g.state) {
                GoalState.AWAITING_APPROVAL -> Button(shape = MaterialTheme.shapes.small, onClick = { vm.loadDraft(g.id) }) { Text("Planı gör ve onayla") }
                GoalState.DRAFT, GoalState.FAILED -> OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { vm.replan(g.id) }) { Text("Yeniden planla") }
                GoalState.RUNNING -> OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { vm.stopGoal(g.id) }) { Text("Durdur") }
                GoalState.STOPPED -> Button(shape = MaterialTheme.shapes.small, onClick = { vm.resumeGoal(g.id) }) { Text("Devam et") }
                else -> {}
            }
            Spacer(Modifier.weight(1f))
            if (canCancelGoal(g.state)) TextButton(onClick = { confirmCancelGoal = true }) { Text("İptal et") }
            if (tasks.isNotEmpty()) TextButton(onClick = { open = !open }) { Text(if (open) "Görevleri gizle" else "Görevleri göster") }
        }
        if (confirmCancelGoal) AlertDialog(
            onDismissRequest = { confirmCancelGoal = false },
            title = { Text("Hedef iptal edilsin mi?") },
            text = { Text("\"${g.title}\" iptal edilir: planlama ve çalışan görevler durdurulur, birleşmemiş görevler iptal edilir. Birleşmiş işler kalır. Geri alınamaz.") },
            confirmButton = { TextButton(onClick = { vm.cancelGoal(g.id); confirmCancelGoal = false }) { Text("İptal et") } },
            dismissButton = { TextButton(onClick = { confirmCancelGoal = false }) { Text("Vazgeç") } },
        )
        AnimatedVisibility(open && tasks.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HorizontalDivider()
                tasks.forEach { t -> TaskRow(vm, st, t, onHandoff) }
            }
        }
    }
}

@Composable
private fun TaskRow(vm: OcderViewModel, st: UiState, t: TaskDto, onHandoff: (String) -> Unit) {
    var answer by remember { mutableStateOf("") }
    var confirmCancel by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.bodyMedium)
                t.agentId?.let { Text(agentName(st.agents, it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            StatusChip(taskLabels[t.state].orEmpty(), taskTone(t.state), pulsing = t.state == TaskState.RUNNING)
        }
        t.agentId?.let { st.activity[it] }?.takeIf { t.state == TaskState.RUNNING }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 2)
        }
        t.prNumber?.let { n ->
            val ctx = LocalContext.current
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("PR #$n · ", style = MaterialTheme.typography.labelSmall)
                Text(checksLabel(t.checks) + if (t.autoMerge) " · auto-merge" else "", color = checksColor(t.checks), style = MaterialTheme.typography.labelSmall)
                TextButton(onClick = { openGithub(ctx, t.prUrl) }) { Text("Aç") }
            }
        }
        t.lastStatus?.takeIf { t.state in setOf(TaskState.BLOCKED, TaskState.QUESTION, TaskState.FAILED) }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (t.state == TaskState.QUESTION || t.state == TaskState.BLOCKED) {
            OutlinedTextField(answer, { answer = it }, label = { Text("Yanıtın") }, modifier = Modifier.fillMaxWidth())
            Row {
                TextButton(enabled = answer.isNotBlank(), onClick = { vm.answer(t.id, answer); answer = "" }) { Text("Yanıtla") }
                TextButton(onClick = { onHandoff(t.id) }) { Text("Claude'a devret") }
            }
        }
        Row {
            if (t.state == TaskState.FAILED) {
                TextButton(onClick = { vm.retry(t.id) }) { Text("Tekrar dene") }
                TextButton(onClick = { onHandoff(t.id) }) { Text("Claude'a devret") }
            }
            if (canCancelTask(t.state)) TextButton(onClick = { confirmCancel = true }) { Text("İptal et") }
        }
    }
    if (confirmCancel) AlertDialog(
        onDismissRequest = { confirmCancel = false },
        title = { Text("Görev iptal edilsin mi?") },
        text = {
            Text(
                "\"${t.title}\" " + when (t.state) {
                    TaskState.RUNNING, TaskState.ASSIGNED -> "şu an çalışıyor; yapay zekâ durdurulur ve görev bir daha alınmaz."
                    TaskState.PR_OPEN -> "için açılan PR GitHub'da açık kalır, Ocder onu izlemeyi ve birleştirmeyi bırakır."
                    TaskState.DONE -> "bitti ama henüz birleşmedi; birleştirilmez."
                    else -> "kuyruktan çıkarılır ve bir daha alınmaz."
                } + " Geri alınamaz.",
            )
        },
        confirmButton = { TextButton(onClick = { vm.cancel(t.id); confirmCancel = false }) { Text("İptal et") } },
        dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("Vazgeç") } },
    )
}

@Composable
private fun NewGoalDialog(agents: List<AgentDto>, workspaces: List<WorkspaceDto>, onCreate: (NewGoal) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var ws by remember { mutableStateOf(workspaces.firstOrNull()?.id) }
    var lead by remember { mutableStateOf(agents.firstOrNull()?.id) }
    val members = remember { mutableStateListOf<String>().apply { addAll(agents.map { it.id }) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yeni hedef") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FormField(title, { title = it.take(120) }, "Başlık")
                OutlinedTextField(text, { text = it.take(20_000) }, label = { Text("Ne yapılsın?") }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
                WorkspacePicker(workspaces, ws) { ws = it }
                GroupHeader("Koordinatör", "Koordinatör", FLOW_INFO)
                agents.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = lead == a.id, onCheckedChange = { lead = a.id })
                        Text(a.name)
                    }
                }
                Text("Akışa katılabilecek hesaplar:", style = MaterialTheme.typography.labelMedium)
                agents.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = a.id in members, onCheckedChange = { if (it) members.add(a.id) else members.remove(a.id) })
                        Text(a.name)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && text.isNotBlank() && ws != null && lead != null && members.isNotEmpty(),
                onClick = { onCreate(NewGoal(title.trim(), text.trim(), ws!!, lead!!, members.toList())) },
            ) { Text("Akışı kur") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

private const val FLOW_INFO = "Koordinatör akışı kuran yapay zekâdır. Hedefi görevlere böler ve aşağıda işaretlediğin hesaplara rol verir: " +
    "yönetici soruları yanıtlar ve takılan görevi devralır, görevliler işi yapar, inceleyiciler inceleme ve test görevlerini alır. " +
    "Kimin hangi rolde çalışacağına koordinatör karar verir; sen akışı onaylamadan hiçbir görev başlamaz."

/** Koordinatörün kurduğu akışı gösterir: roller ve görevler. Kullanıcı başlık/açıklama düzenleyip görev silebilir, sonra onaylar. */
@Composable
private fun PlanEditor(plan: PlanDto, agents: List<AgentDto>, onApprove: (PlanDto) -> Unit, onDismiss: () -> Unit) {
    val tasks = remember(plan) { mutableStateListOf(*plan.tasks.toTypedArray()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (plan.flow.isEmpty()) "Plan (${tasks.size} görev)" else "Akış (${tasks.size} görev)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                plan.flow.forEach { m ->
                    Column {
                        Text("${flowRoleLabels[m.role]}: ${agentName(agents, m.agentId)}", style = MaterialTheme.typography.labelLarge)
                        if (m.persona.isNotBlank()) Text(m.persona, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (plan.flow.isNotEmpty()) HorizontalDivider()
                tasks.forEachIndexed { i, t ->
                    Card {
                        Column(Modifier.padding(8.dp)) {
                            OutlinedTextField(t.title, { v -> tasks[i] = t.copy(title = v.take(120)) }, label = { Text("${t.id} başlık") })
                            OutlinedTextField(t.body, { v -> tasks[i] = t.copy(body = v.take(8_000)) }, label = { Text("Açıklama") })
                            t.preferAgentId?.let { Text("Yapacak: ${agentName(agents, it)}", style = MaterialTheme.typography.labelSmall) }
                            if (t.deps.isNotEmpty()) Text("Önce: ${t.deps.joinToString()}", style = MaterialTheme.typography.labelSmall)
                            OutlinedButton(shape = MaterialTheme.shapes.small, onClick = {
                                val removed = tasks.removeAt(i)
                                for (j in tasks.indices) tasks[j] = tasks[j].copy(deps = tasks[j].deps - removed.id)
                            }) { Text("Görevi çıkar") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = tasks.isNotEmpty(), onClick = { onApprove(plan.copy(tasks = tasks.toList())) }) { Text("Onayla ve başlat") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Kapat") } },
    )
}

/** Devir paketini önizletir ve telefondaki bir Claude uygulamasına gönderir. */
@Composable
private fun HandoffDialog(h: HandoffDto, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val targets = remember { ClaudeHandoff.targets(ctx).take(6) }
    var info by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Claude'a devret") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(h.title, style = MaterialTheme.typography.titleSmall)
                Text(h.body.take(4_000), style = MaterialTheme.typography.bodySmall)
                info?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("Gönderilecek uygulama:", style = MaterialTheme.typography.labelMedium)
                targets.forEach { t -> TextButton(onClick = { info = ClaudeHandoff.send(ctx, t.packageName, h); if (info == null) onDismiss() }) { Text(t.label) } }
            }
        },
        confirmButton = { TextButton(onClick = { info = ClaudeHandoff.send(ctx, null, h); if (info == null) onDismiss() }) { Text("Diğer…") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Kapat") } },
    )
}
