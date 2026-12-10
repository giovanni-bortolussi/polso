package com.polso.app

import com.polso.ui.*

import android.content.Context
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.math.sqrt

/* ---------------- what Polso keeps for each day ---------------- */

data class Workout(
    val start: Instant, val end: Instant, val name: String, val km: Double?,
    /** Which watch recorded it: "Garmin" or "WHOOP". */
    val app: String,
    /** From WHOOP, when the strap saw this workout too: its strain (0-21), average heart rate and minutes in zones 4-5. */
    val strain: Double? = null, val avgHr: Int? = null, val hardMin: Int? = null,
    /** From Garmin: max heart rate, steps per minute, aerobic training effect (0-5) and its label ("Tempo"),
     *  the VO2max Garmin estimated, metres climbed, and the time actually moving (pauses left out). */
    val maxHr: Int? = null, val cadence: Int? = null, val effect: Double? = null, val effectLabel: String? = null,
    val vo2max: Double? = null, val climbM: Int? = null, val movingSec: Long? = null,
    /** Garmin's id for it, and the weather where and when it started (from Open-Meteo, when Garmin had a position). */
    val garminId: String? = null, val wx: RunWx? = null,
) {
    val minutes: Long get() = Duration.between(start, end).toMinutes()
    /** Seconds per km, when there is a distance. Uses the moving time when Garmin gave it, so stops don't slow the pace. */
    val paceSec: Int? get() = km?.takeIf { it > 0.2 }?.let { ((movingSec ?: Duration.between(start, end).seconds) / it).roundToInt() }
    /** Metres run per heartbeat: goes up as you get fitter (same pace at a lower heart rate). */
    val metresPerBeat: Double? get() {
        val k = km?.takeIf { it >= 1.0 } ?: return null; val hr = avgHr ?: return null
        val secs = (movingSec ?: Duration.between(start, end).seconds).takeIf { it > 0 } ?: return null
        return k * 1000 / (secs / 60.0) / hr
    }
}

/** The weather at the start of a workout: "13° · windy 28 km/h" on its pill, the numbers when it opens. */
data class RunWx(val tempC: Double, val feelsC: Double?, val humidity: Int?, val windKmh: Int?, val sky: String?, val badge: String) {
    companion object {
        fun of(o: org.json.JSONObject?): RunWx? {
            o ?: return null
            val t = o.optDouble("temp_c").takeIf { !it.isNaN() } ?: return null
            fun n(k: String) = o.optDouble(k).takeIf { !it.isNaN() }
            return RunWx(t, n("feels_like_c"), n("humidity_pct")?.roundToInt(), n("wind_kmh")?.roundToInt(),
                com.polso.core.Weather.sky(n("code")?.roundToInt()), com.polso.core.Weather.badge(o) ?: "${t.roundToInt()}°")
        }
    }
}

/** One calendar day. A night's sleep belongs to the day you woke up. Nights come from WHOOP, workouts from Garmin and WHOOP. */
data class Day(
    val date: LocalDate,
    val sleepMin: Int? = null,
    val restingHr: Double? = null,
    val breathing: Double? = null,
    val oxygen: Double? = null,
    val workouts: List<Workout> = emptyList(),
    /** Deep and REM sleep in minutes, HRV in ms, recovery 0-100, day strain 0-21. */
    val deepMin: Int? = null,
    val remMin: Int? = null,
    val hrv: Double? = null,
    val recovery: Int? = null,
    val strain: Double? = null,
)

const val SOURCE_WHOOP = "WHOOP"
const val SOURCE_GARMIN = "Garmin"

