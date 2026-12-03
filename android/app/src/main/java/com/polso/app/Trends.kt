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
    DEEP_SLEEP("Deep sleep", false, "WHOOP"),
    HRV("HRV", false, "WHOOP"),
    PACE("Run pace", true, "Garmin"),
    EFFICIENCY("Run efficiency", false, "Garmin"),
    VO2MAX("VO2max", false, "Garmin"),
    WEIGHT("Weight", false, "Feelfit");

    val metric: Metric? get() = when (this) {
        SLEEP -> Metric.SLEEP; RESTING_HR -> Metric.RESTING_HR; BREATHING -> Metric.BREATHING; OXYGEN -> Metric.OXYGEN
        DEEP_SLEEP -> Metric.DEEP_SLEEP; HRV -> Metric.HRV; else -> null
    }

    /** The value for one day (pace = average of that day's runs, in seconds per km). */
    fun of(d: Day): Double? = metric?.of(d) ?: when (this) {
        PACE -> d.workouts.filter { (it.km ?: 0.0) >= 1.0 }.mapNotNull { it.paceSec }.takeIf { it.isNotEmpty() }?.average()
        EFFICIENCY -> d.workouts.mapNotNull { it.metresPerBeat }.takeIf { it.isNotEmpty() }?.average()
        VO2MAX -> d.workouts.mapNotNull { it.vo2max }.maxOrNull()
        WEIGHT -> d.weightKg
        else -> null
    }

    fun format(v: Double): String = metric?.format(v) ?: when (this) {
        PACE -> v.roundToInt().let { "${it / 60}:${"%02d".format(it % 60)} /km" }
        WEIGHT -> "%.1f kg".format(Locale.ENGLISH, v)
        EFFICIENCY -> "%.2f m/beat".format(Locale.ENGLISH, v)
        VO2MAX -> "%.0f".format(Locale.ENGLISH, v)
        else -> "%.1f".format(Locale.ENGLISH, v)
    }

    /** What the number is, in plain words. */
    val means: String get() = metric?.means ?: when (this) {
        PACE -> "The average pace of that day's runs, in minutes per km. A lower number is faster."
        EFFICIENCY -> "How many metres you run for each heartbeat, from pace and average heart rate. It goes up as you get fitter: the same pace at a lower heart rate."
        VO2MAX -> "Garmin's estimate of how much oxygen your body can use when running hard. It moves slowly; a rise of 1 or 2 is real progress."
        WEIGHT -> "Your weight from your scale, averaged over the day."
        else -> ""
    }

    /** Where one day's value came from: WHOOP's API or Health Connect. */
    fun sourceOf(d: Day): String? = metric?.sourceOf(d) ?: when (this) {
        PACE -> d.workouts.filter { (it.km ?: 0.0) >= 1.0 && it.paceSec != null }.takeIf { it.isNotEmpty() }
            ?.let { l -> if (l.all { it.app == SOURCE_WHOOP }) SOURCE_WHOOP else if (l.any { it.viaApi }) SOURCE_GARMIN else SOURCE_HC }
        EFFICIENCY, VO2MAX -> of(d)?.let { SOURCE_GARMIN }
        WEIGHT -> d.weightKg?.let { SOURCE_HC }
        else -> null
    }

    /** Every source among these days, newest first: one tag, or two when WHOOP's API and Health Connect both fed the chart. */
    fun sources(days: List<Day>): List<String> = days.reversed().mapNotNull { sourceOf(it) }.distinct().ifEmpty { listOf(SOURCE_HC) }

    /** Shown in hours and minutes. */
    val isDuration: Boolean get() = this == SLEEP || this == DEEP_SLEEP

    /** Good, or worth watching, against your normal. */
    fun status(v: Double?, n: Normal?): Status {
        if (v == null || n == null) return Status.UNKNOWN
        if (v in n.low..n.high || this == WEIGHT) return Status.GOOD
        val better = if (lowerIsBetter) v < n.low else v > n.high
        return if (better) Status.GOOD else Status.WATCH
    }

    /** Which way it moved, in plain words. */
    fun word(up: Boolean): String = when (this) {
        SLEEP, DEEP_SLEEP -> if (up) "Longer" else "Shorter"
        PACE -> if (up) "Slower" else "Faster"
        else -> if (up) "Higher" else "Lower"
    }

    private val minSpread: Double get() = when (this) {
        SLEEP -> 20.0; RESTING_HR -> 1.5; BREATHING -> 0.3; OXYGEN -> 0.5; PACE -> 10.0; EFFICIENCY -> 0.03; VO2MAX -> 1.0; WEIGHT -> 0.5; DEEP_SLEEP -> 10.0; HRV -> 3.0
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

/** One series as charted: daily values over the last [Trends.DAYS] days, or 7-day averages over [Trends.WEEKS] weeks (oldest first). */
data class Trend(
    val series: Series,
    /** The chart's points, oldest first: days or weeks, see [Trends.DAILY]. */
    val weeks: List<Double?>,
    val normal: Normal?,
    /** True when it left your normal or kept moving one way for 3 weeks. */
    val moving: Boolean,
    /** Positive = went up. */
    val up: Boolean,
    /** Higher = more worth showing first. */
    val score: Double,
) {
    /** The latest point with a value: a run-pace chart on a day without a run still shows the last run. */
    val last: Double? get() = weeks.lastOrNull { it != null }
    /** Moved in the good direction. */
    val good: Boolean get() = up != series.lowerIsBetter
}

/** How a line is going, for its colour: the good way (green), flat (grey) or the bad way (red). */
enum class Tone { GOOD, FLAT, BAD }

val Trend.tone: Tone get() {
    if (series == Series.WEIGHT) return Tone.FLAT
    if (moving) return if (good) Tone.GOOD else Tone.BAD
    val width = normal?.let { it.high - it.low } ?: return Tone.FLAT
    val drift = Trends.drift(weeks) ?: return Tone.FLAT
    if (abs(drift) < width * 0.25) return Tone.FLAT
    return if ((drift > 0) != series.lowerIsBetter) Tone.GOOD else Tone.BAD
}

object Trends {
    const val WEEKS = 8
    const val DAYS = 14

    /**
     * True: the charts show one point a day over the last [DAYS] days, for while there are only a few weeks of data.
     * False: one 7-day average a week over the last [WEEKS] weeks.
     */
    const val DAILY = true

    /** The words around the charts, to match. */
    val RANGE = if (DAILY) "Last $DAYS days" else "Last $WEEKS weeks"
    val FROM = if (DAILY) "$DAYS days ago" else "$WEEKS weeks ago"
    val TO = if (DAILY) "Today" else "This week"

    /** The points a chart shows for [s], oldest first. */
    fun points(days: List<Day>, s: Series, today: LocalDate): List<Double?> = if (DAILY) daily(days, s, today) else weekly(days, s, today)

    /** One value a day for the last [n] days, ending today. A day with no data is null. */
    fun daily(days: List<Day>, s: Series, today: LocalDate, n: Int = DAYS): List<Double?> {
        val byDate = days.associateBy { it.date }
        return (n - 1 downTo 0).map { k -> byDate[today.minusDays(k.toLong())]?.let { s.of(it) } }
    }

    /**
     * How far the line moved lately. Weekly: the last 4 weeks, first to last.
     * Daily, where single days are noisy: the average of the last 4 days with data minus the 4 before them.
     */
    fun drift(points: List<Double?>): Double? {
        val v = points.filterNotNull()
        if (DAILY) {
            if (v.size < 6) return null
            val recent = v.takeLast(4); val before = v.dropLast(4).takeLast(4)
            return recent.average() - before.average()
        }
        val tail = v.takeLast(4)
        return if (tail.size >= 2) tail.last() - tail.first() else null
    }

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
        val w = points(days, s, today)
        if (w.count { it != null } < 2) return@mapNotNull null
        val n = s.normal(days, today)
        val last = w.last() ?: w.filterNotNull().last()
        val width = n?.let { (it.high - it.low).coerceAtLeast(0.001) } ?: (abs(last) * 0.05).coerceAtLeast(0.001)
        val mid = n?.let { (it.low + it.high) / 2 } ?: w.filterNotNull().average()
        val outside = n != null && (last < n.low || last > n.high)
        // Weekly: three weeks in a row going the same way, by a real amount. Daily: the last days clearly apart from the days before.
        val tail = w.takeLast(4).filterNotNull()
        val steps = tail.zipWithNext { a, b -> b - a }
        val oneWay = DAILY || (steps.size >= 3 && (steps.all { it > 0 } || steps.all { it < 0 }))
        val drift = drift(w) ?: 0.0
        val drifting = oneWay && abs(drift) > width * (if (DAILY) 0.6 else 0.4)
        val up = if (outside) last > mid else drift > 0
        val score = abs(last - mid) / width + (if (drifting) abs(drift) / width else 0.0)
        Trend(s, w, n, outside || drifting, up, score)
    }.sortedByDescending { it.score }

    /** Short text for Claude: what the charts show, so it can talk about trends and pick a chart. */
    fun forClaude(days: List<Day>, today: LocalDate): String = buildString {
        appendLine(if (DAILY) "Daily values for the last $DAYS days (oldest first, the last is today, – = no data):"
            else "Weekly averages for the last $WEEKS weeks (7-day windows ending today, oldest first, – = no data):")
        all(days, today).forEach { t ->
            appendLine("- ${t.series.name} (${t.series.title}): " + t.weeks.joinToString(", ") { it?.let { v -> t.series.format(v) } ?: "–" } +
                (t.normal?.let { n -> ". Normal ${t.series.format(n.low)}–${t.series.format(n.high)}" } ?: "") +
                if (t.moving) ". MOVING: ${t.series.word(t.up).lowercase()}" else ". steady")
        }
        appendLine("- KM (km run per calendar week, Monday to Sunday, the last one is this week so far): " +
            GoalMath.weeklyKm(days, today).joinToString(", ") { "%.1f".format(Locale.ENGLISH, it.second) })
    }.trim()
}
