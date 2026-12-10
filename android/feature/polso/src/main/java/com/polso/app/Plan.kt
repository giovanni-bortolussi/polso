package com.polso.app

import com.polso.feature.polso.R

import com.polso.ui.*

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID
import com.polso.core.PlanMatch

/* ---------------- the plan: what you or the coach put on a day ---------------- */

enum class PlanKind { RUN, REST, GROUP, OTHER }
enum class PlanStatus { PLANNED, DONE, SKIPPED }

/** Who put it there: the coach, or you. */
object PlanSource { const val COACH = "coach"; const val YOU = "you" }

/**
 * One thing on one day: "Easy run · 5 km", "Rest day", "Group run · 19:00".
 * [hard] tells the coach to keep the next day easy. [origin] is the small line under it ("Suggested in Monday's note").
 */
data class PlanItem(
    val id: String, val date: LocalDate, val title: String, val detail: String, val km: Double?, val kind: PlanKind,
    val source: String, val hard: Boolean, val status: PlanStatus, val time: String?, val origin: String,
    val created: LocalDateTime, val updated: LocalDateTime,
)

/** One change to a day the coach suggests: the new title, km and detail ("Rest day", 0, "after the group run"). */
data class PlanChange(val date: LocalDate, val title: String, val km: Double?, val detail: String, val time: String? = null)

/** A change the coach proposes. Nothing moves until you choose "Use new plan". */
data class Proposal(val id: String, val question: String, val why: String, val changes: List<PlanChange>, val before: String, val status: String, val created: LocalDateTime)