/** The night's numbers Polso shows. Each knows how to read itself from a Day. */
enum class Metric(val title: String, val unit: String, val lowerIsBetter: Boolean, val source: String, val means: String) {
    SLEEP("Sleep", "", false, "WHOOP",
        "Time asleep, not time in bed. A night belongs to the day you wake up."),
    RESTING_HR("Resting HR", "bpm", true, "WHOOP",
        "Your lowest steady heart rate during sleep. A few beats above your normal can mean hard training, stress, alcohol or a cold coming."),
    BREATHING("Breathing", "/min", true, "WHOOP",
        "Breaths per minute while asleep. Very stable for most people, so a jump of one or more is worth noticing."),
    OXYGEN("Blood oxygen", "%", false, "WHOOP",
        "Oxygen in your blood while you sleep. Most healthy people sit between 95% and 99%."),
    DEEP_SLEEP("Deep sleep", "", false, "WHOOP",
        "The deepest sleep, when the body repairs itself. It comes mostly early in the night and drops after late nights, alcohol or hard days."),
    REM_SLEEP("REM sleep", "", false, "WHOOP",
        "Dream sleep, which helps the mind recover. It comes mostly late in the night, so a short night cuts it first."),
    HRV("HRV", "ms", false, "WHOOP",
        "Heart rate variability: the small changes between heartbeats while you sleep. Higher than your normal means a rested body; lower means stress, hard training or illness."),
    RECOVERY("Recovery", "%", false, "WHOOP",
        "WHOOP's own estimate of how ready your body is, from HRV, resting heart rate, sleep and breathing.");

    fun of(d: Day): Double? = when (this) {
        SLEEP -> d.sleepMin?.toDouble(); RESTING_HR -> d.restingHr; BREATHING -> d.breathing; OXYGEN -> d.oxygen
        DEEP_SLEEP -> d.deepMin?.toDouble(); REM_SLEEP -> d.remMin?.toDouble(); HRV -> d.hrv; RECOVERY -> d.recovery?.toDouble()
    }

    fun format(v: Double): String = when (this) {
        SLEEP, DEEP_SLEEP, REM_SLEEP -> { val m = v.roundToInt(); "${m / 60}h ${"%02d".format(m % 60)}m" }
        HRV -> "${v.roundToInt()} ms"
        RECOVERY -> "${v.roundToInt()}%"
        RESTING_HR -> "${v.roundToInt()} bpm"
        BREATHING -> "%.1f /min".format(v)
        OXYGEN -> "%.1f%%".format(v)
    }
}

/** Your normal for one metric: the middle of your recent days (average ± one spread). */
data class Normal(val low: Double, val high: Double, val days: Int)

enum class Status { GOOD, WATCH, UNKNOWN }

fun Metric.status(v: Double?, n: Normal?): Status {
    if (v == null || n == null) return Status.UNKNOWN
    if (v in n.low..n.high) return Status.GOOD
    val better = if (lowerIsBetter) v < n.low else v > n.high
    return if (better) Status.GOOD else Status.WATCH
}

/* ---------------- the days, from what WHOOP and Garmin sent ---------------- */

object HealthData {
    /** Every day Polso has, oldest first, built from the WHOOP and Garmin records saved on this phone. */
    fun load(c: Context): List<Day> {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val g = GarminStore.load(c); val t1 = android.os.SystemClock.elapsedRealtime()
        val w = WhoopStore.load(c); val t2 = android.os.SystemClock.elapsedRealtime()
        val days = WhoopMerge.apply(GarminMerge.apply(emptyList(), g), w)
        android.util.Log.i("PolsoTime", "records: garmin ${t1 - t0} ms, whoop ${t2 - t1} ms, days ${android.os.SystemClock.elapsedRealtime() - t2} ms")
        val wx = WeatherStore.runs(c)
        if (wx.isEmpty()) return days
        return days.map { d -> if (d.workouts.none { it.garminId in wx }) d else d.copy(workouts = d.workouts.map { w -> w.garminId?.let { wx[it] }?.let { w.copy(wx = RunWx.of(it)) } ?: w }) }
    }

    /** Your normal: average ± one spread over earlier days (not today). Needs at least 3 days. */
    fun normal(days: List<Day>, m: Metric, today: LocalDate): Normal? {
        val vals = days.filter { it.date != today }.takeLast(30).mapNotNull { m.of(it) }
        if (vals.size < 3) return null
        val mean = vals.average()
        val sd = sqrt(vals.sumOf { (it - mean) * (it - mean) } / vals.size).coerceAtLeast(minSpread(m))
        return Normal(mean - sd, mean + sd, vals.size)
    }

    private fun minSpread(m: Metric) = when (m) { Metric.SLEEP -> 20.0; Metric.RESTING_HR -> 1.5; Metric.BREATHING -> 0.3; Metric.OXYGEN -> 0.5
        Metric.DEEP_SLEEP, Metric.REM_SLEEP -> 10.0; Metric.HRV -> 3.0; Metric.RECOVERY -> 8.0 }
}
