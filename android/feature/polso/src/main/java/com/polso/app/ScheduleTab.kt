package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.stringResource

import com.polso.ui.*

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/* ---------------- Schedule: one list of days, like a calendar's schedule view ---------------- */

/** [MISSED]: a planned training on a past day that no workout did. */
enum class EvKind { TRAINING, BODY, PLAN, MISSED }

/** One small number in an opened pill: "Pace 5:32 /km ▲ faster" (the word coloured green, grey or red). */
data class EvStat(val k: String, val v: String, val word: String = "", val tone: Tone = Tone.FLAT)

/** One pill on a day: a run from Garmin, the night from WHOOP, or a plan item from the coach or from you. */
data class Ev(val id: String, val kind: EvKind, val title: String, val sub: String, val stats: List<EvStat>, val note: String, val cta: String, val ask: String,
    /** The small weather line under the title ("13° · windy 28 km/h"), and for a planned run the hours around it. */
    val wx: String? = null, val hours: List<HourCell> = emptyList())

/** One hour of the forecast strip in an opened plan pill. [at]: the hour the run is planned for. */
data class HourCell(val label: String, val temp: Int, val at: Boolean)

sealed class SchedRow {
    data class Week(val label: String, val start: LocalDate) : SchedRow()
    data class DayRow(val date: LocalDate, val events: List<Ev>) : SchedRow()
}

private val dayShort: DateTimeFormatter get() = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
private val dm: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
private val hm = DateTimeFormatter.ofPattern("HH:mm")
private val monthFmt: DateTimeFormatter get() = DateTimeFormatter.ofPattern("MMMM", Locale.getDefault())
private val monthYearFmt: DateTimeFormatter get() = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

object Schedule {
    /** How far back the list goes, and how far ahead. */
    const val BACK = 56L
    const val AHEAD = 21L

    private fun hMin(c: Context, min: Int) = c.getString(R.string.unit_h_min, min / 60, min % 60)
    private fun dur(c: Context, sec: Long): String { val m = (sec / 60).toInt(); return if (m >= 60) c.getString(R.string.unit_h_min_long, m / 60, m % 60) else c.getString(R.string.unit_min, m) }

    private fun nightWord(c: Context, s: Series, sp: Spot): Pair<String, Tone> = when (sp) {
        Spot.BETTER -> c.getString(if (s.lowerIsBetter) R.string.w_low else if (s == Series.SLEEP) R.string.w_more else R.string.w_high) to Tone.GOOD
        Spot.WORSE -> c.getString(if (s.lowerIsBetter) R.string.w_high else if (s == Series.SLEEP) R.string.w_less else R.string.w_low) to Tone.BAD
        Spot.LOOK -> c.getString(if (s.lowerIsBetter) R.string.w_low else R.string.w_more) to Tone.FLAT
        Spot.NORMAL -> c.getString(R.string.w_normal) to Tone.FLAT
        Spot.UNKNOWN -> "" to Tone.FLAT
    }

