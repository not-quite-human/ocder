package dev.ocder.daemon.provider

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.tempDir
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.NewApiKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ApiRuntimeTest {
    private val home = tempDir("api")
    private val db = Db(File(home, "db"))
    private val events = EventBus(db)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keys = KeyRing(db, SecretStore(File(home, "secrets")), events)
    private val agents = db.table("agents", AgentDto.serializer()) { it.id }
    private val root = tempDir("ws")

    /** Senaryolu sahte sağlayıcı: her çağrıda (istek, anahtar) kaydedilir ve sıradaki yanıt döner. */
    private class Fake(vararg steps: (LlmRequest, String) -> LlmResponse) : LlmClient {
        val script = ArrayDeque(steps.toList())
        val calls = CopyOnWriteArrayList<Pair<LlmRequest, String>>()
        override suspend fun complete(req: LlmRequest, apiKey: String): LlmResponse {
            calls += req to apiKey
            return script.removeFirst()(req, apiKey)
        }
    }

    private fun text(t: String) = { _: LlmRequest, _: String -> LlmResponse(Msg.Assistant(t), Usage(10, 2)) }
    private fun runtime(f: Fake, cfg: ApiRuntimeConfig = ApiRuntimeConfig()) =
        ApiRuntime(agents, keys, mapOf(AgentKind.ANTHROPIC to f), { PermissionPolicy() }, Approvals(db, events, scope), events, scope, cfg)

    private fun agent(vararg keyValues: String): AgentDto {
        val ids = keyValues.mapIndexed { i, v -> keys.add(NewApiKey(AgentKind.ANTHROPIC, "k$i", v)).id }
        return agents.put(AgentDto("ajan0001", "claude", AgentKind.ANTHROPIC, "claude-opus-5-5", keyIds = ids))
    }

    @Test fun toolLoopWritesFileAndReturnsFinalText() = runBlocking {
        val a = agent("test-anahtar-0001")
        val write = ToolCall("t1", "write_file", JsonObject(mapOf("path" to JsonPrimitive("a.txt"), "content" to JsonPrimitive("selam"))))
        val f = Fake({ _, _ -> LlmResponse(Msg.Assistant("yazıyorum", listOf(write)), Usage(100, 5), "tool_use") }, text("bitti\nOCDER-STATUS: DONE"))
        val r = runtime(f).run(a.id, root, "t", "dosya yaz", "gorev001", 60_000)
        assertEquals("bitti\nOCDER-STATUS: DONE", r.text)
        assertEquals(null, r.error)
        assertEquals("selam", File(root, "a.txt").readText())
        assertEquals(110, r.inputTokens)
        val second = f.calls[1].first
        assertTrue(second.system.contains(root.path))
        val results = second.messages.last() as Msg.ToolResults
        assertEquals("t1", results.results.single().callId)
        assertEquals("test-anahtar-0001", f.calls[0].second)
    }

    @Test fun rateLimitedKeyIsCooledAndNextKeyUsed() = runBlocking {
        val a = agent("test-anahtar-aaaa", "test-anahtar-bbbb")
        val f = Fake({ _, _ -> throw ProviderException(429, "yavaş", 60_000) }, text("tamam"))
        val r = runtime(f).run(a.id, root, "t", "x", null, 60_000)
        assertEquals("tamam", r.text)
        assertEquals(listOf("test-anahtar-aaaa", "test-anahtar-bbbb"), f.calls.map { it.second })
    }

    @Test fun allKeysLimitedSurfacesForRouting() {
        val a = agent("test-anahtar-cccc")
        val f = Fake({ _, _ -> throw ProviderException(429, "yavaş", 600_000) })
        assertFailsWith<AllKeysLimitedException> { runBlocking { runtime(f).run(a.id, root, "t", "x", null, 60_000) } }
    }

    @Test fun abortStopsRun() = runBlocking {
        val a = agent("test-anahtar-dddd")
        val f = Fake({ _, _ -> runBlocking { delay(5_000) }; LlmResponse(Msg.Assistant("geç")) })
        val rt = runtime(f)
        val job = async { rt.run(a.id, root, "t", "x", "gorev002", 60_000) }
        delay(300)
        rt.abort("gorev002")
        assertEquals("durduruldu", job.await().error)
    }
}
