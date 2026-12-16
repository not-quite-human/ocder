package dev.ocder.shared

/** Ajanın yanıtının sonuna yazdığı tek satırlık durum. */
sealed interface AgentStatus {
    data object Done : AgentStatus
    data class Blocked(val reason: String) : AgentStatus
    data class Question(val text: String) : AgentStatus
}

private val STATUS_RX = Regex("^\\s*OCDER-STATUS:\\s*(DONE|BLOCKED|QUESTION)\\s*(?::\\s*(.*))?$", RegexOption.IGNORE_CASE)

/**
 * Metindeki kod blokları dışında kalan **son** `OCDER-STATUS:` satırını ayrıştırır.
 * Satır yoksa ya da anahtar kelime bilinmiyorsa `null` döner.
 */
fun parseStatus(text: String): AgentStatus? {
    var inFence = false
    var last: AgentStatus? = null
    for (line in text.lineSequence()) {
        if (line.trimStart().startsWith("```")) { inFence = !inFence; continue }
        if (inFence) continue
        val m = STATUS_RX.find(line) ?: continue
        val arg = m.groupValues[2].trim()
        last = when (m.groupValues[1].uppercase()) {
            "DONE" -> AgentStatus.Done
            "BLOCKED" -> AgentStatus.Blocked(arg.ifBlank { "neden belirtilmedi" })
            else -> AgentStatus.Question(arg.ifBlank { "inceleme gerekli" })
        }
    }
    return last
}

/** Ajana her görevde verilen sabit, kısa talimat. */
const val STATUS_INSTRUCTION =
    "İşi sadece bu çalışma dizininde yap ve değişikliklerini git commit ile kaydet. " +
        "Yanıtının en son satırına tam olarak şunlardan birini yaz: " +
        "`OCDER-STATUS: DONE` (bitti), `OCDER-STATUS: BLOCKED: <neden>` (ilerleyemiyorum) " +
        "ya da `OCDER-STATUS: QUESTION: <soru>` (karar gerekiyor)."
