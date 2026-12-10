package com.polso.app

import com.polso.feature.polso.R

import com.polso.ui.*

import androidx.core.content.edit
import androidx.core.net.toUri
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale

/**
 * WHOOP's own API, straight from this phone. The API has
 * sleep stages, HRV, recovery and strain.
 *
 * Each person uses their own WHOOP developer app (made on developer.whoop.com), so there is no Polso server:
 * the app's ID and secret, and the sign-in keys, stay in [Vault] on this phone.
 *
 * Sign in once in the browser; WHOOP sends the browser back to [REDIRECT], which reopens Polso.
 * After that Polso uses a short-lived access key and swaps the refresh key for a new pair when it runs out.
 * WHOOP's refresh keys work only once, so every swap goes through [lock]: two at once would sign you out.
 */
object Whoop {
    const val REDIRECT = "polso://whoop/callback"
    const val DEV_SITE = "https://developer-dashboard.whoop.com"
    private const val AUTH = "https://api.prod.whoop.com/oauth/oauth2/auth"
    private const val TOKEN = "https://api.prod.whoop.com/oauth/oauth2/token"
    private const val API = "https://api.prod.whoop.com/developer"
    // No read:profile: Polso doesn't need your name, and WHOOP apps often don't have that permission ticked.
    private const val SCOPES = "offline read:recovery read:cycles read:workout read:sleep read:body_measurement"
    private const val PREFS = "polso_whoop"

    private val lock = Mutex()
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /* ---------- the person's own WHOOP app ---------- */

