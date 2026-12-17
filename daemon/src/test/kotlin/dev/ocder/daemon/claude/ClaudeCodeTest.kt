package dev.ocder.daemon.claude

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.mcp.McpCaller
import dev.ocder.daemon.mcp.McpScope
import dev.ocder.daemon.mcp.McpServer
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.tempDir
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.OcderJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClaudeCodeTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val paths = OcderPaths(tempDir("home")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val agents = db.table("agents", AgentDto.serializer()) { it.id }
    private val approvals = Approvals(db, events, scope)
    private val mcp = McpServer(paths.mcpToken, "test") { listOf(PermissionTool.build({ PermissionPolicy() }, approvals)) }

    @AfterTest fun tearDown() { scope.cancel(); db.close() }

    /** Sahte `claude`: argümanları, stdin'i, ortamı ve MCP yapılandırmasını dosyaya yazar, stream-json basar. */
    private fun fakeClaude(): File {
        val dir = tempDir("bin")
        val f = File(dir, "claude")
        f.writeText(
            """
            #!/usr/bin/env bash
            out="${'$'}(dirname "${'$'}0")"
            printf '%s\n' "${'$'}@" > "${'$'}out/args"
            cat > "${'$'}out/stdin"
            echo "${'$'}CLAUDE_CONFIG_DIR" > "${'$'}out/env"
            cfg=""; prev=""
            for a in "${'$'}@"; do [ "${'$'}prev" = "--mcp-config" ] && cfg="${'$'}a"; prev="${'$'}a"; done
            cp "${'$'}cfg" "${'$'}out/mcp.json"
            echo '{"type":"system","subtype":"init","session_id":"s-123"}'
            echo 'gürültü satırı'
            echo '{"type":"assistant","message":{"content":[{"type":"tool_use","name":"Bash","input":{"command":"ls"}}]}}'
            echo '{"type":"result","subtype":"success","is_error":false,"result":"bitti\nOCDER-STATUS: DONE","session_id":"s-123","total_cost_usd":0.25,"usage":{"input_tokens":100,"cache_read_input_tokens":50,"output_tokens":20}}'
            """.trimIndent() + "\n",
        )
        f.setExecutable(true)
        return f
    }

    @Test fun runsHeadlessWithScopedMcpTokenAndParsesResult() = runBlocking {
        val bin = fakeClaude()
        agents.put(AgentDto("cc000001", "claude-1", AgentKind.CLAUDE_CODE, model = "opus"))
        var usage = 0L
        val rt = ClaudeCodeRuntime(paths, db, agents, events, mcp, { "http://127.0.0.1:7420/mcp" }, { listOf(bin.path) }, onUsage = { _, r -> usage = r.inputTokens + r.outputTokens })
        val root = tempDir("wt")
        val r = rt.run("cc000001", root, "görev", "ÇOK GİZLİ OLMAYAN İSTEM", "task0001", 60_000)
        assertEquals("bitti\nOCDER-STATUS: DONE", r.text)
        assertNull(r.error)
        assertEquals(150, r.inputTokens); assertEquals(20, r.outputTokens); assertEquals(0.25, r.cost)
        assertEquals(170, usage)
        val args = File(bin.parentFile, "args").readLines()
        assertTrue(args.containsAll(listOf("-p", "--strict-mcp-config", "--permission-prompt-tool", "mcp__ocder__permission_check", "--model", "opus")))
        assertFalse(args.any { it.contains("İSTEM") }, "istem argümanda olmamalı")
        assertEquals("ÇOK GİZLİ OLMAYAN İSTEM", File(bin.parentFile, "stdin").readText())
        assertTrue(File(bin.parentFile, "env").readText().trim().endsWith("cc000001/claude"))
        // Çalıştırmaya özel token işi bitince geçersiz, yapılandırma dosyası silinmiş.
        val cfg = OcderJson.parseToJsonElement(File(bin.parentFile, "mcp.json").readText()).jsonObject
        val auth = cfg["mcpServers"]!!.jsonObject["ocder"]!!.jsonObject["headers"]!!.jsonObject["Authorization"]!!.jsonPrimitive.content
        assertNull(mcp.authenticate(auth))
        assertTrue(paths.account("cc000001").listFiles()!!.none { it.name.startsWith("mcp-") })
        assertTrue(events.since(0).any { it.type == "agent.activity" && it.payload["tool"]?.jsonPrimitive?.content == "Bash" })
        assertTrue(agents.get("cc000001")!!.lastOutput!!.contains("bitti"))
    }

    @Test fun chatResumesSession() = runBlocking {
        val bin = fakeClaude()
        agents.put(AgentDto("cc000002", "claude-2", AgentKind.CLAUDE_CODE))
        val rt = ClaudeCodeRuntime(paths, db, agents, events, mcp, { "http://x/mcp" }, { listOf(bin.path) })
        rt.chat("cc000002", "merhaba", newSession = false)
        assertFalse(File(bin.parentFile, "args").readLines().contains("--resume"))
        rt.chat("cc000002", "devam", newSession = false)
        val args = File(bin.parentFile, "args").readLines()
        assertEquals("s-123", args[args.indexOf("--resume") + 1])
    }

    @Test fun chatStartsNewSessionWhenWorkspaceChanges() = runBlocking {
        val bin = fakeClaude()
        val a = tempDir("ws-a"); val b = tempDir("ws-b")
        agents.put(AgentDto("cc000004", "claude-4", AgentKind.CLAUDE_CODE, workspaceId = "a"))
        val rt = ClaudeCodeRuntime(paths, db, agents, events, mcp, { "http://x/mcp" }, { listOf(bin.path) },
            workspaceRoot = { mapOf("a" to a, "b" to b)[it] })
        rt.chat("cc000004", "merhaba", newSession = false)
        rt.chat("cc000004", "devam", newSession = false)
        assertTrue(File(bin.parentFile, "args").readLines().contains("--resume"))
        agents.update("cc000004") { it.copy(workspaceId = "b") }
        rt.chat("cc000004", "yeni depo", newSession = false)
        assertFalse(File(bin.parentFile, "args").readLines().contains("--resume"))
    }

    @Test fun missingBinaryIsReportedNotThrown() = runBlocking {
        agents.put(AgentDto("cc000003", "claude-3", AgentKind.CLAUDE_CODE))
        val rt = ClaudeCodeRuntime(paths, db, agents, events, mcp, { "http://x/mcp" }, { listOf("/yok/claude") })
        val r = rt.run("cc000003", tempDir("wt"), "t", "p", null, 10_000)
        assertTrue(r.error!!.contains("claude çalıştırılamadı"))
    }

    private suspend fun permission(caller: McpCaller, tool: String, input: String): JsonObject {
        val reply = mcp.dispatch(OcderJson.parseToJsonElement(
            """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"permission_check","arguments":{"tool_name":"$tool","input":$input,"tool_use_id":"x"}}}""",
        ).jsonObject, caller)!!
        val text = reply["result"]!!.jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        return OcderJson.parseToJsonElement(text).jsonObject
    }

    @Test fun permissionToolAppliesPolicy() = runBlocking {
        val root = tempDir("wt")
        val worker = McpCaller(McpScope.WORKER, "cc000001", root, "task0001")
        val ok = permission(worker, "Bash", """{"command":"git status"}""")
        assertEquals("allow", ok["behavior"]!!.jsonPrimitive.content)
        assertEquals("git status", ok["updatedInput"]!!.jsonObject["command"]!!.jsonPrimitive.content)
        assertEquals("allow", permission(worker, "Edit", """{"file_path":"${File(root, "a.kt").path}","old_string":"a","new_string":"b"}""")["behavior"]!!.jsonPrimitive.content)
        assertEquals("deny", permission(worker, "Write", """{"file_path":"/etc/passwd","content":"x"}""")["behavior"]!!.jsonPrimitive.content)
        assertEquals("deny", permission(worker.copy(readOnly = true), "Edit", """{"file_path":"${File(root, "a.kt").path}"}""")["behavior"]!!.jsonPrimitive.content)
        // Tehlikeli komut kullanıcı onayına düşer; onay verilince izin.
        val pending = async { permission(worker, "Bash", """{"command":"rm -rf build"}""") }
        withTimeout(5_000) { while (approvals.list().isEmpty()) delay(20) }
        approvals.decide(approvals.list().first().id, allow = true)
        assertEquals("allow", pending.await()["behavior"]!!.jsonPrimitive.content)
    }

    @Test fun workerSeesOnlyPermissionToolAndPersistentTokenNone() = runBlocking {
        val list = { c: McpCaller -> mcp.visibleTools(c).map { it.name } }
        assertEquals(listOf("permission_check"), list(McpCaller(McpScope.WORKER, "a", tempDir("r"))))
        assertEquals(emptyList(), list(McpCaller(McpScope.LEAD)))
    }
}
