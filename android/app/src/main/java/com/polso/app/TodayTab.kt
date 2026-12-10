package com.polso.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/* ---------------- Today: the morning brief on its own, read only ---------------- */

internal val SunIcon = lineIcon("Sun", "M12 8a4 4 0 1 1 0 8a4 4 0 1 1 0-8z",
    "M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.5 1.5M17.5 17.5L19 19M5 19l1.5-1.5M17.5 6.5L19 5")
internal val RefreshIcon = lineIcon("Refresh", "M20 12a8 8 0 1 1-2.3-5.6", "M20 4v5h-5", width = 2f)

private val todayLong = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

/**
 * Today's brief, apart from the chat: chatting never changes it, and "New chat" in Coach doesn't either.
 * Only Regenerate writes it again (the chat stays as it is). "Ask about it" opens Coach, which has read it.
 */
@Composable
fun TodayTab(
    days: List<Day>, today: LocalDate, claudeOn: Boolean, autoNote: Boolean,
    onSettings: () -> Unit, onClaude: () -> Unit, onAsk: () -> Unit, onAgenda: () -> Unit,
    agendaFirst: Boolean = true,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val version by CoachJobs.version.collectAsState()
    val noteBusy by CoachJobs.noteBusy.collectAsState()
    val noteError by CoachJobs.noteError.collectAsState()
    val day = remember(version, today) { CoachStore.day(context, today) }
    val chips = remember(days, today) { bodyChips(days, today) }
    val plans = remember(version, today) { PlanStore.on(context, today).filter { it.status != PlanStatus.SKIPPED } }
    val noSources = remember(version, days) { days.isEmpty() && !Whoop.signedIn(context) && !Garmin.hasKey(context) }
    // Read again each time Today is back on top (after Settings › Agenda). Null while the agenda is off.
    val onTop = LocalPageOnTop.current
    val agenda = remember(onTop, today) { com.polso.ritmo.AgendaSource.today(context) }
    val card = CardColor
    val agendaItem: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
        if (agenda != null) item(key = "agenda") {
            com.polso.ritmo.AgendaCard(agenda, card, onOpen = {
                runCatching { context.startActivity(com.polso.ritmo.calendarIntent(agenda.now)) }
            })
        }
    }

    LaunchedEffect(autoNote) { if (autoNote && claudeOn && day.note == null) CoachJobs.note(context, days, today) }
    // Off the main thread: it costs 10-15 ms, which would delay the first frame when you open the tab.
    LaunchedEffect(version) { runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { WidgetData.refresh(context, days, today) } } }

    Column(Modifier.fillMaxSize()) {
        TabHeader("Today", today.format(todayLong)) { AvatarButton(onSettings) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (agendaFirst) agendaItem()
            if (noSources) item(key = "sources") {
                InfoCard("Connect your watches", "Polso reads your nights from WHOOP and your runs from Garmin. Connect them in Settings and the coach can see your history.", "Open Settings", onSettings)
            }
            item(key = "brief") {
                val n = day.note
                when {
                    !claudeOn -> InfoCard("Turn on your coach", "Add your own Claude key in Coach AI settings. The coach writes a brief each morning, answers your questions and draws charts.", "Open Coach AI", onClaude)
                    n == null -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(CardColor).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (ClaudeSettings.noCredit(context)) NoCreditBanner()
                        ClaudePill()
                        Text(if (noteBusy) "Reading your nights and runs…" else "No brief yet today", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        if (chips.isNotEmpty()) BodyChips(chips)
                        if (noteBusy) androidx.compose.material3.LoadingIndicator(Modifier.size(32.dp))
                        else PolsoButton("Write today's brief", { CoachJobs.note(context, days, today) })
                        noteError?.let { Text(it, color = WarnText, style = MaterialTheme.typography.bodySmall) }
                    }
                    else -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(stateBrush(n.state)).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (ClaudeSettings.noCredit(context) && n.model != OLD_NANO) NoCreditBanner()
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ClaudePill()
                            Text(n.at.format(DateTimeFormatter.ofPattern("HH:mm")), fontSize = 12.sp, color = Muted, modifier = Modifier.weight(1f))
                        }
                        Text(n.title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
                        val body = n.today.ifBlank { n.week }
                        if (body.isNotBlank()) Text(body, fontSize = 15.sp, lineHeight = 23.sp, color = cs.onSurface.copy(alpha = 0.8f))
                        if (n.week.isNotBlank() && n.week != body) Text(n.week, fontSize = 14.sp, lineHeight = 21.sp, color = cs.onSurface.copy(alpha = 0.7f))
                        if (chips.isNotEmpty()) BodyChips(chips)
                        if (plans.isNotEmpty()) {
                            Text("TODAY'S PLAN", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Muted, modifier = Modifier.padding(top = 4.dp))
                            plans.forEach { p ->
                                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                                    .border(BorderStroke(1.5.dp, ClaudeOrange), RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(p.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    val sub = listOfNotNull(p.time?.let { PlanStore.hhmm(it) }, p.detail.ifBlank { null }).joinToString(" · ")
                                    if (sub.isNotBlank()) Text(sub, fontSize = 12.sp, color = Muted, maxLines = 2)
                                }
                            }
                        }
                        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.OutlinedButton(onClick = { CoachJobs.note(context, days, today) }, enabled = !noteBusy,
                                modifier = Modifier.heightIn(min = 44.dp), shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                                border = BorderStroke(1.dp, cs.outline), colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface)) {
                                if (noteBusy) androidx.compose.material3.LoadingIndicator(Modifier.size(18.dp))
                                else Icon(RefreshIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(if (noteBusy) "  Writing…" else "  Regenerate", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                            androidx.compose.material3.Button(onClick = onAsk, modifier = Modifier.heightIn(min = 44.dp), shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary)) {
                                Icon(ChatIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("  Ask about it", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        noteError?.let { Text(it, color = WarnText, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            if (claudeOn && day.note != null) item(key = "footnote") {
                Text("Written from your WHOOP and Garmin data. Chatting with the coach never changes it. Only Regenerate does.",
                    fontSize = 12.sp, lineHeight = 18.sp, color = Muted, modifier = Modifier.padding(horizontal = 8.dp))
            }
            if (!agendaFirst) agendaItem()
            // While the agenda is off, a small invitation at the end (it never asks for anything by itself).
            if (agenda == null) item(key = "agenda-hint") {
                InfoCard(stringResource(R.string.agenda_card_hint), stringResource(R.string.agenda_card_hint_text), stringResource(R.string.agenda_card_hint_button), onAgenda)
            }
        }
    }
}
