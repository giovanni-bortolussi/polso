package com.polso.app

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
@Composable private fun planLine() = if (isDark()) Color(0xFF3A423E) else Color(0xFFC9D2CD)

/** "Today": back to today from any other day. A solid pill with a soft shadow, floating above the bottom bar. */
@Composable
internal fun TodayPill(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(onClick = onClick, shape = CircleShape, color = cs.onBackground, shadowElevation = 6.dp) {
        Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = cs.background, modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
    }
}

/**
 * Mon–Sun of the week shown. The day shown is a solid inverted pill that slides from day to day.
 * A filled dot: a note or chat that day. A ring: something planned. Amber: a change waits for you. Today, when not shown: green, underlined.
 */
@Composable
internal fun WeekStrip(shown: LocalDate, today: LocalDate, first: LocalDate, last: LocalDate, hasChat: (LocalDate) -> Boolean,
                       hasPlan: (LocalDate) -> Boolean, pending: Set<LocalDate>, onPick: (LocalDate) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val mon = shown.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week = (0..6).map { mon.plusDays(it.toLong()) }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(66.dp)) {
        val cell = maxWidth / 7
        val idx = week.indexOf(shown)
        // The pill, sliding under the days.
        val x by androidx.compose.animation.core.animateDpAsState(cell * idx, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 500f), label = "pill")
        Box(Modifier.offset(x = x).width(cell).fillMaxHeight().padding(horizontal = 2.dp).clip(RoundedCornerShape(16.dp)).background(cs.onBackground))
        Row(Modifier.fillMaxSize()) {
            week.forEach { d ->
                val inRange = !d.isBefore(first) && !d.isAfter(last)
                val on = d == shown
                val a = if (inRange) 1f else 0.35f
                val ink by androidx.compose.animation.animateColorAsState(if (on) cs.background else cs.onBackground, label = "ink")
                val sub by androidx.compose.animation.animateColorAsState(if (on) cs.background.copy(alpha = 0.8f) else Muted, label = "sub")
                Column(
                    Modifier.width(cell).fillMaxHeight().padding(horizontal = 2.dp).clip(RoundedCornerShape(16.dp)).clickable(enabled = inRange) { onPick(d) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text(d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH), fontSize = 11.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = sub.copy(alpha = sub.alpha * a))
                    Text("${d.dayOfMonth}", fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                        color = (if (d == today && !on) GoodColor else ink).copy(alpha = a), modifier = Modifier.padding(top = 1.dp))
                    // Today, when it isn't the day shown: a short green underline.
                    Box(Modifier.padding(top = 1.dp).width(12.dp).height(2.dp).clip(CircleShape).background(if (d == today && !on) GoodColor else Color.Transparent))
                    val dot = when { d in pending -> Warn; hasChat(d) -> ink; else -> Color.Transparent }
                    val ring = when { d in pending -> Warn; hasPlan(d) && !hasChat(d) -> ink; else -> Color.Transparent }
                    Box(Modifier.padding(top = 3.dp).size(6.dp).clip(CircleShape).background(dot).border(1.5.dp, ring, CircleShape))
                }
            }
        }
    }
}

