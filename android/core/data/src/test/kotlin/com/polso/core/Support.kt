package com.polso.core

import org.json.JSONArray
import org.json.JSONObject
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** A desktop SQLite standing in for the phone's. */
class JdbcSql : Sql {
    private val c: Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    override fun exec(sql: String, args: List<Any?>) {
        c.prepareStatement(sql).use { s -> args.forEachIndexed { i, a -> s.setObject(i + 1, a) }; s.execute() }
    }

    override fun query(sql: String, args: List<Any?>, maxRows: Int): Table =
        c.prepareStatement(sql).use { s ->
            args.forEachIndexed { i, a -> s.setObject(i + 1, a) }
            s.executeQuery().use { r ->
                val n = r.metaData.columnCount
                val cols = (1..n).map { r.metaData.getColumnLabel(it) }
                val rows = mutableListOf<List<Any?>>()
                var more = false
                while (r.next()) {
                    if (rows.size >= maxRows) { more = true; break }
                    rows += (1..n).map { i -> when (val v = r.getObject(i)) { is Int -> v.toLong(); is Float -> v.toDouble(); else -> v } }
                }
                Table(cols, rows, more)
            }
        }

    override fun <T> tx(block: () -> T): T {
        c.autoCommit = false
        try { val r = block(); c.commit(); return r } catch (e: Throwable) { c.rollback(); throw e } finally { c.autoCommit = true }
    }
}

/** Made-up but realistic WHOOP and Garmin records, in the shapes the two services send. */
object Fixtures {
    val zone: ZoneId = ZoneId.of("Europe/Rome")
    val today: LocalDate = LocalDate.of(2026, 12, 3)
    private val utc = ZoneOffset.UTC

    private fun iso(t: LocalDateTime) = t.toInstant(ZoneOffset.ofHours(1)).toString()

    fun sleep(id: String, wake: LocalDate, asleepMin: Int = 420, deep: Int = 90, rem: Int = 100, nap: Boolean = false, bedHour: Int = 23, scored: Boolean = true): JSONObject {
        val light = asleepMin - deep - rem
        val start = if (nap) wake.atTime(14, 0) else wake.minusDays(1).atTime(bedHour, 30)
        val end = start.plusMinutes(asleepMin + 30L)
        return JSONObject().put("id", id).put("start", iso(start)).put("end", iso(end)).put("timezone_offset", "+01:00").put("nap", nap)
            .put("score_state", if (scored) "SCORED" else "PENDING_SCORE")
            .put("score", JSONObject()
                .put("stage_summary", JSONObject().put("total_in_bed_time_milli", (asleepMin + 30) * 60_000L).put("total_awake_time_milli", 30 * 60_000L)
                    .put("total_light_sleep_time_milli", light * 60_000L).put("total_slow_wave_sleep_time_milli", deep * 60_000L)
                    .put("total_rem_sleep_time_milli", rem * 60_000L).put("disturbance_count", 7))
                .put("sleep_needed", JSONObject().put("baseline_milli", 450 * 60_000L).put("need_from_sleep_debt_milli", 20 * 60_000L)
                    .put("need_from_recent_strain_milli", 10 * 60_000L).put("need_from_recent_nap_milli", 0))
                .put("respiratory_rate", 14.83).put("sleep_performance_percentage", 88.0).put("sleep_consistency_percentage", 75.0).put("sleep_efficiency_percentage", 93.33))
    }

    fun recovery(sleepId: String, hrv: Double = 62.4, rhr: Int = 50, score: Int = 70): JSONObject =
        JSONObject().put("sleep_id", sleepId).put("score_state", "SCORED")
            .put("score", JSONObject().put("recovery_score", score).put("resting_heart_rate", rhr).put("hrv_rmssd_milli", hrv)
                .put("spo2_percentage", 96.5).put("skin_temp_celsius", 33.4))

    /** The WHOOP cycle of [day]: it starts when the person fell asleep the evening before. */
    fun cycle(day: LocalDate, strain: Double = 11.23): JSONObject =
        JSONObject().put("start", iso(day.minusDays(1).atTime(23, 30))).put("timezone_offset", "+01:00")
            .put("score", JSONObject().put("strain", strain).put("kilojoule", 10460.0).put("average_heart_rate", 62).put("max_heart_rate", 171))

    fun run(id: Long, start: LocalDateTime, km: Double = 10.0, movingSec: Double = 3300.0, hr: Int = 150, type: String = "running", label: String? = "AEROBIC_BASE"): JSONObject =
        JSONObject().put("activityId", id).put("startTimeLocal", start.toString().replace('T', ' ') + ":00")
            .put("startTimeGMT", start.minusHours(1).toString().replace('T', ' ') + ":00")
            .put("activityType", JSONObject().put("typeKey", type))
            .put("distance", km * 1000).put("duration", movingSec + 60).put("elapsedDuration", movingSec + 120).put("movingDuration", movingSec)
            .put("averageHR", hr).put("maxHR", hr + 20).put("averageRunningCadenceInStepsPerMinute", 86.0).put("avgStrideLength", 105.0)
            .put("elevationGain", 82.4).put("elevationLoss", 80.0).put("aerobicTrainingEffect", 3.24).put("anaerobicTrainingEffect", 0.0)
            .put("trainingEffectLabel", label ?: JSONObject.NULL).put("vO2MaxValue", 52.0).put("calories", 640.0)
            .put("avgGradeAdjustedSpeed", 3.1).put("hrTimeInZone_1", 300.0).put("hrTimeInZone_2", 1800.0).put("hrTimeInZone_3", 900.0)
            .put("hrTimeInZone_4", 240.0).put("hrTimeInZone_5", 60.0)

