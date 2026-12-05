package com.polso.app

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/* ---------------- the Coach screen, one page per day: diary behind, chat today, plan ahead ---------------- */

private fun vec(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()

private val RunIcon = vec("Run", "M13.49,5.48c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM9.89,19.38l1,-4.4 2.1,2v6h2v-7.5l-2.1,-2 0.6,-3c1.3,1.5 3.3,2.5 5.5,2.5v-2c-1.9,0 -3.5,-1 -4.3,-2.4l-1,-1.6c-0.4,-0.6 -1,-1 -1.7,-1 -0.3,0 -0.5,0.1 -0.8,0.1l-5.2,2.2v4.7h2v-3.4l1.8,-0.7 -1.6,8.1 -4.9,-1 -0.4,2 7,1.4z")
private val GroupIcon = vec("Group", "M16,11c1.66,0 2.99,-1.34 2.99,-3S17.66,5 16,5c-1.66,0 -3,1.34 -3,3s1.34,3 3,3zM8,11c1.66,0 2.99,-1.34 2.99,-3S9.66,5 8,5C6.34,5 5,6.34 5,8s1.34,3 3,3zM8,13c-2.33,0 -7,1.17 -7,3.5V19h14v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5zM16,13c-0.29,0 -0.62,0.02 -0.97,0.05 1.16,0.84 1.97,1.97 1.97,3.45V19h6v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5z")
private val RestIcon = vec("Rest", "M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9 9,-4.03 9,-9c0,-0.46 -0.04,-0.92 -0.1,-1.36 -0.98,1.37 -2.58,2.26 -4.4,2.26 -2.98,0 -5.4,-2.42 -5.4,-5.4 0,-1.81 0.89,-3.42 2.26,-4.4C12.92,3.04 12.46,3 12,3z")

private val dayName = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
private val shortDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/** Purple for what you added yourself, in light and dark. */
@Composable internal fun youColor() = if (isDark()) Color(0xFFA99CF5) else Color(0xFF5B4BC4)
@Composable private fun planLine() = MaterialTheme.colorScheme.outlineVariant

/** "Today": back to today from any other day. A solid pill with a soft shadow, floating above the bottom bar. */
@Composable
internal fun TodayPill(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(onClick = onClick, shape = CircleShape, color = cs.onBackground, shadowElevation = 6.dp) {
        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = cs.background, modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
    }
}

/**
 * Mon–Sun of the week shown, calm: a letter for the day, the date, and one small dot.
 * The day shown gets a small filled circle (green when it is today). Today, when not shown: a green date.
 * The dot is grey when there is a note, a chat or a plan, and orange when the coach has something for you to look at.
 */
@Composable
internal fun WeekStrip(shown: LocalDate, today: LocalDate, first: LocalDate, last: LocalDate, hasChat: (LocalDate) -> Boolean,
                       hasPlan: (LocalDate) -> Boolean, pending: Set<LocalDate>, onPick: (LocalDate) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val mon = shown.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week = (0..6).map { mon.plusDays(it.toLong()) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        week.forEach { d ->
            val inRange = !d.isBefore(first) && !d.isAfter(last)
            val on = d == shown
            val isToday = d == today
            val a = if (inRange) 1f else 0.35f
            val circle by androidx.compose.animation.animateColorAsState(
                when { on && isToday -> GoodColor; on -> cs.onBackground; else -> Color.Transparent }, label = "circle")
            val number by androidx.compose.animation.animateColorAsState(
                when { on -> cs.background; isToday -> GoodColor; d.isAfter(today) -> Muted; else -> cs.onBackground }, label = "number")
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable(enabled = inRange) { onPick(d) }.padding(top = 4.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(d.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.ENGLISH), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.3.sp, color = Muted.copy(alpha = a))
                Box(Modifier.padding(top = 4.dp).size(36.dp).clip(CircleShape).background(circle), contentAlignment = Alignment.Center) {
                    Text("${d.dayOfMonth}", style = MaterialTheme.typography.titleSmall, fontWeight = if (on || isToday) FontWeight.Bold else FontWeight.Medium, color = number.copy(alpha = a))
                }
                val dot = when { d in pending -> Warn; hasChat(d) || hasPlan(d) -> cs.outline.copy(alpha = 0.8f); else -> Color.Transparent }
                Box(Modifier.padding(top = 4.dp).size(5.dp).clip(CircleShape).background(dot))
            }
        }
    }
}

