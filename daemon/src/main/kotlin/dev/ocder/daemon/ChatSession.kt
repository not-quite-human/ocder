package dev.ocder.daemon

/**
 * Doğrudan sohbetin kalıcı oturumu, açıldığı klasörle birlikte saklanır ("<oturum>\n<klasör>").
 * Hesabın çalışma alanı değişirse eski oturum (eski klasörde açılmış) sürdürülmez, yenisi açılır.
 * Eski biçimde (yalnızca oturum kimliği) saklanan değerin klasörü bilinmez; o da yeni oturumla değiştirilir.
 */
object ChatSession {
    fun encode(sessionId: String, dir: String) = "$sessionId\n$dir"

    /** Saklanan oturum kimliği, yalnızca aynı klasörde açılmışsa. */
    fun forDir(stored: String?, dir: String): String? {
        val parts = stored?.split('\n', limit = 2) ?: return null
        if (parts.size != 2 || parts[1] != dir) return null
        return parts[0].takeIf { it.isNotBlank() }
    }

    /** Klasöre bakmadan oturum kimliği (sohbeti durdurmak için). */
    fun id(stored: String?): String? = stored?.substringBefore('\n')?.takeIf { it.isNotBlank() }
}