    private fun body(c: Context, d: Day, normals: Map<Series, Normal?>): Ev? {
        if (d.sleepMin == null && d.hrv == null && d.restingHr == null) return null
        val rows = listOf(Series.HRV to c.getString(R.string.m_hrv), Series.RESTING_HR to c.getString(R.string.m_rhr), Series.SLEEP to c.getString(R.string.m_sleep), Series.BREATHING to c.getString(R.string.m_breathing)).mapNotNull { (s, k) ->
            val v = s.of(d) ?: return@mapNotNull null
            val sp = spot(s, v, normals[s])
            val (w, t) = nightWord(c, s, sp)
            val text = when (s) { Series.HRV -> "${v.roundToInt()} ms"; Series.RESTING_HR -> "${v.roundToInt()}"; Series.SLEEP -> hMin(c, v.roundToInt()); else -> "%.1f".format(Locale.getDefault(), v) }
            Triple(EvStat(k, text, w, t), sp, s)
        }
        val good = rows.count { it.third != Series.SLEEP && it.second == Spot.BETTER || it.third == Series.SLEEP && it.second == Spot.BETTER }
        val bad = rows.count { it.second == Spot.WORSE }
        val rec = d.recovery
        val word = c.getString(when { rec != null && rec >= 67 -> R.string.body_ready; rec != null && rec <= 33 -> R.string.body_needs_rest; rec != null -> R.string.body_recovering; bad >= 2 -> R.string.body_recovering; good >= 2 -> R.string.body_ready; else -> R.string.body_steady })
        val sub = listOfNotNull("WHOOP", rec?.let { c.getString(R.string.body_recovery, it) }, d.sleepMin?.let { c.getString(R.string.body_sleep, hMin(c, it)) }).joinToString(" · ")
        val note = when {
            bad >= 2 -> c.getString(R.string.body_below)
            good >= 2 -> c.getString(R.string.body_above)
            bad == 1 -> c.getString(R.string.body_one_off)
            else -> c.getString(R.string.body_in_range)
        }
        return Ev("body-${d.date}", EvKind.BODY, c.getString(R.string.body_title, word), sub, rows.map { it.first }, note, c.getString(R.string.ask_coach),
            c.getString(R.string.body_question, d.date.format(dayShort), rows.joinToString(", ") { "${it.first.k} ${it.first.v}" }))
    }

    private fun runTitle(c: Context, w: Workout): String {
        val km = w.km?.takeIf { it >= 0.5 }
        val run = w.name.equals("running", true) || w.name.equals("run", true)
        val name = if (run) c.getString(R.string.run_run) else w.name.replaceFirstChar { it.uppercase() }
        val long = km != null && km >= 15 && run
        return (if (long) c.getString(R.string.run_long) else name) + (km?.let { " · ${"%.1f".format(Locale.getDefault(), it)} km" } ?: "")
    }

    private fun training(c: Context, w: Workout, i: Int, d: Day, paceNormal: Normal?, hrMean: Double?, plan: PlanItem?): Ev {
        val zone = ZoneId.systemDefault()
        val secs = w.movingSec ?: Duration.between(w.start, w.end).seconds
        val sub = listOf(w.start.atZone(zone).toLocalTime().format(hm), w.app, dur(c, secs)).joinToString(" · ")
        val stats = buildList {
            w.paceSec?.let { p ->
                val sp = spot(Series.PACE, p.toDouble(), paceNormal)
                val (word, tone) = when (sp) { Spot.BETTER, Spot.LOOK -> c.getString(R.string.w_faster) to Tone.GOOD; Spot.WORSE -> c.getString(R.string.w_slower) to Tone.BAD; Spot.NORMAL -> c.getString(R.string.w_normal) to Tone.FLAT; else -> "" to Tone.FLAT }
                add(EvStat(c.getString(R.string.s_pace), pace(p), word, tone))
            }
            w.avgHr?.let { hr ->
                val (word, tone) = when { hrMean == null -> "" to Tone.FLAT; hr > hrMean + 4 -> c.getString(R.string.w_high) to Tone.BAD; hr < hrMean - 4 -> c.getString(R.string.w_low) to Tone.GOOD; else -> c.getString(R.string.w_normal) to Tone.FLAT }
                add(EvStat(c.getString(R.string.s_avg_hr), "$hr", word, tone))
            }
            w.climbM?.let { add(EvStat(c.getString(R.string.s_elevation), "$it m")) }
            w.effect?.let { add(EvStat(c.getString(R.string.s_effect), "%.1f".format(Locale.getDefault(), it), w.effectLabel?.lowercase() ?: "")) }
                ?: w.cadence?.let { add(EvStat(c.getString(R.string.s_cadence), "$it spm")) }
            if (w.effect == null && w.cadence == null) w.strain?.let { add(EvStat(c.getString(R.string.s_strain), "%.1f".format(Locale.getDefault(), it))) }
            w.wx?.let { x ->
                val feels = x.feelsC ?: x.tempC
                add(EvStat(c.getString(R.string.s_weather_start), "${x.tempC.roundToInt()}°", when { feels >= 25 -> c.getString(R.string.wx_hot); feels <= 2 -> c.getString(R.string.wx_cold); else -> x.sky ?: "" }, if (feels >= 25) Tone.BAD else Tone.FLAT))
                x.windKmh?.takeIf { it >= 15 }?.let { add(EvStat(c.getString(R.string.s_wind), "$it km/h", if (it >= 25) c.getString(R.string.wx_strong) else "", if (it >= 25) Tone.BAD else Tone.FLAT)) }
                    ?: x.humidity?.let { add(EvStat(c.getString(R.string.s_humidity), "$it%")) }
            }
        }
        // The plan this workout did: its pill is gone, so what was planned shows here.
        val note = when {
            plan != null -> c.getString(R.string.run_planned, planTitle(plan)) + (plan.detail.takeIf { it.isNotBlank() }?.let { "\n" + c.getString(if (plan.source == PlanSource.YOU) R.string.run_your_note else R.string.run_coach_note, it) } ?: "")
            w.effectLabel != null -> c.getString(R.string.run_garmin_calls, w.effectLabel.lowercase())
            else -> ""
        }
        return Ev("run-${d.date}-$i", EvKind.TRAINING, runTitle(c, w), sub, stats, note, c.getString(R.string.ask_coach_run),
            c.getString(R.string.run_question, d.date.format(dayShort), w.paceSec?.let { c.getString(R.string.run_question_pace, runTitle(c, w), pace(it)) } ?: runTitle(c, w)), wx = w.wx?.badge)
    }

