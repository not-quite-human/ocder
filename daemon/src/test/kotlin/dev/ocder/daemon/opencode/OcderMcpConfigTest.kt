package dev.ocder.daemon.opencode

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.tempDir
import dev.ocder.shared.NewAgent
import dev.ocder.shared.OcderJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** OpenCode hesapları Ocder MCP'ye bağlanır: token dosyada, opencode.json'da yalnızca `{file:…}` başvurusu. */
class OcderMcpConfigTest {
    private val paths = OcderPaths(tempDir("home")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var access: McpAccess? = McpAccess("http://127.0.0.1:7420/mcp", "tok-" + "x".repeat(20))
    private val m = OpenCodeManager(
        paths, db, events, { PermissionPolicy() }, Approvals(db, events, scope), HttpClient(MockEngine { respondOk() }), scope,
        workspaceRoot = { null }, checkKeys = { _, _ -> }, mcpAccess = { access },
    )

    @AfterTest fun close() = db.close()

    private fun cfg(id: String) = OcderJson.parseToJsonElement(File(paths.account(id), "config/opencode/opencode.json").readText()).jsonObject

    @Test fun writesRemoteMcpWithTokenFile() {
        val a = m.create(NewAgent("oc"))
        val text = File(paths.account(a.id), "config/opencode/opencode.json").readText()
        assertFalse(text.contains(access!!.token), "token opencode.json'a düz yazılmamalı")
        val ocder = cfg(a.id)["mcp"]!!.jsonObject["ocder"]!!.jsonObject
        assertEquals("remote", ocder["type"]!!.jsonPrimitive.content)
        assertEquals("http://127.0.0.1:7420/mcp", ocder["url"]!!.jsonPrimitive.content)
        val tokenFile = File(paths.account(a.id), "ocder-mcp.token")
        assertEquals("Bearer {file:${tokenFile.path}}", ocder["headers"]!!.jsonObject["Authorization"]!!.jsonPrimitive.content)
        assertEquals(access!!.token, tokenFile.readText().trim())
    }

    @Test fun keepsUserServersAndRemovesOursWhenDisabled() {
        val a = m.create(NewAgent("oc2"))
        val f = File(paths.account(a.id), "config/opencode/opencode.json")
        val withUser = JsonObject(cfg(a.id) + ("mcp" to JsonObject(cfg(a.id)["mcp"]!!.jsonObject + ("benim" to JsonObject(emptyMap())))))
        f.writeText(OcderJson.encodeToString(JsonObject.serializer(), withUser))
        access = null
        m.writeConfig(a.id)
        val mcp = cfg(a.id)["mcp"]!!.jsonObject
        assertNull(mcp["ocder"])
        assertTrue("benim" in mcp)
        assertFalse(File(paths.account(a.id), "ocder-mcp.token").exists())
    }
}
