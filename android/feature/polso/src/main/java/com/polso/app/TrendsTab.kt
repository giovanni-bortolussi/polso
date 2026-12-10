package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext

import com.polso.ui.*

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import com.polso.core.Sql
import com.polso.core.TrendCatalog
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/* ---------------- Trends: every line Polso has, over the last 14 days or the dates you pick, against the period before ---------------- */

/**
 * The days Trends shows: the last 14 days (the default, [from] and [to] null), or the dates you picked, both included.
 * Serializable, so the choice survives turning the phone.
 */
data class TrendRange(val from: LocalDate? = null, val to: LocalDate? = null) : java.io.Serializable {
    val custom: Boolean get() = from != null && to != null
    fun start(today: LocalDate): LocalDate = from ?: today.minusDays(LAST - 1)
    fun end(today: LocalDate): LocalDate = to ?: today
    /** How many days the range covers, both ends included. */
    fun days(today: LocalDate): Long = java.time.temporal.ChronoUnit.DAYS.between(start(today), end(today)) + 1

    /** "Last 14 days, average, vs the 14 before" or "3 Dec – 9 Dec, average, vs the 7 days before". */
    fun caption(c: android.content.Context, today: LocalDate): String =
        if (!custom) c.getString(R.string.trend_caption_last, LAST.toInt()) else days(today).toInt().let { n -> c.resources.getQuantityString(R.plurals.trend_caption_range, n, label(today), n) }

    /** "3 Dec – 9 Dec" (one date when both ends are the same day). */
    fun label(today: LocalDate): String =
        if (start(today) == end(today)) start(today).format(startFmt) else "${start(today).format(startFmt)} – ${end(today).format(startFmt)}"

    /** For the coach: "last 14 days" or "days from 3 Dec to 9 Dec". */
    fun words(c: android.content.Context, today: LocalDate): String =
        if (!custom) c.getString(R.string.trend_words_last, LAST.toInt()) else c.getString(R.string.trend_words_range, start(today).format(startFmt), end(today).format(startFmt))

    companion object {
        /** The default: the last 14 days, today included. */
        const val LAST = 14L
        val LAST_14 = TrendRange()
    }
}

/** One trend over one range: its points, average, the period before, and your normal band. */
data class TrendView(
    val def: TrendCatalog.Def, val range: TrendRange, val points: List<TrendCatalog.Point>, val avg: Double?, val before: Double?,
    val low: Double?, val high: Double?, val tone: Tone, val delta: String,
    /** The first and last day shown. */
    val from: LocalDate, val to: LocalDate,
) {
    /** How many days are shown, both ends included. */
    val days: Long get() = java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1

    val stages: Boolean get() = def.kind == TrendCatalog.Kind.STAGES
}

object TrendMath {
    /** Every trend that has any data on this phone, for [range]. Reads the database: call it off the main thread. */
    fun all(c: android.content.Context, range: TrendRange, today: LocalDate): List<TrendView> {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val db = Data.db(c)
        val t1 = android.os.SystemClock.elapsedRealtime()
        return TrendCatalog.all.filter { TrendCatalog.hasData(db, it) }.map { view(db, it, range, today) }
            .also { android.util.Log.i("PolsoTime", "trends: database ready in ${t1 - t0} ms, ${it.size} trends in ${android.os.SystemClock.elapsedRealtime() - t1} ms") }
    }

    fun one(c: android.content.Context, id: String, range: TrendRange, today: LocalDate): TrendView? =
        TrendCatalog.byId(id)?.let { view(Data.db(c), it, range, today) }

