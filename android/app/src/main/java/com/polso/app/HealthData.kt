package com.polso.app

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.reflect.KClass

/* ---------------- what Polso keeps for each day ---------------- */

data class Workout(
    val start: Instant, val end: Instant, val name: String, val km: Double?, val app: String,
    /** From WHOOP's own API, when WHOOP saw this workout too: its strain (0-21), average heart rate and minutes in zones 4-5. */
    val strain: Double? = null, val avgHr: Int? = null, val hardMin: Int? = null,
    /** From Garmin's own API: max heart rate, steps per minute, aerobic training effect (0-5) and its label ("Tempo"),
     *  the VO2max Garmin estimated, metres climbed, and the time actually moving (pauses left out). */
    val maxHr: Int? = null, val cadence: Int? = null, val effect: Double? = null, val effectLabel: String? = null,
    val vo2max: Double? = null, val climbM: Int? = null, val movingSec: Long? = null,
    /** True when it came straight from Garmin's API (Settings › Garmin), not through Health Connect. */
    val viaApi: Boolean = false,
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

/** One calendar day. A night's sleep belongs to the day you woke up. */
data class Day(
    val date: LocalDate,
    val sleepMin: Int? = null,
    /** The app that wrote the night's sleep, e.g. "WHOOP". */
    val sleepApp: String? = null,
    val restingHr: Double? = null,
    val breathing: Double? = null,
    val oxygen: Double? = null,
    val workouts: List<Workout> = emptyList(),
    val weightKg: Double? = null,
    val weightApp: String? = null,
    /** From WHOOP's own API (Health Connect doesn't get these): deep and REM sleep in minutes, HRV in ms, recovery 0-100, day strain 0-21. */
    val deepMin: Int? = null,
    val remMin: Int? = null,
    val hrv: Double? = null,
    val recovery: Int? = null,
    val strain: Double? = null,
    /** The numbers on this day that came straight from WHOOP's API; everything else came through Health Connect. */
    val fromWhoop: Set<Metric> = emptySet(),
)

/** Where a day's number came from: "WHOOP" (WHOOP's own API) or "Health Connect" (whichever app wrote it there). */
fun Metric.sourceOf(d: Day): String? = when {
    of(d) == null -> null
    this in d.fromWhoop -> SOURCE_WHOOP
    else -> SOURCE_HC
}

const val SOURCE_WHOOP = "WHOOP"
const val SOURCE_HC = "Health Connect"
const val SOURCE_GARMIN = "Garmin"

/** The numbers Polso shows. Each knows how to read itself from a Day. */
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

/* ---------------- reading Health Connect ---------------- */

object HealthData {
    val READ_TYPES: List<KClass<out Record>> = listOf(
        SleepSessionRecord::class, RestingHeartRateRecord::class, RespiratoryRateRecord::class,
        OxygenSaturationRecord::class, ExerciseSessionRecord::class, DistanceRecord::class,
        WeightRecord::class,
    )
    val permissions: Set<String> = READ_TYPES.map { HealthPermission.getReadPermission(it) }.toSet()

    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val AWAKE = setOf(
        SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
    )

    private suspend fun <T : Record> read(client: HealthConnectClient, type: KClass<T>, from: Instant, to: Instant): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        try {
            do {
                val r = client.readRecords(ReadRecordsRequest(type, TimeRangeFilter.between(from, to), pageToken = token))
                out += r.records; token = r.pageToken
            } while (token != null)
        } catch (_: SecurityException) { /* not allowed: show nothing */ }
        return out
    }

    /** Reads the last [days] days and returns them oldest first. */
    suspend fun load(client: HealthConnectClient, days: Long = 100): List<Day> {
        val now = Instant.now()
        val from = now.minus(Duration.ofDays(days))

        val sleep = read(client, SleepSessionRecord::class, from, now)
        val rhr = read(client, RestingHeartRateRecord::class, from, now)
        val resp = read(client, RespiratoryRateRecord::class, from, now)
        val spo2 = read(client, OxygenSaturationRecord::class, from, now)
        val sessions = read(client, ExerciseSessionRecord::class, from, now)
        val weights = read(client, WeightRecord::class, from, now)

        fun dateOf(t: Instant) = t.atZone(zone).toLocalDate()

        val sleepByDay = sleep.groupBy { dateOf(it.endTime) }.mapValues { (_, list) ->
            list.sumOf { s ->
                if (s.stages.isEmpty()) Duration.between(s.startTime, s.endTime).toMinutes()
                else s.stages.filter { it.stage !in AWAKE }.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
            }.toInt()
        }
        val sleepAppByDay = sleep.groupBy { dateOf(it.endTime) }.mapValues { (_, l) -> appName(l.first().metadata.dataOrigin.packageName) }
        val rhrByDay = rhr.groupBy { dateOf(it.time) }.mapValues { (_, l) -> l.map { it.beatsPerMinute.toDouble() }.average() }
        val respByDay = resp.groupBy { dateOf(it.time) }.mapValues { (_, l) -> l.map { it.rate }.average() }
        val spo2ByDay = spo2.groupBy { dateOf(it.time) }.mapValues { (_, l) -> l.map { it.percentage.value }.average() }

        val weightByDay = weights.groupBy { dateOf(it.time) }.mapValues { (_, l) -> l.map { it.weight.inKilograms }.average() }
        val weightAppByDay = weights.groupBy { dateOf(it.time) }.mapValues { (_, l) -> appName(l.last().metadata.dataOrigin.packageName) }
        val workouts = sessions.map { s ->
            val km = try {
                client.aggregate(AggregateRequest(setOf(DistanceRecord.DISTANCE_TOTAL), TimeRangeFilter.between(s.startTime, s.endTime)))[DistanceRecord.DISTANCE_TOTAL]?.inKilometers
            } catch (_: Exception) { null }
            Workout(s.startTime, s.endTime, s.title ?: workoutName(s.exerciseType), km, appName(s.metadata.dataOrigin.packageName))
        }.sortedBy { it.start }
        val workoutsByDay = workouts.groupBy { dateOf(it.start) }

        val dates = (sleepByDay.keys + rhrByDay.keys + respByDay.keys + spo2ByDay.keys + workoutsByDay.keys + weightByDay.keys).toSortedSet()
        return dates.map { d ->
            Day(d, sleepByDay[d], sleepAppByDay[d], rhrByDay[d], respByDay[d], spo2ByDay[d], workoutsByDay[d].orEmpty(), weightByDay[d], weightAppByDay[d])
        }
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

    private fun workoutName(type: Int) = when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "Run"
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "Walk"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "Ride"
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> "Strength"
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "Yoga"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "Swim"
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "Hike"
        else -> "Workout"
    }
}

