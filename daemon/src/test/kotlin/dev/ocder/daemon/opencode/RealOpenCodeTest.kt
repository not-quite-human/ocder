package dev.ocder.daemon.opencode

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.gitRepo
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.tempDir
import dev.ocder.shared.NewAgent
import dev.ocder.shared.OcderJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO as ClientCIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.ContentType
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondTextWriter
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

/**
 * Gerçek `opencode` ikilisiyle uçtan uca test. Sahte, OpenAI uyumlu bir sağlayıcı kullanır.
 * Çalıştırmak için: ./gradlew :daemon:test -Pocder.opencodeBin=/yol/opencode
 */
class RealOpenCodeTest {
    private val bin = System.getProperty("ocder.opencodeBin")

    private fun chunk(delta: String, finish: String? = null) =
        """{"id":"c","object":"chat.completion.chunk","created":1,"model":"m","choices":[{"index":0,"delta":$delta,"finish_reason":${finish?.let { "\"$it\"" } ?: "null"}}]${if (finish == "stop") ""","usage":{"prompt_tokens":3,"completion_tokens":2,"total_tokens":5}""" else ""}}"""

    @Test fun startsSecuredServerRunsTaskAndRoutesPermissions() = runBlocking {
        assumeTrue(bin != null && File(bin).canExecute(), "opencode ikilisi verilmedi")
        val mockPort = OpenCodeManager.freePort()
        val mock = embeddedServer(CIO, host = "127.0.0.1", port = mockPort) {
            routing {
                post("/v1/chat/completions") {
                    val body = call.receiveText()
                    val hasToolResult = body.contains("\"role\":\"tool\"")
                    call.respondTextWriter(ContentType.Text.EventStream) {
                        if (body.contains("RUNTOOL") && !hasToolResult) {
                            val args = OcderJson.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive("""{"command":"rm -rf secret","description":"sil"}"""))
                            write("data: ${chunk("""{"role":"assistant","tool_calls":[{"index":0,"id":"call1","type":"function","function":{"name":"bash","arguments":$args}}]}""")}\n\n")
                            write("data: ${chunk("{}", "tool_calls")}\n\n")
                        } else {
                            write("data: ${chunk("""{"role":"assistant","content":"Merhaba\nOCDER-STATUS: DONE"}""")}\n\n")
                            write("data: ${chunk("{}", "stop")}\n\n")
                        }
                        write("data: [DONE]\n\n"); flush()
                    }
                }
            }
        }.start(wait = false)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val paths = OcderPaths(tempDir("home")).ensure()
        val db = Db(paths.db); val events = EventBus(db)
        val approvals = Approvals(db, events, scope)
        val http = HttpClient(ClientCIO) { install(HttpTimeout) }
        val m = OpenCodeManager(paths, db, events, { PermissionPolicy() }, approvals, http, scope, { listOf(bin!!) }, { null })
        try {
            val a = m.create(NewAgent("test", "mock/m"))
            // Kullanıcının kendi sağlayıcı ayarı: Ocder'ın izin bloğuyla birleşmeli.
            val cfg = File(paths.account(a.id), "config/opencode/opencode.json")
            val existing = OcderJson.parseToJsonElement(cfg.readText()).jsonObject
            val provider = OcderJson.parseToJsonElement("""{"mock":{"npm":"@ai-sdk/openai-compatible","options":{"baseURL":"http://127.0.0.1:$mockPort/v1","apiKey":"x"},"models":{"m":{}}}}""")
            cfg.writeText(kotlinx.serialization.json.JsonObject(existing + ("provider" to provider)).toString())

            val client = m.ensureStarted(a.id)
            m.writeConfig(a.id)
            assertTrue(OcderJson.parseToJsonElement(cfg.readText()).jsonObject.containsKey("provider"), "kullanıcı ayarı korunmalı")

            // Parolasız istek reddedilmeli.
            val conn = URI(client.baseUrl + "/global/health").toURL().openConnection() as HttpURLConnection
            assertEquals(401, conn.responseCode)
            assertTrue(client.baseUrl.startsWith("http://127.0.0.1:"))

            val repo = gitRepo()
            val r = m.run(a.id, repo, "selam", "selam", "t1", 120_000)
            assertEquals("Merhaba\nOCDER-STATUS: DONE", r.text, r.error)

            // İzin akışı: rm -rf → kullanıcıya sorulur → reddedilir → dosya yerinde kalır.
            File(repo, "secret").writeText("gizli")
            val job = async { m.run(a.id, repo, "araç", "RUNTOOL", "t2", 120_000) }
            withTimeout(60_000) { while (approvals.list().isEmpty()) delay(200) }
            val ap = approvals.list().single()
            assertTrue(ap.detail.contains("rm -rf secret"), ap.detail)
            assertEquals("t2", ap.taskId)
            approvals.decide(ap.id, allow = false)
            job.await()
            assertTrue(File(repo, "secret").exists())
            assertFalse(db.setting("x") != null)
        } finally {
            m.stopAll(); scope.cancel(); http.close(); mock.stop(100, 500); db.close()
        }
    }
}
