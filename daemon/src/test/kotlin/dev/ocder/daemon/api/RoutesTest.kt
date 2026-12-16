package dev.ocder.daemon.api

import dev.ocder.daemon.Daemon
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.tempDir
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
        for (path in listOf("/health", "/agents", "/workspaces", "/goals", "/tasks", "/approvals", "/github/accounts", "/events", "/settings")) {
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
}
