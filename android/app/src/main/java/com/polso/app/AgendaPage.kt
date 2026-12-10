package com.polso.app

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.polso.ritmo.AgendaBuilder
import com.polso.ritmo.AgendaSource
import com.polso.ritmo.CalendarSheet
import com.polso.ritmo.Prefs
import com.polso.ritmo.RitmoWidget
import com.polso.ritmo.RitmoWidgetReceiver
import com.polso.ritmo.Section
import com.polso.ritmo.SettingsStore
import com.polso.ritmo.WidgetMock
import com.polso.ritmo.pick
import com.polso.ritmo.value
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
    val cals = remember { AgendaSource.calendars(ctx) }
    var placed by remember { mutableStateOf(ritmoPlaced(ctx)) }
    var sheet by remember { mutableStateOf<Section?>(null) }
    LifecycleResumeEffect(Unit) {
        placed = ritmoPlaced(ctx)
        onPauseOrDispose { }
    }
    fun update(p: Prefs) {
        prefs = p; SettingsStore.save(ctx, p)
        scope.launch { RitmoWidget.redraw(ctx) }
    }
    val r = SettingsStore.resolve(prefs, cals)
    val preview = AgendaBuilder.sampleFor(ctx, prefs, cals)

    SubPage(stringResource(R.string.agenda_title), onBack) {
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
        item { Hint(stringResource(R.string.agenda_prototype_note)) }
        item { GroupLabel(stringResource(R.string.agenda_group_agenda)) }
        item {
            ListGroup {
                // Phase 2: turning it on asks to read the calendars (and the contacts, only if birthdays come from them).
                ToggleRow(stringResource(R.string.agenda_show_day), stringResource(R.string.agenda_show_day_sub), prefs.enabled) {
                    update(prefs.copy(enabled = it))
                }
            }
        }
        item { GroupLabel(stringResource(R.string.agenda_group_sections)) }
        item {
            ListGroup {
                Section.entries.forEachIndexed { i, s ->
                    if (i > 0) RowDivider()
                    ListRow(stringResource(s.label), value = s.value(ctx, cals, r), onClick = if (prefs.enabled) ({ sheet = s }) else null)
                }
            }
        }
        item { Hint(stringResource(R.string.agenda_sections_hint)) }
        item { GroupLabel(stringResource(R.string.agenda_group_look)) }
        item {
            ListGroup {
                ToggleRow(stringResource(R.string.agenda_show_past), stringResource(R.string.agenda_show_past_sub), prefs.showPast) {
                    update(prefs.copy(showPast = it))
                }
                RowDivider()
                ListRow(stringResource(R.string.agenda_tap), stringResource(R.string.agenda_tap_sub))
            }
        }
        item { GroupLabel(stringResource(R.string.agenda_group_coach)) }
        item {
            ListGroup {
                ToggleRow(stringResource(R.string.agenda_coach_reads), stringResource(R.string.agenda_coach_reads_sub), prefs.coachCanRead) {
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
        CalendarSheet(s, cals, r, onDismiss = { sheet = null }) { id, on -> update(prefs.pick(s, r, id, on)) }
    }
}
