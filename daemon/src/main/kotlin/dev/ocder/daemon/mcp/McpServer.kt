package dev.ocder.daemon.mcp

import dev.ocder.daemon.Log
import dev.ocder.daemon.TokenStore
import dev.ocder.daemon.randomSecret
import dev.ocder.shared.OcderJson
import dev.ocder.shared.mask
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** MCP çağıranının yetkisi: baş yönetici tüm araçları, işçi yalnızca izin aracını görür. */
enum class McpScope { LEAD, WORKER }

/**
 * Çağıran bağlamı. Kalıcı token (kullanıcının kendi Claude Code'u) [LEAD] ve bağlamsızdır;
 * daemon'un başlattığı Claude Code oturumları kendi kısa ömürlü token'larıyla gelir.
 */
data class McpCaller(
    val scope: McpScope,
    val agentId: String? = null,
    val root: File? = null,
    val taskId: String? = null,
    val readOnly: Boolean = false,
)

class McpTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val scopes: Set<McpScope> = setOf(McpScope.LEAD),
    /** Yalnızca daemon'un başlattığı oturumlara görünür (ör. izin aracı). */
    val sessionOnly: Boolean = false,
    /** Çıktı maskelenmez ve kısaltılmaz (izin aracı girdiyi aynen geri döndürmeli). */
    val raw: Boolean = false,
    val handler: suspend (args: JsonObject, caller: McpCaller) -> String,
)

class McpToolError(msg: String) : Exception(msg)

/** MCP yanıtı: gövde boşsa 202 (bildirim), değilse JSON. */
data class McpReply(val status: Int, val body: String? = null)

/**
 * 3.1 Daemon'un MCP sunucusu (Streamable HTTP, yalnızca POST + JSON yanıt; sunucudan istemciye akış yok).
 * Kimlik doğrulama panel token'ından ayrı bir token'la yapılır, böylece Claude'a verilen yetki
 * API anahtarları ya da ayarlar gibi panel uçlarını kapsamaz.
 */
