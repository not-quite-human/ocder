package dev.ocder.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Snap(
    val settings: Settings = Settings(),
    val accounts: List<Account> = emptyList(),
    val chats: Map<String, List<ChatLine>> = emptyMap(),
    val channel: List<ChatLine> = emptyList(),
    val active: String? = null
)

class Store(ctx: Context) {
    private val file = File(ctx.filesDir, "state.json")

    fun load(): Snap {
        if (!file.exists()) return Snap()
        return try {
            val o = JSONObject(file.readText())
            val s = o.optJSONObject("settings") ?: JSONObject()
            val d = Settings()
            val settings = Settings(
                ocCmd = s.optString("ocCmd", d.ocCmd),
                maxHops = s.optInt("maxHops", d.maxHops),
                warnHidden = s.optBoolean("warnHidden", false),
                defaultDir = s.optString("defaultDir", d.defaultDir)
            )
            val accounts = mutableListOf<Account>()
            val aa = o.optJSONArray("accounts") ?: JSONArray()
            for (i in 0 until aa.length()) {
                val a = aa.getJSONObject(i)
                accounts += Account(
                    id = a.getString("id"),
                    name = a.getString("name"),
                    model = a.optString("model"),
                    workdir = a.optString("workdir"),
                    hasKey = a.optBoolean("hasKey"),
                    hasSession = a.optBoolean("hasSession")
                )
            }
            val chats = mutableMapOf<String, List<ChatLine>>()
            val c = o.optJSONObject("chats") ?: JSONObject()
            for (k in c.keys()) chats[k] = readLines(c.getJSONArray(k))
            Snap(
                settings, accounts, chats,
                readLines(o.optJSONArray("channel") ?: JSONArray()),
                o.optString("active").ifBlank { null }
            )
        } catch (e: Exception) {
            Snap()
        }
    }

    @Synchronized
    fun save(s: Snap) {
        val o = JSONObject()
        o.put("settings", JSONObject()
            .put("ocCmd", s.settings.ocCmd)
            .put("maxHops", s.settings.maxHops)
            .put("warnHidden", s.settings.warnHidden)
            .put("defaultDir", s.settings.defaultDir))
        val aa = JSONArray()
        s.accounts.forEach {
            aa.put(JSONObject()
                .put("id", it.id).put("name", it.name).put("model", it.model)
                .put("workdir", it.workdir).put("hasKey", it.hasKey)
                .put("hasSession", it.hasSession))
        }
        o.put("accounts", aa)
        val c = JSONObject()
        s.chats.forEach { (k, v) -> c.put(k, writeLines(v)) }
        o.put("chats", c)
        o.put("channel", writeLines(s.channel))
        o.put("active", s.active ?: "")
        file.writeText(o.toString())
    }

    private fun readLines(a: JSONArray): List<ChatLine> {
        val out = mutableListOf<ChatLine>()
        for (i in 0 until a.length()) {
            val j = a.getJSONObject(i)
            val role = runCatching { Role.valueOf(j.getString("role")) }.getOrDefault(Role.SYSTEM)
            out += ChatLine(j.optLong("ts"), role, j.optString("text"), j.optString("from"), j.optString("to"))
        }
        return out
    }

    private fun writeLines(l: List<ChatLine>): JSONArray {
        val a = JSONArray()
        l.forEach {
            a.put(JSONObject().put("ts", it.ts).put("role", it.role.name)
                .put("text", it.text).put("from", it.from).put("to", it.to))
        }
        return a
    }
}