/** One thing on a day. Ahead: Move, Skip, Edit. Behind: planned vs done from Health Connect. */
@Composable
internal fun PlanCard(p: PlanItem, day: Day?, today: LocalDate, pending: Boolean, onMove: () -> Unit, onSkip: () -> Unit, onEdit: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val past = p.date.isBefore(today)
    val outcome = PlanStore.outcome(p, day, today)
    val yours = p.source == PlanSource.YOU
    val border = when { past -> Color.Transparent; yours -> youColor().copy(alpha = 0.45f); else -> planLine() }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardColor).border(1.5.dp, border, RoundedCornerShape(20.dp)).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(cs.background), contentAlignment = Alignment.Center) {
            Icon(when (p.kind) { PlanKind.REST -> RestIcon; PlanKind.GROUP -> GroupIcon; PlanKind.RUN -> RunIcon; else -> SparkleIcon }, contentDescription = null,
                tint = cs.onSurface, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val title = p.title + (p.time?.let { " · $it" } ?: "")
            Text(if (past) "Planned: $title" else title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            val line = listOfNotNull(p.km?.let { kmText(it) }, p.detail.ifBlank { null }, if (p.hard) "Marked as hard." else null).joinToString(" · ")
            if (line.isNotBlank()) Text(line, fontSize = 13.sp, lineHeight = 18.sp, color = Muted)
            if (past) {
                val runs = day?.workouts?.filter { (it.km ?: 0.0) >= 1.0 } ?: emptyList()
                runs.firstOrNull()?.let { w ->
                    Text("Done: ${kmText(w.km ?: 0.0)}" + (w.paceSec?.let { " at ${pace(it)}" } ?: "") + " · ${w.app}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
            Text(tag, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = col,
                modifier = Modifier.padding(top = 4.dp).clip(CircleShape).background(col.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp))
            if (!past) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallAction("Move", onMove); SmallAction(if (p.status == PlanStatus.SKIPPED) "Unskip" else "Skip", onSkip); SmallAction("Edit", onEdit)
            }
        }
    }
}

@Composable
private fun SmallAction(text: String, onClick: () -> Unit) {
    Text(text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.background).clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 6.dp))
}

/** "This week, if you follow the plan: 18 of 25 km", with what is done and what is still planned. */
@Composable
internal fun WeekBar(done: Double, planned: Double, goal: Double) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardColor).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            Text("This week, if you follow the plan", fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${kmText(done + planned)} of ${kmText(goal)}", fontSize = 13.sp)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(cs.outlineVariant)) {
            Box(Modifier.fillMaxWidth(((done + planned) / goal).toFloat().coerceIn(0f, 1f)).height(8.dp).clip(CircleShape).background(GoodColor.copy(alpha = 0.35f)))
            Box(Modifier.fillMaxWidth((done / goal).toFloat().coerceIn(0f, 1f)).height(8.dp).clip(CircleShape).background(GoodColor))
        }
        Text("Done ${kmText(done)} · planned ${kmText(planned)}", fontSize = 12.5.sp, color = Muted)
    }
}

