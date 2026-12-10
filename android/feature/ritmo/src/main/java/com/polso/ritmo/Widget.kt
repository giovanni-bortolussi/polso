package com.polso.ritmo

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.appwidget.AppWidgetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.graphics.Color

class RitmoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RitmoWidget()

    /** A widget was added, or the system asks for a redraw: make sure the alarms and the calendar watch are running. */
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        Updates.ensure(context)
    }

    /** The last Ritmo widget was removed: nothing left to keep current. */
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        Updates.stop(context)
    }
}

/**
 * "Ritmo": one surface in the wallpaper's colours. On top, today's birthdays and all-day events; then the phase of the day
 * with the time left and a bar; a soft line; then today's events, as many as fit, and "+n altri eventi".
 */
class RitmoWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // The calendars are read off the main thread, first before drawing, then again whenever the tick is bumped
        // (an alarm, a change in the calendars, a new choice in Settings › Agenda).
        val first = withContext(Dispatchers.IO) { AgendaSource.today(context) }
        provideContent {
            val tick = currentState(TICK)
            var a by remember { mutableStateOf(first) }
            LaunchedEffect(tick) { if (tick != null) a = withContext(Dispatchers.IO) { AgendaSource.today(context) } }
            GlanceTheme { Frame(a) }
        }
    }

    /** The widget picker's preview (Android 15+): the real widget with a sample day, in the phone's own colours. */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { GlanceTheme { Frame(AgendaBuilder.sample(context)) } }
    }

    companion object {
        /** Bumping it makes an open widget session read the agenda again. */
        val TICK = longPreferencesKey("tick")

        /** Redraws every Ritmo widget on the home screen and sets the next alarm. */
        suspend fun redraw(c: Context) { Updates.refresh(c) }

        /**
         * Android 15+: the widget picker shows the real widget with a sample day. The system limits how often this may be called,
         * so it runs once per installed version.
         */
        suspend fun publishPreview(c: Context) {
            val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode }.getOrDefault(0L)
            val prefs = c.getSharedPreferences("ritmo_widget", Context.MODE_PRIVATE)
            if (prefs.getLong("previewFor", -1L) == version) return
            runCatching { GlanceAppWidgetManager(c).setWidgetPreviews(RitmoWidgetReceiver::class) }
                .onSuccess { if (it == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) prefs.edit { putLong("previewFor", version) } }
        }
    }
}

/** Opens the phone's calendar app (Google Calendar on a Pixel) on today. */
fun calendarIntent(now: Long): Intent =
    Intent(Intent.ACTION_VIEW, "content://com.android.calendar/time/$now".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** [a] is null while the agenda is turned off: then a tap opens Settings › Agenda. */
@Composable
private fun Frame(a: Agenda?) {
    val c = LocalContext.current
    val open: Action? = if (a != null && a.access) actionStartActivity(calendarIntent(a.now))
        else AgendaSource.settingsIntent(c)?.let { actionStartActivity(it) }
    Box(
        GlanceModifier.fillMaxSize().appWidgetBackground().background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(android.R.dimen.system_app_widget_background_radius)
            .padding(12.dp).let { m -> open?.let { m.clickable(it) } ?: m },
        contentAlignment = Alignment.TopStart,
    ) {
        if (a != null && a.access) AgendaView(a, LocalSize.current) else NoAccess()
    }
}

@Composable
private fun NoAccess() {
    val c = GlanceTheme.colors
    Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        val ctx = LocalContext.current
        Text(ctx.getString(R.string.ritmo_widget_name), style = TextStyle(color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold))
        Spacer(GlanceModifier.height(4.dp))
        Text(ctx.getString(R.string.ritmo_no_access), maxLines = 2,
            style = TextStyle(color = c.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium))
    }
}

/*
 * On top, the date (and "Domani" from 21:00, when the widget shows tomorrow). Below it, the phase of the day in a tile in the
 * wallpaper's primary colour: its time and title on the first line, the bar and the time left on the second; beside it a
 * small tile with a cake and the number of birthdays, and one with a calendar and the number of all-day events, each only
 * when there are any. Then the day's events with the colour of their calendar, as many as fit, and "+n altri eventi".
 * A section shows only when a calendar is chosen for it.
 */

