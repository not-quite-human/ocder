package dev.ocder.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ocder.shared.DEV_MAX_POWER
import dev.ocder.shared.DevFocus
import dev.ocder.shared.DevLevel
import dev.ocder.shared.DevSchedule
import dev.ocder.shared.DevelopDto
import dev.ocder.shared.RunState

/**
 * Ana ekran: tek düğme. Kullanıcı neyin geliştirileceğini (güçleriyle), seviyeyi, hesabı ve sıklığı seçer;
 * gerisini daemon arka planda yönetir. Akışı görmek isteyen "Akışı gör" ile ayrıntılı ekranlara geçer.
 */
@Composable
fun DevelopScreen(
    vm: OcderViewModel, st: UiState,
    onNewAccount: () -> Unit, onAddRepo: () -> Unit, onShowFlow: () -> Unit,
) {
    val raw = st.develop
    if (raw == null) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            EmptyState(OcderIcons.Refresh, "Daemon güncel değil", "Geliştir için Termux'taki daemon'u güncelle.", "Güncelle") { vm.install() }
        }
        return
    }
    val d = developDefaults(raw, st.agents, st.workspaces)
    // Tek hesap ya da tek depo varsa kullanıcı seçmek zorunda kalmasın; bir kez kaydedilir.
    LaunchedEffect(d.agentId, d.workspaceId) { if (d != raw) vm.saveDevelop(d) }
    val run = st.playbookRuns.filter { it.playbookId == d.playbookId }.maxByOrNull { it.startedAt }
    val running = run?.state == RunState.RUNNING
    val missing = developMissing(d, st.agents, st.workspaces)

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PulseDot(if (running) Tone.ACTIVE.color() else MaterialTheme.colorScheme.onSurfaceVariant, pulsing = running, size = 8.dp)
                Spacer(Modifier.width(8.dp))
                Text(developStatus(d, running), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (running) {
            OutlinedButton(onClick = { vm.stopRun(run!!.id) }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Durdur") }
        } else {
            Button(
                onClick = { vm.runDevelop(d) }, enabled = missing == null && st.busy == null,
                shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Icon(OcderIcons.Play, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text("Geliştir", style = MaterialTheme.typography.titleMedium)
            }
        }
        missing?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Tone.WARNING.color()) }
        run?.takeIf { !running }?.let { r ->
            val failed = r.state == RunState.FAILED
            Text(
                (if (failed) "Son deneme olmadı: " + (r.note ?: "nedeni Akış'ta") else "Son geliştirme: " + runWord(r.state)).take(240),
                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onShowFlow) { Text("Akışı gör") }

        SectionTitle("Ne geliştirilsin?") {
            InfoButton(
                "Güç",
                "Her alanın gücü 1x ile 5x arasındadır. 5x, emeğin çoğu o alana gider demektir; 1x, az da olsa o alana bakılır demektir. " +
                    "Seçili çubuğa yeniden dokunursan alan kapanır.",
            )
        }
        DevFocus.entries.forEach { f ->
            PowerRow(f.label, d.focus[f] ?: 0) { p -> vm.saveDevelop(setPower(d, f, tapPower(d.focus[f] ?: 0, p))) }
        }

        SectionTitle("Seviye") {
            InfoButton("Seviye", "Bir çalıştırmada ne kadar iş yapılacağı. Low tek küçük dokunuştur; Extreme bir çalıştırmada 20 göreve kadar çıkar ve çok daha uzun sürer.")
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DevLevel.entries.forEach { l ->
                FilterChip(selected = d.level == l, onClick = { vm.saveDevelop(d.copy(level = l)) }, label = { Text(l.label, maxLines = 1) })
            }
        }

        SectionTitle("Hesap ve depo")
        if (st.agents.isEmpty()) OutlinedButton(onClick = onNewAccount, shape = MaterialTheme.shapes.small) { Text("Hesap bağla") }
        else PickerField(
            "Hesap", st.agents.firstOrNull { it.id == d.agentId }, st.agents, { it?.name ?: "Seç" },
        ) { a -> a?.let { vm.saveDevelop(d.copy(agentId = it.id)) } }
        if (st.workspaces.isEmpty()) OutlinedButton(onClick = onAddRepo, shape = MaterialTheme.shapes.small) { Text("Depo ekle") }
        else PickerField(
            "Depo", st.workspaces.firstOrNull { it.id == d.workspaceId }, st.workspaces, { it?.let { w -> w.repo ?: w.name } ?: "Seç" },
        ) { w -> w?.let { vm.saveDevelop(d.copy(workspaceId = it.id)) } }

        SectionTitle("Zamanlama")
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(d.enabled, enabled = missing == null || d.enabled, role = Role.Switch) { vm.saveDevelop(d.copy(enabled = it)) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Kendiliğinden geliştirsin", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            InfoButton(
                "Kendiliğinden",
                "Açıkken Ocder seçtiğin sıklıkta kendisi geliştirir. Soru sormaz ve planı kendisi onaylar, ama yalnızca seçtiğin depoda çalışır " +
                    "(otonom mod bu depo için açılır).",
            )
            Switch(checked = d.enabled, onCheckedChange = null, enabled = missing == null || d.enabled)
        }
        if (d.enabled) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DevSchedule.entries.filter { it != DevSchedule.MANUAL }.forEach { s ->
                FilterChip(selected = d.schedule == s, onClick = { vm.saveDevelop(d.copy(schedule = s)) }, label = { Text(s.label, maxLines = 1) })
            }
        }
    }
}

/** Alan adı ve 5 çubuklu güç seçici; seçili çubuklar yeşil. Her çubuk 48dp dokunma alanı. */
@Composable
private fun PowerRow(label: String, power: Int, onTap: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (power > 0) "${power}x" else "kapalı", style = MaterialTheme.typography.labelMedium,
            color = if (power > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(52.dp),
        )
        (1..DEV_MAX_POWER).forEach { i ->
            val on = i <= power
            val c by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh, tween(160), label = "guc")
            Box(
                Modifier.size(width = 28.dp, height = 48.dp)
                    .selectable(selected = i == power, role = Role.RadioButton) { onTap(i) }
                    .semantics { contentDescription = "$label ${i}x" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 20.dp, height = (10 + i * 3).dp).clip(MaterialTheme.shapes.extraSmall).background(c))
            }
        }
    }
}

private fun runWord(s: RunState) = when (s) {
    RunState.RUNNING -> "sürüyor"; RunState.DONE -> "bitti"; RunState.FAILED -> "olmadı"; RunState.STOPPED -> "durduruldu"
}
