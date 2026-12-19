package dev.ocder.daemon.opencode

import dev.ocder.shared.AgentDto
import java.util.concurrent.ConcurrentHashMap

/**
 * Hesabın model sırası: önce ana model, sonra yedekler. Bir model kotaya ya da hız sınırına takılınca bir süre
 * dinlenir ve iş sıradaki modele geçer; böylece her sağlayıcı kotası bitene kadar kullanılır.
 */
class ModelChain(private val clock: () -> Long = System::currentTimeMillis) {
    private val until = ConcurrentHashMap<String, Long>()

    /** Sıra: ana model (boşsa OpenCode'un varsayılanı, ""), sonra yedekler; tekrarlar atılır. */
    fun models(a: AgentDto): List<String> {
        val rest = a.fallbackModels.map { it.trim() }.filter { it.isNotEmpty() }
        return (listOf(a.model.trim()) + rest).distinct()
    }

    /** Şu an dinlenmeyen modeller, sırayla. */
    fun available(a: AgentDto): List<String> = models(a).filter { (until[key(a.id, it)] ?: 0) <= clock() }

    /** İlk modelin dinlenmesi bitene kadar kalan süre. */
    fun waitMs(a: AgentDto): Long = models(a).minOfOrNull { ((until[key(a.id, it)] ?: 0) - clock()).coerceAtLeast(0) } ?: 0

    fun markLimited(agentId: String, model: String, ms: Long) { until[key(agentId, model)] = clock() + ms }

    /** Dinlenen modeller ve kalan süreleri (ms). */
    fun limited(a: AgentDto): Map<String, Long> =
        models(a).mapNotNull { m -> ((until[key(a.id, m)] ?: 0) - clock()).takeIf { it > 0 }?.let { m to it } }.toMap()

    private fun key(agentId: String, model: String) = "$agentId|$model"

    companion object {
        private val QUOTA = Regex(
            "insufficient[_ ]quota|quota|credit balance|out of credits|billing|payment required|\\b402\\b|usage limit|limit reached|" +
                "resource[_ ]exhausted|exceeded your|free usage|daily limit|monthly limit",
            RegexOption.IGNORE_CASE,
        )
        private val RATE = Regex("\\b429\\b|rate[ _-]?limit|too many requests|overloaded|\\b529\\b|capacity", RegexOption.IGNORE_CASE)
        private val RETRY = Regex("(?:retry|try again)\\D{0,20}(\\d+(?:\\.\\d+)?)\\s*(ms|s|sec|second|m|min|minute|h|hour)?", RegexOption.IGNORE_CASE)
        const val RATE_MS = 5 * 60_000L
        const val QUOTA_MS = 6 * 60 * 60_000L

        /** Hata kota ya da hız sınırıysa modelin dinlenme süresi, değilse null. */
        fun cooldownMs(error: String?): Long? {
            if (error.isNullOrBlank()) return null
            val quota = QUOTA.containsMatchIn(error)
            if (!quota && !RATE.containsMatchIn(error)) return null
            RETRY.find(error)?.let { m ->
                val v = m.groupValues[1].toDouble()
                val unit = m.groupValues[2].lowercase()
                val ms = when {
                    unit == "ms" -> v
                    unit.startsWith("h") -> v * 3_600_000
                    unit.startsWith("m") -> v * 60_000
                    else -> v * 1_000
                }.toLong()
                return ms.coerceIn(10_000L, 24 * 60 * 60_000L)
            }
            return if (quota) QUOTA_MS else RATE_MS
        }
    }
}