    private fun planTitle(p: PlanItem) = p.title + (p.km?.takeIf { it > 0 && p.kind != PlanKind.REST && !p.title.contains("km") }?.let { " · ${kmText(it).replace(".0 km", " km")}" } ?: "")

    /** The forecast for a planned session: at its time, or at the person's usual start time. Null for rest days, past days, or beyond the forecast. */
    private class PlanWx(val badge: String, val stats: List<EvStat>, val hours: List<HourCell>, val note: String?)

    private fun planWx(c: Context, p: PlanItem, today: LocalDate, usual: String?): PlanWx? {
        if (p.kind == PlanKind.REST || p.date.isBefore(today) || !WeatherSettings.on(c)) return null
        val given = PlanStore.startTime(p)
        val time = given ?: usual ?: return null
        val o = WeatherStore.hourAt(c, p.date, time) ?: return null
        val far = p.date.isAfter(today.plusDays(5))
        val t = o.optDouble("temp_c").takeIf { !it.isNaN() }?.roundToInt() ?: return null
        val rain = o.optDouble("rain_pct").takeIf { !it.isNaN() }?.roundToInt()
        val wind = o.optDouble("wind_kmh").takeIf { !it.isNaN() }?.roundToInt()
        val feels = o.optDouble("feels_like_c").takeIf { !it.isNaN() }?.roundToInt()
        val rest = com.polso.core.Weather.badge(o)?.substringAfter(" · ", "")?.takeIf { it.isNotBlank() } ?: if ((rain ?: 0) < 20) c.getString(R.string.wx_dry) else null
        val badge = (if (far) c.getString(R.string.wx_about, t) else "$t°") + (rest?.let { " · $it" } ?: "") + (if (given == null) c.getString(R.string.wx_at_time, time) else "") + (if (far) c.getString(R.string.wx_rough_suffix) else "")
        val stats = buildList {
            add(EvStat(c.getString(R.string.wx_at, time), "$t°", if (far) c.getString(R.string.wx_rough) else feels?.takeIf { it != t }?.let { c.getString(R.string.wx_feels, it) } ?: "", if ((feels ?: t) >= 25) Tone.BAD else Tone.FLAT))
            rain?.let { add(EvStat(c.getString(R.string.s_rain), "$it%", if (it >= 60) c.getString(R.string.wx_likely) else "", if (it >= 60) Tone.BAD else Tone.FLAT)) }
            wind?.let { add(EvStat(c.getString(R.string.s_wind), "$it km/h", if (it >= 30) c.getString(R.string.wx_strong) else "", if (it >= 30) Tone.BAD else Tone.FLAT)) }
        }
        // Three hours either side of the run's hour, across midnight too (a midnight run shows 21 to 03).
        val at = p.date.atTime(time.take(2).toInt(), 0).plusHours(if (time.drop(3).take(2).toInt() >= 30) 1 else 0)
        val hours = (-3L..3L).map { at.plusHours(it) }.mapNotNull { t ->
            WeatherStore.hourAt(c, t.toLocalDate(), "%02d:00".format(t.hour))?.optDouble("temp_c")?.takeIf { !it.isNaN() }?.let { HourCell("%02d".format(t.hour), it.roundToInt(), t == at) }
        }
        val note = when {
            far -> c.getString(R.string.wx_far)
            com.polso.core.Weather.notable(o) -> c.getString(R.string.wx_notable)
            else -> null
        }
        return PlanWx(badge, stats, hours, note)
    }

