package dev.ocder.daemon.provider

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RateLimitTest {
    private var now = 0L
    private val clock = { now }
    private fun advance(ms: Long) { now += ms * 1_000_000 }

    @Test fun bucketDrainsAndRefills() {
        val b = TokenBucket(2.0, 1.0, clock)
        assertTrue(b.tryAcquire()); assertTrue(b.tryAcquire()); assertFalse(b.tryAcquire())
        assertEquals(1000, b.waitMillis())
        advance(1000)
        assertTrue(b.tryAcquire())
        advance(10_000)
        assertEquals(2.0, b.available())
        b.sync(0.5); assertEquals(0.5, b.available())
    }

    @Test fun keyLimiterIsAllOrNothing() {
        val k = KeyLimiter(requestsPerMin = 60, tokensPerMin = 100, nowNanos = clock)
        assertTrue(k.tryAcquire(80))
        assertFalse(k.tryAcquire(50))
        assertEquals(59.0, k.requests.available())
        assertTrue(k.waitMillis(50) > 0)
    }

    @Test fun backoffIsBoundedAndRetryAfterParses() {
        repeat(50) { a -> assertTrue(Backoff.delayMillis(a, rnd = Random(a)) in 0..60_000) }
        assertEquals(5_000, Backoff.retryAfterMillis("5"))
        assertEquals(2_000, Backoff.retryAfterMillis("Wed, 21 Oct 2015 07:28:02 GMT", 1445412480000))
        assertNull(Backoff.retryAfterMillis("bilinmez"))
    }
}
