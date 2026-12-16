package dev.ocder.daemon.playbook

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StepsTest {
    private val s1 = StepOutcome(StepStatus.DONE, "Testler geçti, 3 paket güncellendi", summary = "3 paket", branch = "ocder/abc", testsPassed = true)

    @Test fun rendersVariablesAndKeepsUnknown() {
        val v = Template.vars(listOf(s1), mapOf("tarih" to "2026-12-16"))
        val out = Template.render("{{adım.1.dal}} dalını incele ({{ önceki.özet }}, {{tarih}}) {{yok}}", v)
        assertEquals("ocder/abc dalını incele (3 paket, 2026-12-16) {{yok}}", out)
        assertEquals(listOf("yok"), Template.missing("{{yok}} {{tarih}} {{yok}}", v))
    }

    @Test fun conditions() {
        assertTrue(Condition.StatusIs(StepStatus.DONE).test(s1))
        assertTrue(Condition.Contains("TESTLER").test(s1))
        assertTrue(Condition.Contains("hata", negate = true).test(s1))
        assertTrue(Condition.All(listOf(Condition.TestsPassed, Condition.StatusIs(StepStatus.DONE))).test(s1))
        assertFalse(Condition.StatusIs(StepStatus.DONE).test(null))
    }

    @Test fun errorPolicy() {
        assertEquals(OnError.Decision.RETRY, OnError.Retry(2).decide(2))
        assertEquals(OnError.Decision.STOP, OnError.Retry(2).decide(3))
        assertEquals(OnError.Decision.SKIP, OnError.Skip.decide(1))
        assertEquals(OnError.Decision.STOP, OnError.Stop.decide(1))
    }
}
