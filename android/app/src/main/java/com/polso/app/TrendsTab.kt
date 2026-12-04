package com.polso.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.drawText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/* ---------------- Trends: seven lines over 14 days, a month or 3 months, against the period before ---------------- */

enum class TrendRange(val label: String, val days: Long, val caption: String, val words: String) {
    D14("14D", 14, "Last 14 days, average, vs the 14 before", "last 14 days"),
    M1("1M", 30, "Last month, average, vs the month before", "last month"),
    M3("3M", 90, "Last 3 months, average, vs the 3 before", "last 3 months"),
}

enum class TrendGroup(val title: String) { BODY("Body · WHOOP"), TRAINING("Training · Garmin") }

enum class TrendMetric(
    val title: String, val long: String, val unit: String, val group: TrendGroup, val lowerIsBetter: Boolean,
    /** A change smaller than this is "same". */ val same: Double, val minSpread: Double,
    /** What one dot is, for the detail page. */ val point: String, val points: String,
) {
    HRV("HRV", "Heart rate variability", "ms", TrendGroup.BODY, false, 2.0, 3.0, "One night", "Nights"),
    RESTING_HR("Resting HR", "Resting heart rate", "bpm", TrendGroup.BODY, true, 1.0, 1.5, "One night", "Nights"),
    SLEEP("Sleep", "Sleep", "h", TrendGroup.BODY, false, 1.0 / 6, 1.0 / 3, "One night", "Nights"),
    BREATHING("Breathing", "Breathing rate", "/min", TrendGroup.BODY, true, 0.2, 0.3, "One night", "Nights"),
    DISTANCE("Distance", "Running distance", "km/wk", TrendGroup.TRAINING, false, 2.0, 3.0, "One week", "Weeks"),
    EASY_PACE("Easy pace", "Easy pace", "/km", TrendGroup.TRAINING, true, 4.0, 8.0, "One run", "Runs"),
    RUN_HR("Run heart rate", "Run heart rate", "bpm", TrendGroup.TRAINING, true, 2.0, 3.0, "One run", "Runs");

    fun format(v: Double): String = when (this) {
        SLEEP, BREATHING -> "%.1f".format(Locale.ENGLISH, v)
        EASY_PACE -> v.roundToInt().let { "${it / 60}:${"%02d".format(it % 60)}" }
        else -> "${v.roundToInt()}"
    }

    /** Easy runs: not the ones Garmin called tempo, threshold, VO2max or anaerobic. */
    private fun easy(w: Workout) = w.effectLabel?.lowercase()?.let { l -> listOf("tempo", "threshold", "vo2", "anaerobic", "sprint").none { it in l } } ?: true
    private fun isRun(w: Workout) = (w.km ?: 0.0) >= 1.0 && w.paceSec != null

    /** Every point from [from] to [to], oldest first. */
    fun points(days: List<Day>, from: LocalDate, to: LocalDate): List<Pair<LocalDate, Double>> {
        val inRange = days.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }
        return when (this) {
            HRV -> inRange.mapNotNull { d -> d.hrv?.let { d.date to it } }
            RESTING_HR -> inRange.mapNotNull { d -> d.restingHr?.let { d.date to it } }
            SLEEP -> inRange.mapNotNull { d -> d.sleepMin?.let { d.date to it / 60.0 } }
            BREATHING -> inRange.mapNotNull { d -> d.breathing?.let { d.date to it } }
            DISTANCE -> {
                // One point per 7 days, ending on [to].
                val weeks = ((java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1) / 7).coerceAtLeast(1)
                (weeks - 1 downTo 0).map { w ->
                    val end = to.minusDays(7 * w); val start = end.minusDays(6)
                    end to days.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }.flatMap { it.workouts }.filter { isRun(it) }.sumOf { it.km ?: 0.0 }
                }
            }
            EASY_PACE -> inRange.flatMap { d -> d.workouts.filter { isRun(it) && easy(it) }.map { d.date to it.paceSec!!.toDouble() } }
            RUN_HR -> inRange.flatMap { d -> d.workouts.filter { isRun(it) }.mapNotNull { w -> w.avgHr?.let { d.date to it.toDouble() } } }
        }
    }
}