    /** A planned session. [missed]: its day is over and no workout did it. */
    private fun planEv(c: Context, p: PlanItem, missed: Boolean = false, wx: PlanWx? = null): Ev {
        val title = planTitle(p)
        val who = if (p.source == PlanSource.YOU) c.getString(R.string.plan_by_you) else PlanStore.originText(c, p.origin).ifBlank { c.getString(R.string.plan_with_coach) }
        val sub = if (missed) listOfNotNull(c.getString(if (p.status == PlanStatus.SKIPPED) R.string.plan_skipped else R.string.plan_not_done), who).joinToString(" · ")
            else listOfNotNull(p.time, who, if (p.status == PlanStatus.SKIPPED) c.getString(R.string.plan_skipped_low) else null).joinToString(" · ")
        val stats = buildList {
            p.km?.takeIf { it > 0 }?.let { add(EvStat(c.getString(R.string.s_distance), kmText(it))) }
            p.time?.let { add(EvStat(c.getString(R.string.s_time), it)) }
            add(EvStat(c.getString(R.string.s_from), c.getString(if (p.source == PlanSource.YOU) R.string.plan_you else R.string.plan_coach)))
            if (p.hard) add(EvStat(c.getString(R.string.s_effort), c.getString(R.string.plan_hard), c.getString(R.string.plan_next_easy)))
        }
        if (missed) return Ev("plan-${p.id}", EvKind.MISSED, title, sub, stats, p.detail, c.getString(R.string.ask_coach_it),
            c.getString(R.string.plan_missed_q, p.title, p.date.format(dayShort)))
        val detail = p.detail.ifBlank { c.getString(if (p.source == PlanSource.YOU) R.string.plan_own else R.string.plan_no_detail) }
        return Ev("plan-${p.id}", EvKind.PLAN, title, sub, if (wx != null) wx.stats + stats.filter { it.k != c.getString(R.string.s_time) && it.k != c.getString(R.string.s_from) } else stats,
            listOfNotNull(detail, wx?.note).joinToString("\n"), c.getString(R.string.plan_change), c.getString(R.string.plan_change_q, p.title, p.date.format(dayShort)), wx = wx?.badge, hours = wx?.hours ?: emptyList())
    }

