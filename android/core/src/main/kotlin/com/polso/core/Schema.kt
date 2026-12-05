package com.polso.core

/**
 * The clean tables: one truth per day, per workout, per km and per sample of a run.
 * They are rebuilt from the raw WHOOP and Garmin records every time those change, so nothing here needs migrating.
 *
 * Rules that keep Claude's queries honest:
 *  - the unit is in every column name (distance_km, hr_avg_bpm, sleep_min);
 *  - a missing value is NULL, never 0;
 *  - dates are text 'YYYY-MM-DD', so they sort and compare as text.
 */
object Schema {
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
            garmin_id TEXT, whoop_id TEXT
        )""",
        "CREATE INDEX workout_date ON workout(date)",
        """CREATE TABLE workout_km (
            workout_id INTEGER NOT NULL, km INTEGER NOT NULL,
            split_km REAL, pace_sec_per_km INTEGER, hr_avg_bpm INTEGER, hr_max_bpm INTEGER, cadence_spm INTEGER,
            climb_m INTEGER, descent_m INTEGER,
            PRIMARY KEY (workout_id, km)
        )""",
        """CREATE TABLE workout_sample (
            workout_id INTEGER NOT NULL, t_sec INTEGER NOT NULL,
            distance_km REAL, hr_bpm INTEGER, speed_kmh REAL, pace_sec_per_km INTEGER, altitude_m REAL, cadence_spm INTEGER,
            PRIMARY KEY (workout_id, t_sec)
        )""",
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

    private fun periodView(name: String, key: String) = """CREATE VIEW $name AS
        SELECT c.$key AS $key,
               count(DISTINCT c.date) AS days,
               (SELECT count(*) FROM workout w JOIN calendar k ON k.date = w.date WHERE k.$key = c.$key) AS workouts,
               (SELECT count(*) FROM workout w JOIN calendar k ON k.date = w.date WHERE k.$key = c.$key AND w.type = 'run') AS runs,
               (SELECT round(sum(w.distance_km), 1) FROM workout w JOIN calendar k ON k.date = w.date WHERE k.$key = c.$key AND w.type = 'run') AS run_km,
               (SELECT round(max(w.distance_km), 1) FROM workout w JOIN calendar k ON k.date = w.date WHERE k.$key = c.$key AND w.type = 'run') AS longest_run_km,
               (SELECT round(sum(w.moving_min)) FROM workout w JOIN calendar k ON k.date = w.date WHERE k.$key = c.$key AND w.type = 'run') AS run_min,
               (SELECT CAST(round(sum(w.moving_min * 60) / sum(w.distance_km)) AS INTEGER) FROM workout w JOIN calendar k ON k.date = w.date
                   WHERE k.$key = c.$key AND w.type = 'run' AND w.distance_km > 0 AND w.moving_min IS NOT NULL) AS run_pace_sec_per_km,
               (SELECT CAST(round(sum(w.hr_avg_bpm * w.moving_min) / sum(w.moving_min)) AS INTEGER) FROM workout w JOIN calendar k ON k.date = w.date
                   WHERE k.$key = c.$key AND w.type = 'run' AND w.hr_avg_bpm IS NOT NULL AND w.moving_min IS NOT NULL) AS run_hr_avg_bpm,
               (SELECT round(sum(coalesce(w.hr_zone4_min, 0) + coalesce(w.hr_zone5_min, 0))) FROM workout w JOIN calendar k ON k.date = w.date
                   WHERE k.$key = c.$key AND (w.hr_zone4_min IS NOT NULL OR w.hr_zone5_min IS NOT NULL)) AS hard_min,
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
        GROUP BY c.$key"""

    fun create(db: Sql) {
        tables.forEach { db.exec(it) }
        views.forEach { db.exec(it) }
    }

    /** The names Claude may read. */
    val readable = listOf("day", "workout", "body", "workout_km", "workout_sample", "note", "normal", "coverage", "calendar", "week", "month", "run", "forecast")
}
