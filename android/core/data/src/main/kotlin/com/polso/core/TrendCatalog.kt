package com.polso.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Every line the Trends tab can draw, read straight from the clean tables, so anything the coach can query can also be a trend.
 * Each trend is one SQL query that gives (date, value) rows, or for a weekly trend the rows that one 7-day window adds up.
 */
object TrendCatalog {

    enum class Group(val title: String) {
        SLEEP("Sleep · WHOOP"), BODY("Body · WHOOP"), DAY("Day · WHOOP"), RUN("Running · Garmin"),
        RUN_FORM("Running form · Garmin"), TRAINING("All training"), BOTH("WHOOP + Garmin"),
    }

    /** How a value is written. */
    enum class Fmt { HOURS, MIN, PACE, CLOCK, INT, ONE, TWO }

    enum class Better { HIGHER, LOWER, NONE }

    /** What one dot is. */
    enum class Kind(val point: String, val points: String) {
        NIGHT("One night", "Nights"), DAY("One day", "Days"), RUN("One run", "Runs"), WORKOUT("One session", "Sessions"),
        WEEK("One week", "Weeks"), MEASURE("One measurement", "Measurements"), STAGES("One night", "Nights"),
    }

    /** One point. [parts] only for sleep stages: deep, REM, light, awake, in minutes. */
    class Point(val date: LocalDate, val value: Double, val parts: DoubleArray? = null)

    class Def(
        val id: String, val group: Group, val title: String, val long: String, val unit: String, val fmt: Fmt, val better: Better, val kind: Kind,
        /** A change smaller than this between two periods is "about the same". */
        val same: Double,
        val means: String,
        /** Daily kinds: "SELECT date, value ... WHERE date BETWEEN ? AND ?". Weekly: rows with a date and the numbers [week] adds up. */
        internal val sql: String,
        /** Weekly kinds: the window's value from its rows (and, for loads, the 21 days before it too). */
        internal val week: ((rows: List<Row>, start: LocalDate, end: LocalDate) -> Double?)? = null,
    ) {
        fun format(v: Double): String = when (fmt) {
            Fmt.HOURS -> v.let { val m = Math.round(it); "${m / 60}:${"%02d".format(m % 60)}" }
            Fmt.PACE -> Math.round(v).let { "${it / 60}:${"%02d".format(it % 60)}" }
            Fmt.CLOCK -> Math.round(v + 720).mod(1440L).let { "%02d:%02d".format(it / 60, it % 60) }
            Fmt.MIN, Fmt.INT -> "${Math.round(v)}"
            Fmt.ONE -> "%.1f".format(java.util.Locale.ENGLISH, v)
            Fmt.TWO -> "%.2f".format(java.util.Locale.ENGLISH, v)
        }
        /** Faster paces and times sit higher on the chart. */
        val invert: Boolean get() = fmt == Fmt.PACE
    }

    class Row(val date: LocalDate, val v: DoubleArray)

    /* ---------------- the SQL bits ---------------- */

    private const val RANGE = "BETWEEN ? AND ?"
    private fun night(col: String) = "SELECT date, $col FROM day WHERE $col IS NOT NULL AND date $RANGE ORDER BY date"
    private fun run(col: String, extra: String = "") = "SELECT date, $col FROM workout WHERE type = 'run' AND $col IS NOT NULL $extra AND date $RANGE ORDER BY start_local"
    /** Minutes after noon, so a bedtime of 23:30 and one of 00:30 sit next to each other. */
    private fun clock(col: String) = "SELECT date, (CAST(substr($col, 1, 2) AS INTEGER) * 60 + CAST(substr($col, 4, 2) AS INTEGER) + 720) % 1440 FROM day WHERE $col IS NOT NULL AND date $RANGE ORDER BY date"
    /** A hard session: 10+ minutes in zones 4-5, a high Garmin training effect, or a session Garmin called tempo, threshold, VO2max or anaerobic. */
    internal const val HARD = "(coalesce(w.hr_zone4_min, 0) + coalesce(w.hr_zone5_min, 0) >= 10 OR w.effect_aerobic >= 4 OR w.effect_anaerobic >= 2 " +
        "OR lower(w.effect_label) LIKE '%tempo%' OR lower(w.effect_label) LIKE '%threshold%' OR lower(w.effect_label) LIKE '%vo2%' OR lower(w.effect_label) LIKE '%anaerobic%')"
    private fun afterHard(col: String) =
        "SELECT d.date, d.$col FROM day d WHERE d.$col IS NOT NULL AND d.date $RANGE AND EXISTS (SELECT 1 FROM workout w WHERE w.date = date(d.date, '-1 day') AND $HARD) ORDER BY d.date"
    /** Training load from heart rate zones: a minute in zone N counts N. Works for Garmin and WHOOP sessions alike. */
    internal const val ZONE_LOAD = "coalesce(hr_zone1_min, 0) + 2 * coalesce(hr_zone2_min, 0) + 3 * coalesce(hr_zone3_min, 0) + 4 * coalesce(hr_zone4_min, 0) + 5 * coalesce(hr_zone5_min, 0)"