    fun clientId(c: Context) = p(c).getString("client_id", "")!!
    fun hasSecret(c: Context) = Vault.has(c, "whoop_secret")
    /** Keeps only the characters a Client ID can have: a copy from a phone browser can carry hidden ones. */
    fun cleanId(id: String) = id.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == '-' }.lowercase(Locale.ENGLISH)
    /** WHOOP Client IDs look like 57b50bf7-0b76-43c7-8609-b1ec1757d15e. Catches a half-pasted or doubled ID before WHOOP says "client does not exist". */
    fun looksLikeId(id: String) = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").matches(cleanId(id))
    fun setApp(c: Context, id: String, secret: String?) {
        p(c).edit { putString("client_id", cleanId(id)) }
        if (!secret.isNullOrBlank()) Vault.put(c, "whoop_secret", secret.trim())
    }
    fun hasApp(c: Context) = clientId(c).isNotEmpty() && hasSecret(c)
    fun signedIn(c: Context) = Vault.has(c, "whoop_refresh")

    /** Forgets the sign-in, and with [app] also the app's ID and secret. */
    fun signOut(c: Context, app: Boolean = false) {
        Vault.put(c, "whoop_access", null); Vault.put(c, "whoop_refresh", null)
        p(c).edit { remove("expires").remove("state") }
        if (app) {
            Vault.put(c, "whoop_secret", null); p(c).edit { remove("client_id") }; WhoopStore.clear(c)
            // The next sign-in fetches everything since 1 January 2025 again.
            c.getSharedPreferences("polso_whoop", Context.MODE_PRIVATE).edit { remove(WhoopSync.FULL).remove("synced") }
        }
    }

    /* ---------- sign in ---------- */

    /** The WHOOP page to open in the browser. Remembers a random "state" so only our own sign-in is accepted on the way back. */
    fun signInUrl(c: Context): Uri {
        val state = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        p(c).edit { putString("state", state) }
        return AUTH.toUri().buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", clientId(c))
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("state", state)
            .build()
    }

    fun isCallback(uri: Uri?) = uri != null && uri.scheme == "polso" && uri.host == "whoop"

    /** Back from the browser: swaps the one-time code for the keys. Returns null when it worked, or what went wrong. */
    suspend fun finishSignIn(c: Context, uri: Uri): String? {
        // First of all: is this the answer to a sign-in started here? Any app can open a polso://whoop link, so nothing
        // in the link is used or shown before its "state" matches the one Polso made for this sign-in.
        val expected = p(c).getString("state", null)
        if (expected == null || expected != uri.getQueryParameter("state")) return c.getString(R.string.werr_state)
        p(c).edit { remove("state") }
        uri.getQueryParameter("error")?.let { return c.getString(R.string.werr_said, (uri.getQueryParameter("error_description") ?: it).take(200)) }
        val code = uri.getQueryParameter("code") ?: return c.getString(R.string.werr_no_code)
        return lock.withLock {
            try {
                withContext(NonCancellable) { saveTokens(c, post(c, TOKEN, mapOf(
                    "grant_type" to "authorization_code", "code" to code, "redirect_uri" to REDIRECT,
                    "client_id" to clientId(c), "client_secret" to (Vault.get(c, "whoop_secret") ?: ""),
                ))) }
                null
            } catch (e: Exception) { e.message ?: c.getString(R.string.werr_failed) }
        }
    }

    private fun saveTokens(c: Context, j: JSONObject) {
        Vault.put(c, "whoop_access", j.getString("access_token"))
        j.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { Vault.put(c, "whoop_refresh", it) }
        // Renew a minute early so a key never runs out halfway through a request.
        p(c).edit { putLong("expires", System.currentTimeMillis() + (j.optLong("expires_in", 3600) - 60) * 1000) }
    }

    /** A valid access key, swapping the refresh key for a new pair when the old one ran out. One swap at a time. */
    private suspend fun accessKey(c: Context): String = lock.withLock {
        val now = System.currentTimeMillis()
        Vault.get(c, "whoop_access")?.takeIf { now < p(c).getLong("expires", 0) }?.let { return@withLock it }
        val refresh = Vault.get(c, "whoop_refresh") ?: throw WhoopError(c.getString(R.string.werr_signed_out))
        try {
            // NonCancellable: once WHOOP has swapped the keys the old refresh key is dead, so the new pair must be saved
            // even if Polso leaves the screen halfway through. Otherwise you'd be signed out.
            withContext(NonCancellable) {
                saveTokens(c, post(c, TOKEN, mapOf(
                    "grant_type" to "refresh_token", "refresh_token" to refresh, "scope" to "offline",
                    "client_id" to clientId(c), "client_secret" to (Vault.get(c, "whoop_secret") ?: ""),
                )))
            }
        } catch (e: WhoopError) {
            // 400/401 here means WHOOP no longer accepts this sign-in (revoked, or the secret changed): sign in again.
            if (e.code == 400 || e.code == 401) signOut(c)
            throw e
        }
        Vault.get(c, "whoop_access")!!
    }

    /* ---------- reading ---------- */

    /** GET a path on WHOOP's API. A 401 (WHOOP dropped the access key early) swaps the keys once and tries again. */
    suspend fun get(c: Context, path: String): JSONObject {
        suspend fun once(): JSONObject {
            val key = accessKey(c)
            return withContext(Dispatchers.IO) {
                val conn = (URL(API + path).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Authorization", "Bearer $key"); setRequestProperty("Accept", "application/json")
                    connectTimeout = 20_000; readTimeout = 30_000; useCaches = false
                }
                read(c, conn)
            }
        }
        return try { once() } catch (e: WhoopError) {
            if (e.code != 401) throw e
            // Mark the access key as run out, so the next call swaps the refresh key for a new pair.
            p(c).edit { putLong("expires", 0) }
            once()
        }
    }

    /** One line about the newest saved record of a kind, in words. */
    data class Check(val title: String, val ok: Boolean, val text: String)

    /** The newest night, recovery, day and workout saved on this phone, in words. Reads nothing from WHOOP. */
    fun latest(c: Context): List<Check> {
        val d = WhoopStore.load(c)
        fun one(title: String, list: List<JSONObject>, say: (JSONObject) -> String) =
            Check(title, true, list.maxByOrNull { it.optString("start", it.optString("created_at")) }?.let(say) ?: "Nothing yet.")
        return listOf(
            one("Last sleep", d.sleeps.filter { !it.optBoolean("nap") }) { r ->
                val s = r.optJSONObject("score")?.optJSONObject("stage_summary") ?: return@one "Not scored yet."
                val light = s.optLong("total_light_sleep_time_milli"); val deep = s.optLong("total_slow_wave_sleep_time_milli")
                val rem = s.optLong("total_rem_sleep_time_milli")
                "${day(r.optString("end"))}: asleep ${hm(light + deep + rem)}, deep ${hm(deep)}, REM ${hm(rem)}, light ${hm(light)}."
            },
            one("Last recovery", d.recoveries) { r ->
                val s = r.optJSONObject("score") ?: return@one "Not scored yet."
                "HRV ${"%.0f".format(Locale.ENGLISH, s.optDouble("hrv_rmssd_milli"))} ms, resting heart ${s.optInt("resting_heart_rate")}, recovery ${s.optInt("recovery_score")}%."
            },
            one("Latest day", d.cycles) { r ->
                val s = r.optJSONObject("score") ?: return@one "Not scored yet."
                "${day(r.optString("start"))}: strain ${"%.1f".format(Locale.ENGLISH, s.optDouble("strain"))}."
            },
            one("Last workout", d.workouts) { r ->
                val name = r.optString("sport_name").ifEmpty { "Workout" }.replaceFirstChar { it.uppercase() }
                val s = r.optJSONObject("score") ?: return@one "$name, not scored yet."
                val z = s.optJSONObject("zone_durations")
                val hard = z?.let { it.optLong("zone_four_milli") + it.optLong("zone_five_milli") } ?: 0
                "$name, ${day(r.optString("start"))}: strain ${"%.1f".format(Locale.ENGLISH, s.optDouble("strain"))}, ${hm(hard)} in the hard zones."
            },
        )
    }

    /** "3 Dec" from a WHOOP time, in this phone's time zone. */
    private fun day(iso: String) = runCatching {
        java.time.Instant.parse(iso).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
    }.getOrDefault(iso.take(10))

    private fun hm(ms: Long): String { val m = ms / 60_000; return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m" }

    /* ---------- plain HTTP ---------- */

    class WhoopError(message: String, val code: Int = 0) : Exception(message)

    private suspend fun post(c: Context, url: String, form: Map<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val body = form.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 20_000; readTimeout = 30_000; useCaches = false
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try { conn.outputStream.use { it.write(body.toByteArray()) } } catch (e: Exception) { conn.disconnect(); throw e }
        read(c, conn)
    }

    private fun read(c: Context, conn: HttpURLConnection): JSONObject {
        val (code, text) = conn.answer()
        if (code !in 200..299) {
            val why = runCatching { JSONObject(text).let { it.optString("error_description").ifEmpty { it.optString("message").ifEmpty { it.optString("error") } } } }.getOrNull()?.take(200)
            throw WhoopError(when (code) {
                401 -> c.getString(R.string.werr_401) + (why?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: "")
                429 -> c.getString(R.string.werr_429)
                else -> c.getString(R.string.werr_code, code) + (why?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: "")
            }, code)
        }
        return if (text.isBlank()) JSONObject() else try { JSONObject(text) } catch (e: org.json.JSONException) { throw WhoopError(c.getString(R.string.werr_unreadable)) }
    }
}
