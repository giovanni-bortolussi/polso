package com.polso.app

import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/* ---------------- icons ---------------- */

private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()

val SparkleIcon = icon("Sparkle", "M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9zM11.5,9.5L9,4 6.5,9.5 1,12l5.5,2.5L9,20l2.5,-5.5L17,12l-5.5,-2.5zM19,15l-1.25,2.75L15,19l2.75,1.25L19,23l1.25,-2.75L23,19l-2.75,-1.25L19,15z")
val TrendIcon = icon("Trend", "M16,6l2.29,2.29 -4.88,4.88 -4,-4L2,16.59 3.41,18l6,-6 4,4 6.3,-6.29L22,12V6z")

val ArrowUpIcon = icon("ArrowUp", "M4,12l1.41,1.41L11,7.83V20h2V7.83l5.58,5.59L20,12l-8,-8 -8,8z")

private val dayShort = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val dayLong = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val hm = DateTimeFormatter.ofPattern("HH:mm")

/* ---------------- colour ---------------- */

/** The weekly km colour: green, the colour of a goal being reached. */
@Composable
fun keyColor(@Suppress("UNUSED_PARAMETER") key: String? = null): Color = GoodColor

/** The note's colours by how rested you look, like a mood: rested = mint, steady = sky, tired = peach to rose. */
@Composable
private fun stateBrush(state: String): androidx.compose.ui.graphics.Brush {
    val dark = isDark()
    val (a, b) = when (state) {
        "fresh" -> if (dark) 0xFF15372D to 0xFF173A40 else 0xFFD9F5E6 to 0xFFE3F1F6
        "tired" -> if (dark) 0xFF3D2A1C to 0xFF3B2029 else 0xFFFFE9D6 to 0xFFFDE1E6
        else -> if (dark) 0xFF1B2A40 to 0xFF272640 else 0xFFE3EDFB to 0xFFECE7FB
    }
    return androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(a), Color(b)))
}

private fun stateWord(state: String) = when (state) { "fresh" -> "Rested"; "tired" -> "Tired"; else -> "Steady" }

/** The sky behind the Coach title follows the time of day, like Tide Guide. It reaches up behind the clock. */
@Composable
private fun skyColor(hour: Int): Color {
    val dark = isDark()
    val c = when (hour) {
        in 5..10 -> if (dark) 0xFF3A2622 else 0xFFFFE3CF   // morning peach
        in 11..16 -> if (dark) 0xFF15304A else 0xFFD6EBFF  // day sky
        in 17..20 -> if (dark) 0xFF2E2448 else 0xFFECDDFB  // evening lilac
        else -> if (dark) 0xFF121836 else 0xFFD7DCF5       // night
    }
    return Color(c)
}

