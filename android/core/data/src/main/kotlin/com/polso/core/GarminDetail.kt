package com.polso.core

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Reads the detail Garmin keeps for one activity: its laps (usually one per km) and the samples along the way
 * (heart rate, speed, height, cadence every few seconds).
 *
 * Garmin has not published the exact shapes of its Personal API answers, so this reads them loosely:
 * it looks for the well-known Garmin Connect shapes and returns nothing, rather than failing, when they are not there.
 * A detail object is {"splits": <the laps answer>, "details": <the samples answer>}; either may be missing.
 *
 * The phone does not keep Garmin's full answer (it is large and holds where you ran): it keeps the [pack]ed form,
 * which is only the rows below. [km] and [samples] read both forms.
 */
object GarminDetail {
    /** How many samples are kept per run at most: all that Garmin sends for one run (it thins longer recordings itself). */
    const val MAX_SAMPLES = 2000

    /* ---------------- laps ---------------- */

    /** One row per lap, numbered from 1. Garmin's auto-lap is 1 km by default, so these are the km splits. */
    fun km(detail: JSONObject): List<Map<String, Any?>> {
        detail.optJSONArray("packed_km")?.let { return unpack(it) }
        val laps = laps(detail.opt("splits")) ?: return emptyList()
        var n = 0
        return laps.mapNotNull { l ->
            val metres = l.pos("distance") ?: return@mapNotNull null
            val secs = l.pos("movingDuration") ?: l.pos("duration") ?: l.pos("elapsedDuration") ?: return@mapNotNull null
            if (metres < 50) return@mapNotNull null
            n++
            mapOf(
                "km" to n, "split_km" to (metres / 1000).round2(), "pace_sec_per_km" to (secs / (metres / 1000)).roundToInt(),
                "hr_avg_bpm" to l.pos("averageHR")?.roundToInt(), "hr_max_bpm" to l.pos("maxHR")?.roundToInt(),
                "cadence_spm" to cadence(l.pos("averageRunCadence") ?: l.pos("averageRunningCadenceInStepsPerMinute")),
                "climb_m" to l.num("elevationGain")?.roundToInt(), "descent_m" to l.num("elevationLoss")?.roundToInt(),
            )
        }
    }

    private fun laps(splits: Any?): List<JSONObject>? = when (splits) {
        is JSONArray -> splits.objects()
        is JSONObject -> listOf("lapDTOs", "laps", "splits", "lapDtos").firstNotNullOfOrNull { splits.optJSONArray(it) }?.objects()
        else -> null
    }?.takeIf { it.isNotEmpty() }

    /** Steps per minute for both feet: Garmin sometimes counts one foot only. */
    private fun cadence(v: Double?): Int? = v?.let { if (it < 120) it * 2 else it }?.roundToInt()

    /* ---------------- samples ---------------- */

    /**
     * The samples along the run: the watch's stopwatch (t_sec, which stands still during pauses), the real clock
     * (epoch_sec, seconds since 1970 in GMT, which does not), distance so far, heart rate, speed, height and cadence.
     * When Garmin sends no clock but the elapsed seconds, those are kept as elapsed_sec instead.
     * Garmin describes each column in "metricDescriptors" and sends the rows in "activityDetailMetrics".
     */
    fun samples(detail: JSONObject): List<Map<String, Any?>> {
        detail.optJSONArray("sample_rows")?.let { return unpackRows(detail.optJSONArray("sample_cols") ?: JSONArray(), it) }
        detail.optJSONArray("packed_samples")?.let { return unpack(it) }
        val d = detail.optJSONObject("details") ?: return emptyList()
        val index = HashMap<String, Int>()
        d.optJSONArray("metricDescriptors")?.objects()?.forEach { m -> index[m.optString("key")] = m.optInt("metricsIndex", -1) }
        val rows = d.optJSONArray("activityDetailMetrics")?.objects() ?: return emptyList()
        if (index.isEmpty() || rows.isEmpty()) return emptyList()
        fun at(a: JSONArray, vararg keys: String): Double? = keys.firstNotNullOfOrNull { k ->
            val i = index[k] ?: return@firstNotNullOfOrNull null
            if (i < 0 || i >= a.length() || a.isNull(i)) null else a.optDouble(i).takeIf { !it.isNaN() }
        }
        var t0: Double? = null
        val out = LinkedHashMap<Int, Map<String, Any?>>()
        rows.forEach { r ->
            val a = r.optJSONArray("metrics") ?: return@forEach
            // Time: seconds of the activity when Garmin gives them, else the clock time (milliseconds) counted from the first sample.
            // The clock is only believed when it is a real date in milliseconds (after 2001).
            val clockMs = at(a, "directTimestamp")?.takeIf { it > 1e12 }
            val secs = at(a, "sumDuration", "sumElapsedDuration") ?: clockMs?.let { ms -> if (t0 == null) t0 = ms; (ms - t0!!) / 1000 } ?: return@forEach
            val speed = at(a, "directSpeed")?.takeIf { it >= 0 }
            val t = secs.roundToInt()
            out[t] = mapOf(
                "t_sec" to t,
                "epoch_sec" to clockMs?.let { (it / 1000).roundToLong() },
                "elapsed_sec" to if (clockMs == null) at(a, "sumElapsedDuration")?.roundToInt() else null,
                "distance_km" to at(a, "sumDistance")?.let { (it / 1000 * 1000).roundToInt() / 1000.0 },
                "hr_bpm" to at(a, "directHeartRate")?.takeIf { it > 0 }?.roundToInt(),
                "speed_kmh" to speed?.let { (it * 3.6).round1() },
                // Slower than 20 min/km is standing or walking to a stop: no pace then.
                "pace_sec_per_km" to speed?.takeIf { it > 0.83 }?.let { (1000 / it).roundToInt() },
                "altitude_m" to at(a, "directElevation")?.round1(),
                "cadence_spm" to cadence(at(a, "directDoubleCadence") ?: at(a, "directRunCadence")?.takeIf { it > 0 }),
            )
        }
        val list = out.values.toList()
        if (list.size <= MAX_SAMPLES) return list
        val step = list.size.toDouble() / MAX_SAMPLES
        return (0 until MAX_SAMPLES).map { list[(it * step).toInt()] }
    }

