package com.polso.app

import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/* ---------------- trends: what is moving, worked out on this phone ---------------- */

/** Every line Polso can chart over weeks. The name is also the key Claude uses for charts and "why" chips. */
enum class Series(val title: String, val lowerIsBetter: Boolean, val source: String) {
    SLEEP("Sleep", false, "WHOOP"),
    RESTING_HR("Resting heart rate", true, "WHOOP"),
    BREATHING("Breathing rate", true, "WHOOP"),
    OXYGEN("Blood oxygen", false, "WHOOP"),
    PACE("Run pace", true, "Garmin"),
    WEIGHT("Weight", false, "Feelfit");

    val metric: Metric? get() = when (this) {
        SLEEP -> Metric.SLEEP; RESTING_HR -> Metric.RESTING_HR; BREATHING -> Metric.BREATHING; OXYGEN -> Metric.OXYGEN; else -> null
    }

    /** The value for one day (pace = average of that day's runs, in seconds per km). */
    fun of(d: Day): Double? = metric?.of(d) ?: when (this) {
        PACE -> d.workouts.filter { (it.km ?: 0.0) >= 1.0 }.mapNotNull { it.paceSec }.takeIf { it.isNotEmpty() }?.average()
        WEIGHT -> d.weightKg
        else -> null
    }

    fun format(v: Double): String = metric?.format(v) ?: when (this) {
        PACE -> v.roundToInt().let { "${it / 60}:${"%02d".format(it % 60)} /km" }
        WEIGHT -> "%.1f kg".format(Locale.ENGLISH, v)
        else -> "%.1f".format(Locale.ENGLISH, v)
    }

    /** What the number is, in plain words. */
    val means: String get() = metric?.means ?: when (this) {
        PACE -> "The average pace of that day's runs, in minutes per km. A lower number is faster."
        WEIGHT -> "Your weight from your scale, averaged over the day."
        else -> ""
    }

    /** Good, or worth watching, against your normal. */
    fun status(v: Double?, n: Normal?): Status {
        if (v == null || n == null) return Status.UNKNOWN
        if (v in n.low..n.high || this == WEIGHT) return Status.GOOD
        val better = if (lowerIsBetter) v < n.low else v > n.high
        return if (better) Status.GOOD else Status.WATCH
    }

    /** Which way it moved, in plain words. */
    fun word(up: Boolean): String = when (this) {
        SLEEP -> if (up) "Longer" else "Shorter"
        PACE -> if (up) "Slower" else "Faster"
        else -> if (up) "Higher" else "Lower"
    }

    private val minSpread: Double get() = when (this) {
        SLEEP -> 20.0; RESTING_HR -> 1.5; BREATHING -> 0.3; OXYGEN -> 0.5; PACE -> 10.0; WEIGHT -> 0.5
    }

    /** Your normal: average ± one spread over up to 30 earlier days with data (not today). */
    fun normal(days: List<Day>, today: LocalDate): Normal? {
        metric?.let { return HealthData.normal(days, it, today) }
        val vals = days.filter { it.date != today }.mapNotNull { of(it) }.takeLast(30)
        if (vals.size < 3) return null
        val mean = vals.average()
        val sd = sqrt(vals.sumOf { (it - mean) * (it - mean) } / vals.size).coerceAtLeast(minSpread)
        return Normal(mean - sd, mean + sd, vals.size)
    }
}

/** One series over the last [WEEKS] weeks, as 7-day averages ending today (oldest first). */
data class Trend(
    val series: Series,
    val weeks: List<Double?>,
    val normal: Normal?,
    /** True when it left your normal or kept moving one way for 3 weeks. */
    val moving: Boolean,
    /** Positive = went up. */
    val up: Boolean,
    /** Higher = more worth showing first. */
    val score: Double,
) {
    val last: Double? get() = weeks.lastOrNull()
    /** Moved in the good direction. */
    val good: Boolean get() = up != series.lowerIsBetter
}