/** One thing on a day. Ahead: Move, Skip, Edit. Behind: planned vs done from your watch. */
@Composable
internal fun PlanCard(p: PlanItem, day: Day?, today: LocalDate, pending: Boolean, onMove: () -> Unit, onSkip: () -> Unit, onEdit: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val past = p.date.isBefore(today)
    val context = androidx.compose.ui.platform.LocalContext.current
    val outcome = remember(p, day, today) { PlanStore.outcome(p, day, today, PlanStore.on(context, p.date)) }
    val yours = p.source == PlanSource.YOU
    val border = when { past -> Color.Transparent; yours -> youColor().copy(alpha = 0.45f); else -> planLine() }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(CardColor).border(1.5.dp, border, MaterialTheme.shapes.large).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp).clip(MaterialTheme.shapes.small).background(cs.background), contentAlignment = Alignment.Center) {
            Icon(when (p.kind) { PlanKind.REST -> RestIcon; PlanKind.GROUP -> GroupIcon; PlanKind.RUN -> RunIcon; else -> SparkleIcon }, contentDescription = null,
                tint = cs.onSurface, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val title = p.title + (p.time?.let { " · $it" } ?: "")
            Text(if (past) "Planned: $title" else title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            val line = listOfNotNull(p.km?.let { kmText(it) }, p.detail.ifBlank { null }, if (p.hard) "Marked as hard." else null).joinToString(" · ")
            if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = Muted)
            if (past) {
                val runs = day?.workouts?.filter { (it.km ?: 0.0) >= 1.0 } ?: emptyList()
                runs.firstOrNull()?.let { w ->
                    Text("Done: ${kmText(w.km ?: 0.0)}" + (w.paceSec?.let { " at ${pace(it)}" } ?: "") + " · ${w.app}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
            // The small tag: how it went, a pending change, who added it, or where it came from.
            val (tag, col) = when {
                outcome != null -> outcome to (if (outcome.endsWith("✓")) GoodColor else BadColor)
                p.status == PlanStatus.SKIPPED -> "Skipped" to BadColor
                pending && !yours -> "Change proposed in today's chat" to Warn
                yours -> "Added by you" to youColor()
                else -> p.origin.ifBlank { "Suggested by the coach" } to Color(0xFFC15F3C)
            }
            Text(tag, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = col,
                modifier = Modifier.padding(top = 4.dp).clip(CircleShape).background(col.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp))
            if (!past) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallAction("Move", onMove); SmallAction(if (p.status == PlanStatus.SKIPPED) "Unskip" else "Skip", onSkip); SmallAction("Edit", onEdit)
            }
        }
    }
}

@Composable
private fun SmallAction(text: String, onClick: () -> Unit) {
    PolsoButton(text, onClick, soft = true, small = true)
}

/** "This week, if you follow the plan: 18 of 25 km", with what is done and what is still planned. */
@Composable
internal fun WeekBar(done: Double, planned: Double, goal: Double) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(CardColor).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            Text("This week, if you follow the plan", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${kmText(done + planned)} of ${kmText(goal)}", style = MaterialTheme.typography.bodySmall)
        }
        // Two parts, which Material's single progress bar can't show: done, and what the plan adds on top. Same colours and ends as PolsoProgress.
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(((done + planned) / goal).toFloat().coerceIn(0f, 1f)).height(8.dp).clip(CircleShape).background(GoodColor.copy(alpha = 0.35f)))
            Box(Modifier.fillMaxWidth((done / goal).toFloat().coerceIn(0f, 1f)).height(8.dp).clip(CircleShape).background(GoodColor))
        }
        Text("Done ${kmText(done)} · planned ${kmText(planned)}", style = MaterialTheme.typography.labelMedium, color = Muted)
    }
}

/** A calm card for a day with nothing to show, with one thing to do. */
@Composable
internal fun EmptyDay(title: String, text: String, action: String?, onAction: () -> Unit, soft: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(CardColor).padding(horizontal = 18.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        Text(text, style = MaterialTheme.typography.bodySmall, lineHeight = 19.sp, color = Muted, textAlign = TextAlign.Center)
        action?.let {
            PolsoButton(it, onAction, soft = soft)
        }
    }
}