/** A calm card for a day with nothing to show, with one thing to do. */
@Composable
internal fun EmptyDay(title: String, text: String, action: String?, onAction: () -> Unit, soft: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardColor).padding(horizontal = 18.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(text, fontSize = 13.sp, lineHeight = 19.sp, color = Muted, textAlign = TextAlign.Center)
        action?.let {
            Text(it, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = if (soft) cs.onSurface else cs.surface,
                modifier = Modifier.clip(CircleShape).background(if (soft) cs.background else cs.onSurface).clickable(onClick = onAction).padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}

/** The coach's proposal under its message: before → after, and you choose. */
@Composable
internal fun ProposalCard(id: String) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val p = remember(id, CoachJobs.version.value) { PlanStore.proposal(context, id) } ?: return
    if (p.status != "pending") {
        Text(if (p.status == "used") "You chose the new plan." else "You kept your plan.", fontSize = 13.sp, color = Muted, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(20.dp)).background(CardColor).border(1.5.dp, Warn.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(p.question, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        if (p.why.isNotBlank()) Text(p.why, fontSize = 13.sp, lineHeight = 18.sp, color = Muted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p.before, fontSize = 13.sp, lineHeight = 18.sp, color = Muted, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(cs.background).padding(10.dp))
            Text("→", color = Muted)
            Text(p.changes.joinToString("\n") { "${it.date.format(shortDay)} · ${it.title}${it.km?.takeIf { k -> k > 0 }?.let { k -> " ${kmText(k)}" } ?: ""}" },
                fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(cs.background).padding(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Keep mine", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(CircleShape).background(cs.background).clickable { PlanStore.decide(context, id, false); CoachJobs.version.value++ }.padding(vertical = 11.dp))
            Text("Use new plan", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = cs.surface,
                modifier = Modifier.weight(1f).clip(CircleShape).background(cs.onSurface).clickable { PlanStore.decide(context, id, true); CoachJobs.version.value++ }.padding(vertical = 11.dp))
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
            Text(if (bits.isEmpty()) "No data from Health Connect for this day." else "How it went: " + bits.joinToString(" · "),
                fontSize = 12.5.sp, lineHeight = 18.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
        }
        cd?.note?.let { n -> item(key = "note") { note(n) } }
        cd?.chat?.forEachIndexed { i, m -> item(key = "m$i") { bubble(m, cd.note?.state ?: "steady") } }
        if (cd?.note == null && cd?.chat.isNullOrEmpty()) item(key = "none") {
            Text("Nothing written with the coach this day.", fontSize = 13.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

/** A day ahead: the plan, or why there is none, the week so far, and your own sessions. */
@Composable
internal fun FuturePage(date: LocalDate, items: List<PlanItem>, today: LocalDate, pending: Set<LocalDate>, nano: Boolean, hasGoal: Boolean,
                        week: Pair<Double, Double>?, goalKm: Double?, bottom: Dp,
                        onAdd: () -> Unit, onPlanDay: () -> Unit, onGoal: () -> Unit, onClaude: () -> Unit,
                        onMove: (PlanItem) -> Unit, onSkip: (PlanItem) -> Unit, onEdit: (PlanItem) -> Unit) {
    val yours = items.filter { it.source == PlanSource.YOU }
    val shown = if (nano || !hasGoal) yours else items
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        shown.forEach { p -> item(key = p.id) { PlanCard(p, null, today, date in pending, { onMove(p) }, { onSkip(p) }, { onEdit(p) }) } }
        when {
            nano -> item(key = "nano") { EmptyDay("Plans need Claude", "Gemini Nano can chat about today, but it can't plan your week. Switch to Claude in Coach AI to see the coach's plan here.", "Open Coach AI", onClaude, soft = true) }
            !hasGoal -> item(key = "goal") { EmptyDay("No plan for this day", "Set a goal and the coach will propose a plan for each week. You can also ask it in the chat.", "Set a goal", onGoal) }
            items.isEmpty() -> item(key = "free") { EmptyDay("Nothing planned", "A free day. Rest, or ask the coach to plan it.", "Plan this day", onPlanDay) }
        }
        if (!nano && hasGoal && goalKm != null && week != null && !date.isAfter(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))))
            item(key = "week") { WeekBar(week.first, week.second, goalKm) }
        item(key = "add") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("+ Add your own session", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).border(1.5.dp, planLine(), CircleShape).clickable(onClick = onAdd).padding(horizontal = 14.dp, vertical = 9.dp))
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
    var hard by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = cs.background) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Add to ${date.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(what, { what = it }, label = { Text("What") }, placeholder = { Text("Long run with friends") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(km, { km = it }, label = { Text("Distance (km)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp))
                OutlinedTextField(time, { time = it }, label = { Text("Time") }, placeholder = { Text("09:30") }, singleLine = true,
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hard session (the coach keeps the day after easy)", fontSize = 14.sp, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Switch(hard, { hard = it }, colors = SwitchDefaults.colors(checkedTrackColor = cs.primary, checkedThumbColor = cs.onPrimary, checkedBorderColor = cs.primary))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Cancel", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(CircleShape).background(CardColor).clickable(onClick = onDismiss).padding(vertical = 13.dp))
                Text("Add", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = cs.surface,
                    modifier = Modifier.weight(1f).clip(CircleShape).background(cs.onSurface)
                        .clickable { onAdd(what, km.replace(',', '.').toDoubleOrNull(), time, hard) }.padding(vertical = 13.dp))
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
                    Text(d.format(dayName), fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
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
                OutlinedTextField(title, { title = it }, label = { Text("What") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                OutlinedTextField(km, { km = it }, label = { Text("Distance (km)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(14.dp))
                OutlinedTextField(detail, { detail = it }, label = { Text("How") }, shape = RoundedCornerShape(14.dp))
                TextButton(onClick = onDelete) { Text("Remove from the plan", color = BadColor) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, km.replace(',', '.').toDoubleOrNull(), detail) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal fun dayWord(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
internal fun dayFull(d: LocalDate): String = d.format(dayName)