/* ---------------- COACH ---------------- */

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CoachScreen(days: List<Day>, today: LocalDate, claudeOn: Boolean, askFocus: Boolean, autoNote: Boolean, onWhy: (String) -> Unit, onSettings: () -> Unit, onClaude: () -> Unit, onTrends: () -> Unit, onGoal: () -> Unit) {
    val context = LocalContext.current
    // Calls run in CoachJobs, outside this screen, so they finish even if you switch tabs.
    val version by CoachJobs.version.collectAsState()
    val noteBusy by CoachJobs.noteBusy.collectAsState()
    val noteError by CoachJobs.noteError.collectAsState()
    val sending by CoachJobs.sending.collectAsState()
    val sendError by CoachJobs.sendError.collectAsState()
    val nanoNews by NanoWatch.news.collectAsState()
    val all = remember(version) { CoachStore.days(context) }
    val plans = remember(version) { PlanStore.all(context) }
    val pending = remember(version) { PlanStore.pendingDates(context) }
    val day = all.firstOrNull { it.date == today } ?: CoachDay(today, null, emptyList())
    val inputField = androidx.compose.foundation.text.input.rememberTextFieldState()
    val input = inputField.text.toString()
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val nano = ClaudeSettings.nano(context)
    val goal = remember(version) { Goals.load(context) }
    val goalKm = remember(goal, days) { goal?.let { GoalMath.status(it, days, today).weeklyKm } }
    val week = remember(version, days) { PlanStore.week(context, days, today) }

    // One page per day: from your first day with the coach (at least this Monday) to a week ahead. Today in between.
    val monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
    val firstChat = all.firstOrNull { it.note != null || it.chat.isNotEmpty() }?.date
    val first = if (firstChat != null && firstChat.isBefore(monday)) firstChat else monday
    val last = today.plusDays(7)
    val dates = remember(first, last) { generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList() }
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = dates.indexOf(today)) { dates.size }
    val shown = dates[pager.currentPage.coerceIn(dates.indices)]
    fun go(d: LocalDate) { val i = dates.indexOf(d); if (i >= 0) scope.launch { pager.animateScrollToPage(i) } }
    fun hasChat(d: LocalDate) = all.any { it.date == d && (it.note != null || it.chat.isNotEmpty()) }
    // Any change to the plan, a note or the chat redraws the home screen widget.
    LaunchedEffect(version) { WidgetData.refresh(context, days, today) }
    // Back on another day returns to today, before leaving the app.
    androidx.activity.compose.BackHandler(enabled = LocalPageOnTop.current && shown != today) { go(today) }

    var adding by remember { mutableStateOf<LocalDate?>(null) }
    var moving by remember { mutableStateOf<PlanItem?>(null) }
    var editing by remember { mutableStateOf<PlanItem?>(null) }
    fun changed() { CoachJobs.version.value++ }

    fun getNote() = CoachJobs.note(context, days, today)
    fun send() {
        // On a day ahead, the question goes to today's chat about that day.
        val text = if (shown.isAfter(today) && input.isNotBlank()) "About ${dayFull(shown)}: $input" else input
        if (CoachJobs.send(context, days, today, text)) { inputField.clearText(); if (shown != today) go(today) }
    }
    fun planDay(d: LocalDate) { if (CoachJobs.send(context, days, today, "Plan ${dayFull(d)} for me.")) go(today) }
    /** The last message is yours and no answer is on its way: offer to ask again. */
    val unanswered = day.chat.lastOrNull()?.fromMe == true && !sending

    // Follow today's chat as it grows.
    val firstSize = remember { day.chat.size }
    LaunchedEffect(day.chat.size, sending) {
        if (day.chat.size > firstSize || sending) list.animateScrollToItem(list.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1)
    }
    LaunchedEffect(askFocus) { if (askFocus && claudeOn) runCatching { focus.requestFocus() } }
    // Opened from "your morning note is waiting": write it now.
    LaunchedEffect(autoNote) { if (autoNote && claudeOn && day.note == null) getNote() }

    val sky = skyColor(java.time.LocalTime.now().hour)
    val bg = MaterialTheme.colorScheme.background
    // The sky starts behind the status bar, at the very top of the screen.
    // On a tablet or an open foldable the sky fills the screen, and the day sits in a column in the middle.
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to sky, 0.42f to bg, 1f to bg)), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = MaxContentWidth).fillMaxSize().statusBarsPadding()) {
        val title = when { shown == today -> "Coach"; shown.isBefore(today) -> "Diary"; else -> "Plan" }
        // No model name up here: it sits in small grey under each note and answer, and in Settings > Coach AI.
        BigTitle(title, shown.format(dayLong), onSettings, overColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f), onTrends = onTrends)
        WeekStrip(shown, today, first, last, ::hasChat, { d -> plans.any { it.date == d } }, pending, ::go)
        Spacer(Modifier.height(6.dp))
        // The Ask field and the down arrow float over the pages as one bar; each page keeps room at its end for it.
        val bottom = WindowInsets.ime.union(WindowInsets.navigationBars)
        val barRoom = bottom.asPaddingValues().calculateBottomPadding() + 84.dp
        Box(Modifier.weight(1f)) {
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { dates[it].toString() }) { page ->
            val d = dates[page]
            when {
                d.isBefore(today) -> PastPage(d, all.firstOrNull { it.date == d }, days.firstOrNull { it.date == d }, plans.filter { it.date == d }, days, today, barRoom,
                    note = { n -> NoteCard(n, onWhy, busy = false, error = null, onAgain = null, today = today) },
                    bubble = { m, state -> Bubble(m, days, today, state) })
                d.isAfter(today) -> FuturePage(d, plans.filter { it.date == d }, today, pending, nano, goal != null, week, goalKm, barRoom,
                    onAdd = { adding = d }, onPlanDay = { planDay(d) }, onGoal = onGoal, onClaude = onClaude,
                    onMove = { moving = it }, onSkip = { PlanStore.skip(context, it); changed() }, onEdit = { editing = it })
                else -> LazyColumn(
            Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = barRoom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Gemini Nano changed on the phone: say so once, until you close it.
            nanoNews?.let { news ->
                item(key = "nano-news") {
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.tertiaryContainer)
                        .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(SparkleIcon, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(news.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                            if (news.needsDownload) TextButton(onClick = { Nano.startDownload(); NanoWatch.dismiss(context); onClaude() },
                                contentPadding = PaddingValues(0.dp)) { Text("Download it") }
                        }
                        IconButton(onClick = { NanoWatch.dismiss(context) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            // Today's own plan, at the top.
            plans.filter { it.date == today && (it.source == PlanSource.YOU || (!nano && goal != null)) }.forEach { p ->
                item(key = "plan-" + p.id) { PlanCard(p, null, today, today in pending, { moving = p }, { PlanStore.skip(context, p); changed() }, { editing = p }) }
            }
            item(key = "note") {
                when {
                    !claudeOn -> Box14 {
                        Text("Turn on your coach", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("Pick an AI in Coach AI settings: Claude with your own key, or Gemini Nano, which is free and works offline. " +
                            "The coach writes a note for today and answers your questions, from your data and your goal.", style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp, color = Muted)
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = onClaude) { Text("Open Coach AI") }
                    }
                    day.note == null -> Box14 {
                        if (ClaudeSettings.noCredit(context) && !ClaudeSettings.nano(context)) NoCreditBanner()
                        Text("No note yet today", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("The coach reads your last nights, your runs and your goal, then tells you what to do today and this week.",
                            style = MaterialTheme.typography.bodyLarge, lineHeight = 22.sp, color = Muted)
                        Spacer(Modifier.height(14.dp))
                        if (noteBusy) Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.LoadingIndicator(Modifier.size(28.dp)); Text("  Reading your data…")
                        } else Button(onClick = ::getNote) { Text("Get today's note") }
                        noteError?.let { Text(it, color = WarnText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
                    }
                    else -> NoteCard(day.note, onWhy, busy = noteBusy, error = noteError, onAgain = ::getNote, today = today)
                }
            }
            // Offer the morning note under today's note, until it's set up or closed.
            if (claudeOn) item(key = "morning") { MorningInvite() }
            items(day.chat.size) { i -> Bubble(day.chat[i], days, today, day.note?.state ?: "steady") }
            if (sending) item { TypingBubble(day.note?.state ?: "steady") }
            sendError?.let { item { Text(it, color = WarnText, style = MaterialTheme.typography.bodySmall) } }
            if (unanswered && claudeOn) item {
                OutlinedButton(onClick = { CoachJobs.retry(context, days, today) }) { Text("No answer yet. Ask again") }
            }
            if (nano) item(key = "nano-plans") {
                Text("Plans need Claude. With Gemini Nano you can still chat and swipe back through past days.", style = MaterialTheme.typography.labelMedium, color = Muted,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
            }
        }
            }
        }
        // On any other day, "Today" sits just above the Ask bar, always in the same place.
        // It fades by fading each thing it draws (ModulateAlpha), not through a layer cut to its size,
        // which showed a rectangle around the pill's shadow while it came and went.
        val todayAlpha by androidx.compose.animation.core.animateFloatAsState(if (shown != today) 1f else 0f, label = "today")
        if (todayAlpha > 0f) Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bottom).padding(bottom = 82.dp).graphicsLayer {
            alpha = todayAlpha; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
        }) {
            TodayPill("Today") { if (shown != today) go(today) }
        }
        // A soft fade of the page colour behind the bar, so the content scrolling under it doesn't fight with it.
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(barRoom + 8.dp)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to bg.copy(alpha = 0f), 0.45f to bg.copy(alpha = 0.85f), 1f to bg)))
        // The floating bar: the Ask field and, only while you are scrolled up today, a round arrow back to the latest message.
        // It rests just above Android's gesture bar and rides up with the keyboard.
        Row(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bottom).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // A past day is read-only: a bar of exactly the Ask field's size and place, so nothing around it moves.
            if (shown.isBefore(today)) androidx.compose.material3.Surface(Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(28.dp),
                color = barColor(), shadowElevation = 10.dp, border = barBorder()) {
                Box(contentAlignment = Alignment.Center) { Text("A past day · read only", style = MaterialTheme.typography.bodyMedium, color = Muted) }
            }
            else if (claudeOn) AskField(inputField, !sending, focus, ::send, Modifier.weight(1f),
                placeholder = if (shown == today) "Ask your coach" else "Ask about ${dayWord(shown)}") else Spacer(Modifier.weight(1f))
            androidx.compose.animation.AnimatedVisibility(
                shown == today && list.canScrollForward,
                // Grow and shrink without fading or clipping: a fade or a clip draws the button in a box cut to its size,
                // which turned its round shadow into a square while it came and went.
                enter = androidx.compose.animation.scaleIn() + androidx.compose.animation.expandHorizontally(clip = false),
                exit = androidx.compose.animation.scaleOut() + androidx.compose.animation.shrinkHorizontally(clip = false),
            ) {
                val cs = MaterialTheme.colorScheme
                // The Surface's own onClick keeps the touch ripple inside the circle.
                androidx.compose.material3.Surface(
                    onClick = { scope.launch { list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) } },
                    shape = CircleShape, color = barColor(), shadowElevation = 10.dp, border = barBorder(),
                    modifier = Modifier.padding(start = 8.dp).size(52.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(ArrowUpIcon, contentDescription = "Go to the latest message", tint = cs.onSurface, modifier = Modifier.size(20.dp).graphicsLayer(rotationZ = 180f))
                    }
                }
            }
        }
        }
    }
    }

    adding?.let { d -> AddSessionSheet(d, onDismiss = { adding = null }, onAdd = { what, km, time, hard -> PlanStore.addYours(context, d, what, km, time, hard); adding = null; changed() }) }
    moving?.let { p -> MoveDialog(p, today, onDismiss = { moving = null }, onMove = { to -> PlanStore.move(context, p, to); moving = null; changed() }) }
    editing?.let { p -> EditPlanDialog(p, onDismiss = { editing = null }, onSave = { t, km, det -> PlanStore.edit(context, p, t, km, det); editing = null; changed() },
        onDelete = { PlanStore.remove(context, p.id); editing = null; changed() }) }
}