/** The coach's proposal under its message: before → after, and you choose. */
@Composable
internal fun ProposalCard(id: String) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    // Watched here, so the card changes the moment you choose (the list around it does not redraw a card whose id is the same).
    val version by CoachJobs.version.collectAsState()
    val p = remember(id, version) { PlanStore.proposal(context, id) } ?: return
    if (p.status != "pending") {
        Text(if (p.status == "used") "You chose the new plan." else "You kept your plan.", style = MaterialTheme.typography.bodySmall, color = Muted, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(MaterialTheme.shapes.large).background(CardColor).border(1.5.dp, Warn.copy(alpha = 0.55f), MaterialTheme.shapes.large)
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(p.question, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        if (p.why.isNotBlank()) Text(p.why, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = Muted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p.before, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = Muted, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough,
                modifier = Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(cs.background).padding(10.dp))
            Text("→", color = Muted)
            Text(p.changes.joinToString("\n") { "${it.date.format(shortDay)}${it.time?.let { t -> " $t" } ?: ""} · ${it.title}${it.km?.takeIf { k -> k > 0 }?.let { k -> " ${kmText(k)}" } ?: ""}" },
                style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, modifier = Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(cs.background).padding(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PolsoButton("Keep mine", { PlanStore.decide(context, id, false); CoachJobs.version.value++ }, Modifier.weight(1f), soft = true)
            PolsoButton("Use new plan", { PlanStore.decide(context, id, true); CoachJobs.version.value++ }, Modifier.weight(1f))
        }
    }
}

/** A day behind you: how it went, what was planned against what you did, and that day's note and chat, as they were. */
@Composable
internal fun PastPage(date: LocalDate, cd: CoachDay?, day: Day?, items: List<PlanItem>, days: List<Day>, today: LocalDate, bottom: Dp,
                      note: @Composable (CoachNote) -> Unit, bubble: @Composable (ChatMsg, String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { p -> item(key = p.id) { PlanCard(p, day, today, false, {}, {}, {}) } }
        item(key = "how") {
            val runs = day?.workouts?.filter { (it.km ?: 0.0) >= 1.0 } ?: emptyList()
            val bits = listOfNotNull(
                day?.sleepMin?.let { "sleep ${Metric.SLEEP.format(it.toDouble())}" },
                day?.restingHr?.let { "resting HR ${it.toInt()}" },
                day?.breathing?.let { "breathing ${Metric.BREATHING.format(it)}" },
            ) + runs.map { w -> "run ${kmText(w.km ?: 0.0)}" + (w.paceSec?.let { " at ${pace(it)}" } ?: "") }
            Text(if (bits.isEmpty()) "No data for this day." else "How it went: " + bits.joinToString(" · "),
                style = MaterialTheme.typography.labelMedium, lineHeight = 18.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
        }
        cd?.note?.let { n -> item(key = "note") { note(n) } }
        cd?.chat?.forEachIndexed { i, m -> item(key = "m$i") { bubble(m, cd.note?.state ?: "steady") } }
        if (cd?.note == null && cd?.chat.isNullOrEmpty()) item(key = "none") {
            Text("Nothing written with the coach this day.", style = MaterialTheme.typography.bodySmall, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

/** A day ahead: the plan, or why there is none, the week so far, and your own sessions. */
@Composable
internal fun FuturePage(date: LocalDate, items: List<PlanItem>, today: LocalDate, pending: Set<LocalDate>, hasGoal: Boolean,
                        week: Pair<Double, Double>?, goalKm: Double?, bottom: Dp,
                        onAdd: () -> Unit, onPlanDay: () -> Unit, onGoal: () -> Unit, onClaude: () -> Unit,
                        onMove: (PlanItem) -> Unit, onSkip: (PlanItem) -> Unit, onEdit: (PlanItem) -> Unit) {
    val yours = items.filter { it.source == PlanSource.YOU }
    val shown = if (!hasGoal) yours else items
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        shown.forEach { p -> item(key = p.id) { PlanCard(p, null, today, date in pending, { onMove(p) }, { onSkip(p) }, { onEdit(p) }) } }
        when {
            !hasGoal -> item(key = "goal") { EmptyDay("No plan for this day", "Set a goal and the coach will propose a plan for each week. You can also ask it in the chat.", "Set a goal", onGoal) }
            items.isEmpty() -> item(key = "free") { EmptyDay("Nothing planned", "A free day. Rest, or ask the coach to plan it.", "Plan this day", onPlanDay) }
        }
        if (hasGoal && goalKm != null && week != null && !date.isAfter(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))))
            item(key = "week") { WeekBar(week.first, week.second, goalKm) }
        item(key = "add") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PolsoOutlinedButton("+ Add your own session", onAdd, planLine())
            }
        }
    }
}

/** The sheet to add your own session to a day: what, km, time, and whether it is hard. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddSessionSheet(date: LocalDate, onDismiss: () -> Unit, onAdd: (String, Double?, String?, Boolean) -> Unit) {
    var what by remember { mutableStateOf("") }
    var km by remember { mutableStateOf("") }
    var time by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var hard by remember { mutableStateOf(false) }
    if (picking) SessionTimePicker(time, onDismiss = { picking = false }, onPick = { time = it; picking = false })
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)), containerColor = cs.background) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Add to ${date.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(what, { what = it }, label = { Text("What") }, placeholder = { Text("Long run with friends") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(km, { km = it }, label = { Text("Distance (km)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium)
                // Tapping the field opens Material's time picker (clock face, or keyboard entry from its toggle). No typing "9.30" by hand.
                val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                androidx.compose.runtime.LaunchedEffect(press) {
                    press.interactions.collect { if (it is androidx.compose.foundation.interaction.PressInteraction.Release) picking = true }
                }
                OutlinedTextField(time, {}, readOnly = true, label = { Text("Time") }, placeholder = { Text("Any time") }, singleLine = true,
                    interactionSource = press, modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium,
                    trailingIcon = if (time.isNotEmpty()) { { androidx.compose.material3.IconButton(onClick = { time = "" }) { Icon(androidx.compose.material.icons.Icons.Filled.Clear, contentDescription = "Clear the time") } } } else null)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hard session (the coach keeps the day after easy)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Switch(hard, { hard = it }, colors = SwitchDefaults.colors(checkedTrackColor = cs.primary, checkedThumbColor = cs.onPrimary, checkedBorderColor = cs.primary))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PolsoButton("Cancel", onDismiss, Modifier.weight(1f).heightIn(min = 48.dp), soft = true, softColor = CardColor)
                PolsoButton("Add", { onAdd(what, km.replace(',', '.').toDoubleOrNull(), time, hard) }, Modifier.weight(1f).heightIn(min = 48.dp))
            }
        }
    }
}

/** Move a planned item to another day in the next week. */
@Composable
internal fun MoveDialog(p: PlanItem, today: LocalDate, onDismiss: () -> Unit, onMove: (LocalDate) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Move \"${p.title}\"") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (0..7).map { today.plusDays(it.toLong()) }.filter { it != p.date }.forEach { d ->
                    Text(d.format(dayName), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                        .clickable { onMove(d) }.padding(horizontal = 10.dp, vertical = 10.dp))
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Change the title, km or note of a planned item; yours can also be removed. */
@Composable
internal fun EditPlanDialog(p: PlanItem, onDismiss: () -> Unit, onSave: (String, Double?, String) -> Unit, onDelete: () -> Unit) {
    var title by remember { mutableStateOf(p.title) }
    var km by remember { mutableStateOf(p.km?.let { if (it % 1.0 == 0.0) "${it.toInt()}" else "$it" } ?: "") }
    var detail by remember { mutableStateOf(p.detail) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Edit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("What") }, singleLine = true, shape = MaterialTheme.shapes.medium)
                OutlinedTextField(km, { km = it }, label = { Text("Distance (km)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = MaterialTheme.shapes.medium)
                OutlinedTextField(detail, { detail = it }, label = { Text("How") }, shape = MaterialTheme.shapes.medium)
                TextButton(onClick = onDelete) { Text("Remove from the plan", color = BadColor) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, km.replace(',', '.').toDoubleOrNull(), detail) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal fun dayWord(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
internal fun dayFull(d: LocalDate): String = d.format(dayName)

/** Material's time picker in its dialog, for a session's start time. Follows the phone's 12 or 24 hour setting; keeps "HH:mm". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionTimePicker(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val start = runCatching { java.time.LocalTime.parse(current) }.getOrNull() ?: java.time.LocalTime.of(9, 0)
    val state = androidx.compose.material3.rememberTimePickerState(start.hour, start.minute, android.text.format.DateFormat.is24HourFormat(context))
    var typing by remember { mutableStateOf(false) }
    androidx.compose.material3.TimePickerDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (typing) "Type a time" else "Pick a time") },
        confirmButton = { TextButton(onClick = { onPick("%02d:%02d".format(Locale.ENGLISH, state.hour, state.minute)) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        modeToggleButton = {
            androidx.compose.material3.IconButton(onClick = { typing = !typing }) {
                Icon(if (typing) ClockIcon else KeyboardIcon, contentDescription = if (typing) "Use the clock" else "Type the time")
            }
        },
    ) {
        if (typing) androidx.compose.material3.TimeInput(state) else androidx.compose.material3.TimePicker(state)
    }
}

private val ClockIcon = icon("Clock", "M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8zM12.5,7H11v6l5.25,3.15 0.75,-1.23 -4.5,-2.67z")
private val KeyboardIcon = icon("Keyboard", "M20,5H4c-1.1,0 -1.99,0.9 -1.99,2L2,17c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2zM11,8h2v2h-2V8zM11,11h2v2h-2v-2zM8,8h2v2H8V8zM8,11h2v2H8v-2zM7,13H5v-2h2v2zM7,10H5V8h2v2zM16,17H8v-2h8v2zM16,13h-2v-2h2v2zM16,10h-2V8h2v2zM19,13h-2v-2h2v2zM19,10h-2V8h2v2z")
