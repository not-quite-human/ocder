package dev.ocder.daemon.provider

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.newId
import dev.ocder.shared.AgentKind
import dev.ocder.shared.ApiKeyDto
import dev.ocder.shared.ApiKeyPatch
import dev.ocder.shared.NewApiKey
import java.util.concurrent.ConcurrentHashMap

/** Anahtar seçimi sonucu: kullanılabilir anahtar ya da en erken ne zaman denenebileceği. */
sealed interface KeyPick {
    data class Got(val id: String, val value: String) : KeyPick
    /** Hiçbiri şu an kullanılamıyor; en erken [waitMs] sonra. */
    data class Wait(val waitMs: Long) : KeyPick
    /** Bağlı geçerli anahtar yok. */
    data object None : KeyPick
}

/**
 * 2.5 + 2.9 Sağlayıcı anahtarları: üst veri `api_keys` tablosunda, değer [SecretStore]'da şifreli.
 * Her anahtarın kendi hız sınırı sayacı ve (429 / yetki hatası sonrası) soğuma süresi vardır.
 */
class KeyRing(
    db: Db,
    private val secrets: SecretStore,
    private val events: EventBus,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val nowNanos: () -> Long = System::nanoTime,
    /** 2.12: günlük bütçesi dolan anahtar kullanılmaz. */
    private val usable: (String) -> Boolean = { true },
) {
    val keys = db.table("api_keys", ApiKeyDto.serializer()) { it.id }
    private val limiters = ConcurrentHashMap<String, KeyLimiter>()
    private val coolUntil = ConcurrentHashMap<String, Long>()

    fun list(): List<ApiKeyDto> = keys.all()
    fun get(id: String): ApiKeyDto? = keys.get(id)

    fun add(req: NewApiKey): ApiKeyDto {
        require(req.provider in API_KINDS) { "bu sağlayıcı API anahtarı kullanmaz" }
        val label = req.label.trim()
        require(label.isNotEmpty() && label.length <= 40) { "ad 1-40 karakter olmalı" }
        val value = req.value.trim()
        require(value.length in 8..500 && value.none { it.isWhitespace() || it.isISOControl() }) { "anahtar biçimi geçersiz" }
        checkLimits(req.requestsPerMin, req.tokensPerMin)
        checkBudget(req.dailyTokenLimit, req.dailyCostLimit)
        val id = newId()
        secrets.put(secretName(id), value)
        val k = keys.put(ApiKeyDto(id, req.provider, label, hint(value), req.requestsPerMin, req.tokensPerMin, nowMillis(), req.dailyTokenLimit, req.dailyCostLimit))
        events.emit("key.added", "id" to id, "provider" to req.provider.name, "label" to label)
        return k
    }

    fun update(id: String, p: ApiKeyPatch): ApiKeyDto {
        p.label?.let { require(it.trim().length in 1..40) { "ad 1-40 karakter olmalı" } }
        val k = keys.update(id) { k ->
            val n = k.copy(
                label = p.label?.trim() ?: k.label, requestsPerMin = p.requestsPerMin ?: k.requestsPerMin, tokensPerMin = p.tokensPerMin ?: k.tokensPerMin,
                dailyTokenLimit = p.dailyTokenLimit ?: k.dailyTokenLimit, dailyCostLimit = p.dailyCostLimit ?: k.dailyCostLimit,
            )
            checkLimits(n.requestsPerMin, n.tokensPerMin)
            checkBudget(n.dailyTokenLimit, n.dailyCostLimit)
            n
        } ?: throw NoSuchElementException("anahtar yok")
        limiters.remove(id)
        return k
    }

    fun delete(id: String) {
        if (!keys.delete(id)) throw NoSuchElementException("anahtar yok")
        secrets.delete(secretName(id))
        limiters.remove(id); coolUntil.remove(id)
        events.emit("key.deleted", "id" to id)
    }

    /** Anahtarın değeri (yalnızca daemon içinde: sağlayıcıya ya da OpenCode ayarına gider, panele dönmez). */
    fun value(id: String): String? = secrets.get(secretName(id))

    /**
     * Ajan oluşturma/güncellemede: anahtarlar var mı ve sağlayıcısı uyuyor mu. OpenCode hesabına isteğe bağlı
     * tek bir Gemini (Google AI Studio) anahtarı bağlanabilir; OpenCode `google/…` modellerini onunla kullanır.
     */
    fun validate(kind: AgentKind, ids: List<String>) {
        if (kind == AgentKind.OPENCODE) {
            require(ids.size <= 1) { "OpenCode hesabına en çok bir Gemini anahtarı bağlanabilir" }
            ids.forEach { id -> require(keys.get(id)?.provider == AgentKind.GEMINI) { "OpenCode hesabına yalnızca Gemini anahtarı bağlanabilir" } }
            return
        }
        if (kind !in API_KINDS) { require(ids.isEmpty()) { "Claude Code hesapları girişlerini kendileri tutar" }; return }
        require(ids.isNotEmpty()) { "en az bir API anahtarı bağlanmalı" }
        require(ids.distinct().size == ids.size) { "aynı anahtar iki kez bağlanamaz" }
        ids.forEach { id ->
            val k = keys.get(id) ?: throw IllegalArgumentException("bilinmeyen anahtar")
            require(k.provider == kind) { "anahtar başka bir sağlayıcıya ait" }
        }
    }

    private fun limiter(k: ApiKeyDto) = limiters.getOrPut(k.id) { KeyLimiter(k.requestsPerMin, k.tokensPerMin, nowNanos) }

    /** [ids] sırasıyla, soğumada olmayan ve sayacı izin veren ilk anahtarı seçer ve sayaçtan düşer. */
    fun acquire(ids: List<String>, estimatedTokens: Int): KeyPick {
        var minWait = Long.MAX_VALUE
        var any = false
        for (id in ids) {
            val k = keys.get(id) ?: continue
            val value = secrets.get(secretName(id)) ?: continue
            any = true
            if (!usable(id)) { minWait = minOf(minWait, BUDGET_WAIT_MS); continue }
            val cool = (coolUntil[id] ?: 0) - nowMillis()
            if (cool > 0) { minWait = minOf(minWait, cool); continue }
            val lim = limiter(k)
            val est = estimatedTokens.coerceAtMost(k.tokensPerMin)
            if (lim.tryAcquire(est)) return KeyPick.Got(id, value)
            minWait = minOf(minWait, lim.waitMillis(est))
        }
        return if (!any) KeyPick.None else KeyPick.Wait(minWait)
    }

    /** Bu anahtarla en erken ne zaman istek atılabilir (ms, 0 = şimdi). Sayaçtan düşmez. */
    fun waitMillis(ids: List<String>, estimatedTokens: Int = 1): Long? {
        var min: Long? = null
        for (id in ids) {
            val k = keys.get(id) ?: continue
            if (!usable(id)) continue
            val cool = ((coolUntil[id] ?: 0) - nowMillis()).coerceAtLeast(0)
            val w = maxOf(cool, limiter(k).waitMillis(estimatedTokens.coerceAtMost(k.tokensPerMin)))
            min = if (min == null) w else minOf(min, w)
        }
        return min
    }

    /** 2.10: 429 alan anahtar [ms] boyunca kullanılmaz. */
    fun coolDown(id: String, ms: Long, reason: String) {
        coolUntil[id] = nowMillis() + ms.coerceIn(1_000, 24 * 3_600_000L)
        events.emit("key.cooldown", "id" to id, "ms" to ms.toString(), "reason" to reason.take(200))
    }

    fun sync(id: String, rate: RateInfo) {
        val lim = limiters[id] ?: return
        rate.remainingRequests?.let { lim.requests.sync(it) }
        rate.remainingTokens?.let { lim.tokens.sync(it) }
    }

    companion object {
        /** Bütçesi dolan anahtar için "en erken" süre: yönlendirme bu ajanı uzun süre atlar. */
        const val BUDGET_WAIT_MS = 3_600_000L
        fun checkBudget(tokens: Long, cost: Double) {
            require(tokens >= 0 && cost >= 0.0 && cost.isFinite()) { "bütçe sınırı negatif olamaz" }
        }
        val API_KINDS = setOf(AgentKind.GEMINI, AgentKind.OPENAI, AgentKind.ANTHROPIC)
        fun secretName(id: String) = "key-$id"
        fun hint(v: String) = if (v.length <= 4) "••••" else "••••" + v.takeLast(4)
        private fun checkLimits(rpm: Int, tpm: Int) {
            require(rpm in 1..100_000) { "istek/dk 1-100000 olmalı" }
            require(tpm in 100..100_000_000) { "token/dk 100-100000000 olmalı" }
        }
    }
}
