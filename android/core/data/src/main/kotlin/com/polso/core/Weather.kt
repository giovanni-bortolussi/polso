package com.polso.core

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The weather Polso keeps, from Open-Meteo (free, no account, no key).
 *
 * Only a place rounded to about 10 km ever leaves the phone, with a date. The answers are turned into small records here:
 *  - one per run, at the hour it started: temp_c, feels_like_c, humidity_pct, wind_kmh, rain_mm, code;
 *  - one per night at the home city: night_low_c, day_high_c;
 *  - the forecast for the home city, one per hour: time_local 'YYYY-MM-DD HH:MM', temp_c, feels_like_c, humidity_pct, wind_kmh, rain_pct, code.
 */
object Weather {
    private val en = Locale.ENGLISH
    private val hourKey = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00", en)
    private const val HOURLY_PAST = "temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,precipitation,weather_code"
    private const val HOURLY_AHEAD = "temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,precipitation_probability,weather_code"

    /** Open-Meteo's archive has the weather of days older than about 5 days; newer ones come from the forecast service. */
    const val ARCHIVE_DELAY_DAYS = 6L

    /** About 10 km: a place rounded to one decimal of a degree. */
    fun round(v: Double): Double = (v * 10).roundToInt() / 10.0

    /* ---------------- the addresses Polso asks ---------------- */

    private fun at(lat: Double, lon: Double) = "latitude=${"%.1f".format(en, lat)}&longitude=${"%.1f".format(en, lon)}"

    /** Hourly weather in a span of past days, in UTC (runs are matched by their UTC start hour). */
    fun archiveUrl(lat: Double, lon: Double, from: LocalDate, to: LocalDate) =
        "https://archive-api.open-meteo.com/v1/archive?${at(lat, lon)}&start_date=$from&end_date=$to&hourly=$HOURLY_PAST&timezone=GMT"

    /** Hourly weather of the last week, in UTC, for runs too new for the archive. */
    fun recentUrl(lat: Double, lon: Double) =
        "https://api.open-meteo.com/v1/forecast?${at(lat, lon)}&past_days=7&forecast_days=1&hourly=$HOURLY_PAST&timezone=GMT"

    /** Night lows and day highs at the home city, in its own time. */
    fun nightsArchiveUrl(lat: Double, lon: Double, from: LocalDate, to: LocalDate) =
        "https://archive-api.open-meteo.com/v1/archive?${at(lat, lon)}&start_date=$from&end_date=$to&daily=temperature_2m_min,temperature_2m_max&timezone=auto"
    fun nightsRecentUrl(lat: Double, lon: Double) =
        "https://api.open-meteo.com/v1/forecast?${at(lat, lon)}&past_days=7&forecast_days=1&daily=temperature_2m_min,temperature_2m_max&timezone=auto"

    /** The next 16 days hour by hour at the home city, in its own time. */
    fun forecastUrl(lat: Double, lon: Double) =
        "https://api.open-meteo.com/v1/forecast?${at(lat, lon)}&forecast_days=16&hourly=$HOURLY_AHEAD&timezone=auto"

    /** Looks a city up by name, for Settings › Weather. */
    fun searchUrl(name: String) =
        "https://geocoding-api.open-meteo.com/v1/search?name=${java.net.URLEncoder.encode(name.trim(), "UTF-8")}&count=6&language=en&format=json"

    /* ---------------- reading the answers ---------------- */

    data class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

    /** The cities a search found: "Trieste", "Friuli Venezia Giulia, Italy". */
    fun places(text: String): List<Place> {
        val a = JSONObject(text).optJSONArray("results") ?: return emptyList()
        return a.objects().mapNotNull { o ->
            val lat = o.num("latitude") ?: return@mapNotNull null; val lon = o.num("longitude") ?: return@mapNotNull null
            Place(o.optString("name"), listOf("admin1", "country").mapNotNull { k -> o.optString(k).takeIf { it.isNotBlank() } }.joinToString(", "), lat, lon)
        }
    }

    /** An hourly answer as one record per hour, by Open-Meteo's own time text ("2026-11-02T07:00"). */
    fun hours(text: String): Map<String, JSONObject> {
        val h = JSONObject(text).optJSONObject("hourly") ?: return emptyMap()
        val times = h.optJSONArray("time") ?: return emptyMap()
        fun col(k: String, i: Int) = h.optJSONArray(k)?.let { if (i < it.length() && !it.isNull(i)) it.optDouble(i).takeIf { v -> !v.isNaN() } else null }
        val out = LinkedHashMap<String, JSONObject>()
        for (i in 0 until times.length()) {
            val o = JSONObject()
            col("temperature_2m", i)?.let { o.put("temp_c", it.r1()) }
            col("apparent_temperature", i)?.let { o.put("feels_like_c", it.r1()) }
            col("relative_humidity_2m", i)?.let { o.put("humidity_pct", it.roundToInt()) }
            col("wind_speed_10m", i)?.let { o.put("wind_kmh", it.roundToInt()) }
            col("precipitation", i)?.let { o.put("rain_mm", it.r1()) }
            col("precipitation_probability", i)?.let { o.put("rain_pct", it.roundToInt()) }
            col("weather_code", i)?.let { o.put("code", it.roundToInt()) }
            if (o.has("temp_c")) out[times.getString(i)] = o
        }
        return out
    }

