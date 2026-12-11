package com.polso.app

import com.polso.feature.polso.R

import com.polso.ui.*

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.polso.core.Agent
import com.polso.core.ChartData
import com.polso.core.Dictionary
import com.polso.core.Msg
import com.polso.core.Part
import com.polso.core.Summary
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/* ---------------- what the coach writes ---------------- */

/** A "why" chip under the note: a few words. [key] named a chart on the old Trends page and is no longer used. */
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
    /** No longer written: one line per chart on the old Trends page. */
    val captions: Map<String, String>,
    val at: LocalDateTime,
    val model: String,
)

/** One chat message. [chart] is an old kind of chart (a name Polso drew from its own trends), kept so earlier chats still show theirs. */
data class ChatMsg(val fromMe: Boolean, val text: String, val chart: String? = null, /** A fact the coach saved with this answer. */ val noted: String? = null, /** Which AI wrote it, e.g. "Opus 5.5". */ val model: String? = null,
    /** A plan change the coach proposed with this message, shown as a card with "Keep mine" / "Use new plan". */ val proposal: String? = null,
    /** When it was sent (yours) or arrived (the coach's). Null on messages saved before times were kept. */ val at: LocalDateTime? = LocalDateTime.now(),
    /** What the coach looked up in your data to write this answer, in its own plain words. */ val looked: List<String> = emptyList(),
    /** Charts the coach drew for this answer, with their numbers, so they can be drawn again later. */ val charts: List<ChartData> = emptyList(),
    /** A fact the coach would like to remember: saved only after you tap OK. */ val suggest: String? = null)

/** Everything the coach and you said on one day. */
data class CoachDay(val date: LocalDate, val note: CoachNote?, val chat: List<ChatMsg>)

/* ---------------- kept on this phone, encrypted ---------------- */

object CoachStore {
    private const val DAYS = "coach_days"
    private const val KEEP = 300
    /** Charts are kept with their numbers for this many days; older answers keep their words only. */
    private const val KEEP_CHARTS_DAYS = 30L

    /** The days as last read or saved: decrypting and reading months of notes and chats on every look would make the screens stutter. */
    private var cache: List<CoachDay>? = null

    @Synchronized
    fun days(c: Context): List<CoachDay> {
        cache?.let { return it }
        val list = runCatching {
            val a = JSONArray(Vault.get(c, DAYS) ?: "[]")
            // One day that cannot be read is left out; it must not take every other day with it.
            (0 until a.length()).mapNotNull { i -> runCatching { dayFrom(a.getJSONObject(i)) }.getOrNull() }.sortedBy { it.date }
        }.getOrDefault(emptyList())
        cache = list
        return list
    }

    fun day(c: Context, date: LocalDate): CoachDay = days(c).firstOrNull { it.date == date } ?: CoachDay(date, null, emptyList())

    @Synchronized
    fun put(c: Context, d: CoachDay) {
        val old = LocalDate.now().minusDays(KEEP_CHARTS_DAYS)
        val all = (days(c).filter { it.date != d.date } + d).sortedBy { it.date }.takeLast(KEEP)
            .map { x -> if (x.date.isBefore(old) && x.chat.any { it.charts.isNotEmpty() }) x.copy(chat = x.chat.map { it.copy(charts = emptyList()) }) else x }
        Vault.put(c, DAYS, JSONArray(all.map { dayJson(it) }).toString())
        cache = all
    }

    /**
     * Reads one day, changes it and saves it as a single step, so the morning note (written in the background) and a chat
     * message sent at the same moment cannot overwrite each other.
     */
    @Synchronized
    fun update(c: Context, date: LocalDate, change: (CoachDay) -> CoachDay) = put(c, change(day(c, date)))

    /**
     * A new brief only replaces the brief: the chat never resets by itself, only when you tap New chat.
     * ([since] is kept for the callers; it no longer moves any message.)
     */
    @Synchronized
    fun newBrief(c: Context, today: LocalDate, note: CoachNote, @Suppress("UNUSED_PARAMETER") since: java.time.LocalDateTime) {
        put(c, day(c, today).copy(note = note))
    }

    /** One message of the running chat, with the day it is saved under and its place in that day. */
    data class ThreadMsg(val date: LocalDate, val index: Int, val msg: ChatMsg)