    /** The rows of the list: a label for each week, then each day that has something. Today always shows. */
    fun rows(c: Context, days: List<Day>, today: LocalDate): List<SchedRow> {
        val byDate = days.associateBy { it.date }
        val plans = PlanStore.all(c)
        val plansOn = Coach.plansOn(c)
        val shownPlans = plans.filter { it.source == PlanSource.YOU || plansOn }
        val usual = WeatherSync.usualTime(c)
        val from = today.minusDays(BACK); val to = today.plusDays(AHEAD)
        // Your normal for each day: the 30 days before it, as everywhere else in Polso.
        fun normals(d: LocalDate): Map<Series, Normal?> { val upTo = days.filter { !it.date.isAfter(d) }; return listOf(Series.HRV, Series.RESTING_HR, Series.SLEEP, Series.BREATHING, Series.PACE).associateWith { it.normal(upTo, d) } }
        val out = mutableListOf<SchedRow>()
        var weekStart: LocalDate? = null
        var d = from
        while (!d.isAfter(to)) {
            val day = byDate[d]
            val evs = mutableListOf<Ev>()
            val done = PlanStore.done(plans, day)
            val doneBy = done.entries.mapNotNull { (id, w) -> plans.firstOrNull { it.id == id }?.let { w to it } }.toMap()
            if (day != null) {
                val n = normals(d)
                body(c, day, n)?.let { evs += it }
                val runs = days.filter { it.date.isBefore(d) && !it.date.isBefore(d.minusDays(60)) }.flatMap { it.workouts }.mapNotNull { it.avgHr?.toDouble() }
                val hrMean = runs.takeIf { it.size >= 3 }?.average()
                day.workouts.forEachIndexed { i, w -> evs += training(c, w, i, day, n[Series.PACE], hrMean, doneBy[w]) }
            }
            // A planned training a workout did is shown only as that workout. Ahead and today: the plan. Behind: what wasn't done.
            shownPlans.filter { it.date == d && it.status != PlanStatus.DONE && it.id !in done }.forEach { p ->
                if (!d.isBefore(today)) evs += planEv(c, p, wx = planWx(c, p, today, usual))
                else if (p.kind != PlanKind.REST) evs += planEv(c, p, missed = true)
            }
            if (evs.isNotEmpty() || d == today) {
                val mon = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                if (mon != weekStart) { weekStart = mon; out += SchedRow.Week(weekLabel(c, mon, today), mon) }
                out += SchedRow.DayRow(d, evs)
            }
            d = d.plusDays(1)
        }
        return out
    }

    private fun weekLabel(c: Context, mon: LocalDate, today: LocalDate): String {
        val sun = mon.plusDays(6)
        val thisMon = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val span = if (mon.month == sun.month) "${mon.dayOfMonth} – ${sun.format(dm)}" else "${mon.format(dm)} – ${sun.format(dm)}"
        return when (mon) {
            thisMon -> c.getString(R.string.week_this, span)
            thisMon.plusWeeks(1) -> c.getString(R.string.week_next, span)
            thisMon.minusWeeks(1) -> c.getString(R.string.week_last, span)
            else -> span
        }
    }
}

/** The pill colours: blue for training, grey for the body, white with a dashed orange edge for the plan. */
@Composable private fun evBg(k: EvKind): Color = when (k) {
    EvKind.TRAINING -> if (isDark()) Color(0xFF1E2B4A) else Color(0xFFDCE6FF)
    EvKind.BODY -> MaterialTheme.colorScheme.surfaceContainerHigh
    EvKind.PLAN -> CardColor
    EvKind.MISSED -> Color.Transparent
}
@Composable private fun evInk(k: EvKind): Color = when (k) {
    EvKind.TRAINING -> if (isDark()) Color(0xFFC9D8FF) else Color(0xFF14306F)
    EvKind.BODY -> MaterialTheme.colorScheme.onSurface
    EvKind.PLAN -> if (isDark()) Color(0xFFF2B9A3) else Color(0xFF6E3118)
    EvKind.MISSED -> Muted
}

