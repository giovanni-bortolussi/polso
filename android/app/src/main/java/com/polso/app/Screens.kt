package com.polso.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/* ---------------- small shared pieces ---------------- */

internal val Warn = Color(0xFFD99A1E)
internal val WarnText @Composable get() = if (MaterialTheme.colorScheme.background.red < 0.5f) Color(0xFFF0C56B) else Color(0xFF845600)
internal val GoodText @Composable get() = if (MaterialTheme.colorScheme.background.red < 0.5f) Color(0xFF7FD59D) else Color(0xFF1F7A45)
internal val Muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val dayFmt = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
internal val shortFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)


internal fun ago(d: LocalDate, today: LocalDate): String = when (d) {
    today -> "Today"; today.minusDays(1) -> "Yesterday"
    else -> if (d.isAfter(today.minusDays(7))) d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH) else d.format(shortFmt)
}

internal fun pace(sec: Int) = "${sec / 60}:${"%02d".format(sec % 60)} /km"
@Composable
internal fun Section(text: String, right: String? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 10.dp)) {
        Text(text, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.weight(1f))
        right?.let { Text(it, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall, color = Muted) }
    }
}

@Composable
internal fun Box14(modifier: Modifier = Modifier, color: Color = CardColor, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(color)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(20.dp),
        content = content,
    )
}

/** One colour per app, so each source is easy to spot. */
fun sourceColor(app: String): Color = when (app) {
    "WHOOP" -> Color(0xFF8B7CF6)
    "Garmin" -> Color(0xFF2F8FE0)
    "Medito" -> Color(0xFFE58A2E)
    "Feelfit" -> Color(0xFFE0507F)
    "Google Fit", "Health Connect" -> Color(0xFF34A853)
    else -> Color(0xFF8A9590)
}

@Composable
internal fun SourceChip(text: String) {
    val c = sourceColor(text)
    val dark = MaterialTheme.colorScheme.background.red < 0.5f
    Text(
        text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
        color = if (dark) c else androidx.compose.ui.graphics.lerp(c, Color.Black, 0.25f),
        modifier = Modifier.background(c.copy(alpha = if (dark) 0.2f else 0.16f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/** Where one day sits against your normal, for the detail chart's colours and the words under the big number. */
internal enum class Spot { NORMAL, BETTER, WORSE, LOOK, UNKNOWN }

/** Sleep and breathing far past the "good" edge (more than one normal-width) can also mean something is off. */
internal val farGoodIsOdd = setOf(Series.SLEEP, Series.BREATHING)

internal fun spot(m: Series, v: Double?, n: Normal?): Spot {
    if (v == null || n == null) return Spot.UNKNOWN
    if (v in n.low..n.high || m == Series.WEIGHT) return Spot.NORMAL
    val better = if (m.lowerIsBetter) v < n.low else v > n.high
    if (!better) return Spot.WORSE
    val width = (n.high - n.low).coerceAtLeast(1e-6)
    val past = if (v < n.low) n.low - v else v - n.high
    return if (m in farGoodIsOdd && past > width) Spot.LOOK else Spot.BETTER
}

/** Soft green for "in your normal", the full green for "better than usual". */
internal val SoftGood @Composable get() = androidx.compose.ui.graphics.lerp(GoodColor, CardColor, 0.55f)

@Composable
internal fun spotColor(s: Spot): Color = when (s) {
    Spot.NORMAL -> SoftGood; Spot.BETTER -> GoodColor; Spot.WORSE -> BadColor; Spot.LOOK -> Warn; Spot.UNKNOWN -> MaterialTheme.colorScheme.outline
}

@Composable
internal fun spotText(s: Spot, n: Normal?): Pair<String, Color> = when {
    n == null -> "Learning your normal" to Muted
    s == Spot.NORMAL -> "In your normal" to GoodText
    s == Spot.BETTER -> "Better than usual" to GoodText
    s == Spot.WORSE -> "Worse than usual" to BadColor
    s == Spot.LOOK -> "Far from your usual, worth a look" to WarnText
    else -> "No data" to Muted
}

/* ---------------- first run ---------------- */

@Composable
fun MessageScreen(title: String, text: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(8.dp)); Text(text, color = Muted)
    }
}

@Composable
fun ConnectScreen(onConnect: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Polso", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(8.dp))
        Text("Polso reads what your watch and apps put into Health Connect, learns your normal, and tells you what it means. " +
            "Everything stays on this phone.", color = Muted)
        Spacer(Modifier.height(20.dp))
        Button(onClick = onConnect) { Text("Connect Health Connect") }
    }
}

/** Shown when Claude said the account has no credit left. */
@Composable
internal fun NoCreditBanner() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).background(Warn.copy(alpha = 0.18f), RoundedCornerShape(10.dp)).padding(10.dp),
    ) {
        Text("Your Claude credit has run out", fontWeight = FontWeight.Bold, color = WarnText)
        Text("Add credit in the Claude Console. The coach works again as soon as it is topped up.", style = MaterialTheme.typography.bodySmall)
        Text("Open Claude Console billing ›", color = WarnText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(6.dp)).clickable {
                runCatching {
                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://console.anthropic.com/settings/billing")))
                }
            })
    }
}

