package com.polso.core

/**
 * The "meaning" floor: what Claude is told about the data, with every message.
 * It says what each table and column means, its unit, where it comes from and its traps.
 * Keep it true to [Schema]: a test checks that every column named here exists, and every column that exists is named here.
 */
object Dictionary {
    val text: String = """
DATA DICTIONARY

The person's data is a SQLite database on their phone, read with the query tool. Sources: WHOOP (a strap worn day and night: sleep, heart, recovery, strain),
Garmin (a watch worn only for training) and Open-Meteo weather (at the start of each run, at the home city by night, and the forecast there).

General rules
- Dates are text 'YYYY-MM-DD'. A night's sleep belongs to the date the person woke up.
- Empty (NULL) means "not measured", never zero. avg(), min(), max() skip empty values.
- The unit is in the column name: _min minutes, _sec seconds, _km, _m metres, _bpm, _pct percent, _ms, _rpm breaths per minute, _spm steps per minute, _kmh, _c degrees Celsius.
- Pace is seconds per km: 330 means 5:30 per km, lower is faster. Write paces as m:ss.
- Compare the person with their own normal, never with other people. Check coverage before you talk about a trend.

TABLE day: one row per date. Source: WHOOP.
- date. sleep_min: time asleep in the main sleep (not time in bed). in_bed_min, awake_min. deep_min, rem_min, light_min: sleep stages.
- sleep_start_local, sleep_end_local: 'HH:MM' fell asleep and woke up.
- sleep_performance_pct: sleep got as a share of sleep needed. sleep_efficiency_pct: share of time in bed asleep. sleep_consistency_pct: how regular bed and wake times were.
- sleep_need_min: what WHOOP thinks was needed; sleep_debt_min and sleep_need_strain_min: the parts of it from earlier short nights and from the day's strain.
- disturbances, sleep_cycles, nap_min (naps that day).
- hrv_ms: heart rate variability asleep (RMSSD). Above the person's normal means rested; below means stress, hard training, alcohol or illness.
- resting_hr_bpm: asleep. A few beats above normal can mean fatigue or a cold coming.
- breathing_rpm: asleep. Very stable, so +1 or more is worth noticing. spo2_pct: blood oxygen asleep. skin_temp_c: asleep.
- recovery_pct: WHOOP recovery, 0 to 100. Empty when the strap was not worn at night.
- strain: WHOOP day strain, 0 to 21. day_hr_avg_bpm, day_hr_max_bpm, day_kcal.
- night_low_c, day_high_c: lowest and highest temperature of the date at the home city (wrong when the person slept elsewhere). Nights above about 20 often mean lighter sleep and lower HRV.

TABLE workout: one row per activity. Source: Garmin for training, WHOOP for anything only the strap saw.
- id (joins workout_km and workout_sample), date, weekday ('Mon'...'Sun'), start_local ('YYYY-MM-DD HH:MM').
- source: 'Garmin', 'WHOOP' or 'Garmin+WHOOP'. type: 'run', 'ride', 'walk', 'hike', 'swim', 'strength', 'yoga' or 'other'. garmin_type: e.g. 'trail_running', 'treadmill_running'.
- distance_km. elapsed_min: start to finish. moving_min: without pauses. pace_sec_per_km: from moving time. gap_sec_per_km: grade adjusted pace (as if flat).
- hr_avg_bpm, hr_max_bpm. hr_zone1_min ... hr_zone5_min: minutes per heart rate zone; zones 4 and 5 are hard effort.
- cadence_spm (both feet), stride_m, climb_m, descent_m, kcal, steps.
- effect_aerobic, effect_anaerobic: Garmin training effect, 0 to 5. effect_label: e.g. 'Base', 'Tempo', 'Lactate threshold', 'Vo2max', 'Recovery'. vo2max: Garmin's estimate after that run.
- power_avg_w, power_norm_w, power_zone1_min ... power_zone5_min, ground_contact_ms, vertical_osc_cm, vertical_ratio_pct (bounce as a share of stride; lower is more economical).
- training_load: Garmin's load of the session. body_battery_used. best_1k_sec, best_mile_sec, best_5k_sec: fastest stretch inside the activity, for personal bests.
- hr_drift_pct: cardiac drift (less speed per heartbeat in the second half than in the first). Under 5 is steady; high when hot, tired or too fast. Only runs of 30+ minutes with samples.
- m_per_beat: metres per heartbeat; rises with fitness. Only compare runs of a similar kind.
- strain: WHOOP strain of the workout, 0 to 21, when the strap recorded it.
- temp_c, feels_like_c, humidity_pct, wind_kmh, rain_mm, sky: weather at the start (empty for treadmill and WHOOP-only workouts).
  Heat and humidity raise heart rate at the same pace (often 5 to 10 beats above about 25 feels-like) and wind slows pace: compare like with like.
- has_km, has_samples: 1 when workout_km / workout_sample have rows. garmin_id, whoop_id, start_clock_sec: internal.

VIEW run: the workouts with type = 'run', main columns only. Use it for running questions.

TABLE workout_km: one row per km of a workout (Garmin, where has_km = 1).
- workout_id, km (1, 2, 3 ...), split_km (the last one is usually shorter), pace_sec_per_km, hr_avg_bpm, hr_max_bpm, cadence_spm, climb_m, descent_m.

TABLE workout_sample: points along a workout, about one per second (Garmin, where has_samples = 1).
- workout_id, t_sec, elapsed_sec, clock_local, distance_km (so far), hr_bpm, speed_kmh, pace_sec_per_km, altitude_m, cadence_spm, power_w.
- Two clocks, never mix them up:
  t_sec is the watch's STOPWATCH. It stands still while the person is stopped, so it runs up to about workout.moving_min, not elapsed_min.
  elapsed_sec is the REAL seconds since the start, pauses included, and clock_local ('YYYY-MM-DD HH:MM:SS') is the real time on the clock at that point.
- For any question about a time of day ("from 3 to 4 am", "the last half hour") filter on clock_local, for example
  WHERE workout_id = ? AND time(clock_local) >= '03:00:00' AND time(clock_local) < '04:00:00'. Never add t_sec to start_local: that ignores the pauses.
- A pause shows as a jump: elapsed_sec moves on much more than t_sec between two rows next to each other (compare with LAG; keep jumps of 30+ seconds).
- For effort over the run (5-minute blocks, first half against second) group by t_sec, so pauses do not dilute the blocks.
- If elapsed_sec and clock_local are empty and workout.elapsed_min is clearly longer than moving_min, say the clock times inside this run are not known yet: do not guess them.
- A run has thousands of rows: never select them all. Group them (by CAST(distance_km AS INTEGER), or t_sec / 300), or use the chart tool, which thins them itself.

VIEW week: one row per week (week_start is its Monday). VIEW month: one row per month ('YYYY-MM').
- days, workouts, runs, run_km, longest_run_km, run_min, run_pace_sec_per_km, run_hr_avg_bpm, hard_min (minutes in zones 4-5, all workouts),
  nights, sleep_avg_min, deep_avg_min, rem_avg_min, hrv_avg_ms, resting_hr_avg_bpm, breathing_avg_rpm, recovery_avg_pct, strain_avg.
- The newest week and month are not finished yet: say so when you compare them.

VIEW calendar: every date (date, week_start, month). Join it to find days without data.

TABLE forecast: hourly forecast at the home city for the next 16 days; planned runs are assumed to happen there. Good for 3 to 5 days, a rough guide beyond.
- time_local ('YYYY-MM-DD HH:MM'), date, temp_c, feels_like_c, humidity_pct, wind_kmh, rain_pct (chance of rain), sky ('clear', 'cloudy', 'rain', 'fog'...).

TABLE normal: the person's own normal over the last 28 days. metric (a column of day), avg, low, high (average minus and plus the usual spread), days.

TABLE body: date, weight_kg, height_m, max_hr_bpm (the maximum WHOOP uses for zones). From WHOOP; the history starts when Polso began saving it.

TABLE note: lasting things the person told the coach. date (may be empty), kind, text.

TABLE coverage: what data exists. source, what, first_date, last_date, rows, note.

SQL notes
- SQLite: window functions and WITH work; there is no sqrt or power. Useful: date('now','-28 days'), strftime('%w', date) (0 = Sunday).
- One read-only SELECT per call, at most 200 rows back: add things up (GROUP BY) rather than listing raw rows.
""".trim()
}
