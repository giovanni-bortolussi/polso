package com.polso.core

import java.time.LocalDate
import java.time.ZoneId

/** How far back Polso keeps WHOOP, Garmin and weather data: everything from a fixed date, not a moving window. */
object History {
    val START: LocalDate = LocalDate.of(2025, 1, 1)

    /** The first moment kept, at midnight in [zone]. */
    fun startInstant(zone: ZoneId = ZoneId.systemDefault()) = START.atStartOfDay(zone).toInstant()

    /**
     * Stretches of at least [minDays] days with no date in [dates], longest first, as (first missing day, last missing day).
     * Only gaps between two measured days count: before the first and after the last one is not a gap.
     */
    fun gaps(dates: List<LocalDate>, minDays: Long = 14): List<Pair<LocalDate, LocalDate>> =
        dates.distinct().sorted().zipWithNext()
            .filter { (a, b) -> java.time.temporal.ChronoUnit.DAYS.between(a, b) - 1 >= minDays }
            .map { (a, b) -> a.plusDays(1) to b.minusDays(1) }
            .sortedByDescending { (a, b) -> java.time.temporal.ChronoUnit.DAYS.between(a, b) }
}