/** One metric over one range: its points, average, the period before, and your normal band. */
data class TrendView(
    val metric: TrendMetric, val range: TrendRange, val points: List<Pair<LocalDate, Double>>, val avg: Double?, val before: Double?,
    val low: Double?, val high: Double?, val tone: Tone, val delta: String,
)

object TrendMath {
    fun view(m: TrendMetric, r: TrendRange, days: List<Day>, today: LocalDate): TrendView {
        val from = today.minusDays(r.days - 1)
        val pts = m.points(days, from, today)
        val prev = m.points(days, from.minusDays(r.days), from.minusDays(1))
        val avg = pts.map { it.second }.takeIf { it.isNotEmpty() }?.average()
        val before = prev.map { it.second }.takeIf { it.isNotEmpty() }?.average()
        // Your normal: average ± one spread over the 90 days before this period (and at least the period itself).
        val base = m.points(days, from.minusDays(maxOf(90L, r.days)), today).map { it.second }
        val (low, high) = if (base.size >= 3) {
            val mean = base.average(); val sd = sqrt(base.sumOf { (it - mean) * (it - mean) } / base.size).coerceAtLeast(m.minSpread / 2)
            (mean - sd) to (mean + sd)
        } else null to null
        var tone = Tone.FLAT; var delta = "–"
        if (avg != null && before != null) {
            val d = avg - before
            if (abs(d) < m.same) { delta = "same" } else {
                tone = if ((d > 0) != m.lowerIsBetter) Tone.GOOD else Tone.BAD
                // Pace: faster (fewer seconds) is shown going up, like the chart.
                val up = if (m == TrendMetric.EASY_PACE) d < 0 else d > 0
                val arrow = if (up) "▲" else "▼"
                val size = when (m) {
                    TrendMetric.HRV -> "${(abs(d) / before * 100).roundToInt()}%"
                    TrendMetric.RESTING_HR, TrendMetric.RUN_HR -> "${abs(d).roundToInt()} bpm"
                    TrendMetric.SLEEP -> "${(abs(d) * 60).roundToInt()} min"
                    TrendMetric.BREATHING -> "%.1f".format(Locale.ENGLISH, abs(d))
                    TrendMetric.DISTANCE -> "${abs(d).roundToInt()} km"
                    TrendMetric.EASY_PACE -> "${abs(d).roundToInt()} s"
                }
                delta = "$arrow $size"
            }
        }
        return TrendView(m, r, pts, avg, before, low, high, tone, delta)
    }
}

@Composable internal fun toneLine(t: Tone): Color = when (t) { Tone.GOOD -> GoodColor; Tone.BAD -> BadColor; Tone.FLAT -> MaterialTheme.colorScheme.onSurfaceVariant }

