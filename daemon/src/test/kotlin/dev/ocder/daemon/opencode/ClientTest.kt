package dev.ocder.daemon.opencode

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClientTest {
    @Test fun parsesPromptResponse() {
        val r = OpenCodeClient.parsePrompt("""{"info":{"cost":0.01,"tokens":{"input":10,"output":5}},"parts":[{"type":"step-start"},{"type":"text","text":"Merhaba\nOCDER-STATUS: DONE"},{"type":"text","text":"gizli","synthetic":true}]}""")
        assertEquals("Merhaba\nOCDER-STATUS: DONE", r.text)
        assertEquals(10, r.inputTokens); assertEquals(5, r.outputTokens)
    }

    @Test fun parsesError() {
        val r = OpenCodeClient.parsePrompt("""{"info":{"error":{"name":"ProviderAuthError","data":{"message":"anahtar geçersiz"}}},"parts":[]}""")
        assertEquals("ProviderAuthError: anahtar geçersiz", r.error)
    }

    @Test fun sendsBasicAuthModelAndDirectory() = runTest {
        var seen: io.ktor.client.engine.mock.MockRequestHandleScope? = null
        val engine = MockEngine { req ->
            assertEquals("Basic " + java.util.Base64.getEncoder().encodeToString("opencode:pw".toByteArray()), req.headers[HttpHeaders.Authorization])
            assertEquals("/wt/a", req.url.parameters["directory"])
            val body = String(req.body.toByteArray())
            assertTrue(body.contains("\"providerID\":\"opencode\"") && body.contains("\"modelID\":\"deepseek-v3\""), body)
            respond("""{"info":{},"parts":[{"type":"text","text":"ok"}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val c = OpenCodeClient("http://127.0.0.1:1", "pw", HttpClient(engine) { install(io.ktor.client.plugins.HttpTimeout) })
        assertEquals("ok", c.prompt("ses_1", "/wt/a", "selam", "opencode/deepseek-v3", 1000).text)
    }
}
