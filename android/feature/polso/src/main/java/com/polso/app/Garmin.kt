package com.polso.app

import com.polso.feature.polso.R

import com.polso.ui.*

import androidx.core.content.edit
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Garmin's Personal API, straight from this phone. Health Connect only gets a run's start, end and a few speed points
 * from Garmin; the API also has heart rate, cadence, training effect and more.
 *
 * Each person makes their own Personal API key on Garmin Connect (web) › Settings, so there is no Polso server and
 * no sign-in page: the key stays in [Vault] on this phone. Polso swaps the key for a pass (Garmin calls it an access
 * token) that lasts 24 hours, and gets a new one by itself when it runs out.
 *
 * Garmin hasn't published the exact answer shapes yet, so this reads them loosely and [test] reports what came back.
 */
object Garmin {
    const val KEY_PAGE = "https://connect.garmin.com/modern/settings"
    private const val API = "https://personal.connectapi.garmin.com"
    private const val TOKEN = "$API/personalapitoken-service/personal-api/personal-api-key/token"
    private const val PREFS = "polso_garmin"

    private val lock = Mutex()
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /* ---------- the person's key ---------- */

    fun hasKey(c: Context) = Vault.has(c, "garmin_key")
    /** Keeps the key as pasted, minus spaces and line breaks a phone copy can add. */
    fun setKey(c: Context, key: String) {
        Vault.put(c, "garmin_key", key.filterNot { it.isWhitespace() })
        dropPass(c)
    }
    fun remove(c: Context) { Vault.put(c, "garmin_key", null); dropPass(c); p(c).edit { clear() }; GarminStore.clear(c); GarminSync.forget(c); GarminDetailSync.forget(c) }
    private fun dropPass(c: Context) { Vault.put(c, "garmin_token", null); p(c).edit { remove("expires") } }

    /* ---------- the 24 hour pass ---------- */

    /** A valid pass, asking Garmin for a new one when the old one ran out. One request at a time. */
    private suspend fun pass(c: Context): String = lock.withLock {
        val now = System.currentTimeMillis()
        Vault.get(c, "garmin_token")?.takeIf { now < p(c).getLong("expires", 0) }?.let { return@withLock it }
        val key = Vault.get(c, "garmin_key") ?: throw GarminError(c.getString(R.string.gerr_no_key))
        val text = withContext(Dispatchers.IO) {
            val conn = (URL(TOKEN).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 20_000; readTimeout = 30_000; useCaches = false
                setRequestProperty("Authorization", "ApiKey $key")
            }
            read(c, conn)
        }
        val (token, seconds) = parsePass(text)
        Vault.put(c, "garmin_token", token)
        // Renew 10 minutes early so a pass never runs out halfway through a request.
        p(c).edit { putLong("expires", now + (seconds - 600).coerceAtLeast(60) * 1000) }
        token
    }

    /** Garmin's answer may be JSON (access_token, accessToken or token) or just the pass itself. Lifetime defaults to 24 hours. */
    fun parsePass(text: String): Pair<String, Long> {
        val t = text.trim()
        if (t.startsWith("{")) {
            val j = JSONObject(t)
            val token = listOf("access_token", "accessToken", "token").firstNotNullOfOrNull { k -> j.optString(k).takeIf { it.isNotEmpty() } }
                ?: throw GarminError("Garmin answered, but without a pass. Fields: " + j.keys().asSequence().joinToString())
            val secs = listOf("expires_in", "expiresIn").firstNotNullOfOrNull { k -> j.optLong(k, 0).takeIf { it > 0 } } ?: 24 * 3600L
            return token to secs
        }
        val token = t.trim('"')
        if (token.isEmpty()) throw GarminError("Garmin sent an empty pass.")
        return token to 24 * 3600L
    }

    /* ---------- reading ---------- */

    /** GET a path on Garmin's API; answers the raw text. A 401 drops the pass once and tries again with a fresh one. */
    suspend fun get(c: Context, path: String): String {
        suspend fun once(): String {
            val token = pass(c)
            return withContext(Dispatchers.IO) {
                val conn = (URL(API + path).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Authorization", "Bearer $token"); setRequestProperty("Accept", "application/json")
                    connectTimeout = 20_000; readTimeout = 30_000; useCaches = false
                }
                read(c, conn)
            }
        }
        return try { once() } catch (e: GarminError) {
            if (e.code != 401) throw e
            dropPass(c); once()
        }
    }

    /** What Garmin sent for a file: the answer's number, its kind, and the bytes (empty when it said no). */
    class FileAnswer(val code: Int, val type: String, val bytes: ByteArray)

