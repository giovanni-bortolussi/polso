package com.polso.app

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

private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val dayFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val whenFmt = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)

/** The page frame every settings sub-page uses: title with a back arrow, then the rows. */
@Composable
internal fun SubPage(title: String, onBack: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    CollapsingPage(title, onBack) { m ->
        LazyColumn(m.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, endPadding(32.dp)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

/** A grey line of explanation under a group. */
@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, lineHeight = 18.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
}

/* ---------------- Settings ---------------- */

/** "14 facts", "1 fact": a count with its word. */
private fun count(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

@Composable
fun SettingsScreen(
    today: LocalDate, profile: Profile,
    onBack: () -> Unit, onProfile: () -> Unit, onCoach: () -> Unit, onNotifications: () -> Unit,
    onWhoop: () -> Unit, onGarmin: () -> Unit, onWeather: () -> Unit, onAgenda: () -> Unit, onMemory: () -> Unit,
    updated: String?, refreshing: Boolean, onRefresh: () -> Unit, onPrivacy: () -> Unit,
) {
    val context = LocalContext.current
    val on = ClaudeSettings.level(context) != Level.OFF
    val coachValue = when {
        !on -> "Off"
        !ClaudeSettings.hasKey(context) -> "Add your key"
        else -> "Claude"
    }
    val about = listOfNotNull(profile.age(today)?.toString(), profile.heightCm?.let { "$it cm" })

    // Goals and what the coach remembers live under You; what is on this phone and the coach's lookups under Privacy.
    SubPage("Settings", onBack) {
        item { GroupLabel("You") }
        item {
            // What the coach remembers (goals, body, how you like to train) lives here, next to About you.
            val onTop = LocalPageOnTop.current
            val notes = remember(onTop) { Facts.all(context).size }
            ListGroup {
                ListRow("About you", value = about.joinToString(" · ").ifEmpty { "Not set" }, onClick = onProfile)
                RowDivider()
                ListRow("What the coach remembers", "Your goals, your body and how you like to train", value = if (notes == 0) null else "$notes", onClick = onMemory)
            }
        }
        item { GroupLabel("Coach") }
        item {
            ListGroup {
                ListRow("Coach", value = coachValue, onClick = onCoach)
                RowDivider()
                MorningToggle()
                RowDivider()
                // Looked at again each time Settings is back on top (after the Notifications page or Android's settings).
                val onTop = LocalPageOnTop.current
                val notes = remember(onTop) { notificationsValue(context) }
                ListRow("Notifications", value = notes, onClick = onNotifications)
            }
        }
        item { GroupLabel("Connections") }
        item {
            ListGroup {
                ListRow("WHOOP", value = when { Whoop.signedIn(context) -> "Connected"; Whoop.hasApp(context) -> "Not signed in"; else -> "Not connected" }, onClick = onWhoop)
                RowDivider()
                ListRow("Garmin", value = if (Garmin.hasKey(context)) "Connected" else "Not connected", onClick = onGarmin)
                RowDivider()
                ListRow("Weather", value = if (!WeatherSettings.on(context)) "Off" else WeatherSettings.home(context)?.name ?: "Set your city", onClick = onWeather)
            }
        }
        item {
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (refreshing) "Reading…" else updated?.let { "Read at $it." } ?: "Not read yet.", style = MaterialTheme.typography.labelMedium, color = Muted)
                if (!refreshing) TextButton(onClick = onRefresh, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Refresh now", style = MaterialTheme.typography.labelMedium) }
            }
        }
        item { GroupLabel(stringResource(R.string.agenda_title)) }
        item {
            // Looked at again each time Settings is back on top.
            val onTop = LocalPageOnTop.current
            val agendaOn = remember(onTop) { com.polso.ritmo.SettingsStore.load(context).enabled }
            ListGroup { ListRow(stringResource(R.string.agenda_title), stringResource(R.string.agenda_row_sub),
                value = stringResource(if (agendaOn) R.string.agenda_on else R.string.agenda_off), onClick = onAgenda) }
        }
        item { GroupLabel("Privacy") }
        item { ListGroup { ListRow("Privacy and your data", "What is on this phone, what the coach sees and looked up, export, delete", onClick = onPrivacy) } }
    }
}

/* ---------------- Privacy: what leaves the phone, your copy, and deleting ---------------- */

@Composable
fun PrivacyScreen(
    onBack: () -> Unit, onSees: () -> Unit, onRequests: () -> Unit, onData: () -> Unit, onLookups: () -> Unit,
) {
    val context = LocalContext.current
    var chatDays by remember { mutableIntStateOf(CoachStore.days(context).size) }
    var facts by remember { mutableIntStateOf(Facts.all(context).size) }
    var factsNote by remember { mutableStateOf<String?>(null) }
    var confirmChats by remember { mutableStateOf(false) }
    var confirmFacts by remember { mutableStateOf(false) }
    val log = remember { ClaudeSettings.log(context) }
    SubPage("Privacy", onBack) {
        item {
            Hint("Your WHOOP and Garmin data stays on this phone, encrypted. Polso sends data only when you ask the coach something (or for the morning note, if you turned it on), " +
                "straight from this phone to Claude with your own key. Anthropic does not train on API data by default. " +
                "For the weather, only a place rounded to about 10 km and a date go to Open-Meteo.")
        }
        item { GroupLabel("Your data") }
        item {
            ListGroup {
                ListRow("What is on this phone", "Everything saved from WHOOP and Garmin", onClick = onData)
                RowDivider()
                ListRow("What the coach looked up", "Each lookup in your data, newest first", onClick = onLookups)
            }
        }
        item { GroupLabel("What the coach gets") }
        item {
            ListGroup {
                ListRow("What the AI sees", "The exact text, word for word", onClick = onSees)
                RowDivider()
                ListRow("Recent requests", value = if (log.isEmpty()) "None yet" else count(log.size, "kept", "kept"), onClick = onRequests)
            }
        }
        item { GroupLabel("Your copy") }
        item {
            ListGroup {
                ListRow("Export what the coach remembers", factsNote ?: "Notes, goals, their history and your profile, as one file", onClick = {
                    factsNote = try { Facts.export(context); "Saved in Downloads" } catch (e: Exception) { "Export failed: ${e.message}" }
                })
            }
        }
        item { GroupLabel("Delete") }
        item {
            ListGroup {
                DangerRow("Delete notes and chats", if (chatDays == 0) "None" else count(chatDays, "day"), chatDays > 0) { confirmChats = true }
                RowDivider()
                DangerRow("Delete what the coach remembers", if (facts == 0) "None" else count(facts, "fact"), facts > 0) { confirmFacts = true }
            }
        }
        item { Hint("Notes and chats are encrypted on this phone. Deleting one doesn't touch the other.") }
    }
    if (confirmChats) AlertDialog(
        onDismissRequest = { confirmChats = false },
        title = { Text("Delete all notes and chats?") },
        text = { Text("$chatDays days of notes and chats will be removed from this phone. This can't be undone.") },
        confirmButton = { TextButton(onClick = { CoachStore.clearChats(context); chatDays = 0; confirmChats = false }) { Text("Delete", color = BadColor) } },
        dismissButton = { TextButton(onClick = { confirmChats = false }) { Text("Cancel") } },
    )
    if (confirmFacts) AlertDialog(
        onDismissRequest = { confirmFacts = false },
        title = { Text("Delete everything the coach remembers?") },
        text = { Text("The coach will forget all $facts facts about you. The history keeps a line saying you did this.") },
        confirmButton = { TextButton(onClick = { Facts.deleteAll(context); facts = 0; confirmFacts = false }) { Text("Delete", color = BadColor) } },
        dismissButton = { TextButton(onClick = { confirmFacts = false }) { Text("Cancel") } },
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
    SubPage("What is on this phone", onBack) {
        item { Hint("Everything Polso saved from WHOOP and Garmin, kept on this phone and encrypted. The coach gets a short summary with every question, " +
            "and can look up more when it needs to: only the rows it asks for are sent to Claude.") }
        item { GroupLabel("On this phone") }
        item {
            ListGroup {
                val c = coverage
                when {
                    c == null -> ListRow("Reading your data…")
                    c.all { it.rows == 0 } -> ListRow("Nothing yet", "Connect WHOOP and Garmin in Settings. The first sync brings everything since January 2025.")
                    else -> c.forEachIndexed { i, r ->
                        if (i > 0) RowDivider()
                        ListRow(r.source + " " + r.what, if (r.rows == 0) "Nothing yet" else "${dataDay(r.first)} to ${dataDay(r.last)}", value = if (r.rows == 0) "" else "%,d".format(Locale.ENGLISH, r.rows))
                    }
                }
            }
        }
        item { GroupLabel("Run detail") }
        item {
            ListGroup {
                ListRow("Km splits and heart rate along each run", when {
                    runs == 0 -> "No runs from Garmin yet."
                    else -> "Saved for $withDetail of $runs runs, with a point every second for $everySecond of them (the others have one every few seconds). " +
                        "Polso downloads the rest while the app is open, newest first."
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
    SubPage("What the coach looked up", onBack) {
        item { Hint("When the summary is not enough, the coach looks things up in your data on this phone. Only the rows it asks for are sent to Claude.") }
        item {
            ListGroup {
                if (looked.isEmpty()) ListRow("Nothing yet", "When the coach looks something up to answer you, it shows here: when, what for, and how many rows it got.")
                looked.forEachIndexed { i, l ->
                    if (i > 0) RowDivider()
                    ListRow(l.why, l.at + (if (l.ok) "" else " · did not work"), value = if (l.ok) count(l.rows, "row") else "")
                }
            }
        }
        item { Hint("The last 50 lookups are kept. Only these words and counts are stored, never the rows themselves.") }
    }
}

/** "2026-03-09" as "9 Mar 2026". */
private fun dataDay(d: String?): String = runCatching { LocalDate.parse(d).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) }.getOrDefault(d ?: "")

/* ---------------- What the AI sees ---------------- */

@Composable
fun AiSeesScreen(days: List<Day>, today: LocalDate, onBack: () -> Unit) {
    val context = LocalContext.current
    var built by remember { mutableStateOf<String?>(null) }
    // The summary is built from the database: off the main thread.
    LaunchedEffect(days) {
        built = withContext(Dispatchers.IO) {
            runCatching { Coach.chatInstructions(context, today) + "\n\n" + Coach.context(context, days, today) }.getOrElse { "Could not build the text: ${it.message}" }
        }
    }
    val text = built ?: "Building the summary…"
    var copied by remember { mutableStateOf(false) }
    SubPage("What the AI sees", onBack) {
        item { Hint("This is the text the coach gets with every question, word for word: its instructions, what each kind of data means, and a summary of your data. " +
            "When that is not enough, it can ask this phone for more rows. Each lookup is listed in Settings › Privacy › What the coach looked up.") }
        item {
            ListGroup {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${text.length} characters · ${ClaudeSettings.brainTitle(context)}", style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("What the AI sees", text))
                        copied = true
                    }) { Text(if (copied) "Copied" else "Copy") }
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
    SubPage("Recent requests", onBack) {
        item { Hint("Every time Polso asked the coach something, newest first. Only when, which AI and the cost are kept, never your data.") }
        item {
            ListGroup {
                if (log.isEmpty()) ListRow("Nothing sent yet", "Requests show up here after the coach writes a note or an answer.")
                log.forEachIndexed { i, s ->
                    if (i > 0) RowDivider()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.at, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text("%,d characters sent".format(Locale.ENGLISH, s.chars), style = MaterialTheme.typography.labelMedium, color = Muted)
                        }
                        ModelPill(s.model)
                        Text(when { s.model == OLD_NANO -> "free"; s.usd > 0 -> "$" + "%.3f".format(Locale.ENGLISH, s.usd); else -> "failed" },
                            style = MaterialTheme.typography.bodySmall, color = if (s.usd <= 0 && s.model != OLD_NANO) BadColor else Muted,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(64.dp))
                    }
                }
            }
        }
    }
}
