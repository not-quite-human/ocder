package dev.ocder.daemon.opencode

import dev.ocder.daemon.Log
import dev.ocder.shared.OcderJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.Base64

class OpenCodeException(msg: String) : Exception(msg)

data class PromptResult(
    val text: String,
    val error: String? = null,
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val cost: Double = 0.0,
)

/**
 * Bir `opencode serve` sürecinin HTTP istemcisi (OpenCode 1.19.x ile doğrulandı).
 * Her istek HTTP Basic (kullanıcı `opencode`, hesap başına rastgele parola) taşır.
 */
class OpenCodeClient(val baseUrl: String, password: String, private val http: HttpClient) {
    private val auth = "Basic " + Base64.getEncoder().encodeToString("opencode:$password".toByteArray())

    private suspend fun check(r: HttpResponse): String {
        val body = r.bodyAsText()
        if (!r.status.isSuccess()) throw OpenCodeException("OpenCode ${r.status.value}: ${body.take(300)}")
        return body
    }

    /** Sağlıklıysa OpenCode sürümünü döner. */
    suspend fun health(): String? = runCatching {
        val r = http.get("$baseUrl/global/health") { header("Authorization", auth); timeout { requestTimeoutMillis = 5_000 } }
        if (!r.status.isSuccess()) return null
        OcderJson.parseToJsonElement(r.bodyAsText()).jsonObject["version"]?.jsonPrimitive?.contentOrNull ?: "?"
    }.getOrNull()

    suspend fun createSession(directory: String, title: String): String {
        val r = http.post("$baseUrl/session") {
            header("Authorization", auth); parameter("directory", directory)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("title", title) }.toString())
        }
        return OcderJson.parseToJsonElement(check(r)).jsonObject["id"]!!.jsonPrimitive.content
    }

    /** Mesajı gönderir ve asistan yanıtı tamamlanınca döner. */
    suspend fun prompt(sessionId: String, directory: String, text: String, model: String?, timeoutMs: Long): PromptResult {
        val body = buildJsonObject {
            model?.takeIf { it.contains('/') }?.let { m ->
                putJsonObject("model") { put("providerID", m.substringBefore('/')); put("modelID", m.substringAfter('/')) }
            }
            put("parts", buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", text) }) })
        }
        val r = http.post("$baseUrl/session/$sessionId/message") {
            header("Authorization", auth); parameter("directory", directory)
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            timeout { requestTimeoutMillis = timeoutMs; socketTimeoutMillis = timeoutMs }
        }
        return parsePrompt(check(r))
    }

    suspend fun abort(sessionId: String, directory: String) {
        runCatching { http.post("$baseUrl/session/$sessionId/abort") { header("Authorization", auth); parameter("directory", directory) } }
    }

    suspend fun replyPermission(requestId: String, reply: String, directory: String?) {
        require(reply in setOf("once", "always", "reject"))
        val r = http.post("$baseUrl/permission/$requestId/reply") {
            header("Authorization", auth); directory?.let { parameter("directory", it) }
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("reply", reply) }.toString())
        }
        check(r)
    }

    /** `/global/event` SSE akışı; koparsa yeniden bağlanır. Her öğe `{directory, payload:{type, properties}}`. */
    fun globalEvents(): Flow<JsonObject> = flow {
        var backoff = 1_000L
        while (true) {
            try {
                http.prepareGet("$baseUrl/global/event") {
                    header("Authorization", auth); header("Accept", "text/event-stream")
                    timeout { requestTimeoutMillis = Long.MAX_VALUE; socketTimeoutMillis = Long.MAX_VALUE }
                }.execute { resp ->
                    if (!resp.status.isSuccess()) throw OpenCodeException("olay akışı ${resp.status.value}")
                    backoff = 1_000L
                    val ch = resp.bodyAsChannel()
                    val data = StringBuilder()
                    while (true) {
                        val line = ch.readUTF8Line() ?: break
                        if (line.startsWith("data:")) data.append(line.removePrefix("data:").trim())
                        else if (line.isEmpty() && data.isNotEmpty()) {
                            runCatching { OcderJson.parseToJsonElement(data.toString()).jsonObject }.getOrNull()?.let { emit(it) }
                            data.clear()
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.warn("OpenCode olay akışı koptu ($baseUrl): ${e.message}")
            }
            delay(backoff); backoff = (backoff * 2).coerceAtMost(30_000)
        }
    }

    companion object {
        fun parsePrompt(json: String): PromptResult {
            val o = OcderJson.parseToJsonElement(json).jsonObject
            val info = o["info"]?.jsonObject
            val parts = o["parts"] as? JsonArray ?: JsonArray(emptyList())
            val text = parts.mapNotNull { p ->
                val po = p.jsonObject
                if (po["type"]?.jsonPrimitive?.contentOrNull == "text" && po["synthetic"]?.jsonPrimitive?.contentOrNull != "true")
                    po["text"]?.jsonPrimitive?.contentOrNull else null
            }.joinToString("\n").trim()
            val err = info?.get("error")?.jsonObject?.let { e ->
                val name = e["name"]?.jsonPrimitive?.contentOrNull ?: "Hata"
                val msg = e["data"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                listOfNotNull(name, msg).joinToString(": ")
            }
            val tokens = info?.get("tokens")?.jsonObject
            return PromptResult(
                text = text,
                error = err,
                inputTokens = tokens?.get("input")?.jsonPrimitive?.long ?: 0,
                outputTokens = tokens?.get("output")?.jsonPrimitive?.long ?: 0,
                cost = info?.get("cost")?.jsonPrimitive?.double ?: 0.0,
            )
        }
    }
}
