package com.polso.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/* ---------------- what the coach writes ---------------- */

/** A "why" chip under the note: a few words, and the chart it opens (a [Series] name or "KM"). */
data class Why(val label: String, val key: String?)

/** Today's note from the coach. */
data class CoachNote(
    val title: String,
    /** One short line for the home screen widget, e.g. "Well rested, go for an easy run". */
    val short: String,
    val today: String,
    val week: String,
    /** The reasons in words only, no numbers (for the widget). */
    val because: String,
    /** How the body looks today, for the note's colour: "fresh", "steady" or "tired". */
    val state: String = "steady",
    val why: List<Why>,
    /** One line per chart on the Trends tab, by chart key. */
    val captions: Map<String, String>,
    val at: LocalDateTime,
    val model: String,
)

/** One chat message. [chart] is a chart key the coach asked Polso to draw under its answer. */
data class ChatMsg(val fromMe: Boolean, val text: String, val chart: String? = null, val noted: String? = null, /** Which AI wrote it, e.g. "Opus 5.5" or "Gemini Nano". */ val model: String? = null,
    /** A plan change the coach proposed with this message, shown as a card with "Keep mine" / "Use new plan". */ val proposal: String? = null,
    /** When it was sent (yours) or arrived (the coach's). Null on messages saved before times were kept. */ val at: LocalDateTime? = LocalDateTime.now())

/** Everything the coach and you said on one day. */
data class CoachDay(val date: LocalDate, val note: CoachNote?, val chat: List<ChatMsg>)

/* ---------------- kept on this phone, encrypted ---------------- */

object CoachStore {
    private const val DAYS = "coach_days"
    private const val KEEP = 120

    fun days(c: Context): List<CoachDay> = runCatching {
        val a = JSONArray(Vault.get(c, DAYS) ?: return emptyList())
        (0 until a.length()).map { dayFrom(a.getJSONObject(it)) }.sortedBy { it.date }
    }.getOrDefault(emptyList())

    fun day(c: Context, date: LocalDate): CoachDay = days(c).firstOrNull { it.date == date } ?: CoachDay(date, null, emptyList())

    fun put(c: Context, d: CoachDay) {
        val all = (days(c).filter { it.date != d.date } + d).sortedBy { it.date }.takeLast(KEEP)
        Vault.put(c, DAYS, JSONArray(all.map { dayJson(it) }).toString())
    }

    fun clearChats(c: Context) = Vault.put(c, DAYS, null)

    /** The newest note from any day (for the widget). */
    fun lastNote(c: Context): CoachNote? = days(c).lastOrNull { it.note != null }?.note

    /** "What the coach knows about you": the facts' words, as the coach reads them. Kept with their source in [Facts]. */
    fun notes(c: Context): List<String> = Facts.all(c).map { it.text }

    private fun noteJson(n: CoachNote) = JSONObject().put("title", n.title).put("short", n.short).put("today", n.today).put("week", n.week).put("because", n.because).put("state", n.state)
        .put("why", JSONArray(n.why.map { JSONObject().put("label", it.label).put("key", it.key ?: "") }))
        .put("captions", JSONObject(n.captions as Map<*, *>)).put("at", n.at.toString()).put("model", n.model)

    private fun noteFrom(o: JSONObject) = CoachNote(
        o.optString("title"), o.optString("short"), o.optString("today"), o.optString("week"), o.optString("because"), o.optString("state", "steady"),
        o.optJSONArray("why")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Why(it.optString("label"), it.optString("key").ifEmpty { null }) } } ?: emptyList(),
        o.optJSONObject("captions")?.let { c -> c.keys().asSequence().associateWith { c.getString(it) } } ?: emptyMap(),
        LocalDateTime.parse(o.getString("at")), o.optString("model"),
    )

    private fun dayJson(d: CoachDay) = JSONObject().put("date", d.date.toString()).apply { d.note?.let { put("note", noteJson(it)) } }
        .put("chat", JSONArray(d.chat.map { m ->
            JSONObject().put("me", m.fromMe).put("text", m.text).apply { m.chart?.let { put("chart", it) }; m.noted?.let { put("noted", it) }; m.model?.let { put("model", it) }; m.proposal?.let { put("proposal", it) }; m.at?.let { put("at", it.toString()) } }
        }))

    private fun dayFrom(o: JSONObject): CoachDay {
        val chat = o.optJSONArray("chat")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                ChatMsg(it.getBoolean("me"), it.getString("text"), it.optString("chart").ifEmpty { null }, it.optString("noted").ifEmpty { null }, it.optString("model").ifEmpty { null }, it.optString("proposal").ifEmpty { null },
                    it.optString("at").ifEmpty { null }?.let { t -> runCatching { LocalDateTime.parse(t) }.getOrNull() })
            }
        } ?: emptyList()
        return CoachDay(LocalDate.parse(o.getString("date")), o.optJSONObject("note")?.let { noteFrom(it) }, chat)
    }
}

