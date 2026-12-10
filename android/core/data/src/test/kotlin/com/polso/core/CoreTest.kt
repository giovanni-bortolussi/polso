package com.polso.core

import org.json.JSONObject
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoaderTest {
    private val day = LocalDate.of(2026, 11, 10) // a Tuesday

    private fun one(db: Sql, sql: String) = db.query(sql).rows.first()

    @Test fun `a night becomes one day row with the right units`() {
        val db = Fixtures.db(Raw(whoopSleeps = listOf(Fixtures.sleep("a", day)), whoopRecoveries = listOf(Fixtures.recovery("a")), whoopCycles = listOf(Fixtures.cycle(day))))
        val t = db.query("SELECT * FROM day")
        assertEquals(1, t.rows.size)
        fun v(c: String) = t.rows[0][t.col(c)]
        assertEquals("2026-11-10", v("date"))
        assertEquals(420L, v("sleep_min")); assertEquals(90L, v("deep_min")); assertEquals(100L, v("rem_min")); assertEquals(230L, v("light_min"))
        assertEquals(450L, v("in_bed_min")); assertEquals(30L, v("awake_min")); assertEquals(7L, v("disturbances"))
        assertEquals("23:30", v("sleep_start_local")); assertEquals("07:00", v("sleep_end_local"))
        assertEquals(480L, v("sleep_need_min")); assertEquals(93.3, v("sleep_efficiency_pct")); assertEquals(14.83, v("breathing_rpm"))
        assertEquals(62.4, v("hrv_ms")); assertEquals(50.0, v("resting_hr_bpm")); assertEquals(70L, v("recovery_pct"))
        assertEquals(11.2, v("strain")); assertEquals(2500L, v("day_kcal")); assertEquals(171L, v("day_hr_max_bpm"))
        assertNull(v("nap_min"))
    }

    @Test fun `naps add up apart, unscored sleeps are left out, missing is null not zero`() {
        val db = Fixtures.db(Raw(whoopSleeps = listOf(
            Fixtures.sleep("n1", day, asleepMin = 30, deep = 5, rem = 5, nap = true), Fixtures.sleep("n2", day, asleepMin = 20, deep = 0, rem = 0, nap = true),
            Fixtures.sleep("p", day.plusDays(1), scored = false))))
        val t = db.query("SELECT date, nap_min, sleep_min, hrv_ms, strain FROM day")
        assertEquals(listOf(listOf<Any?>("2026-11-10", 50L, null, null, null)), t.rows)
    }

    @Test fun `the longest sleep of a date is the night`() {
        val db = Fixtures.db(Raw(whoopSleeps = listOf(Fixtures.sleep("short", day, asleepMin = 120, deep = 20, rem = 20, bedHour = 22), Fixtures.sleep("long", day, asleepMin = 400)),
            whoopRecoveries = listOf(Fixtures.recovery("long", hrv = 71.0), Fixtures.recovery("short", hrv = 30.0))))
        assertEquals(listOf<Any?>(400L, 71.0), one(db, "SELECT sleep_min, hrv_ms FROM day"))
    }

    @Test fun `a garmin run becomes a workout row`() {
        val db = Fixtures.db(Raw(garminActivities = listOf(Fixtures.run(7, day.atTime(18, 15)))))
        val t = db.query("SELECT * FROM workout")
        fun v(c: String) = t.rows[0][t.col(c)]
        assertEquals("2026-11-10", v("date")); assertEquals("2026-11-10 18:15", v("start_local")); assertEquals("Tue", v("weekday"))
        assertEquals("Garmin", v("source")); assertEquals("run", v("type")); assertEquals("running", v("garmin_type")); assertEquals("7", v("garmin_id"))
        assertEquals(10.0, v("distance_km")); assertEquals(55.0, v("moving_min")); assertEquals(57.0, v("elapsed_min")); assertEquals(330L, v("pace_sec_per_km"))
        assertEquals(323L, v("gap_sec_per_km")); assertEquals(150L, v("hr_avg_bpm")); assertEquals(170L, v("hr_max_bpm"))
        assertEquals(172L, v("cadence_spm")); assertEquals(1.05, v("stride_m")); assertEquals(82L, v("climb_m"))
        assertEquals(3.2, v("effect_aerobic")); assertEquals(0.0, v("effect_anaerobic")); assertEquals("Aerobic base", v("effect_label"))
        assertEquals(30.0, v("hr_zone2_min")); assertEquals(4.0, v("hr_zone4_min")); assertEquals(1.21, v("m_per_beat"))
        assertNull(v("strain")); assertNull(v("power_avg_w")); assertEquals(0L, v("has_km"))
    }

    @Test fun `the same workout on both watches is one row, others stay apart`() {
        val start = day.atTime(18, 15)
        val db = Fixtures.db(Raw(garminActivities = listOf(Fixtures.run(7, start)),
            whoopWorkouts = listOf(Fixtures.whoopWorkout("w1", start.plusMinutes(3), 52, km = 9.8), Fixtures.whoopWorkout("w2", day.atTime(7, 0), 40, sport = "weightlifting", strain = 5.5))))
        val t = db.query("SELECT source, type, strain, distance_km, hr_avg_bpm, whoop_id, hr_zone1_min FROM workout ORDER BY start_local")
        assertEquals(listOf<Any?>("WHOOP", "strength", 5.5, null, 141L, "w2", 10.0), t.rows[0])
        assertEquals(listOf<Any?>("Garmin+WHOOP", "run", 12.6, 10.0, 150L, "w1", 5.0), t.rows[1])
        assertEquals(2, t.rows.size)
    }

    @Test fun `km splits and samples come from garmin detail`() {
        val db = Fixtures.db(Raw(garminActivities = listOf(Fixtures.run(7, day.atTime(18, 15))), garminDetails = mapOf("7" to Fixtures.detail())))
        assertEquals(listOf<Any?>(1L, 1L), one(db, "SELECT has_km, has_samples FROM workout"))
        assertEquals(10L, one(db, "SELECT count(*) FROM workout_km")[0])
        assertEquals(listOf<Any?>(3L, 1.0, 327L, 143L, 153L, 170L, 8L, 6L), one(db, "SELECT km, split_km, pace_sec_per_km, hr_avg_bpm, hr_max_bpm, cadence_spm, climb_m, descent_m FROM workout_km WHERE km = 3"))
        assertEquals(661L, one(db, "SELECT count(*) FROM workout_sample")[0])
        assertEquals(listOf<Any?>(1.0, 141L, 10.9, 330L, 170L), one(db, "SELECT distance_km, hr_bpm, speed_kmh, pace_sec_per_km, cadence_spm FROM workout_sample WHERE t_sec = 330"))
    }

    @Test fun `the small form kept on the phone gives the same tables as garmin's full answer`() {
        val run = Fixtures.run(7, day.atTime(18, 15))
        val full = Fixtures.detail(); val packed = JSONObject(GarminDetail.pack(full).toString())
        assertFalse(GarminDetail.isEmpty(packed)); assertTrue(GarminDetail.isEmpty(GarminDetail.pack(JSONObject())))
        assertFalse("directTimestamp" in packed.toString())
        val a = Fixtures.db(Raw(garminActivities = listOf(run), garminDetails = mapOf("7" to full)))
        val b = Fixtures.db(Raw(garminActivities = listOf(run), garminDetails = mapOf("7" to packed)))
        listOf("SELECT * FROM workout_km ORDER BY km", "SELECT * FROM workout_sample ORDER BY t_sec", "SELECT has_km, has_samples FROM workout").forEach {
            assertEquals(a.query(it).rows, b.query(it).rows, it)
        }
        // Without laps, the packed samples still give km splits.
        val noLaps = JSONObject(GarminDetail.pack(Fixtures.detail(km = 5).also { it.remove("splits") }).toString())
        assertEquals(5, GarminDetail.kmFromSamples(GarminDetail.samples(noLaps)).size)
    }

    @Test fun `without laps the km splits are worked out from the samples`() {
        val d = Fixtures.detail(km = 5).also { it.remove("splits") }
        val db = Fixtures.db(Raw(garminActivities = listOf(Fixtures.run(7, day.atTime(18, 15), km = 5.0, movingSec = 1650.0)), garminDetails = mapOf("7" to d)))
        val t = db.query("SELECT km, split_km, pace_sec_per_km FROM workout_km ORDER BY km")
        assertEquals(5, t.rows.size)
        t.rows.forEach { assertEquals(1.0, it[1]); assertEquals(330L, it[2]) }
    }

    /** A night run that starts at 02:22:10, with the watch paused for half an hour after 20 minutes of running. */
    private fun pausedDetail(start: java.time.LocalDateTime): JSONObject {
        val keys = listOf("directTimestamp", "sumDuration", "sumDistance", "directHeartRate", "directSpeed")
        val desc = org.json.JSONArray(keys.mapIndexed { i, k -> JSONObject().put("metricsIndex", i).put("key", k) })
        val t0 = start.minusHours(1).toEpochSecond(java.time.ZoneOffset.UTC) * 1000 // GMT is one hour behind Rome in winter
        val rows = org.json.JSONArray()
        for (t in 0..4200 step 10) {
            val pause = if (t > 1200) 1800 else 0
            rows.put(JSONObject().put("metrics", org.json.JSONArray(listOf(t0 + (t + pause) * 1000L, t.toDouble(), t * 3.0, 150.0 + t / 420.0, 3.0))))
        }
        return JSONObject().put("details", JSONObject().put("metricDescriptors", desc).put("activityDetailMetrics", rows))
    }

    @Test fun `samples keep the real clock, so a pause does not shift the times after it`() {
        val start = day.atTime(2, 22, 10)
        val run = Fixtures.run(7, start, km = 12.6, movingSec = 4200.0).put("startTimeLocal", "$day 02:22:10").put("startTimeGMT", "$day 01:22:10").put("elapsedDuration", 6000.0)
        // The packed form (what the phone keeps) must carry the clock too.
        listOf(pausedDetail(start), GarminDetail.pack(pausedDetail(start))).forEach { d ->
            val db = Fixtures.db(Raw(garminActivities = listOf(run), garminDetails = mapOf("7" to d)))
            assertEquals(listOf<Any?>(0L, "$day 02:22:10"), one(db, "SELECT elapsed_sec, clock_local FROM workout_sample WHERE t_sec = 0"))
            assertEquals(listOf<Any?>(1200L, "$day 02:42:10"), one(db, "SELECT elapsed_sec, clock_local FROM workout_sample WHERE t_sec = 1200"))
            // After the pause the stopwatch says 20:10, the real clock 50:10 after the start.
            assertEquals(listOf<Any?>(3010L, "$day 03:12:20"), one(db, "SELECT elapsed_sec, clock_local FROM workout_sample WHERE t_sec = 1210"))
            // "From 3 to 4 am": the stopwatch alone would end the run at 03:32; the clock says it went on to 04:02.
            val hour = one(db, "SELECT min(t_sec), max(t_sec), count(*) FROM workout_sample WHERE time(clock_local) >= '03:00:00' AND time(clock_local) < '04:00:00'")
            assertEquals(listOf<Any?>(1210L, 4060L, 286L), hour)
            assertEquals("$day 04:02:10", one(db, "SELECT max(clock_local) FROM workout_sample")[0])
            // The pause can be found as a jump of the real clock over the stopwatch.
            val jump = one(db, "SELECT t_sec, gap FROM (SELECT t_sec, (elapsed_sec - LAG(elapsed_sec) OVER (ORDER BY t_sec)) - (t_sec - LAG(t_sec) OVER (ORDER BY t_sec)) AS gap FROM workout_sample) WHERE gap >= 30")
            assertEquals(listOf<Any?>(1210L, 1800L), jump)
        }
    }

    @Test fun `old detail without a clock has empty clock times, not wrong ones`() {
        // The form Polso kept before: every sample as its own named values, and no clock.
        val rows = GarminDetail.samples(Fixtures.detail()).map { r -> JSONObject().also { o -> r.forEach { (k, v) -> if (v != null && k != "epoch_sec") o.put(k, v) } } }
        val old = JSONObject().put("packed_km", GarminDetail.pack(Fixtures.detail()).getJSONArray("packed_km")).put("packed_samples", org.json.JSONArray(rows))
        val db = Fixtures.db(Raw(garminActivities = listOf(Fixtures.run(7, day.atTime(18, 15))), garminDetails = mapOf("7" to old)))
        assertEquals(listOf<Any?>(661L, 0L, 0L), one(db, "SELECT count(*), count(elapsed_sec), count(clock_local) FROM workout_sample"))
    }

    @Test fun `run detail stays in the database between loads and is only read again when it changes`() {
        val runs = listOf(Fixtures.run(7, day.atTime(18, 15)), Fixtures.run(8, day.plusDays(1).atTime(18, 15)))
        val db = Fixtures.db(Raw(garminActivities = runs, garminDetails = mapOf("7" to Fixtures.detail(), "8" to Fixtures.detail(km = 5))))
        fun counts() = db.query("SELECT w.garmin_id, w.has_km, w.has_samples, (SELECT count(*) FROM workout_km k WHERE k.workout_id = w.id), (SELECT count(*) FROM workout_sample s WHERE s.workout_id = w.id), w.hr_drift_pct IS NOT NULL FROM workout w ORDER BY w.id").rows
        val first = counts()
        assertEquals(listOf<Any?>("7", 1L, 1L, 10L, 661L, 1L), first[0]); assertEquals(listOf<Any?>("8", 1L, 1L, 5L, 331L, 0L), first[1])
        // The phone's way: the records come again without any detail, and what was read before is still there.
        Loader.load(db, Raw(garminActivities = runs), Fixtures.zone, Fixtures.today)
        assertEquals(first, counts())
        // A new run earlier in time moves the ids along; the detail follows its own run.
        Loader.load(db, Raw(garminActivities = runs + Fixtures.run(6, day.minusDays(1).atTime(18, 15))), Fixtures.zone, Fixtures.today)
        assertEquals(listOf<Any?>("6", 0L, 0L, 0L, 0L, 0L), counts()[0]); assertEquals(first, counts().drop(1))
        // One run's detail changes: only that run's rows are replaced. One run goes: its rows go.
        db.tx { Loader.detail(db, "8", Fixtures.detail(km = 3), "new", null); Loader.dropDetail(db, "7") }
        Loader.load(db, Raw(garminActivities = runs), Fixtures.zone, Fixtures.today)
        assertEquals(listOf<Any?>("7", 0L, 0L, 0L, 0L, 0L), counts()[0]); assertEquals(3L, counts()[1][3])
        assertEquals(mapOf("8" to "new"), Loader.detailStamps(db))
    }

    /** Writes a small FIT file the way a watch does: definitions, then messages, lowest byte first. */
    private class FitWriter {
        val out = java.io.ByteArrayOutputStream()
        fun define(local: Int, global: Int, vararg fields: Pair<Int, Int>) {
            out.write(0x40 or local); out.write(0); out.write(0); out.write(global and 0xFF); out.write(global shr 8); out.write(fields.size)
            fields.forEach { (num, size) -> out.write(num); out.write(size); out.write(if (size == 1) 2 else if (size == 2) 0x84 else 0x86) }
        }
        fun message(local: Int, vararg values: Pair<Long, Int>) {
            out.write(local)
            values.forEach { (v, size) -> for (i in 0 until size) out.write(((v shr (8 * i)) and 0xFF).toInt()) }
        }
        fun file(): ByteArray {
            val data = out.toByteArray(); val n = data.size
            val head = byteArrayOf(14, 0x20, 0, 0, (n and 0xFF).toByte(), ((n shr 8) and 0xFF).toByte(), ((n shr 16) and 0xFF).toByte(), 0, '.'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'T'.code.toByte(), 0, 0)
            return head + data + byteArrayOf(0, 0)
        }
    }

    @Test fun `a FIT file gives one sample a second, with the stopwatch standing still in a pause`() {
        val w = FitWriter()
        val t0 = 1_100_000_000L // FIT time: seconds since the end of 1989
        w.define(0, 21, 253 to 4, 0 to 1, 1 to 1)                                   // events: time, event, type
        w.define(1, 20, 253 to 4, 0 to 4, 1 to 4, 5 to 4, 3 to 1, 4 to 1, 73 to 4, 78 to 4, 7 to 2) // records: time, lat, long, distance, hr, cadence, speed, height, power
        w.define(2, 49, 0 to 2)                                                     // some other message, to be stepped over
        w.message(0, t0 to 4, 0L to 1, 0L to 1)                                     // stopwatch started
        fun record(t: Long, metres: Long, hr: Long) = w.message(1, t0 + t to 4, 523_000_000L to 4, 87_000_000L to 4, metres * 100 to 4, hr to 1, 85L to 1, 3000L to 4, (120 + 500) * 5L to 4, 0xFFFFL to 2)
        for (t in 0L..600) { record(t, t * 3, 150); if (t == 300L) w.message(2, 7L to 2) }
        w.message(0, t0 + 600 to 4, 0L to 1, 4L to 1)                               // stopped
        w.message(0, t0 + 2400 to 4, 0L to 1, 0L to 1)                              // started again half an hour later
        for (t in 2401L..3000) record(t, 1800 + (t - 2400) * 3, 0xFF)
        w.message(0, t0 + 3000 to 4, 0L to 1, 4L to 1)
        val r = Fit.read(w.file())
        assertEquals(1201, r.samples.size); assertEquals(1200, r.timerSec); assertEquals(2, r.pauses)
        val first = r.samples.first(); val after = r.samples[601]; val last = r.samples.last()
        assertEquals(mapOf<String, Any?>("t_sec" to 0, "epoch_sec" to t0 + 631065600L, "distance_km" to 0.0, "hr_bpm" to 150, "speed_kmh" to 10.8,
            "pace_sec_per_km" to 333, "altitude_m" to 120.0, "cadence_spm" to 170, "power_w" to null), first)
        // The first point after the pause: one second on the stopwatch, half an hour on the clock. No heart rate there.
        assertEquals(601, after["t_sec"]); assertEquals(t0 + 2401 + 631065600L, after["epoch_sec"]); assertNull(after["hr_bpm"])
        assertEquals(1200, last["t_sec"]); assertEquals(3.6, last["distance_km"])
        // Where you ran is not read at all.
        assertTrue(r.samples.none { s -> s.keys.any { "lat" in it || "long" in it } })

        // In the database: packed as the phone keeps it, then asked about by the clock.
        val start = java.time.Instant.ofEpochSecond(t0 + 631065600L)
        val at = java.time.LocalDateTime.ofInstant(start, java.time.ZoneOffset.ofHours(1))
        val run = Fixtures.run(7, at, km = 3.6, movingSec = 1200.0).put("startTimeLocal", at.toString().replace('T', ' ')).put("startTimeGMT", at.minusHours(1).toString().replace('T', ' '))
        val packed = GarminDetail.pack(GarminDetail.kmFromSamples(r.samples), r.samples, GarminDetail.PACK_VERSION)
        val db = Fixtures.db(Raw(garminActivities = listOf(run), garminDetails = mapOf("7" to JSONObject(packed.toString()))))
        assertEquals(listOf<Any?>(1201L, 3000L, 1200L), one(db, "SELECT count(*), max(elapsed_sec), max(t_sec) FROM workout_sample"))
        assertEquals(listOf<Any?>(601L, 2401L), one(db, "SELECT t_sec, elapsed_sec FROM workout_sample WHERE elapsed_sec > 600 ORDER BY elapsed_sec LIMIT 1"))
        assertEquals(listOf<Any?>(4L, 333L), one(db, "SELECT count(*), min(pace_sec_per_km) FROM workout_km"))
    }

    @Test fun `a damaged FIT file gives what could be read, not an error`() {
        assertTrue(Fit.read(ByteArray(0)).samples.isEmpty()); assertTrue(Fit.read("not a fit file at all".toByteArray()).samples.isEmpty())
        val w = FitWriter(); w.define(1, 20, 253 to 4, 3 to 1); for (t in 0L..9) w.message(1, 1_100_000_000L + t to 4, 150L to 1)
        val whole = w.file()
        assertEquals(10, Fit.read(whole).samples.size)
        assertEquals(8, Fit.read(whole.copyOf(whole.size - 12)).samples.size)
    }

    @Test fun `odd garmin detail gives nothing rather than failing`() {
        listOf(JSONObject(), JSONObject("""{"splits":"x","details":[]}"""), JSONObject("""{"splits":{"lapDTOs":[{"distance":null}]},"details":{"metricDescriptors":[],"activityDetailMetrics":[{"metrics":[1]}]}}""")).forEach {
            assertTrue(GarminDetail.km(it).isEmpty()); assertTrue(GarminDetail.samples(it).isEmpty())
        }
    }

    @Test fun `long recordings are thinned`() {
        val s = GarminDetail.samples(Fixtures.detail(km = 42))
        assertEquals(GarminDetail.MAX_SAMPLES, s.size)
        assertEquals(0, s.first()["t_sec"])
    }

    @Test fun `nine months load, with normals, coverage, notes and loading twice gives the same`() {
        val raw = Fixtures.nineMonths()
        val db = Fixtures.db(raw)
        fun counts() = listOf("day", "workout", "workout_km", "workout_sample", "note", "normal", "coverage").map { db.query("SELECT count(*) FROM $it").rows[0][0] }
        val first = counts()
        assertEquals(270L, first[0]); assertEquals(2L, first[4]); assertEquals(10L, first[5]); assertEquals(10L, first[6])
        Loader.load(db, raw, Fixtures.zone, Fixtures.today)
        assertEquals(first, counts())
        // Sunday long runs were seen by both watches; Wednesday strength only by the strap.
        assertEquals(0L, one(db, "SELECT count(*) FROM workout WHERE weekday = 'Sun' AND source <> 'Garmin+WHOOP'")[0])
        assertEquals(0L, one(db, "SELECT count(*) FROM workout WHERE type = 'strength' AND source <> 'WHOOP'")[0])
        val n = one(db, "SELECT avg, low, high, days FROM normal WHERE metric = 'hrv_ms'")
        assertEquals(28L, n[3]); assertTrue((n[1] as Double) < (n[0] as Double) && (n[0] as Double) < (n[2] as Double))
        val c = one(db, "SELECT first_date, last_date, rows FROM coverage WHERE what LIKE 'nights%'")
        assertEquals(listOf<Any?>("2026-03-09", "2026-12-03", 270L), c)
    }
}

