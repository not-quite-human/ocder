package dev.ocder.daemon.budget

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.shared.AgentDto
import dev.ocder.shared.ApiKeyDto
import dev.ocder.shared.BudgetStatusDto
import dev.ocder.shared.UsageDto
import dev.ocder.shared.UsageScope
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * 2.12 Günlük bütçe: ajan ve anahtar başına token ve maliyet sayacı (telefonun saat diliminde gün).
 * Sınır dolunca o seçenek "müsait değil" olur ([agentOk], [keyOk]); yönlendirme başka seçeneğe geçer,
 * hiçbiri kalmazsa görevler kuyrukta bekler. Dolma anı bir kez bildirilir.
 */
class Budget(
    db: Db,
    private val events: EventBus,
    private val agent: (String) -> AgentDto?,
    private val key: (String) -> ApiKeyDto?,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private val rows = db.table("usage_daily", UsageDto.serializer()) { it.id }
    private val notified = ConcurrentHashMap.newKeySet<String>()

    fun today(): String = LocalDate.now(clock).toString()

    private fun rowId(day: String, scope: UsageScope, ref: String) = "$day-${scope.name.lowercase()}-$ref".take(64)

    fun usage(scope: UsageScope, ref: String, day: String = today()): UsageDto =
        rows.get(rowId(day, scope, ref)) ?: UsageDto(rowId(day, scope, ref), day, scope, ref)

    /** Bir çağrının kullanımını yazar. [cost] verilmezse ajanın fiyatından hesaplanır. */
    fun record(agentId: String, keyId: String?, inputTokens: Long, outputTokens: Long, cost: Double? = null) {
        val a = agent(agentId)
        val c = cost ?: a?.let { (inputTokens * it.inputPricePerM + outputTokens * it.outputPricePerM) / 1_000_000.0 } ?: 0.0
        val day = today()
        synchronized(this) {
            add(day, UsageScope.AGENT, agentId, inputTokens, outputTokens, c)
            keyId?.let { add(day, UsageScope.KEY, it, inputTokens, outputTokens, c) }
        }
        if (a != null && !agentOk(agentId)) exhausted(agentId, "ajan ${a.name}")
        keyId?.let { k -> if (!keyOk(k)) exhausted(k, "anahtar ${key(k)?.label ?: k}") }
    }

    private fun add(day: String, scope: UsageScope, ref: String, i: Long, o: Long, c: Double) {
        val u = usage(scope, ref, day)
        rows.put(u.copy(inputTokens = u.inputTokens + i, outputTokens = u.outputTokens + o, cost = u.cost + c, requests = u.requests + 1))
    }

    private fun within(u: UsageDto, tokenLimit: Long, costLimit: Double) =
        (tokenLimit <= 0 || u.tokens < tokenLimit) && (costLimit <= 0.0 || u.cost < costLimit)

    fun agentOk(agentId: String): Boolean {
        val a = agent(agentId) ?: return false
        return within(usage(UsageScope.AGENT, agentId), a.dailyTokenLimit, a.dailyCostLimit)
    }

    fun keyOk(keyId: String): Boolean {
        val k = key(keyId) ?: return false
        return within(usage(UsageScope.KEY, keyId), k.dailyTokenLimit, k.dailyCostLimit)
    }

    private fun exhausted(ref: String, what: String) {
        if (!notified.add("${today()}-$ref")) return
        events.emit("budget.exhausted", "ref" to ref, "what" to what)
        events.emit("notify", "level" to "attention", "text" to "Günlük bütçe doldu: $what. Bu seçenek yarına kadar kullanılmayacak.")
    }

    /** Son [days] günün kullanımı (panel grafiği) ve bugün dolmuş olanlar. */
    fun status(days: Int = 14, agents: List<AgentDto>, keys: List<ApiKeyDto>): BudgetStatusDto {
        val from = LocalDate.now(clock).minusDays((days - 1).toLong().coerceIn(0, 365)).toString()
        val list = rows.all().filter { it.day >= from }.sortedWith(compareBy({ it.day }, { it.scope }, { it.ref }))
        val ex = agents.filter { !agentOk(it.id) }.map { it.id } + keys.filter { !keyOk(it.id) }.map { it.id }
        return BudgetStatusDto(today(), list, ex)
    }

    /** 90 günden eski satırları siler. */
    fun prune() {
        val cut = LocalDate.now(clock).minusDays(90).toString()
        rows.all().filter { it.day < cut }.forEach { rows.delete(it.id) }
    }
}
