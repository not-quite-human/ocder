package dev.ocder.daemon

import dev.ocder.shared.AgentDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DbTest {
    private val dir = tempDir("db")

    @Test fun persistsAcrossReopenAndMigratesOnce() {
        Db(java.io.File(dir, "d")).use { db ->
            assertEquals(Db.MIGRATIONS.size, db.schemaVersion)
            db.table("agents", AgentDto.serializer()) { it.id }.put(AgentDto("abcdefgh", "Türkçe ğüşıöç"))
            db.setSetting("k", "v1"); db.setSetting("k", "v2")
        }
        Db(java.io.File(dir, "d")).use { db ->
            assertEquals(Db.MIGRATIONS.size, db.schemaVersion)
            val t = db.table("agents", AgentDto.serializer()) { it.id }
            assertEquals("Türkçe ğüşıöç", t.get("abcdefgh")!!.name)
            assertEquals("v2", db.setting("k"))
            t.delete("abcdefgh"); assertNull(t.get("abcdefgh"))
        }
    }

    @Test fun failedTransactionRollsBack() {
        Db(java.io.File(dir, "r")).use { db ->
            val t = db.table("agents", AgentDto.serializer()) { it.id }
            runCatching { db.tx { t.put(AgentDto("aaaaaaaa", "x")); error("boom") } }
            assertNull(t.get("aaaaaaaa"))
        }
    }

    @Test fun eventsAreMaskedAndReplayable() {
        Db(java.io.File(dir, "e")).use { db ->
            val bus = EventBus(db)
            // Sahte token parçalı yazılır ki repodaki sır taraması onu gerçek sanmasın.
            val fake = "ghp" + "_" + "abcdefghijklmnopqrstuvwxyz0123456789"
            val e1 = bus.emit("x", "text" to "token $fake")
            bus.emit("y", "a" to "b")
            assertEquals(listOf("y"), bus.since(e1.seq).map { it.type })
            assertEquals(false, e1.payload.toString().contains(fake.take(20)))
        }
    }
}
