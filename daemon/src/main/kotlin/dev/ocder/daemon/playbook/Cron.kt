package dev.ocder.daemon.playbook

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * 2.15 Saat tetikleyicisi: 5 alanlı cron (dakika saat gün ay haftagünü), telefonun saat diliminde.
 * Desteklenen: `*`, `a`, `a-b`, yıldız-bölü-n adımı, `a-b/n`, virgüllü listeler. Haftagünü 0-7 (0 ve 7 pazar).
 * Gün ve haftagünü ikisi de kısıtlıysa klasik cron gibi biri eşleşmesi yeter.
 */
class Cron private constructor(
    private val minutes: Set<Int>,
    private val hours: Set<Int>,
    private val days: Set<Int>,
    private val months: Set<Int>,
    private val weekdays: Set<Int>,
    private val dayStar: Boolean,
    private val weekdayStar: Boolean,
) {
    private fun dayMatches(t: LocalDateTime): Boolean {
        val dom = t.dayOfMonth in days
        val dow = (t.dayOfWeek.value % 7) in weekdays
        return when {
            dayStar && weekdayStar -> true
            dayStar -> dow
            weekdayStar -> dom
            else -> dom || dow
        }
    }

    /** [after]'dan kesin sonraki ilk tetik anı; 5 yıl içinde yoksa null. Yaz saati boşluğundaki anlar atlanır. */
    fun next(after: ZonedDateTime): ZonedDateTime? {
        val zone: ZoneId = after.zone
        var t = after.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
        val limit = t.plusYears(5)
        while (t.isBefore(limit)) {
            when {
                t.monthValue !in months -> t = t.withDayOfMonth(1).toLocalDate().atStartOfDay().plusMonths(1)
                !dayMatches(t) -> t = t.toLocalDate().plusDays(1).atStartOfDay()
                t.hour !in hours -> t = t.truncatedTo(ChronoUnit.HOURS).plusHours(1)
                t.minute !in minutes -> t = t.plusMinutes(1)
                else -> {
                    val z = ZonedDateTime.ofLocal(t, zone, null)
                    if (z.toLocalDateTime() == t && z.isAfter(after)) return z
                    t = t.plusMinutes(1)
                }
            }
        }
        return null
    }

    /** 2.19 Uykudayken kaçan tetik: [lastCheck] ile [now] arasında en az bir tetik var mı? */
    fun missedBetween(lastCheck: ZonedDateTime, now: ZonedDateTime): Boolean =
        next(lastCheck)?.let { !it.isAfter(now) } ?: false

    companion object {
        fun parse(expr: String): Cron {
            val f = expr.trim().split(Regex("\\s+"))
            require(f.size == 5) { "cron 5 alan olmalı" }
            val wd = field(f[4], 0, 7).map { it % 7 }.toSet()
            return Cron(
                field(f[0], 0, 59), field(f[1], 0, 23), field(f[2], 1, 31), field(f[3], 1, 12), wd,
                dayStar = f[2] == "*", weekdayStar = f[4] == "*",
            )
        }

        private fun field(s: String, min: Int, max: Int): Set<Int> = s.split(',').flatMap { part ->
            val (range, step) = part.split('/').let { p ->
                require(p.size <= 2) { "geçersiz cron alanı: $part" }
                p[0] to (p.getOrNull(1)?.toIntOrNull() ?: if (p.size == 2) error("geçersiz adım: $part") else 1)
            }
            require(step >= 1) { "geçersiz adım: $part" }
            val (lo, hi) = when {
                range == "*" -> min to max
                '-' in range -> range.split('-').let { (a, b) -> num(a) to num(b) }
                else -> num(range).let { if (part.contains('/')) it to max else it to it }
            }
            require(lo in min..max && hi in min..max && lo <= hi) { "aralık dışı: $part" }
            (lo..hi step step).toList()
        }.toSet()

        private fun num(s: String) = requireNotNull(s.toIntOrNull()) { "sayı değil: $s" }
    }
}
