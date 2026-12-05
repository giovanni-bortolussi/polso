package com.polso.app

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/**
 * Garmin activities on this phone, in one encrypted file (key in the Keystore, like the rest of Polso).
 * Kept as Garmin sent them, minus who you are and where you were (name, photo, exact start/end position), so the coach's
 * data tables can be rebuilt from them at any time without syncing again. Only the start, rounded to about 10 km, is kept,
 * for the weather at the run ([WeatherSync]).
 */
object GarminStore {
    private const val FILE = "garmin.bin"
    /** Older than this is dropped: plenty for trends, and keeps the file small. */
    private val KEEP = Duration.ofDays(400)
    /** The start of the activity, rounded to about 10 km (one decimal of a degree). */
    const val LAT = "polsoApproxLat"
    const val LON = "polsoApproxLon"
    /** Fields Polso never keeps: your identity and exact location. */
    private val DROP = Regex("^(owner.*|startLatitude|startLongitude|endLatitude|endLongitude|locationName)$")

    @Volatile private var cache: List<JSONObject>? = null

    private fun file(c: Context) = File(c.filesDir, FILE)

    fun load(c: Context): List<JSONObject> {
        cache?.let { return it }
        val f = file(c)
        val text = if (f.exists()) Vault.open(f.readBytes()) else null
        val list = text?.let { t -> runCatching { JSONObject(t).optJSONArray("activities")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } }.getOrNull() } ?: emptyList()
        cache = list
        return list
    }

    fun save(c: Context, list: List<JSONObject>) {
        val f = file(c)
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.writeBytes(Vault.seal(JSONObject().put("activities", JSONArray(list)).toString()))
        tmp.renameTo(f)
        cache = list
    }

    fun clear(c: Context) { file(c).delete(); cache = null }

    /** A copy without the fields in [DROP], plus the start rounded to about 10 km when Garmin had a position. */
    fun clean(a: JSONObject): JSONObject {
        val out = JSONObject()
        a.keys().forEach { k -> if (!DROP.matches(k)) out.put(k, a.get(k)) }
        val lat = a.optDouble("startLatitude"); val lon = a.optDouble("startLongitude")
        if (!lat.isNaN() && !lon.isNaN() && !(lat == 0.0 && lon == 0.0)) { out.put(LAT, com.polso.core.Weather.round(lat)); out.put(LON, com.polso.core.Weather.round(lon)) }
        return out
    }

    /** When an activity started, from Garmin's "2026-12-02 06:30:00" in UTC (or its millisecond timestamp). */
    fun start(a: JSONObject): Instant? =
        runCatching { LocalDateTime.parse(a.optString("startTimeGMT").replace(' ', 'T')).toInstant(ZoneOffset.UTC) }.getOrNull()
            ?: a.optLong("beginTimestamp", 0).takeIf { it > 0 }?.let { Instant.ofEpochMilli(it) }

    /** Adds new activities and replaces ones Garmin changed (you renamed one, say), by id, newest first. Drops very old ones. */
    fun merge(old: List<JSONObject>, new: List<JSONObject>): List<JSONObject> {
        val m = LinkedHashMap<String, JSONObject>()
        old.forEach { m[it.optString("activityId")] = it }
        new.forEach { m[it.optString("activityId")] = it }
        val cutoff = Instant.now().minus(KEEP)
        return m.values.filter { start(it)?.isAfter(cutoff) ?: true }.sortedByDescending { start(it) ?: Instant.EPOCH }
    }

    /** Runs only (any running kind: road, trail, treadmill, track). */
    fun runs(list: List<JSONObject>) = list.filter { it.optJSONObject("activityType")?.optString("typeKey")?.contains("running") == true }
}

/**
 * Brings Garmin's activities to the phone. The first time it fetches the last 9 months; after that only the last
 * week (so an activity you edit on Garmin Connect is picked up again).
 *
 * Runs when Polso opens (at most every 15 minutes) and from the morning job. One sync at a time.
 */
object GarminSync {
    private const val PREFS = "polso_garmin_sync"
    private val FIRST = Duration.ofDays(270)
    /**
     * Set once the 9 months are on the phone. Renamed when what Polso keeps changes, so every phone fetches the 9 months
     * once more: the second name added the rounded start place for the weather.
     */
    private const val FULL = "has_270_days_with_place"
    private val AGAIN = Duration.ofDays(7)
    private val QUIET = Duration.ofMinutes(15)
    private const val PAGE = 50

    private val lock = Mutex()
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** When the last sync finished well, in milliseconds, or 0. */
    fun lastOk(c: Context) = p(c).getLong("synced", 0)
    /** What went wrong last time, or null when the last sync worked. */
    fun lastError(c: Context): String? = p(c).getString("sync_error", null)
    fun forget(c: Context) = p(c).edit().clear().apply()

