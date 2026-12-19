package dev.ocder.daemon.playbook

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.chat.Transcript
import dev.ocder.daemon.tempDir
import dev.ocder.shared.ChatKind
import dev.ocder.shared.TargetKind
import dev.ocder.shared.TriggerKind
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Ortamı geliştir": kullanıcının son istekleri playbook istemine girer, adım plan beklemeden çalışan bir hedeftir. */
class SelfImproveTest {
    @Test fun playbookShape() {
        val p = SelfImprove.playbook("ws000001", "a1")
        assertEquals(SelfImprove.NAME, p.name)
        assertEquals(TriggerKind.CRON, p.triggers.single().kind)
        Cron.parse(p.triggers.single().cron!!)
        val s = p.steps.single()
        assertEquals(TargetKind.GOAL, s.target)
        assertTrue(s.autoApprove)
        assertEquals("a1", s.agentId)
        val prompt = Template.render(s.prompt, mapOf(SelfImprove.VAR to "- testleri hızlandır"))
        assertTrue(prompt.contains("- testleri hızlandır"))
        assertTrue(Template.missing(prompt, emptyMap()).isEmpty())
    }

    @Test fun recentUserPromptsAcrossAccounts() {
        val db = Db(File(tempDir("tr"), "db"))
        try {
            val t = Transcript(db, EventBus(db))
            t.add("a1", ChatKind.USER, "birinci istek")
            t.add("a1", ChatKind.AGENT, "yanıt")
            t.add("a2", ChatKind.USER, "ikinci   istek\nçok satır")
            val r = t.recentUser(10)
            assertEquals(listOf("ikinci   istek\nçok satır", "birinci istek"), r.map { it.text })
            assertEquals("- ikinci istek çok satır\n- birinci istek", SelfImprove.render(r))
            assertEquals("(henüz istek yok)", SelfImprove.render(emptyList()))
        } finally { db.close() }
    }
}