    fun view(db: Sql, m: TrendCatalog.Def, r: TrendRange, today: LocalDate): TrendView {
        val from = r.start(today); val to = r.end(today); val n = r.days(today)
        val pts = TrendCatalog.points(db, m, from, to)
        val prev = TrendCatalog.points(db, m, from.minusDays(n), from.minusDays(1))
        val avg = pts.map { it.value }.takeIf { it.isNotEmpty() }?.average()
        val before = prev.map { it.value }.takeIf { it.isNotEmpty() }?.average()
        // Your normal: average ± one spread over the 90 days before this period (and at least the period itself).
        val base = TrendCatalog.points(db, m, from.minusDays(maxOf(90L, n)), to).map { it.value }
        val (low, high) = if (base.size >= 3) {
            val mean = base.average(); val sd = sqrt(base.sumOf { (it - mean) * (it - mean) } / base.size).coerceAtLeast(m.same / 2)
            (mean - sd) to (mean + sd)
        } else null to null
        var tone = Tone.FLAT; var delta = "–"
        if (avg != null && before != null) {
            val d = avg - before
            if (abs(d) < m.same) { delta = "same" } else {
                tone = when (m.better) {
                    TrendCatalog.Better.HIGHER -> if (d > 0) Tone.GOOD else Tone.BAD
                    TrendCatalog.Better.LOWER -> if (d < 0) Tone.GOOD else Tone.BAD
                    TrendCatalog.Better.NONE -> Tone.FLAT
                }
                // Pace: faster (fewer seconds) is shown going up, like the chart.
                val up = if (m.invert) d < 0 else d > 0
                val arrow = if (up) "▲" else "▼"
                val size = when {
                    m.id == "HRV" -> "${(abs(d) / before * 100).roundToInt()}%"
                    m.fmt == TrendCatalog.Fmt.HOURS || m.fmt == TrendCatalog.Fmt.CLOCK -> "${abs(d).roundToInt()} min"
                    m.fmt == TrendCatalog.Fmt.PACE -> "${abs(d).roundToInt()} s"
                    else -> (m.format(abs(d)) + " " + m.unit.removeSuffix("/wk").takeIf { !it.startsWith("/") }.orEmpty()).trim()
                }
                delta = "$arrow $size"
            }
        }
        return TrendView(m, r, pts, avg, before, low, high, tone, delta, from, to)
    }
}

/** "same" and "–" in words; an arrow and a size as they are. */
@Composable
fun deltaText(delta: String): String = if (delta == "same") stringResource(R.string.trend_same) else delta

/** The four parts of a night, in the order they are stacked (deep at the bottom). */
val StageNames @Composable get() = listOf(R.string.stage_deep, R.string.stage_rem, R.string.stage_light, R.string.stage_awake).map { stringResource(it) }
val StageColors @Composable get() = if (isDark())
    listOf(Color(0xFF8C9EFF), Color(0xFFCE93D8), Color(0xFF80CBC4), Color(0xFFFFCC80))
    else listOf(Color(0xFF3949AB), Color(0xFF8E24AA), Color(0xFF26A69A), Color(0xFFFFA726))

@Composable fun toneLine(t: Tone): Color = when (t) { Tone.GOOD -> GoodColor; Tone.BAD -> BadColor; Tone.FLAT -> MaterialTheme.colorScheme.onSurfaceVariant }

/**
 * "Last 14 days" and "Choose dates" as one connected Material 3 Expressive button group. "Choose dates" opens Material's
 * date range picker, from January 2025 to today; once picked, the button shows the dates.
 */
