package com.polso.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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

/** One of last night's numbers on the widget: its words ("Sleep 7h59 ↑") and how it compares with your normal. */
data class WidgetChip(val kind: String, val text: String, val tone: String)

/**
 * A small copy of what the widget needs. The app writes it each time it reads Health Connect, gets a note or changes the plan.
 * [head] is today's plan ("Easy run · 5 km"), or the note's short line when nothing is planned.
 */
data class WidgetSnapshot(
    val head: String?, val chips: List<WidgetChip>,
    /** The next planned day: a small label ("TOMORROW", "FRIDAY") and what's on it. */
    val nextLabel: String?, val next: String?,
    /** This week's km: run so far, still planned, and the goal. Null goal: no ring. */
    val done: Double, val planned: Double, val goal: Double?,
)

object WidgetData {
    private const val PREFS = "polso_widget"

    private fun chip(s: Series, d: Day?, days: List<Day>, today: LocalDate, kind: String, text: (Double) -> String): WidgetChip? {
        val v = d?.let { s.of(it) } ?: return null
        val sp = spot(s, v, s.normal(days, today))
        val up = sp == Spot.BETTER && !s.lowerIsBetter || sp == Spot.WORSE && s.lowerIsBetter || sp == Spot.LOOK && !s.lowerIsBetter
        val arrow = when (sp) { Spot.BETTER, Spot.WORSE, Spot.LOOK -> if (up) "↑" else "↓"; else -> "" }
        val tone = when (sp) { Spot.BETTER -> "good"; Spot.WORSE -> "bad"; else -> "flat" }
        return WidgetChip(kind, "${text(v)}$arrow", tone)
    }

    /** "Running group lesson" → "Running group": the widget's bottom line stays short. */
    private fun shortTitle(t: String) = t.replace(Regex("(?i)\\s*\\b(lesson|session|class|workout)\\b"), "").trim().ifEmpty { t }

    private fun itemText(p: PlanItem) = p.title + (p.km?.takeIf { it > 0 && p.kind != PlanKind.REST }?.let { " · ${kmText(it)}" } ?: "") + (p.time?.let { " · $it" } ?: "")

