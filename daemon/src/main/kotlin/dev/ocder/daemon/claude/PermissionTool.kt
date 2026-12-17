package dev.ocder.daemon.claude

import dev.ocder.daemon.mcp.McpCaller
import dev.ocder.daemon.mcp.McpScope
import dev.ocder.daemon.mcp.McpServer
import dev.ocder.daemon.mcp.McpTool
import dev.ocder.daemon.mcp.McpToolError
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.Decision
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.policy.PermissionRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * 3.4 Claude Code'un `--permission-prompt-tool` aracı. Claude Code her izin gerektiren araç
 * çağrısında bunu çağırır; karar 1.20 izin politikasıyla (OpenCode ve API ajanlarıyla aynı kurallar)
 * verilir, ASK kullanıcı onayına düşer. Yanıt Claude Code'un beklediği JSON'dur:
 * `{"behavior":"allow","updatedInput":{…}}` ya da `{"behavior":"deny","message":"…"}`.
 */
object PermissionTool {
    fun build(policy: () -> PermissionPolicy, approvals: Approvals, onDenied: (McpCaller, String) -> Unit = { _, _ -> }): McpTool = McpTool(
        name = ClaudeCodeRuntime.PERMISSION_TOOL,
        description = "Ocder izin denetimi (Claude Code --permission-prompt-tool).",
        inputSchema = McpServer.schema(
            "tool_name" to McpServer.str("Araç adı"),
            "input" to buildJsonObject { put("type", "object"); put("description", "Aracın girdisi") },
            "tool_use_id" to McpServer.str("Çağrı kimliği"),
            required = listOf("tool_name", "input"),
        ).let { JsonObject(it - "additionalProperties") },
        scopes = setOf(McpScope.LEAD, McpScope.WORKER),
        sessionOnly = true,
        raw = true,
    ) { args, caller ->
        val tool = (args["tool_name"] as? JsonPrimitive)?.contentOrNull ?: throw McpToolError("tool_name gerekli")
        val input = args["input"] as? JsonObject ?: JsonObject(emptyMap())
        val root = caller.root ?: throw McpToolError("bağlamsız oturum")
        val req = request(tool, input)
        val decision = when {
            req == null -> Decision.ALLOW
            caller.readOnly -> policy().decideReadOnly(req, root)
            else -> policy().decide(req, root)
        }
        val detail = "$tool: " + (req?.command ?: req?.path ?: input.toString()).take(500)
        val allow = when (decision) {
            Decision.ALLOW -> true
            Decision.DENY -> false.also { onDenied(caller, detail) }
            Decision.ASK -> {
                val d = CompletableDeferred<Boolean>()
                approvals.request(caller.agentId ?: "claude", caller.taskId, req?.permission ?: tool, detail) { d.complete(it) }
                d.await()
            }
        }
        reply(allow, input, if (decision == Decision.DENY) "Ocder izin politikası reddetti: çalışma dizini dışı ya da yasak işlem." else "Kullanıcı onaylamadı.")
    }

    fun reply(allow: Boolean, input: JsonObject, message: String): String = buildJsonObject {
        if (allow) { put("behavior", "allow"); put("updatedInput", input) } else { put("behavior", "deny"); put("message", message) }
    }.toString()

    /**
     * Claude Code araçlarını politika isteğine çevirir; null: Ocder'ın kendi MCP araçları ve
     * yan etkisiz iç araçlar (her zaman izinli).
     */
    fun request(tool: String, input: JsonObject): PermissionRequest? {
        fun s(k: String) = (input[k] as? JsonPrimitive)?.contentOrNull
        return when {
            tool.startsWith("mcp__${McpServer.SERVER_NAME}__") -> null
            tool == "Bash" -> PermissionRequest("bash", emptyList(), command = s("command") ?: "")
            tool in setOf("Edit", "Write", "MultiEdit") -> PermissionRequest("edit", emptyList(), path = s("file_path") ?: "")
            tool == "NotebookEdit" -> PermissionRequest("edit", emptyList(), path = s("notebook_path") ?: "")
            tool in setOf("Read", "Glob", "Grep", "LS") -> PermissionRequest("read", listOfNotNull(s("file_path") ?: s("path")))
            tool in setOf("TodoWrite", "Task", "ExitPlanMode") -> PermissionRequest("todowrite", emptyList())
            tool == "WebFetch" || tool == "WebSearch" -> PermissionRequest("webfetch", listOfNotNull(s("url") ?: s("query")))
            else -> PermissionRequest(tool.lowercase(), emptyList())
        }
    }
}
