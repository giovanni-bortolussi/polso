package com.polso.app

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
import androidx.glance.material3.ColorProviders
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

/** One of last night's numbers on the widget: [kind] (sleep, hrv, heart, breath), its words ("6h10↓"), and good, bad or flat against your normal. */
data class WidgetChip(val kind: String, val text: String, val tone: String)

/**
 * A small copy of what the widget needs, written by the app each time it reads the data, gets a brief or changes the plan.
 * [recovery] is WHOOP's recovery for the last 7 days, oldest first, the last one today (null: no score that day).
 */
data class WidgetSnapshot(
    val recovery: List<Int?>, val days: List<String>, val chips: List<WidgetChip>,
    val today: String?, val tomorrow: String?,
)

object WidgetData {
    private const val PREFS = "polso_widget"
    private const val KEY = "snap6"

    private fun itemText(p: PlanItem) = p.title + (p.km?.takeIf { it > 0 && p.kind != PlanKind.REST && !p.title.contains("km") }?.let { " · ${kmText(it).replace(".0 km", " km")}" } ?: "") +
        (p.time?.let { " · $it" } ?: "")

    /** Last night against your normal: the number, an arrow when it moved, green or red when that is good or bad. */
    private fun chip(s: Series, night: Day, days: List<Day>, kind: String, text: (Double) -> String): WidgetChip? {
        val v = s.of(night) ?: return null
        val sp = spot(s, v, s.normal(days, night.date))
        val up = sp == Spot.BETTER && !s.lowerIsBetter || sp == Spot.WORSE && s.lowerIsBetter || sp == Spot.LOOK && !s.lowerIsBetter
        val arrow = when (sp) { Spot.BETTER, Spot.WORSE, Spot.LOOK -> if (up) "↑" else "↓"; else -> "" }
        return WidgetChip(kind, text(v) + arrow, when (sp) { Spot.BETTER -> "good"; Spot.WORSE -> "bad"; else -> "flat" })
    }

