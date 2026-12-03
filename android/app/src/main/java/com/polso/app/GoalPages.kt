package com.polso.app

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

private val longDate = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

/* ---------------- shared pieces for the editor pages ---------------- */

/** A page with rows that scroll and one dark Save button pinned at the bottom. */
@Composable
private fun EditorPage(title: String, onBack: () -> Unit, save: String, canSave: Boolean, onSave: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { PageTitle(title, onBack) }
            content()
        }
        Button(
            onClick = onSave, enabled = canSave, shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(54.dp),
        ) { Text(save, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
    }
}

/** One number you can step up and down, for the simple pickers. */
@Composable
private fun Wheel(label: String, value: String, onUp: () -> Unit, onDown: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Muted)
        IconButton(onClick = onUp) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "More $label") }
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 12.dp, vertical = 6.dp))
        IconButton(onClick = onDown) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Less $label") }
    }
}

/** Picks a time: h:mm:ss for a race, m:ss for a pace. */
@Composable
private fun TimeDialog(title: String, seconds: Int, hours: Boolean, onDone: (Int) -> Unit, onDismiss: () -> Unit) {
    var h by remember { mutableIntStateOf(seconds / 3600) }
    var m by remember { mutableIntStateOf(if (hours) seconds / 60 % 60 else seconds / 60) }
    var s by remember { mutableIntStateOf(seconds % 60) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                if (hours) Wheel("hours", "$h", { h = (h + 1) % 10 }, { h = (h + 9) % 10 })
                Wheel("min", "%02d".format(m), { m = (m + 1) % 60 }, { m = (m + 59) % 60 })
                Wheel("sec", "%02d".format(s), { s = (s + 5) % 60 }, { s = (s + 55) % 60 })
            }
        },
        confirmButton = { TextButton(onClick = { onDone(h * 3600 * (if (hours) 1 else 0) + m * 60 + s) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Picks a whole number between [min] and [max], e.g. height in cm. */
@Composable
private fun NumberDialog(title: String, value: Int, min: Int, max: Int, unit: String, onDone: (Int) -> Unit, onDismiss: () -> Unit) {
    var v by remember { mutableIntStateOf(value.coerceIn(min, max)) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Wheel(unit, "$v", { v = (v + 1).coerceAtMost(max) }, { v = (v - 1).coerceAtLeast(min) })
                Column(Modifier.padding(start = 12.dp)) {
                    TextButton(onClick = { v = (v + 10).coerceAtMost(max) }) { Text("+10") }
                    TextButton(onClick = { v = (v - 10).coerceAtLeast(min) }) { Text("−10") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(v) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The words of a goal, typed straight into a white card. */
@Composable
private fun WordsCard(field: androidx.compose.foundation.text.input.TextFieldState, hint: String) {
    val cs = MaterialTheme.colorScheme
    ListGroup {
        Box(Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(16.dp)) {
            if (field.text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, lineHeight = 22.sp, color = Muted)
            androidx.compose.foundation.text.BasicTextField(
                state = field, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences), textStyle = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = 15.sp, lineHeight = 22.sp, color = cs.onSurface),
                cursorBrush = SolidColor(cs.onSurface), modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/* ---------------- Your goal ---------------- */

private fun GoalType.icon(): ImageVector = when (this) {
    GoalType.RACE -> Icons.Filled.Star; GoalType.WEEKLY_KM -> Icons.Filled.DateRange; GoalType.PACE -> TrendIcon; GoalType.OTHER -> Icons.Filled.Edit
}
private fun GoalType.label() = when (this) { GoalType.RACE -> "Race"; GoalType.WEEKLY_KM -> "Weekly distance"; GoalType.PACE -> "Pace"; GoalType.OTHER -> "Something else" }
private fun GoalType.line() = when (this) {
    GoalType.RACE -> "A time on race day"; GoalType.WEEKLY_KM -> "Km every week"; GoalType.PACE -> "A pace per km"; GoalType.OTHER -> "In your own words"
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun GoalScreen(days: List<Day>, today: LocalDate, onBack: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val old = remember { Goals.load(context) }
    var type by remember { mutableStateOf(old?.type ?: GoalType.WEEKLY_KM) }
    var dist by remember { mutableStateOf(if (old?.type == GoalType.RACE) old.km ?: 21.0975 else 21.0975) }
    var raceSec by remember { mutableStateOf(if (old?.type == GoalType.RACE) old.seconds else null) }
    var date by remember { mutableStateOf(if (old?.type == GoalType.RACE) old.date else null) }
    var weekly by remember { mutableIntStateOf(if (old?.type == GoalType.WEEKLY_KM) (old.km ?: 25.0).roundToInt() else 25) }
    var paceSec by remember { mutableIntStateOf(if (old?.type == GoalType.PACE) old.seconds ?: 360 else 360) }
    val noteField = androidx.compose.foundation.text.input.rememberTextFieldState(old?.note ?: "")
    val note = noteField.text.toString()
    var dialog by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }

    val goal: Goal? = when (type) {
        GoalType.RACE -> raceSec?.let { Goal(type, dist, it, date, note.trim()) }
        GoalType.WEEKLY_KM -> Goal(type, weekly.toDouble(), note = note.trim())
        GoalType.PACE -> Goal(type, seconds = paceSec, note = note.trim())
        GoalType.OTHER -> note.trim().takeIf { it.isNotEmpty() }?.let { Goal(type, note = it) }
    }
    val status = remember(old) { old?.let { GoalMath.status(it, days, today) } }

    EditorPage("Your goal", onBack, if (old == null) "Save goal" else "Save changes", goal != null, { Goals.save(context, goal); onSaved() }) {
        // Where you stand on the goal you have now.
        if (status != null) item {
            Box14 {
                Text(status.goal.title(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (status.subtitle.isNotBlank()) Text(status.subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
                status.progress.forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        Text(p.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)); Text(p.value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                    p.share?.let {
                        LinearProgressIndicator(progress = { it.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).clip(CircleShape),
                            color = GoodColor, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh, drawStopIndicator = {})
                    }
                }
            }
        }
        item { GroupLabel("Kind of goal") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GoalType.entries.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { t ->
                            val on = t == type
                            Column(
                                Modifier.weight(1f).clip(MaterialTheme.shapes.large).background(CardColor)
                                    .border(2.dp, if (on) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent, MaterialTheme.shapes.large)
                                    .clickable { type = t }.padding(14.dp),
                            ) {
                                Icon(t.icon(), contentDescription = null, modifier = Modifier.size(22.dp), tint = if (on) MaterialTheme.colorScheme.primary else Muted)
                                Spacer(Modifier.height(8.dp))
                                Text(t.label(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                Text(t.line(), style = MaterialTheme.typography.labelMedium, color = Muted)
                            }
                        }
                    }
                }
            }
        }
        if (type != GoalType.OTHER) {
            item { GroupLabel("Details") }
            item {
                ListGroup {
                    when (type) {
                        GoalType.RACE -> {
                            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)) {
                                Text("Distance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                                    listOf(5.0 to "5K", 10.0 to "10K", 21.0975 to "Half", 42.195 to "Marathon").forEach { (d, t) -> Chip(t, dist == d) { dist = d } }
                                }
                            }
                            RowDivider()
                            ListRow("Target time", "Your finish time on race day", value = raceSec?.let { hms(it) } ?: "Choose", onClick = { dialog = "race" })
                            RowDivider()
                            ListRow("Race date", if (date == null) "Optional. The coach counts the weeks left." else null,
                                value = date?.format(longDate) ?: "Choose", onClick = { dialog = "date" })
                        }
                        GoalType.WEEKLY_KM -> ListRow("Weekly distance", "Monday to Sunday, all your runs together") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StepButton("−") { weekly = (weekly - 1).coerceAtLeast(1) }
                                Text("$weekly km", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.width(64.dp))
                                StepButton("+") { weekly = (weekly + 1).coerceAtMost(200) }
                            }
                        }
                        GoalType.PACE -> ListRow("Pace target", "The average pace you want on your runs", value = paceText(paceSec), onClick = { dialog = "pace" })
                        GoalType.OTHER -> {}
                    }
                }
            }
        }
        item { GroupLabel(if (type == GoalType.OTHER) "Your goal, in your own words" else "In your own words (optional)") }
        item { WordsCard(noteField, "For example: first half marathon, I want to finish strong and not injured.") }
        goal?.takeIf { it.type == GoalType.RACE }?.let { g ->
            item {
                val pace = ((g.seconds ?: 0) / (g.km ?: 1.0)).toInt()
                val wk = ((g.km ?: 0.0) * 1.2).coerceIn(15.0, 60.0).let { (it / 5).toInt() * 5 }
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.tertiaryContainer).padding(14.dp)) {
                    Icon(SparkleIcon, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                    Text("  Target pace ${paceText(pace)} · about $wk km a week", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
        }
        if (old != null) item {
            Spacer(Modifier.height(8.dp))
            ListGroup {
                Text("Remove goal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, color = BadColor,
                    modifier = Modifier.fillMaxWidth().clickable { confirmRemove = true }.padding(horizontal = 16.dp, vertical = 14.dp))
            }
        }
    }

    when (dialog) {
        "race" -> TimeDialog("Target time", raceSec ?: 7200, true, { raceSec = it.takeIf { s -> s > 0 }; dialog = null }, { dialog = null })
        "pace" -> TimeDialog("Pace per km", paceSec, false, { paceSec = it.coerceIn(120, 900); dialog = null }, { dialog = null })
        "date" -> {
            val start = (date ?: today.plusWeeks(12)).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
            val state = rememberDatePickerState(initialSelectedDateMillis = start)
            DatePickerDialog(
                onDismissRequest = { dialog = null },
                confirmButton = { TextButton(onClick = {
                    date = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; dialog = null
                }) { Text("Done") } },
                dismissButton = { TextButton(onClick = { date = null; dialog = null }) { Text("No date") } },
            ) { DatePicker(state) }
        }
    }
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text("Remove your goal?") },
        text = { Text("The coach will stop planning around it. You can set a new one any time.") },
        confirmButton = { TextButton(onClick = { Goals.save(context, null); confirmRemove = false; onSaved() }) { Text("Remove", color = BadColor) } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
    )
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    // A Material tonal icon button: 48 dp to tap, and it reads "Increase" or "Decrease" to TalkBack.
    androidx.compose.material3.FilledTonalIconButton(
        onClick = onClick, shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
        colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface),
        modifier = Modifier.semantics { contentDescription = if (text == "+") "Increase" else "Decrease" },
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium, modifier = Modifier.clearAndSetSemantics {})
    }
}

/* ---------------- About you ---------------- */

@Composable
fun ProfileScreen(days: List<Day>, onBack: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val old = remember { Profiles.load(context) }
    var birthDate by remember { mutableStateOf(old.birthDate) }
    var birthMonth by remember { mutableStateOf(old.birthMonth) }
    var height by remember { mutableStateOf(old.heightCm) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val weight = latestWeight(days)
    val profile = Profile(birthDate, if (birthDate == null) birthMonth else null, height)

    EditorPage("About you", onBack, "Save", true, { Profiles.save(context, profile); onSaved() }) {
        item { Hint("Your age and height help the coach judge heart rate and pace. The coach only gets your age, never the date.") }
        item {
            ListGroup {
                ListRow("Birthday", if (birthDate == null && birthMonth != null) "Month and year only, the more private choice" else null,
                    value = profile.birthText() ?: "Add", onClick = { dialog = "birth" })
                RowDivider()
                ListRow("Height", value = height?.let { "$it cm" } ?: "Add", onClick = { dialog = "height" })
                RowDivider()
                ListRow("Weight", weight?.let { "From ${it.app.ifBlank { "your scale" }}, ${it.date.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))} · read from Health Connect" }
                    ?: "Read from your scale app through Health Connect", value = weight?.let { "%.1f kg".format(Locale.ENGLISH, it.kg) } ?: "None yet")
            }
        }
    }

    when (dialog) {
        "height" -> NumberDialog("Height", height ?: 175, 100, 250, "cm", { height = it; dialog = null }, { dialog = null })
        "birth" -> BirthDialog(birthDate, birthMonth, { d, m -> birthDate = d; birthMonth = m; dialog = null }, { dialog = null })
    }
}

/** Month and year, and the day only if you want to give it. */
@Composable
private fun BirthDialog(date: LocalDate?, month: YearMonth?, onDone: (LocalDate?, YearMonth?) -> Unit, onDismiss: () -> Unit) {
    val start = date?.let { YearMonth.from(it) } ?: month ?: YearMonth.of(1990, 1)
    var y by remember { mutableIntStateOf(start.year) }
    var m by remember { mutableIntStateOf(start.monthValue) }
    var withDay by remember { mutableStateOf(date != null) }
    var d by remember { mutableIntStateOf(date?.dayOfMonth ?: 1) }
    val maxDay = YearMonth.of(y, m).lengthOfMonth()
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Birthday") },
        text = {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (withDay) Wheel("day", "${d.coerceAtMost(maxDay)}", { d = d % maxDay + 1 }, { d = if (d <= 1) maxDay else d - 1 })
                    Wheel("month", Month.of(m).getDisplayName(TextStyle.SHORT, Locale.ENGLISH), { m = m % 12 + 1 }, { m = if (m == 1) 12 else m - 1 })
                    Wheel("year", "$y", { y = (y + 1).coerceAtMost(LocalDate.now().year - 10) }, { y = (y - 1).coerceAtLeast(1920) })
                }
                Box(Modifier.padding(top = 8.dp).clip(MaterialTheme.shapes.medium)) {
                    ToggleRow("Add the day too", "Month and year are enough, and more private.", withDay) { withDay = it }
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            if (withDay) onDone(LocalDate.of(y, m, d.coerceAtMost(maxDay)), null) else onDone(null, YearMonth.of(y, m))
        }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
