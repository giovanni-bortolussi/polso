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

    fun save(c: Context, s: WidgetSnapshot) {
        val o = JSONObject().put("done", s.done).put("planned", s.planned)
        s.head?.let { o.put("head", it) }; s.nextLabel?.let { o.put("nextLabel", it) }; s.next?.let { o.put("next", it) }; s.goal?.let { o.put("goal", it) }
        o.put("chips", JSONArray(s.chips.map { JSONObject().put("k", it.kind).put("t", it.text).put("tone", it.tone) }))
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("snap4", o.toString()).apply()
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

    /** Saves the snapshot and redraws every Polso widget on the home screen. */
    suspend fun refresh(c: Context, days: List<Day>, today: LocalDate) {
        save(c, build(c, days, today))
        runCatching { PolsoWidget().updateAll(c) }
    }
}

/* ---------------- the widget: today on the left, the week ring on the right ---------------- */

class PolsoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PolsoWidget()
}

/** Colours from Polso's own scheme, by day and by night (Glance's theme has no surface-container roles). */
private val WBg = DayNight(Color(0xFFFFFFFF), Color(0xFF1A1E1D))
private val WGreen = DayNight(Color(0xFF1A7F4B), Color(0xFF6FD69A))
private val WPlanned = DayNight(Color(0x591E9457), Color(0x596FD69A))
private val WTrack = DayNight(Color(0xFFEAEDEB), Color(0xFF2C3230))
private val WLine = DayNight(Color(0xFFE3E6E4), Color(0xFF2A302D))
private val WChipGood = DayNight(Color(0xFFDDF2E5), Color(0xFF1F3D2E))
private val WChipBad = DayNight(Color(0xFFFBE3E7), Color(0xFF45222A))
private val WChipFlat = DayNight(Color(0xFFF0F2F1), Color(0xFF262B29))
private val WInkBad = DayNight(Color(0xFFB0283F), Color(0xFFFF8A9B))

class PolsoWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent {
            GlanceTheme(colors = ColorProviders(light = LightColors, dark = DarkColors)) { Content(snap) }
        }
    }

    @Composable
    private fun Content(s: WidgetSnapshot?) {
        val c = GlanceTheme.colors
        // Tap anywhere: Polso opens on today.
        Row(
            GlanceModifier.fillMaxSize().background(WBg).cornerRadius(26.dp).padding(horizontal = 16.dp, vertical = 14.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                Text("TODAY", maxLines = 1, style = TextStyle(color = WGreen, fontSize = 10.5.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(2.dp))
                Text(s?.head ?: if (s == null) "Open Polso once to fill this widget" else "Nothing planned",
                    maxLines = 2, style = TextStyle(color = c.onSurface, fontSize = 21.sp, fontWeight = FontWeight.Bold))
                if (s != null && s.chips.isNotEmpty()) {
                    Spacer(GlanceModifier.height(6.dp))
                    Row {
                        s.chips.forEachIndexed { i, ch ->
                            if (i > 0) Spacer(GlanceModifier.width(4.dp))
                            val ink = when (ch.tone) { "good" -> WGreen; "bad" -> WInkBad; else -> c.onSurfaceVariant }
                            // A small icon instead of the word, so the three fit on one line.
                            Row(GlanceModifier.background(when (ch.tone) { "good" -> WChipGood; "bad" -> WChipBad; else -> WChipFlat })
                                .cornerRadius(99.dp).padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Image(ImageProvider(when (ch.kind) { "heart" -> R.drawable.ic_w_heart; "breath" -> R.drawable.ic_w_breath; else -> R.drawable.ic_w_sleep }),
                                    contentDescription = when (ch.kind) { "heart" -> "Resting heart rate"; "breath" -> "Breathing"; else -> "Sleep" },
                                    modifier = GlanceModifier.size(11.dp), colorFilter = ColorFilter.tint(ink))
                                Spacer(GlanceModifier.width(3.dp))
                                Text(ch.text, maxLines = 1, style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = ink))
                            }
                        }
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                // The next planned day on two short lines: the day, then what's on it.
                if (s?.next != null) {
                    Text(s.nextLabel ?: "NEXT", maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 9.5.sp, fontWeight = FontWeight.Bold))
                    Text(s.next, maxLines = 1, style = TextStyle(color = c.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                }
            }
            val goal = s?.goal
            if (s != null && goal != null && goal > 0) {
                Spacer(GlanceModifier.width(10.dp))
                Box(GlanceModifier.width(1.dp).fillMaxHeight().background(WLine)) {}
                Spacer(GlanceModifier.width(10.dp))
                WeekRing(s.done, s.planned, goal)
            }
        }
    }

    @Composable
    private fun WeekRing(done: Double, planned: Double, goal: Double) {
        val c = GlanceTheme.colors
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxHeight()) {
            Box(GlanceModifier.size(74.dp), contentAlignment = Alignment.Center) {
                Image(ImageProvider(ring(1f)), contentDescription = null, modifier = GlanceModifier.size(74.dp), colorFilter = ColorFilter.tint(WTrack))
                Image(ImageProvider(ring(((done + planned) / goal).toFloat().coerceIn(0f, 1f))), contentDescription = null, modifier = GlanceModifier.size(74.dp),
                    colorFilter = ColorFilter.tint(WPlanned))
                Image(ImageProvider(ring((done / goal).toFloat().coerceIn(0f, 1f))), contentDescription = "${kmText(done)} of ${kmText(goal)} this week",
                    modifier = GlanceModifier.size(74.dp), colorFilter = ColorFilter.tint(WGreen))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(num(done), style = TextStyle(color = c.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                    Text("of ${num(goal)}", style = TextStyle(color = c.onSurfaceVariant, fontSize = 10.5.sp))
                }
            }
            Spacer(GlanceModifier.height(4.dp))
            Text(if (planned > 0) "${num(planned)} planned" else "km this week", maxLines = 1, style = TextStyle(color = c.onSurfaceVariant, fontSize = 10.5.sp))
        }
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
