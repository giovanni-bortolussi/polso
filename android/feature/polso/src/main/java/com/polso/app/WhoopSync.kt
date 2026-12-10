package com.polso.app

import com.polso.ui.*

import androidx.core.content.edit
import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant

/** Everything saved from WHOOP: its own records, as WHOOP sent them, keyed by WHOOP's ids. */
data class WhoopData(
    val sleeps: List<JSONObject> = emptyList(),
    val recoveries: List<JSONObject> = emptyList(),
    val cycles: List<JSONObject> = emptyList(),
    val workouts: List<JSONObject> = emptyList(),
    /** WHOOP's body measurements, one per date they were synced (WHOOP itself keeps only the latest). */
    val body: List<JSONObject> = emptyList(),
) {
    val nights get() = sleeps.count { !it.optBoolean("nap") }
}

/**
 * WHOOP records on this phone, in one encrypted file (key in the Keystore, like the rest of Polso).
 * Kept as WHOOP sent them, so the coach's data tables can be rebuilt from them at any time without syncing again.
 */
object WhoopStore {
    private const val FILE = "whoop.bin"

    @Volatile private var cache: WhoopData? = null

    private fun file(c: Context) = File(c.filesDir, FILE)

    fun load(c: Context): WhoopData {
        cache?.let { return it }
        val f = file(c)
        val text = if (f.exists()) Vault.open(f.readBytes()) else null
        val d = text?.let { runCatching { parse(JSONObject(it)) }.getOrNull() } ?: WhoopData()
        cache = d
        return d
    }

    private fun parse(j: JSONObject): WhoopData {
        fun list(k: String) = j.optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
        return WhoopData(list("sleeps"), list("recoveries"), list("cycles"), list("workouts"), list("body"))
    }

    fun save(c: Context, d: WhoopData) {
        val j = JSONObject()
            .put("sleeps", JSONArray(d.sleeps)).put("recoveries", JSONArray(d.recoveries))
            .put("cycles", JSONArray(d.cycles)).put("workouts", JSONArray(d.workouts)).put("body", JSONArray(d.body))
        val f = file(c)
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.writeBytes(Vault.seal(j.toString()))
        tmp.renameTo(f)
        cache = d
    }

    fun clear(c: Context) { file(c).delete(); cache = null }

    /** Adds new records and replaces ones WHOOP changed (a night is often re-scored later), by id. Drops ones before 1 January 2025. */
    fun merge(old: List<JSONObject>, new: List<JSONObject>, id: (JSONObject) -> String): List<JSONObject> {
        val m = LinkedHashMap<String, JSONObject>()
        old.forEach { m[id(it)] = it }
        new.forEach { m[id(it)] = it }
        val cutoff = com.polso.core.History.startInstant()
        return m.values.filter { r -> runCatching { Instant.parse(r.optString("start", r.optString("created_at"))).isAfter(cutoff) }.getOrDefault(true) }
    }
}

/**
 * Brings WHOOP's records to the phone. The first time it fetches everything since 1 January 2025; after that only the last few days
 * (WHOOP re-scores a night or a day for a while, so those are fetched again).
 *
 * Runs when Polso opens (at most every 15 minutes) and from the morning job. One sync at a time.
 */
object WhoopSync {
    private const val PREFS = "polso_whoop"
    /** Set once everything since 1 January 2025 is on the phone: phones that only had the older 9 months fetch the rest once. */
    const val FULL = "has_since_2025"
    /** WHOOP allows 100 requests a minute: a pause between pages keeps the long first sync under that. */
    private const val PAGE_PAUSE_MS = 700L
    private val AGAIN = Duration.ofDays(4)
    private val QUIET = Duration.ofMinutes(15)

    private val lock = Mutex()
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** When the last sync finished well, in milliseconds, or 0. */
    fun lastOk(c: Context) = p(c).getLong("synced", 0)
    /** What went wrong last time, or null when the last sync worked. */
    fun lastError(c: Context): String? = p(c).getString("sync_error", null)

    /** Syncs unless one finished well in the last 15 minutes (or [force]). Returns null when it worked or wasn't needed, or the problem. */
    suspend fun maybe(c: Context, force: Boolean = false): String? {
        if (!Whoop.signedIn(c)) return null
        if (!force && System.currentTimeMillis() - lastOk(c) < QUIET.toMillis()) return null
        return run(c)
    }