class McpServer(
    tokenFile: File,
    private val version: String,
    tools: () -> List<McpTool>,
) {
    private val persistent = TokenStore(tokenFile)
    private val sessions = ConcurrentHashMap<String, McpCaller>()
    private val toolList by lazy(tools)

    /** Kullanıcının Claude Code'una verilecek kalıcı token (ilk istekte üretilir, dosya modu 600). */
    val token: String get() = persistent.token

    /** Daemon'un başlattığı bir Claude Code oturumu için kısa ömürlü token. */
    fun issue(caller: McpCaller): String = randomSecret().also { sessions[it] = caller }

    fun revoke(token: String) { sessions.remove(token) }

    fun authenticate(authorization: String?): McpCaller? {
        if (authorization == null || !authorization.startsWith("Bearer ")) return null
        val given = authorization.removePrefix("Bearer ").trim()
        if (persistent.check(authorization)) return McpCaller(McpScope.LEAD)
        // Sabit zamanlı karşılaştırma: anahtar araması yerine hepsi karşılaştırılır.
        var found: McpCaller? = null
        for ((t, c) in sessions) if (MessageDigest.isEqual(t.toByteArray(), given.toByteArray())) found = c
        return found
    }

    fun visibleTools(caller: McpCaller): List<McpTool> =
        toolList.filter { caller.scope in it.scopes && (!it.sessionOnly || caller.root != null) }

    /** Ham HTTP isteğini işler. */
    suspend fun handle(authorization: String?, origin: String?, protocolHeader: String?, body: String): McpReply {
        if (origin != null && !localOrigin(origin)) return McpReply(403, error(JsonNull, -32600, "izin verilmeyen köken").toString())
        val caller = authenticate(authorization) ?: return McpReply(401)
        if (protocolHeader != null && protocolHeader !in VERSIONS) return McpReply(400, error(JsonNull, -32600, "desteklenmeyen protokol sürümü").toString())
        val msg = runCatching { OcderJson.parseToJsonElement(body) }.getOrElse { return McpReply(400, error(JsonNull, -32700, "ayrıştırma hatası").toString()) }
        return when (msg) {
            is JsonArray -> {
                val out = msg.mapNotNull { (it as? JsonObject)?.let { o -> dispatch(o, caller) } }
                if (out.isEmpty()) McpReply(202) else McpReply(200, JsonArray(out).toString())
            }
            is JsonObject -> dispatch(msg, caller)?.let { McpReply(200, it.toString()) } ?: McpReply(202)
            else -> McpReply(400, error(JsonNull, -32600, "geçersiz istek").toString())
        }
    }

    /** Tek JSON-RPC mesajı; bildirim ve yanıtlar için null. */
    internal suspend fun dispatch(m: JsonObject, caller: McpCaller): JsonObject? {
        val id = m["id"] ?: return null
        val method = m["method"]?.jsonPrimitive?.contentOrNull ?: return null
        val params = m["params"] as? JsonObject ?: JsonObject(emptyMap())
        return when (method) {
            "initialize" -> result(id, buildJsonObject {
                val asked = params["protocolVersion"]?.jsonPrimitive?.contentOrNull
                put("protocolVersion", if (asked in VERSIONS) asked else VERSIONS.first())
                putJsonObject("capabilities") { putJsonObject("tools") { put("listChanged", false) } }
                putJsonObject("serverInfo") { put("name", "ocder"); put("version", version) }
                put("instructions", INSTRUCTIONS)
            })
            "ping" -> result(id, JsonObject(emptyMap()))
            "tools/list" -> result(id, buildJsonObject {
                put("tools", buildJsonArray {
                    visibleTools(caller).forEach { t ->
                        add(buildJsonObject { put("name", t.name); put("description", t.description); put("inputSchema", t.inputSchema) })
                    }
                })
            })
            "tools/call" -> {
                val name = params["name"]?.jsonPrimitive?.contentOrNull
                val tool = visibleTools(caller).firstOrNull { it.name == name } ?: return error(id, -32602, "bilinmeyen araç: ${name ?: "-"}")
                val args = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                val (text, isError) = try {
                    tool.handler(args, caller) to false
                } catch (e: McpToolError) { (e.message ?: "hata") to true
                } catch (e: IllegalArgumentException) { (e.message ?: "geçersiz argüman") to true
                } catch (e: IllegalStateException) { (e.message ?: "durum uygun değil") to true
                } catch (e: NoSuchElementException) { (e.message ?: "bulunamadı") to true
                } catch (e: kotlinx.coroutines.CancellationException) { throw e
                } catch (e: Exception) { Log.error("mcp aracı $name", e); "iç hata" to true }
                result(id, buildJsonObject {
                    put("content", buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", if (tool.raw && !isError) text else mask(text).take(MAX_TEXT)) }) })
                    put("isError", isError)
                })
            }
            else -> error(id, -32601, "bilinmeyen yöntem: $method")
        }
    }

    private fun result(id: JsonElement, r: JsonObject) = buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("result", r) }

    private fun error(id: JsonElement, code: Int, msg: String) = buildJsonObject {
        put("jsonrpc", "2.0"); put("id", id); putJsonObject("error") { put("code", code); put("message", msg) }
    }

    companion object {
        /** İlki tercih edilen sürümdür. */
        val VERSIONS = listOf("2025-06-18", "2025-11-25", "2025-03-26", "2024-11-05")
        const val MAX_TEXT = 24_000
        const val SERVER_NAME = "ocder"

        val INSTRUCTIONS = """
            Ocder görev panosunun baş yöneticisisin. Rutin dağıtım, takip, yeniden deneme ve birleştirme Ocder'ın kodunda;
            sen yalnızca hedefi görevlere bölersin, takılan/soru soran görevleri çözersin ve zor işleri yönlendirirsin.
            Önce get_summary ile durumu oku; ham log isteme. Görevler OCDER-STATUS satırıyla biter.
        """.trimIndent()

        fun localOrigin(origin: String): Boolean {
            val host = runCatching { java.net.URI(origin).host }.getOrNull() ?: return false
            return host == "127.0.0.1" || host == "localhost" || host == "[::1]" || host == "::1"
        }

        fun schema(vararg props: Pair<String, JsonObject>, required: List<String> = emptyList()): JsonObject = buildJsonObject {
            put("type", "object")
            put("properties", JsonObject(props.toMap()))
            if (required.isNotEmpty()) put("required", JsonArray(required.map { JsonPrimitive(it) }))
            put("additionalProperties", false)
        }

        fun str(desc: String) = buildJsonObject { put("type", "string"); put("description", desc) }
        fun strList(desc: String) = buildJsonObject { put("type", "array"); put("description", desc); putJsonObject("items") { put("type", "string") } }
    }
}

fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
fun JsonObject.need(k: String): String = str(k) ?: throw McpToolError("'$k' gerekli")
fun JsonObject.strList(k: String): List<String> = (this[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
fun JsonElement.obj(): JsonObject = jsonObject
