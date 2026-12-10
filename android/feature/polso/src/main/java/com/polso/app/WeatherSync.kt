package com.polso.app

import com.polso.ui.*

import androidx.core.content.edit
import android.content.Context
import com.polso.core.Weather
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** On or off, and the home city: the place nights and planned runs are assumed to happen in. */
object WeatherSettings {
    private const val PREFS = "polso_weather"
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Home(val name: String, val lat: Double, val lon: Double)

    fun on(c: Context) = p(c).getBoolean("on", true)
    fun setOn(c: Context, on: Boolean) = p(c).edit { putBoolean("on", on) }

    fun home(c: Context): Home? = p(c).getString("home_name", null)?.let { Home(it, p(c).getFloat("home_lat", 0f).toDouble(), p(c).getFloat("home_lon", 0f).toDouble()) }

    /** Saved rounded to about 10 km, like everything else that leaves the phone. A new city means new nights and a new forecast. */
    fun setHome(c: Context, name: String, lat: Double, lon: Double) {
        p(c).edit { putString("home_name", name).putFloat("home_lat", Weather.round(lat).toFloat()).putFloat("home_lon", Weather.round(lon).toFloat()) }
        WeatherStore.update(c) { it.put("nights", JSONObject()).remove("forecast") }
    }

    fun forget(c: Context) { p(c).edit { clear() }; WeatherStore.clear(c) }
}

/**
 * The weather on this phone, in one encrypted file:
 * {"runs": {garmin id: {...}}, "tried": {garmin id: millis}, "nights": {date: {...}}, "forecast": {"at": millis, "hours": [...]}}.
 */
object WeatherStore {
    private const val FILE = "weather.bin"
    @Volatile private var cache: JSONObject? = null
    /** Goes up on every save, so the coach's tables are rebuilt. */
    @Volatile var version = 0; private set

    private fun file(c: Context) = File(c.filesDir, FILE)

    @Synchronized
    fun load(c: Context): JSONObject {
        cache?.let { return it }
        val f = file(c)
        val o = (if (f.exists()) runCatching { Vault.open(f.readBytes())?.let { JSONObject(it) } }.getOrNull() else null) ?: JSONObject()
        cache = o
        return o
    }

    @Synchronized
    fun update(c: Context, change: (JSONObject) -> Unit) {
        val o = JSONObject(load(c).toString())
        change(o)
        val f = file(c)
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.writeBytes(Vault.seal(o.toString()))
        tmp.renameTo(f)
        cache = o; version++
    }

    fun clear(c: Context) { file(c).delete(); cache = null; version++ }

    private fun JSONObject.map(key: String): Map<String, JSONObject> = optJSONObject(key)?.let { m -> m.keys().asSequence().mapNotNull { k -> m.optJSONObject(k)?.let { k to it } }.toMap() } ?: emptyMap()

    fun runs(c: Context): Map<String, JSONObject> = load(c).map("runs")
    fun nights(c: Context): Map<String, JSONObject> = load(c).map("nights")
    fun forecast(c: Context): List<JSONObject> = load(c).optJSONObject("forecast")?.optJSONArray("hours")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
    fun forecastAt(c: Context): Long = load(c).optJSONObject("forecast")?.optLong("at", 0) ?: 0

    /** The forecast hour nearest to a time on a day, or null when the forecast doesn't reach it. */
    fun hourAt(c: Context, date: LocalDate, time: String): JSONObject? {
        val hour = time.take(2).toIntOrNull() ?: return null
        val min = time.drop(3).take(2).toIntOrNull() ?: 0
        // 23:30 rounds to midnight of the next day.
        val t = date.atTime(hour.coerceIn(0, 23), 0).plusHours(if (min >= 30) 1 else 0)
        val key = "%s %02d:00".format(t.toLocalDate(), t.hour)
        return forecast(c).firstOrNull { it.optString("time_local") == key }
    }
}

/**
 * Brings the weather to the phone from Open-Meteo: for each Garmin run with a place, once; for the home city's nights;
 * and the home city's forecast, at most every 3 hours. Never throws: what fails is tried again later.
 */
object WeatherSync {
    private val lock = Mutex()
    private val FORECAST_AGAIN = Duration.ofHours(3)
    private const val RETRY_MS = 24 * 3600_000L

    /** What went wrong last time, or null. */
    @Volatile var lastError: String? = null; private set

    /** Returns true when something new was saved. */
    suspend fun maybe(c: Context, force: Boolean = false): Boolean = lock.withLock {
        if (!WeatherSettings.on(c)) return@withLock false
        val before = WeatherStore.version
        try {
            runs(c)
            WeatherSettings.home(c)?.let { home -> nights(c, home); forecast(c, home, force) }
            lastError = null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e.message ?: "Couldn't reach the weather service."
        }
        WeatherStore.version != before
    }