class ViewsTest {
    private val db = Fixtures.db()

    @Test fun `weeks start on monday and cover every date`() {
        val t = db.query("SELECT week_start, days, strftime('%w', week_start) FROM week ORDER BY week_start")
        t.rows.forEach { assertEquals("1", it[2]) }
        assertEquals(270L, t.rows.sumOf { it[1] as Long })
        assertEquals(270L, db.query("SELECT count(*) FROM calendar").rows[0][0])
    }

    @Test fun `a week's numbers match the rows they are made from`() {
        val w = db.query("SELECT * FROM week WHERE week_start = '2026-11-16'")
        fun v(c: String) = w.rows[0][w.col(c)]
        val runs = db.query("SELECT distance_km, moving_min, hr_avg_bpm FROM workout WHERE type = 'run' AND date BETWEEN '2026-11-16' AND '2026-11-22'").rows
        assertEquals(3L, v("runs")); assertEquals(4L, v("workouts")); assertEquals(7L, v("days")); assertEquals(7L, v("nights"))
        assertEquals(34.0, v("run_km")); assertEquals(18.0, v("longest_run_km"))
        val km = runs.sumOf { it[0] as Double }; val min = runs.sumOf { it[1] as Double }
        assertEquals(Math.round(min * 60 / km), v("run_pace_sec_per_km"))
        assertEquals(Math.round(runs.sumOf { (it[2] as Long) * (it[1] as Double) } / min), v("run_hr_avg_bpm"))
        val sleep = db.query("SELECT avg(sleep_min) FROM day WHERE date BETWEEN '2026-11-16' AND '2026-11-22'").rows[0][0] as Double
        assertEquals(Math.round(sleep), v("sleep_avg_min"))
        // 3 runs x 5 hard minutes from Garmin's zones; the strap's zones are only used where Garmin had none (the strength session: 2 min).
        assertEquals(17.0, v("hard_min"))
    }