    private suspend fun run(c: Context): String? = lock.withLock {
        val first = !p(c).getBoolean(FULL, false)
        val from = if (first) com.polso.core.History.startInstant() else Instant.now().minus(AGAIN)
        try {
            val sleeps = fetch(c, "/v2/activity/sleep", from)
            val recoveries = fetch(c, "/v2/recovery", from)
            val cycles = fetch(c, "/v2/cycle", from)
            val workouts = fetch(c, "/v2/activity/workout", from)
            // Weight, height and max heart rate: WHOOP has only today's values, so Polso keeps one row per date to build a history.
            val body = runCatching { Whoop.get(c, "/v2/user/measurement/body") }.getOrNull()
                ?.takeIf { it.has("weight_kilogram") || it.has("height_meter") }
                ?.let { JSONObject(it.toString()).put("date", java.time.LocalDate.now().toString()) }
            val d = WhoopStore.load(c)
            WhoopStore.save(c, WhoopData(
                sleeps = WhoopStore.merge(d.sleeps, sleeps) { it.optString("id") },
                // A recovery belongs to one night; WHOOP may send it again when the night is re-scored.
                recoveries = WhoopStore.merge(d.recoveries, recoveries) { it.optString("sleep_id").ifEmpty { it.optString("cycle_id") } },
                cycles = WhoopStore.merge(d.cycles, cycles) { it.optString("id") },
                workouts = WhoopStore.merge(d.workouts, workouts) { it.optString("id") },
                body = (d.body.filter { it.optString("date") != body?.optString("date") } + listOfNotNull(body)).sortedBy { it.optString("date") }.takeLast(800),
            ))
            p(c).edit { putLong("synced", System.currentTimeMillis()).putBoolean(FULL, true).remove("sync_error") }
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val why = e.message ?: "Couldn't reach WHOOP."
            p(c).edit { putString("sync_error", why) }
            why
        }
    }

    /** Every record of one kind since [from], page by page (WHOOP sends at most 25 at a time). */
    private suspend fun fetch(c: Context, path: String, from: Instant): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        var next: String? = null
        var pages = 0
        do {
            val q = "?limit=25&start=" + enc(from.toString()) + (next?.let { "&nextToken=" + enc(it) } ?: "")
            val j = Whoop.get(c, path + q)
            j.optJSONArray("records")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(out::add) }
            next = j.optString("next_token").takeIf { it.isNotEmpty() && it != "null" }
            pages++
            if (next != null) kotlinx.coroutines.delay(PAGE_PAUSE_MS)
        } while (next != null && pages < 200) // 200 pages = 5,000 records, far more than since January 2025.
        return out
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}

/**
 * Puts WHOOP's own records into Polso's days: the night (sleep, stages, HRV, recovery) and the day's strain.
 * A workout both Garmin and WHOOP saw becomes one: Garmin's details with WHOOP's strain.
 */
