package com.polso.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** The raw records Polso keeps from each source, exactly as the source sent them. */
class Raw(
    val whoopSleeps: List<JSONObject> = emptyList(),
    val whoopRecoveries: List<JSONObject> = emptyList(),
    val whoopCycles: List<JSONObject> = emptyList(),
    val whoopWorkouts: List<JSONObject> = emptyList(),
    val garminActivities: List<JSONObject> = emptyList(),
    /** Per-run detail from Garmin, by activity id: {"splits": ..., "details": ...} as Garmin sent them. */
    val garminDetails: Map<String, JSONObject> = emptyMap(),
    /** Lasting things the person told the coach: (date or null, kind, text). */
    val notes: List<Triple<LocalDate?, String, String>> = emptyList(),
    /** Weather at the start of each Garmin activity, by activity id ([Weather]). */
    val runWeather: Map<String, JSONObject> = emptyMap(),
    /** Night low and day high at the home city, by date 'YYYY-MM-DD'. */
    val nights: Map<String, JSONObject> = emptyMap(),
    /** The home city's forecast, one record per hour. */
    val forecast: List<JSONObject> = emptyList(),
    /** WHOOP's body measurements as Polso saw them over time: each {"date", "weight_kilogram", "height_meter", "max_heart_rate"}. */
    val whoopBody: List<JSONObject> = emptyList(),
)

/**
 * Builds the clean tables from the raw records. This is the "best source" step:
 * WHOOP gives the night and the day (sleep, HRV, recovery, strain); Garmin gives the runs.
 * A workout both watches saw becomes one row: Garmin's details with WHOOP's strain.
 */
object Loader {
    private val en = Locale.ENGLISH
    private val hm = DateTimeFormatter.ofPattern("HH:mm", en)
    private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", en)

    /**
     * Empties the small clean tables and fills them again from [raw]. [zone] is used when a record does not carry its own time zone.
     * The detail of each run is kept between calls: only the runs in [Raw.garminDetails] that are new or changed are read again.
     */
    fun load(db: Sql, raw: Raw, zone: ZoneId, today: LocalDate) = db.tx {
        listOf("day", "workout", "body", "note", "normal", "coverage", "forecast").forEach { db.exec("DELETE FROM $it") }
        if (raw.garminDetails.isNotEmpty()) {
            val have = detailStamps(db)
            val starts = raw.garminActivities.associate { it.optString("activityId") to garminStart(it) }
            raw.garminDetails.forEach { (id, d) ->
                val stamp = "json:" + d.toString().hashCode()
                if (have[id] != stamp) detail(db, id, d, stamp, starts[id])
            }
        }
        val days = days(raw, zone)
        // The night's temperature at the home city, on days that have WHOOP data.
        days.forEach { (d, row) -> raw.nights[d.toString()]?.let { n -> row["night_low_c"] = n.num("night_low_c"); row["day_high_c"] = n.num("day_high_c") } }
        days.values.forEach { insert(db, "day", it) }
        val details = db.query("SELECT garmin_id, hr_drift_pct, has_km, has_samples FROM garmin_detail").rows.associateBy { it[0] as String }
        workouts(raw, zone).forEachIndexed { i, w ->
            val id = (i + 1).toLong()
            val detail = w.garminId?.let { details[it] }
            w.garminId?.let { raw.runWeather[it] }?.let { wx ->
                w.row["temp_c"] = wx.num("temp_c"); w.row["feels_like_c"] = wx.num("feels_like_c"); w.row["humidity_pct"] = wx.num("humidity_pct")?.roundToInt()
                w.row["wind_kmh"] = wx.num("wind_kmh")?.roundToInt(); w.row["rain_mm"] = wx.num("rain_mm"); w.row["sky"] = Weather.sky(wx.num("code")?.roundToInt())
            }
            if (w.row["type"] == "run") w.row["hr_drift_pct"] = detail?.get(1)
            insert(db, "workout", w.row + mapOf("id" to id, "has_km" to (detail?.get(2) ?: 0), "has_samples" to (detail?.get(3) ?: 0)))
        }
        raw.forecast.forEach { f ->
            val t = f.optString("time_local").takeIf { it.length >= 16 } ?: return@forEach
            insert(db, "forecast", mapOf("time_local" to t, "date" to t.take(10), "temp_c" to f.num("temp_c"), "feels_like_c" to f.num("feels_like_c"),
                "humidity_pct" to f.num("humidity_pct")?.roundToInt(), "wind_kmh" to f.num("wind_kmh")?.roundToInt(), "rain_pct" to f.num("rain_pct")?.roundToInt(),
                "sky" to Weather.sky(f.num("code")?.roundToInt())))
        }
        raw.whoopBody.forEach { b ->
            val d = b.optString("date").takeIf { it.length == 10 } ?: return@forEach
            insert(db, "body", mapOf("date" to d, "weight_kg" to b.pos("weight_kilogram")?.round1(), "height_m" to b.pos("height_meter")?.round2(),
                "max_hr_bpm" to b.pos("max_heart_rate")?.roundToInt()))
        }
        raw.notes.forEach { (d, kind, text) -> insert(db, "note", mapOf("date" to d?.toString(), "kind" to kind, "text" to text)) }
        normals(db, today)
        coverage(db, raw)
    }