/** Short names for the apps we know; others show their package name. */
fun appName(pkg: String): String = when {
    "whoop" in pkg -> "WHOOP"
    "garmin" in pkg -> "Garmin"
    "medito" in pkg -> "Medito"
    "feelfit" in pkg || "onelink" in pkg -> "Feelfit"
    pkg == "com.google.android.apps.fitness" -> "Google Fit"
    pkg == "com.google.android.apps.healthdata" -> "Health Connect"
    else -> pkg
}

/* ---------------- Polso's own readiness score (no AI yet) ---------------- */

data class Reason(val text: String, val source: String)
data class Readiness(val score: Int, val title: String, val advice: String, val reasons: List<Reason>)

/**
 * A simple, explainable score from 0 to 100. It starts at 75 and moves with how far
 * last night's numbers are from your normal. It is a first draft, not a medical measure.
 */
fun readiness(days: List<Day>, today: LocalDate): Readiness? {
    val d = days.lastOrNull { it.date == today } ?: return null
    var score = 75.0
    val reasons = mutableListOf<Reason>()

    fun check(m: Metric, weight: Double) {
        val v = m.of(d) ?: return
        val n = HealthData.normal(days, m, today) ?: return
        val mid = (n.low + n.high) / 2
        val half = ((n.high - n.low) / 2).coerceAtLeast(0.01)
        val z = (v - mid) / half * (if (m.lowerIsBetter) -1 else 1)  // positive = better than usual
        score += (z.coerceIn(-2.5, 2.0) * weight)
        val word = when {
            abs(z) <= 1 -> "in your normal"
            z > 0 -> if (m.lowerIsBetter) "lower than usual" else "higher than usual"
            else -> if (m.lowerIsBetter) "higher than usual" else "lower than usual"
        }
        reasons += Reason("${m.title} ${m.format(v)}, $word (normal ${m.format(n.low)}–${m.format(n.high)})", m.sourceOf(d) ?: m.source)
    }
    check(Metric.SLEEP, 9.0)
    check(Metric.RESTING_HR, 9.0)
    check(Metric.BREATHING, 5.0)
    check(Metric.OXYGEN, 2.0)

    val recent = days.filter { it.date.isAfter(today.minusDays(3)) }.flatMap { it.workouts }
    if (recent.isNotEmpty()) {
        val mins = recent.sumOf { it.minutes }
        score -= (mins / 30.0).coerceAtMost(8.0)
        reasons += Reason("${recent.size} workout${if (recent.size > 1) "s" else ""} in the last 3 days, $mins min", when { recent.first().viaApi -> SOURCE_GARMIN; recent.first().app == SOURCE_WHOOP -> SOURCE_WHOOP; else -> SOURCE_HC })
    }
    if (reasons.isEmpty()) return null

    val s = score.roundToInt().coerceIn(0, 100)
    val off = Metric.entries.filter { m -> m.status(m.of(d), HealthData.normal(days, m, today)) == Status.WATCH }
        .map { it.title.lowercase().replaceFirstChar { c -> c.uppercase() } }
    val offText = off.joinToString(" and ")
    val (title, advice) = when {
        s >= 75 && off.isEmpty() -> "Good to go." to "Your body looks rested. A normal or hard session is fine today."
        s >= 75 -> "Good to go." to "Mostly rested. $offText is outside your normal, so listen to your body."
        s >= 55 && off.isEmpty() -> "A normal day." to "Nothing stands out. Train as planned, keep the hard efforts short."
        s >= 55 -> "A normal day." to "$offText is outside your normal. Train as planned, but keep it easy if you feel off."
        else -> "Take it easy." to "Your body is still catching up. An easy session or rest is the better choice today."
    }
    return Readiness(s, title, advice, reasons)
}