    @Test fun `months add up to the same total as the runs`() {
        val total = db.query("SELECT round(sum(distance_km), 1) FROM run").rows[0][0] as Double
        val months = db.query("SELECT sum(run_km), count(*) FROM month").rows[0]
        assertEquals(total, (months[0] as Double), 0.01)
        assertEquals(10L, months[1])
    }

    @Test fun `week and month stay quick with two years of history`() {
        // Two years of nights and one or two workouts a day: the old week view took over a second here, and far more on a phone.
        val db = JdbcSql().also { Schema.create(it) }
        val start = LocalDate.of(2025, 1, 1)
        db.tx {
            var id = 0
            repeat(730) { i ->
                val d = start.plusDays(i.toLong()).toString()
                db.exec("INSERT INTO day (date, sleep_min, hrv_ms) VALUES (?, ?, ?)", listOf(d, 420, 55.0))
                repeat(1 + i % 2) { j ->
                    db.exec("INSERT INTO workout (id, date, start_local, weekday, source, type, distance_km, moving_min, hr_avg_bpm) VALUES (?, ?, ?, 'Mon', 'garmin', ?, 8.0, 45.0, 140)",
                        listOf(++id, d, d, if (j == 0) "run" else "strength"))
                }
            }
        }
        val t0 = System.nanoTime()
        val weeks = db.query("SELECT * FROM week ORDER BY week_start DESC LIMIT 40")
        val months = db.query("SELECT * FROM month")
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(40, weeks.rows.size); assertEquals(24, months.rows.size)
        assertTrue(ms < 300, "week and month took $ms ms")
    }

