package com.polso.app

import com.polso.feature.polso.R

import com.polso.ui.*

import androidx.core.content.edit
import android.content.Context
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/* ---------------- one goal, kept on this phone ---------------- */

enum class GoalType(val title: String) { RACE("Race time"), WEEKLY_KM("Weekly km"), PACE("Pace"), OTHER("Other") }

data class Goal(
    val type: GoalType,
    val km: Double? = null,        // race distance, or km per week
    val seconds: Int? = null,      // race target time, or pace target per km
    val date: LocalDate? = null,   // race date
    val note: String = "",         // in the user's own words
)

object Goals {
    private const val PREFS = "polso_goal"

    fun load(c: Context): Goal? {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("goal", null) ?: return null
        return try {
            val o = JSONObject(raw)
            Goal(
                GoalType.valueOf(o.getString("type")),
                o.optDouble("km").takeIf { !it.isNaN() },
                if (o.has("seconds")) o.getInt("seconds") else null,
                o.optString("date").takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) },
                o.optString("note"),
            )
        } catch (_: Exception) { null }
    }

    fun save(c: Context, g: Goal?) {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (g == null) { p.edit { remove("goal") }; return }
        val o = JSONObject().put("type", g.type.name).put("note", g.note)
        g.km?.let { o.put("km", it) }; g.seconds?.let { o.put("seconds", it) }; g.date?.let { o.put("date", it.toString()) }
        p.edit { putString("goal", o.toString()) }
    }

    /**
     * Your goals now live as notes in the "Goals" group of Settings › What the coach remembers, in your own words and for any sport.
     * These are the notes the coach plans for.
     */
    fun notes(c: Context): List<Fact> = Facts.all(c).filter { MemoryGroups.of(it) == MemoryGroup.GOALS }

    /** Once: a goal set on the old Settings › Goal page becomes a Goals note ("from Settings"), and the old goal is cleared. */
    fun migrate(c: Context) {
        val g = load(c) ?: return
        val text = listOf(g.title(), g.note).filter { it.isNotBlank() }.distinct().joinToString(". ")
        Facts.add(c, text, FactSource.SETTINGS, group = MemoryGroup.GOALS.name)
        save(c, null)
    }
}

/* ---------------- formatting ---------------- */

fun hms(sec: Int): String = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
fun paceText(secPerKm: Int) = "%d:%02d /km".format(secPerKm / 60, secPerKm % 60)
fun kmText(km: Double) = if (km >= 10) "%.0f km".format(Locale.ENGLISH, km) else "%.1f km".format(Locale.ENGLISH, km)

/** Parses "1:59:59", "59:30" or "5:41" into seconds. */
fun parseTime(s: String): Int? {
    val parts = s.trim().split(':').map { it.trim().toIntOrNull() ?: return null }
    return when (parts.size) {
        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        2 -> parts[0] * 60 + parts[1]
        else -> null
    }?.takeIf { it > 0 }
}

/** A race's name: in the phone's language with [c], in English (for the coach) without. */
fun raceName(km: Double, c: Context? = null): String = when {
    kotlin.math.abs(km - 5.0) < 0.1 -> "5 km"
    kotlin.math.abs(km - 10.0) < 0.1 -> "10 km"
    kotlin.math.abs(km - 21.0975) < 0.1 -> c?.getString(R.string.race_half) ?: "Half marathon"
    kotlin.math.abs(km - 42.195) < 0.1 -> c?.getString(R.string.race_full) ?: "Marathon"
    else -> c?.getString(R.string.race_km, kmText(km)) ?: (kmText(km) + " race")
}

/** The goal in one line: in the phone's language with [c], in English (for the coach) without. */
fun Goal.title(c: Context? = null): String = when (type) {
    GoalType.RACE -> c?.getString(R.string.goal_title_race, raceName(km ?: 0.0, c), hms(seconds ?: 0)) ?: "${raceName(km ?: 0.0)} under ${hms(seconds ?: 0)}"
    GoalType.WEEKLY_KM -> c?.getString(R.string.goal_title_weekly, kmText(km ?: 0.0)) ?: "Run ${kmText(km ?: 0.0)} every week"
    GoalType.PACE -> c?.getString(R.string.goal_title_pace, paceText(seconds ?: 0)) ?: "Run at ${paceText(seconds ?: 0)}"
    GoalType.OTHER -> note.ifBlank { c?.getString(R.string.goal_title_mine) ?: "My goal" }
}

/* ---------------- progress, worked out from your runs ---------------- */

/** One line of progress: a label, the value text and how far along (0..1, or null for no bar). */
data class Progress(val label: String, val value: String, val share: Double?)

data class GoalStatus(
    val goal: Goal,
    val subtitle: String,
    val progress: List<Progress>,
    /** Target km per week, for the chart's goal line. */
    val weeklyKm: Double?,
    /** Target pace in seconds per km, for the chart's goal line. */
    val paceSec: Int?,
    /** Plain text for Claude. */
    val forClaude: String,
)

object GoalMath {
    private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
    private val zone get() = ZoneId.systemDefault()

    /** Runs with a distance, newest last. */
    fun runs(days: List<Day>): List<Workout> = days.flatMap { it.workouts }.filter { (it.km ?: 0.0) >= 1.0 && it.paceSec != null }

    /** Km per week for the last [n] weeks (Monday to Sunday), oldest first; the last one is this week. */
    fun weeklyKm(days: List<Day>, today: LocalDate, n: Int = 8): List<Pair<LocalDate, Double>> {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val all = runs(days)
        return (n - 1 downTo 0).map { w ->
            val start = monday.minusWeeks(w.toLong())
            start to all.filter { val d = it.start.atZone(zone).toLocalDate(); !d.isBefore(start) && d.isBefore(start.plusDays(7)) }.sumOf { it.km ?: 0.0 }
        }
    }