    /** Which runs have their detail in the database, and the stamp each was built from. */
    fun detailStamps(db: Sql): Map<String, String> = db.query("SELECT garmin_id, stamp FROM garmin_detail").rows.associate { (it[0] as String) to (it[1] as String) }

    /** Takes one run's detail out of the database (the run is gone, or Garmin was disconnected). */
    fun dropDetail(db: Sql, garminId: String) = listOf("garmin_detail", "garmin_km", "garmin_sample").forEach { db.exec("DELETE FROM $it WHERE garmin_id = ?", listOf(garminId)) }

    /**
     * Puts one run's [detail] in the database, in place of what was there for it: its km, its samples and its cardiac drift.
     * [stamp] says what it was built from, so the same detail is not read twice. [start] is when the run began: the real
     * seconds of each sample are counted from it, so that start + elapsed_sec is the time on the clock, pauses included.
     * Call it inside a transaction when adding many.
     */
    fun detail(db: Sql, garminId: String, detail: JSONObject, stamp: String, start: Instant?) {
        dropDetail(db, garminId)
        val samples = GarminDetail.samples(detail)
        // No laps from Garmin but samples with distance: work the km splits out from the samples.
        val km = GarminDetail.km(detail).ifEmpty { GarminDetail.kmFromSamples(samples) }
        km.forEach { insert(db, "garmin_km", it + ("garmin_id" to garminId)) }
        // Count from the run's own start when the first sample is near it (it should be), else from the first sample.
        val first = samples.firstNotNullOfOrNull { it["epoch_sec"] as? Long }
        val zero = start?.epochSecond?.takeIf { first != null && first - it in -60..3600 } ?: first
        samples.forEachIndexed { n, s ->
            val elapsed = (s["epoch_sec"] as? Long)?.let { e -> zero?.let { (e - it).coerceAtLeast(0) } } ?: s["elapsed_sec"]
            insert(db, "garmin_sample", (s - "epoch_sec") + mapOf("garmin_id" to garminId, "n" to n, "elapsed_sec" to elapsed))
        }
        insert(db, "garmin_detail", mapOf("garmin_id" to garminId, "stamp" to stamp, "hr_drift_pct" to drift(samples),
            "has_km" to if (km.isEmpty()) 0 else 1, "has_samples" to if (samples.isEmpty()) 0 else 1))
    }

    private fun insert(db: Sql, table: String, row: Map<String, Any?>) {
        val cols = row.keys.toList()
        db.exec("INSERT OR REPLACE INTO $table (${cols.joinToString()}) VALUES (${cols.joinToString { "?" }})", cols.map { row[it] })
    }

    /* ---------------- days, from WHOOP ---------------- */

