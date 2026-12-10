package com.polso.core

import org.json.JSONObject
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryTest {
    @Test fun `gaps are the long stretches between measured days, longest first`() {
        val d = LocalDate.of(2025, 1, 1)
        val dates = listOf(d, d.plusDays(1), d.plusDays(40), d.plusDays(41), d.plusDays(50), d.plusDays(200))
        assertEquals(listOf(d.plusDays(51) to d.plusDays(199), d.plusDays(2) to d.plusDays(39)), History.gaps(dates))
        assertEquals(emptyList(), History.gaps(listOf(d, d.plusDays(10))))
    }

    /** Since January 2025: Garmin runs all along, WHOOP nights only at the start and in the last months. */
    private fun withGap(): Raw {
        val today = Fixtures.today
        val sleeps = mutableListOf<JSONObject>(); val recs = mutableListOf<JSONObject>(); val runs = mutableListOf<JSONObject>()
        val gapFrom = LocalDate.of(2025, 3, 1); val gapTo = today.minusDays(120)
        var d = History.START; var id = 1L
        while (!d.isAfter(today)) {
            val n = d.toEpochDay().toInt()
            if (d.isBefore(gapFrom) || d.isAfter(gapTo)) { sleeps += Fixtures.sleep("s$n", d); recs += Fixtures.recovery("s$n") }
            if (d.dayOfWeek.value in listOf(2, 4, 7)) runs += Fixtures.run(++id, d.atTime(18, 0), type = if (d.dayOfWeek.value == 4) "elliptical" else "running")
            d = d.plusDays(1)
        }
        return Raw(whoopSleeps = sleeps, whoopRecoveries = recs, garminActivities = runs)
    }

    @Test fun `a long WHOOP gap is named in coverage, runs stay, and the summary keeps its size`() {
        val db = Fixtures.db(withGap())
        val note = db.query("SELECT note FROM coverage WHERE what LIKE 'nights%'").rows[0][0] as String
        assertTrue(note.startsWith("WHOOP not worn (no nights) from 2025-03-01 to "), note)
        assertNull(db.query("SELECT sleep_min FROM day WHERE date = '2025-06-01'").rows.firstOrNull()?.get(0))
        assertEquals("2025-01-02", db.query("SELECT min(date) FROM workout").rows[0][0]) // first Thursday-or-Tuesday activity
        val s = Summary.build(db, Fixtures.today)
        assertTrue("WHOOP not worn" in s)
        val weeks = s.substringAfter("LAST 12 WEEKS").substringBefore("RUNS OF THE LAST").lines().count { it.matches(Regex("^\\d{4}-\\d{2}-\\d{2} \\|.*")) }
        val runLines = s.substringAfter("RUNS OF THE LAST").lines().count { it.matches(Regex("^\\d+ \\|.*")) }
        assertEquals(12, weeks); assertTrue(runLines in 1..30, "$runLines runs")
        // Two years of history must not make the always-sent text grow.
        assertTrue(s.length < 7_500, "summary is ${s.length} characters")
    }
}
