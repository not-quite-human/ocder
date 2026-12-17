package dev.ocder.daemon.provider

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.tempDir
import dev.ocder.shared.AgentKind
import dev.ocder.shared.NewApiKey
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class KeyRingTest {
    private val home = tempDir("keys")
    private val db = Db(File(home, "db"))
    private var nowMs = 1_000_000L
    private var nowNs = 0L
    private val overBudget = mutableSetOf<String>()
    private val ring = KeyRing(db, SecretStore(File(home, "secrets")), EventBus(db), { nowMs }, { nowNs }, usable = { it !in overBudget })

    @Test fun valueIsEncryptedAndNeverInMetadata() {
        val k = ring.add(NewApiKey(AgentKind.GEMINI, "ana", "test-gizli-deger-9876"))
        assertEquals("••••9876", k.hint)
        val dump = db.connection().createStatement().executeQuery("SELECT data FROM api_keys").use { it.next(); it.getString(1) }
        assertFalse(dump.contains("gizli"))
        assertFalse(File(home, "secrets").walk().filter { it.isFile }.any { it.readText().contains("gizli") })
        ring.delete(k.id)
        assertTrue(ring.list().isEmpty())
    }

    @Test fun validation() {
        val g = ring.add(NewApiKey(AgentKind.GEMINI, "g", "test-anahtar-1111"))
        assertFailsWith<IllegalArgumentException> { ring.add(NewApiKey(AgentKind.OPENCODE, "x", "test-anahtar-1111")) }
        assertFailsWith<IllegalArgumentException> { ring.add(NewApiKey(AgentKind.OPENAI, "x", "kısa")) }
        assertFailsWith<IllegalArgumentException> { ring.add(NewApiKey(AgentKind.OPENAI, "x", "boşluk var içinde")) }
        assertFailsWith<IllegalArgumentException> { ring.validate(AgentKind.OPENAI, listOf(g.id)) }
        assertFailsWith<IllegalArgumentException> { ring.validate(AgentKind.GEMINI, emptyList()) }
        // OpenCode hesabına isteğe bağlı tek bir Gemini (AI Studio) anahtarı bağlanabilir.
        ring.validate(AgentKind.OPENCODE, listOf(g.id))
        ring.validate(AgentKind.OPENCODE, emptyList())
        val o = ring.add(NewApiKey(AgentKind.OPENAI, "o", "test-anahtar-2222"))
        val g2 = ring.add(NewApiKey(AgentKind.GEMINI, "g2", "test-anahtar-3333"))
        assertFailsWith<IllegalArgumentException> { ring.validate(AgentKind.OPENCODE, listOf(o.id)) }
        assertFailsWith<IllegalArgumentException> { ring.validate(AgentKind.OPENCODE, listOf(g.id, g2.id)) }
        assertFailsWith<IllegalArgumentException> { ring.validate(AgentKind.CLAUDE_CODE, listOf(g.id)) }
        assertEquals("test-anahtar-1111", ring.value(g.id))
        ring.validate(AgentKind.GEMINI, listOf(g.id))
    }

    @Test fun rotatesOnCooldownAndLimiter() {
        val a = ring.add(NewApiKey(AgentKind.OPENAI, "a", "test-anahtar-aaaa", requestsPerMin = 2))
        val b = ring.add(NewApiKey(AgentKind.OPENAI, "b", "test-anahtar-bbbb", requestsPerMin = 60))
        val ids = listOf(a.id, b.id)
        assertEquals(a.id, (ring.acquire(ids, 10) as KeyPick.Got).id)
        ring.coolDown(a.id, 30_000, "429")
        assertEquals(b.id, (ring.acquire(ids, 10) as KeyPick.Got).id)
        nowMs += 31_000
        assertEquals(a.id, (ring.acquire(ids, 10) as KeyPick.Got).id) // a'nın 2. isteği
        assertEquals(b.id, (ring.acquire(ids, 10) as KeyPick.Got).id) // a dakikalık sınırda
        ring.coolDown(b.id, 60_000, "429")
        val w = assertIs<KeyPick.Wait>(ring.acquire(ids, 10))
        assertTrue(w.waitMs in 1..30_000, "a'nın sayacı dolana kadar: ${w.waitMs}")
        nowNs += 30_000_000_000L
        assertEquals(a.id, (ring.acquire(ids, 10) as KeyPick.Got).id)
        assertEquals(KeyPick.None, ring.acquire(listOf("yokyokyo"), 1))
    }

    @Test fun skipsKeysOverBudget() {
        val a = ring.add(NewApiKey(AgentKind.ANTHROPIC, "a", "test-anahtar-eeee"))
        val b = ring.add(NewApiKey(AgentKind.ANTHROPIC, "b", "test-anahtar-ffff"))
        overBudget += a.id
        assertEquals(b.id, (ring.acquire(listOf(a.id, b.id), 10) as KeyPick.Got).id)
        overBudget += b.id
        assertEquals(KeyRing.BUDGET_WAIT_MS, assertIs<KeyPick.Wait>(ring.acquire(listOf(a.id, b.id), 10)).waitMs)
        assertEquals(null, ring.waitMillis(listOf(a.id, b.id)))
    }
}
