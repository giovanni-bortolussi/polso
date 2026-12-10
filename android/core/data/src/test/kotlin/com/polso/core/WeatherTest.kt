package com.polso.core

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WeatherTest {
    private val hourly = """{"hourly":{"time":["2026-11-10T17:00","2026-11-10T18:00"],
        "temperature_2m":[12.34,11.0],"apparent_temperature":[10.0,9.0],"relative_humidity_2m":[80,82],
        "wind_speed_10m":[27.6,20.0],"precipitation":[0.0,0.4],"weather_code":[3,61]}}"""

    @Test fun `places are rounded to about 10 km`() {
        assertEquals(45.7, Weather.round(45.6543)); assertEquals(45.6, Weather.round(45.6234)); assertEquals(13.8, Weather.round(13.7766))
        assertTrue(Weather.archiveUrl(45.6543, 13.7766, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2)).contains("latitude=45.7&longitude=13.8"))
    }

    @Test fun `an hourly answer becomes one record per hour`() {
        val h = Weather.hours(hourly)
        assertEquals(2, h.size)
        val o = h.getValue("2026-11-10T17:00")
        assertEquals(12.3, o.getDouble("temp_c")); assertEquals(28, o.getInt("wind_kmh")); assertEquals(3, o.getInt("code"))
        assertEquals("12° · windy 28 km/h", Weather.badge(o))
        assertEquals("11° · rain", Weather.badge(h.getValue("2026-11-10T18:00")))
    }

    @Test fun `a run is matched to its nearest UTC hour`() {
        assertEquals("2026-11-10T17:00", Weather.runHour(Instant.parse("2026-11-10T17:14:00Z")))
        assertEquals("2026-11-10T18:00", Weather.runHour(Instant.parse("2026-11-10T17:31:00Z")))
    }

    @Test fun `nights and the usual time`() {
        val n = Weather.nights("""{"daily":{"time":["2026-11-10"],"temperature_2m_min":[4.26],"temperature_2m_max":[13.0]}}""")
        assertEquals(4.3, n.getValue("2026-11-10").getDouble("night_low_c"))
        val d = LocalDate.of(2026, 11, 1)
        assertEquals("07:30", Weather.usualTime(listOf(d.atTime(7, 20), d.atTime(7, 40), d.atTime(18, 0), d.atTime(6, 50), d.atTime(7, 35))))
        assertNull(Weather.usualTime(listOf(LocalDateTime.of(2026, 1, 1, 7, 0))))
    }

    @Test fun `hot, wet or windy forecasts are notable`() {
        assertTrue(Weather.notable(JSONObject().put("temp_c", 27).put("feels_like_c", 29)))
        assertTrue(Weather.notable(JSONObject().put("temp_c", 12).put("rain_pct", 70)))
        assertFalse(Weather.notable(JSONObject().put("temp_c", 14).put("rain_pct", 10).put("wind_kmh", 12)))
    }

    @Test fun `the weather lands in the tables`() {
        val day = LocalDate.of(2026, 11, 10)
        val raw = Raw(
            whoopSleeps = listOf(Fixtures.sleep("a", day)), whoopRecoveries = listOf(Fixtures.recovery("a")),
            garminActivities = listOf(Fixtures.run(7, day.atTime(18, 15))),
            runWeather = mapOf("7" to Weather.hours(hourly).getValue("2026-11-10T17:00")),
            nights = mapOf("2026-11-10" to JSONObject().put("night_low_c", 4.3).put("day_high_c", 13.0)),
            forecast = Weather.forecast(hourly),
        )
        val db = Fixtures.db(raw)
        assertEquals(listOf<Any?>(12.3, 10.0, 80L, 28L, "cloudy"), db.query("SELECT temp_c, feels_like_c, humidity_pct, wind_kmh, sky FROM workout").rows.first())
        assertEquals(listOf<Any?>(4.3, 13.0), db.query("SELECT night_low_c, day_high_c FROM day").rows.first())
        assertEquals(listOf<Any?>("2026-11-10 18:00", "2026-11-10", "rain"), db.query("SELECT time_local, date, sky FROM forecast ORDER BY time_local DESC").rows.first())
    }
}