    /** GET a file (not text) from Garmin's API, up to [max] bytes. Never throws for an answer like 404: the code says it. */
    suspend fun file(c: Context, path: String, max: Int = 30_000_000): FileAnswer {
        suspend fun once(): FileAnswer {
            val token = pass(c)
            return withContext(Dispatchers.IO) {
                val conn = (URL(API + path).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Authorization", "Bearer $token"); setRequestProperty("Accept", "*/*")
                    connectTimeout = 20_000; readTimeout = 60_000; useCaches = false
                }
                try {
                    val code = conn.responseCode
                    val bytes = if (code in 200..299) conn.inputStream.use { input ->
                        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
                        while (out.size() < max) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                        out.toByteArray()
                    } else ByteArray(0)
                    FileAnswer(code, conn.contentType.orEmpty(), bytes)
                } finally { conn.disconnect() }
            }
        }
        val first = once()
        if (first.code != 401) return first
        dropPass(c); return once()
    }

    /** The newest activities, newest first. Garmin's list may come as a plain list or wrapped in an object. */
    suspend fun activities(c: Context, start: Int = 0, limit: Int = 10): List<JSONObject> {
        val text = get(c, "/activitylist-service/activities/search/activities?start=$start&limit=$limit").trim()
        val arr = try {
            if (text.startsWith("[")) JSONArray(text) else JSONObject(text).let { j ->
                j.keys().asSequence().firstNotNullOfOrNull { j.optJSONArray(it) } ?: JSONArray()
            }
        } catch (e: org.json.JSONException) { throw GarminError(c.getString(R.string.gerr_unreadable)) }
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    /* ---------- the test on Settings › Garmin ---------- */

    data class Test(val ok: Boolean, val lines: List<Pair<String, String>>, val fields: String)

    /** Gets a pass, reads the last 5 activities, and says in words what came back. Saves nothing yet. */
    suspend fun test(c: Context): Test {
        val lines = mutableListOf<Pair<String, String>>()
        try { pass(c); lines += "Key" to c.getString(R.string.gerr_key_ok) } catch (e: Exception) {
            return Test(false, listOf("Key" to (e.message ?: c.getString(R.string.gerr_key_no))), "")
        }
        val acts = try { activities(c, 0, 5) } catch (e: Exception) {
            return Test(false, lines + ("Activities" to (e.message ?: c.getString(R.string.gerr_acts_no))), "")
        }
        if (acts.isEmpty()) return Test(true, lines + ("Activities" to c.getString(R.string.gerr_acts_none)), "")
        lines += "Activities" to c.resources.getQuantityString(R.plurals.gerr_acts_found, acts.size, acts.size)
        acts.firstOrNull()?.let { a -> lines += "Latest" to describe(a) }
        return Test(true, lines, "")
    }

    /** "Running, 2 Dec: 10.2 km in 52m, heart 148 avg / 171 max, cadence 172." from whatever fields are there. */
    fun describe(a: JSONObject): String {
        val type = a.optJSONObject("activityType")?.optString("typeKey")?.takeIf { it.isNotEmpty() }
            ?: a.optString("activityName").ifEmpty { "Activity" }
        val name = type.replace('_', ' ').replaceFirstChar { it.uppercase() }
        val start = a.optString("startTimeLocal").ifEmpty { a.optString("startTimeGMT") }
        val day = runCatching { java.time.LocalDateTime.parse(start.replace(' ', 'T')).format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)) }
            .getOrDefault(start.take(10))
        val bits = mutableListOf<String>()
        a.optDouble("distance").takeIf { !it.isNaN() && it > 0 }?.let { bits += "%.1f km".format(Locale.ENGLISH, it / 1000) }
        a.optDouble("duration").takeIf { !it.isNaN() && it > 0 }?.let { bits += "in " + hm((it * 1000).toLong()) }
        val km = a.optDouble("distance") / 1000; val secs = a.optDouble("movingDuration").takeIf { !it.isNaN() && it > 0 } ?: a.optDouble("duration")
        if (type.contains("running") && km > 0.5 && !secs.isNaN()) (secs / km).toInt().let { bits += "%d:%02d /km".format(Locale.ENGLISH, it / 60, it % 60) }
        val avg = a.optDouble("averageHR"); val max = a.optDouble("maxHR")
        if (!avg.isNaN()) bits += "heart ${avg.toInt()} avg" + if (!max.isNaN()) " / ${max.toInt()} max" else ""
        listOf("averageRunningCadenceInStepsPerMinute", "averageBikingCadenceInRevPerMinute").firstNotNullOfOrNull { k -> a.optDouble(k).takeIf { !it.isNaN() } }
            ?.let { bits += "cadence ${it.toInt()}" }
        a.optDouble("aerobicTrainingEffect").takeIf { !it.isNaN() }?.let { bits += "training effect %.1f".format(Locale.ENGLISH, it) }
        a.optDouble("vO2MaxValue").takeIf { !it.isNaN() && it > 0 }?.let { bits += "VO2max ${it.toInt()}" }
        return "$name${if (day.isNotEmpty()) ", $day" else ""}" + if (bits.isEmpty()) "." else ": " + bits.joinToString(", ") + "."
    }

    private fun hm(ms: Long): String { val m = ms / 60_000; return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m" }

    /* ---------- plain HTTP ---------- */

    class GarminError(message: String, val code: Int = 0) : Exception(message)

    private fun read(c: Context, conn: HttpURLConnection): String {
        val (code, text) = conn.answer()
        if (code !in 200..299) {
            val why = runCatching { JSONObject(text).let { j -> listOf("message", "error_description", "error").firstNotNullOfOrNull { k -> j.optString(k).takeIf { it.isNotEmpty() } } } }.getOrNull()?.take(200)
            throw GarminError(when (code) {
                401, 403 -> c.getString(R.string.gerr_401, code) + (why?.let { " $it" } ?: "")
                429 -> c.getString(R.string.gerr_429)
                else -> c.getString(R.string.gerr_code, code) + (why?.let { " $it" } ?: "")
            }, code)
        }
        return text
    }
}
