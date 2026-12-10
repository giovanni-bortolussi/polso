package com.polso.core

/**
 * The clean tables: one truth per day, per workout, per km and per sample of a run.
 * The small ones are refilled from the raw WHOOP and Garmin records every time those change. The big ones (the km and
 * samples of each run, in the garmin_ tables) are filled once per run and kept, so a new run only adds its own rows.
 * Nothing needs migrating: when [VERSION] changes the phone throws the file away and builds it again from the raw records.
 *
 * Rules that keep Claude's queries honest:
 *  - the unit is in every column name (distance_km, hr_avg_bpm, sleep_min);
 *  - a missing value is NULL, never 0;
 *  - dates are text 'YYYY-MM-DD', so they sort and compare as text.
 */
object Schema {
    /** Goes up whenever a table or view below changes shape. */
    const val VERSION = 4

    val tables: List<String> = listOf(
        """CREATE TABLE day (
            date TEXT PRIMARY KEY,
            sleep_min INTEGER, in_bed_min INTEGER, deep_min INTEGER, rem_min INTEGER, light_min INTEGER, awake_min INTEGER,
            sleep_start_local TEXT, sleep_end_local TEXT,
            sleep_performance_pct REAL, sleep_efficiency_pct REAL, sleep_consistency_pct REAL, sleep_need_min INTEGER,
            disturbances INTEGER, nap_min INTEGER, sleep_cycles INTEGER, sleep_debt_min INTEGER, sleep_need_strain_min INTEGER,
            hrv_ms REAL, resting_hr_bpm REAL, breathing_rpm REAL, spo2_pct REAL, skin_temp_c REAL,
            recovery_pct INTEGER, strain REAL, day_hr_avg_bpm INTEGER, day_hr_max_bpm INTEGER, day_kcal INTEGER,
            night_low_c REAL, day_high_c REAL
        )""",
        """CREATE TABLE workout (
            id INTEGER PRIMARY KEY,
            date TEXT NOT NULL, start_local TEXT NOT NULL, weekday TEXT NOT NULL,
            source TEXT NOT NULL, type TEXT NOT NULL, garmin_type TEXT,
            distance_km REAL, elapsed_min REAL, moving_min REAL, pace_sec_per_km INTEGER, gap_sec_per_km INTEGER,
            hr_avg_bpm INTEGER, hr_max_bpm INTEGER,
            hr_zone1_min REAL, hr_zone2_min REAL, hr_zone3_min REAL, hr_zone4_min REAL, hr_zone5_min REAL,
            cadence_spm INTEGER, stride_m REAL, climb_m INTEGER, descent_m INTEGER,
            effect_aerobic REAL, effect_anaerobic REAL, effect_label TEXT, vo2max REAL,
            power_avg_w INTEGER, power_norm_w INTEGER,
            power_zone1_min REAL, power_zone2_min REAL, power_zone3_min REAL, power_zone4_min REAL, power_zone5_min REAL,
            ground_contact_ms INTEGER, vertical_osc_cm REAL, vertical_ratio_pct REAL, kcal INTEGER, steps INTEGER,
            training_load REAL, body_battery_used INTEGER, best_1k_sec INTEGER, best_mile_sec INTEGER, best_5k_sec INTEGER, hr_drift_pct REAL,
            m_per_beat REAL, strain REAL, has_km INTEGER NOT NULL DEFAULT 0, has_samples INTEGER NOT NULL DEFAULT 0,
            temp_c REAL, feels_like_c REAL, humidity_pct INTEGER, wind_kmh INTEGER, rain_mm REAL, sky TEXT,
            garmin_id TEXT, whoop_id TEXT, start_clock_sec INTEGER
        )""",
        "CREATE INDEX workout_date ON workout(date)",
        "CREATE INDEX workout_garmin ON workout(garmin_id)",
        // One row per run whose detail is in: what it was built from (stamp), and what was worked out from it.
        "CREATE TABLE garmin_detail (garmin_id TEXT PRIMARY KEY, stamp TEXT NOT NULL, hr_drift_pct REAL, has_km INTEGER NOT NULL, has_samples INTEGER NOT NULL)",
        """CREATE TABLE garmin_km (
            garmin_id TEXT NOT NULL, km INTEGER NOT NULL,
            split_km REAL, pace_sec_per_km INTEGER, hr_avg_bpm INTEGER, hr_max_bpm INTEGER, cadence_spm INTEGER,
            climb_m INTEGER, descent_m INTEGER,
            PRIMARY KEY (garmin_id, km)
        ) WITHOUT ROWID""",
        // n counts the samples of a run from 0. t_sec is the watch's stopwatch; elapsed_sec the real seconds since the start.
        """CREATE TABLE garmin_sample (
            garmin_id TEXT NOT NULL, n INTEGER NOT NULL, t_sec INTEGER NOT NULL, elapsed_sec INTEGER,
            distance_km REAL, hr_bpm INTEGER, speed_kmh REAL, pace_sec_per_km INTEGER, altitude_m REAL, cadence_spm INTEGER, power_w INTEGER,
            PRIMARY KEY (garmin_id, n)
        ) WITHOUT ROWID""",
        """CREATE TABLE forecast (
            time_local TEXT PRIMARY KEY, date TEXT NOT NULL,
            temp_c REAL, feels_like_c REAL, humidity_pct INTEGER, wind_kmh INTEGER, rain_pct INTEGER, sky TEXT
        )""",
        "CREATE TABLE body (date TEXT PRIMARY KEY, weight_kg REAL, height_m REAL, max_hr_bpm INTEGER)",
        "CREATE TABLE note (date TEXT, kind TEXT NOT NULL, text TEXT NOT NULL)",
        "CREATE TABLE normal (metric TEXT PRIMARY KEY, avg REAL, low REAL, high REAL, days INTEGER)",
        "CREATE TABLE coverage (source TEXT NOT NULL, what TEXT NOT NULL, first_date TEXT, last_date TEXT, rows INTEGER NOT NULL, note TEXT)",
    )