/** Heights in dp, grown with the phone's text size. */
private fun headerHeight(fs: Float) = 20f * fs
private fun tileHeight(fs: Float) = 7f + 20f * fs + 5f + 16f * fs + 8f

@Composable
private fun AgendaView(a: Agenda, size: DpSize) {
    val fs = LocalContext.current.resources.configuration.fontScale
    val innerH = size.height.value - 24f
    val innerW = size.width.value - 24f
    val bd = a.birthdays?.takeIf { it > 0 }
    val allDay = a.allDay.orEmpty()
    val tiles = listOf(bd != null, allDay.isNotEmpty()).count { it }
    val top = a.phases || tiles > 0
    // Rows that fit below, worked out from the widget's real height and the phone's text size: nothing is ever cut at the bottom.
    val used = headerHeight(fs) + 6f + (if (top) tileHeight(fs) + 6f else 0f) + 2f
    val rows = ((innerH - used) / (19f * fs)).toInt().coerceIn(1, 8)
    Column(GlanceModifier.fillMaxSize()) {
        Header(a, fs)
        Spacer(GlanceModifier.height(6.dp))
        if (top) {
            Row(GlanceModifier.fillMaxWidth().height(tileHeight(fs).dp)) {
                if (a.phases) PhaseTile(a, innerW - tiles * 52f, GlanceModifier.defaultWeight().fillMaxHeight())
                if (bd != null) {
                    if (a.phases) Spacer(GlanceModifier.width(6.dp))
                    CountTile(R.drawable.ritmo_ic_cake, bd, GlanceTheme.colors.tertiaryContainer, GlanceTheme.colors.onTertiaryContainer)
                }
                if (allDay.isNotEmpty()) {
                    if (a.phases || bd != null) Spacer(GlanceModifier.width(6.dp))
                    CountTile(R.drawable.ritmo_ic_event, allDay.size, GlanceTheme.colors.secondaryContainer, GlanceTheme.colors.onSecondaryContainer)
                }
            }
            Spacer(GlanceModifier.height(6.dp))
        }
        if (a.events != null) {
            Spacer(GlanceModifier.height(2.dp))
            Events(a, a.events, rows)
        }
    }
}

