package dev.ocder.daemon.opencode

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.tempDir
import dev.ocder.shared.AgentPatch
import dev.ocder.shared.NewAgent
import dev.ocder.shared.OcderJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** OpenCode hesabına bağlanan Gemini (AI Studio) anahtarı opencode.json'a düz yazılmaz, 600 izinli dosyadan okunur. */
class GeminiKeyConfigTest {
    private val paths = OcderPaths(tempDir("home")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val secret = "test-" + "gemini".repeat(3)
    private val m = OpenCodeManager(
        paths, db, events, { PermissionPolicy() }, Approvals(db, events, scope), HttpClient(MockEngine { respondOk() }), scope,
        workspaceRoot = { null }, checkKeys = { _, _ -> },
        geminiKey = { a -> if (a.keyIds.isNotEmpty()) secret else null },
    )

    private fun cfg(id: String) = OcderJson.parseToJsonElement(File(paths.account(id), "config/opencode/opencode.json").readText()).jsonObject

    @Test fun keyGoesToAFileAndIsRemovedWithTheLink() {
        val a = m.create(NewAgent("oc", "google/gemini-x", keyIds = listOf("k1")))
        val keyFile = File(paths.account(a.id), "gemini.key")
        assertEquals(secret, keyFile.readText())
        val c = cfg(a.id)
        assertEquals("{file:${keyFile.path}}", c["provider"]!!.jsonObject["google"]!!.jsonObject["options"]!!.jsonObject["apiKey"]!!.jsonPrimitive.content)
        assertFalse(c.toString().contains(secret), "anahtar opencode.json'a düz yazılmaz")
        assertTrue(c.containsKey("permission"))

        m.update(a.id, AgentPatch(keyIds = emptyList()))
        assertFalse(keyFile.exists())
        assertNull(cfg(a.id)["provider"], "Ocder'ın yazdığı google ayarı kalkar")
    }

    @Test fun usersOwnGoogleSettingsStay() {
        val a = m.create(NewAgent("oc2", ""))
        val f = File(paths.account(a.id), "config/opencode/opencode.json")
        f.writeText("""{"provider":{"google":{"options":{"apiKey":"{env:BENIM}"}}}}""")
        m.writeConfig(a.id)
        assertEquals("{env:BENIM}", cfg(a.id)["provider"]!!.jsonObject["google"]!!.jsonObject["options"]!!.jsonObject["apiKey"]!!.jsonPrimitive.content)
    }
}
