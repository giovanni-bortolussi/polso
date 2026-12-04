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

/**
 * A small copy of what the widget needs, written by the app each time it reads the data, gets a brief or changes the plan.
 * [recovery] is WHOOP's recovery for the last 7 days, oldest first, the last one today (null: no score that day).
 */
data class WidgetSnapshot(val recovery: List<Int?>, val days: List<String>, val today: String?, val tomorrow: String?)

object WidgetData {
    private const val PREFS = "polso_widget"
    private const val KEY = "snap5"

    private fun itemText(p: PlanItem) = p.title + (p.km?.takeIf { it > 0 && p.kind != PlanKind.REST && !p.title.contains("km") }?.let { " · ${kmText(it).replace(".0 km", " km")}" } ?: "") +
        (p.time?.let { " · $it" } ?: "")

    fun build(c: Context, days: List<Day>, today: LocalDate): WidgetSnapshot {
        val plans = PlanStore.all(c).filter { it.status == PlanStatus.PLANNED }
        // Your own sessions always count; the coach's plan only with Claude and a goal, as in the app.
        val shown = plans.filter { it.source == PlanSource.YOU || Coach.plansOn(c) }
        val byDate = days.associateBy { it.date }
        val week = (6 downTo 0).map { today.minusDays(it.toLong()) }
        fun on(d: LocalDate) = shown.filter { it.date == d }.joinToString(", ") { itemText(it) }.ifEmpty { null }
        return WidgetSnapshot(
            week.map { byDate[it]?.recovery }, week.map { it.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.ENGLISH) },
            on(today), on(today.plusDays(1)),
        )
    }

    /** Stores the snapshot; returns false when it is the same as the one already stored. */
    fun save(c: Context, s: WidgetSnapshot): Boolean {
        val o = JSONObject().put("rec", JSONArray(s.recovery.map { it ?: JSONObject.NULL })).put("days", JSONArray(s.days))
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
            val r = o.getJSONArray("rec"); val d = o.optJSONArray("days") ?: JSONArray()
            WidgetSnapshot((0 until r.length()).map { if (r.isNull(it)) null else r.getInt(it) }, (0 until d.length()).map { d.getString(it) },
                o.optString("today").ifEmpty { null }, o.optString("tomorrow").ifEmpty { null })
        }.getOrNull()
    }

    /**
     * Saves the snapshot and redraws every Polso widget on the home screen, but only when something on it changed.
     * Polso refreshes every time it comes back to the screen; redrawing an unchanged widget then made it blink
     * while the launcher was animating the app back into it.
     */
    suspend fun refresh(c: Context, days: List<Day>, today: LocalDate, force: Boolean = false) {
        if (save(c, build(c, days, today)) || force) runCatching { PolsoWidget().updateAll(c) }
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

/* ---------------- the widget (4 × 2): recovery this week on the left, today and tomorrow on the right ---------------- */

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

class PolsoWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single
    override val previewSizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent { Themed { Content(snap) } }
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
        Box(
            GlanceModifier.fillMaxSize().appWidgetBackground().background(c.widgetBackground).cornerRadius(android.R.dimen.system_app_widget_background_radius)
                .padding(horizontal = 16.dp, vertical = 14.dp).clickable(actionStartActivity<MainActivity>(actionParametersOf(ActionParameters.Key<String>("tab") to "SCHEDULE"))),
            contentAlignment = Alignment.Center,
        ) {
            Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Recovery(s)
                Spacer(GlanceModifier.width(14.dp))
                Box(GlanceModifier.width(1.dp).fillMaxHeight().background(c.surfaceVariant)) {}
                Spacer(GlanceModifier.width(14.dp))
                Column(GlanceModifier.defaultWeight().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    Item("Today", WOrange, s?.today ?: if (s == null) "Open Polso once" else "Nothing planned")
                    Spacer(GlanceModifier.height(10.dp))
                    Item("Tomorrow", c.onSurfaceVariant, s?.tomorrow ?: "Nothing planned")
                }
            }
        }
    }

    @Composable
    private fun Item(label: String, color: ColorProvider, text: String) {
        Text(label, maxLines = 1, style = TextStyle(color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold))
        Text(text, maxLines = 2, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium))
    }

    /** Today's recovery, big, and the last 7 days as small bars: green 67+, grey in between, red 33 and below. */
    @Composable
    private fun Recovery(s: WidgetSnapshot?) {
        val c = GlanceTheme.colors
        val today = s?.recovery?.lastOrNull()
        fun bar(v: Int) = when { v >= 67 -> WGood; v <= 33 -> WBad; else -> WMid }
        fun ink(v: Int?) = when { v == null -> c.onSurfaceVariant; v >= 67 -> WGoodInk; v <= 33 -> WBadInk; else -> c.onSurface }
        Column(GlanceModifier.width(112.dp).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Text(today?.let { "$it%" } ?: "–", maxLines = 1, style = TextStyle(color = ink(today), fontSize = 30.sp, fontWeight = FontWeight.Bold))
            Text("Recovery today", maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 11.sp))
            Spacer(GlanceModifier.height(6.dp))
            Row(GlanceModifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.Bottom) {
                // No spacers between bars: a Glance row shows at most 10 children. Each bar keeps a little room on its sides instead.
                (s?.recovery ?: List(7) { null }).forEach { v ->
                    Box(GlanceModifier.defaultWeight().padding(horizontal = 1.5.dp)) {
                        Box(GlanceModifier.fillMaxWidth().height(((v ?: 4) * 0.3f).coerceAtLeast(3f).dp).cornerRadius(3.dp)
                            .background(if (v == null) c.surfaceVariant else bar(v))) {}
                    }
                }
            }
            Spacer(GlanceModifier.height(2.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                (s?.days ?: emptyList()).forEachIndexed { i, d ->
                    Text(d, maxLines = 1, modifier = GlanceModifier.defaultWeight(),
                        style = TextStyle(color = c.onSurfaceVariant, fontSize = 9.sp, fontWeight = if (i == 6) FontWeight.Bold else FontWeight.Normal, textAlign = androidx.glance.text.TextAlign.Center))
                }
            }
        }
    }

    companion object {
        /** Sample numbers for the widget picker. */
        private val PREVIEW = WidgetSnapshot(listOf(66, 58, 71, 69, 45, 62, 82), listOf("S", "S", "M", "T", "W", "T", "F"), "Easy run · 8 km", "Rest day")
    }
}
