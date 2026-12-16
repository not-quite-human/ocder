package dev.ocder.daemon.handoff

import dev.ocder.daemon.board.Board
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.HandoffDto
import dev.ocder.shared.mask

/** Telefondaki Claude uygulamalarına gönderilecek kısa, sır içermeyen devir paketi. */
class Handoff(private val board: Board, private val workspaces: Workspaces) {
    suspend fun forTask(taskId: String): HandoffDto {
        val t = board.tasks.get(taskId) ?: throw NoSuchElementException("görev yok")
        val g = board.goals.get(t.goalId)
        val ws = g?.let { workspaces.get(it.workspaceId) }
        val diff = ws?.let { runCatching { workspaces.diffStat(it, t.id) }.getOrNull() }
        val body = buildString {
            appendLine("Ocder'dan devir: bir yazılım görevinde yardım gerekiyor.")
            appendLine()
            g?.let { appendLine("Hedef: ${it.title}"); appendLine(it.text.take(1200)); appendLine() }
            appendLine("Görev: ${t.title} (durum: ${t.state})")
            appendLine(t.body.take(1500))
            t.lastStatus?.let { appendLine(); appendLine("Ajanın son notu / sorusu: ${it.take(800)}") }
            ws?.let { w ->
                appendLine()
                appendLine("Depo: ${w.repo?.let { "https://github.com/$it" } ?: w.name}, dal: ${t.branch ?: w.branch}")
            }
            if (!diff.isNullOrBlank()) { appendLine(); appendLine("Değişiklik özeti:"); appendLine(diff) }
            appendLine()
            append("Lütfen ne yapılması gerektiğini kısa ve uygulanabilir şekilde yaz; yanıtını Ocder'da göreve yapıştıracağım.")
        }
        return HandoffDto("Ocder: ${t.title}", mask(body).take(4000))
    }
}