    private fun days(raw: Raw, zone: ZoneId): Map<LocalDate, MutableMap<String, Any?>> {
        val out = sortedMapOf<LocalDate, MutableMap<String, Any?>>()
        fun day(d: LocalDate) = out.getOrPut(d) { mutableMapOf("date" to d.toString()) }
        val recoveryBySleep = raw.whoopRecoveries.filter { it.optString("score_state") == "SCORED" }.associateBy { it.optString("sleep_id") }

        // Nights: the longest scored sleep that ended on a date is that date's night. A night belongs to the day you woke up.
        val sleeps = raw.whoopSleeps.filter { it.optString("score_state") == "SCORED" }
        sleeps.filter { !it.optBoolean("nap") }
            .mapNotNull { s -> local(s, "end", zone)?.let { it.toLocalDate() to s } }
            .groupBy({ it.first }, { it.second })
            .forEach { (date, list) ->
                val s = list.maxByOrNull { it.optJSONObject("score")?.optJSONObject("stage_summary")?.optLong("total_in_bed_time_milli") ?: 0 } ?: return@forEach
                val score = s.optJSONObject("score") ?: return@forEach
                val st = score.optJSONObject("stage_summary")
                val d = day(date)
                val deep = st.min("total_slow_wave_sleep_time_milli"); val rem = st.min("total_rem_sleep_time_milli"); val light = st.min("total_light_sleep_time_milli")
                if (deep != null && rem != null && light != null && deep + rem + light > 0) d["sleep_min"] = deep + rem + light
                d["deep_min"] = deep; d["rem_min"] = rem; d["light_min"] = light
                d["in_bed_min"] = st.min("total_in_bed_time_milli"); d["awake_min"] = st.min("total_awake_time_milli")
                d["disturbances"] = st?.num("disturbance_count")?.toInt()
                d["sleep_cycles"] = st?.num("sleep_cycle_count")?.toInt()
                d["sleep_start_local"] = local(s, "start", zone)?.format(hm); d["sleep_end_local"] = local(s, "end", zone)?.format(hm)
                d["sleep_performance_pct"] = score.num("sleep_performance_percentage")
                d["sleep_efficiency_pct"] = score.num("sleep_efficiency_percentage")?.round1()
                d["sleep_consistency_pct"] = score.num("sleep_consistency_percentage")
                score.optJSONObject("sleep_needed")?.let { n ->
                    val need = listOf("baseline_milli", "need_from_sleep_debt_milli", "need_from_recent_strain_milli", "need_from_recent_nap_milli").sumOf { n.num(it) ?: 0.0 }
                    if (need > 0) d["sleep_need_min"] = (need / 60_000).roundToInt()
                    d["sleep_debt_min"] = n.num("need_from_sleep_debt_milli")?.let { (it / 60_000).roundToInt() }
                    d["sleep_need_strain_min"] = n.num("need_from_recent_strain_milli")?.let { (it / 60_000).roundToInt() }
                }
                d["breathing_rpm"] = score.num("respiratory_rate")?.takeIf { it > 0 }?.round2()
                recoveryBySleep[s.optString("id")]?.optJSONObject("score")?.let { r ->
                    d["hrv_ms"] = r.num("hrv_rmssd_milli")?.takeIf { it > 0 }?.round1()
                    d["resting_hr_bpm"] = r.num("resting_heart_rate")?.takeIf { it > 0 }
                    d["spo2_pct"] = r.num("spo2_percentage")?.takeIf { it > 0 }?.round1()
                    d["skin_temp_c"] = r.num("skin_temp_celsius")?.takeIf { it > 0 }?.round1()
                    d["recovery_pct"] = r.num("recovery_score")?.roundToInt()
                }
            }
        // Naps: minutes asleep, added up on the date they ended.
        sleeps.filter { it.optBoolean("nap") }.forEach { s ->
            val date = local(s, "end", zone)?.toLocalDate() ?: return@forEach
            val st = s.optJSONObject("score")?.optJSONObject("stage_summary")
            val asleep = listOf("total_slow_wave_sleep_time_milli", "total_rem_sleep_time_milli", "total_light_sleep_time_milli").sumOf { st.min(it) ?: 0 }
            if (asleep > 0) day(date).let { it["nap_min"] = ((it["nap_min"] as? Int) ?: 0) + asleep }
        }
        // Days: a WHOOP cycle runs from falling asleep to the next sleep, so it belongs to the day you woke up in.
        raw.whoopCycles.forEach { c ->
            val start = local(c, "start", zone) ?: return@forEach
            val sc = c.optJSONObject("score") ?: return@forEach
            val strain = sc.num("strain") ?: return@forEach
            val d = day(start.plusHours(12).toLocalDate())
            d["strain"] = strain.round1()
            d["day_hr_avg_bpm"] = sc.num("average_heart_rate")?.takeIf { it > 0 }?.roundToInt()
            d["day_hr_max_bpm"] = sc.num("max_heart_rate")?.takeIf { it > 0 }?.roundToInt()
            d["day_kcal"] = sc.num("kilojoule")?.takeIf { it > 0 }?.let { (it / 4.184).roundToInt() }
        }
        return out
    }

