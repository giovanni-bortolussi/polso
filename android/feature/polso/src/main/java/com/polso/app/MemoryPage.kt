package com.polso.app

import com.polso.ui.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/* ---------------- Coach memory: what the coach remembers about you, in three groups ---------------- */

enum class MemoryGroup(val title: String) { GOALS("Goals"), BODY("Body"), TRAINING("How you like to train") }

object MemoryGroups {
    private val goalWords = Regex("""(?i)\b(goal|marathon|half|race|10k|5k|pb|personal best|under \d|sub[- ]?\d|target|a week|per week|finish|qualif)""")
    private val bodyWords = Regex("""(?i)\b(knee|calf|calves|hip|back|ankle|foot|feet|shin|hamstring|achilles|quad|glute|injur|pain|hurt|tight|sore|sleep|asthma|allerg|heart|weight|ill|sick|cold|stress|tired|dinner|alcohol|caffeine|coffee)""")

    /** The group a fact sits in: the one you picked, or one guessed from its words. */
    fun of(f: Fact): MemoryGroup = f.group?.let { g -> MemoryGroup.entries.firstOrNull { it.name == g } } ?: guess(f.text)

    fun guess(text: String): MemoryGroup = when {
        goalWords.containsMatchIn(text) -> MemoryGroup.GOALS
        bodyWords.containsMatchIn(text) -> MemoryGroup.BODY
        else -> MemoryGroup.TRAINING
    }
}

private val addedFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/**
 * Settings › You › What the coach remembers: what the coach remembers about you, in three groups. Your goals sit here too, in your own words
 * and for any sport: with at least one, the coach keeps a plan for your coming days.
 */
@Composable
fun MemoryScreen(today: LocalDate, onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var version by remember { mutableIntStateOf(0) }
    val facts = remember(version) { Facts.all(context) }
    /** The add dialog is open; [addFor] is the group it starts on (null: guessed from the words). */
    var adding by remember { mutableStateOf(false) }
    var addFor by remember { mutableStateOf<MemoryGroup?>(null) }
    var editing by remember { mutableStateOf<Fact?>(null) }
    val groups = MemoryGroup.entries.map { g -> g to facts.filter { MemoryGroups.of(it) == g }.sortedByDescending { it.added } }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.statusBarsPadding().padding(horizontal = 4.dp)) { PageTitle("What the coach remembers", onBack) }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item(key = "title") {
                    Text("Facts and goals about you, never numbers. The coach reads them every time. Tap one to change it.",
                        fontSize = 14.sp, lineHeight = 20.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
                }
                groups.forEach { (g, list) ->
                    // Goals always shows, even empty: it says what a goal does here.
                    if (list.isEmpty() && g != MemoryGroup.GOALS) return@forEach
                    item(key = g.name) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(g.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = youColor(), modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() })
                            Column(Modifier.clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (list.isEmpty()) Row(Modifier.fillMaxWidth().background(CardColor).clickable { addFor = MemoryGroup.GOALS; adding = true }.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text("Add a goal", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        Text("Any sport, in your words, like \"Swim 2 km by June\". With a goal, the coach plans your coming days.", fontSize = 12.sp, lineHeight = 17.sp, color = Muted)
                                    }
                                    Icon(PlusIcon, contentDescription = null, tint = Muted, modifier = Modifier.size(20.dp))
                                }
                                list.forEach { f -> FactRow(f, today, onEdit = { editing = f }) { Facts.delete(context, f.id); version++ } }
                            }
                        }
                    }
                }
                if (facts.isEmpty()) item(key = "none") {
                    Text("When you tell the coach something lasting, it asks before writing it down here. You can add notes yourself too.",
                        fontSize = 14.sp, lineHeight = 20.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
                }
                item(key = "privacy") {
                    Text("To export or delete all of it, go to Settings › Privacy.", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { addFor = null; adding = true }, containerColor = cs.tertiaryContainer, contentColor = cs.onTertiaryContainer,
            icon = { Icon(PlusIcon, contentDescription = null, modifier = Modifier.size(20.dp)) }, text = { Text("Add a note", fontWeight = FontWeight.SemiBold) },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = 16.dp),
        )
    }

    if (adding) AddNoteDialog(start = addFor, onDismiss = { adding = false }) { text, group ->
        Facts.add(context, text, FactSource.YOU, group = group.name); adding = false; version++
    }
    editing?.let { f ->
        EditNoteDialog(f, onDismiss = { editing = null }) { text, group ->
            Facts.edit(context, f.id, text)
            if (group != MemoryGroups.of(f)) Facts.regroup(context, f.id, group.name)
            editing = null; version++
        }
    }
}

@Composable
private fun FactRow(f: Fact, today: LocalDate, onEdit: () -> Unit, onRemove: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val isNew = f.added?.toLocalDate() == today
    val how = when (f.source) { FactSource.YOU -> "you typed it"; FactSource.EARLIER -> "from earlier chats"; FactSource.SETTINGS -> "from Settings"; else -> "from chat" }
    val whenText = when { f.added == null -> null; isNew -> "Today"; else -> "Added ${f.added.format(addedFmt)}" }
    Row(Modifier.fillMaxWidth().background(CardColor).clickable(onClick = onEdit).padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(f.text, fontSize = 15.sp, lineHeight = 20.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isNew) Text("New", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onTertiaryContainer,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(cs.tertiaryContainer).padding(horizontal = 8.dp, vertical = 1.dp))
                Text(listOfNotNull(whenText, how).joinToString(" · "), fontSize = 12.sp, color = Muted)
            }
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(44.dp)) { Icon(CloseIcon, contentDescription = "Remove", tint = Muted, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun AddNoteDialog(start: MemoryGroup?, onDismiss: () -> Unit, onAdd: (String, MemoryGroup) -> Unit) {
    var text by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(start) }
    val group = picked ?: MemoryGroups.guess(text)
    NoteDialog(if (start == MemoryGroup.GOALS) "Add a goal" else "Add a note", text, { text = it }, group, { picked = it },
        placeholder = if (group == MemoryGroup.GOALS) "e.g. Spring half marathon under 1:45" else "e.g. Knee hurts on long downhills",
        confirm = "Add", onDismiss = onDismiss) { onAdd(text, group) }
}

@Composable
private fun EditNoteDialog(f: Fact, onDismiss: () -> Unit, onSave: (String, MemoryGroup) -> Unit) {
    var text by remember(f.id) { mutableStateOf(f.text) }
    var group by remember(f.id) { mutableStateOf(MemoryGroups.of(f)) }
    NoteDialog("Edit note", text, { text = it }, group, { group = it }, placeholder = "", confirm = "Save", onDismiss = onDismiss) { onSave(text, group) }
}

/** The dialog to add or change a note: the words, then which group it sits in. */
@Composable
private fun NoteDialog(title: String, text: String, onText: (String) -> Unit, group: MemoryGroup, onGroup: (MemoryGroup) -> Unit,
                       placeholder: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(text, onText, placeholder = { Text(placeholder) }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
                Text(if (group == MemoryGroup.GOALS) "Any sport, in your own words. The coach plans your coming days around your goals."
                    else "Something lasting about you, not a number.", style = MaterialTheme.typography.bodySmall, color = Muted)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MemoryGroup.entries.forEach { g -> FilterChip(selected = g == group, onClick = { onGroup(g) }, label = { Text(g.title) }) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