/** "Martedì 8 dicembre 2026", or "[Domani] Mercoledì 9 dicembre 2026" in the evening. */
@Composable
private fun Header(a: Agenda, fs: Float) {
    val c = GlanceTheme.colors
    Row(GlanceModifier.fillMaxWidth().height(headerHeight(fs).dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (a.tomorrow) {
            Box(GlanceModifier.background(c.primary).cornerRadius(10.dp).padding(horizontal = 8.dp, vertical = 1.dp)) {
                Text(LocalContext.current.getString(R.string.ritmo_tomorrow), maxLines = 1, style = TextStyle(color = c.onPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold))
            }
            Spacer(GlanceModifier.width(8.dp))
        }
        Text(dateText(LocalContext.current, a.day), maxLines = 1, style = TextStyle(color = c.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun Icon(res: Int, tint: ColorProvider, size: Int = 14) =
    Image(ImageProvider(res), contentDescription = null, modifier = GlanceModifier.size(size.dp), colorFilter = ColorFilter.tint(tint))

/** A small tile: an icon and a number (birthdays, or all-day events). */
@Composable
private fun CountTile(icon: Int, n: Int, bg: ColorProvider, fg: ColorProvider) {
    Column(
        GlanceModifier.width(46.dp).fillMaxHeight().background(bg).cornerRadius(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, fg, 18)
        Spacer(GlanceModifier.height(3.dp))
        Text("$n", maxLines = 1, style = TextStyle(color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold))
    }
}

/**
 * "20:15  Cena (già pronta)" on the first line, all the width for the title; on the second the bar and "ancora 25 min",
 * or "tra 40 min" before the next phase, or "Prima fase di domani".
 */
@Composable
private fun PhaseTile(a: Agenda, tileW: Float, modifier: GlanceModifier) {
    val c = GlanceTheme.colors
    val p = a.phase
    val ink = c.onPrimaryContainer
    val ctx = LocalContext.current
    val second = phaseSecondLine(ctx, a)
    Column(
        modifier.background(c.primaryContainer).cornerRadius(16.dp).padding(start = 12.dp, end = 12.dp, top = 7.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (p != null) {
                Text(hm(p.start), maxLines = 1, style = TextStyle(color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.width(8.dp))
            }
            Text(p?.title ?: noPhaseText(ctx, a), maxLines = 1,
                modifier = GlanceModifier.defaultWeight(), style = TextStyle(color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold))
        }
        if (p != null && p.current && !a.tomorrow) {
            Spacer(GlanceModifier.height(5.dp))
            val left = leftText(ctx, p.end - a.now)
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // The bar takes the width the text leaves (about 7 dp a character at 12 sp).
                Bar(p.progress(a.now), tileW - 24f - 8f - left.length * 7f)
                Spacer(GlanceModifier.width(8.dp))
                Text(left, maxLines = 1, style = TextStyle(color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold))
            }
        } else if (second.isNotEmpty()) {
            Spacer(GlanceModifier.height(5.dp))
            Text(second, maxLines = 1, style = TextStyle(color = ink, fontSize = 12.sp, fontWeight = FontWeight.Medium))
        }
    }
}

/** Material 3 progress bar: the done part, a small gap, then the rest. */
@Composable
private fun Bar(progress: Float, barW: Float) {
    val w = barW.coerceAtLeast(24f)
    val done = (w - 4f) * progress
    Row(GlanceModifier.width(w.dp).height(6.dp)) {
        if (done >= 6f) {
            Box(GlanceModifier.width(done.dp).fillMaxHeight().background(GlanceTheme.colors.primary).cornerRadius(3.dp)) {}
            Spacer(GlanceModifier.width(4.dp))
        }
        Box(GlanceModifier.defaultWeight().fillMaxHeight().background(GlanceTheme.colors.widgetBackground).cornerRadius(3.dp)) {}
    }
}

@Composable
private fun Events(a: Agenda, list: List<Ev>, rows: Int) {
    val c = GlanceTheme.colors
    Column(GlanceModifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        if (list.isEmpty()) {
            Text(noEventsText(LocalContext.current, a), maxLines = 1,
                style = TextStyle(color = c.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.Medium))
        } else {
            // All of them when they fit; otherwise one row fewer, and the last line says how many are left.
            val shown = if (list.size > rows) list.take((rows - 1).coerceAtLeast(1)) else list
            shown.forEach { EventRow(it, a) }
            val more = list.size - shown.size
            if (more > 0) {
                Text(moreText(LocalContext.current, more), maxLines = 1,
                    modifier = GlanceModifier.padding(start = 55.dp),
                    style = TextStyle(color = c.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium))
            }
        }
    }
}

@Composable
private fun EventRow(e: Ev, a: Agenda) {
    val c = GlanceTheme.colors
    val past = e.end <= a.now
    val now = e.start <= a.now && a.now < e.end
    val time = eventTime(LocalContext.current, e, a)
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // The colour of the event's calendar, as in Google Calendar.
        Box(GlanceModifier.width(3.dp).height(14.dp).cornerRadius(2.dp)
            .background(if (past) c.outline else ColorProvider(Color(e.color or 0xFF000000.toInt())))) {}
        Spacer(GlanceModifier.width(8.dp))
        Text(time, maxLines = 1, modifier = GlanceModifier.width(44.dp),
            style = TextStyle(color = if (past) c.onSurfaceVariant else c.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold))
        Text(e.title, maxLines = 1, modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(color = if (past) c.onSurfaceVariant else c.onSurface, fontSize = 14.sp,
                fontWeight = if (now) FontWeight.Bold else FontWeight.Normal))
    }
}