    /* ---------------- workouts, from Garmin and WHOOP ---------------- */

    internal class W(val start: Instant, val end: Instant, val garminId: String?, val row: MutableMap<String, Any?>)

    private fun workouts(raw: Raw, zone: ZoneId): List<W> {
        val out = raw.garminActivities.mapNotNull { garmin(it, zone) }.toMutableList()
        raw.whoopWorkouts.forEach { r ->
            val start = instant(r.optString("start")) ?: return@forEach
            val end = instant(r.optString("end")) ?: return@forEach
            val sc = r.optJSONObject("score")
            val strain = sc?.num("strain")?.round1()
            val same = out.firstOrNull { it.garminId != null && overlap(it.start, it.end, start, end) }
            if (same != null) {
                // The same workout on both watches: Garmin's details, plus WHOOP's strain (and its heart rate where Garmin had none).
                same.row["source"] = "Garmin+WHOOP"; same.row["strain"] = strain; same.row["whoop_id"] = r.optString("id")
                if (same.row["hr_avg_bpm"] == null) same.row["hr_avg_bpm"] = sc?.num("average_heart_rate")?.takeIf { it > 0 }?.roundToInt()
                if (same.row["hr_max_bpm"] == null) same.row["hr_max_bpm"] = sc?.num("max_heart_rate")?.takeIf { it > 0 }?.roundToInt()
                if (same.row["hr_zone1_min"] == null) zones(sc).forEach { (k, v) -> same.row[k] = v }
                return@forEach
            }
            val at = local(r, "start", zone) ?: return@forEach
            val km = sc?.num("distance_meter")?.takeIf { it > 100 }?.div(1000)
            val secs = Duration.between(start, end).seconds.toDouble()
            val row = mutableMapOf<String, Any?>(
                "date" to at.toLocalDate().toString(), "start_local" to at.format(dateTime), "weekday" to weekday(at.toLocalDate()),
                "source" to "WHOOP", "type" to type(r.optString("sport_name")), "whoop_id" to r.optString("id"),
                "distance_km" to km?.round2(), "elapsed_min" to (secs / 60).round1(), "moving_min" to (secs / 60).round1(),
                "pace_sec_per_km" to km?.takeIf { it > 0.2 }?.let { (secs / it).roundToInt() },
                "hr_avg_bpm" to sc?.num("average_heart_rate")?.takeIf { it > 0 }?.roundToInt(),
                "hr_max_bpm" to sc?.num("max_heart_rate")?.takeIf { it > 0 }?.roundToInt(),
                "climb_m" to sc?.num("altitude_gain_meter")?.takeIf { it > 0 }?.roundToInt(),
                "kcal" to sc?.num("kilojoule")?.takeIf { it > 0 }?.let { (it / 4.184).roundToInt() },
                "strain" to strain,
            )
            zones(sc).forEach { (k, v) -> row[k] = v }
            efficiency(row)
            out += W(start, end, null, row)
        }
        return out.sortedBy { it.start }
    }

    private fun zones(sc: JSONObject?): Map<String, Double?> {
        val z = sc?.optJSONObject("zone_durations") ?: return emptyMap()
        return listOf("one", "two", "three", "four", "five").mapIndexed { i, n -> "hr_zone${i + 1}_min" to z.num("zone_${n}_milli")?.let { (it / 60_000).round1() } }.toMap()
    }