    @Test fun `a week without runs or nights shows empty, not zero`() {
        val d = LocalDate.of(2026, 11, 2)
        val db = Fixtures.db(Raw(whoopSleeps = listOf(Fixtures.sleep("a", d), Fixtures.sleep("b", d.plusDays(14)))))
        val t = db.query("SELECT week_start, runs, run_km, run_pace_sec_per_km, nights, sleep_avg_min, hard_min FROM week ORDER BY week_start")
        assertEquals(3, t.rows.size)
        assertEquals(listOf<Any?>("2026-11-09", 0L, null, null, 0L, null, null), t.rows[1])
    }
}

class QueryTest {
    private val db = Fixtures.db()

    @Test fun `only reading is allowed`() {
        listOf("DELETE FROM day", "select 1; drop table day", "UPDATE day SET strain = 0", "PRAGMA table_info(day)", "with x as (select 1) insert into note values (1,2,3)",
            "attach database 'x' as y", "", "-- nothing", "select load_extension('x')", "REPLACE INTO note VALUES (1,2,3)", "create table x(a)",
            // Tricks: a second statement hidden behind a comment or a text value, odd capitals, brackets, a line break before the command.
            "select 1 /* ; */ ; drop table day", "select 'a''b'; delete from day", "SeLeCt 1;\nDeLeTe FROM day", "with x as (select 1)\ndelete from day",
            "select * from [day]; update [day] set strain = 0", "select 1 -- ok\n; drop table day", "\n\tinsert into note values (1,2,3)", "select \"a'\"; delete from day --'",
            "vacuum", "reindex day", "detach database main", "select 1 where 1 in (select 1); pragma query_only = 0").forEach {
            assertTrue(Query.check(it).isFailure, it)
        }
        listOf("select 'never closed", "select 1 /* never closed", "select \"a").forEach { assertTrue(Query.check(it).isFailure, it) }
        // What runs is the checked text: a comment cannot carry anything past the check.
        assertEquals("select 1", Query.check("select 1 -- x\n ;").getOrThrow())
        assertEquals(1, Query.run(db, "select 'a;b' AS t, \"date\" FROM day LIMIT 1 -- first", "x").second.rows)
        listOf("select * from day", "  WITH a AS (SELECT 1) SELECT * FROM a;", "SELECT text FROM note WHERE text LIKE '%update; delete%'", "select 1 -- a comment with drop",
            "/* create */ select replace(date, '-', '/') from day", "SELECT \"date\" FROM day",
            "select '--' AS dashes, \"a;b\" FROM (select 1 AS \"a;b\")", "select 'it''s; fine' -- done;", "select [date], `date` from day /* all */").forEach {
            assertTrue(Query.check(it).isSuccess, it)
        }
    }