@Composable
fun ScheduleTab(days: List<Day>, today: LocalDate, onSettings: () -> Unit, onAsk: (String) -> Unit, onMemory: () -> Unit) {
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val version by CoachJobs.version.collectAsState()
    val rows = remember(days, today, version) { Schedule.rows(context, days, today) }
    /** The coach plans only around a goal: without one, the button points to Memory, where goals live. */
    val hasGoal = remember(version) { Coach.plansOn(context) }
    val todayIndex = rows.indexOfFirst { it is SchedRow.DayRow && it.date == today }.coerceAtLeast(0)
    val list = remember { LazyListState(firstVisibleItemIndex = (todayIndex - 1).coerceAtLeast(0)) }
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // The title is the month of the day at the top of the list.
    val title by remember(rows) {
        derivedStateOf {
            val r = rows.getOrNull(list.firstVisibleItemIndex)
            val d = when (r) { is SchedRow.DayRow -> r.date; is SchedRow.Week -> (rows.getOrNull(list.firstVisibleItemIndex + 1) as? SchedRow.DayRow)?.date ?: r.start; null -> today }
            if (d.year == today.year) d.format(monthFmt) else d.format(monthYearFmt)
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TabHeader(title, null) {
                androidx.compose.material3.OutlinedButton(onClick = { scope.launch { list.animateScrollToItem((todayIndex - 1).coerceAtLeast(0)) } },
                    modifier = Modifier.height(40.dp), shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text(stringResource(R.string.day_today), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                AvatarButton(onSettings)
            }
            Legend()
            if (!hasGoal) Text(stringResource(R.string.sched_add_goal_hint), fontSize = 12.sp, color = Muted,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp))
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(start = 8.dp, end = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(rows, key = { r -> when (r) { is SchedRow.Week -> "w${r.start}"; is SchedRow.DayRow -> "d${r.date}" } }) { r ->
                    when (r) {
                        is SchedRow.Week -> Text(r.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Muted,
                            modifier = Modifier.padding(start = 60.dp, top = 10.dp, bottom = 4.dp).semantics { heading() })
                        is SchedRow.DayRow -> DayLine(r, today, open, { id -> open = if (open == id) null else id }, onAsk)
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { if (hasGoal) onAsk(res.getString(R.string.sched_plan_q)) else onMemory() }, containerColor = ClaudeOrange, contentColor = Color.White,
            icon = { Icon(if (hasGoal) ChatIcon else PlusIcon, contentDescription = null, modifier = Modifier.size(20.dp)) },
            text = { Text(stringResource(if (hasGoal) R.string.sched_plan_with else R.string.sched_add_goal), fontWeight = FontWeight.SemiBold) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
        )
    }
}

@Composable
private fun Legend() {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun one(label: String, kind: EvKind, dot: Color?) {
            Row(Modifier.height(32.dp).clip(RoundedCornerShape(10.dp)).background(if (kind == EvKind.PLAN) Color.Transparent else evBg(kind))
                .let { if (kind == EvKind.PLAN) it.dashed(ClaudeOrange, 10.dp, 1.dp) else it }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dot?.let { Dot(it) }
                Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = evInk(kind))
            }
        }
        one(stringResource(R.string.legend_training), EvKind.TRAINING, if (isDark()) Color(0xFF8FB0FF) else Color(0xFF2F62C9))
        one(stringResource(R.string.legend_body), EvKind.BODY, cs.onSurfaceVariant)
        one(stringResource(R.string.legend_plan), EvKind.PLAN, null)
    }
}

/** A dashed rounded edge, for plan pills. */
private fun Modifier.dashed(color: Color, radius: androidx.compose.ui.unit.Dp, width: androidx.compose.ui.unit.Dp) = drawBehind {
    val w = width.toPx()
    drawRoundRect(color, topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
        cornerRadius = CornerRadius(radius.toPx()), style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
}

@Composable
private fun DayLine(r: SchedRow.DayRow, today: LocalDate, open: String?, onToggle: (String) -> Unit, onAsk: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val isToday = r.date == today
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.width(52.dp).padding(top = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(r.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, screenLocale()).uppercase(screenLocale()), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                color = if (isToday) ClaudeOrange else Muted)
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (isToday) ClaudeOrange else Color.Transparent), contentAlignment = Alignment.Center) {
                Text("${r.date.dayOfMonth}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = if (isToday) Color.White else cs.onBackground)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (r.events.isEmpty()) Text(stringResource(R.string.sched_nothing_today), fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 12.dp))
            r.events.forEach { e -> Pill(e, open == e.id, { onToggle(e.id) }, onAsk) }
        }
    }
}

@Composable
private fun Pill(e: Ev, expanded: Boolean, onToggle: () -> Unit, onAsk: (String) -> Unit) {
    val ink = evInk(e.kind)
    val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val shape = RoundedCornerShape(18.dp)
    // The tap is on the top row, but its highlight covers the whole rounded card: drawn on the row alone it showed as a
    // rectangle with a straight bottom edge while the card opened.
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().clip(shape).background(evBg(e.kind)).let { when (e.kind) { EvKind.PLAN -> it.dashed(ClaudeOrange, 18.dp, 1.5.dp); EvKind.MISSED -> it.dashed(MaterialTheme.colorScheme.outlineVariant, 18.dp, 1.5.dp); else -> it } }
        .indication(press, androidx.compose.material3.ripple()).animateContentSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(press, indication = null, role = Role.Button, onClickLabel = stringResource(if (expanded) R.string.a11y_close else R.string.a11y_open), onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(e.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
                Text(e.sub, fontSize = 12.sp, color = ink.copy(alpha = 0.85f), maxLines = 1)
                e.wx?.let { WxChip(it, ink, e.kind) }
            }
            Icon(ChevronDownIcon, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp).graphicsLayer(rotationZ = turn))
        }
        if (expanded) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val tile = if (e.kind == EvKind.PLAN || e.kind == EvKind.MISSED) MaterialTheme.colorScheme.surfaceContainer else CardColor.copy(alpha = 0.7f)
            if (e.hours.size >= 3) HourStrip(e.hours, tile)
            e.stats.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { s ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(tile).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(s.k, fontSize = 11.sp, color = Muted, maxLines = 1)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(s.v, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                                if (s.word.isNotBlank()) Text("  " + s.word, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    color = when (s.tone) { Tone.GOOD -> GoodColor; Tone.BAD -> BadColor; Tone.FLAT -> Muted })
                            }
                        }
                    }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
            if (e.note.isNotBlank()) Text(e.note, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
            androidx.compose.material3.Button(onClick = { onAsk(e.ask) }, modifier = Modifier.height(36.dp), shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 14.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)) {
                Text(e.cta, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** The small weather line under a pill's title, with a thermometer. */
@Composable
private fun WxChip(text: String, ink: Color, kind: EvKind) {
    val bg = if (kind == EvKind.TRAINING) CardColor.copy(alpha = 0.75f) else MaterialTheme.colorScheme.surfaceContainer
    Row(Modifier.padding(top = 3.dp).height(24.dp).clip(RoundedCornerShape(12.dp)).background(bg).padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(ThermometerIcon, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
    }
}

/** The hours around a planned run: one bar per hour, as tall as it is warm; the planned hour has a dashed orange edge. */
@Composable
private fun HourStrip(hours: List<HourCell>, tile: Color) {
    val lo = hours.minOf { it.temp } - 3; val hi = (hours.maxOf { it.temp }).coerceAtLeast(lo + 6)
    Row(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(12.dp)).background(tile).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
        hours.forEach { h ->
            val frac = ((h.temp - lo).toFloat() / (hi - lo)).coerceIn(0.15f, 1f)
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Bottom)) {
                Text("${h.temp}°", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (h.at) ClaudeOrange else MaterialTheme.colorScheme.onSurface)
                Box(Modifier.fillMaxWidth().fillMaxHeight(frac * 0.62f).clip(RoundedCornerShape(8.dp))
                    .background(if (h.at) ClaudeOrange.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .let { if (h.at) it.dashed(ClaudeOrange, 8.dp, 1.5.dp) else it })
                Text(h.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (h.at) ClaudeOrange else Muted)
            }
        }
    }
}