object WhoopMerge {
    fun apply(days: List<Day>, w: WhoopData): List<Day> {
        if (w.sleeps.isEmpty() && w.cycles.isEmpty() && w.workouts.isEmpty()) return days
        val zone = java.time.ZoneId.systemDefault()
        fun inst(s: String) = runCatching { Instant.parse(s) }.getOrNull()
        fun date(i: Instant) = i.atZone(zone).toLocalDate()
        val byDate = days.associateBy { it.date }.toMutableMap()
        fun upd(d: java.time.LocalDate, f: (Day) -> Day) { byDate[d] = f(byDate[d] ?: Day(d)) }

        // Nights: the main sleep of each day (naps left out), with its recovery.
        val recoveryBySleep = w.recoveries.associateBy { it.optString("sleep_id") }
        w.sleeps.filter { !it.optBoolean("nap") && it.optString("score_state") == "SCORED" }
            .mapNotNull { s -> inst(s.optString("end"))?.let { e -> date(e) to s } }
            .groupBy({ it.first }, { it.second })
            .forEach { (d, list) ->
                val s = list.maxBy { it.optJSONObject("score")?.optJSONObject("stage_summary")?.optLong("total_in_bed_time_milli") ?: 0 }
                val score = s.optJSONObject("score") ?: return@forEach
                val st = score.optJSONObject("stage_summary")
                val deep = st?.optLong("total_slow_wave_sleep_time_milli")?.div(60_000)?.toInt()
                val rem = st?.optLong("total_rem_sleep_time_milli")?.div(60_000)?.toInt()
                val light = st?.optLong("total_light_sleep_time_milli")?.div(60_000)?.toInt()
                val asleep = if (deep != null && rem != null && light != null) deep + rem + light else null
                val breathing = score.optDouble("respiratory_rate").takeIf { !it.isNaN() && it > 0 }
                val rec = recoveryBySleep[s.optString("id")]?.takeIf { it.optString("score_state") == "SCORED" }?.optJSONObject("score")
                upd(d) { day ->
                    val sleep = asleep?.takeIf { it > 0 }
                    val rhr = rec?.optDouble("resting_heart_rate")?.takeIf { !it.isNaN() && it > 0 }
                    val spo2 = if (day.oxygen == null) rec?.optDouble("spo2_percentage")?.takeIf { !it.isNaN() && it > 0 } else null
                    val br = if (day.breathing == null) breathing else null
                    val hrv = rec?.optDouble("hrv_rmssd_milli")?.takeIf { !it.isNaN() && it > 0 }
                    val recovery = rec?.optDouble("recovery_score")?.takeIf { !it.isNaN() }?.toInt()
                    day.copy(
                        sleepMin = sleep ?: day.sleepMin, deepMin = deep, remMin = rem,
                        breathing = br ?: day.breathing, restingHr = rhr ?: day.restingHr, oxygen = spo2 ?: day.oxygen,
                        hrv = hrv, recovery = recovery,
                    )
                }
            }

        // Days: a WHOOP cycle runs from falling asleep to the next sleep, so it belongs to the day you woke up in.
        w.cycles.forEach { c ->
            val start = inst(c.optString("start")) ?: return@forEach
            val strain = c.optJSONObject("score")?.optDouble("strain")?.takeIf { !it.isNaN() } ?: return@forEach
            upd(date(start.plus(Duration.ofHours(12)))) { it.copy(strain = strain) }
        }

        // Workouts: add WHOOP's strain and heart rate to the same workout from Garmin; keep WHOOP-only ones too.
        w.workouts.forEach { r ->
            val start = inst(r.optString("start")) ?: return@forEach
            val end = inst(r.optString("end")) ?: return@forEach
            val sc = r.optJSONObject("score")
            val strain = sc?.optDouble("strain")?.takeIf { !it.isNaN() }
            val avgHr = sc?.optInt("average_heart_rate")?.takeIf { it > 0 }
            val hard = sc?.optJSONObject("zone_durations")?.let { z -> ((z.optLong("zone_four_milli") + z.optLong("zone_five_milli")) / 60_000).toInt() }
            val d = date(start)
            upd(d) { day ->
                val i = day.workouts.indexOfFirst { overlap(it.start, it.end, start, end) }
                if (i >= 0) day.copy(workouts = day.workouts.toMutableList().also { l -> l[i] = l[i].copy(strain = strain, avgHr = l[i].avgHr ?: avgHr, hardMin = l[i].hardMin ?: hard) })
                else {
                    val km = sc?.optDouble("distance_meter")?.takeIf { !it.isNaN() && it > 100 }?.div(1000)
                    day.copy(workouts = (day.workouts + Workout(start, end, sportName(r.optString("sport_name")), km, SOURCE_WHOOP, strain, avgHr, hard)).sortedBy { it.start })
                }
            }
        }
        return byDate.values.sortedBy { it.date }
    }

    /** Same workout if they overlap for at least half of the shorter one. */
    private fun overlap(a1: Instant, a2: Instant, b1: Instant, b2: Instant): Boolean {
        val shared = Duration.between(maxOf(a1, b1), minOf(a2, b2)).seconds
        val shorter = minOf(Duration.between(a1, a2).seconds, Duration.between(b1, b2).seconds).coerceAtLeast(1)
        return shared >= shorter / 2
    }

    private fun sportName(s: String) = when (s.lowercase()) {
        "running" -> "Run"; "cycling" -> "Ride"; "walking" -> "Walk"; "hiking/rucking", "hiking" -> "Hike"
        "weightlifting", "functional fitness", "strength trainer" -> "Strength"; "yoga" -> "Yoga"; "swimming" -> "Swim"
        "" -> "Workout"
        else -> s.replaceFirstChar { it.uppercase() }
    }
}
