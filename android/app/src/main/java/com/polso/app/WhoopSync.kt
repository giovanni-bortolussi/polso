package com.polso.app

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
) {
    val nights get() = sleeps.count { !it.optBoolean("nap") }
}

/**
 * WHOOP records on this phone, in one encrypted file (key in the Keystore, like the rest of Polso).
 * Kept as WHOOP sent them, so later steps (Coach, Trends) can use any field without syncing again.
 */
object WhoopStore {
    private const val FILE = "whoop.bin"
    /** Older than this is dropped: plenty for trends, and keeps the file small. */
    private val KEEP = Duration.ofDays(400)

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
        return WhoopData(list("sleeps"), list("recoveries"), list("cycles"), list("workouts"))
    }

    fun save(c: Context, d: WhoopData) {
        val j = JSONObject()
            .put("sleeps", JSONArray(d.sleeps)).put("recoveries", JSONArray(d.recoveries))
            .put("cycles", JSONArray(d.cycles)).put("workouts", JSONArray(d.workouts))
        val f = file(c)
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.writeBytes(Vault.seal(j.toString()))
        tmp.renameTo(f)
        cache = d
    }

    fun clear(c: Context) { file(c).delete(); cache = null }

    /** Adds new records and replaces ones WHOOP changed (a night is often re-scored later), by id. Drops very old ones. */
    fun merge(old: List<JSONObject>, new: List<JSONObject>, id: (JSONObject) -> String): List<JSONObject> {
        val m = LinkedHashMap<String, JSONObject>()
        old.forEach { m[id(it)] = it }
        new.forEach { m[id(it)] = it }
        val cutoff = Instant.now().minus(KEEP)
        return m.values.filter { r -> runCatching { Instant.parse(r.optString("start", r.optString("created_at"))).isAfter(cutoff) }.getOrDefault(true) }
    }
}

/**
 * Brings WHOOP's records to the phone. The first time it fetches the last 90 days; after that only the last few days
 * (WHOOP re-scores a night or a day for a while, so those are fetched again).
 *
 * Runs when Polso opens (at most every 15 minutes) and from the morning job. One sync at a time.
 */
object WhoopSync {
    private const val PREFS = "polso_whoop"
    private val FIRST = Duration.ofDays(90)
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
        val first = WhoopStore.load(c).sleeps.isEmpty() && lastOk(c) == 0L
        val from = Instant.now().minus(if (first) FIRST else AGAIN)
        try {
            val sleeps = fetch(c, "/v2/activity/sleep", from)
            val recoveries = fetch(c, "/v2/recovery", from)
            val cycles = fetch(c, "/v2/cycle", from)
            val workouts = fetch(c, "/v2/activity/workout", from)
            val d = WhoopStore.load(c)
            WhoopStore.save(c, WhoopData(
                sleeps = WhoopStore.merge(d.sleeps, sleeps) { it.optString("id") },
                // A recovery belongs to one night; WHOOP may send it again when the night is re-scored.
                recoveries = WhoopStore.merge(d.recoveries, recoveries) { it.optString("sleep_id").ifEmpty { it.optString("cycle_id") } },
                cycles = WhoopStore.merge(d.cycles, cycles) { it.optString("id") },
                workouts = WhoopStore.merge(d.workouts, workouts) { it.optString("id") },
            ))
            p(c).edit().putLong("synced", System.currentTimeMillis()).remove("sync_error").apply()
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val why = e.message ?: "Couldn't reach WHOOP."
            p(c).edit().putString("sync_error", why).apply()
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
        } while (next != null && pages < 40) // 40 pages = 1,000 records, far more than 90 days.
        return out
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
