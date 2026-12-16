package dev.ocder.daemon.provider

import kotlin.math.min
import kotlin.random.Random

/**
 * 2.9 Hız sınırı: token bucket. Saat dışarıdan verilir (test edilebilir).
 * [capacity] kadar birikir, saniyede [refillPerSec] dolar.
 */
class TokenBucket(
    val capacity: Double,
    private var refillPerSec: Double,
    private val nowNanos: () -> Long = System::nanoTime,
) {
    private var tokens = capacity
    private var last = nowNanos()

    init { require(capacity > 0 && refillPerSec > 0) { "kapasite ve dolum pozitif olmalı" } }

    @Synchronized fun available(): Double { refill(); return tokens }

    @Synchronized fun tryAcquire(n: Double = 1.0): Boolean {
        refill()
        if (n > tokens) return false
        tokens -= n
        return true
    }

    /** [n] token için beklenmesi gereken süre (ms); 0 ise hemen alınabilir. */
    @Synchronized fun waitMillis(n: Double = 1.0): Long {
        refill()
        if (n <= tokens) return 0
        if (n > capacity) return Long.MAX_VALUE
        return kotlin.math.ceil((n - tokens) / refillPerSec * 1000).toLong()
    }

    /** Sağlayıcı yanıt başlıklarındaki kalan değerle eşitle (bizim sayacımız iyimserse düzelt). */
    @Synchronized fun sync(remaining: Double) { refill(); tokens = min(tokens, remaining.coerceAtLeast(0.0)) }

    @Synchronized private fun refill() {
        val now = nowNanos()
        tokens = min(capacity, tokens + (now - last) / 1e9 * refillPerSec)
        last = now
    }
}

/** Anahtar başına istek/dk ve token/dk sınırı; ikisi birlikte alınır ya da hiçbiri. */
class KeyLimiter(requestsPerMin: Int, tokensPerMin: Int, nowNanos: () -> Long = System::nanoTime) {
    val requests = TokenBucket(requestsPerMin.toDouble(), requestsPerMin / 60.0, nowNanos)
    val tokens = TokenBucket(tokensPerMin.toDouble(), tokensPerMin / 60.0, nowNanos)

    @Synchronized fun tryAcquire(estimatedTokens: Int): Boolean {
        if (requests.available() < 1 || tokens.available() < estimatedTokens) return false
        return requests.tryAcquire() && tokens.tryAcquire(estimatedTokens.toDouble())
    }

    @Synchronized fun waitMillis(estimatedTokens: Int): Long =
        maxOf(requests.waitMillis(), tokens.waitMillis(estimatedTokens.toDouble()))
}

/** 2.10 Üstel geri çekilme (tam rastgele sapmalı) ve `Retry-After` çözümü. */
object Backoff {
    fun delayMillis(attempt: Int, baseMs: Long = 1_000, maxMs: Long = 60_000, rnd: Random = Random.Default): Long {
        require(attempt >= 0)
        val cap = if (attempt >= 30) maxMs else min(maxMs, baseMs shl attempt)
        return rnd.nextLong(0, cap + 1)
    }

    /** `Retry-After`: saniye ya da HTTP tarihi. Anlaşılmazsa null. */
    fun retryAfterMillis(header: String?, nowMillis: Long = System.currentTimeMillis()): Long? {
        val h = header?.trim().orEmpty()
        if (h.isEmpty()) return null
        h.toLongOrNull()?.let { return (it * 1000).coerceAtLeast(0) }
        return runCatching {
            val t = java.time.ZonedDateTime.parse(h, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            (t.toInstant().toEpochMilli() - nowMillis).coerceAtLeast(0)
        }.getOrNull()
    }
}
