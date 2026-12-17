package dev.ocder.app.ui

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
import dev.ocder.shared.PlanDto
import dev.ocder.shared.TaskDto
import dev.ocder.shared.TaskState
import dev.ocder.shared.WorkspaceDto
import kotlinx.coroutines.launch

private val goalLabel = mapOf(
    GoalState.DRAFT to "taslak", GoalState.PLANNING to "planlanıyor", GoalState.AWAITING_APPROVAL to "onay bekliyor",
    GoalState.RUNNING to "çalışıyor", GoalState.DONE to "bitti", GoalState.STOPPED to "durduruldu", GoalState.FAILED to "başarısız",
)
private val taskLabel = mapOf(
    TaskState.QUEUED to "sırada", TaskState.ASSIGNED to "atandı", TaskState.RUNNING to "çalışıyor", TaskState.DONE to "bitti",
    TaskState.BLOCKED to "takıldı", TaskState.QUESTION to "soru", TaskState.FAILED to "başarısız", TaskState.MERGING to "birleştiriliyor",
    TaskState.MERGED to "birleşti", TaskState.CANCELLED to "iptal", TaskState.PR_OPEN to "PR açık",
)

@Composable
fun BoardScreen(vm: OcderViewModel, st: UiState) {
    var newGoal by remember { mutableStateOf(false) }
    var handoff by remember { mutableStateOf<HandoffDto?>(null) }
    val scope = rememberCoroutineScope()

    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Pano", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Button(enabled = st.agents.isNotEmpty() && st.workspaces.isNotEmpty(), onClick = { newGoal = true }) { Text("+ Hedef") }
            }
            if (st.agents.isEmpty() || st.workspaces.isEmpty())
                Text("Hedef için en az bir hesap ve bir çalışma alanı gerekir (Depolar sekmesi).", style = MaterialTheme.typography.bodySmall)
        }
        if (st.approvals.isNotEmpty()) item { Text("Onay bekleyenler", style = MaterialTheme.typography.titleMedium) }
        items(st.approvals, key = { "a" + it.id }) { a ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(12.dp)) {
                    Text("${agentName(st.agents, a.agentId)} · ${a.kind}", style = MaterialTheme.typography.labelLarge)
                    Text(a.detail, style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { vm.decide(a.id, true) }) { Text("İzin ver") }
                        TextButton(onClick = { vm.decide(a.id, false) }) { Text("Reddet") }
                    }
                }
            }
        }
        items(st.goals.reversed(), key = { "g" + it.id }) { g ->
            GoalCard(vm, st, g, st.tasks.filter { it.goalId == g.id }) { taskId -> scope.launch { handoff = vm.handoff(taskId) } }
        }
    }

    if (newGoal) NewGoalDialog(st.agents, st.workspaces, onCreate = { vm.createGoal(it); newGoal = false }, onDismiss = { newGoal = false })
    st.draft?.let { PlanEditor(it, onApprove = vm::approve, onDismiss = vm::closeDraft) }
    handoff?.let { HandoffDialog(it) { handoff = null } }
}

private fun agentName(agents: List<AgentDto>, id: String?) = agents.firstOrNull { it.id == id }?.name ?: id ?: "-"

@Composable
private fun GoalCard(vm: OcderViewModel, st: UiState, g: GoalDto, tasks: List<TaskDto>, onHandoff: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(g.title, style = MaterialTheme.typography.titleMedium)
            val done = tasks.count { it.state == TaskState.MERGED || it.state == TaskState.DONE }
            Text("${goalLabel[g.state]} · lider ${agentName(st.agents, g.leadAgentId)} · $done/${tasks.size} görev", style = MaterialTheme.typography.labelMedium)
            g.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Row {
                when (g.state) {
                    GoalState.AWAITING_APPROVAL -> TextButton(onClick = { vm.loadDraft(g.id) }) { Text("Planı gör ve onayla") }
                    GoalState.DRAFT, GoalState.FAILED -> TextButton(onClick = { vm.replan(g.id) }) { Text("Yeniden planla") }
                    GoalState.RUNNING -> TextButton(onClick = { vm.stopGoal(g.id) }) { Text("Durdur") }
                    GoalState.STOPPED -> TextButton(onClick = { vm.resumeGoal(g.id) }) { Text("Devam et") }
                    else -> {}
                }
            }
            tasks.forEach { t -> TaskRow(vm, st, t, onHandoff) }
        }
    }
}

@Composable
private fun TaskRow(vm: OcderViewModel, st: UiState, t: TaskDto, onHandoff: (String) -> Unit) {
    var answer by remember { mutableStateOf("") }
    Column(Modifier.padding(top = 6.dp)) {
        Text("• ${t.title}  [${taskLabel[t.state]}]" + (t.agentId?.let { " · ${agentName(st.agents, it)}" } ?: ""), style = MaterialTheme.typography.bodyMedium)
        t.agentId?.let { st.activity[it] }?.takeIf { t.state == TaskState.RUNNING }?.let { Text("  $it", style = MaterialTheme.typography.labelSmall) }
        t.prNumber?.let { n ->
            val ctx = LocalContext.current
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("  PR #$n · ", style = MaterialTheme.typography.labelSmall)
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
                TextButton(onClick = { vm.cancel(t.id) }) { Text("İptal") }
            }
        }
        if (t.state == TaskState.FAILED) Row {
            TextButton(onClick = { vm.retry(t.id) }) { Text("Tekrar dene") }
            TextButton(onClick = { onHandoff(t.id) }) { Text("Claude'a devret") }
        }
    }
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
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(title, { title = it.take(120) }, label = { Text("Başlık") }, singleLine = true)
                OutlinedTextField(text, { text = it.take(20_000) }, label = { Text("Ne yapılsın?") }, modifier = Modifier.heightIn(min = 120.dp))
                WorkspacePicker(workspaces, ws) { ws = it }
                Text("Lider hesap (planı bir kez böler):", style = MaterialTheme.typography.labelMedium)
                agents.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = lead == a.id, onCheckedChange = { lead = a.id })
                        Text(a.name)
                    }
                }
                Text("Görev alacak hesaplar:", style = MaterialTheme.typography.labelMedium)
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
            ) { Text("Planlat") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

/** Lider hesabın planını gösterir; kullanıcı başlık/açıklama düzenleyip görev silebilir, sonra onaylar. */
@Composable
private fun PlanEditor(plan: PlanDto, onApprove: (PlanDto) -> Unit, onDismiss: () -> Unit) {
    val tasks = remember(plan) { mutableStateListOf(*plan.tasks.toTypedArray()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Plan (${tasks.size} görev)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tasks.forEachIndexed { i, t ->
                    Card {
                        Column(Modifier.padding(8.dp)) {
                            OutlinedTextField(t.title, { v -> tasks[i] = t.copy(title = v.take(120)) }, label = { Text("${t.id} başlık") })
                            OutlinedTextField(t.body, { v -> tasks[i] = t.copy(body = v.take(8_000)) }, label = { Text("Açıklama") })
                            if (t.deps.isNotEmpty()) Text("Önce: ${t.deps.joinToString()}", style = MaterialTheme.typography.labelSmall)
                            OutlinedButton(onClick = {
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
