package com.polso.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The short picture Claude gets with every message, before it looks anything up:
 * what data exists, how the body is responding (worked out here, the way WHOOP, Garmin and Oura do it: the last night and the
 * last 7 days against the person's own 30- and 90-day normal, this week's load against the last four, sleep against need,
 * the mornings after hard sessions), the last two weeks day by day, the last 12 weeks and the runs of the last 6 weeks.
 * Everything older stays in the database, for the query tool.
 */
object Summary {
    private val en = Locale.ENGLISH
    private val long = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", en)

    fun build(db: Sql, today: LocalDate, recentDays: Int = 14, weeks: Int = 12, runDays: Int = 42): String = buildString {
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
        part(this, "body response") { responding(db, today) }?.takeIf { it.isNotEmpty() }?.let { appendLine(it); appendLine() }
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
            appendLine("LAST $weeks WEEKS (weeks start on Monday; the last line is the week still running; older weeks and months: views week and month)")
            appendLine("week_start | runs | run_km | longest_km | run_pace | run_hr | hard_min | nights | sleep_avg | hrv_avg | resting_hr_avg | recovery_avg | strain_avg")
            weekRows.forEach { r ->
                appendLine(listOf(r[0], Query.cell(r[1]), Query.cell(r[2]), Query.cell(r[3]), pace(r[4]), Query.cell(r[5]), Query.cell(r[6]), Query.cell(r[7]), hm(r[8]),
                    Query.cell(r[9]), Query.cell(r[10]), Query.cell(r[11]), Query.cell(r[12])).joinToString(" | "))
            }
            appendLine()
        }
        val runRows = part(this, "recent runs") {
            db.query("SELECT id, date, weekday, distance_km, pace_sec_per_km, hr_avg_bpm, effect_label, climb_m, has_km, feels_like_c, hr_drift_pct FROM run WHERE date >= ? ORDER BY start_local",
                listOf(today.minusDays(runDays.toLong() - 1).toString())).rows
        }.orEmpty()
        val allRuns = part(this, "run count") { (db.query("SELECT count(*) FROM run").rows[0][0] as Number).toLong() } ?: 0L
        if (runRows.isNotEmpty()) {
            appendLine("RUNS OF THE LAST ${runDays / 7} WEEKS (id is workout.id; detail = km splits and samples can be looked up; ${allRuns - runRows.size} older runs are in view run)")
            appendLine("id | date | weekday | km | pace | hr_avg | kind | climb_m | detail | feels_like_c | hr_drift_pct")
            runRows.forEach { r ->
                appendLine(listOf(r[0], r[1], r[2], Query.cell(r[3]), pace(r[4]), Query.cell(r[5]), r[6] ?: "", Query.cell(r[7]), if ((r[8] as Number).toInt() == 1) "yes" else "", Query.cell(r[9]), Query.cell(r[10])).joinToString(" | "))
            }
        } else if (allRuns > 0) appendLine("NO RUNS IN THE LAST ${runDays / 7} WEEKS ($allRuns older runs are in view run)")
    }.trim()

    /* ---------------- how the body is responding ---------------- */

    /** The night numbers that are compared with the person's own normal. */
    private val nightMetrics = listOf("hrv_ms", "resting_hr_bpm", "breathing_rpm", "skin_temp_c", "sleep_min", "deep_min", "rem_min", "recovery_pct")

    private class Stat(val avg: Double, val sd: Double) { val low get() = avg - sd; val high get() = avg + sd }
    private fun stat(v: List<Double>, min: Int): Stat? = if (v.size < min) null else v.average().let { a -> Stat(a, kotlin.math.sqrt(v.sumOf { (it - a) * (it - a) } / v.size)) }
    private fun where(v: Double, s: Stat, part: Double = 1.0) = (s.sd * part + 1e-6).let { band -> when { v < s.avg - band -> "below"; v > s.avg + band -> "above"; else -> "inside" } }
    private fun num(metric: String, v: Double?): String = when { v == null -> ""; metric.endsWith("_min") -> hm(v); else -> (if (metric == "breathing_rpm") 100.0 else 10.0).let { p -> Query.cell(Math.round(v * p) / p) } }
    private fun signed(metric: String, d: Double): String = (if (d < 0) "-" else "+") + (if (metric.endsWith("_min")) hm(kotlin.math.abs(d)) else num(metric, kotlin.math.abs(d)))

    /**
     * The comparisons a recovery watch makes, done here so Claude does not have to do sums from raw rows:
     * each night number last night and over 7 days against the 30- and 90-day usual range, load of the last 7 days against the last 28,
     * sleep against need, the two mornings after each recent hard or long session, and easy-run efficiency.
     */
    private fun responding(db: Sql, today: LocalDate): String = buildString {
        val t = today.toString()
        fun ago(n: Long) = today.minusDays(n).toString()
        val rows = db.query("SELECT date, ${nightMetrics.joinToString()}, strain, sleep_need_min FROM day WHERE date >= ? AND date <= ? ORDER BY date", listOf(ago(90), t), 200).rows
        if (rows.size < 5) return@buildString
        val col = (nightMetrics + listOf("strain", "sleep_need_min")).withIndex().associate { it.value to it.index + 1 }
        fun vals(metric: String, from: String, to: String) = rows.filter { (it[0] as String) in from..to }.mapNotNull { (it[col.getValue(metric)] as? Number)?.toDouble() }
        fun on(metric: String, date: String) = (rows.firstOrNull { it[0] == date }?.get(col.getValue(metric)) as? Number)?.toDouble()
        val base = nightMetrics.associateWith { stat(vals(it, ago(30), ago(1)), 5) }

        appendLine("HOW THE BODY IS RESPONDING (worked out on the phone from the person's own data; start here)")
        appendLine("Usual = the middle range of the days before today (average minus and plus the usual spread). \"below/inside/above\" is against the 30-day usual; a 7-day average counts as shifted when it is more than half the spread away.")
        appendLine("metric | last_night | avg_7_days | usual_30_days | usual_90_days | last_night_is | 7_days_are")
        nightMetrics.forEach { m ->
            val s30 = base[m] ?: return@forEach
            val s90 = stat(vals(m, ago(90), ago(1)), 30)
            val last = on(m, t); val week = vals(m, ago(6), t).takeIf { it.size >= 3 }?.average()
            appendLine(listOf(m, num(m, last), num(m, week), "${num(m, s30.low)} to ${num(m, s30.high)}", s90?.let { "${num(m, it.low)} to ${num(m, it.high)}" } ?: "",
                last?.let { where(it, s30) } ?: "", week?.let { where(it, s30, 0.5) } ?: "").joinToString(" | "))
        }
        // Sleep against need, and the day's strain (to yesterday: today's is still growing).
        val need = rows.filter { (it[0] as String) >= ago(6) }.mapNotNull { r -> (r[col.getValue("sleep_min")] as? Number)?.toDouble()?.let { s -> (r[col.getValue("sleep_need_min")] as? Number)?.toDouble()?.let { s to it } } }
        if (need.size >= 3) {
            val slept = need.sumOf { it.first }; val needed = need.sumOf { it.second }
            appendLine("Sleep against need, last ${need.size} measured nights: slept ${hm(slept)} of ${hm(needed)} needed (${hm(kotlin.math.abs(needed - slept))} ${if (slept < needed) "short" else "over"}).")
        }
        val strainWeek = vals("strain", ago(7), ago(1)).takeIf { it.size >= 3 }?.average(); val strain30 = stat(vals("strain", ago(30), ago(1)), 5)
        if (strainWeek != null && strain30 != null)
            appendLine("WHOOP day strain: ${num("strain", strainWeek)} on average over the 7 days to yesterday; 30-day usual ${num("strain", strain30.low)} to ${num("strain", strain30.high)} (${where(strainWeek, strain30, 0.5)}).")

        // Load: the last 7 days against the average week of the last 28, the way watches compare acute with chronic load.
        val w = db.query("""SELECT date, type, distance_km, ${TrendCatalog.ZONE_LOAD}, hr_zone1_min IS NOT NULL, coalesce(hr_zone4_min, 0) + coalesce(hr_zone5_min, 0)
            FROM workout WHERE date >= ? AND date <= ?""", listOf(ago(27), t), 500).rows
        if (w.isNotEmpty()) {
            fun week(r: List<Any?>) = (r[0] as String) >= ago(6)
            fun n(r: List<Any?>, i: Int) = (r[i] as? Number)?.toDouble() ?: 0.0
            val zoned = w.filter { n(it, 4) == 1.0 }
            val acute = zoned.filter(::week).sumOf { n(it, 3) }; val chronic = zoned.sumOf { n(it, 3) } / 4
            val runs = w.filter { it[1] == "run" }
            appendLine("Training load (a minute in heart rate zone N counts N; all sports): ${Math.round(acute)} in the last 7 days against ${Math.round(chronic)} per week over the last 28 days" +
                (if (chronic >= 1) ", ratio ${"%.2f".format(en, acute / chronic)} (0.8 to 1.3 is steady building; above 1.5 is a jump; under 0.8 is easing off)." else "."))
            appendLine("Running: ${"%.1f".format(en, runs.filter(::week).sumOf { n(it, 2) })} km in the last 7 days against ${"%.1f".format(en, runs.sumOf { n(it, 2) } / 4)} km per week over the last 28 days. " +
                "Hard minutes (zones 4-5): ${Math.round(zoned.filter(::week).sumOf { n(it, 5) })} against ${Math.round(zoned.sumOf { n(it, 5) } / 4)} per week.")
        }

        // The two mornings after each recent hard or long session.
        val longKm = (db.query("SELECT avg(distance_km) FROM run WHERE date >= ? AND date <= ?", listOf(ago(90), t)).rows[0][0] as? Number)?.toDouble()?.times(1.5) ?: 1e9
        val hard = db.query("""SELECT w.date, w.weekday, w.type, w.distance_km, w.moving_min, w.pace_sec_per_km, w.hr_avg_bpm, w.effect_label, w.strain, w.climb_m
            FROM workout w WHERE w.date >= ? AND w.date < ? AND (${TrendCatalog.HARD} OR (w.type = 'run' AND w.distance_km >= ?)) ORDER BY w.start_local DESC""", listOf(ago(21), t, longKm)).rows
            .distinctBy { it[0] }.take(3)
        if (hard.isNotEmpty()) {
            appendLine("The mornings after the last hard or long sessions (difference from the 30-day average in brackets):")
            hard.forEach { r ->
                val d = LocalDate.parse(r[0] as String)
                fun morning(date: LocalDate, name: String, sleep: Boolean): String? {
                    if (date.isAfter(today)) return null
                    val bits = listOf("hrv_ms" to "hrv", "resting_hr_bpm" to "resting hr").mapNotNull { (m, label) ->
                        val v = on(m, date.toString()) ?: return@mapNotNull null
                        "$label ${num(m, v)}" + (base[m]?.let { " (${signed(m, v - it.avg)})" } ?: "")
                    } + listOfNotNull(on("recovery_pct", date.toString())?.let { "recovery ${Math.round(it)}%" }, on("sleep_min", date.toString())?.takeIf { sleep }?.let { "slept ${hm(it)}" })
                    return "$name: " + if (bits.isEmpty()) "not measured" else bits.joinToString(", ")
                }
                appendLine("- ${r[0]} ${r[1]} ${workout(r.drop(1).take(7))}. " + listOfNotNull(morning(d.plusDays(1), "next morning", true), morning(d.plusDays(2), "morning after that", false)).joinToString("; "))
            }
        }

        // Easy-run efficiency: metres per heartbeat, the last 4 weeks against the 8 before.
        val eff = db.query("SELECT w.date, w.m_per_beat FROM workout w WHERE w.type = 'run' AND w.m_per_beat IS NOT NULL AND w.date >= ? AND w.date <= ? AND NOT coalesce(${TrendCatalog.HARD}, 0)", listOf(ago(83), t), 500).rows
        val now = eff.filter { (it[0] as String) >= ago(27) }.map { (it[1] as Number).toDouble() }; val before = eff.filter { (it[0] as String) < ago(27) }.map { (it[1] as Number).toDouble() }
        if (now.size >= 3 && before.size >= 3)
            appendLine("Easy-run efficiency (metres per heartbeat; higher = fitter, lower when hot or tired): ${"%.2f".format(en, now.average())} over the last 4 weeks (${now.size} runs) against ${"%.2f".format(en, before.average())} over the 8 weeks before (${before.size} runs).")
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
        r[4]?.let { pace(it) + "/km" }, r[5]?.let { "hr $it" }, r[6] as? String, r.getOrNull(7)?.let { "strain ${Query.cell(it)}" }, (r.getOrNull(8) as? Number)?.takeIf { it.toInt() >= 50 }?.let { "climb ${it} m" },
    ).joinToString(" ")

    /** Minutes as h:mm. */
    fun hm(v: Any?): String = (v as? Number)?.let { val m = Math.round(it.toDouble()); "${m / 60}:${"%02d".format(m % 60)}" } ?: ""
    /** Seconds per km as m:ss. */
    fun pace(v: Any?): String = (v as? Number)?.let { val s = Math.round(it.toDouble()); "${s / 60}:${"%02d".format(s % 60)}" } ?: ""
}
