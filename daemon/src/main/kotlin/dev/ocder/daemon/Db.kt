package dev.ocder.daemon

import dev.ocder.shared.OcderJson
import kotlinx.serialization.KSerializer
import java.io.Closeable
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * SQLite (WAL). Varlıklar JSON olarak `id → data` tablolarında tutulur; sayılar küçük
 * olduğu için filtreleme bellekte yapılır. Her yazma bir işlem içindedir.
 */
class Db(file: File) : Closeable {
    private val conn: Connection = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")

    init {
        conn.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA foreign_keys=ON")
            st.execute("PRAGMA busy_timeout=5000")
            st.execute("PRAGMA synchronous=NORMAL")
        }
        migrate()
    }

    val schemaVersion: Int get() = synchronized(this) {
        conn.createStatement().use { st -> st.executeQuery("SELECT v FROM schema_version").use { if (it.next()) it.getInt(1) else 0 } }
    }

    private fun migrate() = synchronized(this) {
        conn.createStatement().use { it.execute("CREATE TABLE IF NOT EXISTS schema_version (v INTEGER NOT NULL)") }
        val current = conn.createStatement().use { st ->
            st.executeQuery("SELECT v FROM schema_version").use { if (it.next()) it.getInt(1) else 0 }
        }
        MIGRATIONS.drop(current).forEachIndexed { i, sqls ->
            tx {
                sqls.forEach { sql -> conn.createStatement().use { it.execute(sql) } }
                conn.createStatement().use { it.execute("DELETE FROM schema_version") }
                conn.prepareStatement("INSERT INTO schema_version (v) VALUES (?)").use { it.setInt(1, current + i + 1); it.executeUpdate() }
            }
        }
    }

    fun <R> tx(block: (Connection) -> R): R = synchronized(this) {
        val auto = conn.autoCommit
        conn.autoCommit = false
        try {
            val r = block(conn); conn.commit(); r
        } catch (e: Throwable) {
            conn.rollback(); throw e
        } finally {
            conn.autoCommit = auto
        }
    }

    fun <T> table(name: String, ser: KSerializer<T>, idOf: (T) -> String) = Table(this, name, ser, idOf)

    fun setting(key: String): String? = synchronized(this) {
        conn.prepareStatement("SELECT value FROM settings WHERE key=?").use { ps ->
            ps.setString(1, key); ps.executeQuery().use { if (it.next()) it.getString(1) else null }
        }
    }

    fun setSetting(key: String, value: String) = tx { c ->
        c.prepareStatement("INSERT INTO settings(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value").use {
            it.setString(1, key); it.setString(2, value); it.executeUpdate()
        }
    }

    internal fun connection() = conn

    override fun close() = synchronized(this) { conn.close() }

    class Table<T>(private val db: Db, private val name: String, private val ser: KSerializer<T>, private val idOf: (T) -> String) {
        init { require(name.matches(Regex("^[a-z_]+$"))) }

        fun put(v: T) = db.tx { c ->
            c.prepareStatement("INSERT INTO $name(id,data,updated_at) VALUES(?,?,?) ON CONFLICT(id) DO UPDATE SET data=excluded.data, updated_at=excluded.updated_at").use {
                it.setString(1, idOf(v)); it.setString(2, OcderJson.encodeToString(ser, v)); it.setLong(3, System.currentTimeMillis()); it.executeUpdate()
            }
            v
        }

        fun get(id: String): T? = synchronized(db) {
            db.connection().prepareStatement("SELECT data FROM $name WHERE id=?").use { ps ->
                ps.setString(1, id); ps.executeQuery().use { if (it.next()) OcderJson.decodeFromString(ser, it.getString(1)) else null }
            }
        }

        fun all(): List<T> = synchronized(db) {
            db.connection().prepareStatement("SELECT data FROM $name ORDER BY rowid").use { ps ->
                ps.executeQuery().use { rs -> buildList { while (rs.next()) add(OcderJson.decodeFromString(ser, rs.getString(1))) } }
            }
        }

        fun delete(id: String) = db.tx { c ->
            c.prepareStatement("DELETE FROM $name WHERE id=?").use { it.setString(1, id); it.executeUpdate() > 0 }
        }

        /** Okuma-değiştirme-yazma tek işlemde. */
        fun update(id: String, f: (T) -> T): T? = synchronized(db) { get(id)?.let { put(f(it)) } }
    }

    companion object {
        private fun entity(name: String) =
            "CREATE TABLE IF NOT EXISTS $name (id TEXT PRIMARY KEY, data TEXT NOT NULL, updated_at INTEGER NOT NULL)"

        val MIGRATIONS: List<List<String>> = listOf(
            listOf(
                entity("agents"), entity("workspaces"), entity("github_accounts"), entity("goals"),
                entity("tasks"), entity("approvals"), entity("sessions"),
                "CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS events (seq INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, type TEXT NOT NULL, payload TEXT NOT NULL)",
            ),
        )
    }
}