    @Test fun `results are text with a header, and long ones are cut with a hint`() {
        val (text, l) = Query.run(db, "SELECT date, sleep_min, hrv_ms FROM day ORDER BY date LIMIT 2", "First nights")
        assertEquals("date | sleep_min | hrv_ms\n2026-03-09 | 401 | 56\n2026-03-10 | 402 | 57", text)
        assertEquals(2, l.rows); assertNull(l.error); assertEquals("First nights", l.why)
        val (long, l2) = Query.run(db, "SELECT * FROM day", "All days")
        assertEquals(Query.MAX_ROWS, l2.rows)
        assertTrue(long.length <= Query.MAX_CHARS + 200); assertTrue("Only the first" in long)
        assertTrue(Query.run(db, "SELECT date FROM day WHERE date > '2030-01-01'", "x").first.startsWith("No rows"))
    }

    @Test fun `mistakes come back as text claude can read`() {
        val (text, l) = Query.run(db, "SELECT sleep_hours FROM day", "x")
        assertTrue(text.startsWith("Error:")); assertTrue("sleep_hours" in text); assertNotNull(l.error)
        val (t2, l2) = Query.run(db, "DROP TABLE day", "x")
        assertTrue("not allowed" in t2 || "Only SELECT" in t2); assertNotNull(l2.error)
        assertEquals(270L, db.query("SELECT count(*) FROM day").rows[0][0])
    }

