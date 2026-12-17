package dev.ocder.daemon.api

import dev.ocder.daemon.Daemon
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.tempDir
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoutesTest {
    private val d = Daemon(OcderPaths(tempDir("home")).ensure(), "test")
    private val auth = "Bearer ${d.tokens.token}"

    @Test fun everyEndpointRequiresToken() = testApplication {
        application { ocderModule(d) }
        for (path in listOf("/health", "/agents", "/workspaces", "/goals", "/tasks", "/approvals", "/github/accounts", "/events", "/settings", "/keys", "/mcp-info", "/doctor")) {
            assertEquals(HttpStatusCode.Unauthorized, client.get(path).status, path)
            assertEquals(HttpStatusCode.Unauthorized, client.get(path) { header("Authorization", "Bearer yanlis") }.status, path)
        }
        assertEquals(HttpStatusCode.Unauthorized, client.post("/agents") { contentType(ContentType.Application.Json); setBody("""{"name":"x"}""") }.status)
    }

    @Test fun healthWithToken() = testApplication {
        application { ocderModule(d) }
        val r = client.get("/health") { header("Authorization", auth) }
        assertEquals(HttpStatusCode.OK, r.status)
        assertTrue(r.bodyAsText().contains("\"version\":\"test\""))
    }

    @Test fun doctorReportsTools() = testApplication {
        application { ocderModule(d) }
        val r = client.get("/doctor") { header("Authorization", auth) }
        assertEquals(HttpStatusCode.OK, r.status)
        val body = r.bodyAsText()
        // Testler JVM'de koştuğu için java her zaman bulunur; opencode isteğe bağlıdır.
        assertTrue(body.contains("\"name\":\"java\"") && body.contains("\"name\":\"opencode\""), body)
        assertTrue(body.contains("\"required\":false"), body)
    }

    @Test fun createAgentAndValidation() = testApplication {
        application { ocderModule(d) }
        val ok = client.post("/agents") { header("Authorization", auth); contentType(ContentType.Application.Json); setBody("""{"name":"deepseek-1","model":"opencode/deepseek"}""") }
        assertEquals(HttpStatusCode.Created, ok.status)
        val dup = client.post("/agents") { header("Authorization", auth); contentType(ContentType.Application.Json); setBody("""{"name":"DEEPSEEK-1"}""") }
        assertEquals(HttpStatusCode.BadRequest, dup.status)
        val bad = client.post("/agents") { header("Authorization", auth); contentType(ContentType.Application.Json); setBody("{bozuk") }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertFalse(bad.bodyAsText().contains("Exception"))
    }

    @Test fun unknownIdIs404AndBadIdIs400() = testApplication {
        application { ocderModule(d) }
        assertEquals(HttpStatusCode.NotFound, client.post("/tasks/abcdefgh/retry") { header("Authorization", auth) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.post("/tasks/..%2F..%2Fetc/retry") { header("Authorization", auth) }.status)
    }

    @Test fun localWorkspaceMustExist() = testApplication {
        application { ocderModule(d) }
        val r = client.post("/workspaces") { header("Authorization", auth); contentType(ContentType.Application.Json); setBody("""{"name":"p","type":"LOCAL","path":"/yok/boyle/bir/yer"}""") }
        assertEquals(HttpStatusCode.BadRequest, r.status)
    }

    @Test fun newWorkspaceGoesToAccountsWithoutOne() = testApplication {
        application { ocderModule(d) }
        fun io.ktor.client.request.HttpRequestBuilder.json(b: String) { header("Authorization", auth); contentType(ContentType.Application.Json); setBody(b) }
        assertEquals(HttpStatusCode.Created, client.post("/agents") { json("""{"name":"oc-bos"}""") }.status)
        val dir1 = tempDir("proje1"); val dir2 = tempDir("proje2")
        val w1 = client.post("/workspaces") { json("""{"name":"p1","type":"LOCAL","path":"${dir1.path}","initGit":true}""") }
        assertEquals(HttpStatusCode.Created, w1.status, w1.bodyAsText())
        val id1 = d.workspaces.list().single().id
        assertEquals(id1, d.opencode.list().single().workspaceId)
        // Çalışma alanı seçilmiş hesap sonraki eklemede değişmez.
        assertEquals(HttpStatusCode.Created, client.post("/workspaces") { json("""{"name":"p2","type":"LOCAL","path":"${dir2.path}","initGit":true}""") }.status)
        assertEquals(id1, d.opencode.list().single().workspaceId)
    }

    @Test fun apiKeysAreWriteOnlyAndAgentsNeedMatchingKeys() = testApplication {
        application { ocderModule(d) }
        fun io.ktor.client.request.HttpRequestBuilder.json(b: String) { header("Authorization", auth); contentType(ContentType.Application.Json); setBody(b) }
        val k = client.post("/keys") { json("""{"provider":"GEMINI","label":"ana","value":"test-deger-gizli-4321"}""") }
        assertEquals(HttpStatusCode.Created, k.status)
        val body = k.bodyAsText()
        assertFalse(body.contains("gizli")); assertTrue(body.contains("••••4321"))
        assertFalse(client.get("/keys") { header("Authorization", auth) }.bodyAsText().contains("gizli"))
        val keyId = Regex("\"id\":\"([a-z0-9]{8})\"").find(body)!!.groupValues[1]
        assertEquals(HttpStatusCode.BadRequest, client.post("/agents") { json("""{"name":"g0","kind":"GEMINI","model":"gemini-3-pro"}""") }.status)
        assertEquals(HttpStatusCode.BadRequest, client.post("/agents") { json("""{"name":"o0","kind":"OPENAI","model":"gpt-5","keyIds":["$keyId"]}""") }.status)
        assertEquals(HttpStatusCode.Created, client.post("/agents") { json("""{"name":"g1","kind":"GEMINI","model":"gemini-3-pro","keyIds":["$keyId"]}""") }.status)
        // Kullanımdaki anahtar silinemez.
        assertEquals(HttpStatusCode.Conflict, client.delete("/keys/$keyId") { header("Authorization", auth) }.status)
    }
}
