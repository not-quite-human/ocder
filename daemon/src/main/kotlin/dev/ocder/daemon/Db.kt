package dev.ocder.daemon

import dev.ocder.shared.OcderJson
import kotlinx.serialization.KSerializer
import java.io.Closeable
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Gömülü H2 veritabanı (saf Java: Termux'un bionic ortamında yerel kütüphane gerektirmez). Varlıklar JSON olarak `id → data` tablolarında tutulur; sayılar küçük
 * olduğu için filtreleme bellekte yapılır. Her yazma bir işlem içindedir.
 */
class Db(file: File) : Closeable {
    private val conn: Connection = DriverManager.getConnection("jdbc:h2:file:${file.absolutePath};DB_CLOSE_ON_EXIT=FALSE;AUTO_SERVER=FALSE", "ocder", "")

    init {
        migrate()
    }

    val schemaVersion: Int get() = synchronized(this) {
        conn.createStatement().use { st -> st.executeQuery("SELECT v FROM schema_version").use { if (it.next()) it.getInt(1) else 0 } }
    }

    private fun migrate() = synchronized(this) {
        conn.createStatement().use { it.execute("CREATE TABLE IF NOT EXISTS schema_version (v INT NOT NULL)") }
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

    /** İşlem; iç içe çağrılar dıştaki işleme katılır. */
    fun <R> tx(block: (Connection) -> R): R = synchronized(this) {
        if (!conn.autoCommit) return block(conn)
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
        conn.prepareStatement("SELECT v FROM settings WHERE k=?").use { ps ->
            ps.setString(1, key); ps.executeQuery().use { if (it.next()) it.getString(1) else null }
        }
    }

    fun setSetting(key: String, value: String) = tx { c ->
        c.prepareStatement("MERGE INTO settings(k,v) KEY(k) VALUES(?,?)").use {
            it.setString(1, key); it.setString(2, value); it.executeUpdate()
        }
    }

    internal fun connection() = conn

    override fun close() = synchronized(this) { conn.close() }

    class Table<T>(private val db: Db, private val name: String, private val ser: KSerializer<T>, private val idOf: (T) -> String) {
        init { require(name.matches(Regex("^[a-z_]+$"))) }

        fun put(v: T) = db.tx { c ->
            c.prepareStatement("MERGE INTO $name(id,data,updated_at) KEY(id) VALUES(?,?,?)").use {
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
            db.connection().prepareStatement("SELECT data FROM $name ORDER BY seq").use { ps ->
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
            "CREATE TABLE IF NOT EXISTS $name (seq BIGINT AUTO_INCREMENT, id VARCHAR(64) PRIMARY KEY, data CLOB NOT NULL, updated_at BIGINT NOT NULL)"

        val MIGRATIONS: List<List<String>> = listOf(
            listOf(
                entity("agents"), entity("workspaces"), entity("github_accounts"), entity("goals"),
                entity("tasks"), entity("approvals"), entity("sessions"),
                "CREATE TABLE IF NOT EXISTS settings (k VARCHAR(200) PRIMARY KEY, v CLOB NOT NULL)",
                "CREATE TABLE IF NOT EXISTS events (seq BIGINT AUTO_INCREMENT PRIMARY KEY, ts BIGINT NOT NULL, type VARCHAR(100) NOT NULL, payload CLOB NOT NULL)",
            ),
            // Faz 2: sağlayıcı anahtarları (yalnızca üst veri; değerler secrets/ altında şifreli).
            listOf(entity("api_keys")),
            // Faz 2: yönlendirme tablosu.
            listOf(entity("roles")),
            // Faz 2: günlük kullanım ve yanıt önbelleği.
            listOf(entity("usage_daily"), entity("response_cache")),
            // Faz 2: playbook'lar ve çalıştırma geçmişi.
            listOf(entity("playbooks"), entity("playbook_runs")),
            // Hesapların sohbet kaydı (doğrudan sohbet, panonun verdiği işler, araç adımları).
            listOf(
                "CREATE TABLE IF NOT EXISTS chat_log (seq BIGINT AUTO_INCREMENT PRIMARY KEY, agent_id VARCHAR(64) NOT NULL, ts BIGINT NOT NULL, " +
                    "kind VARCHAR(20) NOT NULL, text CLOB NOT NULL, title VARCHAR(200), task_id VARCHAR(64), error BOOLEAN DEFAULT FALSE NOT NULL)",
                "CREATE INDEX IF NOT EXISTS chat_log_agent ON chat_log(agent_id, seq)",
            ),
            // Kullanıcının bütün yapay zekâlara geçerli ortak kuralları.
            listOf(entity("rules")),
        )
    }
}