    @Test fun `the dictionary names every column, and only columns that exist`() {
        val text = Dictionary.text
        Schema.readable.forEach { name ->
            assertTrue(Regex("\\b$name\\b").containsMatchIn(text), "dictionary does not mention $name")
            db.query("SELECT * FROM $name LIMIT 1").columns.forEach { c ->
                val known = Regex("\\b$c\\b").containsMatchIn(text) || c.matches(Regex("(hr|power)_zone[1-5]_min"))
                assertTrue(known, "dictionary does not mention $name.$c")
            }
        }
        // Every word in the dictionary that looks like a column (has a unit ending) must be a real column.
        val all = Schema.readable.flatMap { db.query("SELECT * FROM $it LIMIT 1").columns }.toSet()
        Regex("\\b[a-z0-9]+(?:_[a-z0-9]+)*_(?:min|bpm|km|pct|ms|rpm|spm|kmh|m|c|w|cm|local|id)\\b").findAll(text).map { it.value }.toSet().filter { it !in Schema.readable }.forEach {
            assertTrue(it in all, "dictionary names $it, which is not a column")
        }
    }

    @Test fun `the examples a coach would write all run`() {
        listOf(
            "SELECT month, run_km, run_pace_sec_per_km, run_hr_avg_bpm, hrv_avg_ms FROM month ORDER BY month",
            "SELECT k.km, k.pace_sec_per_km, k.hr_avg_bpm FROM workout_km k JOIN run r ON r.id = k.workout_id WHERE r.date = (SELECT max(date) FROM run WHERE has_km = 1) ORDER BY k.km",
            "SELECT CAST(distance_km AS INTEGER) AS km, round(avg(hr_bpm)) FROM workout_sample WHERE workout_id = (SELECT max(id) FROM workout WHERE has_samples = 1) GROUP BY 1",
            "SELECT date, hrv_ms, avg(hrv_ms) OVER (ORDER BY date ROWS BETWEEN 6 PRECEDING AND CURRENT ROW) AS hrv_7d FROM day ORDER BY date DESC LIMIT 30",
            "SELECT c.date FROM calendar c LEFT JOIN day d ON d.date = c.date WHERE d.sleep_min IS NULL",
            "SELECT d.date, d.recovery_pct, w.distance_km FROM day d JOIN workout w ON w.date = date(d.date, '-1 day') WHERE w.type = 'run' AND w.distance_km > 15",
            "SELECT weekday, count(*), round(avg(distance_km), 1) FROM run GROUP BY weekday",
            "SELECT n.metric, n.low, n.high FROM normal n", "SELECT * FROM coverage", "SELECT * FROM note",
        ).forEach { val (text, l) = Query.run(db, it, "x"); assertNull(l.error, "$it -> $text"); assertTrue(l.rows > 0 || "LEFT JOIN day" in it, it) }
    }
}

class ChartTest {
    private val db = Fixtures.db()
    private fun recipe(s: String) = JSONObject(s)

    @Test fun `bars per month, pace as m ss`() {
        val (c, l) = Charts.build(db, recipe("""{"title":"Running by month","kind":"bars","sql":"SELECT month, run_km, run_pace_sec_per_km FROM month ORDER BY month","x":"month",
            "y":[{"column":"run_km","label":"Distance","unit":"km"},{"column":"run_pace_sec_per_km","label":"Pace"}]}"""))
        assertNull(l.error); assertNotNull(c)
        assertEquals(10, c.x.size); assertEquals("2026-03", c.x.first()); assertEquals("bars", c.kind)
        assertEquals(listOf("number", "pace"), c.series.map { it.format })
        assertEquals(c, ChartData.fromJson(JSONObject(c.toJson().toString())))
        assertTrue("Running by month" in Charts.describe(c))
    }

    @Test fun `a line along a run is thinned to fit a phone, sleep is h mm, gaps stay gaps`() {
        val (c, _) = Charts.build(db, recipe("""{"title":"Heart rate","kind":"line","sql":"SELECT t_sec / 60.0 AS minute, hr_bpm FROM workout_sample ORDER BY t_sec","x":"minute","y":[{"column":"hr_bpm","label":"Heart rate","unit":"bpm"}]}"""))
        assertEquals(Charts.MAX_LINE_POINTS, c!!.x.size)
        val (s, _) = Charts.build(db, recipe("""{"title":"Sleep","kind":"line","sql":"SELECT c.date, d.sleep_min FROM calendar c LEFT JOIN (SELECT * FROM day WHERE date <> '2026-11-30') d ON d.date = c.date WHERE c.date >= '2026-11-24' ORDER BY 1","x":"date","y":[{"column":"sleep_min","label":"Sleep"}]}"""))
        assertEquals("duration", s!!.series[0].format); assertEquals(10, s.x.size); assertNull(s.series[0].values[6]); assertNotNull(s.series[0].values[5])
        assertEquals(s, ChartData.fromJson(JSONObject(s.toJson().toString())))
    }

    @Test fun `bad recipes are explained, not drawn`() {
        fun err(r: String) = Charts.build(db, recipe(r)).also { assertNull(it.first) }.second.error!!
        assertTrue("not in the result" in err("""{"title":"t","kind":"line","sql":"SELECT date, hrv_ms FROM day","x":"date","y":[{"column":"hrv","label":"HRV"}]}"""))
        assertTrue("too many" in err("""{"title":"t","kind":"bars","sql":"SELECT date, hrv_ms FROM day","x":"date","y":[{"column":"hrv_ms","label":"HRV"}]}"""))
        assertTrue("at least 2" in err("""{"title":"t","kind":"line","sql":"SELECT date, hrv_ms FROM day LIMIT 1","x":"date","y":[{"column":"hrv_ms","label":"HRV"}]}"""))
        assertTrue("kind" in err("""{"title":"t","kind":"pie","sql":"SELECT date, hrv_ms FROM day","x":"date","y":[{"column":"hrv_ms","label":"HRV"}]}"""))
        assertTrue("allowed" in err("""{"title":"t","kind":"line","sql":"DELETE FROM day","x":"date","y":[{"column":"hrv_ms","label":"HRV"}]}"""))
        assertTrue("no numbers" in err("""{"title":"t","kind":"line","sql":"SELECT date, sleep_start_local FROM day","x":"date","y":[{"column":"sleep_start_local","label":"Bed"}]}"""))
        assertTrue("1 to 3" in err("""{"title":"t","kind":"line","sql":"SELECT date FROM day","x":"date","y":[]}"""))
    }
}

