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
    days: List<Day>, today: LocalDate, goal: Goal?, profile: Profile,
    onBack: () -> Unit, onGoal: () -> Unit, onProfile: () -> Unit, onCoach: () -> Unit, onMorning: () -> Unit, onKnows: () -> Unit,
    onData: () -> Unit, onWhoop: () -> Unit, onGarmin: () -> Unit, updated: String?, refreshing: Boolean, onRefresh: () -> Unit, onPrivacy: () -> Unit,
) {
    val context = LocalContext.current
    val facts = remember { Facts.all(context).size }
    val on = ClaudeSettings.level(context) != Level.OFF
    val coachValue = when {
        !on -> "Off"
        !ClaudeSettings.hasKey(context) -> "Add your key"
        else -> "Claude"
    }
    val morningValue = when {
        !ClaudeSettings.coachOn(context) -> "Needs the coach"
        MorningBrief.on(context) -> "7 to 10"
        else -> "Off"
    }
    val about = listOfNotNull(profile.age(today)?.toString(), profile.heightCm?.let { "$it cm" })

    SubPage("Settings", onBack) {
        item { GroupLabel("You") }
        item {
            ListGroup {
                ListRow("Goal", value = goal?.title() ?: "Not set", onClick = onGoal)
                RowDivider()
                ListRow("About you", value = about.joinToString(" · ").ifEmpty { "Not set" }, onClick = onProfile)
            }
        }
        item { GroupLabel("Coach") }
        item {
            ListGroup {
                ListRow("Coach", value = coachValue, onClick = onCoach)
                RowDivider()
                ListRow("Morning note", value = morningValue, onClick = onMorning)
                RowDivider()
                ListRow("What the coach remembers", value = if (facts == 0) "Nothing yet" else count(facts, "fact"), onClick = onKnows)
            }
        }
        item { GroupLabel("Your data") }
        item {
            ListGroup {
                ListRow("WHOOP", value = when { Whoop.signedIn(context) -> "Signed in"; Whoop.hasApp(context) -> "Not signed in"; else -> "Off" }, onClick = onWhoop)
                RowDivider()
                ListRow("Garmin", value = if (Garmin.hasKey(context)) "Key saved" else "Off", onClick = onGarmin)
                RowDivider()
                ListRow("What is on this phone", value = if (days.isEmpty()) "Nothing yet" else count(days.size, "day"), onClick = onData)
            }
        }
        item {
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (refreshing) "Reading…" else updated?.let { "Read at $it." } ?: "Not read yet.", style = MaterialTheme.typography.labelMedium, color = Muted)
                if (!refreshing) TextButton(onClick = onRefresh, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Refresh now", style = MaterialTheme.typography.labelMedium) }
            }
        }
        item { GroupLabel("Privacy") }
        item { ListGroup { ListRow("Privacy and your data", value = "Export, delete", onClick = onPrivacy) } }
    }
}

/* ---------------- Privacy: what leaves the phone, your copy, and deleting ---------------- */

