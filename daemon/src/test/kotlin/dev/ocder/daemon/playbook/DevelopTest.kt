package dev.ocder.daemon.playbook

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.OcderPaths
import dev.ocder.daemon.board.Board
import dev.ocder.daemon.board.FakeRuntime
import dev.ocder.daemon.board.Planner
import dev.ocder.daemon.policy.Autonomy
import dev.ocder.daemon.tempDir
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.DevFocus
import dev.ocder.shared.DevLevel
import dev.ocder.shared.DevSchedule
import dev.ocder.shared.DevelopDto
import dev.ocder.shared.TargetKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tek düğmeli "Geliştir": güç dağılımı, seviye, sıklık ve yönetilen playbook. */
class DevelopTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val paths = OcderPaths(tempDir("dev")).ensure()
    private val db = Db(paths.db)
    private val events = EventBus(db)
    private val rt = FakeRuntime()
    private val board = Board(db, events, Workspaces(paths, db, events), rt, Planner(rt), scope, agentExists = { it == "a1" })
    private val pb = Playbooks(db, events, board, scope, agentExists = { it == "a1" }, roleAgents = { null }, workspaceExists = { it == "ws000001" }, testCommandOf = { null })
    private val autonomy = Autonomy(db, events)
    private val dev = Develop(db, events, pb, autonomy, agentExists = { it == "a1" }, workspaceExists = { it == "ws000001" })

    @AfterTest fun tearDown() { scope.cancel(); db.close() }

    @Test fun allocateFollowsPower() {
        val a = Develop.allocate(mapOf(DevFocus.ANIMATION to 5, DevFocus.TESTS to 1), 6)
        assertEquals(5, a[DevFocus.ANIMATION]); assertEquals(1, a[DevFocus.TESTS])
        assertEquals(12, Develop.allocate(mapOf(DevFocus.ANIMATION to 3, DevFocus.THEME to 2, DevFocus.LOGO to 1), 12).values.sum())
        // Görev azsa en güçlü alan alır, 1x alan istemde yine geçer.
        val one = Develop.allocate(mapOf(DevFocus.ANIMATION to 5, DevFocus.DOCS to 1), 1)
        assertEquals(mapOf(DevFocus.ANIMATION to 1, DevFocus.DOCS to 0), one)
        assertTrue(Develop.allocate(emptyMap(), 5).isEmpty())
    }

    @Test fun cronPerSchedule() {
        assertNull(Develop.cron(DevSchedule.MANUAL, 3))
        assertEquals("0 3 * * *", Develop.cron(DevSchedule.DAILY, 3))
        assertEquals("0 3,15 * * *", Develop.cron(DevSchedule.TWICE_DAILY, 15))
        DevSchedule.entries.mapNotNull { Develop.cron(it, 23) }.forEach { Cron.parse(it) }
    }

    @Test fun promptCarriesWeightsAndLevel() {
        val d = DevelopDto(true, "a1", "ws000001", mapOf(DevFocus.ANIMATION to 5, DevFocus.TESTS to 1), DevLevel.INSANE)
        val p = Develop.prompt(d)
        assertTrue(p.contains("Animasyon 5x"), p)
        assertTrue(p.contains("Testler 1x"), p)
        assertTrue(p.contains("en fazla 12 görev"), p)
        assertTrue(p.indexOf("Animasyon") < p.indexOf("Testler"))
        assertTrue(Template.missing(Template.render(p, mapOf(SelfImprove.VAR to "- x", "tarih" to "bugün")), emptyMap()).isEmpty())
    }

    @Test fun setCreatesManagedPlaybookAndAllowsRepo() {
        val d = dev.set(DevelopDto(true, "a1", "ws000001", mapOf(DevFocus.THEME to 9, DevFocus.LOGO to 0), DevLevel.HIGH, DevSchedule.DAILY, hour = 4))
        assertEquals(mapOf(DevFocus.THEME to 5), d.focus)
        val p = pb.playbooks.get(d.playbookId!!)!!
        assertEquals(Develop.NAME, p.name)
        assertEquals("0 4 * * *", p.triggers.single().cron)
        assertEquals(TargetKind.GOAL, p.steps.single().target)
        assertTrue(p.steps.single().autoApprove)
        assertTrue(autonomy.get().enabled); assertEquals(listOf("ws000001"), autonomy.get().workspaceIds)

        // Aynı playbook güncellenir, ikincisi açılmaz.
        val d2 = dev.set(d.copy(schedule = DevSchedule.MANUAL, enabled = false))
        assertEquals(d.playbookId, d2.playbookId)
        assertEquals(1, pb.list().size)
        assertFalse(pb.playbooks.get(d.playbookId!!)!!.enabled)
        assertTrue(pb.playbooks.get(d.playbookId!!)!!.triggers.isEmpty())
        assertEquals(d2, dev.get())
    }

    @Test fun enableNeedsAccountRepoAndFocus() {
        assertFailsWith<IllegalArgumentException> { dev.set(DevelopDto(true, null, "ws000001", mapOf(DevFocus.TESTS to 1))) }
        assertFailsWith<IllegalArgumentException> { dev.set(DevelopDto(true, "a1", "ws000001", emptyMap())) }
        assertFailsWith<IllegalArgumentException> { dev.set(DevelopDto(true, "zz", "ws000001", mapOf(DevFocus.TESTS to 1))) }
        // Kapalıyken eksik ayar kaydedilebilir (kullanıcı adım adım seçer).
        assertEquals(DevLevel.MAX, dev.set(DevelopDto(false, level = DevLevel.MAX)).level)
        assertTrue(pb.list().isEmpty())
    }
}