/** The floating bar's surface: white by day, a lifted grey by night that stands out from the dark bubbles. */
@Composable
private fun barColor() = if (isDark()) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLowest

/** A thin edge so the bar reads as its own layer over any bubble colour. */
@Composable
private fun barBorder() = androidx.compose.foundation.BorderStroke(1.dp, if (isDark()) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f))

/** The floating "Ask your coach" field: a soft pill with the send button inside. */
@Composable
private fun AskField(field: androidx.compose.foundation.text.input.TextFieldState, enabled: Boolean, focus: FocusRequester, onSend: () -> Unit, modifier: Modifier, placeholder: String = "Ask your coach") {
    val cs = MaterialTheme.colorScheme
    val input = field.text
    val canSend = input.isNotBlank() && enabled
    androidx.compose.material3.Surface(
        modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
        color = barColor(), shadowElevation = 10.dp, border = barBorder(),
    ) {
        Row(Modifier.heightIn(min = 56.dp).padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(SparkleIcon, contentDescription = null, tint = cs.tertiary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (input.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = Muted)
                androidx.compose.foundation.text.BasicTextField(
                    state = field, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences), lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = 15.sp, lineHeight = 21.sp, color = cs.onSurface),
                    cursorBrush = SolidColor(cs.onSurface), modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.FilledIconButton(
                onClick = onSend, enabled = canSend, shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
                colors = androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(
                    containerColor = cs.primary, contentColor = cs.onPrimary, disabledContainerColor = cs.surfaceContainerHigh, disabledContentColor = cs.outline,
                ),
            ) {
                Icon(ArrowUpIcon, contentDescription = "Send", modifier = Modifier.size(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteCard(n: CoachNote, onWhy: (String) -> Unit, busy: Boolean, error: String?, onAgain: (() -> Unit)?, today: LocalDate) {
    val context = LocalContext.current
    val dark = isDark()
    val ink = if (dark) Color(0xFFF1F4F3) else Color(0xFF0F1412)
    val chip = if (dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.75f)
    // The day's note is the coach's first message: a bubble with its tail at the bottom left, like the answers below it.
    Column(Modifier.fillMaxWidth()) {
    Column(Modifier.fillMaxWidth().padding(end = 20.dp).clip(RoundedCornerShape(26.dp, 26.dp, 26.dp, 6.dp)).background(stateBrush(n.state)).padding(16.dp)) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            if (ClaudeSettings.noCredit(context) && n.model != Nano.TITLE) NoCreditBanner()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stateWord(n.state), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.background(chip, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp))
                Text("  " + (if (n.at.toLocalDate() == today) "Today" else n.at.format(dayShort)) + ", ${n.at.format(hm)}", style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.65f))
            }
            Spacer(Modifier.height(12.dp))
            Text(n.title, style = MaterialTheme.typography.titleLarge, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
            if (n.today.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(n.today, style = MaterialTheme.typography.bodyLarge, lineHeight = 22.sp) }
            if (n.week.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text("This week", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = ink.copy(alpha = 0.65f))
                Spacer(Modifier.height(2.dp))
                Text(n.week, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
            }
            if (n.why.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    n.why.forEach { w ->
                        Text(w.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                            modifier = Modifier.minimumInteractiveComponentSize().clip(CircleShape).background(chip).clickable(role = Role.Button, onClickLabel = "Open") { w.key?.let(onWhy) }.padding(horizontal = 11.dp, vertical = 7.dp))
                    }
                }
            }
            if (busy || onAgain != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    if (busy) androidx.compose.material3.LoadingIndicator(Modifier.size(26.dp), color = ink)
                    else onAgain?.let { TextButton(onClick = it) { Text("Write it again", color = ink, fontWeight = FontWeight.SemiBold) } }
                }
            }
            error?.let { Text(it, color = WarnText, style = MaterialTheme.typography.bodySmall) }
        }
    }
    ModelBy(n.model)
    }
}

@Composable
private fun Bubble(m: ChatMsg, days: List<Day>, today: LocalDate, state: String, small: Boolean = false) {
    val me = m.fromMe
    val cs = MaterialTheme.colorScheme
    // Like a messaging app: your words in a dark bubble on the right, the coach's on the left in the colours of that day's note.
    val coachBg = stateBrush(state)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (me) Alignment.End else Alignment.Start) {
        Column(
            Modifier.widthIn(max = 320.dp)
                .let { if (me) it.background(cs.primary, RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)) else it.background(coachBg, RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp)) }
                .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            Text(m.text, fontSize = if (small) 13.5.sp else 14.5.sp, lineHeight = if (small) 19.sp else 21.sp, color = if (me) cs.onPrimary else cs.onSurface)
            m.chart?.let { key ->
                Spacer(Modifier.height(10.dp))
                Column(Modifier.fillMaxWidth().background(CardColor.copy(alpha = 0.7f), MaterialTheme.shapes.medium).padding(10.dp)) { MiniChart(key, days, today) }
            }
            // Inside the coach's bubble, at the bottom: anything it remembered.
            if (!me) m.noted?.let { Text("Saved to what the coach knows: $it", style = MaterialTheme.typography.labelMedium, lineHeight = 16.sp, color = cs.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 8.dp)) }
        }
        // Just under the bubble, in small grey: the time, and for the coach which AI wrote it.
        ModelBy(if (me) null else m.model, at = m.at, end = me)
        // A plan change the coach proposed with this answer: you choose.
        if (!me) m.proposal?.let { ProposalCard(it) }
    }
}