    /** Km splits worked out from the samples, for when Garmin sent no laps: each full km, plus a last part of at least 200 m. */
    fun kmFromSamples(samples: List<Map<String, Any?>>): List<Map<String, Any?>> {
        val pts = samples.filter { it["distance_km"] != null }
        if (pts.size < 10) return emptyList()
        val out = mutableListOf<Map<String, Any?>>()
        var from = 0
        fun close(to: Int, n: Int) {
            val a = pts[from]; val b = pts[to]
            val dist = (b["distance_km"] as Double) - (a["distance_km"] as Double)
            val secs = (b["t_sec"] as Int) - (a["t_sec"] as Int)
            if (dist <= 0 || secs <= 0) return
            val part = pts.subList(from, to + 1)
            val hr = part.mapNotNull { it["hr_bpm"] as? Int }; val cad = part.mapNotNull { it["cadence_spm"] as? Int }
            val alts = part.mapNotNull { it["altitude_m"] as? Double }
            val steps = alts.zipWithNext { x, y -> y - x }
            out += mapOf(
                "km" to n, "split_km" to dist.round2(), "pace_sec_per_km" to (secs / dist).roundToInt(),
                "hr_avg_bpm" to hr.takeIf { it.isNotEmpty() }?.average()?.roundToInt(), "hr_max_bpm" to hr.maxOrNull(),
                "cadence_spm" to cad.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
                "climb_m" to steps.takeIf { it.isNotEmpty() }?.filter { it > 0 }?.sum()?.roundToInt(),
                "descent_m" to steps.takeIf { it.isNotEmpty() }?.filter { it < 0 }?.sum()?.let { -it }?.roundToInt(),
            )
        }
        var n = 1
        val start = pts.first()["distance_km"] as Double
        for (i in pts.indices) {
            if ((pts[i]["distance_km"] as Double) - start >= n) { close(i, n); from = i; n++ }
        }
        if ((pts.last()["distance_km"] as Double) - (pts[from]["distance_km"] as Double) >= 0.2) close(pts.lastIndex, n)
        return out
    }

    /* ---------------- the small form kept on the phone ---------------- */

    /** The packed form: 2 carries the real clock, 3 comes from the watch's own recording (the FIT file). Older files are downloaded again once. */
    const val PACK_VERSION = 3

    private val wholeNumbers = setOf("km", "t_sec", "elapsed_sec", "pace_sec_per_km", "hr_avg_bpm", "hr_max_bpm", "hr_bpm", "cadence_spm", "climb_m", "descent_m", "power_w")
    private val sampleCols = listOf("t_sec", "epoch_sec", "elapsed_sec", "distance_km", "hr_bpm", "speed_kmh", "pace_sec_per_km", "altitude_m", "cadence_spm", "power_w")

    /** Garmin's answers reduced to the km and sample rows: no positions, no fields Polso does not use. */
    fun pack(detail: JSONObject): JSONObject = pack(km(detail), samples(detail), 2)

    /**
     * The km and sample rows in the small form kept on the phone. The samples go as plain rows under one list of column
     * names, which is several times smaller than naming every value, and matters with one sample a second.
     */
    fun pack(km: List<Map<String, Any?>>, samples: List<Map<String, Any?>>, version: Int): JSONObject {
        val kmRows = JSONArray(km.map { r -> JSONObject().also { o -> r.forEach { (k, v) -> if (v != null) o.put(k, v) } } })
        val cols = sampleCols.filter { c -> samples.any { it[c] != null } }
        val rows = JSONArray(samples.map { r -> JSONArray(cols.map { r[it] ?: JSONObject.NULL }) })
        return JSONObject().put("v", version).put("packed_km", kmRows).put("sample_cols", JSONArray(cols)).put("sample_rows", rows)
    }

    /** True when a packed detail has nothing in it: Garmin answered, but with nothing Polso could read. */
    fun isEmpty(packed: JSONObject) = (packed.optJSONArray("packed_km")?.length() ?: 0) == 0 && sampleCount(packed) == 0

    /** How many samples a packed detail holds. */
    fun sampleCount(packed: JSONObject) = packed.optJSONArray("sample_rows")?.length() ?: packed.optJSONArray("packed_samples")?.length() ?: 0

    private fun value(k: String, v: Any?): Any? = if (v is Number) (if (k == "epoch_sec") v.toLong() else if (k in wholeNumbers) v.toInt() else v.toDouble()) else null

    private fun unpack(a: JSONArray): List<Map<String, Any?>> = a.objects().map { o ->
        val m = LinkedHashMap<String, Any?>()
        o.keys().forEach { k -> m[k] = value(k, o.opt(k)) }
        m
    }

    private fun unpackRows(cols: JSONArray, rows: JSONArray): List<Map<String, Any?>> {
        val names = (0 until cols.length()).map { cols.optString(it) }
        return (0 until rows.length()).mapNotNull { i ->
            val r = rows.optJSONArray(i) ?: return@mapNotNull null
            val m = LinkedHashMap<String, Any?>()
            names.forEachIndexed { j, k -> value(k, r.opt(j))?.let { m[k] = it } }
            m
        }
    }
}
