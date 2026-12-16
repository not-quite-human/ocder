package dev.ocder.daemon.playbook

/** 2.17 Değişkenler: `{{önceki.özet}}`, `{{adım.1.sonuç}}`, `{{görev.dal}}`, `{{tarih}}`, `{{çalışma_alanı}}`. */
object Template {
    private val RX = Regex("""\{\{\s*([\p{L}\p{N}_.]+)\s*}}""")

    /** Bilinmeyen değişkenler olduğu gibi bırakılır; [missing] onları listeler. */
    fun render(text: String, vars: Map<String, String>): String =
        RX.replace(text) { m -> vars[m.groupValues[1]] ?: m.value }

    fun missing(text: String, vars: Map<String, String>): List<String> =
        RX.findAll(text).map { it.groupValues[1] }.filter { it !in vars }.distinct().toList()

    /** Önceki adımların sonuçlarından değişken tablosu. [results] adım sırasına göre (1'den). */
    fun vars(results: List<StepOutcome>, extra: Map<String, String> = emptyMap()): Map<String, String> = buildMap {
        results.forEachIndexed { i, r ->
            put("adım.${i + 1}.sonuç", r.text)
            put("adım.${i + 1}.durum", r.status.name)
            r.branch?.let { put("adım.${i + 1}.dal", it) }
        }
        results.lastOrNull()?.let { put("önceki.özet", it.summary ?: it.text); put("önceki.durum", it.status.name) }
        putAll(extra)
    }
}

enum class StepStatus { DONE, FAILED, SKIPPED }

data class StepOutcome(
    val status: StepStatus,
    val text: String,
    val summary: String? = null,
    val branch: String? = null,
    val testsPassed: Boolean? = null,
)

/** 2.15 ve 2.16: önceki sonuca bağlı koşullar. */
sealed interface Condition {
    fun test(prev: StepOutcome?): Boolean

    data class StatusIs(val status: StepStatus) : Condition {
        override fun test(prev: StepOutcome?) = prev?.status == status
    }
    data class Contains(val text: String, val negate: Boolean = false) : Condition {
        override fun test(prev: StepOutcome?) = (prev?.text?.contains(text, ignoreCase = true) == true) != negate
    }
    data object TestsPassed : Condition {
        override fun test(prev: StepOutcome?) = prev?.testsPassed == true
    }
    data class Not(val inner: Condition) : Condition {
        override fun test(prev: StepOutcome?) = !inner.test(prev)
    }
    data class All(val items: List<Condition>) : Condition {
        override fun test(prev: StepOutcome?) = items.all { it.test(prev) }
    }
}

/** 2.18 Hata politikası: dur, atla ya da N kez tekrar dene. */
sealed interface OnError {
    data object Stop : OnError
    data object Skip : OnError
    data class Retry(val times: Int) : OnError { init { require(times in 1..10) { "1-10 arası" } } }

    enum class Decision { RETRY, SKIP, STOP }

    /** [failures]: bu adımın şimdiye kadarki başarısız deneme sayısı (en az 1). */
    fun decide(failures: Int): Decision = when (this) {
        Stop -> Decision.STOP
        Skip -> Decision.SKIP
        is Retry -> if (failures <= times) Decision.RETRY else Decision.STOP
    }
}