    fun build(c: Context, days: List<Day>, today: LocalDate): WidgetSnapshot {
        val plans = PlanStore.all(c).filter { it.status == PlanStatus.PLANNED }
        // Your own sessions always count; the coach's plan only with a goal, as in the app.
        val plansOn = Coach.plansOn(c)
        val shown = plans.filter { it.source == PlanSource.YOU || plansOn }
        val byDate = days.associateBy { it.date }
        val week = (6 downTo 0).map { today.minusDays(it.toLong()) }
        // A planned training you've done shows as what you did ("Done · 5.5 km run"), the same rule as in Schedule.
        fun on(d: LocalDate): String? {
            val done = PlanStore.done(shown, byDate[d])
            return shown.filter { it.date == d }.joinToString(", ") { p -> done[p.id]?.let { PlanStore.doneText(it) } ?: itemText(p) }.ifEmpty { null }
        }
        // Last night belongs to today; if today has no night yet, the latest one.
        val night = days.lastOrNull { it.date == today && (it.sleepMin != null || it.hrv != null) } ?: days.lastOrNull { it.sleepMin != null || it.hrv != null }
        val chips = if (night == null) emptyList() else listOfNotNull(
            chip(Series.SLEEP, night, days, "sleep") { v -> v.roundToInt().let { "${it / 60}h${"%02d".format(it % 60)}" } },
            chip(Series.HRV, night, days, "hrv") { v -> "${v.roundToInt()}" },
            chip(Series.RESTING_HR, night, days, "heart") { v -> "${v.roundToInt()}" },
            chip(Series.BREATHING, night, days, "breath") { v -> "%.1f".format(Locale.ENGLISH, v) },
        )
        return WidgetSnapshot(
            week.map { byDate[it]?.recovery }, week.map { it.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.ENGLISH) },
            chips, on(today), on(today.plusDays(1)),
        )
    }

    /** Stores the snapshot; returns false when it is the same as the one already stored. */
    fun save(c: Context, s: WidgetSnapshot): Boolean {
        val o = JSONObject().put("rec", JSONArray(s.recovery.map { it ?: JSONObject.NULL })).put("days", JSONArray(s.days))
            .put("chips", JSONArray(s.chips.map { JSONObject().put("k", it.kind).put("t", it.text).put("tone", it.tone) }))
        s.today?.let { o.put("today", it) }; s.tomorrow?.let { o.put("tomorrow", it) }
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val json = o.toString()
        if (prefs.getString(KEY, null) == json) return false
        prefs.edit().putString(KEY, json).apply()
        return true
    }

    fun load(c: Context): WidgetSnapshot? {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val r = o.getJSONArray("rec"); val d = o.optJSONArray("days") ?: JSONArray(); val ch = o.optJSONArray("chips") ?: JSONArray()
            WidgetSnapshot((0 until r.length()).map { if (r.isNull(it)) null else r.getInt(it) }, (0 until d.length()).map { d.getString(it) },
                (0 until ch.length()).map { ch.getJSONObject(it) }.map { WidgetChip(it.optString("k"), it.getString("t"), it.getString("tone")) },
                o.optString("today").ifEmpty { null }, o.optString("tomorrow").ifEmpty { null })
        }.getOrNull()
    }

    /**
     * Saves the snapshot and redraws every Polso widget on the home screen, but only when something on it changed.
     * Polso refreshes every time it comes back to the screen; redrawing an unchanged widget then made it blink
     * while the launcher was animating the app back into it.
     */
    suspend fun refresh(c: Context, days: List<Day>, today: LocalDate, force: Boolean = false) {
        if (save(c, build(c, days, today)) || force) runCatching { redraw(c) }
    }

    /** The key the widget watches: bumping it makes an open Glance session draw again, so it reads the new snapshot. */
    internal val VERSION = androidx.datastore.preferences.core.longPreferencesKey("v")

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
        if (android.os.Build.VERSION.SDK_INT < 35) return
        val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode }.getOrDefault(0L)
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong("previewFor", -1L) == version) return
        runCatching { androidx.glance.appwidget.GlanceAppWidgetManager(c).setWidgetPreviews(PolsoWidgetReceiver::class) }
            .onSuccess { if (it == androidx.glance.appwidget.GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) prefs.edit().putLong("previewFor", version).apply() }
    }
}

/* ---------------- the widget (4 × 2): recovery and last night on top, today and tomorrow below ---------------- */

class PolsoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PolsoWidget()
}

/** Only the colours that carry meaning are fixed: green 67% and up, grey in between, red 33% and below, and Claude's orange for Today. */
private val WGood = DayNight(Color(0xFF1E9457), Color(0xFF6FD69A))
private val WGoodInk = DayNight(Color(0xFF1F7A45), Color(0xFF7FD59D))
private val WMid = DayNight(Color(0xFFA7B0AC), Color(0xFF6B7470))
private val WBad = DayNight(Color(0xFFC4314B), Color(0xFFFF8A9B))
private val WBadInk = DayNight(Color(0xFFA12A3E), Color(0xFFFF8A9B))
private val WOrange = DayNight(Color(0xFFC15F3C), Color(0xFFE98A66))
private val WChipGood = DayNight(Color(0xFFDDF2E5), Color(0xFF1F3D2E))
private val WChipBad = DayNight(Color(0xFFFBE3E7), Color(0xFF45222A))

