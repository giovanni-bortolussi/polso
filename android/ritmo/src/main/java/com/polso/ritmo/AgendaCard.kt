package com.polso.ritmo

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How many events the Today card lists before "+n more events". */
private const val CARD_EVENTS = 4

/**
 * The Agenda card on Polso's Today screen: the same [Agenda] the widget draws, laid out for a card.
 * On top the phase of the day (with the time left), and beside it birthdays and all-day events when there are any;
 * then the next events. A tap opens the phone's calendar app on today. [container] is the host app's card colour.
 */
@Composable
fun AgendaCard(a: Agenda, container: Color, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val fs = LocalDensity.current.fontScale
    val bd = a.birthdays?.takeIf { it > 0 }
    val allDay = a.allDay.orEmpty()
    val top = a.phases || bd != null || allDay.isNotEmpty()
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(container)
            .clickable(role = Role.Button, onClickLabel = null, onClick = onOpen).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ritmo_card_title).uppercase(LocalConfiguration.current.locales[0]),
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (a.tomorrow) Text(stringResource(R.string.ritmo_tomorrow),
                Modifier.background(cs.primary, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 1.dp),
                fontSize = 11.sp, fontWeight = FontWeight.Bold, color = cs.onPrimary)
        }
        if (top) {
            Row(Modifier.fillMaxWidth().height((7f + 20f * fs + 5f + 16f * fs + 8f + 8f).dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (a.phases) MockPhaseTile(a, Modifier.weight(1f))
                else Spacer(Modifier.weight(1f))
                bd?.let { MockCountTile(R.drawable.ritmo_ic_cake, it, cs.tertiaryContainer, cs.onTertiaryContainer) }
                if (allDay.isNotEmpty()) MockCountTile(R.drawable.ritmo_ic_event, allDay.size, cs.secondaryContainer, cs.onSecondaryContainer)
            }
        }
        // Who has a birthday is not shown (only how many), as on the widget; the all-day events are named here, where there is room.
        if (allDay.isNotEmpty()) Text(allDay.joinToString(" · "), fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp))
        val events = a.events ?: return@Column
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (events.isEmpty()) {
                Text(noEventsText(ctx, a), fontSize = 14.sp, color = cs.onSurfaceVariant)
                return@Column
            }
            val shown = if (events.size > CARD_EVENTS) events.take(CARD_EVENTS - 1) else events
            shown.forEach { e ->
                val past = e.end <= a.now
                val now = e.start <= a.now && a.now < e.end
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(4.dp, 18.dp).background(if (past) cs.outline else Color(e.color or 0xFF000000.toInt()), RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(10.dp))
                    Text(eventTime(ctx, e, a), Modifier.width(48.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = if (past) cs.onSurfaceVariant else cs.primary)
                    Text(e.title, Modifier.weight(1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (now) FontWeight.SemiBold else FontWeight.Normal, color = if (past) cs.onSurfaceVariant else cs.onSurface)
                    Spacer(Modifier.width(8.dp))
                    Text("${hm(e.start)}–${hm(e.end)}", fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 1)
                }
            }
            val more = events.size - shown.size
            if (more > 0) Text(moreText(ctx, more), Modifier.padding(start = 62.dp), fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
    }
}
