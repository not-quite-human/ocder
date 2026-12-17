package dev.ocder.daemon.claude

import dev.ocder.daemon.EventBus
import dev.ocder.daemon.mcp.Summary
import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.shared.AgentStatus
import dev.ocder.shared.FlowRole
import dev.ocder.shared.GoalDto
import dev.ocder.shared.TaskDto
import dev.ocder.shared.parseStatus
import java.io.File

/** 3.2 ve 3.5: panonun baş yöneticiye ne zaman ve nasıl başvuracağı. Kurallar kodda, Claude yalnızca yanıt verir. */
interface Escalation {
    /** Ayarlarda seçili baş yönetici ajan; yoksa devir telefondaki Claude uygulamasına bildirimle yapılır. */
    fun managerId(): String?

    /** QUESTION/BLOCKED görev için yöneticinin yanıtı; null → kullanıcıya devret. [managerId]: akışın yöneticisi (yoksa ayarlardaki). */
    suspend fun consult(t: TaskDto, goal: GoalDto, question: String, root: File, managerId: String? = null): String?

    /** Kullanıcıya "Claude'a devredilmeli" bildirimi (panelde "Claude'da aç" eylemiyle, 1.26). */
    fun handoff(t: TaskDto, reason: String)
}

class Manager(
    private val runtime: AgentRuntime,
    private val events: EventBus,
    private val summary: () -> Summary? = { null },
    private val manager: () -> String?,
    private val timeoutMs: Long = 15 * 60_000L,
) : Escalation {
    override fun managerId(): String? = manager()

    override suspend fun consult(t: TaskDto, goal: GoalDto, question: String, root: File, managerId: String?): String? {
        val id = managerId ?: manager() ?: return null
        val ctx = summary()?.let { runCatching { it.render(goal.id) }.getOrNull() }
        events.emit("manager.consult", "taskId" to t.id, "agentId" to id)
        val r = runCatching { runtime.run(id, root, "Yönetici: ${t.title}".take(80), prompt(t, goal, question, ctx), null, timeoutMs, readOnly = true) }.getOrNull() ?: return null
        if (r.error != null && r.text.isBlank()) return null
        return answerOf(r.text)
    }

    override fun handoff(t: TaskDto, reason: String) {
        events.emit("notify", "level" to "attention", "taskId" to t.id, "action" to "handoff", "text" to "Claude'a devredilmeli: ${t.title} (${reason.take(120)})")
    }

    companion object {
        fun prompt(t: TaskDto, goal: GoalDto, question: String, summary: String?) = buildString {
            val persona = goal.flow.firstOrNull { it.role == FlowRole.MANAGER }?.persona?.takeIf { it.isNotBlank() }
            appendLine(if (persona != null) "Bu akışın yöneticisisin (koordinatör seni seçti): $persona" else "Ocder'ın baş yöneticisisin.")
            appendLine("Bir işçi ajan bu görevde takıldı ya da soru sordu; onun devam edebilmesi için karar ver.")
            appendLine()
            appendLine("HEDEF: ${goal.title}")
            appendLine(goal.text.take(1500))
            summary?.let { appendLine(); appendLine("PANO ÖZETİ:"); appendLine(it.take(3000)) }
            appendLine()
            appendLine("GÖREV: ${t.title} (deneme ${t.attempts})")
            appendLine(t.body.take(3000))
            appendLine()
            appendLine("İŞÇİNİN SORUSU / ENGELİ: ${question.take(1500)}")
            t.result?.let { appendLine(); appendLine("İŞÇİNİN SON YANITININ SONU:"); appendLine(it.takeLast(3000)) }
            appendLine()
            appendLine("Çalışma dizini salt okunur; dosyaları inceleyebilirsin ama değiştirme. İşçiye gidecek net, uygulanabilir yanıtı yaz (kararlar, dosyalar, adımlar).")
            append("Karar yalnızca kullanıcıya aitse son satıra `OCDER-STATUS: QUESTION: <kullanıcıya soru>`, yanıtın hazırsa `OCDER-STATUS: DONE` yaz.")
        }

        /** Yanıt hazırsa durum satırları çıkarılmış metin, değilse null. */
        fun answerOf(text: String): String? {
            if (parseStatus(text) != AgentStatus.Done) return null
            return text.lines().filterNot { it.trim().startsWith("OCDER-STATUS", ignoreCase = true) }.joinToString("\n").trim().takeIf { it.isNotBlank() }
        }
    }
}