class SummaryTest {
    @Test fun `the summary shows coverage, the body's response, recent days, weeks and runs`() {
        val s = Summary.build(Fixtures.db(), Fixtures.today)
        println(s)
        assertTrue(s.startsWith("Today is Thursday 3 December 2026 (2026-12-03)."))
        assertTrue("- WHOOP nights (sleep, HRV, recovery): 270, from 2026-03-09 to 2026-12-03" in s)
        // The body's response: every night number against the 30- and 90-day usual, load, sleep against need, mornings after, efficiency.
        val body = s.substringAfter("HOW THE BODY IS RESPONDING").substringBefore("LAST 14 DAYS")
        listOf("hrv_ms", "resting_hr_bpm", "breathing_rpm", "skin_temp_c", "sleep_min", "deep_min", "rem_min", "recovery_pct").forEach { m ->
            val line = body.lines().first { it.startsWith("$m | ") }.split(" | ")
            assertEquals(7, line.size, m); assertTrue(" to " in line[3] && " to " in line[4], m)
            assertTrue(line[5] in setOf("below", "inside", "above") && line[6] in setOf("below", "inside", "above"), m)
        }
        assertTrue(Regex("sleep_min \\| \\d:\\d\\d \\| \\d:\\d\\d \\| \\d:\\d\\d to \\d:\\d\\d").containsMatchIn(body))
        assertTrue(Regex("Sleep against need, last 7 measured nights: slept \\d+:\\d\\d of \\d+:\\d\\d needed").containsMatchIn(body))
        assertTrue(Regex("Training load .*: \\d+ in the last 7 days against \\d+ per week over the last 28 days, ratio \\d\\.\\d\\d").containsMatchIn(body))
        assertTrue(Regex("Running: \\d+\\.\\d km in the last 7 days against \\d+\\.\\d km per week").containsMatchIn(body))
        assertTrue("WHOOP day strain: " in body)
        // The Sunday long run (18 km against an average of about 11) and the Thursday tempo count; the mornings after are compared with the usual.
        val after = body.substringAfter("The mornings after").lines().filter { it.startsWith("- 2026-") }
        assertEquals(3, after.size)
        assertTrue(after.any { "2026-11-29 Sun run 18.0 km" in it && Regex("next morning: hrv \\d+(\\.\\d)? \\([+-]\\d+(\\.\\d)?\\), resting hr").containsMatchIn(it) && "morning after that: hrv" in it }, after.joinToString("\n"))
        assertTrue(after.none { "2026-12-03" in it }) // today's session has no morning after yet
        assertTrue(Regex("Easy-run efficiency .*: \\d\\.\\d\\d over the last 4 weeks \\(\\d+ runs\\) against \\d\\.\\d\\d").containsMatchIn(body))
        assertEquals(14, s.substringAfter("LAST 14 DAYS").substringBefore("LAST 12 WEEKS").lines().count { it.startsWith("2026-") })
        assertTrue("2026-11-22 | " in s && "run 18.0 km" in s && "strain 12.6" in s)
        assertEquals(12, s.substringAfter("LAST 12 WEEKS").substringBefore("RUNS OF THE LAST 6 WEEKS").lines().count { it.startsWith("2026-") })
        val runs = s.substringAfter("RUNS OF THE LAST 6 WEEKS").lines().filter { it.matches(Regex("^\\d+ \\|.*")) }
        assertEquals(18, runs.size); assertTrue("98 older runs are in view run" in s)
        assertTrue(Regex("\\d+ \\| 2026-12-03 \\| Thu \\| 8 \\| \\d:\\d\\d \\| \\d+ \\| Tempo \\| 82 \\| yes").containsMatchIn(s))
        assertTrue(s.length < 9_000, "summary is ${s.length} characters")
    }

    @Test fun `a week that jumps is called a jump, and a bad night is called below`() {
        val raw = Fixtures.nineMonths()
        // A much longer run today, and a night with very low HRV.
        val runs = raw.garminActivities + Fixtures.run(9999, Fixtures.today.atTime(7, 0), km = 30.0, movingSec = 30 * 330.0).put("hrTimeInZone_4", 7200.0)
        val recs = raw.whoopRecoveries.map { r -> if (r.getString("sleep_id") == "s${Fixtures.today.toEpochDay().toInt()}") Fixtures.recovery(r.getString("sleep_id"), hrv = 30.0, rhr = 60, score = 20) else r }
        val s = Summary.build(Fixtures.db(Raw(raw.whoopSleeps, recs, raw.whoopCycles, raw.whoopWorkouts, runs, raw.garminDetails)), Fixtures.today)
        val body = s.substringAfter("HOW THE BODY IS RESPONDING").substringBefore("LAST 14 DAYS")
        val hrv = body.lines().first { it.startsWith("hrv_ms | ") }.split(" | "); val rhr = body.lines().first { it.startsWith("resting_hr_bpm | ") }.split(" | ")
        assertEquals("30", hrv[1]); assertEquals("below", hrv[5]); assertEquals("above", rhr[5])
        val ratio = Regex("ratio (\\d\\.\\d\\d)").find(body)!!.groupValues[1].toDouble()
        assertTrue(ratio > 1.5, "ratio $ratio")
    }

    @Test fun `a few days of data give no body response rather than a wrong one`() {
        val few = (0..2L).map { Fixtures.today.minusDays(it) }
        val raw = Raw(whoopSleeps = few.map { Fixtures.sleep("s$it", it) }, whoopRecoveries = few.map { Fixtures.recovery("s$it") })
        val s = Summary.build(Fixtures.db(raw), Fixtures.today)
        assertFalse("HOW THE BODY IS RESPONDING" in s); assertTrue("LAST 14 DAYS" in s)
    }

    @Test fun `an empty database says so and does not fail`() {
        val s = Summary.build(Fixtures.db(Raw()), Fixtures.today)
        assertTrue("Nothing yet" in s); assertTrue("(no data in these days)" in s); assertFalse("RUNS OF THE LAST" in s); assertFalse("HOW THE BODY" in s)
    }

