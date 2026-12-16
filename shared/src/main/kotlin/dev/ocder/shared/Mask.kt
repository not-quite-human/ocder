package dev.ocder.shared

private val SECRET_PATTERNS = listOf(
    Regex("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{6,}"),
    Regex("\\bsk-[A-Za-z0-9_-]{16,}"),
    Regex("\\bAIza[0-9A-Za-z_-]{20,}"),
    Regex("\\bgithub_pat_[A-Za-z0-9_]{20,}"),
    Regex("\\bgh[pousr]_[A-Za-z0-9]{20,}"),
    Regex("\\b[0-9a-fA-F]{32,}\\b"),
    Regex("\\b[A-Za-z0-9+/]{40,}={0,2}"),
)

/**
 * Bilinen anahtar ve token biçimlerini `***` + son 4 karakter ile değiştirir.
 * Daemon'un her log satırı, SSE yükü ve hata mesajı buradan geçer.
 */
fun mask(text: String): String {
    var out = text
    for (rx in SECRET_PATTERNS) {
        out = rx.replace(out) { m ->
            val v = m.value
            val prefix = Regex("(?i)^(Bearer|Basic)\\s+").find(v)?.value ?: ""
            "$prefix***${v.takeLast(4)}"
        }
    }
    return out
}
