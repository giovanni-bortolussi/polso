package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.stringResource

import com.polso.ui.*

import androidx.core.content.edit
import android.content.Context
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
 * "New chat": the only thing that empties the Coach chat. The chat never resets by itself: not on a new day, not when the
 * morning brief arrives, not on Regenerate. New chat deletes nothing either: it only remembers when you tapped it, and the
 * chat shows what was said after that (see CoachStore.thread). Older messages stay saved, and the coach still reads them
 * as history. The brief stays as it is. What the coach remembers stays.
 */
object NewChat {
    private const val PREFS = "polso_new_chat"
    /** When you last tapped New chat, or null if never. */
    fun since(c: Context): LocalDateTime? =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("at", null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
    /** The same, only if it was today: for the small "Chat cleared" line. */
    fun clearedAt(c: Context, today: LocalDate): LocalDateTime? = since(c)?.takeIf { it.toLocalDate() == today }

    fun start(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("at", LocalDateTime.now().toString()) }
        CoachJobs.version.value++
    }
}

/** A row of the chat: a day's heading ("Yesterday", "Thursday 3 December") or one message, with where it is saved. */
private sealed class ChatRow {
    data class DayLine(val date: LocalDate) : ChatRow()
    data class Message(val date: LocalDate, val index: Int, val msg: ChatMsg) : ChatRow()
}

@androidx.compose.runtime.Composable
private fun dayLine(d: LocalDate, today: LocalDate) = when (d) {
    today -> stringResource(R.string.day_today)
    today.minusDays(1) -> stringResource(R.string.day_yesterday)
    else -> d.format(longDay)
}

private val longDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())
private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