/** The sizes the widget draws for: 4 × 1 (one line), 3 × 2 (three chips) and 4 × 2, the default (all four chips). */
private val ROW = DpSize(200.dp, 50.dp)
private val MEDIUM = DpSize(170.dp, 105.dp)
private val LARGE = DpSize(320.dp, 105.dp)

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
        // Wallpaper colours on Android 12+ (Glance's default), Polso's own before that.
        if (android.os.Build.VERSION.SDK_INT >= 31) GlanceTheme(content = content)
        else GlanceTheme(colors = ColorProviders(light = LightColors, dark = DarkColors), content = content)
    }

    @Composable
    private fun Content(s: WidgetSnapshot?) {
        val c = GlanceTheme.colors
        val size = LocalSize.current
        val oneRow = size.height < MEDIUM.height
        Box(
            GlanceModifier.fillMaxSize().appWidgetBackground().background(c.widgetBackground).cornerRadius(android.R.dimen.system_app_widget_background_radius)
                .padding(horizontal = 16.dp, vertical = if (oneRow) 8.dp else 14.dp)
                .clickable(actionStartActivity<MainActivity>(actionParametersOf(ActionParameters.Key<String>("tab") to "SCHEDULE"))),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (oneRow) OneRow(s, size) else TwoRows(s, size, chips = if (size.width >= LARGE.width) 4 else 3)
        }
    }

    /** 4 × 1: today's recovery and the week's bars, then today and tomorrow on one line. */
    @Composable
    private fun OneRow(s: WidgetSnapshot?, size: DpSize) {
        val today = s?.recovery?.lastOrNull()
        // "Today: … · Tomorrow: …" does not fit one line at a readable size on a phone, so the two sit one under the other.
        val tall = size.height >= 64.dp
        Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Text(today?.let { "$it%" } ?: "–", maxLines = 1, style = TextStyle(color = ink(today), fontSize = 24.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.width(10.dp))
            Bars(s, GlanceModifier.width(70.dp), maxBar = if (tall) 34f else 22f, initials = false)
            Spacer(GlanceModifier.width(14.dp))
            Column(GlanceModifier.defaultWeight()) {
                Line("Today", WOrange, s?.today ?: if (s == null) "Open Polso once" else "Nothing planned")
                if (tall) Spacer(GlanceModifier.height(4.dp))
                Line("Tomorrow", GlanceTheme.colors.onSurfaceVariant, s?.tomorrow ?: "Nothing planned")
            }
        }
    }

    /** "Today: Easy run · 6 km", the label in its colour. */
    @Composable
    private fun Line(label: String, color: ColorProvider, text: String) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$label: ", maxLines = 1, style = TextStyle(color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold))
            Text(text, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium))
        }
    }

    /**
     * 4 × 2 and 3 × 2, filled edge to edge: on top, recovery and last night's numbers as tiles (a 2 × 2 grid, or 2 + 1 on 3 × 2);
     * below, the week's bars and today and tomorrow. Heights are worked out from the widget's own size, so nothing floats.
     */
    @Composable
    private fun TwoRows(s: WidgetSnapshot?, size: DpSize, chips: Int) {
        val today = s?.recovery?.lastOrNull()
        val c = GlanceTheme.colors
        val wide = chips == 4
        val inner = size.height.value - 28f
        val gap = 8f
        val topH = (inner * 0.58f).coerceAtLeast(56f)
        val bottomH = (inner - topH - gap).coerceAtLeast(30f)
        val left = if (wide) 96.dp else 74.dp
        val shown = s?.chips.orEmpty().filter { wide || it.kind != "breath" }
        // Each tile's height on this phone (launchers and display sizes differ), and a value size that fits in it with its name.
        val tileH = (topH - 6f) / 2f
        val valueSp = ((tileH - 8f - 14f) / 1.3f).coerceIn(11f, if (wide) 17f else 15f)
        Column(GlanceModifier.fillMaxSize()) {
            Row(GlanceModifier.fillMaxWidth().height(topH.dp)) {
                Column(GlanceModifier.width(left).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    Text("RECOVERY", maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 10.sp, fontWeight = FontWeight.Bold))
                    Text(today?.let { "$it%" } ?: "–", maxLines = 1, style = TextStyle(color = ink(today), fontSize = if (wide) 34.sp else 28.sp, fontWeight = FontWeight.Bold))
                }
                Spacer(GlanceModifier.width(8.dp))
                // Two rows of tiles; each tile stretches to fill its cell.
                Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                    shown.chunked(2).forEachIndexed { i, pair ->
                        if (i > 0) Spacer(GlanceModifier.height(6.dp))
                        Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                            pair.forEachIndexed { j, ch ->
                                if (j > 0) Spacer(GlanceModifier.width(6.dp))
                                Tile(ch, valueSp, GlanceModifier.defaultWeight().fillMaxHeight())
                            }
                        }
                    }
                }
            }
            Spacer(GlanceModifier.height(gap.dp))
            Row(GlanceModifier.fillMaxWidth().height(bottomH.dp), verticalAlignment = Alignment.Bottom) {
                Bars(s, GlanceModifier.width(if (wide) 132.dp else 96.dp), maxBar = (bottomH - 14f).coerceIn(14f, 80f), initials = true)
                Spacer(GlanceModifier.width(if (wide) 14.dp else 10.dp))
                Column(GlanceModifier.defaultWeight().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    Item("TODAY", WOrange, s?.today ?: if (s == null) "Open Polso once" else "Nothing planned", wide = wide)
                    Spacer(GlanceModifier.height(4.dp))
                    Item("TOMORROW", c.onSurfaceVariant, s?.tomorrow ?: "Nothing planned", wide = wide)
                }
            }
        }
    }

    /** One of last night's numbers as a tile: the value large, the name and icon small above it, coloured by good or bad. */
    @Composable
    private fun Tile(ch: WidgetChip, valueSp: Float, modifier: GlanceModifier) {
        val c = GlanceTheme.colors
        val ink = when (ch.tone) { "good" -> WGoodInk; "bad" -> WBadInk; else -> c.onSecondaryContainer }
        val name = when (ch.kind) { "heart" -> "RHR"; "breath" -> "Breathing"; "hrv" -> "HRV"; else -> "Sleep" }
        Box(modifier.background(when (ch.tone) { "good" -> WChipGood; "bad" -> WChipBad; else -> c.secondaryContainer })
            .cornerRadius(14.dp).padding(horizontal = 10.dp, vertical = 3.dp), contentAlignment = Alignment.CenterStart) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(ImageProvider(when (ch.kind) { "heart" -> R.drawable.ic_w_heart; "breath" -> R.drawable.ic_w_breath; "hrv" -> R.drawable.ic_w_hrv; else -> R.drawable.ic_w_sleep }),
                        contentDescription = null, modifier = GlanceModifier.size(10.dp), colorFilter = ColorFilter.tint(ink))
                    Spacer(GlanceModifier.width(4.dp))
                    Text(name, maxLines = 1, style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, color = ink))
                }
                Text(ch.text.replace("↑", " ↑").replace("↓", " ↓"), maxLines = 1,
                    style = TextStyle(fontSize = valueSp.sp, fontWeight = FontWeight.Bold, color = ink))
            }
        }
    }

    /** "TODAY  Easy run · 6 km" on one line. */
    @Composable
    private fun Item(label: String, color: ColorProvider, text: String, wide: Boolean) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, maxLines = 1, modifier = GlanceModifier.width(if (wide) 66.dp else 54.dp), style = TextStyle(color = color, fontSize = if (wide) 10.sp else 8.5.sp, fontWeight = FontWeight.Bold))
            Text(text, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = if (wide) 13.sp else 12.sp, fontWeight = FontWeight.Medium))
        }
    }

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
        private val PREVIEW = WidgetSnapshot(listOf(66, 28, 71, 69, 45, 82, 41), listOf("S", "S", "M", "T", "W", "T", "F"),
            listOf(WidgetChip("sleep", "6h10↓", "bad"), WidgetChip("hrv", "58↓", "bad"), WidgetChip("heart", "53", "flat"), WidgetChip("breath", "14.6", "flat")),
            "Easy run · 6 km", "Rest day")
    }
}
