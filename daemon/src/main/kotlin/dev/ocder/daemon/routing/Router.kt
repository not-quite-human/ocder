package dev.ocder.daemon.routing

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.shared.NewRole
import dev.ocder.shared.RoleDto
import dev.ocder.shared.RolePatch
import dev.ocder.shared.TaskDto
import java.util.concurrent.ConcurrentHashMap

/**
 * 2.6-2.8 ve 2.10 Yönlendirme tablosu: rol → sıralı ajan listesi.
 *
 * Seçim deterministiktir: görevin geçersiz kılması varsa o, yoksa rolün listesi, liste boşsa hedefin
 * üyeleri; bunlardan sırayla ilk **müsait** ajan (var, boşta, sınırda değil, [available] diyor ki bütçesi var).
 * Sınıra takılan ajan [markLimited] ile bir süre atlanır; görev kuyrukta kalır, kaybolmaz.
 */
class Router(
    db: Db,
    private val events: EventBus,
    private val agentExists: (String) -> Boolean,
    /** Ek müsaitlik koşulu (anahtar sayaçları, bütçe). */
    private val available: (String) -> Boolean = { true },
    private val nowMillis: () -> Long = System::currentTimeMillis,
    /** 3.5 Baş yönetici: "Zor iş" satırı boşsa zor işler ona gider. */
    private val manager: () -> String? = { null },
) {
    val roles = db.table("roles", RoleDto.serializer()) { it.id }
    private val limitedUntil = ConcurrentHashMap<String, Long>()

    init {
        DEFAULTS.forEach { (id, name) -> if (roles.get(id) == null) roles.put(RoleDto(id, name, builtIn = true)) }
    }

    fun list(): List<RoleDto> = roles.all()

    fun create(r: NewRole): RoleDto {
        require(ROLE_RX.matches(r.id)) { "rol kimliği küçük harf, rakam ve _ (2-32)" }
        require(roles.get(r.id) == null) { "bu rol zaten var" }
        val name = r.name.trim().also { require(it.length in 1..40) { "ad 1-40 karakter olmalı" } }
        checkAgents(r.agentIds)
        val n = roles.put(RoleDto(r.id, name, r.agentIds))
        events.emit("role.updated", "id" to n.id)
        return n
    }

    fun update(id: String, p: RolePatch): RoleDto {
        p.agentIds?.let { checkAgents(it) }
        p.name?.let { require(it.trim().length in 1..40) { "ad 1-40 karakter olmalı" } }
        val n = roles.update(id) { it.copy(name = p.name?.trim() ?: it.name, agentIds = p.agentIds ?: it.agentIds) } ?: throw NoSuchElementException("rol yok")
        events.emit("role.updated", "id" to id)
        return n
    }

    fun delete(id: String) {
        val r = roles.get(id) ?: throw NoSuchElementException("rol yok")
        check(!r.builtIn) { "varsayılan roller silinemez" }
        roles.delete(id)
        events.emit("role.deleted", "id" to id)
    }

    /** Silinen ajanı tüm satırlardan çıkarır. */
    fun forgetAgent(agentId: String) {
        roles.all().filter { agentId in it.agentIds }.forEach { r -> roles.put(r.copy(agentIds = r.agentIds - agentId)) }
        limitedUntil.remove(agentId)
    }

    fun roleOf(t: TaskDto): String = t.role?.takeIf { roles.get(it) != null }
        ?: "hard".takeIf { t.files.size >= BIG_TASK_FILES } // 3.5: çok dosyaya dokunan büyük iş
        ?: TYPE_ROLE[t.type.lowercase()] ?: "routine"

    /** Görev için aday ajanlar, öncelik sırasıyla. */
    fun candidates(t: TaskDto, fallback: List<String>): List<String> {
        t.preferAgentId?.let { return listOf(it) }
        val role = roleOf(t)
        roles.get(role)?.agentIds?.takeIf { it.isNotEmpty() }?.let { return it }
        if (role == "hard") manager()?.let { m -> if (agentExists(m)) return listOf(m) }
        return fallback
    }

    fun isAvailable(agentId: String, busy: Set<String>): Boolean =
        agentExists(agentId) && agentId !in busy && (limitedUntil[agentId] ?: 0) <= nowMillis() && available(agentId)

    /** İlk müsait aday; yoksa null (görev kuyrukta bekler). */
    fun pick(t: TaskDto, fallback: List<String>, busy: Set<String>): String? =
        candidates(t, fallback).firstOrNull { isAvailable(it, busy) }

    /** 2.10: ajan [ms] boyunca seçilmez (tüm anahtarları sınırda). */
    fun markLimited(agentId: String, ms: Long) {
        limitedUntil[agentId] = nowMillis() + ms.coerceIn(5_000, 3_600_000)
        events.emit("agent.limited", "id" to agentId, "ms" to ms.toString())
    }

    fun limitedFor(agentId: String): Long = ((limitedUntil[agentId] ?: 0) - nowMillis()).coerceAtLeast(0)

    private fun checkAgents(ids: List<String>) {
        require(ids.size <= 20) { "en fazla 20 seçenek" }
        require(ids.distinct().size == ids.size) { "aynı ajan iki kez eklenemez" }
        require(ids.all(agentExists)) { "bilinmeyen ajan" }
    }

    companion object {
        /** Bu kadar ya da daha çok dosyaya dokunan görev "Zor iş" sayılır. */
        const val BIG_TASK_FILES = 10
        private val ROLE_RX = Regex("^[a-z0-9_]{2,32}$")
        val DEFAULTS = linkedMapOf(
            "planning" to "Planlama",
            "hard" to "Zor iş",
            "routine" to "Rutin kodlama",
            "test_fix" to "Test düzeltme",
            "docs" to "Doküman/özet",
            "review" to "İnceleme",
        )
        val TYPE_ROLE = mapOf(
            "code" to "routine", "refactor" to "routine", "test" to "test_fix", "docs" to "docs",
            "review" to "review", "plan" to "planning", "hard" to "hard",
        )
    }
}