/** "The coach is writing": three dots that rise and fall in a small bubble, like in messaging apps. */
@Composable
private fun TypingBubble(state: String) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "typing")
    val phase by t.animateFloat(0f, 3f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "phase")
    val dot = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.background(stateBrush(state), RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp)).padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { i ->
            val d = ((phase - i + 3) % 3).let { if (it < 1f) it else 0f }
            val lift = kotlin.math.sin(d * Math.PI).toFloat()
            Box(Modifier.size(8.dp).graphicsLayer(translationY = -lift * 5.dp.value * 2.6f).background(dot.copy(alpha = 0.45f + 0.55f * lift), CircleShape))
        }
    }
}

/** A chart drawn on the phone from your own data, when the coach asks for one. */
@Composable
private fun MiniChart(key: String, days: List<Day>, today: LocalDate) {
    if (key == "KM") {
        val km = GoalMath.weeklyKm(days, today).map { it.second }
        val goal = Goals.load(LocalContext.current)?.let { GoalMath.status(it, days, today).weeklyKm }
        KmBars(km, goal)
        return
    }
    val s = runCatching { Series.valueOf(key) }.getOrNull() ?: return
    val t = remember(days) { Trends.all(days, today).firstOrNull { it.series == s } }
    Text(s.title + " · " + Trends.RANGE.lowercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Muted)
    TrendLine(Trends.points(days, s, today), s.normal(days, today), s, toneColor(t?.tone ?: Tone.FLAT), Modifier.fillMaxWidth().height(90.dp))
}

