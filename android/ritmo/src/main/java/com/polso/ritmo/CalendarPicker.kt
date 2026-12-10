package com.polso.ritmo

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** "None" in the pickers. */
private const val NONE = -1L

/** The four sections of the agenda, each shown only when a calendar is chosen for it. */
enum class Section(val label: Int, val title: Int, val multi: Boolean, val about: Int) {
    PHASES(R.string.ritmo_phases, R.string.ritmo_phases_pick, false, R.string.ritmo_phases_about),
    BIRTHDAYS(R.string.ritmo_birthdays_title, R.string.ritmo_birthdays_pick, false, R.string.ritmo_birthdays_about),
    ALL_DAY(R.string.ritmo_all_day_title, R.string.ritmo_all_day_pick, true, R.string.ritmo_all_day_about),
    EVENTS(R.string.ritmo_events, R.string.ritmo_events_pick, true, R.string.ritmo_events_about),
}

@Composable
fun Section.icon(): Painter = when (this) {
    Section.PHASES -> painterResource(R.drawable.ritmo_ic_phase)
    Section.BIRTHDAYS -> painterResource(R.drawable.ritmo_ic_cake)
    Section.ALL_DAY -> painterResource(R.drawable.ritmo_ic_event)
    Section.EVENTS -> rememberVectorPainter(Icons.AutoMirrored.Filled.List)
}

/** What is chosen for [s], in a few words: "None", "Work, Personal", "Work, Personal and 2 more". */
fun Section.value(c: Context, cals: List<Cal>, r: Resolved): String = when (this) {
    Section.PHASES -> names(c, cals, setOfNotNull(r.phase))
    Section.BIRTHDAYS -> if (r.birthday == CONTACTS) c.getString(R.string.ritmo_google_contacts) else names(c, cals, setOfNotNull(r.birthday))
    Section.ALL_DAY -> names(c, cals, r.allDay)
    Section.EVENTS -> names(c, cals, r.events)
}

private fun names(c: Context, cals: List<Cal>, ids: Set<Long>): String {
    val n = cals.filter { it.id in ids }.map { it.name }
    return when {
        n.isEmpty() -> c.getString(R.string.ritmo_none)
        n.size <= 2 -> n.joinToString(", ")
        else -> c.resources.getQuantityString(R.plurals.ritmo_names_more, n.size - 2, n.take(2).joinToString(", "), n.size - 2)
    }
}

/** The choices after picking [id] (on or off) for [s]. */
fun Prefs.pick(s: Section, r: Resolved, id: Long, on: Boolean): Prefs = when (s) {
    Section.EVENTS -> copy(eventCals = if (on) r.events + id else r.events - id)
    Section.ALL_DAY -> copy(allDayCals = if (on) r.allDay + id else r.allDay - id)
    Section.PHASES -> copy(phaseCal = id.takeIf { it != NONE })
    Section.BIRTHDAYS -> copy(birthdaySource = id.takeIf { it != NONE })
}

private val rowColors @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

/** A round tile with the section's icon. */
@Composable
fun SectionIcon(s: Section) = Box(
    Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center,
) { Icon(s.icon(), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }

/** What the section shows, then its calendars to choose from: one (phases, birthdays) or several (all day, events). */
@Composable
fun CalendarSheet(s: Section, cals: List<Cal>, r: Resolved, onDismiss: () -> Unit, onPick: (Long, Boolean) -> Unit) {
    val selected: Set<Long> = when (s) {
        Section.EVENTS -> r.events
        Section.ALL_DAY -> r.allDay
        Section.PHASES -> setOf(r.phase ?: NONE)
        Section.BIRTHDAYS -> setOf(r.birthday ?: NONE)
    }
    // The phases and birthdays calendars are not offered for events, and the other way round, so nothing shows twice.
    val list = when (s) {
        Section.EVENTS, Section.ALL_DAY -> cals.filter { it.id != r.phase && it.id != r.birthday }
        else -> cals
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionIcon(s)
            Spacer(Modifier.size(16.dp))
            Text(stringResource(s.label), style = MaterialTheme.typography.titleLarge)
        }
        Text(stringResource(s.about), Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(s.title), Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.navigationBarsPadding()) {
            if (s == Section.BIRTHDAYS) item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ritmo_google_contacts)) },
                    supportingContent = { Text(stringResource(R.string.ritmo_google_contacts_sub)) },
                    leadingContent = { RadioButton(selected = CONTACTS in selected, onClick = { onPick(CONTACTS, true) }) },
                    colors = rowColors, modifier = Modifier.clickable { onPick(CONTACTS, true) },
                )
            }
            if (!s.multi) item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ritmo_none)) },
                    leadingContent = { RadioButton(selected = NONE in selected, onClick = { onPick(NONE, true) }) },
                    colors = rowColors, modifier = Modifier.clickable { onPick(NONE, true) },
                )
            }
            items(list, key = { it.id }) { cal ->
                val on = cal.id in selected
                ListItem(
                    headlineContent = { Text(cal.name) },
                    supportingContent = { Text(cal.account, maxLines = 1) },
                    leadingContent = {
                        if (s.multi) Checkbox(checked = on, onCheckedChange = { onPick(cal.id, it) })
                        else RadioButton(selected = on, onClick = { onPick(cal.id, true) })
                    },
                    trailingContent = { Box(Modifier.size(14.dp).background(Color(cal.color), CircleShape)) },
                    colors = rowColors, modifier = Modifier.clickable { onPick(cal.id, if (s.multi) !on else true) },
                )
            }
        }
    }
}
