package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.stringResource

import com.polso.ui.*

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polso.core.ChartData
import com.polso.core.ChartSeries
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** How a chart value is written: a pace as m:ss, minutes as h:mm, anything else as a short number. */
fun chartValue(v: Double, format: String): String = when (format) {
    "pace" -> { val s = v.roundToLong(); "${s / 60}:${"%02d".format(s % 60)}" }
    "duration" -> { val m = v.roundToLong(); "${m / 60}:${"%02d".format(m % 60)}" }
    else -> if (abs(v) >= 100 || v == Math.rint(v)) v.roundToLong().toString() else "%.1f".format(Locale.ENGLISH, v)
}

/** The unit written after a value: the series' own, or the usual one for a pace or a duration. */
private fun unitOf(s: ChartSeries) = when {
    s.unit.isNotBlank() -> s.unit
    s.format == "pace" -> "/km"
    s.format == "duration" -> "h"
    else -> ""
}

@Composable
private fun seriesColors(): List<Color> = if (isDark()) listOf(Color(0xFF8FB4FF), Color(0xFFFFB37A), Color(0xFF6FD69A))
else listOf(Color(0xFF2F62C9), Color(0xFFD9692E), Color(0xFF1E9457))

/**
 * A chart the coach drew, in Polso's own style: a title, one row per series with its lowest and highest value,
 * the drawing, and the first and last label of the horizontal axis.
 * Series with different units each use the full height (their own scale); for a pace, faster is drawn higher.
 */
@Composable
fun ChartView(c: ChartData, modifier: Modifier = Modifier) {
    val colors = seriesColors()
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val series = c.series.take(colors.size)
    // One scale for all series when they share a unit; otherwise each its own.
    val shared = series.map { unitOf(it) + "/" + it.format }.distinct().size == 1
    val all = series.flatMap { it.values.filterNotNull() }
    val noValues = stringResource(R.string.chart_no_values)
    val fromTo = stringResource(R.string.chart_from_to)
    val said = c.title + ". " + series.joinToString(". ") { s ->
        val v = s.values.filterNotNull()
        if (v.isEmpty()) "${s.label}: $noValues" else "${s.label}: " + fromTo.format(chartValue(v.first(), s.format), chartValue(v.last(), s.format)) + " ${unitOf(s)}"
    }
    Column(modifier.fillMaxWidth().semantics { contentDescription = said }) {
        Text(c.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        series.forEachIndexed { i, s ->
            val v = s.values.filterNotNull()
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(colors[i], CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(s.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (v.isNotEmpty()) Text("${chartValue(v.min(), s.format)} to ${chartValue(v.max(), s.format)} ${unitOf(s)}".trim(), style = MaterialTheme.typography.labelMedium, color = Muted)
            }
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(130.dp)) {
            if (all.isEmpty() || c.x.isEmpty()) return@Canvas
            val n = c.x.size
            (0..2).forEach { g -> val y = size.height * g / 2f; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) }
            if (c.kind == "bars") {
                val slot = size.width / n
                val gap = (slot * 0.18f).coerceAtMost(4.dp.toPx())
                val w = ((slot - gap) / series.size).coerceAtLeast(1f)
                series.forEachIndexed { i, s ->
                    val top = (if (shared) all.max() else s.values.filterNotNull().maxOrNull() ?: 0.0).coerceAtLeast(0.000001)
                    s.values.take(n).forEachIndexed { k, v ->
                        if (v == null || v <= 0) return@forEachIndexed
                        val h = (size.height * (v / top)).toFloat().coerceIn(1.dp.toPx(), size.height)
                        drawRoundRect(colors[i], Offset(k * slot + gap / 2 + i * w, size.height - h), Size(w, h), CornerRadius(minOf(w / 2, 3.dp.toPx())))
                    }
                }
            } else {
                val pad = 5.dp.toPx()
                series.forEachIndexed { i, s ->
                    val own = if (shared) all else s.values.filterNotNull()
                    if (own.isEmpty()) return@forEachIndexed
                    val lo = own.min(); val span = (own.max() - lo).coerceAtLeast(0.000001)
                    fun x(k: Int) = if (n < 2) size.width / 2 else size.width * k / (n - 1)
                    fun y(v: Double): Float { var t = (v - lo) / span; if (s.format == "pace") t = 1 - t; return (pad + (size.height - 2 * pad) * (1 - t)).toFloat() }
                    // A line is broken where a value is missing, never drawn across the hole.
                    val path = Path()
                    var open = false; var points = 0; var last: Offset? = null
                    s.values.take(n).forEachIndexed { k, v ->
                        if (v == null) { open = false; return@forEachIndexed }
                        val p = Offset(x(k), y(v))
                        if (open) path.lineTo(p.x, p.y) else path.moveTo(p.x, p.y)
                        open = true; points++; last = p
                    }
                    drawPath(path, colors[i], style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    // Few points: mark each one, so a single value between holes is still seen.
                    if (points <= 31) s.values.take(n).forEachIndexed { k, v -> if (v != null) drawCircle(colors[i], 2.6.dp.toPx(), Offset(x(k), y(v))) }
                    else last?.let { drawCircle(colors[i], 3.5.dp.toPx(), it) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(c.x.firstOrNull().orEmpty(), style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.weight(1f))
            if (c.x.size > 1) Text(c.x.last(), style = MaterialTheme.typography.labelSmall, color = Muted)
        }
        if (series.any { it.format == "pace" } && c.kind != "bars") Text(stringResource(R.string.chart_pace_note), style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(top = 2.dp))
        c.note?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(top = 2.dp)) }
    }
}
