package dev.ocder.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ocder.shared.AgentState
import dev.ocder.shared.TaskState
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * Özet: açılışta tek bakışta ne olup bittiğini gösterir.
 * Karar bekleyenler en üstte; geri kalan her şey bir dokunuş uzakta.
 */
@Composable
fun HomeScreen(
    vm: OcderViewModel, st: UiState,
    onNavigate: (Tab) -> Unit, onNewAccount: () -> Unit, onIntent: (QuickIntent) -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val haptics = LocalHapticFeedback.current
    val attention = needsAttention(st.tasks)
    val guide = gettingStarted(st)
    val guideOpen = !st.guideHidden && guide.any { !it.done }
    val recent = st.tasks.filter { it.updatedAt > 0 }.sortedByDescending { it.updatedAt }.take(5)
    val busy = st.agents.count { it.state == AgentState.BUSY }

    LazyColumn(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
    ) {
        item {
            GradientBanner {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(greeting(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(
                            when {
                                attention.isNotEmpty() || st.approvals.isNotEmpty() -> "Birkaç şey kararını bekliyor."
                                busy > 0 -> "$busy hesap şu an çalışıyor."
                                else -> "Her şey sakin."
                            },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    BrandMark(size = 56.dp, animated = busy > 0)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PulseDot(Tone.SUCCESS.color(), pulsing = true, size = 8.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Daemon çalışıyor" + (st.health?.version?.let { " · v$it" } ?: "") + (st.health?.opencodeVersion?.let { " · OpenCode $it" } ?: ""),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Çalışan hesap", busy, Icons.Default.Person, Tone.ACTIVE, Modifier.weight(1f)) { onNavigate(Tab.AGENT) }
                StatTile("Açık görev", activeTasks(st.tasks), Icons.Default.CheckCircle, Tone.SUCCESS, Modifier.weight(1f)) { onNavigate(Tab.BOARD) }
            }
            Spacer(Modifier.size(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Karar bekleyen", attention.size + st.approvals.size, Icons.Default.Warning, Tone.WARNING, Modifier.weight(1f)) { onNavigate(Tab.BOARD) }
                StatTile("Etkin otomasyon", st.playbooks.count { it.enabled }, Icons.Default.DateRange, Tone.NEUTRAL, Modifier.weight(1f)) { onNavigate(Tab.AUTOMATION) }
            }
        }

        if (guideOpen) item {
            OcderCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Başlarken", style = MaterialTheme.typography.titleMedium)
                        Text("${guide.count { it.done }}/${guide.size} adım tamam", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.setGuideHidden(true) }) { Icon(Icons.Default.Close, "Rehberi gizle") }
                }
                val p by animateFloatAsState(guide.count { it.done }.toFloat() / guide.size, tween(700), label = "guide")
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                guide.forEachIndexed { i, g ->
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            if (g.done) Icon(Icons.Default.CheckCircle, null, tint = Tone.SUCCESS.color())
                            else Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.title, style = MaterialTheme.typography.bodyMedium, color = if (g.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                            if (!g.done) Text(g.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                val next = guide.indexOfFirst { !it.done }
                when (next) {
                    0 -> Button(onClick = onNewAccount) { Text("Hesap ekle") }
                    1 -> Button(onClick = { onNavigate(Tab.AGENT) }) { Text("Hesaba git") }
                    2 -> Button(onClick = { onNavigate(Tab.REPOS) }) { Text("Depolara git") }
                    3 -> Button(onClick = { onIntent(QuickIntent.NEW_GOAL) }) { Text("Hedef ver") }
                }
            }
        }

        item { SectionTitle("Hızlı işlemler") }
        item {
            Row(Modifier.fillMaxWidth()) {
                QuickAction(Icons.Default.Add, "Yeni hedef", Modifier.weight(1f)) { onIntent(QuickIntent.NEW_GOAL) }
                QuickAction(Icons.Default.Person, "Yeni hesap", Modifier.weight(1f), onClick = onNewAccount)
                QuickAction(Icons.AutoMirrored.Filled.List, "Klasör ekle", Modifier.weight(1f)) { onIntent(QuickIntent.ADD_FOLDER) }
                QuickAction(Icons.Default.PlayArrow, "Otomasyon", Modifier.weight(1f)) { onNavigate(Tab.AUTOMATION) }
            }
        }

        if (st.approvals.isNotEmpty() || attention.isNotEmpty()) item { SectionTitle("Kararını bekleyenler") }
        items(st.approvals, key = { "ap" + it.id }) { a ->
            OcderCard(Modifier.animateItem()) {
                Text("${st.agents.firstOrNull { it.id == a.agentId }?.name ?: a.agentId} izin istiyor · ${a.kind}", style = MaterialTheme.typography.labelLarge)
                Text(a.detail, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); vm.decide(a.id, true) }) { Text("İzin ver") }
                    OutlinedButton(onClick = { vm.decide(a.id, false) }) { Text("Reddet") }
                }
            }
        }
        items(attention.take(5), key = { "at" + it.id }) { t ->
            OcderCard(Modifier.animateItem(), onClick = { onNavigate(Tab.BOARD) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    StatusChip(taskLabels[t.state].orEmpty(), taskTone(t.state))
                }
                t.lastStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Text(if (t.state == TaskState.FAILED) "Pano'da yeniden dene ya da devret" else "Pano'da yanıtla", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }

        if (recent.isNotEmpty()) item { SectionTitle("Son hareketler") }
        items(recent, key = { "r" + it.id }) { t ->
            Row(Modifier.fillMaxWidth().animateItem().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                PulseDot(taskTone(t.state).color(), pulsing = t.state == TaskState.RUNNING, size = 8.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${taskLabels[t.state].orEmpty()} · ${relativeTime(now, t.updatedAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (st.agents.isEmpty() && !guideOpen) item {
            EmptyState(Icons.Default.Person, "Henüz hesap yok", "Bir OpenCode, Claude Code ya da API hesabı ekleyerek başla.", "Hesap ekle", onNewAccount)
        }
        item {
            AnimatedVisibility(st.guideHidden && guide.any { !it.done }, enter = fadeIn(), exit = shrinkVertically() + fadeOut()) {
                androidx.compose.material3.TextButton(onClick = { vm.setGuideHidden(false) }) { Text("Başlarken rehberini göster") }
            }
        }
    }
}