    /** Ready-made summaries, so common maths is done one way only. Weeks start on Monday. */
    val views: List<String> = listOf(
        // The km and samples of each run, under the workout's own id. The clock time of a sample is the start plus the real seconds since.
        """CREATE VIEW workout_km AS
            SELECT w.id AS workout_id, k.km, k.split_km, k.pace_sec_per_km, k.hr_avg_bpm, k.hr_max_bpm, k.cadence_spm, k.climb_m, k.descent_m
            FROM workout w JOIN garmin_km k ON k.garmin_id = w.garmin_id""",
        """CREATE VIEW workout_sample AS
            SELECT w.id AS workout_id, s.t_sec, s.elapsed_sec,
                   strftime('%Y-%m-%d %H:%M:%S', w.start_clock_sec + s.elapsed_sec, 'unixepoch') AS clock_local,
                   s.distance_km, s.hr_bpm, s.speed_kmh, s.pace_sec_per_km, s.altitude_m, s.cadence_spm, s.power_w
            FROM workout w JOIN garmin_sample s ON s.garmin_id = w.garmin_id""",
        // A calendar of every date from the first to the last one with data, with its Monday and month.
        """CREATE VIEW calendar AS
            WITH RECURSIVE span(d, last) AS (
                SELECT min(date), max(date) FROM (SELECT date FROM day UNION ALL SELECT date FROM workout)
                UNION ALL SELECT date(d, '+1 day'), last FROM span WHERE d < last
            )
            SELECT d AS date, date(d, '-' || ((CAST(strftime('%w', d) AS INTEGER) + 6) % 7) || ' days') AS week_start, substr(d, 1, 7) AS month
            FROM span WHERE d IS NOT NULL""",
        periodView("week", "week_start"),
        periodView("month", "month"),
        """CREATE VIEW run AS
            SELECT id, date, weekday, start_local, distance_km, moving_min, pace_sec_per_km, gap_sec_per_km, hr_avg_bpm, hr_max_bpm,
                   hr_zone4_min, hr_zone5_min, cadence_spm, climb_m, effect_aerobic, effect_label, vo2max, m_per_beat, strain,
                   training_load, hr_drift_pct, best_1k_sec, best_5k_sec,
                   temp_c, feels_like_c, humidity_pct, wind_kmh, has_km, has_samples
            FROM workout WHERE type = 'run'""",
    )

