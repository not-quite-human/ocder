package dev.ocder.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StatusLineTest {
    @Test fun done() = assertEquals(AgentStatus.Done, parseStatus("İş bitti.\nOCDER-STATUS: DONE"))

    @Test fun blockedWithReason() =
        assertEquals(AgentStatus.Blocked("gradle yok"), parseStatus("OCDER-STATUS: BLOCKED: gradle yok"))

    @Test fun questionAtEndOfLongReply() = assertEquals(
        AgentStatus.Question("Hangi API sürümü?"),
        parseStatus("Çok\nsatırlı\nyanıt\n\nocder-status: question: Hangi API sürümü?\n"),
    )

    @Test fun lastLineWins() = assertEquals(
        AgentStatus.Done,
        parseStatus("OCDER-STATUS: BLOCKED: önce\nsonra düzelttim\nOCDER-STATUS: DONE"),
    )

    @Test fun ignoresLinesInsideCodeFences() = assertNull(
        parseStatus("Örnek:\n```\nOCDER-STATUS: DONE\n```\nhenüz bitmedi"),
    )

    @Test fun missingIsNull() = assertNull(parseStatus("hiç durum yok"))

    @Test fun blockedWithoutReasonGetsDefault() =
        assertEquals(AgentStatus.Blocked("neden belirtilmedi"), parseStatus("OCDER-STATUS: BLOCKED"))

    @Test fun unknownKeywordIsNull() = assertNull(parseStatus("OCDER-STATUS: MAYBE"))
}