    fun build(c: Context, days: List<Day>, today: LocalDate): WidgetSnapshot {
        val plans = PlanStore.all(c).filter { it.status == PlanStatus.PLANNED }
        // Your own sessions always count; the coach's plan only with Claude and a goal, as in the app.
        val shownPlans = plans.filter { it.source == PlanSource.YOU || Coach.plansOn(c) }
        val todays = shownPlans.filter { it.date == today }
        val note = CoachStore.day(c, today).note
        val head = todays.firstOrNull()?.let { itemText(it) } ?: note?.let { it.short.ifBlank { it.title.trimEnd('.') } }
        // Last night belongs to today; if today has no night yet, the latest one.
        val night = days.lastOrNull { it.date == today && it.sleepMin != null } ?: days.lastOrNull { it.sleepMin != null || it.restingHr != null }
        val chips = listOfNotNull(
            chip(Series.SLEEP, night, days, today, "sleep") { v -> v.roundToInt().let { "${it / 60}h${"%02d".format(it % 60)}" } },
            chip(Series.RESTING_HR, night, days, today, "heart") { v -> "${v.roundToInt()}" },
            chip(Series.BREATHING, night, days, today, "breath") { v -> "%.1f".format(Locale.ENGLISH, v) },
        )
        val nextItem = shownPlans.firstOrNull { it.date.isAfter(today) && !it.date.isAfter(today.plusDays(7)) }
        val nextLabel = nextItem?.let { p -> if (p.date == today.plusDays(1)) "TOMORROW" else p.date.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)).uppercase(Locale.ENGLISH) }
        // On the widget the next day is short: the title and the time, no km.
        val next = nextItem?.let { p -> shortTitle(p.title) + (p.time?.let { " $it" } ?: "") }
        val goal = Goals.load(c)?.let { GoalMath.status(it, days, today).weeklyKm }
        val (done, planned) = PlanStore.week(c, days, today)
        return WidgetSnapshot(head, chips, nextLabel, next, done, if (Coach.plansOn(c)) planned else 0.0, goal)
    }

    /** Stores the snapshot; returns false when it is the same as the one already stored. */
    fun save(c: Context, s: WidgetSnapshot): Boolean {
        val o = JSONObject().put("done", s.done).put("planned", s.planned)
        s.head?.let { o.put("head", it) }; s.nextLabel?.let { o.put("nextLabel", it) }; s.next?.let { o.put("next", it) }; s.goal?.let { o.put("goal", it) }
        o.put("chips", JSONArray(s.chips.map { JSONObject().put("k", it.kind).put("t", it.text).put("tone", it.tone) }))
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val json = o.toString()
        if (prefs.getString("snap4", null) == json) return false
        prefs.edit().putString("snap4", json).apply()
        return true
    }

    fun load(c: Context): WidgetSnapshot? {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("snap4", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val a = o.optJSONArray("chips") ?: JSONArray()
            WidgetSnapshot(o.optString("head").ifEmpty { null }, (0 until a.length()).map { a.getJSONObject(it) }.map { WidgetChip(it.optString("k"), it.getString("t"), it.getString("tone")) },
                o.optString("nextLabel").ifEmpty { null }, o.optString("next").ifEmpty { null }, o.optDouble("done", 0.0), o.optDouble("planned", 0.0), o.optDouble("goal").takeIf { !it.isNaN() })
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

/* ---------------- the widget: today on the left, the week ring on the right ---------------- */

class PolsoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PolsoWidget()
}

/** Only the colours that carry meaning are fixed: green when a number moves the good way, red the bad way. Everything else follows the wallpaper. */
private val WGood = DayNight(Color(0xFF1A7F4B), Color(0xFF6FD69A))
private val WChipGood = DayNight(Color(0xFFDDF2E5), Color(0xFF1F3D2E))
private val WChipBad = DayNight(Color(0xFFFBE3E7), Color(0xFF45222A))
private val WInkBad = DayNight(Color(0xFFB0283F), Color(0xFFFF8A9B))

class PolsoWidget : GlanceAppWidget() {
    /** Small (2×2): the week ring, or today alone without a goal. Medium (from 3 cells wide): today and the ring side by side. */
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM))
    override val previewSizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM))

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
        val small = LocalSize.current.width < MEDIUM.width
        val goal = s?.goal?.takeIf { it > 0 }
        // The system's widget background and corner radius, so Polso sits flush with the other widgets on the home screen.
        Box(
            GlanceModifier.fillMaxSize().appWidgetBackground().background(c.widgetBackground).cornerRadius(android.R.dimen.system_app_widget_background_radius)
                .padding(horizontal = 16.dp, vertical = 14.dp).clickable(actionStartActivity<MainActivity>(actionParametersOf(ActionParameters.Key<String>("tab") to "COACH"))),
            contentAlignment = Alignment.Center,
        ) {
            when {
                small && s != null && goal != null -> WeekRing(s.done, s.planned, goal, ringSize = 84.dp)
                small -> Today(s, chips = false)
                else -> Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Today(s, chips = true, modifier = GlanceModifier.defaultWeight().fillMaxHeight())
                    if (s != null && goal != null) {
                        Spacer(GlanceModifier.width(10.dp))
                        Box(GlanceModifier.width(1.dp).fillMaxHeight().background(c.surfaceVariant)) {}
                        Spacer(GlanceModifier.width(10.dp))
                        WeekRing(s.done, s.planned, goal, ringSize = 74.dp)
                    }
                }
            }
        }
    }

    /** Today's plan or note, last night's numbers and the next planned day. */
    @Composable
    private fun Today(s: WidgetSnapshot?, chips: Boolean, modifier: GlanceModifier = GlanceModifier) {
        val c = GlanceTheme.colors
        Column(modifier) {
            Text("TODAY", maxLines = 1, style = TextStyle(color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.height(2.dp))
            Text(s?.head ?: if (s == null) "Open Polso once to fill this widget" else "Nothing planned",
                maxLines = if (chips) 2 else 3, style = TextStyle(color = c.onSurface, fontSize = if (chips) 21.sp else 17.sp, fontWeight = FontWeight.Bold))
            if (chips && s != null && s.chips.isNotEmpty()) {
                Spacer(GlanceModifier.height(6.dp))
                Row {
                    s.chips.forEachIndexed { i, ch ->
                        if (i > 0) Spacer(GlanceModifier.width(4.dp))
                        val ink = when (ch.tone) { "good" -> WGood; "bad" -> WInkBad; else -> c.onSecondaryContainer }
                        // A small icon instead of the word, so the three fit on one line.
                        Row(GlanceModifier.background(when (ch.tone) { "good" -> WChipGood; "bad" -> WChipBad; else -> c.secondaryContainer })
                            .cornerRadius(99.dp).padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Image(ImageProvider(when (ch.kind) { "heart" -> R.drawable.ic_w_heart; "breath" -> R.drawable.ic_w_breath; else -> R.drawable.ic_w_sleep }),
                                contentDescription = when (ch.kind) { "heart" -> "Resting heart rate"; "breath" -> "Breathing"; else -> "Sleep" },
                                modifier = GlanceModifier.size(12.dp), colorFilter = ColorFilter.tint(ink))
                            Spacer(GlanceModifier.width(3.dp))
                            Text(ch.text, maxLines = 1, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = ink))
                        }
                    }
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            // The next planned day on two short lines: the day, then what's on it.
            if (s?.next != null) {
                Text(s.nextLabel ?: "NEXT", maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.Bold))
                Text(s.next, maxLines = 1, style = TextStyle(color = c.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium))
            }
        }
    }

    @Composable
    private fun WeekRing(done: Double, planned: Double, goal: Double, ringSize: Dp) {
        val c = GlanceTheme.colors
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxHeight()) {
            Box(GlanceModifier.size(ringSize), contentAlignment = Alignment.Center) {
                Image(ImageProvider(ring(1f)), contentDescription = null, modifier = GlanceModifier.size(ringSize), colorFilter = ColorFilter.tint(c.surfaceVariant))
                Image(ImageProvider(ring(((done + planned) / goal).toFloat().coerceIn(0f, 1f))), contentDescription = null, modifier = GlanceModifier.size(ringSize),
                    colorFilter = ColorFilter.tint(c.primaryContainer))
                Image(ImageProvider(ring((done / goal).toFloat().coerceIn(0f, 1f))), contentDescription = "${kmText(done)} of ${kmText(goal)} this week",
                    modifier = GlanceModifier.size(ringSize), colorFilter = ColorFilter.tint(c.primary))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(num(done), style = TextStyle(color = c.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Bold))
                    Text("of ${num(goal)}", style = TextStyle(color = c.onSurfaceVariant, fontSize = 11.sp))
                }
            }
            Spacer(GlanceModifier.height(4.dp))
            Text(if (planned > 0) "${num(planned)} planned" else "km this week", maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 11.sp))
        }
    }

    companion object {
        private val SMALL = DpSize(110.dp, 110.dp)
        private val MEDIUM = DpSize(200.dp, 110.dp)
        /** Sample numbers for the widget picker. */
        private val PREVIEW = WidgetSnapshot(
            "Easy run · 6 km", listOf(WidgetChip("sleep", "7h42", "good"), WidgetChip("heart", "52", "flat"), WidgetChip("breath", "14.8", "flat")),
            "SATURDAY", "Long run 09:30", 13.0, 6.0, 25.0,
        )
    }

    private fun num(km: Double) = if (km % 1.0 == 0.0 || km >= 10) "${km.roundToInt()}" else "%.1f".format(Locale.ENGLISH, km)

    /** A white ring (or arc from the top, clockwise) drawn into a bitmap; the widget tints it. */
    private fun ring(share: Float): Bitmap {
        val px = 192; val stroke = 24f
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = stroke; color = android.graphics.Color.WHITE
            strokeCap = if (share < 1f) Paint.Cap.ROUND else Paint.Cap.BUTT
        }
        val r = RectF(stroke / 2, stroke / 2, px - stroke / 2, px - stroke / 2)
        if (share > 0f) Canvas(bmp).drawArc(r, -90f, 360f * share, false, p)
        return bmp
    }
}
