package dev.ocder.daemon.playbook

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CronTest {
    private val ist = ZoneId.of("Europe/Istanbul")
    private fun at(s: String, z: ZoneId = ist) = ZonedDateTime.of(java.time.LocalDateTime.parse(s), z)

    @Test fun nightlyAtTwo() {
        val c = Cron.parse("0 2 * * *")
        assertEquals(at("2026-12-17T02:00"), c.next(at("2026-12-16T21:30")))
        assertEquals(at("2026-12-18T02:00"), c.next(at("2026-12-17T02:00")))
    }

    @Test fun stepsListsAndWeekdays() {
        assertEquals(at("2026-12-16T21:45"), Cron.parse("*/15 * * * *").next(at("2026-12-16T21:31")))
        // 2026-12-18 cuma (5); pazartesi-cuma 09:00 ve 18:00
        val c = Cron.parse("0 9,18 * * 1-5")
        assertEquals(at("2026-12-18T18:00"), c.next(at("2026-12-18T09:00")))
        assertEquals(at("2026-12-21T09:00"), c.next(at("2026-12-18T18:00")))
        assertEquals(at("2026-12-20T10:00"), Cron.parse("0 10 * * 7").next(at("2026-12-18T00:00")))
    }

    @Test fun dayOfMonthOrWeekdayAndLeapDay() {
        assertEquals(at("2028-02-29T00:00"), Cron.parse("0 0 29 2 *").next(at("2026-03-01T00:00")))
        // ayın 1'i YA DA pazartesi
        assertEquals(at("2026-12-21T00:00"), Cron.parse("0 0 1 * 1").next(at("2026-12-16T00:00")))
    }

    @Test fun skipsDstGap() {
        val ny = ZoneId.of("America/New_York")
        // 2027-03-14 02:30 New York'ta yok
        assertEquals(at("2027-03-15T02:30", ny), Cron.parse("30 2 * * *").next(at("2027-03-14T00:00", ny)))
    }

    @Test fun missedTriggerAndValidation() {
        val c = Cron.parse("0 2 * * *")
        assertTrue(c.missedBetween(at("2026-12-16T23:00"), at("2026-12-17T07:00")))
        assertFalse(c.missedBetween(at("2026-12-17T03:00"), at("2026-12-17T07:00")))
        listOf("* * * *", "60 * * * *", "*/0 * * * *", "5-1 * * * *", "a * * * *").forEach {
            assertFailsWith<IllegalArgumentException>(it) { Cron.parse(it) }
        }
    }
}
