package dev.ocder.daemon

import dev.ocder.shared.EventDto
import dev.ocder.shared.OcderJson
import dev.ocder.shared.mask
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Olaylar veritabanına `seq` ile yazılır ve SSE dinleyicilerine yayınlanır. Yükler maskelenir. */
class EventBus(private val db: Db, private val keep: Int = 10_000) {
    private val _flow = MutableSharedFlow<EventDto>(extraBufferCapacity = 1024)
    val flow: SharedFlow<EventDto> = _flow
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(String, JsonObject) -> Unit>()

    /** Her olaydan sonra aynı iş parçacığında çağrılır (ör. araç adımlarını sohbet kaydına yazmak için). */
    fun listen(l: (type: String, payload: JsonObject) -> Unit) { listeners += l }

    fun emit(type: String, payload: JsonObject = JsonObject(emptyMap())): EventDto {
        val safe = OcderJson.parseToJsonElement(mask(payload.toString())).jsonObject
        val ts = System.currentTimeMillis()
        val seq = db.tx { c ->
            c.prepareStatement("INSERT INTO events(ts,type,payload) VALUES(?,?,?)", java.sql.Statement.RETURN_GENERATED_KEYS).use {
                it.setLong(1, ts); it.setString(2, type); it.setString(3, safe.toString()); it.executeUpdate()
                it.generatedKeys.use { k -> k.next(); k.getLong(1) }
            }.also { s ->
                if (s % 500 == 0L) c.prepareStatement("DELETE FROM events WHERE seq <= ?").use { it.setLong(1, s - keep); it.executeUpdate() }
            }
        }
        val e = EventDto(seq, ts, type, safe)
        _flow.tryEmit(e)
        listeners.forEach { l -> runCatching { l(type, safe) } }
        return e
    }

    fun emit(type: String, vararg pairs: Pair<String, String?>) = emit(type, buildJsonObject { pairs.forEach { (k, v) -> if (v != null) put(k, v) } })

    fun since(seq: Long, limit: Int = 1000): List<EventDto> = synchronized(db) {
        db.connection().prepareStatement("SELECT seq,ts,type,payload FROM events WHERE seq > ? ORDER BY seq LIMIT ?").use { ps ->
            ps.setLong(1, seq); ps.setInt(2, limit)
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(EventDto(rs.getLong(1), rs.getLong(2), rs.getString(3), OcderJson.parseToJsonElement(rs.getString(4)).jsonObject)) }
            }
        }
    }
}