    /** A daily answer as night_low_c and day_high_c by date. */
    fun nights(text: String): Map<String, JSONObject> {
        val d = JSONObject(text).optJSONObject("daily") ?: return emptyMap()
        val times = d.optJSONArray("time") ?: return emptyMap()
        val lo = d.optJSONArray("temperature_2m_min"); val hi = d.optJSONArray("temperature_2m_max")
        val out = LinkedHashMap<String, JSONObject>()
        for (i in 0 until times.length()) {
            val l = lo?.takeIf { i < it.length() && !it.isNull(i) }?.optDouble(i)?.takeIf { !it.isNaN() } ?: continue
            val o = JSONObject().put("night_low_c", l.r1())
            hi?.takeIf { i < it.length() && !it.isNull(i) }?.optDouble(i)?.takeIf { !it.isNaN() }?.let { o.put("day_high_c", it.r1()) }
            out[times.getString(i)] = o
        }
        return out
    }

    /** The hour a run is matched to: its UTC start, rounded to the nearest hour, in Open-Meteo's spelling. */
    fun runHour(start: Instant): String = start.plus(30, ChronoUnit.MINUTES).atOffset(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS).format(hourKey)

    /** The forecast answer as the list Polso keeps: time_local 'YYYY-MM-DD HH:MM' plus the numbers. */
    fun forecast(text: String): List<JSONObject> = hours(text).map { (t, o) -> JSONObject(o.toString()).put("time_local", t.replace('T', ' ')) }

    /* ---------------- words ---------------- */

    /** The WMO weather code in one or two words. */
    fun sky(code: Int?): String? = when (code) {
        null -> null
        0 -> "clear"; 1 -> "mostly clear"; 2 -> "partly cloudy"; 3 -> "cloudy"
        45, 48 -> "fog"
        51, 53, 55, 56, 57 -> "drizzle"
        61, 63, 66 -> "rain"; 65, 67 -> "heavy rain"
        71, 73, 75, 77, 85, 86 -> "snow"
        80, 81 -> "showers"; 82 -> "heavy showers"
        95, 96, 99 -> "thunderstorm"
        else -> null
    }

    /** The short line on a run's pill: "4° · fog", "13° · windy 28 km/h", "26° · humid 80%". */
    fun badge(o: JSONObject): String? {
        val t = o.num("temp_c") ?: return null
        val wind = o.num("wind_kmh")?.roundToInt(); val hum = o.num("humidity_pct")?.roundToInt()
        val extra = when {
            wind != null && wind >= 25 -> "windy $wind km/h"
            hum != null && hum >= 70 && t >= 20 -> "humid $hum%"
            o.num("rain_pct")?.let { it >= 40 } == true -> "rain ${o.num("rain_pct")!!.roundToInt()}%"
            o.num("rain_mm")?.let { it >= 0.3 } == true -> "rain"
            else -> sky(o.num("code")?.roundToInt())
        }
        return listOfNotNull("${t.roundToInt()}°", extra).joinToString(" · ")
    }

    /** True when the weather at a planned run is worth a word from the coach: hot, likely rain, strong wind or freezing. */
    fun notable(o: JSONObject): Boolean {
        val feels = o.num("feels_like_c") ?: o.num("temp_c") ?: return false
        return feels >= 25 || feels <= -3 || (o.num("rain_pct") ?: 0.0) >= 60 || (o.num("wind_kmh") ?: 0.0) >= 30
    }

    /** The person's usual start time: the middle start time of their last 40 runs, to the half hour. Null with fewer than 3. */
    fun usualTime(runStarts: List<LocalDateTime>): String? {
        val mins = runStarts.sortedDescending().take(40).map { it.hour * 60 + it.minute }.sorted()
        if (mins.size < 3) return null
        val mid = mins[mins.size / 2]
        val half = ((mid + 15) / 30 * 30).coerceAtMost(23 * 60 + 30)
        return "%02d:%02d".format(en, half / 60, half % 60)
    }

    private fun Double.r1() = (this * 10).roundToInt() / 10.0
}
