package dev.ocder.daemon.policy

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.shared.AutonomyDto
import dev.ocder.shared.OcderJson

/** Bir çalışma dizininin otonom moddaki yeri. */
enum class AutonomyScope {
    /** Otonom mod kapalı: kurallar sorar (eski düzen). */
    OFF,
    /** İzin verilen depo: soru yok, kurallar kendisi karar verir. */
    ALLOWED,
    /** Otonom mod açık ama bu depo izinli değil: her işlem reddedilir. */
    FORBIDDEN,
}

/** Otonom mod ayarı (`autonomy` ayarında JSON olarak durur). */
class Autonomy(private val db: Db, private val events: EventBus) {
    @Volatile private var cur: AutonomyDto = load()

    fun get(): AutonomyDto = cur

    fun set(a: AutonomyDto): AutonomyDto {
        val n = a.copy(workspaceIds = a.workspaceIds.filter { it.isNotBlank() }.distinct())
        db.setSetting(KEY, OcderJson.encodeToString(AutonomyDto.serializer(), n))
        cur = n
        events.emit("autonomy.changed", "enabled" to n.enabled.toString(), "workspaces" to n.workspaceIds.size.toString())
        return n
    }

    /** Çalışma alanının yeri; [workspaceId] null ise (bilinmeyen dizin) mod açıkken FORBIDDEN. */
    fun scope(workspaceId: String?): AutonomyScope = scopeOf(cur, workspaceId)

    private fun load(): AutonomyDto = db.setting(KEY)?.let {
        runCatching { OcderJson.decodeFromString(AutonomyDto.serializer(), it) }.getOrNull()
    } ?: AutonomyDto()

    companion object {
        const val KEY = "autonomy"

        fun scopeOf(a: AutonomyDto, workspaceId: String?): AutonomyScope = when {
            !a.enabled -> AutonomyScope.OFF
            workspaceId != null && workspaceId in a.workspaceIds -> AutonomyScope.ALLOWED
            else -> AutonomyScope.FORBIDDEN
        }
    }
}