@Composable
private fun PastDay(d: CoachDay, days: List<Day>, today: LocalDate) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().animateContentSize().clip(MaterialTheme.shapes.large).background(CardColor)
            .clickable { open = !open }.padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(d.date.format(dayShort), style = MaterialTheme.typography.labelMedium, color = Muted)
                Text(d.note?.title ?: "Chat", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis)
            }
            Text(if (d.chat.isEmpty()) "" else "${d.chat.size} messages", style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.padding(start = 8.dp))
        }
        if (open) {
            Spacer(Modifier.height(8.dp))
            d.note?.let { n ->
                if (n.today.isNotBlank()) Text(n.today, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                if (n.week.isNotBlank()) Text(n.week, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
            }
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                d.chat.forEach { Bubble(it, days, today, d.note?.state ?: "steady", small = true) }
            }
        }
    }
}

/* ---------------- charts ---------------- */

/** Weekly averages as a line, with your normal as a grey band. The last point is this week. */
@Composable
internal fun TrendLine(values: List<Double?>, n: Normal?, s: Series, line: Color, modifier: Modifier) {
    val band = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val label = Muted
    Column {
        Canvas(modifier) {
            val all = values.filterNotNull() + listOfNotNull(n?.low, n?.high)
            if (all.isEmpty()) return@Canvas
            val span = ((all.max() - all.min())).coerceAtLeast(0.001)
            val lo = all.min() - span * 0.15; val hi = all.max() + span * 0.15
            // Higher values go up, except pace, where faster (fewer seconds per km) goes up.
            fun y(v: Double): Float { var t = (v - lo) / (hi - lo); if (s == Series.PACE) t = 1 - t; return (size.height * (1 - t)).toFloat() }
            fun x(i: Int) = if (values.size < 2) size.width / 2 else size.width * i / (values.size - 1)
            n?.let { val a = y(it.low); val b = y(it.high); drawRoundRect(band, Offset(0f, minOf(a, b)), Size(size.width, kotlin.math.abs(a - b)), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx())) }
            val pts = values.mapIndexedNotNull { i, v -> v?.let { Offset(x(i), y(it)) } }
            val path = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
            if (pts.size >= 2) {
                val fill = Path().apply { moveTo(pts.first().x, size.height); pts.forEach { lineTo(it.x, it.y) }; lineTo(pts.last().x, size.height); close() }
                drawPath(fill, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(line.copy(alpha = 0.16f), line.copy(alpha = 0f))))
            }
            drawPath(path, line, style = Stroke(2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            pts.lastOrNull()?.let { drawCircle(line, 4.5.dp.toPx(), it) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(Trends.FROM, style = MaterialTheme.typography.labelSmall, color = label, modifier = Modifier.weight(1f))
            Text(Trends.TO, style = MaterialTheme.typography.labelSmall, color = label)
        }
    }
}

@Composable
private fun KmBars(km: List<Double>, goal: Double?) {
    val base = keyColor()
    val dim = MaterialTheme.colorScheme.outlineVariant
    GoalBars(km, goal, km.mapIndexed { i, v -> if (i == km.lastIndex) base else if (goal == null || v >= goal) base else dim },
        MaterialTheme.colorScheme.outline, km.mapIndexed { i, v -> (if (i == km.lastIndex) "This week" else if (i == km.lastIndex - 1) "Last week" else "${km.size - 1 - i} weeks ago") + " · " + kmText(v) })
}

@Composable
private fun Sparkline(values: List<Double?>, modifier: Modifier, c: Color, invert: Boolean = false) {
    Canvas(modifier) {
        val v = values.filterNotNull(); if (v.size < 2) return@Canvas
        val lo = v.min(); val span = (v.max() - lo).coerceAtLeast(0.001)
        val pts = values.mapIndexedNotNull { i, x ->
            x?.let { var t = (it - lo) / span; if (invert) t = 1 - t; Offset(size.width * i / (values.size - 1), (size.height * (1 - t)).toFloat() * 0.8f + size.height * 0.1f) }
        }
        drawPath(Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }, c,
            style = Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

/* ---------------- TRENDS ---------------- */

/** A clear section start on Trends: big dark title, a count, one grey line, and room above it. */
@Composable
private fun TrendHeading(title: String, count: Int?, hint: String) {
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 24.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            count?.let { Text("  ·  $it", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Muted) }
        }
        Text(hint, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
fun TrendsScreen(days: List<Day>, today: LocalDate, goal: GoalStatus?, focus: String?, list: androidx.compose.foundation.lazy.LazyListState, onMetric: (Series) -> Unit, onGoal: () -> Unit, onSettings: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val trends = remember(days) { Trends.all(days, today) }
    val captions = remember(days) { CoachStore.day(context, today).note?.captions ?: emptyMap() }
    val moving = trends.filter { it.moving }
    val steady = trends.filter { !it.moving }
    val rows = buildList {
        add("h-moving")
        if (moving.isEmpty()) add("none") else moving.forEach { add("t-" + it.series.name) }
        add("h-goal"); add("goal")
        if (steady.isNotEmpty()) { add("h-steady"); add("steady") }
        add("foot")
    }
    LaunchedEffect(focus) {
        val i = focus?.let { f -> rows.indexOfFirst { it == "t-$f" || (it == "steady" && steady.any { s -> s.series.name == f }) || (f == "KM" && it == "h-goal") } } ?: -1
        if (i >= 0) list.animateScrollToItem(i)
    }
    // Material's large top bar: the title shrinks as the list scrolls. Settings stays one tap away, top right.
    CollapsingPage("Trends", onBack, subtitle = Trends.RANGE, actions = {
        IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, contentDescription = "Settings") }
    }) { mod ->
    LazyColumn(mod, state = list, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, endPadding(24.dp)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(rows, key = { it }) { r ->
            when {
                r == "h-moving" -> TrendHeading("What's moving", moving.size, "Out of your normal, or changing for 3 weeks")
                r == "none" -> Box14 { Text("Nothing is moving. Your sleep, heart rate and breathing are steady and in your normal.", style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp) }
                r.startsWith("t-") -> moving.first { "t-" + it.series.name == r }.let { t ->
                    TrendCard(t, captions[t.series.name], focus == t.series.name) { onMetric(t.series) }
                }
                r == "h-goal" -> TrendHeading("Your goal", null, "Kilometres this week and the weeks before")
                r == "goal" -> GoalTrend(days, today, goal, captions["KM"], focus == "KM", onGoal)
                r == "h-steady" -> TrendHeading("Steady", steady.size, "In your normal")
                r == "steady" -> ListGroup {
                    steady.forEachIndexed { i, t ->
                        if (i > 0) RowDivider()
                        SteadyRow(t, focus == t.series.name) { onMetric(t.series) }
                    }
                }
                r == "foot" -> Text(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp), text = "Polso sorts these on your phone. A chart moves to the top when a number leaves your normal or keeps changing for 3 weeks. " +
                    "Green means it is moving the good way, red the other way, grey that it is flat. The grey band is your normal. For pace, faster is drawn higher.",
                    style = MaterialTheme.typography.labelMedium, lineHeight = 18.sp, color = Muted)
            }
        }
    }
    }
}

private fun Modifier.highlight(on: Boolean, c: Color) = if (on) border(2.dp, c, PolsoShapes.large) else this

@Composable
private fun Caption(text: String?) {
    text ?: return
    Row(Modifier.padding(top = 10.dp)) {
        Icon(SparkleIcon, contentDescription = "Coach", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(14.dp).padding(top = 3.dp))
        Text("  $text", style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TrendCard(t: Trend, caption: String?, focused: Boolean, onClick: () -> Unit) {
    val c = toneColor(t.tone)
    Box14(Modifier.highlight(focused, MaterialTheme.colorScheme.primary), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.series.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text((if (t.up) "↑ " else "↓ ") + t.series.word(t.up), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = c)
        }
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)) {
            Text(t.last?.let { t.series.format(it) } ?: "No data", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
            t.normal?.let { Text("  normal ${t.series.format(it.low)}–${t.series.format(it.high)}", style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(bottom = 4.dp)) }
        }
        TrendLine(t.weeks, t.normal, t.series, c, Modifier.fillMaxWidth().height(100.dp))
        Caption(caption)
    }
}

@Composable
private fun SteadyRow(t: Trend, focused: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(if (focused) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(t.series.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Text("In your normal", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Sparkline(t.weeks, Modifier.width(64.dp).height(26.dp), toneColor(t.tone), invert = t.series == Series.PACE)
        Text(t.last?.let { t.series.format(it) } ?: "–", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.widthIn(min = 84.dp))
    }
}

@Composable
private fun GoalTrend(days: List<Day>, today: LocalDate, goal: GoalStatus?, caption: String?, focused: Boolean, onGoal: () -> Unit) {
    Box14(Modifier.highlight(focused, MaterialTheme.colorScheme.primary)) {
        if (goal == null) {
            Text("No goal yet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text("Set one in Settings, for example 25 km a week or a half marathon time. The coach plans around it.", style = MaterialTheme.typography.bodyMedium, color = Muted)
            Spacer(Modifier.height(10.dp))
            FilledTonalButton(onClick = onGoal) { Text("Set a goal") }
            return@Box14
        }
        Text(goal.goal.title(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (goal.subtitle.isNotBlank()) Text(goal.subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        Spacer(Modifier.height(8.dp))
        KmBars(GoalMath.weeklyKm(days, today).map { it.second }, goal.weeklyKm)
        goal.progress.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Text(p.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)); Text(p.value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
            p.share?.let {
                LinearProgressIndicator(progress = { it.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).clip(CircleShape),
                    color = keyColor(), trackColor = MaterialTheme.colorScheme.surfaceContainerHigh, drawStopIndicator = {})
            }
        }
        Caption(caption)
    }
}
