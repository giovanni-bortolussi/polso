package com.polso.app

import com.polso.ui.*
import com.polso.feature.polso.R

import androidx.core.content.edit
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.LocalSize
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Dp
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.fillMaxHeight
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.glance.color.ColorProvider as DayNight
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/* ---------------- what the widget shows, saved by the app ---------------- */

/**
 * One of last night's numbers on the widget: [kind] (sleep, hrv, heart, breath), its words ("6h10↓"), and good, bad or flat against your normal.
 * [week] is the last 7 nights, oldest first (null: no number that night), and [low]..[high] your normal, for the small line beside it.
 */
data class WidgetChip(
    val kind: String, val text: String, val tone: String,
    val week: List<Double?> = emptyList(), val low: Double? = null, val high: Double? = null,
)

/**
 * A small copy of what the widget needs, written by the app each time it reads the data.
 * [recovery] is WHOOP's recovery for the last 7 days, oldest first, the last one today (null: no score that day).
 * Only numbers: no plan and nothing written by the coach (Giovanni's choice, 6 Dec 2026).
 */
data class WidgetSnapshot(val recovery: List<Int?>, val days: List<String>, val chips: List<WidgetChip>)

object WidgetData {
    private const val PREFS = "polso_widget"
    private const val KEY = "snap7"

    /** Last night against your normal: the number, an arrow when it moved, green or red when that is good or bad. */
    private fun chip(s: Series, night: Day, days: List<Day>, week: List<Day?>, kind: String, text: (Double) -> String): WidgetChip? {
        val v = s.of(night) ?: return null
        val n = s.normal(days, night.date)
        val sp = spot(s, v, n)
        val up = sp == Spot.BETTER && !s.lowerIsBetter || sp == Spot.WORSE && s.lowerIsBetter || sp == Spot.LOOK && !s.lowerIsBetter
        val arrow = when (sp) { Spot.BETTER, Spot.WORSE, Spot.LOOK -> if (up) "↑" else "↓"; else -> "" }
        return WidgetChip(kind, text(v) + arrow, when (sp) { Spot.BETTER -> "good"; Spot.WORSE -> "bad"; else -> "flat" },
            week.map { d -> d?.let { s.of(it) } }, n?.low, n?.high)
    }

