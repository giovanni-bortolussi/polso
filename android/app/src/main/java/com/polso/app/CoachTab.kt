package com.polso.app

import android.content.Context
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.ime
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/* ---------------- Coach: today's brief and today's chat, nothing older ---------------- */

/**
 * "New chat": today's chat is cleared and a new brief is written. Remembers when, for the small "Chat cleared" line.
 * The chat also starts empty every new day, and again when the morning brief arrives: the chat from before it moves to
 * yesterday, kept as history (see CoachStore.newBrief). What the coach remembers stays.
 */
object NewChat {
    private const val PREFS = "polso_new_chat"
    fun clearedAt(c: Context, today: LocalDate): LocalDateTime? =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("at", null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }?.takeIf { it.toLocalDate() == today }

    fun start(c: Context, days: List<Day>, today: LocalDate, claudeOn: Boolean) {
        CoachStore.update(c, today) { it.copy(chat = emptyList(), note = if (claudeOn) null else it.note) }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("at", LocalDateTime.now().toString()).apply()
        CoachJobs.version.value++
        if (claudeOn) CoachJobs.note(c, days, today)
    }
}

private val longDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

/** Last night against your normal, in words: "HRV up" (green), "Sleep normal" (grey), "Resting HR up" (red). */
internal fun bodyChips(days: List<Day>, today: LocalDate): List<Pair<String, Tone>> {
    val night = days.lastOrNull { it.date == today && (it.hrv != null || it.sleepMin != null) } ?: days.lastOrNull { it.hrv != null || it.sleepMin != null } ?: return emptyList()
    fun one(s: Series, name: String, upWord: String, downWord: String): Pair<String, Tone>? {
        val v = s.of(night) ?: return null
        return when (spot(s, v, s.normal(days, night.date))) {
            Spot.BETTER -> "$name ${if (s.lowerIsBetter) downWord else upWord}" to Tone.GOOD
            Spot.WORSE -> "$name ${if (s.lowerIsBetter) upWord else downWord}" to Tone.BAD
            Spot.LOOK -> "$name ${if (s.lowerIsBetter) downWord else upWord}" to Tone.FLAT
            Spot.NORMAL -> "$name normal" to Tone.FLAT
            Spot.UNKNOWN -> null
        }
    }
    return listOfNotNull(one(Series.HRV, "HRV", "up", "down"), one(Series.RESTING_HR, "Resting HR", "up", "down"), one(Series.SLEEP, "Sleep", "long", "short"))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoachTab(
    days: List<Day>, today: LocalDate, claudeOn: Boolean, askFocus: Boolean, autoNote: Boolean, draft: MutableState<String?>,
    onSettings: () -> Unit, onClaude: () -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val version by CoachJobs.version.collectAsState()
    val noteBusy by CoachJobs.noteBusy.collectAsState()
    val noteError by CoachJobs.noteError.collectAsState()
    val sending by CoachJobs.sending.collectAsState()
    val sendError by CoachJobs.sendError.collectAsState()
    val day = remember(version, today) { CoachStore.day(context, today) }
    val cleared = remember(version, today) { NewChat.clearedAt(context, today) }
    val chips = remember(days, today) { bodyChips(days, today) }
    val noSources = remember(version, days) { days.isEmpty() && !Whoop.signedIn(context) && !Garmin.hasKey(context) }
    val field = androidx.compose.foundation.text.input.rememberTextFieldState()
    val focus = remember { FocusRequester() }
    // Messages up to about a screen ahead are made ready before they scroll into view, so a tall chart doesn't cost a frame as it appears.
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    val list = rememberLazyListState(cacheWindow = androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(ahead = 900.dp, behind = 0.dp))
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    /** Put the keyboard away before doing something else (sending, opening Settings, a new chat). */
    fun closeKeyboard() { keyboard?.hide(); focusManager.clearFocus() }

    LaunchedEffect(version) { WidgetData.refresh(context, days, today) }
    LaunchedEffect(askFocus) { if (askFocus && claudeOn) runCatching { focus.requestFocus() } }
    LaunchedEffect(autoNote) { if (autoNote && claudeOn && day.note == null) CoachJobs.note(context, days, today) }
    // A question from another tab ("Ask coach about this run"): put it in the Ask field, ready to send or change.
    LaunchedEffect(draft.value) {
        draft.value?.let { field.setTextAndPlaceCursorAtEnd(it); draft.value = null; if (claudeOn) runCatching { focus.requestFocus() } }
    }
    val firstSize = remember { day.chat.size }
    /**
     * Keep the latest message in view while you're at the bottom: after you send, while the keyboard goes down and the bottom
     * bar comes back (the list gets taller in steps), when the typing dots appear and when the answer arrives. Scrolling up
     * yourself stops it; coming back to the bottom starts it again.
     */
    val follow = remember { mutableStateOf(false) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) follow.value = false }
    LaunchedEffect(list) {
        snapshotFlow { !list.canScrollForward && !list.isScrollInProgress }.collect { if (it) follow.value = true }
    }
    LaunchedEffect(list) {
        snapshotFlow {
            val l = list.layoutInfo
            listOf(l.viewportSize, l.totalItemsCount, l.visibleItemsInfo.lastOrNull()?.size, list.isScrollInProgress)
        }.collect { if (follow.value && !list.isScrollInProgress && list.canScrollForward) list.toBottom(animated = false) }
    }
    LaunchedEffect(day.chat.size, sending) {
        if (day.chat.size > firstSize || sending) { follow.value = true; list.toBottom(animated = true) }
    }
    // Opened from "Your coach answered": show the top of that answer.
    val showAnswer by CoachJobs.showAnswer.collectAsState()
    LaunchedEffect(showAnswer, day.chat.size) {
        val at = showAnswer ?: return@LaunchedEffect
        val i = day.chat.indexOfFirst { it.at == at }.takeIf { it >= 0 } ?: return@LaunchedEffect
        // The items above the chat: the sources card, the "chat cleared" line and the brief.
        val above = (if (noSources) 1 else 0) + (if (cleared != null) 1 else 0) + 1
        follow.value = false
        list.scrollToItem(above + i)
        CoachJobs.showAnswer.value = null
    }
    // As the keyboard comes up, keep the latest message in view, the way chat apps do.
    val imeBottom = androidx.compose.foundation.layout.WindowInsets.Companion.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)
    val lastIme = remember { intArrayOf(0) }
    LaunchedEffect(imeBottom) {
        val rising = imeBottom > lastIme[0]
        lastIme[0] = imeBottom
        if (rising) { follow.value = true; list.toBottom(animated = false) }
    }
    fun send() { if (CoachJobs.send(context, days, today, field.text.toString())) { follow.value = true; field.clearText(); closeKeyboard() } }

    Column(Modifier.fillMaxSize().imePadding()) {
        TabHeader("Coach", today.format(longDay)) {
            RoundIconButton(NewChatIcon, "New chat: clear today's chat and write a new brief", { closeKeyboard(); NewChat.start(context, days, today, claudeOn) },
                enabled = !sending && !noteBusy, tooltip = "New chat")
            AvatarButton { closeKeyboard(); onSettings() }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (noSources) item(key = "sources") {
                InfoCard("Connect your watches", "Polso reads your nights from WHOOP and your runs from Garmin. Connect them in Settings and the coach can see everything since January 2025.", "Open Settings", onSettings)
            }
            if (cleared != null) item(key = "cleared") {
                val n = day.note
                val text = when {
                    n != null && n.at.isAfter(cleared.minusSeconds(1)) -> "Chat cleared · new brief written at ${n.at.format(hhmm)}"
                    noteBusy -> "Chat cleared · writing a new brief…"
                    else -> "Chat cleared at ${cleared.format(hhmm)}"
                }
                Text(text, fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 6.dp))
            }
            item(key = "brief") {
                when {
                    !claudeOn -> InfoCard("Turn on your coach", "Add your own Claude key in Coach AI settings. The coach writes a brief each morning, answers your questions and draws charts.", "Open Coach AI", onClaude)
                    day.note == null -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(CardColor).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (ClaudeSettings.noCredit(context)) NoCreditBanner()
                        Row(verticalAlignment = Alignment.CenterVertically) { ClaudePill(); Text("  Morning brief", fontSize = 12.sp, color = Muted) }
                        Text(if (noteBusy) "Reading your nights and runs…" else "No brief yet today", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        if (chips.isNotEmpty()) BodyChips(chips)
                        if (noteBusy) androidx.compose.material3.LoadingIndicator(Modifier.size(32.dp))
                        else PolsoButton("Write today's brief", { CoachJobs.note(context, days, today) })
                        noteError?.let { Text(it, color = WarnText, style = MaterialTheme.typography.bodySmall) }
                    }
                    else -> BriefCard(day.note, chips, noteBusy, noteError)
                }
            }
            day.chat.forEachIndexed { i, m ->
                item(key = "m$i-${m.at}") { ChatBubble(m, day.note?.state, onFact = { ok -> CoachJobs.fact(context, today, i, ok) }) }
            }
            if (sending) item(key = "typing") { Box(Modifier.fillMaxWidth()) { Typing() } }
            sendError?.let { item(key = "err") { Text(it, color = WarnText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth()) } }
            if (day.chat.lastOrNull()?.fromMe == true && !sending && claudeOn) item(key = "retry") {
                Box(Modifier.fillMaxWidth()) { PolsoOutlinedButton("No answer yet. Ask again", { CoachJobs.retry(context, days, today) }, cs.outlineVariant) }
            }
        }
        // Back to the latest message: shown only when the chat is scrolled up away from it.
        androidx.compose.animation.AnimatedVisibility(list.canScrollForward, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            // Scale only: a fade draws the button in a square layer, which squares off its round shadow while it comes and goes.
            enter = androidx.compose.animation.scaleIn(), exit = androidx.compose.animation.scaleOut()) {
            androidx.compose.material3.SmallFloatingActionButton(onClick = { scope.launch { list.toBottom(animated = true) } },
                containerColor = cs.secondaryContainer, contentColor = cs.onSecondaryContainer) {
                Icon(ArrowDownIcon, contentDescription = "Jump to the latest message", modifier = Modifier.size(20.dp))
            }
        }
        }
        if (claudeOn) AskBar(field, !sending, focus, ::send)
    }
}

