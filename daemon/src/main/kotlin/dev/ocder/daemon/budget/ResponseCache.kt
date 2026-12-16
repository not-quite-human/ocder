package dev.ocder.daemon.budget

import dev.ocder.daemon.Db
import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
data class CachedResponse(val id: String, val text: String, val createdAt: Long, val size: Int)

/**
 * 2.11 Yanıt önbelleği: (ajan/model, sistem talimatı, girdi, depo durumu) özeti → yanıt.
 * Yalnızca planlama ve özet gibi salt okunur işler için; kod yazan oturumlar önbelleğe alınmaz.
 * Süre ([ttlMs]) ve toplam boyut ([maxBytes]) sınırlı; en eskiler önce atılır.
 */
class ResponseCache(
    db: Db,
    private val ttlMs: Long = 24 * 3_600_000L,
    private val maxBytes: Int = 5_000_000,
    private val maxEntries: Int = 500,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val rows = db.table("response_cache", CachedResponse.serializer()) { it.id }
    var hits = 0L; private set
    var misses = 0L; private set

    fun get(key: String): String? {
        val r = rows.get(key)
        if (r == null || now() - r.createdAt > ttlMs) {
            if (r != null) rows.delete(key)
            misses++; return null
        }
        hits++
        return r.text
    }

    fun put(key: String, text: String) {
        if (text.isBlank() || text.length > maxBytes / 4) return
        rows.put(CachedResponse(key, text, now(), text.length))
        prune()
    }

    fun clear() = rows.all().forEach { rows.delete(it.id) }

    private fun prune() = synchronized(this) {
        val all = rows.all().sortedBy { it.createdAt }
        var total = all.sumOf { it.size }
        var count = all.size
        for (r in all) {
            val expired = now() - r.createdAt > ttlMs
            if (!expired && total <= maxBytes && count <= maxEntries) continue
            rows.delete(r.id); total -= r.size; count--
        }
    }

    companion object {
        /** Parçalardan kararlı özet anahtarı (uzunluk önekli: parça sınırları karışmasın). */
        fun key(vararg parts: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            parts.forEach { p -> val b = p.toByteArray(); md.update("${b.size}:".toByteArray()); md.update(b) }
            return md.digest().joinToString("") { "%02x".format(it) }.take(64)
        }
    }
}
