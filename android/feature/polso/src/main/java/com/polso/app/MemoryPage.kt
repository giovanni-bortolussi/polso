package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.stringResource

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

enum class MemoryGroup(@androidx.annotation.StringRes val title: Int) { GOALS(R.string.mem_goals), BODY(R.string.mem_body), TRAINING(R.string.mem_training) }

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

private val addedFmt: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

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
            Box(Modifier.statusBarsPadding().padding(horizontal = 4.dp)) { PageTitle(stringResource(R.string.settings_remembers), onBack) }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item(key = "title") {
                    Text(stringResource(R.string.mem_intro),
                        fontSize = 14.sp, lineHeight = 20.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
                }
                groups.forEach { (g, list) ->
                    // Goals always shows, even empty: it says what a goal does here.
                    if (list.isEmpty() && g != MemoryGroup.GOALS) return@forEach
                    item(key = g.name) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(g.title), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = youColor(), modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() })
                            Column(Modifier.clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (list.isEmpty()) Row(Modifier.fillMaxWidth().background(CardColor).clickable { addFor = MemoryGroup.GOALS; adding = true }.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(stringResource(R.string.mem_add_goal), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        Text(stringResource(R.string.mem_add_goal_text), fontSize = 12.sp, lineHeight = 17.sp, color = Muted)
                                    }
                                    Icon(PlusIcon, contentDescription = null, tint = Muted, modifier = Modifier.size(20.dp))
                                }
                                list.forEach { f -> FactRow(f, today, onEdit = { editing = f }) { Facts.delete(context, f.id); version++ } }
                            }
                        }
                    }
                }
                if (facts.isEmpty()) item(key = "none") {
                    Text(stringResource(R.string.mem_empty),
                        fontSize = 14.sp, lineHeight = 20.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
                }
                item(key = "privacy") {
                    Text(stringResource(R.string.mem_privacy), fontSize = 12.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { addFor = null; adding = true }, containerColor = cs.tertiaryContainer, contentColor = cs.onTertiaryContainer,
            icon = { Icon(PlusIcon, contentDescription = null, modifier = Modifier.size(20.dp)) }, text = { Text(stringResource(R.string.mem_add_note), fontWeight = FontWeight.SemiBold) },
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
    val how = stringResource(when (f.source) { FactSource.YOU -> R.string.mem_you_typed; FactSource.EARLIER -> R.string.mem_earlier; FactSource.SETTINGS -> R.string.mem_settings; else -> R.string.mem_chat })
    val whenText = when { f.added == null -> null; isNew -> stringResource(R.string.day_today); else -> stringResource(R.string.mem_added, f.added.format(addedFmt)) }
    Row(Modifier.fillMaxWidth().background(CardColor).clickable(onClick = onEdit).padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(f.text, fontSize = 15.sp, lineHeight = 20.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isNew) Text(stringResource(R.string.mem_new), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onTertiaryContainer,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(cs.tertiaryContainer).padding(horizontal = 8.dp, vertical = 1.dp))
                Text(listOfNotNull(whenText, how).joinToString(" · "), fontSize = 12.sp, color = Muted)
            }
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(44.dp)) { Icon(CloseIcon, contentDescription = stringResource(R.string.mem_remove), tint = Muted, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun AddNoteDialog(start: MemoryGroup?, onDismiss: () -> Unit, onAdd: (String, MemoryGroup) -> Unit) {
    var text by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(start) }
    val group = picked ?: MemoryGroups.guess(text)
    NoteDialog(stringResource(if (start == MemoryGroup.GOALS) R.string.mem_add_goal else R.string.mem_add_note), text, { text = it }, group, { picked = it },
        placeholder = stringResource(if (group == MemoryGroup.GOALS) R.string.mem_goal_ph else R.string.mem_note_ph),
        confirm = stringResource(R.string.f_add), onDismiss = onDismiss) { onAdd(text, group) }
}

@Composable
private fun EditNoteDialog(f: Fact, onDismiss: () -> Unit, onSave: (String, MemoryGroup) -> Unit) {
    var text by remember(f.id) { mutableStateOf(f.text) }
    var group by remember(f.id) { mutableStateOf(MemoryGroups.of(f)) }
    NoteDialog(stringResource(R.string.mem_edit), text, { text = it }, group, { group = it }, placeholder = "", confirm = stringResource(R.string.f_save), onDismiss = onDismiss) { onSave(text, group) }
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
                Text(stringResource(if (group == MemoryGroup.GOALS) R.string.mem_goal_help else R.string.mem_note_help), style = MaterialTheme.typography.bodySmall, color = Muted)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MemoryGroup.entries.forEach { g -> FilterChip(selected = g == group, onClick = { onGroup(g) }, label = { Text(stringResource(g.title)) }) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
