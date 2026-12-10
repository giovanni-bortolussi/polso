package com.polso.ritmo

import com.polso.ui.*

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch

private fun ritmoPlaced(c: Context) =
    AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, RitmoWidgetReceiver::class.java)).isNotEmpty()

/**
 * Settings › Agenda: Ritmo's settings, now part of Polso. Turn the agenda on, choose a calendar for each section, and decide
 * whether the coach may read it (off unless you turn it on). A preview of the widget on a made-up day sits on top.
 * The widget's "Reconfigure" opens this page.
 */
@Composable
fun AgendaScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var prefs by remember { mutableStateOf(SettingsStore.load(ctx)) }
    // The made-up calendars (demo mode) are there at once; the phone's are read off the main thread.
    var cals by remember { mutableStateOf(if (prefs.sample) CalendarSource.sample(ctx) else emptyList()) }
    var placed by remember { mutableStateOf(ritmoPlaced(ctx)) }
    var calendarAccess by remember { mutableStateOf(CalendarSource.granted(ctx)) }
    var contactsAccess by remember { mutableStateOf(ContactsSource.granted(ctx)) }
    var refused by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<Section?>(null) }
    // Read again each time the page comes back (for example after allowing the calendars in the phone's settings).
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        placed = ritmoPlaced(ctx)
        calendarAccess = CalendarSource.granted(ctx)
        contactsAccess = ContactsSource.granted(ctx)
        resumes++
        onPauseOrDispose { }
    }
    LaunchedEffect(resumes, calendarAccess, prefs.enabled) {
        if (prefs.enabled) cals = withContext(Dispatchers.IO) { AgendaSource.calendars(ctx) }
    }
    fun update(p: Prefs) {
        prefs = p; SettingsStore.save(ctx, p)
        scope.launch { RitmoWidget.redraw(ctx) }
    }
    // Turning the agenda on asks to read the calendars; it turns on only if you allow it.
    val askCalendars = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        calendarAccess = ok; refused = !ok
        if (ok) update(prefs.copy(enabled = true))
    }
    // Birthdays from Google Contacts ask to read the contacts, only when you choose them.
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        contactsAccess = ok
        if (ok) update(prefs.copy(birthdaySource = CONTACTS))
    }
    fun turn(on: Boolean) {
        when {
            !on -> {
                update(prefs.copy(enabled = false))
                // Off means off: Android takes back the calendar and contacts permissions the next time Polso closes.
                if (!prefs.sample) ctx.revokeSelfPermissionsOnKill(listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.READ_CONTACTS))
            }
            prefs.sample || CalendarSource.granted(ctx) -> update(prefs.copy(enabled = true))
            else -> askCalendars.launch(Manifest.permission.READ_CALENDAR)
        }
    }
    val r = SettingsStore.resolve(prefs, cals)
    val preview = AgendaBuilder.sampleFor(ctx, prefs, cals)

    SubPage(stringResource(R.string.agenda_group_agenda), onBack) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(28.dp)).padding(16.dp)) {
                    WidgetMock(preview)
                }
                if (placed) Hint(stringResource(R.string.agenda_widget_placed))
                else PolsoButton(stringResource(R.string.agenda_add_widget), {
                    val awm = AppWidgetManager.getInstance(ctx)
                    if (awm.isRequestPinAppWidgetSupported) awm.requestPinAppWidget(ComponentName(ctx, RitmoWidgetReceiver::class.java), null, null)
                }, soft = true)
            }
        }
        item { GroupLabel(stringResource(R.string.agenda_group_agenda)) }
        item {
            ListGroup {
                // Phase 2: turning it on asks to read the calendars (and the contacts, only if birthdays come from them).
                ToggleRow(stringResource(R.string.agenda_show_day), stringResource(R.string.agenda_show_day_sub), prefs.enabled) { turn(it) }
            }
        }
        // The calendars were refused, or taken back in the phone's settings: say how to allow them again.
        if ((refused && !prefs.enabled) || (prefs.enabled && !prefs.sample && !calendarAccess)) item {
            ListGroup {
                ListRow(stringResource(R.string.agenda_no_access), stringResource(R.string.agenda_no_access_sub), onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                })
            }
        }
        item { GroupLabel(stringResource(R.string.agenda_group_sections)) }
        item {
            ListGroup {
                Section.entries.forEachIndexed { i, s ->
                    if (i > 0) RowDivider()
                    ListRow(stringResource(s.label), value = s.value(ctx, cals, r), onClick = { sheet = s }, enabled = prefs.enabled)
                }
            }
        }
        item { Hint(stringResource(if (prefs.enabled) R.string.agenda_sections_hint else R.string.agenda_turn_on_first)) }
        item { GroupLabel(stringResource(R.string.agenda_group_look)) }
        item {
            ListGroup {
                ToggleRow(stringResource(R.string.agenda_show_past), stringResource(R.string.agenda_show_past_sub), prefs.showPast, enabled = prefs.enabled) {
                    update(prefs.copy(showPast = it))
                }
                RowDivider()
                ListRow(stringResource(R.string.agenda_tap), stringResource(R.string.agenda_tap_sub), enabled = prefs.enabled)
            }
        }
        item { GroupLabel(stringResource(R.string.agenda_group_coach)) }
        item {
            ListGroup {
                ToggleRow(stringResource(R.string.agenda_coach_reads), stringResource(R.string.agenda_coach_reads_sub), prefs.coachCanRead, enabled = prefs.enabled) {
                    update(prefs.copy(coachCanRead = it))
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Lock, null, Modifier.size(16.dp).padding(top = 2.dp), tint = Muted)
                Spacer(Modifier.size(10.dp))
                Text(stringResource(R.string.agenda_privacy), style = MaterialTheme.typography.labelMedium, color = Muted)
            }
        }
    }

    sheet?.let { s ->
        CalendarSheet(s, cals, r, onDismiss = { sheet = null }) { id, on ->
            if (s == Section.BIRTHDAYS && id == CONTACTS && !prefs.sample && !contactsAccess) askContacts.launch(Manifest.permission.READ_CONTACTS)
            else update(prefs.pick(s, r, id, on))
        }
    }
}