    /** Syncs unless one finished well in the last 15 minutes (or [force]). Returns null when it worked or wasn't needed, or the problem. */
    suspend fun maybe(c: Context, force: Boolean = false): String? {
        if (!Garmin.hasKey(c)) return null
        if (!force && System.currentTimeMillis() - lastOk(c) < QUIET.toMillis()) return null
        return run(c)
    }

    private suspend fun run(c: Context): String? = lock.withLock {
        val first = !p(c).getBoolean(FULL, false)
        val from = Instant.now().minus(if (first) FIRST else AGAIN)
        try {
            // Garmin lists activities newest first: read page by page until one starts before [from].
            val got = mutableListOf<JSONObject>()
            var start = 0
            while (start < 2000) {
                val page = Garmin.activities(c, start, PAGE)
                got += page.filter { (GarminStore.start(it) ?: Instant.now()).isAfter(from) }.map(GarminStore::clean)
                if (page.size < PAGE || page.any { GarminStore.start(it)?.isBefore(from) == true }) break
                start += PAGE
            }
            GarminStore.save(c, GarminStore.merge(GarminStore.load(c), got))
            p(c).edit().putLong("synced", System.currentTimeMillis()).putBoolean(FULL, true).remove("sync_error").apply()
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val why = e.message ?: "Couldn't reach Garmin."
            p(c).edit().putString("sync_error", why).apply()
            why
        }
    }
}

/**
 * Puts Garmin's own activities into Polso's days, before [WhoopMerge].
 * Every activity counts as training, runs or not (a group session of drills is still a workout).
 */
object GarminMerge {
    fun apply(days: List<Day>, list: List<JSONObject>): List<Day> {
        if (list.isEmpty()) return days
        val zone = java.time.ZoneId.systemDefault()
        val byDate = days.associateBy { it.date }.toMutableMap()
        list.forEach { a ->
            val w = workout(a) ?: return@forEach
            val d = w.start.atZone(zone).toLocalDate()
            val day = byDate[d] ?: Day(d)
            byDate[d] = day.copy(workouts = (day.workouts + w).sortedBy { it.start })
        }
        return byDate.values.sortedBy { it.date }
    }

    /** One Garmin activity as a Polso workout. */
    internal fun workout(a: JSONObject): Workout? {
        val start = GarminStore.start(a) ?: return null
        val secs = a.optDouble("elapsedDuration").takeIf { !it.isNaN() && it > 0 } ?: a.optDouble("duration").takeIf { !it.isNaN() && it > 0 } ?: return null
        fun num(k: String) = a.optDouble(k).takeIf { !it.isNaN() && it > 0 }
        val type = a.optJSONObject("activityType")?.optString("typeKey").orEmpty()
        val km = num("distance")?.takeIf { it > 100 }?.div(1000)
        val hard = listOf("hrTimeInZone_4", "hrTimeInZone_5").mapNotNull { num(it) }.takeIf { it.isNotEmpty() }?.sum()?.div(60)?.toInt()
        val cadence = (num("averageRunningCadenceInStepsPerMinute") ?: num("averageBikingCadenceInRevPerMinute"))?.toInt()
        return Workout(
            start = start, end = start.plusMillis((secs * 1000).toLong()), name = name(type), km = km, app = SOURCE_GARMIN,
            avgHr = num("averageHR")?.toInt(), hardMin = hard, maxHr = num("maxHR")?.toInt(), cadence = cadence,
            effect = num("aerobicTrainingEffect"), effectLabel = a.optString("trainingEffectLabel").takeIf { it.isNotEmpty() && it != "null" }?.let(::label),
            vo2max = num("vO2MaxValue"), climbM = num("elevationGain")?.toInt(), movingSec = num("movingDuration")?.toLong(),
            garminId = a.optString("activityId").takeIf { it.isNotEmpty() && it != "null" },
        )
    }

    /** "TEMPO" or "AEROBIC_BASE" as "Tempo", "Aerobic base". */
    private fun label(s: String) = s.lowercase(Locale.ENGLISH).replace('_', ' ').replaceFirstChar { it.uppercase() }

    private fun name(type: String) = when {
        "running" in type -> "Run"
        "cycling" in type || "biking" in type -> "Ride"
        "walking" in type -> "Walk"
        "hiking" in type -> "Hike"
        "swimming" in type -> "Swim"
        "strength" in type -> "Strength"
        "yoga" in type -> "Yoga"
        type.isEmpty() -> "Workout"
        else -> label(type)
    }

}
