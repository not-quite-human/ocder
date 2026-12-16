package dev.ocder.daemon.budget

import dev.ocder.daemon.AgentRuntimes
import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.board.FakeRuntime
import dev.ocder.daemon.tempDir
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.ApiKeyDto
import dev.ocder.shared.UsageScope
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BudgetTest {
    private val db = Db(File(tempDir("bud"), "db"))
    private val events = EventBus(db)
    private var clock = Clock.fixed(Instant.parse("2026-12-16T21:00:00Z"), ZoneId.of("Europe/Istanbul"))
    private val agents = mutableMapOf(
        "a1" to AgentDto("a1", "gemini", AgentKind.GEMINI, "m", inputPricePerM = 1.0, outputPricePerM = 10.0, dailyCostLimit = 0.02),
        "a2" to AgentDto("a2", "oc", AgentKind.OPENCODE, dailyTokenLimit = 1_000),
    )
    private val keys = mapOf("k1" to ApiKeyDto("k1", AgentKind.GEMINI, "k", "••••", dailyTokenLimit = 5_000))
    private fun budget() = Budget(db, events, { agents[it] }, { keys[it] }, clock)

    @Test fun costFromPricesAndDailyLimits() {
        val b = budget()
        assertEquals("2026-12-17", b.today()) // İstanbul saatiyle gece yarısını geçti
        b.record("a1", "k1", 10_000, 500)       // 0.01 + 0.005 = 0.015 USD
        assertEquals(0.015, b.usage(UsageScope.AGENT, "a1").cost, 1e-9)
        assertTrue(b.agentOk("a1")); assertFalse(b.keyOk("k1")) // anahtar 5000 token sınırını aştı
        b.record("a1", null, 5_000, 0)
        assertFalse(b.agentOk("a1"))
        assertEquals(1, events.since(0).count { it.type == "budget.exhausted" && it.payload["ref"].toString().contains("a1") })
        b.record("a2", null, 900, 200, cost = 0.5) // OpenCode kendi maliyetini bildirir
        assertFalse(b.agentOk("a2"))
        // Ertesi gün sayaçlar sıfırdan.
        clock = Clock.offset(clock, java.time.Duration.ofDays(1))
        val b2 = budget()
        assertTrue(b2.agentOk("a1") && b2.agentOk("a2") && b2.keyOk("k1"))
        assertEquals(3, b2.status(14, agents.values.toList(), keys.values.toList()).usage.count { it.day == "2026-12-17" })
    }

    @Test fun cacheTtlSizeAndReadOnlyOnly() = runBlocking {
        var now = 0L
        val c = ResponseCache(db, ttlMs = 1_000, maxBytes = 400, now = { now })
        c.put("a", "x".repeat(90)); c.put("b", "y".repeat(90))
        assertEquals("x".repeat(90), c.get("a"))
        now += 10; c.put("c", "z".repeat(90)); c.put("d", "w".repeat(90)); c.put("e", "v".repeat(90))
        assertNull(c.get("a")) // boyut sınırı: en eski atıldı
        now += 2_000
        assertNull(c.get("e")) // süre doldu
        assertTrue(ResponseCache.key("ab", "c") != ResponseCache.key("a", "bc"))

        val rt = FakeRuntime { "plan ${it.prompt}" }
        val cache = ResponseCache(db, now = { now })
        val agent = AgentDto("a1", "gemini", AgentKind.GEMINI, "m")
        val r = AgentRuntimes({ agent }, rt, rt, cache, headOf = { "HEAD1" })
        val root = tempDir("root")
        r.run("a1", root, "t", "böl", null, 1000, readOnly = true)
        r.run("a1", root, "t", "böl", null, 1000, readOnly = true)
        assertEquals(1, rt.calls.size, "ikinci planlama önbellekten")
        r.run("a1", root, "t", "kod yaz", null, 1000, readOnly = false)
        r.run("a1", root, "t", "kod yaz", null, 1000, readOnly = false)
        assertEquals(3, rt.calls.size, "kod yazan oturum önbelleğe alınmaz")
    }
}