/* ---------------- talking to Claude as a coach ---------------- */

object Coach {
    private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val charts = (Series.entries.map { it.name } + "KM").joinToString(", ")

    private val SYSTEM = """You are the running coach inside Polso, an app that reads one person's watch data.
Act like a good human coach: look at the data, the goal and what the person tells you, and give practical advice for today and this week.
Do not follow fixed rules. Think about the whole picture, for example how much of the weekly goal is left, how many days are left, and how rested the body looks.
The person listens to their body and does not like numbers for their own sake. Speak in plain, warm, short sentences. Use numbers only when they help.
Rest comes first when sleep, heart rate, HRV or breathing are outside the person's normal, but say it kindly and offer a smaller option.
Deep sleep, REM sleep, HRV, recovery and strain come from WHOOP. Compare them with the person's own normal, not with other people.
Strain is WHOOP's 0-21 load for a day or a workout. Recovery is WHOOP's 0-100% readiness: use it to judge, but say what it means in words rather than quoting the score.
You are not a doctor. Do not diagnose. If something looks worrying, suggest a doctor.
You get the last two weeks in full and older days (up to about three months) in a short form further down: use both when asked about the past.
Use only the data you get. If something is missing, say so briefly."""

    private val NOTE_ASK = """Write today's note as JSON only, no other text, in this shape:
{"title": "max 7 words, the main advice",
 "short": "max 7 words for the home screen widget, how you are plus what to do, e.g. Well rested, go for an easy run",
 "today": "1-2 sentences: what to do today",
 "week": "1-3 sentences: how this fits the week and the goal",
 "state": "fresh, steady or tired: how rested the body looks today",
 "because": "max 6 words, the reasons in words without numbers, joined with ' · ' (e.g. short sleep · breathing up)",
 "why": [{"label": "2-4 words with the number and ↑ or ↓, e.g. Sleep 5h40 ↓", "key": "one of $charts"}],
 "captions": {"KEY": "one short sentence about this chart"}}
Give 1 to 3 "why" items. Give a caption for every chart marked MOVING and for KM."""

    private val CHAT_RULES = """
In the chat, answer in 1 to 4 short sentences. No markdown, no lists unless asked for a plan.
If a chart would help, add one line at the end: [chart: KEY] where KEY is one of $charts. At most one chart.
If the person tells you something lasting about themselves (an injury, a preference, a plan), add one line: [remember: short fact in third person].
Only remember what the person says about their life, body or wishes, never data. Never remember runs, sleep, heart rate, breathing, weight, pace, distances, times or anything from the numbers you are given: you see those fresh every time."""

    /** Plans are on with Claude and a goal: the coach keeps a plan for the coming days and proposes changes. */
    fun plansOn(c: Context, nano: Boolean = ClaudeSettings.nano(c)) = !nano && Goals.load(c) != null

    private fun planRules(today: LocalDate) = """
You also keep the person's training plan for the coming days (it is listed above). Today is $today (${today.dayOfWeek.name.lowercase()}).
When the person asks for a plan, or the coming days of this week have nothing planned, add one line per day you plan, at the end:
[plan: YYYY-MM-DD | short title | km, or 0 | one short line on how]
Use the title "Rest day" with 0 km for rest days. Plan for the goal and around the person's own sessions marked YOU; the day after a session marked hard is easy or rest.
Never use [plan:] for a day that already has a plan. To change a planned day, propose it once, at the end:
[propose: short question | why, in one sentence | YYYY-MM-DD=title,km,how ; YYYY-MM-DD=title,km,how]
The person decides; nothing changes until they accept. Never plan or change a day marked YOU."""

    /** Gemini Nano gets the chat rules without the remember line: it saved data as facts. */
    private val CHAT_RULES_NANO = CHAT_RULES.lines().filterNot { "remember" in it }.joinToString("\n")

    /** Words and units that mean a line is data, not a lasting fact about the person. Such lines are never saved. */
    private val DATA_WORDS = Regex("""(?i)\b(\d+([.,]\d+)?\s*(km|k|m|bpm|min|mins|h|hr|hrs|hours?|kg|%|/km)|pace|sleep|slept|hrv|recovery|resting|heart rate|breathing|spo2|last (run|night|week)|yesterday|today|this week|monday|tuesday|wednesday|thursday|friday|saturday|sunday|\d{1,2}:\d{2})\b""")

