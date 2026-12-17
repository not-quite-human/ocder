package dev.ocder.daemon.provider

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * 2.1 Sağlayıcıdan bağımsız sohbet modeli. Her adaptör (Gemini, OpenAI, Anthropic) bunu kendi biçimine çevirir.
 *
 * Asistan mesajları sağlayıcının ham yanıt içeriğini ([Msg.Assistant.raw]) taşır; aynı sağlayıcıya geri
 * gönderilirken olduğu gibi kullanılır. Böylece Gemini'nin `thoughtSignature` alanları ve Claude'un
 * düşünme blokları değişmeden geri gider (bu sağlayıcılar araç döngüsünde bunu ister).
 */
sealed interface Msg {
    data class User(val text: String) : Msg
    data class Assistant(val text: String, val calls: List<ToolCall> = emptyList(), val raw: JsonElement? = null) : Msg
    /** Bir asistan turundaki tüm araç sonuçları tek mesajda gider. */
    data class ToolResults(val results: List<ToolResult>) : Msg
}

data class ToolCall(val id: String, val name: String, val args: JsonObject)
data class ToolResult(val callId: String, val name: String, val content: String, val isError: Boolean = false)

/** Araç tanımı: [parameters] JSON şemasıdır (object). */
data class ToolSpec(val name: String, val description: String, val parameters: JsonObject)

data class LlmRequest(
    val model: String,
    /** Sabit talimatlar: başta durur ki sağlayıcıların prompt önbelleği tutsun (2.4). */
    val system: String,
    val messages: List<Msg>,
    val tools: List<ToolSpec> = emptyList(),
    val maxTokens: Int = 16_000,
)

data class Usage(val inputTokens: Long = 0, val outputTokens: Long = 0, val cachedInputTokens: Long = 0) {
    val total get() = inputTokens + outputTokens
    operator fun plus(o: Usage) = Usage(inputTokens + o.inputTokens, outputTokens + o.outputTokens, cachedInputTokens + o.cachedInputTokens)
}

/** Sağlayıcının yanıt başlıklarından okunan kalan sınırlar (2.9: sayacı eşitlemek için). */
data class RateInfo(val remainingRequests: Double? = null, val remainingTokens: Double? = null)

data class LlmResponse(
    val message: Msg.Assistant,
    val usage: Usage = Usage(),
    /** Sağlayıcının durma nedeni, ham hâliyle (ör. `end_turn`, `tool_use`, `STOP`, `length`). */
    val stopReason: String? = null,
    val rate: RateInfo = RateInfo(),
)

/**
 * Sağlayıcı hatası. [status] HTTP kodu (ağ hatasında 0). [retryAfterMs] `Retry-After` başlığından.
 * 429 ve kota hataları [rateLimited]; 5xx ve ağ hataları [transient].
 */
class ProviderException(
    val status: Int,
    message: String,
    val retryAfterMs: Long? = null,
    val rateLimited: Boolean = status == 429,
) : Exception(message) {
    val transient get() = status == 0 || status >= 500
    /** Anahtar geçersiz/yetkisiz: bu anahtarla tekrar denemenin anlamı yok. */
    val authError get() = status == 401 || status == 403
}

/** Bir sağlayıcının tek çağrılık istemcisi. Anahtar her çağrıda verilir (hangi anahtarın kullanılacağına üst katman karar verir). */
interface LlmClient {
    suspend fun complete(req: LlmRequest, apiKey: String): LlmResponse

    /** Anahtarın erişebildiği sohbet modelleri; anahtarı denemek için de kullanılır (geçersizse [ProviderException]). */
    suspend fun listModels(apiKey: String): List<String> = emptyList()
}