    fun build(days: List<Day>, today: LocalDate): WidgetSnapshot {
        val byDate = days.associateBy { it.date }
        val week = (6 downTo 0).map { today.minusDays(it.toLong()) }
        // Last night belongs to today; if today has no night yet, the latest one.
        val night = days.lastOrNull { it.date == today && (it.sleepMin != null || it.hrv != null) } ?: days.lastOrNull { it.sleepMin != null || it.hrv != null }
        // The small lines end on the night shown, so they always agree with the number beside them.
        val nights = night?.let { n -> (6 downTo 0).map { byDate[n.date.minusDays(it.toLong())] } }.orEmpty()
        val chips = if (night == null) emptyList() else listOfNotNull(
            chip(Series.SLEEP, night, days, nights, "sleep") { v -> v.roundToInt().let { "${it / 60}h${"%02d".format(it % 60)}" } },
            chip(Series.HRV, night, days, nights, "hrv") { v -> "${v.roundToInt()}" },
            chip(Series.RESTING_HR, night, days, nights, "heart") { v -> "${v.roundToInt()}" },
            chip(Series.BREATHING, night, days, nights, "breath") { v -> "%.1f".format(Locale.getDefault(), v) },
        )
        return WidgetSnapshot(
            week.map { byDate[it]?.recovery }, week.map { it.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()) }, chips,
        )
    }

    /** Stores the snapshot; returns false when it is the same as the one already stored. */
    fun save(c: Context, s: WidgetSnapshot): Boolean {
        val o = JSONObject().put("rec", JSONArray(s.recovery.map { it ?: JSONObject.NULL })).put("days", JSONArray(s.days))
            .put("chips", JSONArray(s.chips.map { ch ->
                JSONObject().put("k", ch.kind).put("t", ch.text).put("tone", ch.tone)
                    .put("w", JSONArray(ch.week.map { it ?: JSONObject.NULL }))
                    .also { o -> ch.low?.let { o.put("lo", it) }; ch.high?.let { o.put("hi", it) } }
            }))
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val json = o.toString()
        if (prefs.getString(KEY, null) == json) return false
        prefs.edit { putString(KEY, json) }
        return true
    }

    fun load(c: Context): WidgetSnapshot? {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val r = o.getJSONArray("rec"); val d = o.optJSONArray("days") ?: JSONArray(); val ch = o.optJSONArray("chips") ?: JSONArray()
            WidgetSnapshot((0 until r.length()).map { if (r.isNull(it)) null else r.getInt(it) }, (0 until d.length()).map { d.getString(it) },
                (0 until ch.length()).map { ch.getJSONObject(it) }.map { j ->
                    val w = j.optJSONArray("w") ?: JSONArray()
                    WidgetChip(j.optString("k"), j.getString("t"), j.getString("tone"),
                        (0 until w.length()).map { if (w.isNull(it)) null else w.getDouble(it) },
                        if (j.has("lo")) j.getDouble("lo") else null, if (j.has("hi")) j.getDouble("hi") else null)
                })
        }.getOrNull()
    }

    /**
     * Saves the snapshot and redraws every Polso widget on the home screen, but only when something on it changed.
     * Polso refreshes every time it comes back to the screen; redrawing an unchanged widget then made it blink
     * while the launcher was animating the app back into it.
     */
    suspend fun refresh(c: Context, days: List<Day>, today: LocalDate, force: Boolean = false) {
        if (save(c, build(days, today)) || force) quietly { redraw(c) }
    }

    /** The key the widget watches: bumping it makes an open Glance session draw again, so it reads the new snapshot. */
    val VERSION = androidx.datastore.preferences.core.longPreferencesKey("v")

    private suspend fun redraw(c: Context) {
        val widget = PolsoWidget()
        androidx.glance.appwidget.GlanceAppWidgetManager(c).getGlanceIds(PolsoWidget::class.java).forEach { id ->
            androidx.glance.appwidget.state.updateAppWidgetState(c, id) { it[VERSION] = System.currentTimeMillis() }
            widget.update(c, id)
        }
    }

    /**
     * Android 15+: gives the widget picker a live preview of Polso's widget. The system limits how often this may be called,
     * so it runs once per installed version.
     */
    suspend fun publishPreview(c: Context) {
        val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode }.getOrDefault(0L)
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong("previewFor", -1L) == version) return
        runCatching { androidx.glance.appwidget.GlanceAppWidgetManager(c).setWidgetPreviews(PolsoWidgetReceiver::class) }
            .onSuccess { if (it == androidx.glance.appwidget.GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) prefs.edit { putLong("previewFor", version) } }
    }
}

/* ---------------- the widget: recovery for the week, and last night's numbers with their last 7 nights ---------------- */

class PolsoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PolsoWidget()
}

/** Only the colours that carry meaning are fixed: green 67% and up, grey in between, red 33% and below. */
private val WGood = DayNight(Color(0xFF1E9457), Color(0xFF6FD69A))
private val WGoodInk = DayNight(Color(0xFF1F7A45), Color(0xFF7FD59D))
private val WMid = DayNight(Color(0xFFA7B0AC), Color(0xFF6B7470))
private val WBad = DayNight(Color(0xFFC4314B), Color(0xFFFF8A9B))
private val WBadInk = DayNight(Color(0xFFA12A3E), Color(0xFFFF8A9B))
private val WChipGood = DayNight(Color(0xFFDDF2E5), Color(0xFF1F3D2E))
private val WChipBad = DayNight(Color(0xFFFBE3E7), Color(0xFF45222A))