@Composable
fun RangeSwitch(range: TrendRange, onRange: (TrendRange) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val today = LocalDate.now()
    var picking by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val colors = ToggleButtonDefaults.colors(containerColor = cs.surfaceContainerHigh, contentColor = cs.onSurface, checkedContainerColor = cs.primary, checkedContentColor = cs.onPrimary)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        ToggleButton(
            checked = !range.custom, onCheckedChange = { onRange(TrendRange.LAST_14) }, modifier = Modifier.weight(1f).height(44.dp).semantics { role = Role.RadioButton },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(), colors = colors,
        ) { Text(stringResource(R.string.trend_last_days, TrendRange.LAST.toInt()), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        ToggleButton(
            checked = range.custom, onCheckedChange = { picking = true }, modifier = Modifier.weight(1f).height(44.dp).semantics { role = Role.RadioButton },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(), colors = colors,
        ) { Text(if (range.custom) range.label(today) else stringResource(R.string.trend_choose), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
    if (picking) DatesDialog(range, today, onDismiss = { picking = false }) { onRange(it); picking = false }
}

/** Material's date range picker in a dialog: any days from January 2025 (where Polso's history starts) to today. */
@Composable
private fun DatesDialog(range: TrendRange, today: LocalDate, onDismiss: () -> Unit, onPick: (TrendRange) -> Unit) {
    val zone = java.time.ZoneOffset.UTC
    fun millis(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    fun date(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val first = com.polso.core.History.START
    val state = androidx.compose.material3.rememberDateRangePickerState(
        initialSelectedStartDateMillis = millis(range.start(today)), initialSelectedEndDateMillis = millis(range.end(today)),
        yearRange = first.year..today.year,
        selectableDates = object : androidx.compose.material3.SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = date(utcTimeMillis).let { !it.isBefore(first) && !it.isAfter(today) }
            override fun isSelectableYear(year: Int) = year in first.year..today.year
        },
    )
    val start = state.selectedStartDateMillis?.let(::date)
    val end = (state.selectedEndDateMillis ?: state.selectedStartDateMillis)?.let(::date)
    androidx.compose.material3.DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { if (start != null && end != null) onPick(TrendRange(start, end)) }, enabled = start != null) { Text(stringResource(R.string.trend_show)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    ) {
        androidx.compose.material3.DateRangePicker(
            state, modifier = Modifier.weight(1f),
            title = { Text(stringResource(R.string.trend_choose), Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
        )
    }
}

/** Every trend for [range], worked out off the main thread. Null while it is being read. [days] only says when the data changed. */
@Composable
private fun rememberTrends(days: List<Day>, today: LocalDate, range: TrendRange): List<TrendView>? {
    val c = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val state = androidx.compose.runtime.produceState<List<TrendView>?>(null, days, today, range) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { TrendMath.all(c, range, today) }.getOrDefault(emptyList()) }
    }
    return state.value
}

@Composable
fun TrendsTab(days: List<Day>, today: LocalDate, range: TrendRange, onRange: (TrendRange) -> Unit, onSettings: () -> Unit, onOpen: (String) -> Unit) {
    val views = rememberTrends(days, today, range)
    Column(Modifier.fillMaxSize()) {
        TabHeader(stringResource(R.string.tab_trends), range.caption(LocalContext.current, today)) { AvatarButton(onSettings) }
        RangeSwitch(range, onRange, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (views == null) item(key = "loading") { Text(stringResource(R.string.trend_loading), fontSize = 13.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp)) }
            else if (views.isEmpty()) item(key = "empty") { Text(stringResource(R.string.trend_empty), fontSize = 13.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp)) }
            views?.groupBy { it.def.group }?.toSortedMap()?.forEach { (g, list) ->
                item(key = g.name) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(TrendText.group(LocalContext.current, g), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted, modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() })
                        Column(Modifier.clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            list.forEach { v -> TrendRow(v) { onOpen(v.def.id) } }
                        }
                    }
                }
            }
            if (!views.isNullOrEmpty()) item(key = "key") {
                Text(stringResource(R.string.trend_key), fontSize = 12.sp, lineHeight = 17.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}

@Composable
private fun TrendRow(v: TrendView, onClick: () -> Unit) {
    val m = v.def
    val ctx = LocalContext.current
    val title = TrendText.title(ctx, m); val unit = TrendText.unit(ctx, m)
    val delta = deltaText(v.delta)
    val cd = stringResource(R.string.trend_row_cd, title, v.avg?.let { m.format(it) } ?: stringResource(R.string.trend_no_data), unit, v.points.size, delta)
    Row(Modifier.fillMaxWidth().background(CardColor).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)
        .semantics(mergeDescendants = true) { contentDescription = cd },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 13.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f), maxLines = 2)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(v.avg?.let { m.format(it) } ?: "–", fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = 1)
                if (unit.isNotEmpty()) Text(" $unit", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Muted, maxLines = 1, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
        if (v.stages) StageBars(v, Modifier.width(104.dp).height(44.dp), small = true) else Sparkline(v, Modifier.width(104.dp).height(44.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { ToneChip(delta, v.tone) }
    }
}

/** One dot per point over a faint line, on the grey band of your normal. Pace: faster is up. */
@Composable
private fun Sparkline(v: TrendView, modifier: Modifier) {
    val band = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val color = toneLine(v.tone)
    Canvas(modifier) {
        val vals = v.points.map { it.value }
        if (vals.isEmpty()) return@Canvas
        val pad = 4.dp.toPx()
        val lo = (vals + listOfNotNull(v.low)).min(); val hi = (vals + listOfNotNull(v.high)).max()
        val invert = v.def.invert
        fun y(x: Double): Float { val f = ((x - lo) / (hi - lo).coerceAtLeast(1e-9)).toFloat(); return pad + (if (invert) f else 1f - f) * (size.height - 2 * pad) }
        fun x(i: Int) = if (vals.size < 2) size.width / 2 else pad + i * (size.width - 2 * pad) / (vals.size - 1)
        if (v.low != null && v.high != null) { val a = y(v.low); val b = y(v.high); drawRoundRect(band, Offset(0f, minOf(a, b)), Size(size.width, abs(a - b)), CornerRadius(4.dp.toPx())) }
        val path = Path().apply { vals.forEachIndexed { i, p -> if (i == 0) moveTo(x(i), y(p)) else lineTo(x(i), y(p)) } }
        drawPath(path, color.copy(alpha = 0.45f), style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
        val r = (if (vals.size > 40) 1.3.dp else 2.25.dp).toPx()
        vals.forEachIndexed { i, p -> drawCircle(color, r, Offset(x(i), y(p))) }
    }
}

/**
 * One stacked bar per night: deep at the bottom, then REM, light and time awake.
 * Bars sit on their date across the whole range, so a night without data is a gap.
 */
@Composable
private fun StageBars(v: TrendView, modifier: Modifier, small: Boolean, today: LocalDate = LocalDate.now()) {
    val todayWord = stringResource(R.string.day_today)
    val colors = StageColors
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val label = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Canvas(modifier) {
        val pts = v.points.filter { it.parts != null }
        if (pts.isEmpty()) return@Canvas
        val gutter = if (small) 0f else 30.dp.toPx(); val bottom = if (small) 0f else 20.dp.toPx(); val top = if (small) 2.dp.toPx() else 8.dp.toPx()
        val chartH = size.height - bottom - top
        val maxTotal = pts.maxOf { it.parts!!.sum() }.coerceAtLeast(60.0)
        val slots = v.days.toInt()
        val slotW = (size.width - gutter) / slots
        val barW = (slotW * 0.7f).coerceAtLeast(1f)
        val first = v.from
        if (!small) {
            // Hour lines, every 2 hours.
            var h = 2
            while (h * 60 <= maxTotal) {
                val y = top + chartH - (h * 60 / maxTotal).toFloat() * chartH
                drawLine(label.color.copy(alpha = 0.15f), Offset(gutter, y), Offset(size.width, y), 1.dp.toPx())
                drawText(measurer, "${h}h", Offset(0f, y - 7.dp.toPx()), label)
                h += 2
            }
        }
        pts.forEach { p ->
            val i = java.time.temporal.ChronoUnit.DAYS.between(first, p.date).toInt().coerceIn(0, slots - 1)
            val x = gutter + i * slotW + (slotW - barW) / 2
            var yb = top + chartH
            p.parts!!.forEachIndexed { k, minutes ->
                val h = (minutes / maxTotal).toFloat() * chartH
                if (h > 0) drawRect(colors[k], Offset(x, yb - h), Size(barW, h))
                yb -= h
            }
        }
        if (!small) {
            drawText(measurer, first.format(startFmt), Offset(gutter, size.height - 15.dp.toPx()), label)
            val t = measurer.measure(if (v.to == today) todayWord else v.to.format(startFmt), label)
            drawText(t, topLeft = Offset(size.width - t.size.width, size.height - 15.dp.toPx()))
        }
    }
}

/* ---------------- one trend, big ---------------- */

private val startFmt: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

@Composable
fun TrendDetailPage(id: String, days: List<Day>, today: LocalDate, range: TrendRange, onRange: (TrendRange) -> Unit, onBack: () -> Unit, onAsk: (String) -> Unit) {
    val metric = TrendCatalog.byId(id) ?: return
    val c = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val ctx = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val long = TrendText.long(ctx, metric); val unitWord = TrendText.unit(ctx, metric)
    val v = androidx.compose.runtime.produceState<TrendView?>(null, id, days, today, range) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { TrendMath.one(c, id, range, today) }.getOrNull() }
    }.value
    val vals = v?.points?.map { it.value }.orEmpty()
    val inNormal = if (v?.low != null && v.high != null) vals.count { it in v.low..v.high } else null
    val unit = if (unitWord.isEmpty() || unitWord.startsWith("/")) unitWord else " $unitWord"
    fun f(x: Double?) = x?.let { metric.format(it) + unit } ?: "–"
    val pace = metric.invert
    val stages = metric.kind == TrendCatalog.Kind.STAGES
    // The same back-arrow bar as every other page opened from a tab.
    CollapsingPage(long, onBack) { m ->
        LazyColumn(m, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = endPadding(16.dp)), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(key = "head") {
                Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(v?.avg?.let { metric.format(it) } ?: "–", fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
                        Text("  " + (if (unitWord.isEmpty()) stringResource(R.string.trend_average) else stringResource(R.string.trend_average_unit, unitWord)), fontSize = 15.sp, color = Muted, modifier = Modifier.weight(1f))
                        if (v != null) ToneChip(if (v.delta == "same" || v.delta == "–") deltaText(v.delta) else stringResource(R.string.trend_vs_before, v.delta), v.tone, big = true)
                    }
                    Text(TrendText.means(ctx, metric), fontSize = 13.sp, lineHeight = 18.sp, color = Muted)
                }
            }
            item(key = "range") { RangeSwitch(range, onRange) }
            item(key = "chart") {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(CardColor).padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val desc = stringResource(R.string.trend_chart_cd, long, vals.size, f(v?.avg), v?.delta?.let { deltaText(it) } ?: "")
                    if (v == null) Box(Modifier.fillMaxWidth().height(210.dp))
                    else if (stages) StageBars(v, Modifier.fillMaxWidth().height(210.dp).semantics { contentDescription = desc }, small = false, today = today)
                    else BigChart(v, Modifier.fillMaxWidth().height(210.dp).semantics { contentDescription = desc })
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (stages) StageNames.forEachIndexed { k, n -> Row(verticalAlignment = Alignment.CenterVertically) { Dot(StageColors[k]); Text("  $n", fontSize = 12.sp, color = Muted) } }
                        else {
                            Row(verticalAlignment = Alignment.CenterVertically) { Dot(toneLine(v?.tone ?: Tone.FLAT)); Text("  " + TrendText.point(ctx, metric.kind), fontSize = 12.sp, color = Muted) }
                            Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(14.dp, 8.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))); Text("  " + stringResource(R.string.trend_your_normal), fontSize = 12.sp, color = Muted) }
                            Row(verticalAlignment = Alignment.CenterVertically) { DashLegend(); Text("  " + stringResource(R.string.trend_avg_legend), fontSize = 12.sp, color = Muted) }
                        }
                    }
                }
            }
            item(key = "tiles") {
                val latest = v?.points?.lastOrNull()
                val hi = vals.maxOrNull(); val lo = vals.minOrNull()
                val tiles = if (stages && v != null) {
                    val parts = v.points.mapNotNull { it.parts }
                    StageNames.mapIndexed { k, n -> stringResource(R.string.trend_stage_avg, n) to (parts.map { it[k] }.takeIf { it.isNotEmpty() }?.average()?.let { a ->
                        val share = parts.sumOf { it[k] } / parts.sumOf { it[0] + it[1] + it[2] }.coerceAtLeast(1.0) * 100
                        if (k == 3) "${a.roundToInt()} min" else "${metric.format(a)} h · ${share.roundToInt()}%" } ?: "–") }
                } else listOf(
                    stringResource(if (latest?.date == today) R.string.day_today else R.string.trend_latest) to f(latest?.value),
                    stringResource(R.string.trend_in_normal, TrendText.points(ctx, metric.kind)) to (inNormal?.let { stringResource(R.string.trend_of, it, vals.size) } ?: "–"),
                    stringResource(if (pace) R.string.trend_slowest else R.string.trend_highest) to f(hi),
                    stringResource(if (pace) R.string.trend_fastest else R.string.trend_lowest) to f(lo),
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
                    .clickable(role = Role.Button) { onAsk(res.getString(R.string.trend_ask_q, long.lowercase(), range.words(ctx, today), f(v?.avg), v?.delta?.let { if (it == "same") res.getString(R.string.trend_same) else it } ?: "–")) }
                    .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ClaudePill()
                    Text(stringResource(R.string.trend_ask), fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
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
    val todayWord = stringResource(R.string.day_today)
    val noPeriod = stringResource(R.string.trend_no_period)
    val cs = MaterialTheme.colorScheme
    val color = toneLine(v.tone)
    val band = cs.onSurface.copy(alpha = 0.06f)
    val ink = cs.onSurfaceVariant
    val avgLine = cs.onSurface.copy(alpha = 0.35f)
    val ring = CardColor
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val label = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = 11.sp, color = ink)
    val m = v.def
    val today = LocalDate.now()
    val startLabel = v.from.format(startFmt)
    Canvas(modifier) {
        val vals = v.points.map { it.value }
        val gutter = 34.dp.toPx(); val bottom = 20.dp.toPx(); val top = 8.dp.toPx(); val right = 6.dp.toPx()
        val chartH = size.height - bottom - top
        if (vals.isEmpty()) {
            drawText(measurer, noPeriod, Offset(gutter, chartH / 2), label)
            return@Canvas
        }
        val span = ((vals + listOfNotNull(v.low, v.high)).max() - (vals + listOfNotNull(v.low, v.high)).min()).coerceAtLeast(1e-6)
        val lo = (vals + listOfNotNull(v.low)).min() - span * 0.15; val hi = (vals + listOfNotNull(v.high)).max() + span * 0.15
        val invert = m.invert
        fun y(x: Double): Float { val f = ((x - lo) / (hi - lo)).toFloat(); return top + (if (invert) f else 1f - f) * chartH }
        // Points spread by date over the whole range, so gaps (no run that day) show as gaps.
        val first = v.from
        val total = (v.days - 1).coerceAtLeast(1).toFloat()
        fun x(d: LocalDate) = gutter + java.time.temporal.ChronoUnit.DAYS.between(first, d).coerceIn(0, v.days - 1) / total * (size.width - gutter - right)
        if (v.low != null && v.high != null) {
            val a = y(v.high); val b = y(v.low)
            drawRoundRect(band, Offset(gutter, minOf(a, b)), Size(size.width - gutter, abs(b - a)), CornerRadius(6.dp.toPx()))
            drawText(measurer, m.format(v.high), Offset(0f, a - 7.dp.toPx()), label)
            drawText(measurer, m.format(v.low), Offset(0f, b - 7.dp.toPx()), label)
        }
        v.avg?.let { a -> val ya = y(a); drawLine(avgLine, Offset(gutter, ya), Offset(size.width, ya), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))) }
        val pts = v.points.map { Offset(x(it.date), y(it.value)) }
        // A long stretch without data (the WHOOP not worn, a break from running) is left open, not bridged by a line.
        val path = Path().apply { pts.forEachIndexed { i, p ->
            val gap = i > 0 && java.time.temporal.ChronoUnit.DAYS.between(v.points[i - 1].date, v.points[i].date) > 21
            if (i == 0 || gap) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        } }
        drawPath(path, color.copy(alpha = 0.4f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val r = (if (vals.size > 200) 1.3.dp else if (vals.size > 40) 2.dp else 3.5.dp).toPx()
        pts.forEach { drawCircle(color, r, it) }
        pts.last().let { drawCircle(ring, 6.dp.toPx(), it); drawCircle(color, 6.dp.toPx(), it, style = Stroke(3.dp.toPx())) }
        drawText(measurer, startLabel, Offset(gutter, size.height - 15.dp.toPx()), label)
        val t = measurer.measure(if (v.to == today) todayWord else v.to.format(startFmt), label)
        drawText(t, topLeft = Offset(size.width - t.size.width, size.height - 15.dp.toPx()))
    }
}
