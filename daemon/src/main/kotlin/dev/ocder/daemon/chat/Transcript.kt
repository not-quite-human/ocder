package dev.ocder.daemon.chat

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.shared.ChatEntryDto
import dev.ocder.shared.ChatKind
import dev.ocder.shared.OcderJson
import dev.ocder.shared.mask
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Her hesabın sohbet kaydı. Doğrudan sohbet, panonun verdiği işler (görev, plan, yönetici) ve araç adımları
 * aynı kayda yazılır; panel bunu hesabın sohbet ekranında gösterir. Metinler maskelenir, hesap başına son
 * [keep] satır tutulur. Her yeni satır `chat.entry` olayıyla yayınlanır.
 */
class Transcript(private val db: Db, private val events: EventBus, private val keep: Int = 1_000) {
    private var inserts = 0

    fun add(agentId: String, kind: ChatKind, text: String, title: String? = null, taskId: String? = null, error: Boolean = false): ChatEntryDto {
        val ts = System.currentTimeMillis()
        val body = mask(text).take(MAX_TEXT)
        val head = title?.let { mask(it).take(200) }
        val seq = db.tx { c ->
            c.prepareStatement(
                "INSERT INTO chat_log(agent_id,ts,kind,text,title,task_id,error) VALUES(?,?,?,?,?,?,?)",
                java.sql.Statement.RETURN_GENERATED_KEYS,
            ).use {
                it.setString(1, agentId); it.setLong(2, ts); it.setString(3, kind.name); it.setString(4, body)
                it.setString(5, head); it.setString(6, taskId); it.setBoolean(7, error); it.executeUpdate()
                it.generatedKeys.use { k -> k.next(); k.getLong(1) }
            }.also { if (++inserts % 100 == 0) prune(agentId) }
        }
        val e = ChatEntryDto(seq, agentId, ts, kind, body, head, taskId, error)
        events.emit("chat.entry", OcderJson.encodeToJsonElement(ChatEntryDto.serializer(), e).jsonObject)
        return e
    }

    /** `before`'dan (yoksa en sondan) geriye en çok [limit] satır, eskiden yeniye sıralı. */
    fun list(agentId: String, before: Long? = null, limit: Int = 200): List<ChatEntryDto> = synchronized(db) {
        val sql = "SELECT seq,ts,kind,text,title,task_id,error FROM chat_log WHERE agent_id=?" +
            (if (before != null) " AND seq < ?" else "") + " ORDER BY seq DESC LIMIT ?"
        db.connection().prepareStatement(sql).use { ps ->
            var i = 1
            ps.setString(i++, agentId); if (before != null) ps.setLong(i++, before); ps.setInt(i, limit.coerceIn(1, 500))
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(
                        ChatEntryDto(
                            rs.getLong(1), agentId, rs.getLong(2),
                            runCatching { ChatKind.valueOf(rs.getString(3)) }.getOrDefault(ChatKind.SYSTEM),
                            rs.getString(4), rs.getString(5), rs.getString(6), rs.getBoolean(7),
                        ),
                    )
                }.reversed()
            }
        }
    }

    /** Bütün hesaplarda kullanıcının yazdığı son [limit] mesaj, yeniden eskiye. */
    fun recentUser(limit: Int = 20): List<ChatEntryDto> = synchronized(db) {
        db.connection().prepareStatement(
            "SELECT seq,agent_id,ts,text FROM chat_log WHERE kind=? ORDER BY seq DESC LIMIT ?",
        ).use { ps ->
            ps.setString(1, ChatKind.USER.name); ps.setInt(2, limit.coerceIn(1, 200))
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(ChatEntryDto(rs.getLong(1), rs.getString(2), rs.getLong(3), ChatKind.USER, rs.getString(4))) }
            }
        }
    }

    fun clear(agentId: String) = db.tx { c ->
        c.prepareStatement("DELETE FROM chat_log WHERE agent_id=?").use { it.setString(1, agentId); it.executeUpdate() }
    }

    /** Hesap başına son [keep] satır kalır. */
    private fun prune(agentId: String) = db.tx { c ->
        val cut = c.prepareStatement("SELECT seq FROM chat_log WHERE agent_id=? ORDER BY seq DESC LIMIT 1 OFFSET ?").use { ps ->
            ps.setString(1, agentId); ps.setInt(2, keep)
            ps.executeQuery().use { if (it.next()) it.getLong(1) else null }
        } ?: return@tx
        c.prepareStatement("DELETE FROM chat_log WHERE agent_id=? AND seq <= ?").use { it.setString(1, agentId); it.setLong(2, cut); it.executeUpdate() }
    }

    /**
     * `agent.activity` olaylarından araç adımlarını kayda geçirir. OpenCode aynı adım için birkaç durum yollar;
     * yalnızca başlayan (`running`) ve hatalı (`error`) adımlar yazılır.
     */
    fun onEvent(type: String, payload: JsonObject) {
        if (type != "agent.activity") return
        fun s(k: String) = payload[k]?.jsonPrimitive?.contentOrNull
        val id = s("id") ?: return
        val status = s("status")
        if (status != "running" && status != "error") return
        add(id, ChatKind.TOOL, s("tool") ?: "araç", taskId = s("taskId"), error = status == "error")
    }

    companion object {
        const val MAX_TEXT = 50_000
    }
}
