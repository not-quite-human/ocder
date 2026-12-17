package dev.ocder.daemon.provider

import dev.ocder.shared.OcderJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AdaptersTest {
    private val seen = mutableListOf<HttpRequestData>()

    private fun http(status: HttpStatusCode = HttpStatusCode.OK, extra: Map<String, String> = emptyMap(), body: () -> String) = HttpClient(MockEngine { req ->
        seen += req
        respond(body(), status, headersOf(*(mapOf(HttpHeaders.ContentType to "application/json") + extra).map { it.key to listOf(it.value) }.toTypedArray()))
    }) { install(HttpTimeout) }

    private fun sent(i: Int = seen.size - 1): JsonObject = OcderJson.parseToJsonElement((seen[i].body as TextContent).text).jsonObject

    private val tool = ToolSpec("read_file", "oku", buildJsonObject { put("type", "object") })
    private val call = ToolCall("c1", "read_file", buildJsonObject { put("path", "a.txt") })
    private fun convo(raw: kotlinx.serialization.json.JsonElement? = null) = listOf(
        Msg.User("merhaba"),
        Msg.Assistant("", listOf(call), raw),
        Msg.ToolResults(listOf(ToolResult("c1", "read_file", "içerik"))),
    )

    @Test fun anthropicRequestCachesSystemAndParsesToolUse() = runTest {
        val c = AnthropicClient(http(extra = mapOf("anthropic-ratelimit-requests-remaining" to "7")) {
            """{"content":[{"type":"thinking","thinking":"","signature":"s"},{"type":"text","text":"bakıyorum"},{"type":"tool_use","id":"t9","name":"read_file","input":{"path":"b"}}],
               "stop_reason":"tool_use","usage":{"input_tokens":10,"cache_read_input_tokens":90,"output_tokens":5}}"""
        })
        val r = c.complete(LlmRequest("claude-opus-5-5", "SABİT", convo(), listOf(tool)), "test-anahtar")
        val req = seen.single()
        assertEquals("https://api.anthropic.com/v1/messages", req.url.toString())
        assertEquals("test-anahtar", req.headers["x-api-key"])
        assertEquals(AnthropicClient.API_VERSION, req.headers["anthropic-version"])
        val b = sent()
        assertEquals("ephemeral", b["system"]!!.jsonArray[0].jsonObject["cache_control"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("read_file", b["tools"]!!.jsonArray[0].jsonObject["name"]!!.jsonPrimitive.content)
        val msgs = b["messages"]!!.jsonArray
        assertEquals("tool_use", msgs[1].jsonObject["content"]!!.jsonArray[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("tool_result", msgs[2].jsonObject["content"]!!.jsonArray[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("bakıyorum", r.message.text)
        assertEquals(listOf("t9"), r.message.calls.map { it.id })
        assertEquals(100, r.usage.inputTokens); assertEquals(90, r.usage.cachedInputTokens)
        assertEquals(7.0, r.rate.remainingRequests)
        // Ham içerik (düşünme bloğu dahil) geri gönderilir.
        c.complete(LlmRequest("claude-opus-5-5", "SABİT", listOf(Msg.User("x"), r.message, Msg.ToolResults(listOf(ToolResult("t9", "read_file", "y"))))), "k")
        assertEquals("thinking", sent()["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonArray[0].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun openAiRequestAndToolCalls() = runTest {
        val c = OpenAiClient(http(extra = mapOf("x-ratelimit-remaining-tokens" to "500")) {
            """{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"x1","type":"function","function":{"name":"read_file","arguments":"{\"path\":\"z\"}"}}]},"finish_reason":"tool_calls"}],
               "usage":{"prompt_tokens":20,"completion_tokens":3,"prompt_tokens_details":{"cached_tokens":8}}}"""
        })
        val r = c.complete(LlmRequest("gpt-5", "SABİT", convo(), listOf(tool)), "test-anahtar")
        assertEquals("Bearer test-anahtar", seen.single().headers["Authorization"])
        val msgs = sent()["messages"]!!.jsonArray
        assertEquals(listOf("system", "user", "assistant", "tool"), msgs.map { it.jsonObject["role"]!!.jsonPrimitive.content })
        assertEquals("c1", msgs[3].jsonObject["tool_call_id"]!!.jsonPrimitive.content)
        assertEquals("z", r.message.calls.single().args["path"]!!.jsonPrimitive.content)
        assertEquals(8, r.usage.cachedInputTokens)
        assertEquals(500.0, r.rate.remainingTokens)
    }

    @Test fun geminiKeepsThoughtSignatureAndParsesCalls() = runTest {
        val c = GeminiClient(http {
            """{"candidates":[{"content":{"role":"model","parts":[{"functionCall":{"name":"read_file","args":{"path":"q"}},"thoughtSignature":"SIG"}]},"finishReason":"STOP"}],
               "usageMetadata":{"promptTokenCount":11,"candidatesTokenCount":2,"thoughtsTokenCount":4}}"""
        })
        val r = c.complete(LlmRequest("gemini-3-pro", "SABİT", listOf(Msg.User("x")), listOf(tool)), "test-anahtar")
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-3-pro:generateContent", seen.single().url.toString())
        assertEquals("test-anahtar", seen.single().headers["x-goog-api-key"])
        assertEquals("SABİT", sent()["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("q", r.message.calls.single().args["path"]!!.jsonPrimitive.content)
        assertEquals(6, r.usage.outputTokens)
        c.complete(LlmRequest("gemini-3-pro", "SABİT", listOf(Msg.User("x"), r.message, Msg.ToolResults(listOf(ToolResult(r.message.calls[0].id, "read_file", "y"))))), "k")
        val contents = sent()["contents"]!!.jsonArray
        assertEquals("SIG", contents[1].jsonObject["parts"]!!.jsonArray[0].jsonObject["thoughtSignature"]!!.jsonPrimitive.content)
        assertEquals("read_file", contents[2].jsonObject["parts"]!!.jsonArray[0].jsonObject["functionResponse"]!!.jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test fun rateLimitErrorsCarryRetryAfter() = runTest {
        val a = AnthropicClient(http(HttpStatusCode.TooManyRequests, mapOf("retry-after" to "12")) { """{"type":"error","error":{"type":"rate_limit_error","message":"yavaş"}}""" })
        val e1 = assertFailsWith<ProviderException> { a.complete(LlmRequest("claude-opus-5-5", "", listOf(Msg.User("x"))), "k") }
        assertTrue(e1.rateLimited); assertEquals(12_000, e1.retryAfterMs)
        val g = GeminiClient(http(HttpStatusCode.TooManyRequests) {
            """{"error":{"code":429,"status":"RESOURCE_EXHAUSTED","message":"kota","details":[{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"30s"}]}}"""
        })
        val e2 = assertFailsWith<ProviderException> { g.complete(LlmRequest("gemini-3-pro", "", listOf(Msg.User("x"))), "k") }
        assertTrue(e2.rateLimited); assertEquals(30_000, e2.retryAfterMs)
        val o = OpenAiClient(http(HttpStatusCode.Unauthorized) { """{"error":{"message":"bad key","code":"invalid_api_key"}}""" })
        val e3 = assertFailsWith<ProviderException> { o.complete(LlmRequest("gpt-5", "", listOf(Msg.User("x"))), "k") }
        assertTrue(e3.authError && !e3.rateLimited)
    }

    @Test fun rejectsModelPathInjection() = runTest {
        val g = GeminiClient(http { "{}" })
        assertFailsWith<IllegalArgumentException> { g.complete(LlmRequest("../x?y", "", listOf(Msg.User("x"))), "k") }
        assertTrue(seen.isEmpty())
    }

    @Test fun geminiListsOnlyGenerateContentModelsAcrossPages() = runTest {
        var n = 0
        val c = GeminiClient(http {
            n++
            if (n == 1) """{"models":[{"name":"models/gemini-x-pro","supportedGenerationMethods":["generateContent","countTokens"]},
                {"name":"models/text-embedding-9","supportedGenerationMethods":["embedContent"]}],"nextPageToken":"p2"}"""
            else """{"models":[{"name":"models/gemini-x-flash","supportedGenerationMethods":["generateContent"]}]}"""
        })
        assertEquals(listOf("gemini-x-flash", "gemini-x-pro"), c.listModels("anahtar"))
        assertEquals("anahtar", seen[0].headers["x-goog-api-key"])
        assertEquals("p2", seen[1].url.parameters["pageToken"])
        assertTrue(seen[0].url.encodedPath.endsWith("/v1beta/models"))
    }

    @Test fun geminiListModelsReportsBadKey() = runTest {
        val c = GeminiClient(http(HttpStatusCode.BadRequest) { """{"error":{"code":400,"message":"API key not valid","status":"INVALID_ARGUMENT"}}""" })
        val e = assertFailsWith<ProviderException> { c.listModels("yanlış") }
        assertTrue(e.message!!.contains("API key not valid"))
    }

    @Test fun openAiListsOnlyChatModels() = runTest {
        val c = OpenAiClient(http { """{"data":[{"id":"gpt-x"},{"id":"text-embedding-3"},{"id":"gpt-x-realtime"},{"id":"o9-mini"},{"id":"dall-e-9"}]}""" })
        assertEquals(listOf("gpt-x", "o9-mini"), c.listModels("k"))
        assertEquals("Bearer k", seen.last().headers["Authorization"])
    }

    @Test fun anthropicListsModelsWithVersionHeader() = runTest {
        val c = AnthropicClient(http { """{"data":[{"id":"claude-a"},{"id":"claude-b"}],"has_more":false}""" })
        assertEquals(listOf("claude-a", "claude-b"), c.listModels("k"))
        assertEquals("k", seen.last().headers["x-api-key"])
        assertEquals(AnthropicClient.API_VERSION, seen.last().headers["anthropic-version"])
    }
}