/** How a line is going, for its colour: the good way (green), flat (grey) or the bad way (red). */
enum class Tone { GOOD, FLAT, BAD }

val Trend.tone: Tone get() {
    if (series == Series.WEIGHT) return Tone.FLAT
    if (moving) return if (good) Tone.GOOD else Tone.BAD
    val tail = weeks.takeLast(4).filterNotNull()
    val width = normal?.let { it.high - it.low } ?: return Tone.FLAT
    if (tail.size < 2) return Tone.FLAT
    val drift = tail.last() - tail.first()
    if (abs(drift) < width * 0.25) return Tone.FLAT
    return if ((drift > 0) != series.lowerIsBetter) Tone.GOOD else Tone.BAD
}

object Trends {
    const val WEEKS = 8

    /** 7-day averages for the last [n] weeks, ending today. A week with no data is null. */
    fun weekly(days: List<Day>, s: Series, today: LocalDate, n: Int = WEEKS): List<Double?> = (n - 1 downTo 0).map { w ->
        val end = today.minusDays(7L * w); val start = end.minusDays(6)
        days.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }.mapNotNull { s.of(it) }.takeIf { it.isNotEmpty() }?.average()
    }

    /** Km run in each of the last [n] 7-day windows ending today (oldest first). */
    fun weeklyRunKm(days: List<Day>, today: LocalDate, n: Int = WEEKS): List<Double> = (n - 1 downTo 0).map { w ->
        val end = today.minusDays(7L * w); val start = end.minusDays(6)
        days.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }.flatMap { it.workouts }.filter { (it.km ?: 0.0) >= 1.0 }.sumOf { it.km ?: 0.0 }
    }

    fun all(days: List<Day>, today: LocalDate): List<Trend> = Series.entries.mapNotNull { s ->
        val w = weekly(days, s, today)
        if (w.count { it != null } < 2) return@mapNotNull null
        val n = s.normal(days, today)
        val last = w.last() ?: w.filterNotNull().last()
        val width = n?.let { (it.high - it.low).coerceAtLeast(0.001) } ?: (abs(last) * 0.05).coerceAtLeast(0.001)
        val mid = n?.let { (it.low + it.high) / 2 } ?: w.filterNotNull().average()
        val outside = n != null && (last < n.low || last > n.high)
        // Three weeks in a row going the same way, by a real amount.
        val tail = w.takeLast(4).filterNotNull()
        val steps = tail.zipWithNext { a, b -> b - a }
        val oneWay = steps.size >= 3 && (steps.all { it > 0 } || steps.all { it < 0 })
        val drift = if (tail.size >= 2) tail.last() - tail.first() else 0.0
        val drifting = oneWay && abs(drift) > width * 0.4
        val up = if (outside) last > mid else drift > 0
        val score = abs(last - mid) / width + (if (drifting) abs(drift) / width else 0.0)
        Trend(s, w, n, outside || drifting, up, score)
    }.sortedByDescending { it.score }

    /** Short text for Claude: the weekly averages, so it can talk about trends and pick a chart. */
    fun forClaude(days: List<Day>, today: LocalDate): String = buildString {
        appendLine("Weekly averages for the last $WEEKS weeks (7-day windows ending today, oldest first, – = no data):")
        all(days, today).forEach { t ->
            appendLine("- ${t.series.name} (${t.series.title}): " + t.weeks.joinToString(", ") { it?.let { v -> t.series.format(v) } ?: "–" } +
                (t.normal?.let { n -> ". Normal ${t.series.format(n.low)}–${t.series.format(n.high)}" } ?: "") +
                if (t.moving) ". MOVING: ${t.series.word(t.up).lowercase()}" else ". steady")
        }
        appendLine("- KM (km run per calendar week, Monday to Sunday, the last one is this week so far): " +
            GoalMath.weeklyKm(days, today).joinToString(", ") { "%.1f".format(Locale.ENGLISH, it.second) })
    }.trim()
}