/** Last night against your normal, in words: "HRV up" (green), "Sleep normal" (grey), "Resting HR up" (red). */
fun bodyChips(c: Context, days: List<Day>, today: LocalDate): List<Pair<String, Tone>> {
    val night = days.lastOrNull { it.date == today && (it.hrv != null || it.sleepMin != null) } ?: days.lastOrNull { it.hrv != null || it.sleepMin != null } ?: return emptyList()
    fun one(s: Series, up: Int, down: Int, normal: Int): Pair<String, Tone>? {
        val v = s.of(night) ?: return null
        return when (spot(s, v, s.normal(days, night.date))) {
            Spot.BETTER -> c.getString(if (s.lowerIsBetter) down else up) to Tone.GOOD
            Spot.WORSE -> c.getString(if (s.lowerIsBetter) up else down) to Tone.BAD
            Spot.LOOK -> c.getString(if (s.lowerIsBetter) down else up) to Tone.FLAT
            Spot.NORMAL -> c.getString(normal) to Tone.FLAT
            Spot.UNKNOWN -> null
        }
    }
    return listOfNotNull(
        one(Series.HRV, R.string.chip_hrv_up, R.string.chip_hrv_down, R.string.chip_hrv_normal),
        one(Series.RESTING_HR, R.string.chip_rhr_up, R.string.chip_rhr_down, R.string.chip_rhr_normal),
        one(Series.SLEEP, R.string.chip_sleep_long, R.string.chip_sleep_short, R.string.chip_sleep_normal),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoachTab(
    days: List<Day>, today: LocalDate, claudeOn: Boolean, askFocus: Boolean, draft: MutableState<String?>,
    onSettings: () -> Unit, onClaude: () -> Unit, onToday: () -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val version by CoachJobs.version.collectAsState()
    val noteBusy by CoachJobs.noteBusy.collectAsState()
    val sending by CoachJobs.sending.collectAsState()
    val sendError by CoachJobs.sendError.collectAsState()
    val day = remember(version, today) { CoachStore.day(context, today) }
    val thread = remember(version, today) { CoachStore.thread(context, today) }
    val rows = remember(thread, today) {
        buildList<ChatRow> {
            val manyDays = thread.map { it.date }.distinct().size > 1 || thread.firstOrNull()?.date?.let { it != today } == true
            var last: LocalDate? = null
            thread.forEach { t ->
                if (manyDays && t.date != last) add(ChatRow.DayLine(t.date))
                last = t.date
                add(ChatRow.Message(t.date, t.index, t.msg))
            }
        }
    }
    val cleared = remember(version, today) { NewChat.clearedAt(context, today) }
    /** How rested each day of the chat looked, for the colour of the coach's bubbles: read once, not for every bubble. */
    val dayState = remember(version, thread) { thread.map { it.date }.distinct().associateWith { CoachStore.day(context, it).note?.state } }
    val noSources = remember(version, days) { days.isEmpty() && !Whoop.signedIn(context) && !Garmin.hasKey(context) }
    val field = androidx.compose.foundation.text.input.rememberTextFieldState()
    val focus = remember { FocusRequester() }
    // Messages up to about a screen ahead are made ready before they scroll into view, so a tall chart doesn't cost a frame as it appears.
    // It opens already at the last message: the first frame draws only the end of the chat, never its top first (that jump,
    // and drawing the whole top on the way, was a visible lag when opening Coach). The rows above it: sources, cleared, brief line.
    val showAnswerAtStart = CoachJobs.showAnswer.collectAsState().value != null
    val lastRow = remember { (if (noSources) 1 else 0) + (if (cleared != null) 1 else 0) + 1 + rows.size - 1 }
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    val list = rememberLazyListState(cacheWindow = androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(ahead = 900.dp, behind = 0.dp),
        initialFirstVisibleItemIndex = if (showAnswerAtStart) 0 else lastRow.coerceAtLeast(0), initialFirstVisibleItemScrollOffset = 100_000)
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    /** Put the keyboard away before doing something else (sending, opening Settings, a new chat). */
    fun closeKeyboard() { keyboard?.hide(); focusManager.clearFocus() }

    // Off the main thread: it costs 10-15 ms, which would delay the first frame when you open the tab.
    LaunchedEffect(version) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { WidgetData.refresh(context, days, today) } }
    LaunchedEffect(askFocus) { if (askFocus && claudeOn) runCatching { focus.requestFocus() } }
    // A question from another tab ("Ask coach about this run"): put it in the Ask field, ready to send or change.
    LaunchedEffect(draft.value) {
        draft.value?.let { field.setTextAndPlaceCursorAtEnd(it); draft.value = null; if (claudeOn) runCatching { focus.requestFocus() } }
    }
    val firstSize = remember { thread.size }
    /**
     * Keep the latest message in view while you're at the bottom: after you send, while the keyboard goes down and the bottom
     * bar comes back (the list gets taller in steps), when the typing dots appear and when the answer arrives. Scrolling up
     * yourself stops it; coming back to the bottom starts it again.
     */
    val follow = remember { mutableStateOf(false) }
    // Opening Coach always shows the end of the conversation (the last message sent or received), not its top.
    // Not when opened from "Your coach answered": that scrolls to the top of that answer instead (below).
    LaunchedEffect(Unit) {
        if (CoachJobs.showAnswer.value != null) return@LaunchedEffect
        follow.value = true
        if (list.canScrollForward) list.toBottom(animated = false)
    }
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
    LaunchedEffect(thread.size, sending) {
        if (thread.size > firstSize || sending) { follow.value = true; list.toBottom(animated = true) }
    }
    // Opened from "Your coach answered": show the top of that answer.
    val showAnswer by CoachJobs.showAnswer.collectAsState()
    LaunchedEffect(showAnswer, thread.size) {
        val at = showAnswer ?: return@LaunchedEffect
        val i = rows.indexOfFirst { it is ChatRow.Message && it.msg.at == at }.takeIf { it >= 0 } ?: return@LaunchedEffect
        // The items above the chat: the sources card, the "chat cleared" line and the line about today's brief.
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
        TabHeader(stringResource(R.string.tab_coach), today.format(longDay)) {
            RoundIconButton(NewChatIcon, stringResource(R.string.coach_new_chat_cd), { closeKeyboard(); NewChat.start(context) },
                enabled = !sending, tooltip = stringResource(R.string.coach_new_chat))
            AvatarButton { closeKeyboard(); onSettings() }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (noSources) item(key = "sources") {
                InfoCard(stringResource(R.string.today_connect), stringResource(R.string.coach_connect_text), stringResource(R.string.today_open_settings), onSettings)
            }
            if (cleared != null) item(key = "cleared") {
                Text(stringResource(R.string.coach_cleared, cleared.format(hhmm)), fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 6.dp))
            }
            item(key = "brief") {
                // The brief itself lives in the Today tab. Here, one line says the coach has read it, and opens it.
                if (!claudeOn) InfoCard(stringResource(R.string.today_turn_on), stringResource(R.string.today_turn_on_text), stringResource(R.string.today_open_coach_ai), onClaude)
                else {
                    val n = day.note
                    val text = when {
                        n != null -> stringResource(R.string.coach_brief_read)
                        noteBusy -> stringResource(R.string.coach_brief_writing)
                        else -> stringResource(R.string.coach_brief_none)
                    }
                    Row(Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(18.dp)).background(ClaudeOrange.copy(alpha = if (isDark()) 0.22f else 0.12f))
                        .clickable(onClickLabel = stringResource(R.string.coach_open_today)) { closeKeyboard(); onToday() }.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(ClaudeOrange))
                        Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            rows.forEach { r ->
                when (r) {
                    is ChatRow.DayLine -> item(key = "d${r.date}") {
                        Text(dayLine(r.date, today), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                    is ChatRow.Message -> item(key = "m${r.date}-${r.index}-${r.msg.at}") {
                        ChatBubble(r.msg, dayState[r.date] ?: day.note?.state, onFact = { ok -> CoachJobs.fact(context, r.date, r.index, ok) })
                    }
                }
            }
            if (sending) item(key = "typing") { Box(Modifier.fillMaxWidth()) { Typing() } }
            sendError?.let { item(key = "err") { Text(it, color = WarnText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth()) } }
            if (thread.lastOrNull()?.let { it.date == today && it.msg.fromMe } == true && !sending && claudeOn) item(key = "retry") {
                Box(Modifier.fillMaxWidth()) { PolsoOutlinedButton(stringResource(R.string.coach_ask_again), { CoachJobs.retry(context, days, today) }, cs.outlineVariant) }
            }
        }
        // Back to the latest message: shown only when the chat is scrolled up away from it.
        androidx.compose.animation.AnimatedVisibility(list.canScrollForward, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            // Scale only: a fade draws the button in a square layer, which squares off its round shadow while it comes and goes.
            enter = androidx.compose.animation.scaleIn(), exit = androidx.compose.animation.scaleOut()) {
            androidx.compose.material3.SmallFloatingActionButton(onClick = { scope.launch { list.toBottom(animated = true) } },
                containerColor = cs.secondaryContainer, contentColor = cs.onSecondaryContainer) {
                Icon(ArrowDownIcon, contentDescription = stringResource(R.string.coach_jump_latest), modifier = Modifier.size(20.dp))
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
fun InfoCard(title: String, text: String, button: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(CardColor).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(text, fontSize = 14.sp, lineHeight = 20.sp, color = Muted)
        Spacer(Modifier.size(2.dp))
        PolsoButton(button, onClick)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BodyChips(chips: List<Pair<String, Tone>>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEach { (t, tone) ->
            Text(t, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = chipInk(tone),
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(chipBg(tone)).padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
}

/** Your words in a dark bubble on the right; the coach's on the left in the colours of today's brief, with its charts and "Remember this?". */
@Composable
private fun ChatBubble(m: ChatMsg, state: String?, onFact: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val width = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() } - 32.dp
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
            if (m.looked.isNotEmpty()) Text(stringResource(R.string.coach_looked_at, m.looked.joinToString(" · ")), fontSize = 12.sp, lineHeight = 16.sp, color = Muted)
            m.suggest?.let { fact -> RememberCard(fact, onFact) }
            m.noted?.let {
                Row(Modifier.clip(RoundedCornerShape(14.dp)).background(cs.tertiaryContainer).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(CheckIcon, contentDescription = null, tint = cs.onTertiaryContainer, modifier = Modifier.size(14.dp))
                    Text(stringResource(R.string.coach_saved_memory), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onTertiaryContainer)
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
            Text(stringResource(R.string.coach_remember_q), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = you)
        }
        Text("“$fact.”".replace("..", "."), fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurface)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            androidx.compose.material3.OutlinedButton(onClick = { onFact(false) }, modifier = Modifier.heightIn(min = 40.dp), shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                border = BorderStroke(1.dp, cs.outline), colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface)) {
                Text(stringResource(R.string.morning_not_now), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            androidx.compose.material3.Button(onClick = { onFact(true) }, modifier = Modifier.heightIn(min = 40.dp), shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = you, contentColor = if (isDark()) Color(0xFF1A1452) else Color.White)) {
                Text(stringResource(R.string.coach_remember), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
                if (field.text.isEmpty()) Text(stringResource(R.string.coach_ask_hint), fontSize = 15.sp, color = Muted)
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
            ) { Icon(SendUpIcon, contentDescription = stringResource(R.string.coach_send), modifier = Modifier.size(20.dp)) }
        }
    }
}
