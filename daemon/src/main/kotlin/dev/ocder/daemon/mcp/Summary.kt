package dev.ocder.daemon.mcp

import dev.ocder.daemon.board.Board
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.AgentDto
import dev.ocder.shared.GoalState
import dev.ocder.shared.TaskDto
import dev.ocder.shared.TaskState
import dev.ocder.shared.mask

/**
 * 3.3 Baş yöneticiye giden durum özeti: hedef başlıkları, görev durumları, son hatalar ve soruları,
 * açık dalların diff istatistiği. Ham log yok, boyut sınırlı. Deterministik: aynı durum aynı metni üretir.
 */
class Summary(
    private val board: Board,
    private val workspaces: Workspaces,
    private val agents: () -> List<AgentDto>,
    private val pendingApprovals: () -> Int,
    private val maxChars: Int = 8_000,
) {
    suspend fun render(goalId: String? = null): String {
        val goals = board.goals.all().filter { goalId == null || it.id == goalId }
        if (goalId != null && goals.isEmpty()) throw NoSuchElementException("hedef yok")
        val tasks = board.tasks.all()
        val open = goals.filter { it.state != GoalState.DONE }
        val done = goals.filter { it.state == GoalState.DONE }
        val agentName = agents().associate { it.id to it.name }
        var diffBudget = 10
        val text = buildString {
            appendLine("HEDEFLER (${open.size} açık, ${done.size} bitti)")
            for (g in open) {
                val gt = tasks.filter { it.goalId == g.id }
                val ws = workspaces.get(g.workspaceId)
                appendLine("- [${g.state}] ${g.title} (id ${g.id}) · ${ws?.name ?: "?"} · ${counts(gt)}")
                g.note?.let { appendLine("  not: ${it.take(200)}") }
                for (t in gt.filter { it.state in ATTENTION }.sortedBy { it.updatedAt }) {
                    appendLine("  ! ${t.state} ${t.title} (id ${t.id}, deneme ${t.attempts}): ${(t.lastStatus ?: "-").oneLine(240)}")
                }
                for (t in gt.filter { it.state in ACTIVE }) {
                    val who = t.agentId?.let { agentName[it] ?: it } ?: "-"
                    var line = "  · ${t.state} ${t.title} (id ${t.id}) → $who"
                    t.prNumber?.let { line += " · PR #$it (${t.checks ?: "?"})" }
                    if (ws != null && t.branch != null && diffBudget-- > 0) {
                        runCatching { workspaces.shortStat(ws, t.id) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { line += " · $it" }
                    }
                    appendLine(line)
                }
            }
            if (done.isNotEmpty()) appendLine("Son bitenler: " + done.takeLast(5).joinToString("; ") { it.title.take(60) })
            appendLine()
            val ag = agents()
            appendLine("AJANLAR: " + ag.joinToString("; ") { "${it.name} (${it.kind}, ${it.state})" }.ifEmpty { "yok" })
            val n = pendingApprovals()
            if (n > 0) appendLine("Kullanıcı onayı bekleyen izin isteği: $n")
        }
        return mask(text).let { if (it.length > maxChars) it.take(maxChars - 20) + "\n… (kısaltıldı)" else it }.trimEnd()
    }

    companion object {
        val ATTENTION = setOf(TaskState.QUESTION, TaskState.BLOCKED, TaskState.FAILED)
        val ACTIVE = setOf(TaskState.ASSIGNED, TaskState.RUNNING, TaskState.DONE, TaskState.MERGING, TaskState.PR_OPEN)

        fun counts(ts: List<TaskDto>): String =
            if (ts.isEmpty()) "görev yok" else ts.groupingBy { it.state }.eachCount().entries.sortedBy { it.key.ordinal }.joinToString(", ") { "${it.value} ${it.key}" }

        fun String.oneLine(max: Int) = replace(Regex("\\s+"), " ").trim().take(max)
    }
}