/**
 * Scroll to the very end of the chat, even when the last message is taller than the screen.
 * Animated, it is one continuous glide, like a spring pulled to the bottom edge of the last message. A list doesn't know how tall
 * the messages it hasn't drawn are, so the distance left is guessed from the messages on screen and corrected every frame
 * as they are drawn; the spring follows the corrected target without stopping. (Chained animations stopped and restarted.)
 */
private suspend fun androidx.compose.foundation.lazy.LazyListState.toBottom(animated: Boolean) {
    val last = (layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
    if (!animated) { scrollToItem(last); scroll { scrollBy(100_000f) }; return }
    // Very far up a long chat: start a few messages above the end, so the glide stays short.
    val lastSeen = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
    if (last - lastSeen > 15) scrollToItem(last - 4)
    scroll {
        val omega = 13f            // how quickly the spring pulls
        var v = 0f                 // px per second
        var t = androidx.compose.runtime.withFrameNanos { it }
        val started = t
        while (true) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            val dt = ((now - t) / 1e9f).coerceIn(0.001f, 0.05f); t = now
            val l = layoutInfo
            val seen = l.visibleItemsInfo
            val end = seen.lastOrNull { it.index == last }
            val left = if (end != null) (end.offset + end.size + l.afterContentPadding - l.viewportEndOffset).toFloat()
            else {
                val avg = if (seen.isEmpty()) l.viewportSize.height.toFloat() else seen.sumOf { it.size }.toFloat() / seen.size
                val tail = seen.lastOrNull()?.let { (it.offset + it.size - l.viewportEndOffset).toFloat() } ?: 0f
                tail + avg * (last - (seen.lastOrNull()?.index ?: 0))
            }
            // The last pixel or two would only creep: finish them in this frame.
            if (left <= 2f || now - started > 2_000_000_000L) break
            // A critically damped spring towards the end: speeds up gently, never overshoots, keeps its speed when the target moves.
            v += (omega * omega * left - 2 * omega * v) * dt
            // The spring's last stretch slows forever; in the last 60 px take at least a quarter of what's left each frame, so it lands crisply.
            val floor = if (left < 60f) maxOf(left * 0.25f, 1f) else 0.5f
            val step = (v * dt).coerceIn(floor, minOf(left, l.viewportSize.height * 0.9f).coerceAtLeast(floor))
            if (scrollBy(step) < step - 0.5f) break
        }
        scrollBy(100_000f)
    }
}

