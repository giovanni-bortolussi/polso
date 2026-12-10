package com.polso.app

import androidx.compose.ui.res.pluralStringResource

import com.polso.ui.*
import com.polso.feature.polso.R

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthFmt: DateTimeFormatter get() = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
private val dayFmt: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
private val whenFmt: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())



/* ---------------- Settings ---------------- */


@Composable
fun SettingsScreen(
    today: LocalDate, profile: Profile,
    onBack: () -> Unit, onProfile: () -> Unit, onCoach: () -> Unit, onNotifications: () -> Unit,
    onWhoop: () -> Unit, onGarmin: () -> Unit, onWeather: () -> Unit, onAgenda: () -> Unit, onMemory: () -> Unit,
    updated: String?, refreshing: Boolean, onRefresh: () -> Unit, onPrivacy: () -> Unit,
) {
    val context = LocalContext.current
    val agendaSlot = LocalAgenda.current
    val agendaAvailable = remember { agendaSlot.isAvailable(context) }
    val on = ClaudeSettings.level(context) != Level.OFF
    val coachValue = when {
        !on -> stringResource(R.string.common_off)
        !ClaudeSettings.hasKey(context) -> stringResource(R.string.settings_coach_add_key)
        else -> "Claude"
    }
    val about = listOfNotNull(profile.age(today)?.toString(), profile.heightCm?.let { "$it cm" })

    // Goals and what the coach remembers live under You; what is on this phone and the coach's lookups under Privacy.
    SubPage(stringResource(R.string.settings_title), onBack) {
        item { GroupLabel(stringResource(R.string.settings_you)) }
        item {
            // What the coach remembers (goals, body, how you like to train) lives here, next to About you.
            val onTop = LocalPageOnTop.current
            val notes = remember(onTop) { Facts.all(context).size }
            ListGroup {
                ListRow(stringResource(R.string.settings_about_you), value = about.joinToString(" · ").ifEmpty { stringResource(R.string.common_not_set) }, onClick = onProfile)
                RowDivider()
                ListRow(stringResource(R.string.settings_remembers), stringResource(R.string.settings_remembers_sub), value = if (notes == 0) null else "$notes", onClick = onMemory)
            }
        }
        item { GroupLabel(stringResource(R.string.settings_coach)) }
        item {
            ListGroup {
                ListRow(stringResource(R.string.settings_coach), value = coachValue, onClick = onCoach)
                RowDivider()
                MorningToggle()
                RowDivider()
                // Looked at again each time Settings is back on top (after the Notifications page or Android's settings).
                val onTop = LocalPageOnTop.current
                val notes = remember(onTop) { notificationsValue(context) }
                ListRow(stringResource(R.string.settings_notifications), value = notes, onClick = onNotifications)
            }
        }
        item { GroupLabel(stringResource(R.string.settings_connections)) }
        item {
            ListGroup {
                ListRow("WHOOP", value = when { Whoop.signedIn(context) -> stringResource(R.string.common_connected); Whoop.hasApp(context) -> stringResource(R.string.settings_whoop_not_signed_in); else -> stringResource(R.string.common_not_connected) }, onClick = onWhoop)
                RowDivider()
                ListRow("Garmin", value = stringResource(if (Garmin.hasKey(context)) R.string.common_connected else R.string.common_not_connected), onClick = onGarmin)
                RowDivider()
                ListRow(stringResource(R.string.settings_weather), value = if (!WeatherSettings.on(context)) stringResource(R.string.common_off) else WeatherSettings.home(context)?.name ?: stringResource(R.string.settings_weather_set_city), onClick = onWeather)
            }
        }
        item {
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (refreshing) stringResource(R.string.settings_reading) else updated?.let { stringResource(R.string.settings_read_at, it) } ?: stringResource(R.string.settings_not_read), style = MaterialTheme.typography.labelMedium, color = Muted)
                if (!refreshing) TextButton(onClick = onRefresh, contentPadding = PaddingValues(horizontal = 6.dp)) { Text(stringResource(R.string.settings_refresh), style = MaterialTheme.typography.labelMedium) }
            }
        }
        // The agenda's group only where the build has it (not in releases while it is a prototype).
        if (agendaAvailable) {
            item { GroupLabel(stringResource(R.string.agenda_title)) }
            item {
                // Looked at again each time Settings is back on top.
                val onTop = LocalPageOnTop.current
                val agendaOn = remember(onTop) { agendaSlot.isOn(context) }
                ListGroup { ListRow(stringResource(R.string.agenda_title), stringResource(R.string.agenda_row_sub),
                    value = stringResource(if (agendaOn) R.string.agenda_on else R.string.agenda_off), onClick = onAgenda) }
            }
        }
        item { GroupLabel(stringResource(R.string.settings_privacy)) }
        item { ListGroup { ListRow(stringResource(R.string.settings_privacy_row), stringResource(R.string.settings_privacy_row_sub), onClick = onPrivacy) } }
    }
}