/** The sizes the widget draws for: 4 × 1 (one line), 3 × 2 (two numbers) and 4 × 2, the default (all four). */
private val ROW = DpSize(200.dp, 50.dp)
private val MEDIUM = DpSize(170.dp, 105.dp)
private val LARGE = DpSize(320.dp, 105.dp)

/** The small line beside a tile's number, and the room the name and number need next to it (at normal text size). */
private const val SPARK_W = 36f
private const val TILE_TEXT_MIN = 52f

/**
 * The last 7 nights as a small line, drawn in white so the widget can tint it: your normal as a faint band, the nights as a line,
 * and a dot on the last one. Null when fewer than two nights have a number.
 */
fun sparkline(week: List<Double?>, low: Double?, high: Double?, wPx: Int = 108, hPx: Int = 60): android.graphics.Bitmap? {
    val pts = week.withIndex().filter { it.value != null }
    if (pts.size < 2) return null
    val all = pts.map { it.value!! } + listOfNotNull(low, high)
    var mn = all.min(); var mx = all.max()
    if (mx - mn < 1e-6) { mn -= 1; mx += 1 }
    val pad = hPx * 0.12f
    fun y(v: Double) = (hPx - pad - (v - mn) / (mx - mn) * (hPx - 2 * pad)).toFloat()
    val dot = hPx * 0.09f
    fun x(i: Int) = dot + i * (wPx - 2 * dot) / (week.size - 1).coerceAtLeast(1)
    val bmp = androidx.core.graphics.createBitmap(wPx, hPx)
    val cv = android.graphics.Canvas(bmp)
    if (low != null && high != null) {
        val band = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x2EFFFFFF }
        cv.drawRoundRect(0f, y(high), wPx.toFloat(), y(low).coerceAtLeast(y(high) + 2f), hPx * 0.08f, hPx * 0.08f, band)
    }
    val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE; style = android.graphics.Paint.Style.STROKE
        strokeWidth = hPx * 0.07f; strokeJoin = android.graphics.Paint.Join.ROUND; strokeCap = android.graphics.Paint.Cap.ROUND
    }
    val path = android.graphics.Path()
    pts.forEachIndexed { k, p -> if (k == 0) path.moveTo(x(p.index), y(p.value!!)) else path.lineTo(x(p.index), y(p.value!!)) }
    cv.drawPath(path, line)
    val last = pts.last()
    cv.drawCircle(x(last.index), y(last.value!!), dot, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
    return bmp
}

class PolsoWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(setOf(ROW, MEDIUM, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            // Read again whenever the app bumps the version (see WidgetData.redraw).
            val v = androidx.glance.currentState(WidgetData.VERSION)
            val snap = androidx.compose.runtime.remember(v) { WidgetData.load(context) }
            Themed { Content(snap) }
        }
    }

    /** What the widget picker shows (Android 15+): the real widget with sample numbers, in the phone's own colours. */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { Themed { Content(PREVIEW) } }
    }

    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        // Wallpaper colours (Glance's default), like the Ritmo widget beside it.
        GlanceTheme(content = content)
    }

    @Composable
    private fun Content(s: WidgetSnapshot?) {
        val c = GlanceTheme.colors
        val size = LocalSize.current
        val oneRow = size.height < MEDIUM.height
        Box(
            GlanceModifier.fillMaxSize().appWidgetBackground().background(c.widgetBackground).cornerRadius(android.R.dimen.system_app_widget_background_radius)
                .padding(horizontal = 16.dp, vertical = if (oneRow) (if (size.height < 60.dp) 4.dp else 8.dp) else 14.dp)
                .clickable(actionStartActivity(android.content.ComponentName(androidx.glance.LocalContext.current, MAIN_SCREEN), actionParametersOf(ActionParameters.Key<String>("tab") to "SCHEDULE"))),
            contentAlignment = Alignment.CenterStart,
        ) {
            when {
                oneRow -> OneRow(s, size)
                size.width < 240.dp -> Narrow(s, size)
                else -> TwoRows(s, size)
            }
        }
    }

    /**
     * 4 × 1: today's recovery and the week's bars, then last night's numbers, small, as many as fit
     * (one line, or two lines of two when the widget is a little taller).
     */
    @Composable
    private fun OneRow(s: WidgetSnapshot?, size: DpSize) {
        val today = s?.recovery?.lastOrNull()
        val tall = size.height >= 64.dp
        val room = size.width.value - 32f - 56f - 10f - 70f - 14f
        val perRow = (room / 56f).toInt().coerceIn(1, 4)
        val chips = s?.chips.orEmpty().take(if (tall) (perRow * 2).coerceAtMost(4) else perRow)
        val cols = if (tall && chips.size > perRow || tall && chips.size == 4) 2 else chips.size.coerceAtLeast(1)
        Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            // A very flat widget (about 56 dp) has room for a 20 sp number, not 24.
            Text(today?.let { "$it%" } ?: "–", maxLines = 1, style = TextStyle(color = ink(today), fontSize = if (size.height < 60.dp) 20.sp else 24.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.width(10.dp))
            Bars(s, GlanceModifier.width(70.dp), maxBar = if (tall) 34f else 22f, initials = false)
            Spacer(GlanceModifier.width(14.dp))
            if (s == null) Text(androidx.glance.LocalContext.current.getString(R.string.widget_open_once), maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.Medium))
            else Column(GlanceModifier.defaultWeight()) {
                chips.chunked(cols).forEachIndexed { i, line ->
                    if (i > 0) Spacer(GlanceModifier.height(4.dp))
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        line.forEach { ch -> Mini(ch, GlanceModifier.defaultWeight()) }
                    }
                }
            }
        }
    }

    /** 2 × 2 and other narrow sizes: recovery, the week's bars across, and sleep and HRV small underneath. */
    @Composable
    private fun Narrow(s: WidgetSnapshot?, size: DpSize) {
        val today = s?.recovery?.lastOrNull()
        val c = GlanceTheme.colors
        val inner = size.height.value - 28f
        val barMax = (inner - 16f - 28f * 1.35f - 18f - 8f - 20f).coerceIn(14f, 60f)
        Column(GlanceModifier.fillMaxSize()) {
            Text(androidx.glance.LocalContext.current.getString(R.string.w_recovery), maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 10.sp, fontWeight = FontWeight.Bold))
            Text(today?.let { "$it%" } ?: "–", maxLines = 1, style = TextStyle(color = ink(today), fontSize = 28.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.defaultWeight())
            Bars(s, GlanceModifier.fillMaxWidth(), maxBar = barMax, initials = true)
            Spacer(GlanceModifier.height(8.dp))
            if (s == null) Text(androidx.glance.LocalContext.current.getString(R.string.widget_open_once), maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.Medium))
            else Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                s.chips.filter { it.kind == "sleep" || it.kind == "hrv" }.forEach { Mini(it, GlanceModifier.defaultWeight()) }
            }
        }
    }

    /** "☾ 7h35" on one line, coloured by good or bad. */
    @Composable
    private fun Mini(ch: WidgetChip, modifier: GlanceModifier) {
        val ink = toneInk(ch.tone, GlanceTheme.colors.onSurface)
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(icon(ch.kind)), contentDescription = null, modifier = GlanceModifier.size(11.dp), colorFilter = ColorFilter.tint(ink))
            Spacer(GlanceModifier.width(4.dp))
            Text(ch.text.replace("↑", " ↑").replace("↓", " ↓"), maxLines = 1, style = TextStyle(color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        }
    }

    /**
     * 4 × 2 and 3 × 2, filled edge to edge: on the left, recovery and the week's bars; on the right, last night's numbers as tiles,
     * each with its last 7 nights as a small line against your normal (4 tiles on 4 × 2, sleep and HRV on 3 × 2).
     * Heights are worked out from the widget's own size, so nothing floats.
     */
    @Composable
    private fun TwoRows(s: WidgetSnapshot?, size: DpSize) {
        val today = s?.recovery?.lastOrNull()
        val c = GlanceTheme.colors
        val wide = size.width >= LARGE.width
        val inner = size.height.value - 28f
        val left = if (wide) 96f else 88f
        val gapW = if (wide) 12f else 10f
        val rightW = size.width.value - 32f - left - gapW
        val cols = if (wide) 2 else 1
        val shown = s?.chips.orEmpty().filter { wide || it.kind == "sleep" || it.kind == "hrv" }
        val rows = ((shown.size + cols - 1) / cols).coerceAtLeast(1)
        val tileH = (inner - 6f * (rows - 1)) / rows
        val tileW = (rightW - 6f * (cols - 1)) / cols
        val fontScale = androidx.glance.LocalContext.current.resources.configuration.fontScale
        val valueSp = ((tileH - 8f - 14f) / 1.3f).coerceIn(11f, if (wide) 15f else 16f)
        // The line goes beside the number only when the name and number still have their room; with large text they need more.
        val spark = tileW - 18f - SPARK_W - 4f >= TILE_TEXT_MIN * fontScale
        val recSp = if (wide) 34f else 28f
        // What is left under the recovery number for the bars and their day initials.
        // (label about 16 dp, the number about 1.35 × its size, the initials about 18 dp with their gap).
        // Text grows with the phone's text size, so its share grows with it.
        val barMax = (inner - 6f - (16f + recSp * 1.5f + 18f) * fontScale).coerceIn(14f, 90f)
        Row(GlanceModifier.fillMaxSize()) {
            Column(GlanceModifier.width(left.dp).fillMaxHeight()) {
                Text(androidx.glance.LocalContext.current.getString(R.string.w_recovery), maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 10.sp, fontWeight = FontWeight.Bold))
                Text(today?.let { "$it%" } ?: "–", maxLines = 1, style = TextStyle(color = ink(today), fontSize = recSp.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.defaultWeight())
                Bars(s, GlanceModifier.fillMaxWidth(), maxBar = barMax, initials = true)
            }
            Spacer(GlanceModifier.width(gapW.dp))
            Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                if (s == null) Text(androidx.glance.LocalContext.current.getString(R.string.widget_open_once), maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.Medium))
                shown.chunked(cols).forEachIndexed { i, line ->
                    if (i > 0) Spacer(GlanceModifier.height(6.dp))
                    Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                        line.forEachIndexed { j, ch ->
                            if (j > 0) Spacer(GlanceModifier.width(6.dp))
                            Tile(ch, valueSp, spark = spark, GlanceModifier.defaultWeight().fillMaxHeight())
                        }
                    }
                }
            }
        }
    }

    /**
     * One of last night's numbers as a tile: the name and icon small, the value large, coloured by good or bad,
     * and on the right its last 7 nights as a line, with your normal as a faint band.
     */
    @Composable
    private fun Tile(ch: WidgetChip, valueSp: Float, spark: Boolean, modifier: GlanceModifier) {
        val c = GlanceTheme.colors
        val ink = toneInk(ch.tone, c.onSecondaryContainer)
        val name = androidx.glance.LocalContext.current.getString(when (ch.kind) { "heart" -> R.string.widget_rhr; "breath" -> if (spark) R.string.widget_breath else R.string.widget_breathing; "hrv" -> R.string.widget_hrv; else -> R.string.widget_sleep })
        val line = if (spark) sparkline(ch.week, ch.low, ch.high) else null
        Box(modifier.background(when (ch.tone) { "good" -> WChipGood; "bad" -> WChipBad; else -> c.secondaryContainer })
            .cornerRadius(14.dp).padding(start = 10.dp, end = 8.dp, top = 3.dp, bottom = 3.dp), contentAlignment = Alignment.CenterStart) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(ImageProvider(icon(ch.kind)), contentDescription = null, modifier = GlanceModifier.size(10.dp), colorFilter = ColorFilter.tint(ink))
                        Spacer(GlanceModifier.width(4.dp))
                        Text(name, maxLines = 1, style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, color = ink))
                    }
                    Text(ch.text.replace("↑", " ↑").replace("↓", " ↓"), maxLines = 1,
                        style = TextStyle(fontSize = valueSp.sp, fontWeight = FontWeight.Bold, color = ink))
                }
                if (line != null) {
                    Spacer(GlanceModifier.width(4.dp))
                    Image(ImageProvider(line), contentDescription = null, modifier = GlanceModifier.size(SPARK_W.dp, 20.dp),
                        contentScale = androidx.glance.layout.ContentScale.Fit, colorFilter = ColorFilter.tint(ink))
                }
            }
        }
    }

    private fun icon(kind: String) = when (kind) { "heart" -> R.drawable.ic_w_heart; "breath" -> R.drawable.ic_w_breath; "hrv" -> R.drawable.ic_w_hrv; else -> R.drawable.ic_w_sleep }

    private fun toneInk(tone: String, flat: ColorProvider): ColorProvider = when (tone) { "good" -> WGoodInk; "bad" -> WBadInk; else -> flat }

    @Composable
    private fun ink(v: Int?): ColorProvider = when { v == null -> GlanceTheme.colors.onSurfaceVariant; v >= 67 -> WGoodInk; v <= 33 -> WBadInk; else -> GlanceTheme.colors.onSurface }

    /** The last 7 days of recovery as small bars, green 67+, grey in between, red 33 and below, with the days' initials under them. */
    @Composable
    private fun Bars(s: WidgetSnapshot?, modifier: GlanceModifier, maxBar: Float, initials: Boolean) {
        val c = GlanceTheme.colors
        fun bar(v: Int) = when { v >= 67 -> WGood; v <= 33 -> WBad; else -> WMid }
        Column(modifier) {
            Row(GlanceModifier.fillMaxWidth().height(maxBar.dp), verticalAlignment = Alignment.Bottom) {
                // No spacers between bars: a Glance row shows at most 10 children. Each bar keeps a little room on its sides instead.
                (s?.recovery ?: List(7) { null }).forEach { v ->
                    Box(GlanceModifier.defaultWeight().padding(horizontal = 1.5.dp)) {
                        Box(GlanceModifier.fillMaxWidth().height(((v ?: 4) * maxBar / 100f).coerceAtLeast(3f).dp).cornerRadius(3.dp)
                            .background(if (v == null) c.surfaceVariant else bar(v))) {}
                    }
                }
            }
            if (initials) {
                Spacer(GlanceModifier.height(2.dp))
                Row(GlanceModifier.fillMaxWidth()) {
                    (s?.days ?: emptyList()).forEachIndexed { i, d ->
                        Text(d, maxLines = 1, modifier = GlanceModifier.defaultWeight(),
                            style = TextStyle(color = c.onSurfaceVariant, fontSize = 9.sp, fontWeight = if (i == 6) FontWeight.Bold else FontWeight.Normal, textAlign = androidx.glance.text.TextAlign.Center))
                    }
                }
            }
        }
    }

    companion object {
        /** Sample numbers for the widget picker. */
        private val PREVIEW = WidgetSnapshot(listOf(62, 74, 71, 45, 80, 66, 78), listOf("S", "M", "T", "W", "T", "F", "S"),
            listOf(
                WidgetChip("sleep", "7h35", "flat", listOf(408.0, 432.0, 420.0, 366.0, 474.0, 414.0, 455.0), 400.0, 460.0),
                WidgetChip("hrv", "69", "flat", listOf(61.0, 66.0, 64.0, 55.0, 72.0, 63.0, 69.0), 58.0, 70.0),
                WidgetChip("heart", "51↓", "good", listOf(53.0, 52.0, 52.0, 55.0, 50.0, 52.0, 51.0), 51.5, 54.0),
                WidgetChip("breath", "14.9↓", "good", listOf(15.1, 15.0, 15.0, 15.4, 14.8, 15.0, 14.9), 14.95, 15.3),
            ))
    }
}