    /**
     * The Coach chat as one running conversation over the days, from your last New chat on (or all of it, if you never tapped it).
     * Messages are still saved day by day; new ones go to today.
     */
    fun thread(c: Context, today: LocalDate): List<ThreadMsg> {
        val since = NewChat.since(c)
        return days(c).filter { !it.date.isAfter(today) && (since == null || !it.date.isBefore(since.toLocalDate())) }.flatMap { d ->
            d.chat.mapIndexedNotNull { i, m ->
                val keep = since == null || d.date.isAfter(since.toLocalDate()) || (m.at?.isAfter(since) ?: false)
                if (keep) ThreadMsg(d.date, i, m) else null
            }
        }
    }

    @Synchronized
    fun clearChats(c: Context) { Vault.put(c, DAYS, null); cache = emptyList() }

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
            JSONObject().put("me", m.fromMe).put("text", m.text).apply { m.chart?.let { put("chart", it) }; m.noted?.let { put("noted", it) }; m.model?.let { put("model", it) }; m.proposal?.let { put("proposal", it) }; m.at?.let { put("at", it.toString()) }
                if (m.looked.isNotEmpty()) put("looked", JSONArray(m.looked)); if (m.charts.isNotEmpty()) put("charts", JSONArray(m.charts.map { it.toJson() })); m.suggest?.let { put("suggest", it) } }
        }))

    private fun dayFrom(o: JSONObject): CoachDay {
        val chat = o.optJSONArray("chat")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                ChatMsg(it.getBoolean("me"), it.getString("text"), it.optString("chart").ifEmpty { null }, it.optString("noted").ifEmpty { null }, it.optString("model").ifEmpty { null }, it.optString("proposal").ifEmpty { null },
                    it.optString("at").ifEmpty { null }?.let { t -> runCatching { LocalDateTime.parse(t) }.getOrNull() },
                    it.optJSONArray("looked")?.let { l -> (0 until l.length()).map { i -> l.optString(i) } } ?: emptyList(),
                    it.optJSONArray("charts")?.let { l -> (0 until l.length()).mapNotNull { i -> l.optJSONObject(i)?.let(ChartData::fromJson) } } ?: emptyList(),
                    it.optString("suggest").ifEmpty { null })
            }
        } ?: emptyList()
        return CoachDay(LocalDate.parse(o.getString("date")), o.optJSONObject("note")?.let { noteFrom(it) }, chat)
    }
}

/* ---------------- talking to Claude as a coach ---------------- */

object Coach {
    private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    private val SYSTEM = """You are the running coach inside Polso, an app that keeps one person's WHOOP and Garmin data on their phone.
Act like a good human coach: look at the data, the goal and what the person tells you, and give practical advice for today and this week.
Do not follow fixed rules. Think about the whole picture, for example how much of the weekly goal is left, how many days are left, and how rested the body looks.
The person listens to their body and does not like numbers for their own sake. Speak in plain, warm, short sentences. Use numbers only when they help.
Rest comes first when sleep, heart rate, HRV or breathing are outside the person's normal, but say it kindly and offer a smaller option.
The nights and the day (sleep, deep and REM sleep, HRV, recovery, strain) come from WHOOP. The runs and other workouts come from Garmin, a watch worn only for training.
Compare the person with their own normal, not with other people.
Strain is WHOOP's 0-21 load for a day or a workout. Recovery is WHOOP's 0-100% readiness: use it to judge, but say what it means in words rather than quoting the score.
You are not a doctor. Do not diagnose. If something looks worrying, suggest a doctor.
You get a summary of the data further down. It starts with how the body is responding, already worked out for you: last night and the last 7 days against the person's own 30- and 90-day normal, this week's load against the last four, sleep against need, and the mornings after the last hard sessions. Judge from those comparisons first, then from the last two weeks day by day, the last 12 weeks and the runs of the last 6 weeks. The data goes back to January 2025; anything older than the summary can be looked up. WHOOP was not worn for some long stretches: missing nights there are missing data, not missing sleep.
Use only the data you get. If something is missing, say so briefly."""

    private val NOTE_ASK = """Write today's note as JSON only, no other text, in this shape:
{"title": "max 7 words, the main advice",
 "short": "max 7 words for the home screen widget, how you are plus what to do, e.g. Well rested, go for an easy run",
 "today": "1-2 sentences: what to do today",
 "week": "1-3 sentences: how this fits the week and the goal",
 "state": "fresh, steady or tired: how rested the body looks today",
 "because": "max 6 words, the reasons in words without numbers, joined with ' · ' (e.g. short sleep · breathing up)",
 "why": [{"label": "2-4 words with the number and ↑ or ↓, e.g. Sleep 5h40 ↓"}]}
Give 1 to 3 "why" items."""