@Composable
private fun InfoCard(title: String, text: String, button: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(CardColor).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(text, fontSize = 14.sp, lineHeight = 20.sp, color = Muted)
        Spacer(Modifier.size(2.dp))
        PolsoButton(button, onClick)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BodyChips(chips: List<Pair<String, Tone>>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEach { (t, tone) ->
            Text(t, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = chipInk(tone),
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(chipBg(tone)).padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
}

/** The morning brief: Claude's pill and the time, the headline, a line or two, and last night in three small chips. */
@Composable
private fun BriefCard(n: CoachNote, chips: List<Pair<String, Tone>>, busy: Boolean, error: String?) {
    val context = LocalContext.current
    // In the colours of how rested you look today, as before: mint to sky when fresh, peach to rose when tired, sky to lilac otherwise.
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(stateBrush(n.state)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ClaudeSettings.noCredit(context) && n.model != OLD_NANO) NoCreditBanner()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClaudePill()
            Text("Morning brief · ${n.at.format(hhmm)}", fontSize = 12.sp, color = Muted, modifier = Modifier.weight(1f))
            if (busy) androidx.compose.material3.LoadingIndicator(Modifier.size(24.dp))
        }
        Text(n.title, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        val body = n.today.ifBlank { n.week }
        if (body.isNotBlank()) Text(body, fontSize = 14.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
        if (chips.isNotEmpty()) BodyChips(chips)
        error?.let { Text(it, color = WarnText, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Your words in a dark bubble on the right; the coach's on the left in the colours of today's brief, with its charts and "Remember this?". */
@Composable
private fun ChatBubble(m: ChatMsg, state: String?, onFact: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val width = LocalConfiguration.current.screenWidthDp.dp - 32.dp
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.fromMe) Alignment.End else Alignment.Start) {
        if (m.fromMe) {
            Text(m.text, fontSize = 14.sp, lineHeight = 20.sp, color = cs.onPrimary,
                modifier = Modifier.widthIn(max = width * 0.78f).clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)).background(cs.primary).padding(horizontal = 16.dp, vertical = 12.dp))
            return@Column
        }
        Column(Modifier.widthIn(max = if (m.charts.isNotEmpty() || m.proposal != null) width else width * 0.88f).clip(RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp)).background(stateBrush(state))
            .padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(m.text, fontSize = 14.sp, lineHeight = 21.sp, color = cs.onSurface)
            m.charts.forEach { chart -> Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(cs.surfaceContainer).padding(12.dp)) { ChartView(chart) } }
            if (m.looked.isNotEmpty()) Text("Looked at: " + m.looked.joinToString(" · "), fontSize = 12.sp, lineHeight = 16.sp, color = Muted)
            m.suggest?.let { fact -> RememberCard(fact, onFact) }
            m.noted?.let {
                Row(Modifier.clip(RoundedCornerShape(14.dp)).background(cs.tertiaryContainer).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(CheckIcon, contentDescription = null, tint = cs.onTertiaryContainer, modifier = Modifier.size(14.dp))
                    Text("Saved to memory", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onTertiaryContainer)
                }
            }
            m.proposal?.let { ProposalCard(it) }
        }
        ModelBy(m.model, at = m.at)
    }
}

/** The coach would like to remember something: nothing is saved until you tap Remember. */
@Composable
private fun RememberCard(fact: String, onFact: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val you = youColor()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainer).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(BookmarkIcon, contentDescription = null, tint = you, modifier = Modifier.size(14.dp))
            Text("Remember this?", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = you)
        }
        Text("“$fact.”".replace("..", "."), fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurface)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            androidx.compose.material3.OutlinedButton(onClick = { onFact(false) }, modifier = Modifier.heightIn(min = 40.dp), shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                border = BorderStroke(1.dp, cs.outline), colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface)) {
                Text("Not now", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            androidx.compose.material3.Button(onClick = { onFact(true) }, modifier = Modifier.heightIn(min = 40.dp), shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = you, contentColor = if (isDark()) Color(0xFF1A1452) else Color.White)) {
                Text("Remember", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Three dots that rise and fall while the coach writes. */
@Composable
private fun Typing() {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "typing")
    val phase by t.animateFloat(0f, 3f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "phase")
    val dot = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.clip(RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp)).background(CardColor).padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val d = ((phase - i + 3) % 3).let { if (it < 1f) it else 0f }
            val lift = kotlin.math.sin(d * Math.PI).toFloat()
            Box(Modifier.size(8.dp).graphicsLayer(translationY = -lift * 13f).background(dot.copy(alpha = 0.45f + 0.55f * lift), CircleShape))
        }
    }
}