/* ---------------- Claude settings ---------------- */

/** Bars with an optional dashed goal line. Tap a bar to see its value; the last bar is drawn solid. */
@Composable
internal fun GoalBars(values: List<Double>, goal: Double?, colors: List<Color>, lineColor: Color, labels: List<String>) {
    val labelColor = Muted
    var sel by remember(values) { mutableStateOf<Int?>(null) }
    Canvas(Modifier.fillMaxWidth().height(110.dp).padding(vertical = 8.dp).pointerInput(values) {
        detectTapGestures { o -> val i = (o.x / (size.width.toFloat() / values.size.coerceAtLeast(1))).toInt().coerceIn(0, values.size - 1); sel = if (sel == i) null else i }
    }) {
        val maxV = (listOfNotNull(values.maxOrNull(), goal).maxOrNull() ?: 1.0).coerceAtLeast(0.001) * 1.15
        val minV = if (goal != null && values.all { it > 0 }) (listOfNotNull(values.minOrNull(), goal).min() * 0.85) else 0.0
        fun y(v: Double) = (size.height * (1 - (v - minV) / (maxV - minV))).toFloat()
        val n = values.size.coerceAtLeast(1); val slot = size.width / n; val w = slot * 0.6f
        values.forEachIndexed { i, v ->
            val top = y(v).coerceAtMost(size.height - 2f)
            val alpha = when { sel == i -> 1f; sel != null -> 0.3f; i == values.size - 1 -> 1f; else -> 0.5f }
            drawRoundRect(colors[i].copy(alpha = alpha), Offset(i * slot + (slot - w) / 2, top), Size(w, size.height - top), CornerRadius(4.dp.toPx()))
        }
        goal?.let {
            val gy = y(it)
            drawLine(lineColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.5.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 9f)))
        }
        drawLine(labelColor.copy(alpha = 0.3f), Offset(0f, size.height), Offset(size.width, size.height), 1f)
    }
    Text(sel?.let { labels.getOrNull(it) } ?: "Tap a bar to see its value", style = MaterialTheme.typography.bodySmall,
        fontWeight = if (sel != null) FontWeight.Bold else FontWeight.Normal, color = if (sel != null) MaterialTheme.colorScheme.onSurface else Muted)
}

/** A Material 3 filter chip; [dot] shows the source's colour. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun Chip(text: String, on: Boolean, dot: Color? = null, onClick: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = on, onClick = onClick, label = { Text(text, fontWeight = FontWeight.SemiBold) },
        leadingIcon = dot?.let { c -> { Box(Modifier.size(8.dp).background(c, CircleShape)) } },
        shape = RoundedCornerShape(50),
    )
}
