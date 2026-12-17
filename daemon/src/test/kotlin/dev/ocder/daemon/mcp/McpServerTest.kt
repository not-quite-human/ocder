package dev.ocder.daemon.mcp

import dev.ocder.daemon.Daemon
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.api.ocderModule
import dev.ocder.daemon.gitRepo
import dev.ocder.daemon.tempDir
import dev.ocder.shared.NewAgent
import dev.ocder.shared.NewWorkspace
import dev.ocder.shared.OcderJson
import dev.ocder.shared.TaskState
import dev.ocder.shared.WorkspaceType
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class McpServerTest {
    private val d = Daemon(OcderPaths(tempDir("home")).ensure(), "test")
    private val mcpAuth = "Bearer ${d.mcp.token}"
    private var nextId = 1

    private suspend fun HttpClient.rpc(method: String, params: String = "{}", auth: String = mcpAuth): HttpResponse = post("/mcp") {
        header("Authorization", auth); contentType(ContentType.Application.Json)
        setBody("""{"jsonrpc":"2.0","id":${nextId++},"method":"$method","params":$params}""")
    }

    private suspend fun HttpClient.call(tool: String, args: String = "{}"): Pair<String, Boolean> {
        val r = OcderJson.parseToJsonElement(rpc("tools/call", """{"name":"$tool","arguments":$args}""").bodyAsText()).jsonObject["result"]!!.jsonObject
        return r["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content to r["isError"]!!.jsonPrimitive.boolean
    }

    @Test fun authIsSeparateFromPanelToken() = testApplication {
        application { ocderModule(d) }
        assertEquals(HttpStatusCode.Unauthorized, client.rpc("ping", auth = "Bearer yanlis").status)
        assertEquals(HttpStatusCode.Unauthorized, client.rpc("ping", auth = "Bearer ${d.tokens.token}").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/agents") { header("Authorization", mcpAuth) }.status)
        assertEquals(HttpStatusCode.OK, client.rpc("ping").status)
        // Yabancı köken (DNS rebinding) reddedilir; sunucudan akış yok.
        val foreign = client.post("/mcp") { header("Authorization", mcpAuth); header("Origin", "https://kotu.example"); contentType(ContentType.Application.Json); setBody("""{"jsonrpc":"2.0","id":1,"method":"ping"}""") }
        assertEquals(HttpStatusCode.Forbidden, foreign.status)
        assertEquals(HttpStatusCode.MethodNotAllowed, client.get("/mcp") { header("Authorization", mcpAuth) }.status)
        val info = client.get("/mcp-info") { header("Authorization", "Bearer ${d.tokens.token}") }.bodyAsText()
        assertTrue(info.contains("claude mcp add --transport http"))
    }

    @Test fun initializeListAndNotifications() = testApplication {
        application { ocderModule(d) }
        val init = OcderJson.parseToJsonElement(client.rpc("initialize", """{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}""").bodyAsText()).jsonObject["result"]!!.jsonObject
        assertEquals("2025-06-18", init["protocolVersion"]!!.jsonPrimitive.content)
        assertEquals("ocder", init["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val old = OcderJson.parseToJsonElement(client.rpc("initialize", """{"protocolVersion":"1999-01-01"}""").bodyAsText()).jsonObject["result"]!!.jsonObject
        assertEquals(McpServer.VERSIONS.first(), old["protocolVersion"]!!.jsonPrimitive.content)
        val note = client.post("/mcp") { header("Authorization", mcpAuth); contentType(ContentType.Application.Json); setBody("""{"jsonrpc":"2.0","method":"notifications/initialized"}""") }
        assertEquals(HttpStatusCode.Accepted, note.status)
        val tools = OcderJson.parseToJsonElement(client.rpc("tools/list").bodyAsText()).jsonObject["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        for (t in listOf("get_summary", "list_goals", "create_goal", "split_goal", "approve_plan", "list_tasks", "assign_task", "get_task_result", "answer_question", "retry_task", "run_playbook", "list_repos")) assertTrue(t in tools, t)
        val unknown = OcderJson.parseToJsonElement(client.rpc("nope").bodyAsText()).jsonObject
        assertEquals(-32601, unknown["error"]!!.jsonObject["code"]!!.jsonPrimitive.content.toInt())
    }

    @Test fun leadSplitsGoalAndAnswersQuestion() = testApplication {
        application { ocderModule(d) }
        val repo = gitRepo()
        val ws = runBlocking { d.workspaces.create(NewWorkspace("proje", WorkspaceType.LOCAL, path = repo.path)) }
        val a = d.opencode.create(NewAgent("isci-1"))
        val (created, e1) = client.call("create_goal", """{"title":"Giriş ekranı","text":"Giriş ekranı ekle","workspaceId":"${ws.id}","memberIds":["${a.id}"]}""")
        assertFalse(e1, created)
        val goalId = Regex("Hedef oluşturuldu: ([a-z0-9]{8})").find(created)!!.groupValues[1]
        val (bad, badErr) = client.call("split_goal", """{"goalId":"$goalId","tasks":[{"id":"a","title":"A","body":"x","deps":["a"]}]}""")
        assertTrue(badErr); assertTrue(bad.contains("kendine bağımlı"))
        val (_, e2) = client.call("split_goal", """{"goalId":"$goalId","tasks":[{"id":"t1","title":"Model","body":"veri modeli"},{"id":"t2","title":"Ekran","body":"arayüz","deps":["t1"],"type":"hard"}]}""")
        assertFalse(e2)
        val (ok, e3) = client.call("approve_plan", """{"goalId":"$goalId"}""")
        assertFalse(e3, ok)
        val tasks = d.board.tasks.all().filter { it.goalId == goalId }
        assertEquals(2, tasks.size)
        val t2 = tasks.first { it.title == "Ekran" }
        assertEquals(listOf(tasks.first { it.title == "Model" }.id), t2.deps)
        // Soru beklemeyen görev yanıtlanamaz; QUESTION durumundaki yanıtlanır ve kuyruğa döner.
        assertTrue(client.call("answer_question", """{"taskId":"${t2.id}","answer":"evet"}""").second)
        d.board.tasks.put(t2.copy(state = TaskState.QUESTION, lastStatus = "Hangi renk?"))
        val summary = client.call("get_summary").first
        assertTrue(summary.contains("Giriş ekranı") && summary.contains("QUESTION Ekran") && summary.contains("Hangi renk?"), summary)
        assertFalse(client.call("answer_question", """{"taskId":"${t2.id}","answer":"mavi"}""").second)
        val after = d.board.tasks.get(t2.id)!!
        assertEquals(TaskState.QUEUED, after.state)
        assertTrue(after.body.contains("mavi"))
        val (added, e4) = client.call("assign_task", """{"goalId":"$goalId","title":"Doküman","body":"README","type":"docs","agentId":"${a.id}"}""")
        assertFalse(e4, added)
        assertTrue(client.call("list_tasks", """{"goalId":"$goalId","state":"QUEUED"}""").first.lines().size >= 2)
    }

    @Test fun summaryIsBoundedAndMasked() = runBlocking {
        val repo = gitRepo()
        val ws = d.workspaces.create(NewWorkspace("p", WorkspaceType.LOCAL, path = repo.path))
        val a = d.opencode.create(NewAgent("x1"))
        val g = d.board.createGoal(dev.ocder.shared.NewGoal("G", "metin", ws.id, a.id, listOf(a.id)))
        repeat(200) { i -> d.board.tasks.put(dev.ocder.shared.TaskDto("t${i.toString().padStart(7, '0')}", g.id, "görev $i", "", state = TaskState.FAILED, lastStatus = "hata ghp_" + "a".repeat(36))) }
        val s = Summary(d.board, d.workspaces, { d.opencode.list() }, { 0 }, maxChars = 3000).render()
        assertTrue(s.length <= 3000)
        assertFalse(s.contains("a".repeat(36)))
        assertTrue(File(repo, ".git").exists())
    }
}
