package dev.ocder.daemon.provider

import dev.ocder.shared.OcderJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private val MODEL_RX = Regex("^[A-Za-z0-9._:-]{1,100}$")

internal fun requireModel(model: String): String {
    require(MODEL_RX.matches(model)) { "geçersiz model adı" }
    return model
}

private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
private fun JsonElement?.long(): Long = (this as? JsonPrimitive)?.longOrNull ?: 0

/** Ortak HTTP çağrısı: JSON gönderir, başarısızlıkta [ProviderException] atar. */
internal suspend fun postJson(
    http: HttpClient,
    url: String,
    headers: Map<String, String>,
    body: JsonObject,
    timeoutMs: Long,
    retryAfterFromBody: (JsonObject) -> Long? = { null },
): Pair<HttpResponse, JsonObject> {
    val r = try {
        http.post(url) {
            timeout { requestTimeoutMillis = timeoutMs; socketTimeoutMillis = timeoutMs }
            headers.forEach { (k, v) -> header(k, v) }
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw ProviderException(0, "bağlantı hatası: ${e.message?.take(200)}")
    }
    val text = r.bodyAsText()
    val json = runCatching { OcderJson.parseToJsonElement(text).jsonObject }.getOrNull()
    if (!r.status.isSuccess()) {
        val msg = json?.get("error")?.let { e -> e.obj()?.get("message").str() ?: e.str() } ?: text.take(300)
        val retry = Backoff.retryAfterMillis(r.headers["retry-after"]) ?: json?.let(retryAfterFromBody)
        val code = json?.get("error").obj()?.let { it["code"].str() ?: it["type"].str() ?: it["status"].str() }
        val quota = code in setOf("insufficient_quota", "RESOURCE_EXHAUSTED", "rate_limit_error")
        throw ProviderException(r.status.value, "${r.status.value}: ${msg.take(500)}", retry, rateLimited = r.status.value == 429 || quota || r.status.value == 529)
    }
    return r to (json ?: throw ProviderException(r.status.value, "yanıt JSON değil"))
}

/** Ortak GET: JSON döner, başarısızlıkta [ProviderException] atar (model listesi için). */
internal suspend fun getJson(http: HttpClient, url: String, headers: Map<String, String>, params: List<Pair<String, String>> = emptyList()): JsonObject {
    val r = try {
        http.get(url) {
            timeout { requestTimeoutMillis = 30_000 }
            headers.forEach { (k, v) -> header(k, v) }
            params.forEach { (k, v) -> parameter(k, v) }
        }
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        throw ProviderException(0, "bağlantı hatası: ${e.message?.take(200)}")
    }
    val text = r.bodyAsText()
    val json = runCatching { OcderJson.parseToJsonElement(text).jsonObject }.getOrNull()
    if (!r.status.isSuccess()) {
        val msg = json?.get("error")?.let { e -> e.obj()?.get("message").str() ?: e.str() } ?: text.take(300)
        throw ProviderException(r.status.value, "${r.status.value}: ${msg.take(300)}")
    }
    return json ?: throw ProviderException(r.status.value, "yanıt JSON değil")
}

private val OPENAI_CHAT_RX = Regex("^(gpt-|o\\d|chatgpt-)")
private val OPENAI_SKIP = listOf("audio", "realtime", "transcribe", "tts", "image", "embedding", "search", "moderation")

/** OpenAI ve Anthropic `GET /v1/models` yanıtındaki `data[].id`. */
private fun modelIds(json: JsonObject): List<String> = json["data"].arr().orEmpty().mapNotNull { it.obj()?.get("id").str() }

private fun HttpResponse.double(name: String): Double? = headers[name]?.trim()?.toDoubleOrNull()

// ============================================================================ Gemini

/** 2.2 Gemini API (`generateContent`, `x-goog-api-key`). */
class GeminiClient(private val http: HttpClient, private val baseUrl: String = "https://generativelanguage.googleapis.com", private val timeoutMs: Long = 10 * 60_000L) : LlmClient {
    /**
     * Anahtarın erişebildiği ve `generateContent` destekleyen modeller (`GET /v1beta/models`), "models/" öneki olmadan.
     * Anahtarı denemek için de kullanılır: geçersiz anahtarda [ProviderException] atar.
     */
    override suspend fun listModels(apiKey: String): List<String> {
        val out = mutableListOf<String>()
        var page: String? = null
        repeat(10) {
            val json = getJson(http, "$baseUrl/v1beta/models", mapOf("x-goog-api-key" to apiKey), listOfNotNull("pageSize" to "1000", page?.let { "pageToken" to it }))
            json["models"].arr().orEmpty().mapNotNull { it.obj() }.forEach { m ->
                val methods = m["supportedGenerationMethods"].arr().orEmpty().mapNotNull { it.str() }
                val name = m["name"].str()?.removePrefix("models/")
                if (name != null && "generateContent" in methods) out += name
            }
            page = json["nextPageToken"].str()?.takeIf { it.isNotBlank() } ?: return out.distinct().sorted()
        }
        return out.distinct().sorted()
    }

    override suspend fun complete(req: LlmRequest, apiKey: String): LlmResponse {
        val body = buildJsonObject {
            if (req.system.isNotBlank()) putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", req.system) } } }
            putJsonArray("contents") { req.messages.forEach { add(content(it)) } }
            if (req.tools.isNotEmpty()) putJsonArray("tools") {
                addJsonObject {
                    putJsonArray("functionDeclarations") {
                        req.tools.forEach { t -> addJsonObject { put("name", t.name); put("description", t.description); put("parameters", t.parameters) } }
                    }
                }
            }
            putJsonObject("generationConfig") { put("maxOutputTokens", req.maxTokens) }
        }
        val (r, json) = postJson(
            http, "$baseUrl/v1beta/models/${requireModel(req.model)}:generateContent", mapOf("x-goog-api-key" to apiKey), body, timeoutMs,
            retryAfterFromBody = ::retryDelay,
        )
        val cand = json["candidates"].arr()?.firstOrNull().obj()
        val content = cand?.get("content").obj() ?: buildJsonObject { put("role", "model"); putJsonArray("parts") {} }
        val parts = content["parts"].arr().orEmpty().mapNotNull { it.obj() }
        val text = parts.filter { it["thought"].str() != "true" }.mapNotNull { it["text"].str() }.joinToString("")
        val calls = parts.mapIndexedNotNull { i, p ->
            p["functionCall"].obj()?.let { fc -> ToolCall(fc["id"].str() ?: "call_$i", fc["name"].str() ?: "", fc["args"].obj() ?: JsonObject(emptyMap())) }
        }
        val u = json["usageMetadata"].obj()
        val usage = Usage(u?.get("promptTokenCount").long(), u?.get("candidatesTokenCount").long() + u?.get("thoughtsTokenCount").long(), u?.get("cachedContentTokenCount").long())
        val finish = cand?.get("finishReason").str() ?: json["promptFeedback"].obj()?.get("blockReason").str()
        return LlmResponse(Msg.Assistant(text, calls, content), usage, finish)
    }

    private fun content(m: Msg): JsonObject = when (m) {
        is Msg.User -> buildJsonObject { put("role", "user"); putJsonArray("parts") { addJsonObject { put("text", m.text) } } }
        is Msg.Assistant -> (m.raw as? JsonObject)?.takeIf { it["parts"] != null } ?: buildJsonObject {
            put("role", "model")
            putJsonArray("parts") {
                if (m.text.isNotEmpty()) addJsonObject { put("text", m.text) }
                m.calls.forEach { c -> addJsonObject { putJsonObject("functionCall") { put("name", c.name); put("args", c.args) } } }
            }
        }
        is Msg.ToolResults -> buildJsonObject {
            put("role", "user")
            putJsonArray("parts") {
                m.results.forEach { r ->
                    addJsonObject {
                        putJsonObject("functionResponse") {
                            if (!r.callId.startsWith("call_")) put("id", r.callId)
                            put("name", r.name)
                            putJsonObject("response") { put(if (r.isError) "error" else "result", r.content) }
                        }
                    }
                }
            }
        }
    }

    /** 429 gövdesindeki `RetryInfo.retryDelay` ("30s"). */
    private fun retryDelay(json: JsonObject): Long? =
        json["error"].obj()?.get("details").arr()?.mapNotNull { it.obj() }
            ?.firstNotNullOfOrNull { it["retryDelay"].str() }
            ?.removeSuffix("s")?.toDoubleOrNull()?.let { (it * 1000).toLong() }
}

// ============================================================================ OpenAI

/** 2.3 OpenAI API (Chat Completions, Bearer). ChatGPT aboneliği API vermez; ayrı faturalanan API anahtarı gerekir. */
class OpenAiClient(private val http: HttpClient, private val baseUrl: String = "https://api.openai.com", private val timeoutMs: Long = 10 * 60_000L) : LlmClient {
    /** Sohbete uygun olanlar (gpt-, o-serisi, chatgpt-); gömme, ses ve görüntü modelleri ayıklanır. */
    override suspend fun listModels(apiKey: String): List<String> =
        modelIds(getJson(http, "$baseUrl/v1/models", mapOf("Authorization" to "Bearer $apiKey")))
            .filter { id -> OPENAI_CHAT_RX.containsMatchIn(id) && OPENAI_SKIP.none { id.contains(it) } }.distinct().sorted()

    override suspend fun complete(req: LlmRequest, apiKey: String): LlmResponse {
        val body = buildJsonObject {
            put("model", requireModel(req.model))
            put("max_completion_tokens", req.maxTokens)
            putJsonArray("messages") {
                if (req.system.isNotBlank()) addJsonObject { put("role", "system"); put("content", req.system) }
                req.messages.forEach { m ->
                    when (m) {
                        is Msg.User -> addJsonObject { put("role", "user"); put("content", m.text) }
                        is Msg.Assistant -> addJsonObject {
                            put("role", "assistant")
                            put("content", m.text)
                            if (m.calls.isNotEmpty()) putJsonArray("tool_calls") {
                                m.calls.forEach { c ->
                                    addJsonObject {
                                        put("id", c.id); put("type", "function")
                                        putJsonObject("function") { put("name", c.name); put("arguments", c.args.toString()) }
                                    }
                                }
                            }
                        }
                        is Msg.ToolResults -> m.results.forEach { r -> addJsonObject { put("role", "tool"); put("tool_call_id", r.callId); put("content", if (r.isError) "HATA: ${r.content}" else r.content) } }
                    }
                }
            }
            if (req.tools.isNotEmpty()) putJsonArray("tools") {
                req.tools.forEach { t ->
                    addJsonObject { put("type", "function"); putJsonObject("function") { put("name", t.name); put("description", t.description); put("parameters", t.parameters) } }
                }
            }
        }
        val (r, json) = postJson(http, "$baseUrl/v1/chat/completions", mapOf("Authorization" to "Bearer $apiKey"), body, timeoutMs)
        val choice = json["choices"].arr()?.firstOrNull().obj()
        val msg = choice?.get("message").obj()
        val calls = msg?.get("tool_calls").arr().orEmpty().mapNotNull { it.obj() }.mapNotNull { c ->
            val f = c["function"].obj() ?: return@mapNotNull null
            val args = runCatching { OcderJson.parseToJsonElement(f["arguments"].str() ?: "{}").jsonObject }.getOrElse { JsonObject(emptyMap()) }
            ToolCall(c["id"].str() ?: return@mapNotNull null, f["name"].str() ?: "", args)
        }
        val text = msg?.get("content").str() ?: msg?.get("refusal").str() ?: ""
        val u = json["usage"].obj()
        val usage = Usage(u?.get("prompt_tokens").long(), u?.get("completion_tokens").long(), u?.get("prompt_tokens_details").obj()?.get("cached_tokens").long())
        val rate = RateInfo(r.double("x-ratelimit-remaining-requests"), r.double("x-ratelimit-remaining-tokens"))
        return LlmResponse(Msg.Assistant(text, calls), usage, choice?.get("finish_reason").str(), rate)
    }
}

// ============================================================================ Anthropic

/**
 * 2.4 Claude API (Messages, `x-api-key`). Sabit talimatlar `system` başında ve `cache_control` ile işaretli:
 * araç tanımları + sistem talimatı her turda önbellekten okunur.
 */
class AnthropicClient(private val http: HttpClient, private val baseUrl: String = "https://api.anthropic.com", private val timeoutMs: Long = 10 * 60_000L) : LlmClient {
    override suspend fun listModels(apiKey: String): List<String> =
        modelIds(getJson(http, "$baseUrl/v1/models", mapOf("x-api-key" to apiKey, "anthropic-version" to API_VERSION), listOf("limit" to "1000"))).distinct()

    override suspend fun complete(req: LlmRequest, apiKey: String): LlmResponse {
        val body = buildJsonObject {
            put("model", requireModel(req.model))
            put("max_tokens", req.maxTokens)
            if (req.system.isNotBlank()) putJsonArray("system") {
                addJsonObject { put("type", "text"); put("text", req.system); putJsonObject("cache_control") { put("type", "ephemeral") } }
            }
            if (req.tools.isNotEmpty()) putJsonArray("tools") {
                req.tools.forEach { t -> addJsonObject { put("name", t.name); put("description", t.description); put("input_schema", t.parameters) } }
            }
            putJsonArray("messages") {
                req.messages.forEach { m ->
                    when (m) {
                        is Msg.User -> addJsonObject { put("role", "user"); put("content", m.text) }
                        is Msg.Assistant -> addJsonObject {
                            put("role", "assistant")
                            // Düşünme blokları dahil içerik olduğu gibi geri gider.
                            val raw = m.raw as? JsonArray
                            if (raw != null) put("content", raw) else putJsonArray("content") {
                                if (m.text.isNotEmpty()) addJsonObject { put("type", "text"); put("text", m.text) }
                                m.calls.forEach { c -> addJsonObject { put("type", "tool_use"); put("id", c.id); put("name", c.name); put("input", c.args) } }
                            }
                        }
                        is Msg.ToolResults -> addJsonObject {
                            put("role", "user")
                            putJsonArray("content") {
                                m.results.forEach { r ->
                                    addJsonObject { put("type", "tool_result"); put("tool_use_id", r.callId); put("content", r.content); if (r.isError) put("is_error", true) }
                                }
                            }
                        }
                    }
                }
            }
        }
        val headers = mapOf("x-api-key" to apiKey, "anthropic-version" to API_VERSION)
        val (r, json) = postJson(http, "$baseUrl/v1/messages", headers, body, timeoutMs)
        val content = json["content"].arr() ?: JsonArray(emptyList())
        val blocks = content.mapNotNull { it.obj() }
        val text = blocks.filter { it["type"].str() == "text" }.mapNotNull { it["text"].str() }.joinToString("")
        val calls = blocks.filter { it["type"].str() == "tool_use" }.map { b ->
            ToolCall(b["id"].str() ?: "", b["name"].str() ?: "", b["input"].obj() ?: JsonObject(emptyMap()))
        }
        val u = json["usage"].obj()
        val cacheRead = u?.get("cache_read_input_tokens").long()
        val usage = Usage(u?.get("input_tokens").long() + cacheRead + u?.get("cache_creation_input_tokens").long(), u?.get("output_tokens").long(), cacheRead)
        val rate = RateInfo(r.double("anthropic-ratelimit-requests-remaining"), r.double("anthropic-ratelimit-tokens-remaining") ?: r.double("anthropic-ratelimit-input-tokens-remaining"))
        return LlmResponse(Msg.Assistant(text, calls, content), usage, json["stop_reason"].str(), rate)
    }

    companion object { const val API_VERSION = "2026-10-21" }
}