/** 14D / 1M / 3M as one connected Material 3 Expressive button group. */
@Composable
internal fun RangeSwitch(range: TrendRange, onRange: (TrendRange) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        TrendRange.entries.forEachIndexed { i, r ->
            ToggleButton(
                checked = r == range, onCheckedChange = { onRange(r) }, modifier = Modifier.weight(1f).height(44.dp).semantics { role = Role.RadioButton },
                shapes = when (i) { 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes(); TrendRange.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes(); else -> ButtonGroupDefaults.connectedMiddleButtonShapes() },
                colors = ToggleButtonDefaults.colors(containerColor = cs.surfaceContainerHigh, contentColor = cs.onSurface, checkedContainerColor = cs.primary, checkedContentColor = cs.onPrimary),
            ) { Text(r.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
fun TrendsTab(days: List<Day>, today: LocalDate, range: TrendRange, onRange: (TrendRange) -> Unit, onSettings: () -> Unit, onOpen: (TrendMetric) -> Unit) {
    val views = remember(days, today, range) { TrendMetric.entries.map { TrendMath.view(it, range, days, today) } }
    Column(Modifier.fillMaxSize()) {
        TabHeader("Trends", range.caption) { AvatarButton(onSettings) }
        RangeSwitch(range, onRange, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TrendGroup.entries.forEach { g ->
                item(key = g.name) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(g.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted, modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() })
                        Column(Modifier.clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            views.filter { it.metric.group == g }.forEach { v -> TrendRow(v) { onOpen(v.metric) } }
                        }
                    }
                }
            }
            item(key = "key") {
                Text("Grey band = your normal range. Green = better, red = worse, grey = about the same.", fontSize = 12.sp, lineHeight = 17.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}

@Composable
private fun TrendRow(v: TrendView, onClick: () -> Unit) {
    val m = v.metric
    Row(Modifier.fillMaxWidth().background(CardColor).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)
        .semantics(mergeDescendants = true) { contentDescription = "${m.title}, average ${v.avg?.let { m.format(it) } ?: "no data"} ${m.unit}, ${v.points.size} data points, ${v.delta} versus before" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(104.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(m.title, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f), maxLines = 1)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(v.avg?.let { m.format(it) } ?: "–", fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
                Text(" ${m.unit}", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Muted, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
        Sparkline(v, Modifier.width(112.dp).height(44.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { ToneChip(v.delta, v.tone) }
    }
}

/** One dot per point over a faint line, on the grey band of your normal. Pace: faster is up. */
@Composable
private fun Sparkline(v: TrendView, modifier: Modifier) {
    val band = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val color = toneLine(v.tone)
    Canvas(modifier) {
        val vals = v.points.map { it.second }
        if (vals.isEmpty()) return@Canvas
        val pad = 4.dp.toPx()
        val lo = (vals + listOfNotNull(v.low)).min(); val hi = (vals + listOfNotNull(v.high)).max()
        val invert = v.metric == TrendMetric.EASY_PACE
        fun y(x: Double): Float { val f = ((x - lo) / (hi - lo).coerceAtLeast(1e-9)).toFloat(); return pad + (if (invert) f else 1f - f) * (size.height - 2 * pad) }
        fun x(i: Int) = if (vals.size < 2) size.width / 2 else pad + i * (size.width - 2 * pad) / (vals.size - 1)
        if (v.low != null && v.high != null) { val a = y(v.low); val b = y(v.high); drawRoundRect(band, Offset(0f, minOf(a, b)), Size(size.width, abs(a - b)), CornerRadius(4.dp.toPx())) }
        val path = Path().apply { vals.forEachIndexed { i, p -> if (i == 0) moveTo(x(i), y(p)) else lineTo(x(i), y(p)) } }
        drawPath(path, color.copy(alpha = 0.45f), style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
        val r = (if (vals.size > 40) 1.3.dp else 2.25.dp).toPx()
        vals.forEachIndexed { i, p -> drawCircle(color, r, Offset(x(i), y(p))) }
    }
}

/* ---------------- one metric, big ---------------- */

private val startFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

@Composable
fun TrendDetailPage(metric: TrendMetric, days: List<Day>, today: LocalDate, range: TrendRange, onRange: (TrendRange) -> Unit, onBack: () -> Unit, onAsk: (String) -> Unit) {
    val v = remember(metric, days, today, range) { TrendMath.view(metric, range, days, today) }
    val vals = v.points.map { it.second }
    val inNormal = if (v.low != null && v.high != null) vals.count { it in v.low..v.high } else null
    val unit = if (metric.unit.startsWith("/")) metric.unit else " ${metric.unit}"
    fun f(x: Double?) = x?.let { metric.format(it) + unit } ?: "–"
    val pace = metric == TrendMetric.EASY_PACE
    Column(Modifier.fillMaxSize()) {
        SmallHeader("Trends", onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = endPadding(16.dp)), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(key = "head") {
                Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(metric.long, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, modifier = Modifier.semantics { heading() })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(v.avg?.let { metric.format(it) } ?: "–", fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
                        Text("  ${metric.unit} average", fontSize = 15.sp, color = Muted, modifier = Modifier.weight(1f))
                        ToneChip(if (v.delta == "same" || v.delta == "–") v.delta else "${v.delta} vs before", v.tone, big = true)
                    }
                }
            }
            item(key = "range") { RangeSwitch(range, onRange) }
            item(key = "chart") {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(CardColor).padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BigChart(v, Modifier.fillMaxWidth().height(210.dp)
                        .semantics { contentDescription = "${metric.long}, ${vals.size} points, average ${f(v.avg)}, ${v.delta} versus before" })
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Dot(toneLine(v.tone)); Text("  ${metric.point}", fontSize = 12.sp, color = Muted) }
                        Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(14.dp, 8.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))); Text("  Your normal", fontSize = 12.sp, color = Muted) }
                        Row(verticalAlignment = Alignment.CenterVertically) { DashLegend(); Text("  Average", fontSize = 12.sp, color = Muted) }
                    }
                }
            }
            item(key = "tiles") {
                val latest = v.points.lastOrNull()
                val hi = vals.maxOrNull(); val lo = vals.minOrNull()
                val tiles = listOf(
                    (if (latest?.first == today) "Today" else "Latest") to f(latest?.second),
                    "${metric.points} in your normal" to (inNormal?.let { "$it of ${vals.size}" } ?: "–"),
                    (if (pace) "Slowest" else "Highest") to f(hi),
                    (if (pace) "Fastest" else "Lowest") to f(lo),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tiles.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (k, value) ->
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(CardColor).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(k, fontSize = 12.sp, color = Muted, maxLines = 1)
                                    Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            item(key = "ask") {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(CardColor)
                    .clickable(role = Role.Button) { onAsk("What does my ${metric.long.lowercase()} over the ${range.words} mean? Average ${f(v.avg)}, ${v.delta} versus the period before.") }
                    .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ClaudePill()
                    Text("Ask the coach what this means", fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Icon(ChevronRightIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun DashLegend() {
    val c = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(14.dp, 8.dp)) {
        drawLine(c, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())))
    }
}

/** Every point, the normal band with its edges written on the left, the dashed average, and the latest point ringed. */
@Composable
private fun BigChart(v: TrendView, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val color = toneLine(v.tone)
    val band = cs.onSurface.copy(alpha = 0.06f)
    val ink = cs.onSurfaceVariant
    val avgLine = cs.onSurface.copy(alpha = 0.35f)
    val ring = CardColor
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val label = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = 11.sp, color = ink)
    val m = v.metric
    val today = LocalDate.now()
    val startLabel = today.minusDays(v.range.days - 1).format(startFmt)
    Canvas(modifier) {
        val vals = v.points.map { it.second }
        val gutter = 30.dp.toPx(); val bottom = 20.dp.toPx(); val top = 8.dp.toPx(); val right = 6.dp.toPx()
        val chartH = size.height - bottom - top
        if (vals.isEmpty()) {
            drawText(measurer, "No data in this period", Offset(gutter, chartH / 2), label)
            return@Canvas
        }
        val span = ((vals + listOfNotNull(v.low, v.high)).max() - (vals + listOfNotNull(v.low, v.high)).min()).coerceAtLeast(1e-6)
        val lo = (vals + listOfNotNull(v.low)).min() - span * 0.15; val hi = (vals + listOfNotNull(v.high)).max() + span * 0.15
        val invert = m == TrendMetric.EASY_PACE
        fun y(x: Double): Float { val f = ((x - lo) / (hi - lo)).toFloat(); return top + (if (invert) f else 1f - f) * chartH }
        // Points spread by date over the whole range, so gaps (no run that day) show as gaps.
        val first = today.minusDays(v.range.days - 1)
        val total = (v.range.days - 1).coerceAtLeast(1).toFloat()
        fun x(d: LocalDate) = gutter + java.time.temporal.ChronoUnit.DAYS.between(first, d).coerceIn(0, v.range.days - 1) / total * (size.width - gutter - right)
        if (v.low != null && v.high != null) {
            val a = y(v.high); val b = y(v.low)
            drawRoundRect(band, Offset(gutter, minOf(a, b)), Size(size.width - gutter, abs(b - a)), CornerRadius(6.dp.toPx()))
            drawText(measurer, m.format(v.high), Offset(0f, a - 7.dp.toPx()), label)
            drawText(measurer, m.format(v.low), Offset(0f, b - 7.dp.toPx()), label)
        }
        v.avg?.let { a -> val ya = y(a); drawLine(avgLine, Offset(gutter, ya), Offset(size.width, ya), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))) }
        val pts = v.points.map { Offset(x(it.first), y(it.second)) }
        val path = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        drawPath(path, color.copy(alpha = 0.4f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val r = (if (vals.size > 40) 2.dp else 3.5.dp).toPx()
        pts.forEach { drawCircle(color, r, it) }
        pts.last().let { drawCircle(ring, 6.dp.toPx(), it); drawCircle(color, 6.dp.toPx(), it, style = Stroke(3.dp.toPx())) }
        drawText(measurer, startLabel, Offset(gutter, size.height - 15.dp.toPx()), label)
        val t = measurer.measure("Today", label)
        drawText(t, topLeft = Offset(size.width - t.size.width, size.height - 15.dp.toPx()))
    }
}
