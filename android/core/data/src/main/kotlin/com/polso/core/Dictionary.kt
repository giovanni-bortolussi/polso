package com.polso.core

/**
 * The "meaning" floor: what Claude is told about the data, with every message.
 * It says what each table and column means, its unit, where it comes from and its traps.
 * Keep it true to [Schema]: a test checks that every column named here exists, and every column that exists is named here.
 */
object Dictionary {
    val text: String = """
DATA DICTIONARY

The person's data lives in a SQLite database on their phone. You can read it with the query tool. It holds two sources:
WHOOP (a strap worn day and night: sleep, heart, recovery, strain) and Garmin (a watch worn only for training: runs and other activities),
plus the weather from Open-Meteo (at the start of each run, at night at the person's home city, and the forecast at the home city).

General rules
- Dates are text 'YYYY-MM-DD'. A night's sleep belongs to the date the person woke up.
- An empty value (NULL) means "not measured". It never means zero. avg(), min(), max() skip empty values by themselves.
- The unit is in the column name: _min minutes, _sec seconds, _km kilometres, _m metres, _bpm beats per minute, _pct percent, _ms milliseconds, _rpm breaths per minute, _spm steps per minute, _kmh km per hour, _c degrees Celsius.
- Pace is seconds per km (pace_sec_per_km). 330 means 5:30 per km. Lower is faster. Write paces as m:ss in your answer.
- Compare the person with their own normal (table normal, or the week and month views), never with other people.
- Check table coverage before you talk about a trend: it says from which date to which date each kind of data exists.

TABLE day: one row per date. Source: WHOOP.
- date
- sleep_min: time asleep in the main sleep of the night (not time in bed). in_bed_min, awake_min: time in bed, and awake in bed.
- deep_min, rem_min, light_min: sleep stages. Deep repairs the body, REM the mind.
- sleep_start_local, sleep_end_local: 'HH:MM' local time the person fell asleep and woke up.
- sleep_performance_pct: sleep got as a share of sleep needed. sleep_efficiency_pct: share of time in bed spent asleep. sleep_consistency_pct: how regular bed and wake times were. sleep_need_min: what WHOOP thinks was needed.
- disturbances: times the sleep was disturbed. nap_min: minutes asleep in naps that day. sleep_cycles: full sleep cycles in the night.
- sleep_debt_min: the part of sleep_need_min that came from earlier short nights. sleep_need_strain_min: the part that came from the day's strain.
- hrv_ms: heart rate variability during sleep (RMSSD). Higher than the person's normal means rested; lower means stress, hard training, alcohol or illness.
- resting_hr_bpm: resting heart rate during sleep. A few beats above normal can mean fatigue or a cold coming.
- breathing_rpm: breaths per minute asleep. Very stable, so +1 or more is worth noticing.
- spo2_pct: blood oxygen asleep. skin_temp_c: skin temperature asleep.
- recovery_pct: WHOOP recovery, 0 to 100, higher is better. Empty when the strap was not worn at night.
- strain: WHOOP day strain, 0 to 21, the load of the whole day. day_hr_avg_bpm, day_hr_max_bpm, day_kcal: the day's heart rate and energy.
- night_low_c, day_high_c: lowest temperature of the date (usually the early hours of that night) and highest, at the home city (Open-Meteo). Wrong when the person slept elsewhere. Warm nights (low above about 20) often mean shorter, lighter sleep and lower HRV.

TABLE workout: one row per activity. Source: Garmin for training, WHOOP for anything only the strap saw.
- id: use it to join workout_km and workout_sample. date, weekday ('Mon'...'Sun'), start_local ('YYYY-MM-DD HH:MM').
- source: 'Garmin', 'WHOOP' or 'Garmin+WHOOP' (both saw it: Garmin's details with WHOOP's strain).
- type: 'run', 'ride', 'walk', 'hike', 'swim', 'strength', 'yoga' or 'other'. garmin_type: Garmin's own name, e.g. 'trail_running', 'treadmill_running'.
- distance_km. elapsed_min: start to finish. moving_min: without pauses. pace_sec_per_km: from moving time.
- gap_sec_per_km: grade adjusted pace, what the pace would be on flat ground (Garmin).
- hr_avg_bpm, hr_max_bpm. hr_zone1_min ... hr_zone5_min: minutes in each heart rate zone; zones 4 and 5 are hard effort.
- cadence_spm: steps per minute, both feet. stride_m: stride length. climb_m, descent_m.
- effect_aerobic, effect_anaerobic: Garmin training effect, 0 to 5. effect_label: Garmin's name for the session, e.g. 'Base', 'Tempo', 'Lactate threshold', 'Vo2max', 'Recovery'.
- vo2max: Garmin's fitness estimate after that run. kcal, steps.
- Running dynamics (Garmin): power_avg_w, power_norm_w (normalized power), power_zone1_min ... power_zone5_min, ground_contact_ms, vertical_osc_cm, vertical_ratio_pct (bounce as a share of stride; lower is more economical).
- training_load: Garmin's training load of the session (EPOC based). body_battery_used: Body Battery points the session took.
- best_1k_sec, best_mile_sec, best_5k_sec: the fastest 1 km, mile and 5 km inside the activity, in seconds. Use them for personal bests over time.
- hr_drift_pct: cardiac drift of a run (aerobic decoupling, first 10 minutes left out): how much less speed per heartbeat in the second half than in the first. Under 5 means a steady heart, good endurance; high on hot days, when tired or when the run was too fast. Only for runs of 30+ minutes with samples.
- m_per_beat: metres run per heartbeat. Rises as fitness improves (same pace at a lower heart rate). Only compare runs of a similar kind.
- strain: WHOOP strain of the workout, 0 to 21. Empty when the strap did not record it.
- temp_c, feels_like_c, humidity_pct, wind_kmh, rain_mm, sky: the weather where and when the workout started (Open-Meteo, place rounded to about 10 km). Empty for treadmill and WHOOP-only workouts.
  Heat and humidity raise heart rate at the same pace (often 5 to 10 beats above about 25 feels-like), and strong wind slows the pace: compare like with like before calling a run good or bad.
- has_km, has_samples: 1 when workout_km / workout_sample have rows for this workout.
- garmin_id, whoop_id: the watches' own ids. start_clock_sec: internal (the start as a number, used to work out clock_local below).

VIEW run: the rows of workout with type = 'run', main columns only. Use it for running questions.

TABLE workout_km: one row per km (lap) of a workout. Source: Garmin. Only where workout.has_km = 1.
- workout_id, km (1, 2, 3 ...), split_km (length of this part; the last one is usually shorter), pace_sec_per_km, hr_avg_bpm, hr_max_bpm, cadence_spm, climb_m, descent_m.

TABLE workout_sample: points along a workout, one every second where the watch's own recording was downloaded, else one every few seconds. Source: Garmin. Only where workout.has_samples = 1.
- workout_id, t_sec, elapsed_sec, clock_local, distance_km (so far), hr_bpm, speed_kmh, pace_sec_per_km, altitude_m, cadence_spm, power_w (running power, where the watch measures it).
- Two clocks, never mix them up:
  t_sec is the watch's STOPWATCH. It stands still while the person is stopped (paused watch, traffic light, a break), so it runs up to about workout.moving_min, not elapsed_min.
  elapsed_sec is the REAL seconds since the start, pauses included, and clock_local ('YYYY-MM-DD HH:MM:SS') is the real time on the clock at that point.
- For any question about a time of day ("from 3 to 4 am", "after midnight", "the last half hour before I got home") filter on clock_local, for example
  WHERE workout_id = ? AND time(clock_local) >= '03:00:00' AND time(clock_local) < '04:00:00'. Never add t_sec to start_local: that ignores the pauses and gives wrong clock times.
- A pause shows as a jump: elapsed_sec moves on much more than t_sec between two rows next to each other. To list pauses, compare each row with the one before (LAG) and keep jumps of 30 seconds or more.
- For effort over the run (5-minute blocks, first half against second half) group by t_sec, so pauses do not dilute the blocks.
- elapsed_sec and clock_local are empty for a run whose detail was saved before Polso kept the clock (it is downloaded again by itself). If they are empty and workout.elapsed_min is clearly longer than moving_min, say that the clock times inside this run are not known yet: do not guess them.
- A run has thousands of rows here (an hour is about 3600): never select them all. Group them (for example by CAST(distance_km AS INTEGER), or by t_sec / 300 for 5-minute blocks), or use the chart tool, which thins them by itself.

VIEW week: one row per week (week_start is its Monday). VIEW month: one row per month ('YYYY-MM').
- days, workouts, runs, run_km, longest_run_km, run_min, run_pace_sec_per_km, run_hr_avg_bpm, hard_min (minutes in zones 4-5, all workouts),
  nights, sleep_avg_min, deep_avg_min, rem_avg_min, hrv_avg_ms, resting_hr_avg_bpm, breathing_avg_rpm, recovery_avg_pct, strain_avg.
- The newest week and month are not finished yet: say so when you compare them.

VIEW calendar: every date (date, week_start, month). Join it to find days without data.

TABLE forecast: the weather forecast at the home city, one row per hour for the next 16 days. Source: Open-Meteo. Planned runs are assumed to happen there.
- time_local ('YYYY-MM-DD HH:MM'), date, temp_c, feels_like_c, humidity_pct, wind_kmh, rain_pct (chance of rain), sky ('clear', 'cloudy', 'rain', 'fog'...).
- Good for 3 to 5 days; further ahead it is only a rough guide.

TABLE normal: the person's own normal over the last 28 days, one row per metric.
- metric (a column name of day), avg, low, high (average minus and plus the usual spread), days (how many days it is based on).

TABLE body: weight and size from WHOOP, one row per date Polso saw them (WHOOP keeps only the latest, so the history starts when Polso started saving it).
- date, weight_kg, height_m, max_hr_bpm (the maximum heart rate WHOOP uses for zones).

TABLE note: lasting things the person told the coach. date (may be empty), kind, text.

TABLE coverage: what data exists. source, what, first_date, last_date, rows, note.

SQL notes
- SQLite. Window functions and WITH work. There is no sqrt or power.
- Useful: date('now','-28 days'), strftime('%w', date) (0 = Sunday), substr(date, 1, 7) for the month.
- A query returns at most 200 rows, so add things up (GROUP BY) rather than listing raw rows.
- One SELECT per call. The data can only be read.
""".trim()
}