    /** Riegel's formula: the time a run predicts for another distance. */
    fun riegel(sec: Long, km: Double, targetKm: Double) = (sec * (targetKm / km).pow(1.06)).roundToInt()

    /** Where you stand on [goal]. The labels are in the phone's language when [c] is given; [GoalStatus.forClaude] is always English. */
    fun status(goal: Goal, days: List<Day>, today: LocalDate, c: Context? = null): GoalStatus {
        fun t(id: Int, en: String, vararg a: Any): String = c?.getString(id, *a) ?: en
        val uiDay = DateTimeFormatter.ofPattern("EEE d MMM yyyy", if (c == null) Locale.ENGLISH else Locale.getDefault())
        val recent = runs(days).filter { it.start.atZone(zone).toLocalDate().isAfter(today.minusDays(42)) }
        val week = weeklyKm(days, today, 1).last().second
        val out = mutableListOf<Progress>()
        val claude = StringBuilder("Goal: ${goal.title()}")
        var weekly: Double? = null
        var pace: Int? = null
        var subtitle = ""

        when (goal.type) {
            GoalType.RACE -> {
                val dist = goal.km ?: 21.0975; val target = goal.seconds ?: 7200
                pace = (target / dist).roundToInt()
                weekly = (dist * 1.2).coerceIn(15.0, 60.0).let { (it / 5).roundToInt() * 5.0 }
                val weeks = goal.date?.let { ChronoUnit.WEEKS.between(today, it) }
                subtitle = listOfNotNull(goal.date?.let { t(R.string.gs_race_on, "Race on ${it.format(uiDay)}", it.format(uiDay)) }, t(R.string.gs_target_pace, "target pace ${paceText(pace)}", paceText(pace))).joinToString(" · ")
                goal.date?.let { claude.append(" on ${it.format(dayFmt)}" + (weeks?.let { w -> " ($w weeks left)" } ?: "")) }
                claude.append(".\nTarget pace ${paceText(pace)}.")
                val best = recent.filter { (it.km ?: 0.0) >= 3 }.minByOrNull { riegel(secs(it), it.km!!, dist) }
                if (best != null) {
                    val est = riegel(secs(best), best.km!!, dist)
                    out += Progress(t(R.string.gs_estimated, "Estimated time today"), hms(est), (target.toDouble() / est).coerceIn(0.0, 1.0))
                    claude.append("\nEstimated time today: ${hms(est)} (from the ${kmText(best.km)} run on ${best.start.atZone(zone).toLocalDate().format(dayFmt)}).")
                } else {
                    out += Progress(t(R.string.gs_estimated, "Estimated time today"), t(R.string.gs_needs_run, "needs a run of 3 km or more"), null)
                    claude.append("\nEstimated time today: no run of 3 km or more in the last 6 weeks.")
                }
                val longest = recent.maxOfOrNull { it.km ?: 0.0 } ?: 0.0
                out += Progress(t(R.string.gs_longest, "Longest run (6 weeks)"), t(R.string.gs_of, "${kmText(longest)} of ${kmText(dist)}", kmText(longest), kmText(dist)), longest / dist)
                claude.append("\nLongest run in the last 6 weeks: ${kmText(longest)} of ${kmText(dist)}.")
                out += Progress(t(R.string.gs_this_week, "This week"), t(R.string.gs_of, "${kmText(week)} of ${kmText(weekly)}", kmText(week), kmText(weekly)), week / weekly)
                claude.append("\nThis week so far: ${kmText(week)} (goal about ${kmText(weekly)} a week).")
                if (weeks != null) out += Progress(t(R.string.gs_weeks_left, "Weeks left"), "$weeks", null)
            }
            GoalType.WEEKLY_KM -> {
                weekly = goal.km ?: 25.0
                subtitle = t(R.string.gs_mon_sun, "Monday to Sunday")
                out += Progress(t(R.string.gs_this_week, "This week"), t(R.string.gs_of, "${kmText(week)} of ${kmText(weekly)}", kmText(week), kmText(weekly)), week / weekly)
                val past = weeklyKm(days, today, 5).dropLast(1)
                val hit = past.count { it.second >= weekly }
                out += Progress(t(R.string.gs_last4, "Last 4 weeks on target"), t(R.string.gs_of4, "$hit of 4", hit), hit / 4.0)
                claude.append(".\nThis week so far: ${kmText(week)} of ${kmText(weekly)}. Last 4 weeks: " +
                    past.joinToString(", ") { kmText(it.second) } + ".")
            }
            GoalType.PACE -> {
                pace = goal.seconds ?: 360
                subtitle = t(R.string.gs_avg_pace, "Average pace of your runs")
                val avg = recent.takeLast(5).mapNotNull { it.paceSec }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
                out += Progress(t(R.string.gs_last5, "Last 5 runs"), avg?.let { paceText(it) } ?: t(R.string.gs_no_runs, "no runs yet"), avg?.let { (pace.toDouble() / it).coerceIn(0.0, 1.0) })
                claude.append(".\nAverage pace of the last 5 runs: ${avg?.let { paceText(it) } ?: "no runs yet"}.")
            }
            GoalType.OTHER -> { claude.append(".") }
        }
        if (goal.note.isNotBlank() && goal.type != GoalType.OTHER) claude.append("\nIn their own words: \"${goal.note.trim()}\"")
        return GoalStatus(goal, subtitle, out, weekly, pace, claude.toString())
    }

    private fun secs(w: Workout): Long = java.time.Duration.between(w.start, w.end).seconds
}