    /** One Garmin activity as a workout row. Garmin's times are in seconds, distances in metres, speeds in metres per second. */
    private fun garmin(a: JSONObject, zone: ZoneId): W? {
        val start = garminStart(a) ?: return null
        val elapsed = a.pos("elapsedDuration") ?: a.pos("duration") ?: return null
        val moving = a.pos("movingDuration") ?: a.pos("duration") ?: elapsed
        // Garmin gives the local start time itself; fall back to the phone's zone.
        val at = runCatching { LocalDateTime.parse(a.optString("startTimeLocal").replace(' ', 'T')) }.getOrNull() ?: start.atZone(zone).toLocalDateTime()
        val typeKey = a.optJSONObject("activityType")?.optString("typeKey").orEmpty()
        val type = type(typeKey)
        val km = a.pos("distance")?.takeIf { it > 100 }?.div(1000)
        // Garmin sometimes counts one foot only: a running cadence under 120 is doubled.
        val cadence = (a.pos("averageRunningCadenceInStepsPerMinute")?.let { if (type == "run" && it < 120) it * 2 else it } ?: a.pos("averageBikingCadenceInRevPerMinute"))?.roundToInt()
        val row = mutableMapOf<String, Any?>(
            "date" to at.toLocalDate().toString(), "start_local" to at.format(dateTime), "weekday" to weekday(at.toLocalDate()),
            "source" to "Garmin", "type" to type, "garmin_type" to typeKey.ifEmpty { null }, "garmin_id" to a.optString("activityId").ifEmpty { null },
            "distance_km" to km?.round2(), "elapsed_min" to (elapsed / 60).round1(), "moving_min" to (moving / 60).round1(),
            "pace_sec_per_km" to km?.takeIf { it > 0.2 }?.let { (moving / it).roundToInt() },
            "gap_sec_per_km" to a.pos("avgGradeAdjustedSpeed")?.let { (1000 / it).roundToInt() },
            "hr_avg_bpm" to a.pos("averageHR")?.roundToInt(), "hr_max_bpm" to a.pos("maxHR")?.roundToInt(),
            "cadence_spm" to cadence, "stride_m" to a.pos("avgStrideLength")?.let { (it / 100).round2() },
            "climb_m" to a.pos("elevationGain")?.roundToInt(), "descent_m" to a.pos("elevationLoss")?.roundToInt(),
            "effect_aerobic" to a.pos("aerobicTrainingEffect")?.round1(), "effect_anaerobic" to a.num("anaerobicTrainingEffect")?.round1(),
            "effect_label" to a.optString("trainingEffectLabel").takeIf { it.isNotEmpty() && it != "null" }?.let(::label),
            "vo2max" to a.pos("vO2MaxValue"), "power_avg_w" to a.pos("avgPower")?.roundToInt(),
            "ground_contact_ms" to a.pos("avgGroundContactTime")?.roundToInt(), "vertical_osc_cm" to a.pos("avgVerticalOscillation")?.round1(),
            "vertical_ratio_pct" to a.pos("avgVerticalRatio")?.round1(), "power_norm_w" to a.pos("normPower")?.roundToInt(),
            "kcal" to a.pos("calories")?.roundToInt(), "steps" to a.pos("steps")?.roundToInt(),
            "training_load" to a.pos("activityTrainingLoad")?.round1(),
            // Garmin sends the Body Battery change as a negative number: what the session used.
            "body_battery_used" to a.num("differenceBodyBattery")?.takeIf { it < 0 }?.let { -it.roundToInt() },
            // The fastest 1 km, mile and 5 km inside this activity, in seconds.
            "best_1k_sec" to a.pos("fastestSplit_1000")?.roundToInt(), "best_mile_sec" to a.pos("fastestSplit_1609")?.roundToInt(),
            "best_5k_sec" to a.pos("fastestSplit_5000")?.roundToInt(),
            // The local start as plain seconds, so the clock time of each sample can be worked out (see the workout_sample view).
            "start_clock_sec" to at.toEpochSecond(ZoneOffset.UTC),
        )
        (1..5).forEach { z -> row["hr_zone${z}_min"] = a.num("hrTimeInZone_$z")?.let { (it / 60).round1() } }
        (1..5).forEach { z -> row["power_zone${z}_min"] = a.num("powerTimeInZone_$z")?.let { (it / 60).round1() } }
        efficiency(row)
        return W(start, start.plusMillis((elapsed * 1000).roundToLong()), a.optString("activityId").ifEmpty { null }, row)
    }

    /** Metres per heartbeat: how far each beat carries you. It goes up as fitness improves (same pace, lower heart rate). */
    private fun efficiency(row: MutableMap<String, Any?>) {
        val km = row["distance_km"] as? Double ?: return; val hr = row["hr_avg_bpm"] as? Int ?: return; val min = row["moving_min"] as? Double ?: return
        if (km >= 1.0 && hr > 0 && min > 0) row["m_per_beat"] = (km * 1000 / min / hr).round2()
    }