    /**
     * One row per week or month. The workouts are added up once, in one pass, and then joined to the days by period:
     * the earlier shape asked a separate question per column per period (each one walking the whole calendar again),
     * which grew with every month of history and passed the 5-second limit on the phone.
     */
    private fun periodView(name: String, key: String) = """CREATE VIEW $name AS
        WITH w AS (
            SELECT k.$key AS p,
                   count(*) AS workouts,
                   sum(w.type = 'run') AS runs,
                   round(sum(CASE WHEN w.type = 'run' THEN w.distance_km END), 1) AS run_km,
                   round(max(CASE WHEN w.type = 'run' THEN w.distance_km END), 1) AS longest_run_km,
                   round(sum(CASE WHEN w.type = 'run' THEN w.moving_min END)) AS run_min,
                   CAST(round(sum(CASE WHEN w.type = 'run' AND w.distance_km > 0 AND w.moving_min IS NOT NULL THEN w.moving_min * 60 END)
                       / sum(CASE WHEN w.type = 'run' AND w.distance_km > 0 AND w.moving_min IS NOT NULL THEN w.distance_km END)) AS INTEGER) AS run_pace_sec_per_km,
                   CAST(round(sum(CASE WHEN w.type = 'run' AND w.hr_avg_bpm IS NOT NULL AND w.moving_min IS NOT NULL THEN w.hr_avg_bpm * w.moving_min END)
                       / sum(CASE WHEN w.type = 'run' AND w.hr_avg_bpm IS NOT NULL AND w.moving_min IS NOT NULL THEN w.moving_min END)) AS INTEGER) AS run_hr_avg_bpm,
                   round(sum(CASE WHEN w.hr_zone4_min IS NOT NULL OR w.hr_zone5_min IS NOT NULL
                       THEN coalesce(w.hr_zone4_min, 0) + coalesce(w.hr_zone5_min, 0) END)) AS hard_min
            FROM workout w JOIN calendar k ON k.date = w.date
            GROUP BY k.$key
        ),
        d AS (
            SELECT c.$key AS p,
                   count(DISTINCT c.date) AS days,
                   count(d.sleep_min) AS nights,
                   CAST(round(avg(d.sleep_min)) AS INTEGER) AS sleep_avg_min,
                   CAST(round(avg(d.deep_min)) AS INTEGER) AS deep_avg_min,
                   CAST(round(avg(d.rem_min)) AS INTEGER) AS rem_avg_min,
                   round(avg(d.hrv_ms), 1) AS hrv_avg_ms,
                   round(avg(d.resting_hr_bpm), 1) AS resting_hr_avg_bpm,
                   round(avg(d.breathing_rpm), 2) AS breathing_avg_rpm,
                   CAST(round(avg(d.recovery_pct)) AS INTEGER) AS recovery_avg_pct,
                   round(avg(d.strain), 1) AS strain_avg
            FROM calendar c LEFT JOIN day d ON d.date = c.date
            GROUP BY c.$key
        )
        SELECT d.p AS $key, d.days,
               coalesce(w.workouts, 0) AS workouts, coalesce(w.runs, 0) AS runs,
               w.run_km, w.longest_run_km, w.run_min, w.run_pace_sec_per_km, w.run_hr_avg_bpm, w.hard_min,
               d.nights, d.sleep_avg_min, d.deep_avg_min, d.rem_avg_min, d.hrv_avg_ms, d.resting_hr_avg_bpm, d.breathing_avg_rpm,
               d.recovery_avg_pct, d.strain_avg
        FROM d LEFT JOIN w ON w.p = d.p"""

    fun create(db: Sql) {
        tables.forEach { db.exec(it) }
        views.forEach { db.exec(it) }
    }

    /** The names Claude may read. */
    val readable = listOf("day", "workout", "body", "workout_km", "workout_sample", "note", "normal", "coverage", "calendar", "week", "month", "run", "forecast")
}