    fun whoopWorkout(id: String, start: LocalDateTime, minutes: Long, sport: String = "running", strain: Double = 12.6, km: Double? = null): JSONObject =
        JSONObject().put("id", id).put("start", iso(start)).put("end", iso(start.plusMinutes(minutes))).put("timezone_offset", "+01:00").put("sport_name", sport)
            .put("score", JSONObject().put("strain", strain).put("average_heart_rate", 141).put("max_heart_rate", 168).put("kilojoule", 2092.0)
                .put("distance_meter", km?.let { it * 1000 } ?: JSONObject.NULL)
                .put("zone_durations", JSONObject().put("zone_one_milli", 600_000).put("zone_two_milli", 1_200_000).put("zone_three_milli", 300_000)
                    .put("zone_four_milli", 120_000).put("zone_five_milli", 0)))

    /** Garmin's detail for a run of [km] km at an even pace: one lap per km and a sample every 5 seconds. */
    fun detail(km: Int = 10, secPerKm: Int = 330): JSONObject {
        val laps = JSONArray()
        (1..km).forEach { k ->
            laps.put(JSONObject().put("distance", 1000.0).put("duration", secPerKm.toDouble()).put("movingDuration", (secPerKm - k).toDouble())
                .put("averageHR", 140 + k).put("maxHR", 150 + k).put("averageRunCadence", 85.0).put("elevationGain", 8.0).put("elevationLoss", 6.0))
        }
        laps.put(JSONObject().put("distance", 30.0).put("duration", 10.0)) // a stub lap, to be dropped
        val keys = listOf("directTimestamp", "sumDuration", "sumDistance", "directHeartRate", "directSpeed", "directElevation", "directRunCadence")
        val desc = JSONArray(keys.mapIndexed { i, k -> JSONObject().put("metricsIndex", i).put("key", k) })
        val rows = JSONArray()
        val speed = 1000.0 / secPerKm
        for (t in 0..km * secPerKm step 5) {
            rows.put(JSONObject().put("metrics", JSONArray(listOf(1_700_000_000_000L + t * 1000L, t.toDouble(), t * speed, 140.0 + t / 600.0, speed, 100.0 + (t % 600) / 60.0, 85.0))))
        }
        return JSONObject().put("splits", JSONObject().put("lapDTOs", laps))
            .put("details", JSONObject().put("metricDescriptors", desc).put("activityDetailMetrics", rows))
    }

    /** Nine months: a night every day, a run on Tue, Thu and Sun (Sunday long), and the strap seeing some of them too. */
    fun nineMonths(): Raw {
        val first = today.minusDays(269)
        val sleeps = mutableListOf<JSONObject>(); val recs = mutableListOf<JSONObject>(); val cycles = mutableListOf<JSONObject>()
        val runs = mutableListOf<JSONObject>(); val ww = mutableListOf<JSONObject>()
        var id = 1000L
        var d = first
        while (!d.isAfter(today)) {
            val n = d.toEpochDay().toInt()
            sleeps += sleep("s$n", d, asleepMin = 400 + n % 60, deep = 80 + n % 20, rem = 90 + n % 25)
            recs += recovery("s$n", hrv = 55.0 + n % 15, rhr = 48 + n % 5, score = 50 + n % 40)
            cycles += cycle(d, strain = 8.0 + n % 9)
            val dow = d.dayOfWeek.value
            if (dow == 2 || dow == 4 || dow == 7) {
                val km = if (dow == 7) 18.0 else 8.0
                val start = d.atTime(if (dow == 7) 9 else 18, 15)
                runs += run(++id, start, km = km, movingSec = km * (340 - n % 20), hr = 145 + n % 10, label = if (dow == 4) "TEMPO" else "AEROBIC_BASE")
                if (dow == 7) ww += whoopWorkout("w$n", start.plusMinutes(2), (km * 5.6).toLong(), km = km)
            }
            if (dow == 3) ww += whoopWorkout("w$n", d.atTime(7, 0), 45, sport = "weightlifting", strain = 6.4)
            d = d.plusDays(1)
        }
        val lastRun = runs.last().get("activityId").toString()
        return Raw(sleeps, recs, cycles, ww, runs, mapOf(lastRun to detail(km = 8)), listOf(Triple(null, "goal", "Half marathon in March under 1:45"), Triple(today.minusDays(3), "body", "Left calf tight")))
    }

    fun db(raw: Raw = nineMonths()): JdbcSql = JdbcSql().also { Schema.create(it); Loader.load(it, raw, zone, today) }
}