object PlanStore {
    private const val ITEMS = "coach_plan"
    private const val PROPOSALS = "coach_proposals"
    private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val uiDay get() = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())

    fun all(c: Context): List<PlanItem> = runCatching {
        val a = JSONArray(Vault.get(c, ITEMS) ?: return emptyList())
        // One item that cannot be read is left out; it must not empty the whole plan.
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o -> runCatching {
            PlanItem(
                o.getString("id"), LocalDate.parse(o.getString("date")), o.getString("title"), o.optString("detail"),
                o.optDouble("km").takeIf { !it.isNaN() }, runCatching { PlanKind.valueOf(o.getString("kind")) }.getOrDefault(PlanKind.OTHER),
                o.optString("source", PlanSource.COACH), o.optBoolean("hard"),
                runCatching { PlanStatus.valueOf(o.getString("status")) }.getOrDefault(PlanStatus.PLANNED),
                o.optString("time").ifEmpty { null }, o.optString("origin"),
                LocalDateTime.parse(o.getString("created")), LocalDateTime.parse(o.getString("updated")),
            )
        }.getOrNull() }.sortedWith(compareBy({ it.date }, { it.time ?: "99" }))
    }.getOrDefault(emptyList())

    fun on(c: Context, d: LocalDate) = all(c).filter { it.date == d }

    private fun json(p: PlanItem) = JSONObject().put("id", p.id).put("date", p.date.toString()).put("title", p.title).put("detail", p.detail)
        .apply { p.km?.let { put("km", it) } }.put("kind", p.kind.name).put("source", p.source).put("hard", p.hard)
        .put("status", p.status.name).put("time", p.time ?: "").put("origin", p.origin)
        .put("created", p.created.toString()).put("updated", p.updated.toString())

    private fun save(c: Context, list: List<PlanItem>) {
        // Keep the last 120 days and everything ahead.
        val keep = LocalDate.now().minusDays(120)
        Vault.put(c, ITEMS, JSONArray(list.filter { !it.date.isBefore(keep) }.map { json(it) }).toString())
    }

    fun put(c: Context, p: PlanItem) = save(c, all(c).filter { it.id != p.id } + p)
    fun remove(c: Context, id: String) = save(c, all(c).filter { it.id != id })

    /** Something you add yourself. */
    fun addYours(c: Context, date: LocalDate, what: String, km: Double?, time: String?, hard: Boolean) {
        val now = LocalDateTime.now()
        put(c, PlanItem(UUID.randomUUID().toString(), date, what.trim().ifEmpty { "My session" }, "", km, kindOf(what, km), PlanSource.YOU, hard,
            PlanStatus.PLANNED, time?.trim()?.ifEmpty { null }, c.getString(R.string.origin_added), now, now))
    }

    fun move(c: Context, p: PlanItem, to: LocalDate) =
        put(c, p.copy(date = to, origin = "Moved from ${p.date.format(dayFmt)}", status = PlanStatus.PLANNED, updated = LocalDateTime.now()))

    fun skip(c: Context, p: PlanItem) = put(c, p.copy(status = if (p.status == PlanStatus.SKIPPED) PlanStatus.PLANNED else PlanStatus.SKIPPED, updated = LocalDateTime.now()))

    fun edit(c: Context, p: PlanItem, title: String, km: Double?, detail: String) = put(c, p.copy(title = title.trim().ifEmpty { p.title }, km = km,
        detail = detail.trim(), kind = kindOf(title, km), origin = if (p.source == PlanSource.YOU) p.origin else c.getString(R.string.origin_edited), updated = LocalDateTime.now()))

    fun kindOf(title: String, km: Double?): PlanKind {
        val t = title.lowercase()
        return when {
            "rest" in t || "riposo" in t -> PlanKind.REST
            "group" in t || "club" in t || "lesson" in t -> PlanKind.GROUP
            (km ?: 0.0) > 0 || "run" in t || "jog" in t -> PlanKind.RUN
            else -> PlanKind.OTHER
        }
    }

    /* ---------- what the coach writes ---------- */

    private val PLAN = Regex("""\[plan:\s*([^\]]+)]""")
    private val PROPOSE = Regex("""\[propose:\s*([^\]]+)]""")

    /** Removes the plan tags from the coach's words, so you only read the text. */
    fun strip(raw: String) = raw.replace(PLAN, "").replace(PROPOSE, "").replace(Regex("\n{3,}"), "\n\n").trim()

    /** "6:30", "06.30" or "at 23:00" as "HH:MM", or null. */
    fun hhmm(s: String?): String? = s?.let { Regex("(\\d{1,2})[:.](\\d{2})").find(it) }?.let { "%02d:%s".format(it.groupValues[1].toInt().coerceIn(0, 23), it.groupValues[2]) }

    /**
     * When a session starts: its own time, else a time its title or note names ("Telethon di mezzanotte", "parkrun 09:00"), else null.
     * (A coach plan without a time used to get the usual hour even when its name said midnight.)
     */
    fun startTime(p: PlanItem): String? = hhmm(p.time) ?: (p.title + " " + p.detail).lowercase().let { t ->
        when {
            Regex("mezzanotte|midnight").containsMatchIn(t) -> "00:00"
            Regex("mezzogiorno|\\bnoon\\b").containsMatchIn(t) -> "12:00"
            else -> Regex("(?<![\\d.,])([01]?\\d|2[0-3])[:.]([0-5]\\d)(?![\\d.,]| ?km| ?/km| ?min)").find(t)?.let { "%02d:%s".format(it.groupValues[1].toInt(), it.groupValues[2]) }
        }
    }

    private fun num(s: String) = s.trim().replace(',', '.').replace(Regex("[^0-9.]"), "").toDoubleOrNull()

    /**
     * Reads [plan: YYYY-MM-DD | title | km | detail] lines. Days the coach had not planned yet get the new item straight away
     * (you asked for a plan). A day that already has a coach plan is never changed silently: the lines for it become a proposal.
     * Returns the id of the proposal made this way, if any.
     */
    fun applyPlanTags(c: Context, raw: String, origin: String, today: LocalDate, doneDays: Set<LocalDate> = emptySet()): String? {
        val now = LocalDateTime.now()
        val changes = PLAN.findAll(raw).mapNotNull { m ->
            val f = m.groupValues[1].split('|').map { it.trim() }
            val day = f.getOrNull(0)?.split('@')
            val date = runCatching { LocalDate.parse(day?.getOrNull(0)?.trim()) }.getOrNull() ?: return@mapNotNull null
            if (date.isBefore(today) || date.isAfter(today.plusDays(14)) || date in doneDays) return@mapNotNull null
            PlanChange(date, f.getOrNull(1)?.ifEmpty { null } ?: return@mapNotNull null, f.getOrNull(2)?.let { num(it) }, f.getOrNull(3) ?: "", hhmm(day?.getOrNull(1)))
        }.toList()
        if (changes.isEmpty()) return null
        val items = all(c)
        val (busy, free) = changes.partition { ch -> items.any { it.date == ch.date && it.source == PlanSource.COACH && it.status == PlanStatus.PLANNED } }
        free.forEach { ch ->
            put(c, PlanItem(UUID.randomUUID().toString(), ch.date, ch.title, ch.detail, ch.km?.takeIf { it > 0 }, kindOf(ch.title, ch.km), PlanSource.COACH,
                false, PlanStatus.PLANNED, ch.time, origin, now, now))
        }
        if (busy.isEmpty()) return null
        return addProposal(c, c.getString(R.string.prop_change_for, busy.joinToString(c.getString(R.string.prop_and)) { it.date.format(uiDay) }), "", busy)
    }

    /** Reads [propose: question | why | YYYY-MM-DD=title,km,detail ; …] and stores it. A day may carry a start time: YYYY-MM-DD@HH:MM. Returns its id. */
    fun applyProposeTag(c: Context, raw: String, today: LocalDate = LocalDate.now(), doneDays: Set<LocalDate> = emptySet()): String? {
        val m = PROPOSE.find(raw) ?: return null
        val f = m.groupValues[1].split('|').map { it.trim() }
        val changes = f.getOrNull(2)?.split(';')?.mapNotNull { part ->
            val (d, rest) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            val dayAndTime = d.trim().split('@', ' ', limit = 2)
            val date = runCatching { LocalDate.parse(dayAndTime[0].trim()) }.getOrNull() ?: return@mapNotNull null
            val time = dayAndTime.getOrNull(1)?.let { Regex("(\\d{1,2})[:.](\\d{2})").find(it) }?.let { "%02d:%s".format(it.groupValues[1].toInt().coerceIn(0, 23), it.groupValues[2]) }
            // Not the past, and not a day whose training is already done.
            if (date.isBefore(today) || date in doneDays) return@mapNotNull null
            val g = rest.split(',', limit = 3).map { it.trim() }
            PlanChange(date, g.getOrNull(0)?.ifEmpty { null } ?: return@mapNotNull null, g.getOrNull(1)?.let { num(it) }, g.getOrNull(2) ?: "", time)
        } ?: emptyList()
        if (changes.isEmpty()) return null
        return addProposal(c, f.getOrNull(0)?.ifEmpty { null } ?: c.getString(R.string.prop_change_q), f.getOrNull(1) ?: "", changes)
    }

    private fun summary(c: Context, items: List<PlanItem>, dates: List<LocalDate>) = dates.distinct().joinToString("\n") { d ->
        val t = items.filter { it.date == d && it.source == PlanSource.COACH && it.status == PlanStatus.PLANNED }.joinToString(", ") { it.title }
        "${d.format(uiDay)} · ${t.ifEmpty { c.getString(R.string.prop_nothing) }}"
    }

    private fun addProposal(c: Context, q: String, why: String, changes: List<PlanChange>): String {
        val p = Proposal(UUID.randomUUID().toString(), q, why, changes, summary(c, all(c), changes.map { it.date }), "pending", LocalDateTime.now())
        saveProposals(c, proposals(c) + p)
        return p.id
    }

    fun proposals(c: Context): List<Proposal> = runCatching {
        val a = JSONArray(Vault.get(c, PROPOSALS) ?: return emptyList())
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o -> runCatching {
            val ch = o.getJSONArray("changes").let { x -> (0 until x.length()).map { x.getJSONObject(it) } }.map {
                PlanChange(LocalDate.parse(it.getString("date")), it.getString("title"), it.optDouble("km").takeIf { k -> !k.isNaN() }, it.optString("detail"),
                    it.optString("time").ifEmpty { null })
            }
            Proposal(o.getString("id"), o.getString("question"), o.optString("why"), ch, o.optString("before"), o.optString("status", "pending"), LocalDateTime.parse(o.getString("created")))
        }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun saveProposals(c: Context, list: List<Proposal>) = Vault.put(c, PROPOSALS, JSONArray(list.takeLast(60).map { p ->
        JSONObject().put("id", p.id).put("question", p.question).put("why", p.why).put("before", p.before).put("status", p.status).put("created", p.created.toString())
            .put("changes", JSONArray(p.changes.map { JSONObject().put("date", it.date.toString()).put("title", it.title).apply { it.km?.let { k -> put("km", k) }; it.time?.let { t -> put("time", t) } }.put("detail", it.detail) }))
    }).toString())

    fun proposal(c: Context, id: String) = proposals(c).firstOrNull { it.id == id }

    /** Days with a proposal still waiting for you. */
    fun pendingDates(c: Context): Set<LocalDate> = proposals(c).filter { it.status == "pending" }.flatMap { p -> p.changes.map { it.date } }.toSet()

    /** "Use new plan": the coach's items on those days are replaced. "Keep mine": nothing changes. */
    fun decide(c: Context, id: String, use: Boolean) {
        val p = proposal(c, id) ?: return
        if (use) {
            val now = LocalDateTime.now()
            val dates = p.changes.map { it.date }.toSet()
            val replaced = all(c).filter { it.date in dates && it.source == PlanSource.COACH && it.status == PlanStatus.PLANNED }
            val kept = all(c) - replaced.toSet()
            val added = p.changes.map { ch ->
                // A change without a time keeps the time the day had.
                val time = ch.time ?: replaced.firstOrNull { it.date == ch.date }?.time
                PlanItem(UUID.randomUUID().toString(), ch.date, ch.title, ch.detail, ch.km?.takeIf { it > 0 }, kindOf(ch.title, ch.km), PlanSource.COACH, false,
                    PlanStatus.PLANNED, time, c.getString(R.string.origin_updated, now.format(DateTimeFormatter.ofPattern("EEE HH:mm", Locale.getDefault()))), now, now)
            }
            save(c, kept + added)
        }
        saveProposals(c, proposals(c).map { if (it.id == id) it.copy(status = if (use) "used" else "kept") else it })
    }

    /* ---------- planned vs done ---------- */

    /** The sport a plan is for, when it says: a run plan is a run, "Group session" doesn't say. */
    fun sportOf(p: PlanItem): String? = PlanMatch.sportOf(p.title) ?: if (p.kind == PlanKind.RUN) "run" else null

    /**
     * The planned trainings of [day] that a workout of that day did: plan id → that workout. One workout does one plan,
     * in time order, and a run never does a ride (see [PlanMatch]). Rest days and skipped sessions are never "done".
     * The one rule Schedule, the widget, the week's km and the coach all use.
     */
    fun done(plans: List<PlanItem>, day: Day?): Map<String, Workout> {
        val d = day ?: return emptyMap()
        val ps = plans.filter { it.date == d.date && it.kind != PlanKind.REST && it.status != PlanStatus.SKIPPED }
        if (ps.isEmpty() || d.workouts.isEmpty()) return emptyMap()
        val ws = d.workouts.sortedBy { it.start }
        return PlanMatch.pair(ps.map { sportOf(it) }, ws.map { PlanMatch.sportOf(it.name) }).entries.associate { (p, w) -> ps[p].id to ws[w] }
    }

    /** Days among [days] (today and before) whose planned training is already done: the coach changes nothing there. */
    fun doneDates(c: Context, days: List<Day>, today: LocalDate): Set<LocalDate> {
        val plans = all(c)
        return days.filter { !it.date.isAfter(today) && !it.date.isBefore(today.minusDays(1)) }.filter { done(plans, it).isNotEmpty() }.map { it.date }.toSet()
    }

    /** "Done · 5.5 km run": what was done instead of what was planned. */
    fun doneText(w: Workout): String = "Done · " + listOfNotNull(w.km?.takeIf { it > 0.2 }?.let { kmText(it) }, (PlanMatch.sportOf(w.name) ?: w.name.lowercase()).ifBlank { null }).joinToString(" ")

    /** How a planned item went, from that day's data and the other plans of that day. Null for today and the days ahead. */
    /** In English for the coach; in the phone's language when [c] is given (for the screen). */
    fun outcome(p: PlanItem, day: Day?, today: LocalDate, dayPlans: List<PlanItem> = listOf(p), c: Context? = null): String? {
        if (!p.date.isBefore(today)) return null
        val runs = day?.workouts?.filter { (it.km ?: 0.0) >= 1.0 } ?: emptyList()
        fun s(id: Int, en: String, arg: String? = null) = c?.let { if (arg == null) it.getString(id) else it.getString(id, arg) } ?: en
        return when {
            p.status == PlanStatus.SKIPPED -> s(R.string.out_skipped, "Skipped")
            p.kind == PlanKind.REST -> if (runs.isEmpty()) s(R.string.out_rested, "Rested ✓") else s(R.string.out_ran_instead, "Ran instead")
            else -> done(dayPlans + p, day)[p.id]?.let { w ->
                val what = kmText(w.km ?: 0.0).takeIf { (w.km ?: 0.0) > 0.2 } ?: w.name
                s(R.string.out_done, "Done ✓ ($what)", what)
            } ?: s(R.string.out_not_done, "Not done")
        }
    }

    /** Where a plan item came from, as saved: older items saved it in English. */
    fun originText(c: Context, origin: String): String = when {
        origin == "Added by you" -> c.getString(R.string.origin_added)
        origin == "Edited by you" -> c.getString(R.string.origin_edited)
        origin == "Suggested in today's chat" -> c.getString(R.string.origin_chat)
        else -> origin
    }

    /** " — forecast at 07:30 (usual time): 26°, feels 28°, rain 10%, wind 8 km/h, clear", or nothing when there is no forecast for it. */
    private fun forecastText(c: Context, p: PlanItem, usual: String?): String {
        if (!WeatherSettings.on(c)) return ""
        val given = startTime(p)
        val time = given ?: usual ?: return ""
        val o = WeatherStore.hourAt(c, p.date, time) ?: return ""
        fun n(k: String) = o.optDouble(k).takeIf { !it.isNaN() }?.let { Math.round(it).toInt() }
        val parts = listOfNotNull(n("temp_c")?.let { "$it°" }, n("feels_like_c")?.let { "feels $it°" }, n("rain_pct")?.let { "rain $it%" },
            n("wind_kmh")?.let { "wind $it km/h" }, com.polso.core.Weather.sky(n("code")))
        return " — forecast at $time${if (given == null) " (usual time)" else ""}: ${parts.joinToString(", ")}" + (if (com.polso.core.Weather.notable(o)) " [weather worth a word]" else "")
    }

    /* ---------- the week ---------- */

    /** Km run this week so far, and km still planned for the rest of it (today included if not run yet). */
    fun week(c: Context, days: List<Day>, today: LocalDate): Pair<Double, Double> {
        val mon = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val done = days.filter { !it.date.isBefore(mon) && !it.date.isAfter(today) }.flatMap { it.workouts }.sumOf { it.km ?: 0.0 }
        val plans = all(c)
        val doneToday = done(plans, days.firstOrNull { it.date == today })
        val planned = plans.filter { it.status == PlanStatus.PLANNED && !it.date.isAfter(mon.plusDays(6)) &&
            (it.date.isAfter(today) || (it.date == today && it.id !in doneToday)) }.sumOf { it.km ?: 0.0 }
        return done to planned
    }

    /** What the coach reads about the plan: the next days, and how the last week went against it. */
    fun forCoach(c: Context, days: List<Day>, today: LocalDate): String = buildString {
        val items = all(c)
        val ahead = items.filter { !it.date.isBefore(today) && !it.date.isAfter(today.plusDays(7)) }
        appendLine("The plan for the coming days (YOU = the person added it; never change those):")
        if (ahead.isEmpty()) appendLine("- nothing planned yet")
        val doneToday = done(items, days.firstOrNull { it.date == today })
        val usual = if (WeatherSettings.on(c)) WeatherSync.usualTime(c) else null
        ahead.forEach { p ->
            val did = doneToday[p.id]?.let { " [DONE today: ${doneText(it).removePrefix("Done · ")}; don't change it]" } ?: ""
            appendLine("- ${p.date} (${p.date.format(dayFmt)}): ${p.title}${p.km?.let { " · ${kmText(it)}" } ?: ""}${p.time?.let { " at $it" } ?: ""}" +
                (if (p.detail.isNotBlank()) " (${p.detail.trim().replace('\n', ' ')})" else "") +
                (if (p.source == PlanSource.YOU) " [YOU]" else " [coach]") + (if (p.hard) " [hard]" else "") + (if (p.status == PlanStatus.SKIPPED) " [skipped]" else "") + did +
                (if (did.isEmpty() && p.kind != PlanKind.REST && p.status == PlanStatus.PLANNED) forecastText(c, p, usual) else ""))
        }
        // Days without anything are named, so the coach does not read a gap as "free to fill": the next session is the next one in the list.
        val free = (0..7L).map { today.plusDays(it) }.filter { d -> ahead.none { it.date == d } }
        if (ahead.isNotEmpty() && free.isNotEmpty()) {
            appendLine("Nothing planned on: ${free.joinToString(", ") { it.format(dayFmt) }}.")
            appendLine("This plan is what the person expects to do. Days with nothing planned before the next session are free on purpose (travel, work, rest): " +
                "do not advise a run or a workout on them. Say what comes next in the plan and on which day. " +
                "If you think an extra session would really help, ask it as a question, never as the day's advice.")
        }
        if (usual != null || WeatherStore.forecast(c).isNotEmpty()) {
            appendLine("Planned sessions happen in the home city${WeatherSettings.home(c)?.let { " (${it.name})" } ?: ""}, at the time given or else at the person's usual start time${usual?.let { " ($it)" } ?: ""}. " +
                "If the forecast for a coach session is hot (feels like 25° or more), likely rain (60% or more), strong wind (30 km/h or more) or freezing, " +
                "you may propose a better time the same day, or another day, once, with [propose:]. Never for sessions marked YOU: just mention it.")
        }
        val past = items.filter { it.date.isBefore(today) && !it.date.isBefore(today.minusDays(7)) }
        if (past.isNotEmpty()) {
            appendLine("How the last days went against the plan:")
            past.forEach { p -> appendLine("- ${p.date.format(dayFmt)}: ${p.title} → ${outcome(p, days.firstOrNull { it.date == p.date }, today, items.filter { it.date == p.date })}") }
        }
        val pend = proposals(c).filter { it.status == "pending" }
        if (pend.isNotEmpty()) appendLine("Proposals still waiting for the person's answer: " + pend.joinToString("; ") { it.question })
        // Why the plan looks the way it does: the changes the person accepted lately, with the coach's own reason (e.g. travelling until Saturday).
        val used = proposals(c).filter { it.status == "used" && it.created.toLocalDate().isAfter(today.minusDays(14)) }.takeLast(3)
        if (used.isNotEmpty()) {
            appendLine("Plan changes the person accepted lately (the reasons still hold unless they say otherwise):")
            used.forEach { appendLine("- ${it.created.toLocalDate().format(dayFmt)}: ${it.question.replace('\n', ' ')}" + if (it.why.isNotBlank()) " Why: ${it.why.replace('\n', ' ')}" else "") }
        }
    }.trim()
}
