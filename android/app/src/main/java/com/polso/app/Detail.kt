package com.polso.app

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/* ---------------- one metric: a big number, a chart you can scrub, and what it means ---------------- */

private enum class Period(val label: String, val days: Int, val weekly: Boolean) {
    D7("7D", 7, false), D14("14D", 14, false), D30("30D", 30, false), M3("3M", 91, true)
}

/** One bar: a day (or a week for 3M), its value, and the words for the bubble. */
private data class Point(val value: Double?, val bubble: String, val today: Boolean)

private val dayName = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

private fun points(m: Series, days: List<Day>, today: LocalDate, p: Period): List<Point> {
    fun on(d: LocalDate) = days.firstOrNull { it.date == d }?.let { m.of(it) }
    if (!p.weekly) return (p.days - 1 downTo 0).map { back ->
        val d = today.minusDays(back.toLong())
        Point(on(d), if (back == 0) "Today" else d.format(dayName), back == 0)
    }
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    return (12 downTo 0).map { w ->
        val start = monday.minusWeeks(w.toLong())
        val vals = (0..6).map { start.plusDays(it.toLong()) }.filter { !it.isAfter(today) }.mapNotNull { on(it) }
        Point(vals.takeIf { it.isNotEmpty() }?.average(), if (w == 0) "This week" else "Week of ${start.format(shortFmt)}", w == 0)
    }
}

/** A difference in the metric's own terms: "+47m", "−0:12 /km", "+1.2 bpm". */
private fun diffText(m: Series, d: Double): String {
    val sign = if (d >= 0) "+" else "−"
    val a = abs(d)
    return when (m) {
        Series.SLEEP, Series.DEEP_SLEEP -> a.roundToInt().let { if (it >= 60) "$sign${it / 60}h ${"%02d".format(it % 60)}m" else "$sign${it}m" }
        Series.PACE -> a.roundToInt().let { "$sign${it / 60}:${"%02d".format(it % 60)} /km" }
        Series.EFFICIENCY -> sign + "%.2f m/beat".format(Locale.ENGLISH, a)
        else -> sign + "%.1f".format(Locale.ENGLISH, a) + m.format(0.0).replace(Regex("[-0-9.,:]"), "").let { if (it.startsWith("%")) it else " ${it.trim()}" }.trimEnd()
    }
}

/** Short numbers for the chart's guide lines: "7h30", "5:30", "52", "14.8". */
private fun axisText(m: Series, v: Double): String = when (m) {
    Series.SLEEP, Series.DEEP_SLEEP -> v.roundToInt().let { if (it % 60 == 0) "${it / 60}h" else "${it / 60}h${"%02d".format(it % 60)}" }
    Series.PACE -> v.roundToInt().let { "${it / 60}:${"%02d".format(it % 60)}" }
    Series.EFFICIENCY -> "%.2f".format(Locale.ENGLISH, v)
    else -> if (v % 1.0 == 0.0) "${v.toInt()}" else "%.1f".format(Locale.ENGLISH, v)
}

/** A "nice" step for 2–3 guide lines: 1, 2 or 5 times a power of ten (half hours for sleep). */
private fun niceStep(m: Series, range: Double): Double {
    if (m.isDuration) return listOf(30.0, 60.0, 120.0).firstOrNull { range / it <= 3.5 } ?: 180.0
    if (m == Series.PACE) return listOf(15.0, 30.0, 60.0).firstOrNull { range / it <= 3.5 } ?: 120.0
    val raw = range / 3
    val mag = 10.0.pow(floor(log10(raw)))
    return listOf(1.0, 2.0, 5.0, 10.0).map { it * mag }.first { it >= raw }
}

@Composable
private fun heroBrush(s: Spot): Brush {
    val dark = isDark()
    val (a, b) = when (s) {
        Spot.BETTER -> if (dark) 0xFF0F3F2A to 0xFF15372D else 0xFFC9F1DB to 0xFFE0F5EC
        Spot.NORMAL -> if (dark) 0xFF15372D to 0xFF173A40 else 0xFFDDF4E8 to 0xFFE6F2F5
        Spot.WORSE -> if (dark) 0xFF3B2029 to 0xFF3D2A1C else 0xFFFDE1E6 to 0xFFFFEBDD
        Spot.LOOK -> if (dark) 0xFF3D321C to 0xFF3D2A1C else 0xFFFFF0D2 to 0xFFFFE8DA
        Spot.UNKNOWN -> if (dark) 0xFF1A1E1D to 0xFF232826 else 0xFFF0F2F1 to 0xFFEAEDEB
    }
    return Brush.linearGradient(listOf(Color(a), Color(b)))
}