    /**
     * Cardiac drift (aerobic decoupling): how much less speed each heartbeat bought in the second half of a run than in the first, in percent.
     * Under about 5% means the heart held steady: good aerobic endurance. Only for runs of 30 minutes or more with heart rate and speed.
     */
    internal fun drift(samples: List<Map<String, Any?>>): Double? {
        val pts = samples.mapNotNull { s ->
            val t = (s["t_sec"] as? Number)?.toInt() ?: return@mapNotNull null
            val hr = (s["hr_bpm"] as? Number)?.toDouble()?.takeIf { it > 60 } ?: return@mapNotNull null
            val v = (s["speed_kmh"] as? Number)?.toDouble()?.takeIf { it > 3 } ?: return@mapNotNull null
            Triple(t, hr, v)
        }
        if (pts.size < 20) return null
        // Leave out the first 10 minutes (warming up), then compare the two halves of what is left.
        val from = pts.first().first + 600
        val rest = pts.filter { it.first >= from }
        if (rest.isEmpty() || rest.last().first - from < 1200) return null
        val mid = from + (rest.last().first - from) / 2
        fun ratio(l: List<Triple<Int, Double, Double>>) = l.map { it.third }.average() / l.map { it.second }.average()
        val a = rest.filter { it.first < mid }; val b = rest.filter { it.first >= mid }
        if (a.size < 5 || b.size < 5) return null
        return ((ratio(a) - ratio(b)) / ratio(a) * 100).round1()
    }

    /** When a Garmin activity began. */
    fun garminStart(a: JSONObject): Instant? =
        runCatching { LocalDateTime.parse(a.optString("startTimeGMT").replace(' ', 'T')).toInstant(ZoneOffset.UTC) }.getOrNull()
            ?: a.optLong("beginTimestamp", 0).takeIf { it > 0 }?.let { Instant.ofEpochMilli(it) }

    /** One small set of workout types, whatever each watch calls them. */
    internal fun type(s: String): String = s.lowercase(en).let { t ->
        when {
            "run" in t -> "run"
            "cycling" in t || "biking" in t || "ride" in t -> "ride"
            "walk" in t -> "walk"
            "hik" in t || "ruck" in t -> "hike"
            "swim" in t -> "swim"
            "strength" in t || "weightlifting" in t || "functional fitness" in t -> "strength"
            "yoga" in t || "pilates" in t -> "yoga"
            else -> "other"
        }
    }

    private fun label(s: String) = s.lowercase(en).replace('_', ' ').replaceFirstChar { it.uppercase() }
    private fun weekday(d: LocalDate) = d.dayOfWeek.name.take(3).lowercase(en).replaceFirstChar { it.uppercase() }

    /** Same workout if they overlap for at least half of the shorter one. */
    private fun overlap(a1: Instant, a2: Instant, b1: Instant, b2: Instant): Boolean {
        val shared = Duration.between(maxOf(a1, b1), minOf(a2, b2)).seconds
        val shorter = minOf(Duration.between(a1, a2).seconds, Duration.between(b1, b2).seconds).coerceAtLeast(1)
        return shared >= shorter / 2
    }

    /* ---------------- your normal, and what data there is ---------------- */

    /** The metrics that have a "normal": the person's own average and usual spread over the 28 days before [today]. */
    val normalMetrics = listOf("sleep_min", "deep_min", "rem_min", "hrv_ms", "resting_hr_bpm", "breathing_rpm", "spo2_pct", "skin_temp_c", "recovery_pct", "strain")

    private fun normals(db: Sql, today: LocalDate) {
        val from = today.minusDays(28).toString()
        normalMetrics.forEach { m ->
            val vals = db.query("SELECT $m FROM day WHERE date >= ? AND date < ? AND $m IS NOT NULL", listOf(from, today.toString())).rows.map { (it[0] as Number).toDouble() }
            if (vals.size < 5) return@forEach
            val avg = vals.average(); val sd = sqrt(vals.sumOf { (it - avg) * (it - avg) } / vals.size)
            insert(db, "normal", mapOf("metric" to m, "avg" to avg.round1(), "low" to (avg - sd).round1(), "high" to (avg + sd).round1(), "days" to vals.size))
        }
    }