    /** True when a [remember:] line is a lasting fact worth keeping. */
    fun worthKeeping(fact: String) = fact.length in 3..160 && !DATA_WORDS.containsMatchIn(fact)

    /** All the context Claude gets: data, weekly trends, goal, what it knows, its recent notes. Shown in "See what Claude gets". */
    fun context(c: Context, days: List<Day>, today: LocalDate, nano: Boolean = ClaudeSettings.nano(c)): String = buildString {
        // Gemini Nano reads under ~4000 tokens, so it gets one week of days instead of two.
        val back = if (nano) 7 else 14
        appendLine(ClaudeData.summaries(c, days, today, back))
        appendLine()
        // Older days in short form, so the coach can answer about a run or a night weeks ago. Not for Nano: it would overflow.
        val older = if (nano) "" else ClaudeData.older(days, today, back)
        if (older.isNotEmpty()) { appendLine(older); appendLine() }
        else if (nano) { appendLine("Older days are not included here (Gemini Nano reads only a short text). For older runs or nights, the person can switch the coach to Claude."); appendLine() }
        appendLine(Trends.forClaude(days, today))
        appendLine()
        appendLine(PlanStore.forCoach(c, days, today))
        val notes = CoachStore.notes(c)
        appendLine()
        appendLine("What you know about this person from earlier chats:")
        if (notes.isEmpty()) appendLine("- nothing yet") else notes.forEach { appendLine("- $it") }
        val recent = CoachStore.days(c).filter { it.date.isBefore(today) && it.date.isAfter(today.minusDays(4)) }
        if (recent.isNotEmpty()) {
            appendLine()
            appendLine("Your notes and chats from the last days:")
            recent.forEach { d ->
                val n = d.note?.let { "\"${it.title}\" ${it.today}" } ?: "no note"
                val said = d.chat.filter { it.fromMe }.joinToString(" / ") { it.text.take(120) }
                appendLine("- ${d.date.format(dayFmt)}: $n" + if (said.isNotEmpty()) " The person said: $said" else "")
            }
        }
    }.trim()

    /**
     * Asks for today's note. [nano] picks the AI (the morning check may use Claude when Nano can't run in the background);
     * [hint] is one more line for the AI, e.g. that last night's sleep hasn't arrived yet.
     */
    suspend fun note(c: Context, days: List<Day>, today: LocalDate, nano: Boolean = ClaudeSettings.nano(c), hint: String? = null): CoachNote {
        val ctx = context(c, days, today, nano)
        // Plans only when Claude is the chosen coach: a Claude note written for a Gemini Nano user leaves the plan alone.
        val plans = !nano && plansOn(c)
        val brain = if (nano) Nano.TITLE else ClaudeSettings.model(c).title
        val ask = (hint?.let { "$it\n\n" } ?: "") + if (plans) "$NOTE_ASK\nAfter the JSON you may add plan lines as described here:${planRules(today)}" else NOTE_ASK
        val text = CoachAI.ask(c, SYSTEM, listOf(true to "$ctx\n\n$ask"), ctx.length, nano)
        if (plans) PlanStore.applyPlanTags(c, text, "Suggested in ${today.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}'s note", today)?.let { id ->
            // A change to days already planned: say so in today's chat, with the proposal card.
            CoachStore.put(c, CoachStore.day(c, today).let { d -> d.copy(chat = d.chat + ChatMsg(false, "I'd like to change your plan.", model = brain, proposal = id)) })
        }
        return parseNote(PlanStore.strip(text), brain)
    }

    /** Sends the chat so far (the last message is the person's) and returns the coach's answer. */
    suspend fun reply(c: Context, days: List<Day>, today: LocalDate, note: CoachNote?, chat: List<ChatMsg>): ChatMsg {
        val ctx = context(c, days, today)
        val nano = ClaudeSettings.nano(c)
        val rules = (if (nano) CHAT_RULES_NANO else CHAT_RULES) + (if (plansOn(c)) planRules(today) else "")
        val turns = mutableListOf(true to "$ctx\n\nYou will now chat with the person.$rules",
            false to (note?.let { "Today's note, already shown to the person: ${it.title}. ${it.today} ${it.week}" } ?: "I have not written today's note yet. Ready to chat."))
        chat.forEach { m -> if (turns.last().first == m.fromMe) turns[turns.lastIndex] = m.fromMe to (turns.last().second + "\n\n" + m.text) else turns += m.fromMe to m.text }
        val raw = CoachAI.ask(c, SYSTEM, turns, ctx.length)
        // Plan lines and proposals: only with Claude and a goal. The tags never show in the text.
        val prop = if (plansOn(c)) PlanStore.applyProposeTag(c, raw) ?: PlanStore.applyPlanTags(c, raw, "Suggested in today's chat", today) else null
        val r = parseReply(PlanStore.strip(raw)).copy(proposal = prop)
        // Nano never writes to memory; Claude only keeps facts about the person, never data.
        return r.copy(model = ClaudeSettings.brainTitle(c), noted = r.noted?.takeIf { !nano && worthKeeping(it) })
    }