@Composable
fun PrivacyScreen(
    onBack: () -> Unit, onSees: () -> Unit, onRequests: () -> Unit, onData: () -> Unit,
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
                "straight from this phone to Claude with your own key. Anthropic does not train on API data by default.")
        }
        item { GroupLabel("What the coach gets") }
        item {
            ListGroup {
                ListRow("What the AI sees", "The exact text, word for word", onClick = onSees)
                RowDivider()
                ListRow("What the coach looked up", "Each lookup in your data, newest first", onClick = onData)
                RowDivider()
                ListRow("Recent requests", value = if (log.isEmpty()) "None yet" else count(log.size, "kept", "kept"), onClick = onRequests)
            }
        }
        item { GroupLabel("Your copy") }
        item {
            ListGroup {
                ListRow("Export what the coach remembers", factsNote ?: "Facts, history, goal and profile, as one file", onClick = {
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
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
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
    val detailNote = remember { GarminDetailSync.lastNote(context) }
    val looked = remember { LookupLog.all(context) }
    // Building the tables reads nine months of records: off the main thread.
    LaunchedEffect(Unit) {
        val c = withContext(Dispatchers.IO) {
            runs = GarminStore.runs(GarminStore.load(context)).size
            withDetail = GarminDetailStore.count(context)
            runCatching { Data.coverage(context) }.getOrDefault(emptyList())
        }
        coverage = c
    }
    SubPage("Your data", onBack) {
        item { Hint("Everything Polso saved from WHOOP and Garmin, kept on this phone and encrypted. The coach gets a short summary with every question, " +
            "and can look up more when it needs to: only the rows it asks for are sent to Claude.") }
        item { GroupLabel("On this phone") }
        item {
            ListGroup {
                val c = coverage
                when {
                    c == null -> ListRow("Reading your data…")
                    c.all { it.rows == 0 } -> ListRow("Nothing yet", "Connect WHOOP and Garmin in Settings. The first sync brings the last 9 months.")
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
                    else -> "Saved for $withDetail of $runs runs. Polso fetches a few more each time you open it, newest first."
                } + (detailNote?.let { " $it" } ?: ""))
            }
        }
        item { GroupLabel("What the coach looked up") }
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
            "When that is not enough, it can ask this phone for more rows. Each lookup is listed in Settings › What is on this phone.") }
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

/* ---------------- What the coach knows ---------------- */

@Composable
fun KnowsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val facts = remember(version) { Facts.all(context) }
    val history = remember(version) { Facts.history(context) }
    var query by remember { mutableStateOf("") }
    var newFact by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Fact?>(null) }
    var allHistory by remember { mutableStateOf(false) }
    val shown = facts.filter { query.isBlank() || it.text.contains(query.trim(), true) }
    // Newest month first; facts from before Polso kept dates go last.
    val groups = shown.groupBy { it.added?.let { a -> YearMonth.from(a) } }
        .toList().sortedWith(compareByDescending<Pair<YearMonth?, List<Fact>>> { it.first ?: YearMonth.of(1, 1) })

    SubPage("What the coach remembers", onBack) {
        item { Hint("Lasting things about you that the coach reads every time, like an injury or a preference. Never your data: it sees that fresh each time. Edit or remove anything.") }
        item {
            ListGroup {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    OutlinedTextField(newFact, { newFact = it }, placeholder = { Text("Add a fact, e.g. Knee hurts downhill") }, singleLine = true,
                        modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium)
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = { Facts.add(context, newFact, FactSource.YOU); newFact = ""; version++ }, enabled = newFact.isNotBlank()) { Text("Add") }
                }
            }
        }
        if (facts.size > 5) item {
            OutlinedTextField(query, { query = it }, placeholder = { Text("Search ${facts.size} facts") }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
        }
        if (facts.isEmpty()) item { ListGroup { ListRow("Nothing yet", "When you tell the coach something lasting, Claude can write it down here. You can add facts yourself too.") } }
        else if (shown.isEmpty()) item { Hint("No fact matches \"$query\".") }
        groups.forEach { (month, list) ->
            item(key = "m-$month") { GroupLabel(month?.format(monthFmt) ?: "From earlier chats") }
            item(key = "g-$month-${list.size}") {
                ListGroup {
                    list.sortedByDescending { it.added }.forEachIndexed { i, f ->
                        if (i > 0) RowDivider()
                        Row(Modifier.fillMaxWidth().clickable { editing = f }.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(f.text, style = MaterialTheme.typography.bodyLarge, lineHeight = 21.sp)
                                Text(listOfNotNull(f.added?.format(dayFmt), Facts.sourceText(f)).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Muted)
                            }
                            IconButton(onClick = { Facts.delete(context, f.id); version++ }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove", tint = Muted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        item { GroupLabel("History") }
        item {
            ListGroup {
                if (history.isEmpty()) ListRow("No changes yet", "Every fact added, edited or removed shows up here, with who did it.")
                (if (allHistory) history else history.take(10)).forEachIndexed { i, h ->
                    if (i > 0) RowDivider()
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text("${Facts.byText(h.by)} ${h.action} · ${h.at.format(whenFmt)}", style = MaterialTheme.typography.labelMedium, color = Muted)
                        Text(h.text, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                        h.before?.let { Text("Before: $it", style = MaterialTheme.typography.labelMedium, color = Muted) }
                    }
                }
                if (history.size > 10) { RowDivider(); TextButton(onClick = { allHistory = !allHistory }, modifier = Modifier.padding(horizontal = 4.dp)) {
                    Text(if (allHistory) "Show fewer" else "Show all ${history.size} changes") } }
            }
        }
        item { Hint("To export or delete all of it, go to Settings › Privacy.") }
    }

    editing?.let { f ->
        var text by remember(f.id) { mutableStateOf(f.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit fact") },
            text = {
                Column {
                    OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
                    Text(listOfNotNull(f.added?.format(whenFmt), Facts.sourceText(f)).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { Facts.edit(context, f.id, text); editing = null; version++ }, enabled = text.isNotBlank()) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}
