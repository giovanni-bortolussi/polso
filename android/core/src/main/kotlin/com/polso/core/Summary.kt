package com.polso.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The short picture Claude gets with every message, before it looks anything up:
 * what data exists, the person's normal, the last two weeks day by day, the last 40 weeks one line each and the last 150 runs one line each.
 */
object Summary {
    private val en = Locale.ENGLISH
    private val long = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", en)

    fun build(db: Sql, today: LocalDate, recentDays: Int = 14, weeks: Int = 40, runs: Int = 150): String = buildString {
        appendLine("Today is ${today.format(long)} ($today).")
        appendLine()
        appendLine("WHAT DATA EXISTS")
        val cov = db.query("SELECT source, what, first_date, last_date, rows, note FROM coverage")
        if (cov.rows.all { (it[4] as Number).toLong() == 0L }) appendLine("Nothing yet: neither WHOOP nor Garmin has been synced.")
        cov.rows.forEach { r ->
            val n = (r[4] as Number).toLong()
            appendLine("- ${r[0]} ${r[1]}: " + (if (n == 0L) "none" else "$n, from ${r[2]} to ${r[3]}") + (r[5]?.let { ". $it" } ?: ""))
        }
        appendLine()
        val normal = db.query("SELECT metric, low, high, days FROM normal")
        if (normal.rows.isNotEmpty()) {
            appendLine("THE PERSON'S NORMAL (last 28 days, usual range)")
            normal.rows.forEach { r -> appendLine("- ${r[0]}: ${fmt(r[0] as String, r[1])} to ${fmt(r[0] as String, r[2])} (${r[3]} days)") }
            appendLine()
        }
        val from = today.minusDays(recentDays.toLong() - 1).toString()
        appendLine("LAST $recentDays DAYS (empty = not measured; sleep as h:mm)")
        appendLine("date | sleep | deep | rem | hrv_ms | resting_hr_bpm | breathing_rpm | recovery_pct | strain | workouts")
        val wk = db.query("SELECT date, type, distance_km, moving_min, pace_sec_per_km, hr_avg_bpm, effect_label, strain, climb_m FROM workout WHERE date >= ? ORDER BY start_local", listOf(from))
            .rows.groupBy { it[0] as String }
        val days = db.query("""SELECT c.date, d.sleep_min, d.deep_min, d.rem_min, d.hrv_ms, d.resting_hr_bpm, d.breathing_rpm, d.recovery_pct, d.strain
            FROM calendar c LEFT JOIN day d ON d.date = c.date WHERE c.date >= ? ORDER BY c.date""", listOf(from))
        days.rows.forEach { r ->
            val w = wk[r[0]].orEmpty().joinToString("; ") { workout(it) }
            appendLine(listOf(r[0], hm(r[1]), hm(r[2]), hm(r[3]), Query.cell(r[4]), Query.cell(r[5]), Query.cell(r[6]), Query.cell(r[7]), Query.cell(r[8]), w).joinToString(" | "))
        }
        if (days.rows.isEmpty()) appendLine("(no data in these days)")
        appendLine()
        val weekRows = part(this, "week by week") { db.query("""SELECT week_start, runs, run_km, longest_run_km, run_pace_sec_per_km, run_hr_avg_bpm, hard_min, nights, sleep_avg_min, hrv_avg_ms, resting_hr_avg_bpm, recovery_avg_pct, strain_avg
            FROM week ORDER BY week_start DESC LIMIT $weeks""").rows.reversed() }.orEmpty()
        if (weekRows.isNotEmpty()) {
            appendLine("WEEK BY WEEK (weeks start on Monday; the last line is the week still running)")
            appendLine("week_start | runs | run_km | longest_km | run_pace | run_hr | hard_min | nights | sleep_avg | hrv_avg | resting_hr_avg | recovery_avg | strain_avg")
            weekRows.forEach { r ->
                appendLine(listOf(r[0], Query.cell(r[1]), Query.cell(r[2]), Query.cell(r[3]), pace(r[4]), Query.cell(r[5]), Query.cell(r[6]), Query.cell(r[7]), hm(r[8]),
                    Query.cell(r[9]), Query.cell(r[10]), Query.cell(r[11]), Query.cell(r[12])).joinToString(" | "))
            }
            appendLine()
        }
        val runRows = part(this, "every run") {
            db.query("SELECT id, date, weekday, distance_km, pace_sec_per_km, hr_avg_bpm, effect_label, climb_m, has_km, feels_like_c FROM run ORDER BY start_local DESC LIMIT $runs").rows.reversed()
        }.orEmpty()
        if (runRows.isNotEmpty()) {
            appendLine("EVERY RUN (id is workout.id; detail = km splits and samples can be looked up)")
            appendLine("id | date | weekday | km | pace | hr_avg | kind | climb_m | detail | feels_like_c")
            runRows.forEach { r ->
                appendLine(listOf(r[0], r[1], r[2], Query.cell(r[3]), pace(r[4]), Query.cell(r[5]), r[6] ?: "", Query.cell(r[7]), if ((r[8] as Number).toInt() == 1) "yes" else "", Query.cell(r[9])).joinToString(" | "))
            }
        }
    }.trim()

    /**
     * One part of the summary that is allowed to fail: if its query is too slow or breaks, Claude is told that part is
     * missing (and can look it up itself) instead of the whole message or morning note failing.
     */
    private fun <T> part(sb: StringBuilder, name: String, block: () -> T): T? = try { block() } catch (e: Exception) {
        sb.appendLine("(The $name part could not be read this time: ${(e.message ?: "error").lines().first().take(120)} Look it up with the query tool if you need it.)")
        sb.appendLine()
        null
    }

    private fun workout(r: List<Any?>): String = listOfNotNull(
        r[1] as String, (r[2] as? Number)?.let { "%.1f km".format(en, it.toDouble()) }, (r[3] as? Number)?.let { "${Math.round(it.toDouble())} min" },
        r[4]?.let { pace(it) + "/km" }, r[5]?.let { "hr $it" }, r[6] as? String, r[7]?.let { "strain ${Query.cell(it)}" }, (r[8] as? Number)?.takeIf { it.toInt() >= 50 }?.let { "climb ${it} m" },
    ).joinToString(" ")

    /** Minutes as h:mm. */
    fun hm(v: Any?): String = (v as? Number)?.let { val m = Math.round(it.toDouble()); "${m / 60}:${"%02d".format(m % 60)}" } ?: ""
    /** Seconds per km as m:ss. */
    fun pace(v: Any?): String = (v as? Number)?.let { val s = Math.round(it.toDouble()); "${s / 60}:${"%02d".format(s % 60)}" } ?: ""
    private fun fmt(metric: String, v: Any?): String = if (metric.endsWith("_min")) hm(v) else Query.cell(v)
}