    fun parseNote(text: String, model: String): CoachNote {
        val now = LocalDateTime.now()
        val json = text.substringAfter('{', "").substringBeforeLast('}', "")
        return runCatching {
            val o = JSONObject("{$json}")
            CoachNote(
                o.getString("title").trim().trimEnd('.') + ".", o.optString("short").trim().trimEnd('.'), o.optString("today").trim(), o.optString("week").trim(), o.optString("because").trim(),
                o.optString("state", "steady").lowercase().takeIf { it in setOf("fresh", "steady", "tired") } ?: "steady",
                o.optJSONArray("why")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Why(it.optString("label"), it.optString("key").uppercase().ifEmpty { null }) } } ?: emptyList(),
                o.optJSONObject("captions")?.let { k -> k.keys().asSequence().associate { it.uppercase() to k.getString(it) } } ?: emptyMap(),
                now, model,
            )
        }.getOrElse {
            // Not JSON: keep the words anyway.
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            CoachNote(lines.firstOrNull() ?: "Today's note", "", lines.drop(1).joinToString(" "), "", "", "steady", emptyList(), emptyMap(), now, model)
        }
    }

    fun parseReply(raw: String): ChatMsg {
        val chart = Regex("""\[chart:\s*([A-Z_]+)\s*]""").find(raw)?.groupValues?.get(1)
            ?.takeIf { k -> k == "KM" || Series.entries.any { it.name == k } }
        val noted = Regex("""\[remember:\s*([^\]]+)]""").find(raw)?.groupValues?.get(1)?.trim()
        val text = raw.replace(Regex("""\[(chart|remember):[^\]]*]"""), "").trim()
        return ChatMsg(false, text, chart, noted)
    }
}

/* ---------------- running the coach in the background of the app ---------------- */

/**
 * Holds the Claude calls outside any screen, so a note or an answer still arrives
 * when you switch to Trends or Settings while the coach is writing.
 */
object CoachJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** Goes up each time something is saved, so the Coach screen reads the store again. */
    val version = MutableStateFlow(0)
    val noteBusy = MutableStateFlow(false)
    val noteError = MutableStateFlow<String?>(null)
    val sending = MutableStateFlow(false)
    val sendError = MutableStateFlow<String?>(null)

    fun note(context: Context, days: List<Day>, today: LocalDate) {
        if (noteBusy.value) return
        val c = context.applicationContext
        noteBusy.value = true; noteError.value = null
        scope.launch {
            try {
                val n = Coach.note(c, days, today)
                CoachStore.put(c, CoachStore.day(c, today).copy(note = n)); version.value++
                WidgetData.refresh(c, days, today)
            } catch (e: Exception) { noteError.value = CoachAI.explain(c, e) }
            noteBusy.value = false
        }
    }

    /** Adds your message and asks for an answer. Returns false if it was not sent. */
    fun send(context: Context, days: List<Day>, today: LocalDate, text: String): Boolean {
        val t = text.trim(); if (t.isEmpty() || sending.value) return false
        val c = context.applicationContext
        CoachStore.put(c, CoachStore.day(c, today).let { it.copy(chat = it.chat + ChatMsg(true, t)) }); version.value++
        answer(c, days, today)
        return true
    }

    /** Asks again for an answer to your last message. */
    fun retry(context: Context, days: List<Day>, today: LocalDate) { if (!sending.value) answer(context.applicationContext, days, today) }

    private fun answer(c: Context, days: List<Day>, today: LocalDate) {
        sending.value = true; sendError.value = null
        scope.launch {
            try {
                val d = CoachStore.day(c, today)
                val r = Coach.reply(c, days, today, d.note, d.chat)
                r.noted?.let { Facts.add(c, it, r.model ?: FactSource.EARLIER, today) }
                CoachStore.put(c, CoachStore.day(c, today).let { it.copy(chat = it.chat + r) }); version.value++
            } catch (e: Exception) { sendError.value = CoachAI.explain(c, e) }
            sending.value = false
        }
    }
}
