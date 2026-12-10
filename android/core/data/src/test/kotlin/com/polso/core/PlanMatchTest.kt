package com.polso.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlanMatchTest {
    @Test fun `sports are read from titles and workout names`() {
        assertEquals("run", PlanMatch.sportOf("Easy run · 5 km"))
        assertEquals("run", PlanMatch.sportOf("Running"))
        assertEquals("run", PlanMatch.sportOf("Intervals · 6 × 800 m"))
        assertEquals("ride", PlanMatch.sportOf("Road Cycling"))
        assertNull(PlanMatch.sportOf("Group session"))
        assertNull(PlanMatch.sportOf("Activity"))
    }

    @Test fun `a planned run is done by the run of that day`() {
        assertEquals(mapOf(0 to 0), PlanMatch.pair(listOf("run"), listOf("run")))
    }

    @Test fun `a run is never done by a ride`() {
        assertEquals(emptyMap(), PlanMatch.pair(listOf("run"), listOf("ride")))
    }

    @Test fun `one workout does one plan, in time order`() {
        assertEquals(mapOf(0 to 0), PlanMatch.pair(listOf("run", "run"), listOf("run")))
        assertEquals(mapOf(0 to 0, 1 to 1), PlanMatch.pair(listOf("run", "run"), listOf("run", "run")))
    }

    @Test fun `unknown sports match anything left, after the same-sport pairs`() {
        // The plan that doesn't say its sport takes the workout the run plan didn't need.
        assertEquals(mapOf(0 to 1, 1 to 0), PlanMatch.pair(listOf(null, "run"), listOf("run", "strength")))
        assertEquals(mapOf(0 to 0), PlanMatch.pair(listOf("run"), listOf(null)))
    }

    @Test fun `nothing done, nothing paired`() {
        assertEquals(emptyMap(), PlanMatch.pair(listOf("run"), emptyList()))
    }
}
