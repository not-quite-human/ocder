package dev.ocder.daemon.opencode

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.provider.AllKeysLimitedException
import dev.ocder.daemon.tempDir
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentPatch
import dev.ocder.shared.NewAgent
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Model sırası: kotaya takılan model dinlenir, iş sıradaki modele geçer. */
class ModelChainTest {
    @Test fun detectsQuotaAndRateLimits() {
        assertEquals(ModelChain.QUOTA_MS, ModelChain.cooldownMs("APIError: insufficient_quota: You exceeded your current quota"))
        assertEquals(ModelChain.RATE_MS, ModelChain.cooldownMs("429 Too Many Requests"))
        assertEquals(30_000L, ModelChain.cooldownMs("Rate limit reached, please try again in 30s"))
        assertEquals(2 * 3_600_000L, ModelChain.cooldownMs("Free usage limit reached. Retry after 2 hours"))
        assertNull(ModelChain.cooldownMs("TypeError: undefined is not a function"))
        assertNull(ModelChain.cooldownMs(null))
    }

    @Test fun orderAndCooldown() {
        var now = 1_000L
        val c = ModelChain { now }
        val a = AgentDto("a", "A", model = "opencode/x", fallbackModels = listOf("google/y", "opencode/x", " ", "openrouter/z"))
        assertEquals(listOf("opencode/x", "google/y", "openrouter/z"), c.models(a))
        c.markLimited("a", "opencode/x", 500)
        assertEquals(listOf("google/y", "openrouter/z"), c.available(a))
        assertEquals(mapOf("opencode/x" to 500L), c.limited(a))
        now += 600
        assertEquals(3, c.available(a).size)
        assertEquals(listOf("", "google/y"), c.models(AgentDto("b", "B", fallbackModels = listOf("google/y"))))
    }

    @Test fun cleanModelsValidates() {
        assertEquals(listOf("google/gemini-3-pro", "opencode/big-pickle"), OpenCodeManager.cleanModels(listOf(" google/gemini-3-pro", "opencode/big-pickle", "google/gemini-3-pro")))
        assertFailsWith<IllegalArgumentException> { OpenCodeManager.cleanModels(listOf("bad model")) }
    }

    private val paths = OcderPaths(tempDir("home")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val m = OpenCodeManager(
        paths, db, events, { PermissionPolicy() }, Approvals(db, events, scope), HttpClient(MockEngine { respondOk() }), scope,
        workspaceRoot = { null }, checkKeys = { _, _ -> },
    )

    @AfterTest fun close() = db.close()

    @Test fun fallsThroughChainUntilAModelWorks() = runBlocking {
        val a = m.create(NewAgent("oc", model = "opencode/free"))
        val n = m.update(a.id, AgentPatch(fallbackModels = listOf("google/gemini", "openrouter/z")))
        val tried = mutableListOf<Pair<String, String?>>()
        val r = m.withModelChain(n) { model, carried ->
            tried += model to carried
            when (model) {
                "opencode/free" -> PromptResult("", "Free usage limit reached")
                "google/gemini" -> throw OpenCodeException("HTTP 429 RESOURCE_EXHAUSTED")
                else -> PromptResult("bitti")
            }
        }
        assertEquals("bitti", r.text)
        assertEquals(listOf("opencode/free", "google/gemini", "openrouter/z"), tried.map { it.first })
        assertTrue(tried.last().second!!.contains("429"))
        // Dinlenen modeller bir sonraki işte atlanır.
        val next = mutableListOf<String>()
        m.withModelChain(n) { model, _ -> next += model; PromptResult("ok") }
        assertEquals(listOf("openrouter/z"), next)
        assertEquals(listOf("opencode/free", "google/gemini"), m.modelChain(a.id).limited.keys.toList())
    }

    @Test fun allLimitedHandsTaskToAnotherAccount() = runBlocking {
        val a = m.create(NewAgent("oc2", model = "opencode/free"))
        assertFailsWith<AllKeysLimitedException> { m.withModelChain(a) { _, _ -> PromptResult("", "quota exceeded") } }
        val e = assertFailsWith<AllKeysLimitedException> { m.withModelChain(a) { _, _ -> PromptResult("ok") } }
        assertTrue(e.waitMs > 0)
    }

    @Test fun otherErrorsAreNotRetried() = runBlocking {
        val a = m.create(NewAgent("oc3", model = "opencode/free"))
        val n = m.update(a.id, AgentPatch(fallbackModels = listOf("google/gemini")))
        var calls = 0
        val r = m.withModelChain(n) { _, _ -> calls++; PromptResult("", "derleme hatası") }
        assertEquals("derleme hatası", r.error)
        assertEquals(1, calls)
    }
}
