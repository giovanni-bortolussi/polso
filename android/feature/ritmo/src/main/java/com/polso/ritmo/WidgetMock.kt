package com.polso.ritmo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

/**
 * The widget as the settings screen shows it, with the same layout as the real one and a made-up day
 * (the home screen widget itself is drawn by Glance and can't be placed inside an app screen).
 */
@Composable
fun WidgetMock(a: Agenda) {
    // Plain text metrics, as in the widget's TextViews: Material's body style has tall line heights that would cut the phase tile.
    CompositionLocalProvider(LocalTextStyle provides TextStyle.Default) { Mock(a) }
}

@Composable
private fun Mock(a: Agenda) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val fs = LocalDensity.current.fontScale
    // The same colour Glance gives a widget's background: the wallpaper's second accent, very light (or very dark).
    val bg = colorResource(if (isSystemInDarkTheme()) android.R.color.system_accent2_800 else android.R.color.system_accent2_50)
    val muted = cs.onSurfaceVariant
    val bd = a.birthdays?.takeIf { it > 0 }
    val allDay = a.allDay.orEmpty()
    val top = a.phases || bd != null || allDay.isNotEmpty()
    val innerH = 162f
    val tileH = 7f + 20f * fs + 5f + 16f * fs + 8f
    val used = 22f * fs + 6f + (if (top) tileH + 6f else 0f) + 2f
    val rows = ((innerH - used) / (19f * fs)).toInt().coerceIn(1, 8)
    Column(Modifier.fillMaxWidth().height(186.dp).clip(RoundedCornerShape(24.dp)).background(bg).padding(12.dp)) {
        Row(Modifier.fillMaxWidth().height((22f * fs).dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            DayTitle(a, 15)
        }
        Spacer(Modifier.height(6.dp))
        if (top) {
            Row(Modifier.fillMaxWidth().height(tileH.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (a.phases) MockPhaseTile(a, Modifier.weight(1f))
                bd?.let { MockCountTile(R.drawable.ritmo_ic_cake, it, cs.tertiaryContainer, cs.onTertiaryContainer) }
                if (allDay.isNotEmpty()) MockCountTile(R.drawable.ritmo_ic_event, allDay.size, cs.secondaryContainer, cs.onSecondaryContainer)
            }
            Spacer(Modifier.height(6.dp))
        }
        val events = a.events ?: return@Column
        Spacer(Modifier.height(2.dp))
        Column(Modifier.padding(horizontal = 4.dp)) {
            if (events.isEmpty()) {
                Text(noEventsText(ctx, a), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = muted)
                return@Column
            }
            val shown = if (events.size > rows) events.take((rows - 1).coerceAtLeast(1)) else events
            shown.forEach { e ->
                val past = e.end <= a.now
                val now = e.start <= a.now && a.now < e.end
                Row(Modifier.height((19f * fs).dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(3.dp, 14.dp).background(if (past) cs.outline else Color(e.color or 0xFF000000.toInt()), RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(8.dp))
                    Text(eventTime(ctx, e, a), Modifier.width(44.dp),
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (past) muted else cs.primary)
                    Text(e.title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (now) FontWeight.Bold else FontWeight.Normal, color = if (past) muted else cs.onSurface)
                }
            }
            val more = events.size - shown.size
            if (more > 0) Text(moreText(ctx, more), Modifier.padding(start = 55.dp),
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = muted)
        }
    }
}

/** Time and title on the first line; the bar and the time left on the second. */
@Composable
internal fun MockPhaseTile(a: Agenda, modifier: Modifier) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val ink = cs.onPrimaryContainer
    val p = a.phase
    Column(
        modifier.fillMaxHeight().background(cs.primaryContainer, RoundedCornerShape(16.dp)).padding(start = 12.dp, end = 12.dp, top = 7.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (p != null) {
                Text(hm(p.start), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
                Spacer(Modifier.width(8.dp))
            }
            Text(p?.title ?: noPhaseText(ctx, a),
                fontSize = 15.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (p != null) {
            Spacer(Modifier.height(5.dp))
            if (p.current && !a.tomorrow) {
                val f = p.progress(a.now)
                val track = colorResource(if (isSystemInDarkTheme()) android.R.color.system_accent2_800 else android.R.color.system_accent2_50)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).height(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (f > 0.02f) Box(Modifier.weight(f).fillMaxHeight().background(cs.primary, RoundedCornerShape(3.dp)))
                        if (f < 0.98f) Box(Modifier.weight(1f - f).fillMaxHeight().background(track, RoundedCornerShape(3.dp)))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(leftText(ctx, p.end - a.now), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
                }
            } else {
                Text(phaseSecondLine(ctx, a),
                    fontSize = 12.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun MockCountTile(icon: Int, n: Int, bg: Color, fg: Color) {
    Column(
        Modifier.width(46.dp).fillMaxHeight().background(bg, RoundedCornerShape(16.dp)),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = fg)
        Spacer(Modifier.height(3.dp))
        Text("$n", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = fg)
    }
}

/** A sun and "Oggi · venerdì 11 dicembre", or a moon and "Domani · sabato 12 dicembre" in the evening; as on the widget. */
@Composable
internal fun DayTitle(a: Agenda, size: Int) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Icon(painterResource(dayIcon(a)), contentDescription = null, tint = cs.primary, modifier = Modifier.size(size.dp))
    Spacer(Modifier.width(6.dp))
    Text(dayTitle(ctx, a), fontSize = size.sp, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 1)
    Text(" · " + shortDateText(ctx, a.day), fontSize = (size - 3).sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}