/** The Ask field at the bottom: a white pill with the orange send button inside. */
@Composable
private fun AskBar(field: androidx.compose.foundation.text.input.TextFieldState, enabled: Boolean, focus: FocusRequester, onSend: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val canSend = field.text.isNotBlank() && enabled
    androidx.compose.material3.Surface(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp, top = 4.dp), shape = RoundedCornerShape(28.dp),
        color = if (isDark()) cs.surfaceContainerHighest else cs.surfaceContainerLowest, shadowElevation = 3.dp) {
        Row(Modifier.heightIn(min = 56.dp).padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (field.text.isEmpty()) Text("Ask your coach", fontSize = 15.sp, color = Muted)
                androidx.compose.foundation.text.BasicTextField(
                    state = field, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                    onKeyboardAction = { if (canSend) onSend() },
                    lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = 15.sp, lineHeight = 21.sp, color = cs.onSurface),
                    cursorBrush = SolidColor(cs.onSurface), modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.FilledIconButton(
                onClick = onSend, enabled = canSend, modifier = Modifier.size(44.dp), shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
                colors = androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(containerColor = ClaudeOrange, contentColor = Color.White,
                    disabledContainerColor = ClaudeOrange.copy(alpha = 0.35f), disabledContentColor = Color.White),
            ) { Icon(SendUpIcon, contentDescription = "Send", modifier = Modifier.size(20.dp)) }
        }
    }
}