    private suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000; readTimeout = 30_000; useCaches = false; setRequestProperty("Accept", "application/json")
        }
        val (code, body) = conn.answer()
        if (code !in 200..299) throw IOException("The weather service answered $code.")
        body
    }

    /** Runs with a place and no weather yet, grouped by place: one request per place for the old ones, one for the last week. */
    private suspend fun runs(c: Context) {
        val have = WeatherStore.runs(c).keys
        val tried = WeatherStore.load(c).optJSONObject("tried") ?: JSONObject()
        val now = System.currentTimeMillis()
        val todo = GarminStore.load(c).filter { a ->
            val id = a.optString("activityId")
            id.isNotEmpty() && id !in have && a.has(GarminStore.LAT) && now - tried.optLong(id, 0) > RETRY_MS
        }
        if (todo.isEmpty()) return
        val archiveEdge = Instant.now().minus(Duration.ofDays(Weather.ARCHIVE_DELAY_DAYS))
        todo.groupBy { it.optDouble(GarminStore.LAT) to it.optDouble(GarminStore.LON) }.entries.take(25).forEach { (place, list) ->
            val (lat, lon) = place
            val starts = list.mapNotNull { a -> GarminStore.start(a)?.let { a.optString("activityId") to it } }
            val (old, recent) = starts.partition { it.second.isBefore(archiveEdge) }
            val hours = HashMap<String, JSONObject>()
            if (old.isNotEmpty()) {
                val from = old.minOf { it.second }.atOffset(ZoneOffset.UTC).toLocalDate(); val to = old.maxOf { it.second }.atOffset(ZoneOffset.UTC).toLocalDate()
                hours += Weather.hours(fetch(Weather.archiveUrl(lat, lon, from, to)))
            }
            if (recent.isNotEmpty()) hours += Weather.hours(fetch(Weather.recentUrl(lat, lon)))
            WeatherStore.update(c) { o ->
                val runs = o.optJSONObject("runs") ?: JSONObject().also { o.put("runs", it) }
                val t = o.optJSONObject("tried") ?: JSONObject().also { o.put("tried", it) }
                starts.forEach { (id, start) -> hours[Weather.runHour(start)]?.let { runs.put(id, it) } ?: t.put(id, now) }
            }
        }
    }

    /** Night lows at the home city for the dates that have none yet (yesterday and today are asked again until they're final). */
    private suspend fun nights(c: Context, home: WeatherSettings.Home) {
        val today = LocalDate.now()
        val have = WeatherStore.nights(c).keys
        val from = com.polso.core.History.START
        val archiveTo = today.minusDays(Weather.ARCHIVE_DELAY_DAYS)
        val missingOld = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(archiveTo) }.filter { it.toString() !in have }.toList()
        val got = HashMap<String, JSONObject>()
        if (missingOld.isNotEmpty()) got += Weather.nights(fetch(Weather.nightsArchiveUrl(home.lat, home.lon, missingOld.first(), missingOld.last())))
        // The last week comes from the forecast service; ask once a day at most.
        val recentAt = WeatherStore.load(c).optLong("nights_recent_at", 0)
        val askRecent = System.currentTimeMillis() - recentAt > 6 * 3600_000L
        if (askRecent) got += Weather.nights(fetch(Weather.nightsRecentUrl(home.lat, home.lon))).filterKeys { !LocalDate.parse(it).isAfter(today) }
        if (got.isEmpty() && !askRecent) return
        WeatherStore.update(c) { o ->
            val n = o.optJSONObject("nights") ?: JSONObject().also { o.put("nights", it) }
            got.forEach { (d, v) -> n.put(d, v) }
            if (askRecent) o.put("nights_recent_at", System.currentTimeMillis())
        }
    }

    private suspend fun forecast(c: Context, home: WeatherSettings.Home, force: Boolean) {
        if (!force && System.currentTimeMillis() - WeatherStore.forecastAt(c) < FORECAST_AGAIN.toMillis()) return
        val hours = Weather.forecast(fetch(Weather.forecastUrl(home.lat, home.lon)))
        if (hours.isEmpty()) return
        WeatherStore.update(c) { it.put("forecast", JSONObject().put("at", System.currentTimeMillis()).put("hours", JSONArray(hours))) }
    }

    /** Cities matching a name, for the Home city search. */
    suspend fun search(name: String): List<Weather.Place> = if (name.isBlank()) emptyList() else Weather.places(fetch(Weather.searchUrl(name)))

    /** The person's usual start time, from their Garmin runs. */
    fun usualTime(c: Context): String? {
        val zone = ZoneId.systemDefault()
        val starts = GarminStore.runs(GarminStore.load(c)).mapNotNull { a ->
            runCatching { LocalDateTime.parse(a.optString("startTimeLocal").replace(' ', 'T')) }.getOrNull() ?: GarminStore.start(a)?.atZone(zone)?.toLocalDateTime()
        }
        return Weather.usualTime(starts)
    }
}
