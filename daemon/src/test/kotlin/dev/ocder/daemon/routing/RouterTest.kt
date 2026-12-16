package dev.ocder.daemon.routing

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.tempDir
import dev.ocder.shared.NewRole
import dev.ocder.shared.RolePatch
import dev.ocder.shared.TaskDto
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class RouterTest {
    private val db = Db(File(tempDir("rt"), "db"))
    private var now = 0L
    private val known = setOf("a1", "a2", "a3")
    private val budgetOut = mutableSetOf<String>()
    private val r = Router(db, EventBus(db), { it in known }, { it !in budgetOut }, { now })
    private fun task(type: String = "code", role: String? = null, prefer: String? = null) = TaskDto("t1", "g", "x", "y", type, role = role, preferAgentId = prefer)

    @Test fun defaultsAndTypeMapping() {
        assertEquals(Router.DEFAULTS.keys.toList(), r.list().map { it.id })
        assertEquals("test_fix", r.roleOf(task("test")))
        assertEquals("routine", r.roleOf(task("bilinmeyen")))
        assertEquals("review", r.roleOf(task(role = "review")))
        assertEquals("routine", r.roleOf(task(role = "yok")))
        assertFailsWith<IllegalStateException> { r.delete("routine") }
    }

    @Test fun picksFirstAvailableInOrder() {
        r.update("routine", RolePatch(agentIds = listOf("a2", "a1")))
        assertEquals("a2", r.pick(task(), listOf("a3"), emptySet()))
        assertEquals("a1", r.pick(task(), listOf("a3"), setOf("a2")))           // a2 meşgul
        r.markLimited("a1", 60_000)
        assertNull(r.pick(task(), listOf("a3"), setOf("a2")))                     // hepsi dolu: görev bekler
        budgetOut += "a2"
        assertNull(r.pick(task(), listOf("a3"), emptySet()))                      // a2 bütçesiz, a1 sınırda
        now += 61_000
        assertEquals("a1", r.pick(task(), listOf("a3"), emptySet()))
        // Rol listesi boşsa hedefin üyeleri; geçersiz kılma her şeyin önünde.
        assertEquals("a3", r.pick(task("docs"), listOf("a3"), emptySet()))
        assertEquals("a3", r.pick(task(prefer = "a3"), emptyList(), emptySet()))
    }

    @Test fun customRolesAndValidation() {
        r.create(NewRole("security", "Güvenlik", listOf("a3")))
        assertEquals("a3", r.pick(task(role = "security"), listOf("a1"), emptySet()))
        assertFailsWith<IllegalArgumentException> { r.create(NewRole("Bad Id", "x")) }
        assertFailsWith<IllegalArgumentException> { r.update("routine", RolePatch(agentIds = listOf("zz"))) }
        assertFailsWith<IllegalArgumentException> { r.update("routine", RolePatch(agentIds = listOf("a1", "a1"))) }
        r.forgetAgent("a3")
        assertEquals(emptyList(), r.list().first { it.id == "security" }.agentIds)
        r.delete("security")
    }
}