    private fun coverage(db: Sql, raw: Raw) {
        fun add(source: String, what: String, sql: String, note: String? = null) {
            val r = db.query(sql).rows.first()
            insert(db, "coverage", mapOf("source" to source, "what" to what, "first_date" to r[0], "last_date" to r[1], "rows" to ((r[2] as? Number)?.toLong() ?: 0L), "note" to note))
        }
        // A long stretch without nights means the WHOOP was not worn: say so, so the coach does not read it as no sleep.
        val nights = db.query("SELECT date FROM day WHERE sleep_min IS NOT NULL").rows.mapNotNull { r -> (r[0] as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } }
        val gaps = History.gaps(nights).take(5).sortedBy { it.first }
        add("WHOOP", "nights (sleep, HRV, recovery)", "SELECT min(date), max(date), count(*) FROM day WHERE sleep_min IS NOT NULL",
            gaps.takeIf { it.isNotEmpty() }?.joinToString("; ", "WHOOP not worn (no nights) ", ". Those dates are missing data, not missing sleep.") { (a, b) -> "from $a to $b" })
        add("WHOOP", "day strain", "SELECT min(date), max(date), count(*) FROM day WHERE strain IS NOT NULL")
        add("WHOOP", "workouts", "SELECT min(date), max(date), count(*) FROM workout WHERE source LIKE '%WHOOP%'")
        add("Garmin", "activities", "SELECT min(date), max(date), count(*) FROM workout WHERE source LIKE 'Garmin%'",
            "The Garmin watch is worn only for training: a date without a Garmin row means no recorded workout, not missing data.")
        add("WHOOP", "body (weight, height, max heart rate)", "SELECT min(date), max(date), count(*) FROM body",
            "WHOOP keeps only the latest values; Polso saves a row each day they are synced, so the history starts when Polso started keeping it.")
        val none = db.one("SELECT count(*) FROM garmin_detail") == 0L
        add("Garmin", "km splits", "SELECT min(date), max(date), count(*) FROM workout WHERE has_km = 1",
            if (none) "Not downloaded yet." else null)
        add("Garmin", "samples along the run", "SELECT min(date), max(date), count(*) FROM workout WHERE has_samples = 1",
            if (none) "Not downloaded yet." else null)
        add("Open-Meteo", "weather at the start of runs", "SELECT min(date), max(date), count(*) FROM workout WHERE temp_c IS NOT NULL",
            "Only for activities Garmin recorded with GPS; treadmill and WHOOP-only sessions have none.")
        add("Open-Meteo", "night temperature at the home city", "SELECT min(date), max(date), count(*) FROM day WHERE night_low_c IS NOT NULL",
            "At the home city, so wrong on nights spent elsewhere.")
        add("Open-Meteo", "forecast hours at the home city", "SELECT min(date), max(date), count(*) FROM forecast")
    }

    /* ---------------- small helpers ---------------- */

    internal fun instant(s: String): Instant? = runCatching { Instant.parse(s) }.getOrNull()

    /** A WHOOP time in the place where it was recorded: WHOOP sends the offset ("+01:00") with each record. */
    private fun local(r: JSONObject, key: String, zone: ZoneId): LocalDateTime? {
        val i = instant(r.optString(key)) ?: return null
        val off = runCatching { ZoneOffset.of(r.optString("timezone_offset")) }.getOrNull()
        return if (off != null) LocalDateTime.ofInstant(i, off) else LocalDateTime.ofInstant(i, zone)
    }

    private fun JSONObject?.min(key: String): Int? = this?.num(key)?.let { (it / 60_000).roundToInt() }
}

/** A number, or null when the field is missing, null or not a number. */
internal fun JSONObject.num(key: String): Double? = if (has(key) && !isNull(key)) optDouble(key).takeIf { !it.isNaN() } else null
/** A number above zero, or null. */
internal fun JSONObject.pos(key: String): Double? = num(key)?.takeIf { it > 0 }
internal fun Double.round1() = (this * 10).roundToLong() / 10.0
internal fun Double.round2() = (this * 100).roundToLong() / 100.0
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