    private val CHAT_RULES = """
In the chat, answer in 1 to 4 short sentences. No markdown, no lists unless asked for a plan.
If the person tells you something lasting about themselves (an injury, a preference, a plan), add one line at the end: [remember: short fact in third person].
The person is asked before it is saved, so suggest only what is worth keeping for months.
Only remember what the person says about their life, body or wishes, never data. Never remember runs, sleep, heart rate, breathing, weight, pace, distances, times or anything from the numbers you are given: you see those fresh every time."""

    /** Plans are on with at least one goal (a note in Memory's Goals group): the coach keeps a plan for the coming days and proposes changes. */
    fun plansOn(c: Context) = Goals.notes(c).isNotEmpty()

    private fun planRules(today: LocalDate) = """
You also keep the person's training plan for the coming days (it is listed below). Today is $today (${today.dayOfWeek.name.lowercase()}).
When the person asks for a plan, or nothing at all is planned from today on, add one line per day you plan, at the end:
[plan: YYYY-MM-DD | short title | km, or 0 | one short line on how]
When a session has a set start time (an event, a race, or a time the person gave), write the day as YYYY-MM-DD@HH:MM. A start at midnight belongs to the new day: Saturday night at midnight is Sunday@00:00.
Use the title "Rest day" with 0 km for rest days. Plan for the goal and around the person's own sessions marked YOU; the day after a session marked hard is easy or rest.
Never use [plan:] for a day that already has a plan. To change a planned day, propose it once, at the end:
[propose: short question | why, in one sentence | YYYY-MM-DD=title,km,how ; YYYY-MM-DD=title,km,how]
To change only the start time, or to set one, write the day as YYYY-MM-DD@HH:MM (e.g. 2026-07-11@06:30=Long run,22,start early before the heat).
The person decides; nothing changes until they accept. Never plan or change a day marked YOU."""

    /** Words and units that mean a line is data, not a lasting fact about the person. Such lines are never suggested. */
    private val DATA_WORDS = Regex("""(?i)\b(\d+([.,]\d+)?\s*(km|k|m|bpm|min|mins|h|hr|hrs|hours?|kg|%|/km)|pace|sleep|slept|hrv|recovery|resting|heart rate|breathing|spo2|last (run|night|week)|yesterday|today|this week|monday|tuesday|wednesday|thursday|friday|saturday|sunday|\d{1,2}:\d{2})\b""")

    /** True when a [remember:] line is a lasting fact worth keeping. */
    fun worthKeeping(fact: String) = fact.length in 3..160 && !DATA_WORDS.containsMatchIn(fact)

    /**
     * The picture of the person Claude gets with every message: who they are, the goal, the summary of the data,
     * the plan, what the coach knows and its recent notes. Shown in "See what Claude gets".
     * Builds the database if needed, so call it off the main thread.
     */
    fun context(c: Context, days: List<Day>, today: LocalDate): String = buildString {
        val pr = Profiles.load(c)
        val about = listOfNotNull(pr.age(today)?.let { "age $it" }, pr.heightCm?.let { "height $it cm" })
        if (about.isNotEmpty()) { appendLine("About the person: ${about.joinToString(", ")}."); appendLine() }
        val goals = Goals.notes(c)
        if (goals.isNotEmpty()) {
            appendLine("The person's goals, in their own words:")
            goals.forEach { appendLine("- ${it.text}") }
            appendLine()
        }
        appendLine(Summary.build(Data.db(c), today))
        appendLine()
        appendLine(PlanStore.forCoach(c, days, today))
        // Only with "Coach can read my agenda" on; event titles come marked as data from other people.
        AgendaSlot.installed.forCoach(c)?.let { appendLine(); appendLine(it) }
        val notes = CoachStore.notes(c).filter { n -> goals.none { it.text == n } }
        appendLine()
        appendLine("What you know about this person from earlier chats:")
        if (notes.isEmpty()) appendLine("- nothing yet") else notes.forEach { appendLine("- $it") }
        // Today counts too: what the person said in the chat this morning (travelling, a sore calf) must reach a brief written later in the day.
        val recent = CoachStore.days(c).filter { !it.date.isAfter(today) && it.date.isAfter(today.minusDays(4)) }
        if (recent.isNotEmpty()) {
            appendLine()
            appendLine("Your notes and chats from the last days:")
            recent.forEach { d ->
                val n = d.note?.let { "\"${it.title}\" ${it.today}" } ?: "no note"
                val said = d.chat.filter { it.fromMe }.joinToString(" / ") { it.text.take(200) }
                appendLine("- ${d.date.format(dayFmt)}: $n" + if (said.isNotEmpty()) " The person said: $said" else "")
            }
        }
    }.trim()

