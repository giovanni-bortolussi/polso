package com.polso.core

import org.json.JSONObject
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrendTest {
    private val today = Fixtures.today

    @Test fun `every trend's query runs on nine months and the main ones have points`() {
        val db = Fixtures.db()
        TrendCatalog.all.forEach { d ->
            val pts = TrendCatalog.points(db, d, today.minusDays(89), today)
            pts.forEach { assertTrue(!it.value.isNaN(), d.id) }
            d.format(pts.firstOrNull()?.value ?: 1.0)
        }
        listOf("SLEEP_STAGES", "SLEEP", "DEEP", "REM", "HRV", "RECOVERY", "SPO2", "SKIN_TEMP", "STRAIN", "BEDTIME", "DISTANCE", "RUNS", "EASY_PACE",
            "VO2MAX", "EFFICIENCY", "CADENCE", "TRAINING_MIN", "HARD_MIN", "EASY_SHARE", "LOAD", "LOAD_RATIO", "SPORT_STRENGTH", "RECOVERY_RUN_DAYS", "SLEEP_AFTER_HARD").forEach { id ->
            val d = assertNotNull(TrendCatalog.byId(id), id)
            assertTrue(TrendCatalog.points(db, d, today.minusDays(89), today).size >= 5, id)
            assertTrue(TrendCatalog.hasData(db, d), id)
        }
        // Nothing in the sample data for these.
        listOf("SPORT_SWIM", "WEIGHT", "POWER").forEach { assertTrue(!TrendCatalog.hasData(db, TrendCatalog.byId(it)!!), it) }
    }

    @Test fun `sleep stages come as four parts that add up to the night`() {
        val db = Fixtures.db()
        val p = TrendCatalog.points(db, TrendCatalog.byId("SLEEP_STAGES")!!, today, today).single()
        val parts = assertNotNull(p.parts)
        assertEquals(4, parts.size)
        assertEquals(p.value, parts[0] + parts[1] + parts[2])
        assertEquals(30.0, parts[3])
    }

    @Test fun `weekly trends give one point per 7 days ending today`() {
        val db = Fixtures.db()
        val km = TrendCatalog.points(db, TrendCatalog.byId("DISTANCE")!!, today.minusDays(27), today)
        assertEquals(4, km.size); assertEquals(today, km.last().date)
        km.forEach { assertEquals(34.0, it.value, 0.01) } // 8 + 8 + 18 every week
        val runs = TrendCatalog.points(db, TrendCatalog.byId("RUNS")!!, today.minusDays(27), today)
        runs.forEach { assertEquals(3.0, it.value) }
        val ratio = TrendCatalog.points(db, TrendCatalog.byId("LOAD_RATIO")!!, today.minusDays(27), today)
        ratio.forEach { assertEquals(1.0, it.value, 0.05) } // the same every week
    }

    @Test fun `clock and pace are written the way people read them`() {
        val bed = TrendCatalog.byId("BEDTIME")!!
        assertEquals("23:30", bed.format(690.0)); assertEquals("00:30", bed.format(750.0))
        assertEquals("5:30", TrendCatalog.byId("EASY_PACE")!!.format(330.0))
        assertEquals("7:05", TrendCatalog.byId("SLEEP")!!.format(425.0))
        val db = Fixtures.db()
        val p = TrendCatalog.points(db, bed, today, today).single()
        assertEquals("23:30", bed.format(p.value))
    }

    @Test fun `new WHOOP and Garmin fields reach the tables`() {
        val day = LocalDate.of(2026, 11, 10)
        val sleep = Fixtures.sleep("a", day).also { it.getJSONObject("score").getJSONObject("stage_summary").put("sleep_cycle_count", 5) }
        val run = Fixtures.run(7, day.atTime(18, 15)).put("avgVerticalRatio", 8.14).put("normPower", 281.6).put("powerTimeInZone_3", 600.0)
            .put("activityTrainingLoad", 141.27).put("differenceBodyBattery", -14.0).put("steps", 9_800).put("fastestSplit_1000", 301.4)
            .put("fastestSplit_1609", 495.0).put("fastestSplit_5000", 1590.2)
        val body = JSONObject().put("date", "2026-11-10").put("weight_kilogram", 71.62).put("height_meter", 1.8).put("max_heart_rate", 191)
        val db = Fixtures.db(Raw(whoopSleeps = listOf(sleep), garminActivities = listOf(run), garminDetails = mapOf("7" to Fixtures.detail()), whoopBody = listOf(body)))
        assertEquals(listOf<Any?>(5L, 20L, 10L), db.query("SELECT sleep_cycles, sleep_debt_min, sleep_need_strain_min FROM day").rows[0])
        assertEquals(listOf<Any?>(8.1, 282L, 10.0, 141.3, 14L, 9800L, 301L, 495L, 1590L),
            db.query("SELECT vertical_ratio_pct, power_norm_w, power_zone3_min, training_load, body_battery_used, steps, best_1k_sec, best_mile_sec, best_5k_sec FROM workout").rows[0])
        assertEquals(listOf<Any?>("2026-11-10", 71.6, 1.8, 191L), db.query("SELECT * FROM body").rows[0])
        // The sample run's heart rate creeps up at an even speed: a small positive drift.
        val drift = db.query("SELECT hr_drift_pct FROM workout").rows[0][0] as Double
        assertTrue(drift > 0 && drift < 5, "drift $drift")
    }

    @Test fun `no drift for short runs or runs without samples`() {
        assertNull(Loader.drift(emptyList()))
        val short = (0..1200 step 5).map { mapOf<String, Any?>("t_sec" to it, "hr_bpm" to 150, "speed_kmh" to 11.0) }
        assertNull(Loader.drift(short))
        val steady = (0..3600 step 5).map { mapOf<String, Any?>("t_sec" to it, "hr_bpm" to 150, "speed_kmh" to 11.0) }
        assertEquals(0.0, Loader.drift(steady))
    }
}