    private fun inWindow(rows: List<Row>, start: LocalDate, end: LocalDate) = rows.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }
    private fun sum(i: Int = 0) = { rows: List<Row>, s: LocalDate, e: LocalDate -> inWindow(rows, s, e).sumOf { it.v[i] } }
    private val max = { rows: List<Row>, s: LocalDate, e: LocalDate -> inWindow(rows, s, e).maxOfOrNull { it.v[0] } }
    private val count = { rows: List<Row>, s: LocalDate, e: LocalDate -> inWindow(rows, s, e).size.toDouble() }

    private fun sport(type: String, name: String) = Def("SPORT_${type.uppercase()}", Group.TRAINING, name, "$name time", "min/wk", Fmt.MIN, Better.NONE, Kind.WEEK, 15.0,
        "Minutes of $name a week, from Garmin and WHOOP.",
        "SELECT date, coalesce(moving_min, elapsed_min) FROM workout WHERE type = '$type' AND date $RANGE", sum())

    val all: List<Def> = listOf(
        // Sleep
        Def("SLEEP_STAGES", Group.SLEEP, "Sleep stages", "Sleep stages", "h", Fmt.HOURS, Better.HIGHER, Kind.STAGES, 10.0,
            "Each night split into deep, REM, light sleep and time awake in bed. WHOOP gives the totals for each night, not the order they came in.",
            "SELECT date, deep_min, rem_min, light_min, coalesce(awake_min, 0) FROM day WHERE deep_min IS NOT NULL AND rem_min IS NOT NULL AND light_min IS NOT NULL AND date $RANGE ORDER BY date"),
        Def("SLEEP", Group.SLEEP, "Sleep", "Time asleep", "h", Fmt.HOURS, Better.HIGHER, Kind.NIGHT, 10.0,
            "Time asleep, not time in bed. A night belongs to the day you wake up.", night("sleep_min")),
        Def("DEEP", Group.SLEEP, "Deep sleep", "Deep sleep", "h", Fmt.HOURS, Better.HIGHER, Kind.NIGHT, 5.0,
            "The deepest sleep, when the body repairs itself. It comes early in the night and drops after late nights, alcohol or hard days.", night("deep_min")),
        Def("REM", Group.SLEEP, "REM sleep", "REM sleep", "h", Fmt.HOURS, Better.HIGHER, Kind.NIGHT, 5.0,
            "Dream sleep, which helps the mind recover. It comes late in the night, so a short night cuts it first.", night("rem_min")),
        Def("LIGHT", Group.SLEEP, "Light sleep", "Light sleep", "h", Fmt.HOURS, Better.NONE, Kind.NIGHT, 10.0,
            "Light sleep, usually about half of the night.", night("light_min")),
        Def("AWAKE", Group.SLEEP, "Awake in bed", "Time awake in bed", "min", Fmt.MIN, Better.LOWER, Kind.NIGHT, 5.0,
            "Minutes awake between falling asleep and getting up.", night("awake_min")),
        Def("IN_BED", Group.SLEEP, "Time in bed", "Time in bed", "h", Fmt.HOURS, Better.NONE, Kind.NIGHT, 10.0,
            "From going to bed to getting up.", night("in_bed_min")),
        Def("SLEEP_PERFORMANCE", Group.SLEEP, "Sleep performance", "Sleep performance", "%", Fmt.INT, Better.HIGHER, Kind.NIGHT, 3.0,
            "Sleep you got as a share of the sleep WHOOP thinks you needed.", night("sleep_performance_pct")),
        Def("SLEEP_EFFICIENCY", Group.SLEEP, "Sleep efficiency", "Sleep efficiency", "%", Fmt.INT, Better.HIGHER, Kind.NIGHT, 1.5,
            "Share of the time in bed spent asleep.", night("sleep_efficiency_pct")),
        Def("SLEEP_CONSISTENCY", Group.SLEEP, "Sleep consistency", "Sleep consistency", "%", Fmt.INT, Better.HIGHER, Kind.NIGHT, 3.0,
            "How regular your bed and wake times were over the last days.", night("sleep_consistency_pct")),
        Def("SLEEP_NEED", Group.SLEEP, "Sleep needed", "Sleep needed", "h", Fmt.HOURS, Better.NONE, Kind.NIGHT, 10.0,
            "What WHOOP thought you needed that night: your baseline plus extra for strain, sleep debt and minus naps.", night("sleep_need_min")),
        Def("SLEEP_DEBT", Group.SLEEP, "Sleep debt", "Sleep debt", "min", Fmt.MIN, Better.LOWER, Kind.NIGHT, 5.0,
            "The extra sleep WHOOP asked for because of earlier short nights.", night("sleep_debt_min")),
        Def("SLEEP_CYCLES", Group.SLEEP, "Sleep cycles", "Sleep cycles", "", Fmt.ONE, Better.HIGHER, Kind.NIGHT, 0.4,
            "Full sleep cycles in the night, each about 90 minutes of light, deep and REM sleep.", night("sleep_cycles")),
        Def("DISTURBANCES", Group.SLEEP, "Disturbances", "Sleep disturbances", "", Fmt.INT, Better.LOWER, Kind.NIGHT, 1.0,
            "Times your sleep was disturbed during the night.", night("disturbances")),
        Def("NAPS", Group.SLEEP, "Naps", "Naps", "min", Fmt.MIN, Better.NONE, Kind.DAY, 5.0,
            "Minutes asleep in naps on days you napped.", night("nap_min")),
        Def("BEDTIME", Group.SLEEP, "Bedtime", "Time you fell asleep", "", Fmt.CLOCK, Better.NONE, Kind.NIGHT, 10.0,
            "When you fell asleep.", clock("sleep_start_local")),
        Def("WAKE", Group.SLEEP, "Wake time", "Time you woke up", "", Fmt.CLOCK, Better.NONE, Kind.NIGHT, 10.0,
            "When you woke up.", clock("sleep_end_local")),
        // Body
        Def("RECOVERY", Group.BODY, "Recovery", "Recovery", "%", Fmt.INT, Better.HIGHER, Kind.NIGHT, 4.0,
            "WHOOP's estimate of how ready your body is, from HRV, resting heart rate, sleep and breathing.", night("recovery_pct")),
        Def("HRV", Group.BODY, "HRV", "Heart rate variability", "ms", Fmt.INT, Better.HIGHER, Kind.NIGHT, 2.0,
            "The small changes between heartbeats while you sleep. Higher than your normal means rested; lower means stress, hard training or illness.", night("hrv_ms")),
        Def("RESTING_HR", Group.BODY, "Resting HR", "Resting heart rate", "bpm", Fmt.INT, Better.LOWER, Kind.NIGHT, 1.0,
            "Your lowest steady heart rate during sleep. A few beats above normal can mean hard training, stress, alcohol or a cold coming.", night("resting_hr_bpm")),
        Def("BREATHING", Group.BODY, "Breathing", "Breathing rate", "/min", Fmt.ONE, Better.LOWER, Kind.NIGHT, 0.2,
            "Breaths per minute asleep. Very stable, so a jump of one or more is worth noticing.", night("breathing_rpm")),
        Def("SPO2", Group.BODY, "Blood oxygen", "Blood oxygen", "%", Fmt.ONE, Better.HIGHER, Kind.NIGHT, 0.3,
            "Oxygen in your blood while you sleep. Most healthy people sit between 95% and 99%.", night("spo2_pct")),
        Def("SKIN_TEMP", Group.BODY, "Skin temperature", "Skin temperature", "°C", Fmt.ONE, Better.NONE, Kind.NIGHT, 0.2,
            "Skin temperature asleep. What matters is the change from your normal: a rise of half a degree or more can come before a cold.", night("skin_temp_c")),
        Def("WEIGHT", Group.BODY, "Weight", "Weight", "kg", Fmt.ONE, Better.NONE, Kind.MEASURE, 0.3,
            "Your weight as set in the WHOOP app. It changes only when you update it there.", "SELECT date, weight_kg FROM body WHERE weight_kg IS NOT NULL AND date $RANGE ORDER BY date"),
        // Day
        Def("STRAIN", Group.DAY, "Day strain", "Day strain", "", Fmt.ONE, Better.NONE, Kind.DAY, 0.7,
            "WHOOP's load of the whole day, 0 to 21: training plus everything else.", night("strain")),
        Def("DAY_KCAL", Group.DAY, "Calories", "Calories burned", "kcal", Fmt.INT, Better.NONE, Kind.DAY, 80.0,
            "Energy used over the whole day.", night("day_kcal")),
        Def("DAY_HR", Group.DAY, "Day heart rate", "Average heart rate of the day", "bpm", Fmt.INT, Better.NONE, Kind.DAY, 1.0,
            "Your average heart rate over the whole day.", night("day_hr_avg_bpm")),
        Def("DAY_HR_MAX", Group.DAY, "Day max HR", "Highest heart rate of the day", "bpm", Fmt.INT, Better.NONE, Kind.DAY, 3.0,
            "The highest heart rate of the day.", night("day_hr_max_bpm")),
        // Running
        Def("DISTANCE", Group.RUN, "Distance", "Running distance", "km/wk", Fmt.INT, Better.HIGHER, Kind.WEEK, 2.0,
            "Kilometres run in each 7 days.", "SELECT date, distance_km FROM workout WHERE type = 'run' AND distance_km >= 1 AND date $RANGE", sum()),
        Def("RUNS", Group.RUN, "Runs", "Runs a week", "/wk", Fmt.INT, Better.NONE, Kind.WEEK, 0.5,
            "How many runs in each 7 days.", "SELECT date, distance_km FROM workout WHERE type = 'run' AND distance_km >= 1 AND date $RANGE", count),
        Def("LONGEST", Group.RUN, "Longest run", "Longest run of the week", "km", Fmt.ONE, Better.HIGHER, Kind.WEEK, 1.0,
            "The longest run in each 7 days.", "SELECT date, distance_km FROM workout WHERE type = 'run' AND distance_km >= 1 AND date $RANGE", max),
        Def("EASY_PACE", Group.RUN, "Easy pace", "Easy pace", "/km", Fmt.PACE, Better.LOWER, Kind.RUN, 4.0,
            "The pace of your easy runs (not the ones Garmin called tempo, threshold, VO2max or anaerobic). A lower number is faster.",
            run("pace_sec_per_km", "AND distance_km >= 1 AND (effect_label IS NULL OR NOT (lower(effect_label) LIKE '%tempo%' OR lower(effect_label) LIKE '%threshold%' OR lower(effect_label) LIKE '%vo2%' OR lower(effect_label) LIKE '%anaerobic%' OR lower(effect_label) LIKE '%sprint%'))")),
        Def("PACE", Group.RUN, "Pace", "Pace of every run", "/km", Fmt.PACE, Better.LOWER, Kind.RUN, 4.0,
            "The average pace of every run, easy and hard.", run("pace_sec_per_km", "AND distance_km >= 1")),
        Def("GAP", Group.RUN, "Flat pace", "Grade adjusted pace", "/km", Fmt.PACE, Better.LOWER, Kind.RUN, 4.0,
            "Garmin's pace corrected for hills: what the run would have been on flat ground.", run("gap_sec_per_km")),
        Def("RUN_HR", Group.RUN, "Run heart rate", "Average heart rate of runs", "bpm", Fmt.INT, Better.LOWER, Kind.RUN, 2.0,
            "The average heart rate of each run.", run("hr_avg_bpm", "AND distance_km >= 1")),
        Def("RUN_HR_MAX", Group.RUN, "Run max HR", "Highest heart rate of runs", "bpm", Fmt.INT, Better.NONE, Kind.RUN, 3.0,
            "The highest heart rate of each run.", run("hr_max_bpm")),
        Def("EFFICIENCY", Group.RUN, "Efficiency", "Running efficiency", "m/beat", Fmt.TWO, Better.HIGHER, Kind.RUN, 0.03,
            "Metres run for each heartbeat. It goes up as you get fitter: the same pace at a lower heart rate.", run("m_per_beat")),
        Def("DRIFT", Group.RUN, "Cardiac drift", "Cardiac drift", "%", Fmt.ONE, Better.LOWER, Kind.RUN, 1.0,
            "How much your heart rate crept up for the same speed in the second half of a run (30+ minutes). Under 5% means good endurance.", run("hr_drift_pct")),
        Def("VO2MAX", Group.RUN, "VO2max", "VO2max", "", Fmt.INT, Better.HIGHER, Kind.RUN, 0.5,
            "Garmin's estimate of how much oxygen your body can use when running hard. It moves slowly; a rise of 1 or 2 is real progress.", run("vo2max")),
        Def("BEST_1K", Group.RUN, "Best 1 km", "Fastest km of each run", "", Fmt.PACE, Better.LOWER, Kind.RUN, 4.0,
            "The fastest kilometre inside each run.", run("best_1k_sec")),
        Def("BEST_MILE", Group.RUN, "Best mile", "Fastest mile of each run", "", Fmt.PACE, Better.LOWER, Kind.RUN, 6.0,
            "The fastest mile inside each run.", run("best_mile_sec")),
        Def("BEST_5K", Group.RUN, "Best 5 km", "Fastest 5 km of each run", "", Fmt.PACE, Better.LOWER, Kind.RUN, 15.0,
            "The fastest 5 km inside each run.", run("best_5k_sec")),
        Def("AEROBIC_EFFECT", Group.RUN, "Aerobic effect", "Aerobic training effect", "", Fmt.ONE, Better.NONE, Kind.RUN, 0.2,
            "Garmin's 0 to 5 score of how much a run built your endurance.", run("effect_aerobic")),
        Def("ANAEROBIC_EFFECT", Group.RUN, "Anaerobic effect", "Anaerobic training effect", "", Fmt.ONE, Better.NONE, Kind.RUN, 0.2,
            "Garmin's 0 to 5 score of how much a run built your speed and power.", run("effect_anaerobic")),
        Def("TRAINING_LOAD", Group.RUN, "Run load", "Garmin training load", "", Fmt.INT, Better.NONE, Kind.RUN, 8.0,
            "Garmin's load of each run, from how hard and how long it was.", run("training_load")),
        Def("BODY_BATTERY", Group.RUN, "Body Battery used", "Body Battery used by runs", "", Fmt.INT, Better.NONE, Kind.RUN, 2.0,
            "Body Battery points each run took, as Garmin measured it.", run("body_battery_used")),
        Def("CLIMB", Group.RUN, "Climb", "Climb run a week", "m/wk", Fmt.INT, Better.NONE, Kind.WEEK, 30.0,
            "Metres of climbing run in each 7 days.", "SELECT date, climb_m FROM workout WHERE type = 'run' AND climb_m IS NOT NULL AND date $RANGE", sum()),
        Def("RUN_KCAL", Group.RUN, "Run calories", "Calories of runs", "kcal", Fmt.INT, Better.NONE, Kind.RUN, 30.0,
            "Energy used by each run.", run("kcal")),
        // Running form
        Def("CADENCE", Group.RUN_FORM, "Cadence", "Cadence", "spm", Fmt.INT, Better.NONE, Kind.RUN, 2.0,
            "Steps per minute. A small rise at the same pace often means a lighter, more efficient stride.", run("cadence_spm")),
        Def("STRIDE", Group.RUN_FORM, "Stride", "Stride length", "m", Fmt.TWO, Better.NONE, Kind.RUN, 0.03,
            "The length of each step.", run("stride_m")),
        Def("POWER", Group.RUN_FORM, "Power", "Running power", "W", Fmt.INT, Better.NONE, Kind.RUN, 5.0,
            "Average running power.", run("power_avg_w")),
        Def("POWER_NORM", Group.RUN_FORM, "Normalized power", "Normalized power", "W", Fmt.INT, Better.NONE, Kind.RUN, 5.0,
            "Power adjusted for changes in effort: what a steady effort would have cost.", run("power_norm_w")),
        Def("GROUND_CONTACT", Group.RUN_FORM, "Ground contact", "Ground contact time", "ms", Fmt.INT, Better.LOWER, Kind.RUN, 4.0,
            "How long each foot stays on the ground. Shorter is usually more efficient.", run("ground_contact_ms")),
        Def("VERTICAL_OSC", Group.RUN_FORM, "Bounce", "Vertical oscillation", "cm", Fmt.ONE, Better.LOWER, Kind.RUN, 0.2,
            "How much you bounce up and down with each step.", run("vertical_osc_cm")),
        Def("VERTICAL_RATIO", Group.RUN_FORM, "Vertical ratio", "Vertical ratio", "%", Fmt.ONE, Better.LOWER, Kind.RUN, 0.2,
            "Bounce as a share of stride length. Lower means more of your effort goes forward.", run("vertical_ratio_pct")),
        Def("RUN_STEPS", Group.RUN_FORM, "Steps", "Steps per run", "", Fmt.INT, Better.NONE, Kind.RUN, 300.0,
            "Steps in each run.", run("steps")),
        // All training
        Def("TRAINING_MIN", Group.TRAINING, "Training time", "Training time, all sports", "min/wk", Fmt.MIN, Better.NONE, Kind.WEEK, 15.0,
            "Minutes of every workout in each 7 days, from Garmin and WHOOP.",
            "SELECT date, coalesce(moving_min, elapsed_min) FROM workout WHERE date $RANGE", sum()),
        Def("HARD_MIN", Group.TRAINING, "Hard minutes", "Minutes in zones 4-5", "min/wk", Fmt.MIN, Better.NONE, Kind.WEEK, 5.0,
            "Minutes at hard effort (heart rate zones 4 and 5) in each 7 days.",
            "SELECT date, coalesce(hr_zone4_min, 0) + coalesce(hr_zone5_min, 0) FROM workout WHERE (hr_zone4_min IS NOT NULL OR hr_zone5_min IS NOT NULL) AND date $RANGE", sum()),
        Def("EASY_SHARE", Group.TRAINING, "Easy share", "Share of easy training", "%", Fmt.INT, Better.NONE, Kind.WEEK, 4.0,
            "Share of training time in heart rate zones 1 and 2. Many coaches aim for about 80% easy.",
            "SELECT date, coalesce(hr_zone1_min, 0) + coalesce(hr_zone2_min, 0), coalesce(hr_zone1_min, 0) + coalesce(hr_zone2_min, 0) + coalesce(hr_zone3_min, 0) + coalesce(hr_zone4_min, 0) + coalesce(hr_zone5_min, 0) FROM workout WHERE hr_zone1_min IS NOT NULL AND date $RANGE",
            { rows, s, e -> inWindow(rows, s, e).let { w -> val all = w.sumOf { it.v[1] }; if (all < 1) null else w.sumOf { it.v[0] } / all * 100 } }),
        Def("LOAD", Group.TRAINING, "Training load", "Training load", "/wk", Fmt.INT, Better.NONE, Kind.WEEK, 30.0,
            "Load in each 7 days from heart rate zones: a minute in zone 1 counts 1, in zone 5 counts 5. All sports.",
            "SELECT date, $ZONE_LOAD FROM workout WHERE hr_zone1_min IS NOT NULL AND date $RANGE", sum()),
        Def("LOAD_RATIO", Group.TRAINING, "Load ratio", "This week against the last 4", "", Fmt.TWO, Better.NONE, Kind.WEEK, 0.08,
            "The last 7 days' load divided by the average week of the last 28 days. 0.8 to 1.3 is steady building; above 1.5 is a jump that raises the risk of injury.",
            "SELECT date, $ZONE_LOAD FROM workout WHERE hr_zone1_min IS NOT NULL AND date $RANGE",
            { rows, s, e -> val acute = inWindow(rows, s, e).sumOf { it.v[0] }; val chronic = inWindow(rows, e.minusDays(27), e).sumOf { it.v[0] } / 4; if (chronic < 1) null else acute / chronic }),
        Def("WORKOUT_STRAIN", Group.TRAINING, "Workout strain", "WHOOP strain of each session", "", Fmt.ONE, Better.NONE, Kind.WORKOUT, 0.7,
            "WHOOP's 0 to 21 strain of each session it recorded.", "SELECT date, strain FROM workout WHERE strain IS NOT NULL AND date $RANGE ORDER BY start_local"),
        sport("strength", "Strength"), sport("ride", "Cycling"), sport("walk", "Walking"), sport("hike", "Hiking"), sport("swim", "Swimming"),
        sport("yoga", "Yoga"), sport("other", "Other sports"),
        // Both together
        Def("RECOVERY_RUN_DAYS", Group.BOTH, "Recovery on run days", "Recovery on days you ran", "%", Fmt.INT, Better.HIGHER, Kind.NIGHT, 4.0,
            "The morning recovery on each day you ran. Low recovery and a hard run together is worth noticing.",
            "SELECT d.date, d.recovery_pct FROM day d WHERE d.recovery_pct IS NOT NULL AND d.date $RANGE AND EXISTS (SELECT 1 FROM workout w WHERE w.date = d.date AND w.type = 'run') ORDER BY d.date"),
        Def("SLEEP_AFTER_HARD", Group.BOTH, "Sleep after hard days", "Sleep the night after a hard session", "h", Fmt.HOURS, Better.HIGHER, Kind.NIGHT, 10.0,
            "How long you slept the night after a hard session (10+ minutes in zones 4-5, or Garmin called it hard).", afterHard("sleep_min")),
        Def("HRV_AFTER_HARD", Group.BOTH, "HRV after hard days", "HRV the morning after a hard session", "ms", Fmt.INT, Better.HIGHER, Kind.NIGHT, 2.0,
            "Your HRV the morning after a hard session. If it stays near your normal, you absorb hard work well.", afterHard("hrv_ms")),
    )

    fun byId(id: String): Def? = all.firstOrNull { it.id == id }

    /**
     * The points of [d] from [from] to [to], oldest first.
     * Weekly trends give one point per 7 days ending on [to] (the point carries the window's last day).
     */
    fun points(db: Sql, d: Def, from: LocalDate, to: LocalDate): List<Point> {
        if (d.week == null) {
            return db.query(d.sql, listOf(from.toString(), to.toString())).rows.mapNotNull { r ->
                val date = runCatching { LocalDate.parse(r[0] as String) }.getOrNull() ?: return@mapNotNull null
                val nums = r.drop(1).map { (it as? Number)?.toDouble() ?: 0.0 }
                if (d.kind == Kind.STAGES) Point(date, nums[0] + nums[1] + nums[2], nums.toDoubleArray())
                else (r[1] as? Number)?.toDouble()?.let { Point(date, it) }
            }
        }
        val rows = db.query(d.sql, listOf(from.minusDays(28).toString(), to.toString())).rows.mapNotNull { r ->
            val date = runCatching { LocalDate.parse(r[0] as String) }.getOrNull() ?: return@mapNotNull null
            Row(date, r.drop(1).map { (it as? Number)?.toDouble() ?: 0.0 }.toDoubleArray())
        }
        val weeks = ((ChronoUnit.DAYS.between(from, to) + 1) / 7).coerceAtLeast(1)
        return (weeks - 1 downTo 0).mapNotNull { w ->
            val end = to.minusDays(7 * w); val start = end.minusDays(6)
            d.week.invoke(rows, start, end)?.let { Point(end, it) }
        }
    }

    /** True when there is any data for [d] at all, so the Trends tab can leave out sports and sensors the person never used. */
    fun hasData(db: Sql, d: Def): Boolean =
        db.query(d.sql, listOf("0000-01-01", "9999-12-31"), maxRows = 1).rows.any { r -> r.drop(1).any { it is Number && it.toDouble() != 0.0 } }
}