@Composable
fun DetailScreen(m: Series, days: List<Day>, today: LocalDate, onBack: () -> Unit) {
    val context = LocalContext.current
    val n = remember(days) { m.normal(days, today) }
    var period by rememberSaveable { mutableStateOf(if (m == Series.PACE) Period.D30 else Period.D14) }
    val pts = remember(days, period) { points(m, days, today, period) }
    val latest = days.lastOrNull { m.of(it) != null }
    val v = latest?.let { m.of(it) }
    val s = spot(m, v, n)
    // The usual: the last 30 days before the latest one.
    val avg30 = days.filter { latest == null || it.date.isBefore(latest.date) }.takeLast(30).mapNotNull { m.of(it) }.takeIf { it.isNotEmpty() }?.average()
    val caption = remember(days) { CoachStore.day(context, today).note?.captions?.get(m.name) }
    var meansOpen by rememberSaveable { mutableStateOf(false) }

    CollapsingPage(m.title, onBack, actions = {
        // Where these numbers came from: WHOOP's own API, Health Connect, or both over this period.
        m.sources(days.filter { !it.date.isBefore(today.minusDays(30)) }).forEach { SourceChip(it); androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp)) }
        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
    }) { mod ->
    LazyColumn(mod.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, endPadding(32.dp)), verticalArrangement = Arrangement.spacedBy(12.dp)) {

        // The hero: today's number on the day's colour.
        item {
            val ink = MaterialTheme.colorScheme.onSurface
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(heroBrush(s)).padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (txt, col) = spotText(s, n)
                    Row(Modifier.clip(CircleShape).background(CardColor.copy(alpha = 0.8f)).padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(if (s == Spot.UNKNOWN) Muted else spotColor(s), CircleShape))
                        Text("  $txt", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = col)
                    }
                    if (latest != null) Text("  ${ago(latest.date, today)}", style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.6f))
                }
                Spacer(Modifier.height(10.dp))
                val big = v?.let { m.format(it) } ?: "No data"
                Text(buildAnnotatedString {
                    big.forEach { ch ->
                        if (ch.isDigit() || ch in ".,:") withStyle(SpanStyle(fontSize = 52.sp)) { append(ch) }
                        else withStyle(SpanStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold)) { append(ch) }
                    }
                }, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, lineHeight = 58.sp)
                n?.let { Text("Your normal ${m.format(it.low)} – ${m.format(it.high)}", style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = 0.65f)) }
                if (v != null && avg30 != null) {
                    val d = v - avg30
                    val good = m != Series.WEIGHT && abs(d) > 1e-6 && (if (m.lowerIsBetter) d < 0 else d > 0)
                    val bad = m != Series.WEIGHT && abs(d) > 1e-6 && !good
                    Text("vs your average: ${diffText(m, d)} ${if (d >= 0) "↑" else "↓"}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                        color = when { good -> GoodText; bad -> BadColor; else -> ink.copy(alpha = 0.65f) }, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }

        // Period pills.
        item {
            // Material 3 Expressive connected buttons: the chosen one fills and rounds fully, the others stay squarer.
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(androidx.compose.material3.ButtonGroupDefaults.ConnectedSpaceBetween)) {
                val cs = MaterialTheme.colorScheme
                Period.entries.forEachIndexed { i, p ->
                    val on = p == period
                    androidx.compose.material3.ToggleButton(
                        checked = on, onCheckedChange = { period = p },
                        modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                        shapes = when (i) {
                            0 -> androidx.compose.material3.ButtonGroupDefaults.connectedLeadingButtonShapes()
                            Period.entries.lastIndex -> androidx.compose.material3.ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> androidx.compose.material3.ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        colors = androidx.compose.material3.ToggleButtonDefaults.colors(
                            
                            containerColor = cs.surfaceContainerHigh, contentColor = Muted, checkedContainerColor = cs.primary, checkedContentColor = cs.onPrimary,
                        ),
                    ) {
                        Text(p.label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                    }
                }
            }
        }

        // The chart.
        item {
            Box14 {
                ScrubChart(pts, n, m, period)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, end = 40.dp)) {
                    val first = if (period.weekly) "13 weeks ago" else today.minusDays(period.days - 1L).format(shortFmt)
                    val mid = if (period.weekly) "7 weeks ago" else today.minusDays(period.days / 2L).format(shortFmt)
                    Text(first, style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.weight(1f))
                    Text(mid, style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Text(if (period.weekly) "this week" else "today", style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    @Composable fun dot(c: Color, t: String) = Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(c, CircleShape)); Text(" $t", style = MaterialTheme.typography.labelMedium, color = Muted)
                    }
                    dot(SoftGood, "normal"); dot(GoodColor, "better"); dot(BadColor, "worse")
                    if (m in farGoodIsOdd) dot(Warn, "worth a look")
                }
            }
        }

        // Three small tiles.
        item {
            val vals = pts.mapNotNull { it.value }
            val best = if (m.lowerIsBetter) vals.minOrNull() else vals.maxOrNull()
            val better = pts.count { spot(m, it.value, n) == Spot.BETTER }
            val inNormal = pts.count { spot(m, it.value, n) == Spot.NORMAL }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("Average", vals.takeIf { it.isNotEmpty() }?.average()?.let { m.format(it) } ?: "–", Modifier.weight(1f))
                if (m == Series.WEIGHT) Tile("Range", if (vals.isEmpty()) "–" else "${m.format(vals.min())}–${m.format(vals.max()).substringBefore(" ")}", Modifier.weight(1f))
                else Tile(if (m == Series.PACE) "Fastest" else if (m.lowerIsBetter) "Lowest" else "Best", best?.let { m.format(it) } ?: "–", Modifier.weight(1f))
                val word = if (period.weekly) "weeks" else "days"
                if (m == Series.WEIGHT) Tile("Normal $word", "$inNormal of ${vals.size}", Modifier.weight(1f))
                else Tile("Better $word", "$better of ${vals.size}", Modifier.weight(1f))
            }
        }

        // What the coach said about it today.
        caption?.let { c ->
            item {
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.tertiaryContainer).padding(16.dp)) {
                    Icon(SparkleIcon, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                    Column(Modifier.padding(start = 10.dp)) {
                        Text("What the coach says", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f))
                        Text(c, style = MaterialTheme.typography.bodyLarge, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
            }
        }

        // What it means, folded away until you want it.
        item {
            val turn by animateFloatAsState(if (meansOpen) 180f else 0f, label = "turn")
            ListGroup {
                Row(Modifier.fillMaxWidth().clickable { meansOpen = !meansOpen }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("What it means", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = if (meansOpen) "Close" else "Open", tint = Muted, modifier = Modifier.rotate(turn))
                }
                AnimatedVisibility(meansOpen) {
                    Text(m.means, style = MaterialTheme.typography.bodyLarge, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
                }
            }
        }
    }
    }
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(MaterialTheme.shapes.large).background(CardColor).padding(horizontal = 12.dp, vertical = 12.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, lineHeight = 19.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Capsule bars on your normal band, guide lines on the right, and a bubble that follows your finger. */
@Composable
private fun ScrubChart(pts: List<Point>, n: Normal?, m: Series, period: Period) {
    var sel by remember(pts) { mutableStateOf<Int?>(null) }
    val grow = remember(period) { Animatable(0f) }
    LaunchedEffect(period) { grow.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
    val measurer = rememberTextMeasurer()
    val cs = MaterialTheme.colorScheme
    val cols = pts.map { spotColor(spot(m, it.value, n)) }
    val words = pts.map { p -> p.bubble + " · " + (p.value?.let { m.format(it) + " · " + spotText(spot(m, it, n), n).first.lowercase() } ?: "no data") }
    val bandCol = GoodColor.copy(alpha = 0.12f)
    val bandText = GoodText
    val grid = cs.outlineVariant
    val label = Muted
    val dotCol = cs.outline.copy(alpha = 0.6f)
    val bubbleBg = cs.inverseSurface
    val bubbleInk = cs.inverseOnSurface
    val ink = cs.onSurface

    val present = pts.mapNotNull { it.value } + listOfNotNull(n?.low, n?.high)
    val span = ((present.maxOrNull() ?: 1.0) - (present.minOrNull() ?: 0.0)).coerceAtLeast(if (m.isDuration) 60.0 else 0.5)
    val hi = (present.maxOrNull() ?: 1.0) + span * 0.12
    val lo = ((present.minOrNull() ?: 0.0) - span * 0.45).coerceAtLeast(0.0)
    val step = niceStep(m, hi - lo)
    val guides = (ceil(lo / step).toInt()..floor(hi / step).toInt()).map { it * step }.takeLast(3)

    Canvas(
        // TalkBack reads the chart as a list of days: "26 Nov · 6h 41m · normal, 27 Nov · …".
        Modifier.fillMaxWidth().height(236.dp).semantics { contentDescription = "${m.title}, chart. " + words.joinToString(". ") }
            .pointerInput(pts) { detectTapGestures { o -> val w = size.width - 40.dp.toPx(); val i = (o.x / (w / pts.size)).toInt().coerceIn(0, pts.size - 1); sel = if (sel == i) null else i } }
            .pointerInput(pts) {
                val w = size.width - 40.dp.toPx()
                detectHorizontalDragGestures(onDragStart = { o -> sel = (o.x / (w / pts.size)).toInt().coerceIn(0, pts.size - 1) }) { change, _ ->
                    sel = (change.position.x / (w / pts.size)).toInt().coerceIn(0, pts.size - 1)
                }
            },
    ) {
        val top = 36.dp.toPx()          // room for the bubble and the Today label
        val gutter = 40.dp.toPx()       // room for the guide values on the right
        val w = size.width - gutter
        val h = size.height - top
        fun y(v: Double) = top + (h * (1 - (v - lo) / (hi - lo))).toFloat()

        // Guide lines with their values on the right.
        guides.forEach { g ->
            drawLine(grid, Offset(0f, y(g)), Offset(w, y(g)), strokeWidth = 1.dp.toPx())
            val t = measurer.measure(axisText(m, g), TextStyle(fontSize = 11.sp, color = label))
            drawText(t, topLeft = Offset(w + 8.dp.toPx(), y(g) - t.size.height / 2f))
        }
        // Your normal: a soft band with a small label.
        n?.let {
            drawRoundRect(bandCol, Offset(0f, y(it.high)), Size(w, y(it.low) - y(it.high)), CornerRadius(6.dp.toPx()))
            val t = measurer.measure("your normal", TextStyle(fontSize = 10.sp, color = bandText, fontWeight = FontWeight.SemiBold))
            drawText(t, topLeft = Offset(6.dp.toPx(), y(it.high) + 3.dp.toPx()))
        }
        val slot = w / pts.size
        val bw = (slot * 0.58f).coerceAtMost(26.dp.toPx())
        pts.forEachIndexed { i, p ->
            val cx = i * slot + slot / 2
            val v = p.value
            if (v == null) {
                drawCircle(dotCol, 2.5.dp.toPx(), Offset(cx, size.height - 3.dp.toPx()))
            } else {
                val full = size.height - y(v)
                val bh = (full * grow.value).coerceAtLeast(bw.coerceAtMost(full))
                val a = if (sel == null || sel == i) 1f else 0.35f
                drawRoundRect(cols[i].copy(alpha = a), Offset(cx - bw / 2, size.height - bh), Size(bw, bh), CornerRadius(bw / 2))
                if (p.today && sel == null) {
                    val t = measurer.measure(if (period.weekly) "This week" else "Today", TextStyle(fontSize = 11.sp, color = ink, fontWeight = FontWeight.SemiBold))
                    drawText(t, topLeft = Offset((cx - t.size.width / 2f).coerceIn(0f, w - t.size.width), size.height - bh - t.size.height - 4.dp.toPx()))
                }
            }
        }
        // The bubble: day, value and how it compares.
        sel?.let { i ->
            val t = measurer.measure(words[i], TextStyle(fontSize = 12.sp, color = bubbleInk, fontWeight = FontWeight.SemiBold))
            val pad = 8.dp.toPx()
            val bwid = t.size.width + pad * 2
            val cx = i * slot + slot / 2
            val left = (cx - bwid / 2).coerceIn(0f, size.width - bwid)
            drawLine(bubbleBg.copy(alpha = 0.35f), Offset(cx, top - 4.dp.toPx()), Offset(cx, size.height), strokeWidth = 1.dp.toPx())
            drawRoundRect(bubbleBg, Offset(left, 0f), Size(bwid, t.size.height + pad * 1.4f), CornerRadius(10.dp.toPx()))
            drawText(t, topLeft = Offset(left + pad, pad * 0.7f))
        }
    }
}
