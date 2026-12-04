package com.polso.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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

@Composable
fun MemoryPage(today: LocalDate, onBack: () -> Unit, onGoal: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var version by remember { mutableIntStateOf(0) }
    val facts = remember(version) { Facts.all(context) }
    val goal = remember(version) { Goals.load(context) }
    var adding by remember { mutableStateOf(false) }
    val groups = MemoryGroup.entries.map { g -> g to facts.filter { MemoryGroups.of(it) == g }.sortedByDescending { it.added } }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SmallHeader("Coach memory", onBack)
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = endPadding(96.dp)),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item(key = "title") {
                    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("What the coach remembers", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, modifier = Modifier.semantics { heading() })
                        Text("Facts about you, never numbers. Added only when you tap Remember.", fontSize = 14.sp, lineHeight = 20.sp, color = Muted)
                    }
                }
                groups.forEach { (g, list) ->
                    val showGoal = g == MemoryGroup.GOALS && goal != null
                    if (list.isEmpty() && !showGoal) return@forEach
                    item(key = g.name) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(g.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = youColor(), modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() })
                            Column(Modifier.clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                // Your goal from Settings: the coach reads it too. Tap to change it there.
                                if (showGoal) Row(Modifier.fillMaxWidth().background(CardColor).clickable(onClick = onGoal).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(listOf(goal!!.title(), goal.note).filter { it.isNotBlank() }.joinToString(". "), fontSize = 15.sp, lineHeight = 20.sp)
                                        Text("Your goal · change it in Settings", fontSize = 12.sp, color = Muted)
                                    }
                                    Icon(ChevronRightIcon, contentDescription = null, tint = Muted, modifier = Modifier.size(18.dp))
                                }
                                list.forEach { f -> FactRow(f, today) { Facts.delete(context, f.id); version++ } }
                            }
                        }
                    }
                }
                if (facts.isEmpty() && goal == null) item(key = "none") {
                    Text("Nothing yet. When you tell the coach something lasting, it asks before writing it down here. You can add notes yourself too.",
                        fontSize = 14.sp, lineHeight = 20.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { adding = true }, containerColor = cs.tertiaryContainer, contentColor = cs.onTertiaryContainer,
            icon = { Icon(PlusIcon, contentDescription = null, modifier = Modifier.size(20.dp)) }, text = { Text("Add a note", fontWeight = FontWeight.SemiBold) },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = 20.dp),
        )
    }

    if (adding) AddNoteDialog(onDismiss = { adding = false }) { text, group -> Facts.add(context, text, FactSource.YOU, group = group.name); adding = false; version++ }
}

@Composable
private fun FactRow(f: Fact, today: LocalDate, onRemove: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val isNew = f.added?.toLocalDate() == today
    val how = when (f.source) { FactSource.YOU -> "you typed it"; FactSource.EARLIER -> "from earlier chats"; else -> "from chat" }
    val whenText = when { f.added == null -> null; isNew -> "Today"; else -> "Added ${f.added.format(addedFmt)}" }
    Row(Modifier.fillMaxWidth().background(CardColor).padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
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
private fun AddNoteDialog(onDismiss: () -> Unit, onAdd: (String, MemoryGroup) -> Unit) {
    var text by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<MemoryGroup?>(null) }
    val group = picked ?: MemoryGroups.guess(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(text, { text = it }, placeholder = { Text("e.g. Knee hurts on long downhills") }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
                Text("Something lasting about you, not a number.", style = MaterialTheme.typography.bodySmall, color = Muted)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MemoryGroup.entries.forEach { g -> FilterChip(selected = g == group, onClick = { picked = g }, label = { Text(g.title) }) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(text, group) }, enabled = text.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