    @Test fun `times are written the way people read them`() {
        assertEquals("7:05", Summary.hm(425)); assertEquals("5:30", Summary.pace(330L)); assertEquals("", Summary.hm(null))
    }
}

class AgentTest {
    private val db = Fixtures.db()
    private fun use(id: String, name: String, json: String) = Part.ToolUse(id, name, JSONObject(json))
    private fun ask(q: String) = listOf(Msg(true, listOf(Part.Text(q))))

    /** A pretend Claude that plays back [turns] and records what it was sent. */
    private class Script(vararg val turns: Reply) : Llm {
        val seen = mutableListOf<List<Msg>>(); val toolCounts = mutableListOf<Int>()
        override fun send(system: String, messages: List<Msg>, tools: List<ToolDef>): Reply {
            seen += messages.toList(); toolCounts += tools.size
            return turns[minOf(seen.size - 1, turns.size - 1)]
        }
    }

    @Test fun `claude looks up, draws, then answers`() {
        val raw1 = Any()
        val llm = Script(
            Reply(listOf(Part.Text("Let me look."), use("t1", "query", """{"why":"Running, month by month","sql":"SELECT month, run_km FROM month ORDER BY month"}"""),
                use("t2", "chart", """{"title":"Km per month","kind":"bars","sql":"SELECT month, run_km FROM month ORDER BY month","x":"month","y":[{"column":"run_km","label":"Distance","unit":"km"}]}""")), "tool_use", raw1, 1000, 50, 0, 900),
            Reply(listOf(Part.Text("You ran most in August.")), "end_turn", null, 1200, 30, 900, 0),
        )
        val a = Agent.run(llm, db, "sys", ask("How is my running going?"))
        assertEquals("You ran most in August.", a.text)
        assertEquals(listOf("Running, month by month", "Km per month"), a.lookups.map { it.why })
        assertEquals(1, a.charts.size); assertEquals(2, a.requests)
        assertEquals(listOf(2200L, 80L, 900L, 900L), listOf(a.inputTokens, a.outputTokens, a.cacheReadTokens, a.cacheWriteTokens))
        // The second request carries Claude's own turn untouched, then both tool results in one message.
        val second = llm.seen[1]
        assertEquals(3, second.size); assertTrue(second[1].raw === raw1); assertFalse(second[1].fromPerson)
        val results = second[2].parts.filterIsInstance<Part.ToolResult>()
        assertEquals(listOf("t1", "t2"), results.map { it.id }); assertTrue(second[2].fromPerson)
        assertTrue(results[0].text.startsWith("month | run_km")); assertTrue(results[1].text.startsWith("Chart drawn"))
    }

    @Test fun `a wrong query is sent back so claude can fix it`() {
        val llm = Script(
            Reply(listOf(use("a", "query", """{"why":"Sleep","sql":"SELECT sleep_hours FROM day"}""")), "tool_use", null),
            Reply(listOf(use("b", "query", """{"why":"Sleep","sql":"SELECT avg(sleep_min) FROM day"}""")), "tool_use", null),
            Reply(listOf(Part.Text("About seven hours.")), "end_turn", null),
        )
        val a = Agent.run(llm, db, "sys", ask("How much do I sleep?"))
        assertEquals("About seven hours.", a.text)
        assertTrue((llm.seen[1].last().parts[0] as Part.ToolResult).error)
        assertFalse((llm.seen[2].last().parts[0] as Part.ToolResult).error)
        assertEquals(listOf(true, false), a.lookups.map { it.error != null })
    }

    @Test fun `queries that keep failing are stopped too`() {
        // Ten rounds of three wrong queries each: failed ones do not count as lookups, but there is still an end to them.
        val bad = use("q", "query", """{"why":"Wrong","sql":"SELECT nope FROM day"}""")
        val llm = Script(Reply(listOf(bad, bad, bad), "tool_use", null))
        val a = Agent.run(llm, db, "sys", ask("x"))
        assertEquals(16, a.lookups.size); assertTrue(a.lookups.all { it.error != null })
        val last = llm.seen.last().last().parts.filterIsInstance<Part.ToolResult>()
        assertTrue(last.all { it.error && "Too many tries" in it.text })
    }

    @Test fun `lookups and charts are capped, and a claude that never stops is stopped`() {
        val llm = Script(Reply(listOf(Part.Text("Looking."), use("q", "query", """{"why":"Days","sql":"SELECT count(*) FROM day"}"""),
            use("c", "chart", """{"title":"HRV","kind":"line","sql":"SELECT date, hrv_ms FROM day ORDER BY date","x":"date","y":[{"column":"hrv_ms","label":"HRV","unit":"ms"}]}""")), "tool_use", null))
        val a = Agent.run(llm, db, "sys", ask("x"), maxLookups = 3)
        assertEquals(10, a.requests); assertEquals(Agent.MAX_CHARTS, a.charts.size); assertEquals("Looking.", a.text)
        assertEquals(3, a.lookups.count { it.why == "Days" })
    }

    @Test fun `without tools it is one plain request, and a refusal or an empty answer is an error`() {
        val llm = Script(Reply(listOf(Part.Text("Good morning.")), "end_turn", null))
        assertEquals("Good morning.", Agent.run(llm, db, "sys", ask("note"), withTools = false).text)
        assertEquals(listOf(0), llm.toolCounts)
        assertTrue(runCatching { Agent.run(Script(Reply(emptyList(), "refusal", null)), db, "s", ask("x")) }.exceptionOrNull()!!.message!!.contains("declined"))
        assertTrue(runCatching { Agent.run(Script(Reply(emptyList(), "end_turn", null)), db, "s", ask("x")) }.isFailure)
        assertTrue((Agent.run(Script(Reply(listOf(use("z", "delete_all", "{}")), "tool_use", null), Reply(listOf(Part.Text("ok")), "end_turn", null)), db, "s", ask("x"))).text == "ok")
    }

    @Test fun `the tool schemas are valid json objects`() {
        Agent.tools.forEach { assertEquals("object", it.schema.getString("type")); assertTrue(it.schema.getJSONArray("required").length() >= 2) }
    }
}