    /** The fixed instructions the chat gets before the person's picture: how to coach, how to look things up, and what each table means. */
    fun chatInstructions(c: Context, today: LocalDate): String =
        SYSTEM + "\n" + languageRule(c) + "\n\n" + Agent.rules + "\n" + CHAT_RULES + (if (plansOn(c)) "\n" + planRules(today) else "") + "\n\n" + Dictionary.text.trim()

    /** The app's language (English or Italian, from the phone): every word the person reads is written in it. */
    fun languageRule(c: Context): String =
        "Write every word the person will read (notes, answers, chart titles and labels, plan titles, facts to remember) in ${c.getString(R.string.coach_language)}, the language of their phone, even though these instructions are in English."

    /** Asks for today's note. [hint] is one more line for Claude, e.g. that last night's sleep hasn't arrived yet. */
    suspend fun note(c: Context, days: List<Day>, today: LocalDate, hint: String? = null): CoachNote {
        val ctx = withContext(Dispatchers.IO) { context(c, days, today) }
        val plans = plansOn(c)
        val brain = ClaudeSettings.model(c).title
        val ask = (hint?.let { "$it\n\n" } ?: "") + if (plans) "$NOTE_ASK\nAfter the JSON you may add plan lines as described here:${planRules(today)}" else NOTE_ASK
        // The note is written from the summary alone: no lookups, so it stays quick and cheap.
        val text = Claude.run(c, SYSTEM + "\n" + languageRule(c), listOf(Msg(true, listOf(Part.Text("$ctx\n\n$ask")))), tools = false).text
        if (plans) PlanStore.applyPlanTags(c, text, c.getString(R.string.origin_note, today.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())), today,
            PlanStore.doneDates(c, days, today))?.let { id ->
            // A change to days already planned: say so in today's chat, with the proposal card.
            CoachStore.update(c, today) { d -> d.copy(chat = d.chat + ChatMsg(false, "I'd like to change your plan.", model = brain, proposal = id)) }
        }
        return parseNote(PlanStore.strip(text), brain)
    }

    /** Sends the chat so far (the last message is the person's) and returns the coach's answer, with what it looked up and any charts it drew. */
    suspend fun reply(c: Context, days: List<Day>, today: LocalDate, note: CoachNote?, chat: List<ChatMsg>): ChatMsg {
        val system = withContext(Dispatchers.IO) { chatInstructions(c, today) + "\n\n" + context(c, days, today) }
        val turns = mutableListOf(true to "You will now chat with the person.",
            false to (note?.let { "Today's note, already shown to the person: ${it.title}. ${it.today} ${it.week}" } ?: "I have not written today's note yet. Ready to chat."))
        chat.forEach { m -> if (turns.last().first == m.fromMe) turns[turns.lastIndex] = m.fromMe to (turns.last().second + "\n\n" + m.text) else turns += m.fromMe to m.text }
        val a = Claude.run(c, system, turns.map { (me, text) -> Msg(me, listOf(Part.Text(text))) }, tools = true)
        // Plan lines and proposals: only with a goal note. The tags never show in the text.
        val doneDays = PlanStore.doneDates(c, days, today)
        val prop = if (plansOn(c)) PlanStore.applyProposeTag(c, a.text, today, doneDays) ?: PlanStore.applyPlanTags(c, a.text, c.getString(R.string.origin_chat), today, doneDays) else null
        val (text, fact) = parseReply(PlanStore.strip(a.text))
        val known = CoachStore.notes(c)
        return ChatMsg(false, text.ifEmpty { "Here it is." }, model = ClaudeSettings.brainTitle(c), proposal = prop,
            looked = a.lookups.filter { it.error == null }.map { it.why }.distinct(), charts = a.charts,
            // Only facts about the person, never data, and never one the coach already knows.
            suggest = fact?.takeIf { f -> worthKeeping(f) && known.none { it.equals(f, true) } })
    }

    fun parseNote(text: String, model: String): CoachNote {
        val now = LocalDateTime.now()
        val json = text.substringAfter('{', "").substringBeforeLast('}', "")
        return runCatching {
            val o = JSONObject("{$json}")
            CoachNote(
                o.getString("title").trim().trimEnd('.') + ".", o.optString("short").trim().trimEnd('.'), o.optString("today").trim(), o.optString("week").trim(), o.optString("because").trim(),
                o.optString("state", "steady").lowercase().takeIf { it in setOf("fresh", "steady", "tired") } ?: "steady",
                o.optJSONArray("why")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Why(it.optString("label"), null) } } ?: emptyList(),
                emptyMap(), now, model,
            )
        }.getOrElse {
            // Not JSON: keep the words anyway.
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            CoachNote(lines.firstOrNull() ?: "Today's note", "", lines.drop(1).joinToString(" "), "", "", "steady", emptyList(), emptyMap(), now, model)
        }
    }

    /** The answer's words without its tags, and the fact it asked to remember, if any. */
    fun parseReply(raw: String): Pair<String, String?> {
        val fact = Regex("""\[remember:\s*([^\]]+)]""").find(raw)?.groupValues?.get(1)?.trim()
        return raw.replace(Regex("""\[(chart|remember):[^\]]*]"""), "").trim() to fact
    }
}