/* ---------------- Privacy: what leaves the phone, your copy, and deleting ---------------- */

@Composable
fun PrivacyScreen(
    onBack: () -> Unit, onSees: () -> Unit, onRequests: () -> Unit, onData: () -> Unit, onLookups: () -> Unit,
) {
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    var chatDays by remember { mutableIntStateOf(CoachStore.days(context).size) }
    var facts by remember { mutableIntStateOf(Facts.all(context).size) }
    var factsNote by remember { mutableStateOf<String?>(null) }
    var confirmChats by remember { mutableStateOf(false) }
    var confirmFacts by remember { mutableStateOf(false) }
    val log = remember { ClaudeSettings.log(context) }
    SubPage(stringResource(R.string.settings_privacy), onBack) {
        item {
            Hint(stringResource(R.string.privacy_intro))
        }
        item { GroupLabel(stringResource(R.string.privacy_your_data)) }
        item {
            ListGroup {
                ListRow(stringResource(R.string.privacy_on_phone), stringResource(R.string.privacy_on_phone_sub), onClick = onData)
                RowDivider()
                ListRow(stringResource(R.string.privacy_looked_up), stringResource(R.string.privacy_looked_up_sub), onClick = onLookups)
            }
        }
        item { GroupLabel(stringResource(R.string.privacy_coach_gets)) }
        item {
            ListGroup {
                ListRow(stringResource(R.string.privacy_ai_sees), stringResource(R.string.privacy_ai_sees_sub), onClick = onSees)
                RowDivider()
                ListRow(stringResource(R.string.privacy_requests), value = if (log.isEmpty()) stringResource(R.string.privacy_none_yet) else pluralStringResource(R.plurals.plural_kept, log.size, log.size), onClick = onRequests)
            }
        }
        item { GroupLabel(stringResource(R.string.privacy_your_copy)) }
        item {
            ListGroup {
                ListRow(stringResource(R.string.privacy_export), factsNote ?: stringResource(R.string.privacy_export_sub), onClick = {
                    factsNote = try { Facts.export(context); res.getString(R.string.privacy_export_saved) } catch (e: Exception) { res.getString(R.string.privacy_export_failed, e.message.orEmpty()) }
                })
            }
        }
        item { GroupLabel(stringResource(R.string.privacy_delete)) }
        item {
            ListGroup {
                DangerRow(stringResource(R.string.privacy_delete_chats), if (chatDays == 0) stringResource(R.string.common_none) else pluralStringResource(R.plurals.plural_days, chatDays, chatDays), chatDays > 0) { confirmChats = true }
                RowDivider()
                DangerRow(stringResource(R.string.privacy_delete_facts), if (facts == 0) stringResource(R.string.common_none) else pluralStringResource(R.plurals.plural_facts, facts, facts), facts > 0) { confirmFacts = true }
            }
        }
        item { Hint(stringResource(R.string.privacy_delete_hint)) }
    }
    if (confirmChats) AlertDialog(
        onDismissRequest = { confirmChats = false },
        title = { Text(stringResource(R.string.privacy_delete_chats_q)) },
        text = { Text(pluralStringResource(R.plurals.privacy_delete_chats_text, chatDays, chatDays)) },
        confirmButton = { TextButton(onClick = { CoachStore.clearChats(context); chatDays = 0; confirmChats = false }) { Text(stringResource(R.string.common_delete), color = BadColor) } },
        dismissButton = { TextButton(onClick = { confirmChats = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
    if (confirmFacts) AlertDialog(
        onDismissRequest = { confirmFacts = false },
        title = { Text(stringResource(R.string.privacy_delete_facts_q)) },
        text = { Text(pluralStringResource(R.plurals.privacy_delete_facts_text, facts, facts)) },
        confirmButton = { TextButton(onClick = { Facts.deleteAll(context); facts = 0; confirmFacts = false }) { Text(stringResource(R.string.common_delete), color = BadColor) } },
        dismissButton = { TextButton(onClick = { confirmFacts = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** A red row that deletes something, greyed out when there's nothing to delete. */
@Composable
private fun DangerRow(title: String, value: String, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RowTileShape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = if (enabled) BadColor else Muted, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Muted)
    }
}

/* ---------------- Your data: what is on this phone, and what the coach looked at ---------------- */

@Composable
fun DataScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var coverage by remember { mutableStateOf<List<Coverage>?>(null) }
    var runs by remember { mutableIntStateOf(0) }
    var withDetail by remember { mutableIntStateOf(0) }
    var everySecond by remember { mutableIntStateOf(0) }
    val detailNote = remember { GarminDetailSync.lastNote(context) }
    // Building the tables reads every record since January 2025: off the main thread.
    LaunchedEffect(Unit) {
        val c = withContext(Dispatchers.IO) {
            runs = GarminStore.runs(GarminStore.load(context)).size
            withDetail = GarminDetailStore.count(context)
            everySecond = withDetail - GarminDetailStore.thin(context).size
            runCatching { Data.coverage(context) }.getOrDefault(emptyList())
        }
        coverage = c
    }
    SubPage(stringResource(R.string.privacy_on_phone), onBack) {
        item { Hint(stringResource(R.string.data_hint)) }
        item { GroupLabel(stringResource(R.string.data_on_phone)) }
        item {
            ListGroup {
                val c = coverage
                when {
                    c == null -> ListRow(stringResource(R.string.data_reading))
                    c.all { it.rows == 0 } -> ListRow(stringResource(R.string.common_nothing_yet), stringResource(R.string.data_nothing_sub))
                    else -> c.forEachIndexed { i, r ->
                        if (i > 0) RowDivider()
                        ListRow(r.source + " " + r.what, if (r.rows == 0) stringResource(R.string.common_nothing_yet) else stringResource(R.string.data_range, dataDay(r.first), dataDay(r.last)), value = if (r.rows == 0) "" else "%,d".format(screenLocale(), r.rows))
                    }
                }
            }
        }
        item { GroupLabel(stringResource(R.string.data_run_detail)) }
        item {
            ListGroup {
                ListRow(stringResource(R.string.data_splits), when {
                    runs == 0 -> stringResource(R.string.data_no_runs)
                    else -> stringResource(R.string.data_detail_saved, withDetail, runs, everySecond)
                } + (detailNote?.let { " $it" } ?: ""))
            }
        }
    }
}

/* ---------------- What the coach looked up ---------------- */

@Composable
fun LookupsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val looked = remember { LookupLog.all(context) }
    SubPage(stringResource(R.string.privacy_looked_up), onBack) {
        item { Hint(stringResource(R.string.lookups_hint)) }
        item {
            ListGroup {
                if (looked.isEmpty()) ListRow(stringResource(R.string.common_nothing_yet), stringResource(R.string.lookups_empty))
                looked.forEachIndexed { i, l ->
                    if (i > 0) RowDivider()
                    ListRow(l.why, l.at + (if (l.ok) "" else stringResource(R.string.lookups_failed)), value = if (l.ok) pluralStringResource(R.plurals.plural_rows, l.rows, l.rows) else "")
                }
            }
        }
        item { Hint(stringResource(R.string.lookups_kept)) }
    }
}

/** "2026-03-09" as "9 Mar 2026". */
private fun dataDay(d: String?): String = runCatching { LocalDate.parse(d).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())) }.getOrDefault(d ?: "")

/* ---------------- What the AI sees ---------------- */

@Composable
fun AiSeesScreen(days: List<Day>, today: LocalDate, onBack: () -> Unit) {
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    var built by remember { mutableStateOf<String?>(null) }
    // The summary is built from the database: off the main thread.
    LaunchedEffect(days) {
        built = withContext(Dispatchers.IO) {
            runCatching { Coach.chatInstructions(context, today) + "\n\n" + Coach.context(context, days, today) }.getOrElse { res.getString(R.string.sees_error, it.message.orEmpty()) }
        }
    }
    val text = built ?: stringResource(R.string.sees_building)
    var copied by remember { mutableStateOf(false) }
    SubPage(stringResource(R.string.privacy_ai_sees), onBack) {
        item { Hint(stringResource(R.string.sees_hint)) }
        item {
            ListGroup {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.sees_chars, "%,d".format(screenLocale(), text.length), ClaudeSettings.brainTitle(context)), style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(res.getString(R.string.privacy_ai_sees), text))
                        copied = true
                    }) { Text(stringResource(if (copied) R.string.common_copied else R.string.common_copy)) }
                }
                SelectionContainer {
                    Text(text, style = MaterialTheme.typography.labelMedium, lineHeight = 18.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.small).padding(12.dp))
                }
            }
        }
    }
}

/* ---------------- Recent requests ---------------- */

@Composable
fun RequestsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val log = remember { ClaudeSettings.log(context) }
    SubPage(stringResource(R.string.privacy_requests), onBack) {
        item { Hint(stringResource(R.string.requests_hint)) }
        item {
            ListGroup {
                if (log.isEmpty()) ListRow(stringResource(R.string.requests_empty), stringResource(R.string.requests_empty_sub))
                log.forEachIndexed { i, s ->
                    if (i > 0) RowDivider()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.at, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(stringResource(R.string.requests_chars, "%,d".format(screenLocale(), s.chars)), style = MaterialTheme.typography.labelMedium, color = Muted)
                        }
                        ModelPill(s.model)
                        Text(when { s.model == OLD_NANO -> stringResource(R.string.requests_free); s.usd > 0 -> "$" + "%.3f".format(screenLocale(), s.usd); else -> stringResource(R.string.requests_failed) },
                            style = MaterialTheme.typography.bodySmall, color = if (s.usd <= 0 && s.model != OLD_NANO) BadColor else Muted,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(64.dp))
                    }
                }
            }
        }
    }
}