/* ---------------- running the coach in the background of the app ---------------- */

/**
 * Holds the Claude calls outside any screen, so a note or an answer still arrives
 * when you open Settings while the coach is writing.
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
                // Written or regenerated from the Today tab: only the brief changes, today's chat stays as it is.
                val n = Coach.note(c, days, today)
                CoachStore.update(c, today) { it.copy(note = n) }; version.value++
                WidgetData.refresh(c, days, today)
            } catch (e: Exception) { noteError.value = Claude.explain(e, c) }
            noteBusy.value = false
        }
    }

    /** Adds your message and asks for an answer. Returns false if it was not sent. */
    fun send(context: Context, days: List<Day>, today: LocalDate, text: String): Boolean {
        val t = text.trim(); if (t.isEmpty() || sending.value) return false
        val c = context.applicationContext
        CoachStore.update(c, today) { it.copy(chat = it.chat + ChatMsg(true, t)) }; version.value++
        answer(c, days, today)
        return true
    }

    /** Asks again for an answer to your last message. */
    fun retry(context: Context, days: List<Day>, today: LocalDate) { if (!sending.value) answer(context.applicationContext, days, today) }

    /** An answer to scroll to, from its notification. */
    val showAnswer = MutableStateFlow<java.time.LocalDateTime?>(null)

    /** The days the screen has loaded, so the answer job needn't read them again. */
    @Volatile var days: List<Day>? = null
    /** The last answer failed while Polso was in another app. */
    private var failedAway = false
    /** The question already asked again by itself once, on coming back. */
    private var retriedFor: java.time.LocalDateTime? = null

    /** The answer runs as a job that keeps going when you leave Polso: see [CoachAnswers]. */
    private fun answer(c: Context, days: List<Day>?, today: LocalDate) {
        sending.value = true; sendError.value = null; failedAway = false
        if (days != null) this.days = days
        CoachAnswers.start(c, today)
    }

    fun failed(c: Context, e: Exception) {
        android.util.Log.w("PolsoCoach", "answer failed", e)
        sendError.value = Claude.explain(e, c)
        failedAway = !AppVisible.now
    }

    /**
     * Polso is back on screen. A question from the last half hour still without an answer, because it failed while you were
     * away or Polso was closed meanwhile, is asked again once by itself. An error you saw happen stays, with its Ask again button.
     */
    fun resumed(context: Context) {
        val c = context.applicationContext
        CoachAnswers.clear(c)
        if (sending.value) return
        val today = LocalDate.now()
        val last = CoachStore.day(c, today).chat.lastOrNull() ?: return
        val at = last.at ?: return
        if (!last.fromMe || at == retriedFor || at.isBefore(java.time.LocalDateTime.now().minusMinutes(30))) return
        if (sendError.value != null && !failedAway) return
        retriedFor = at
        answer(c, null, today)
    }

    /** Your answer to "Remember this?" under a coach message: OK saves the fact to what the coach knows, No drops it. */
    fun fact(context: Context, date: LocalDate, index: Int, accept: Boolean) {
        val c = context.applicationContext
        val m = CoachStore.day(c, date).chat.getOrNull(index) ?: return
        val f = m.suggest ?: return
        if (accept) Facts.add(c, f, m.model ?: FactSource.EARLIER, date)
        CoachStore.update(c, date) { d ->
            // Only if that message is still the one that asked: the chat may have grown in the meantime, but it never reorders.
            if (d.chat.getOrNull(index)?.suggest != f) d
            else d.copy(chat = d.chat.toMutableList().also { it[index] = it[index].copy(suggest = null, noted = if (accept) f else null) })
        }
        version.value++
    }
}
