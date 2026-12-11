package com.polso.ritmo

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import android.text.format.DateFormat
import java.time.format.DateTimeFormatter

/** The phase of the day now in progress, or the next one today. */
data class PhaseNow(val title: String, val start: Long, val end: Long, val current: Boolean) {
    fun progress(now: Long) = if (end <= start) 0f else ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
}

data class Ev(val title: String, val start: Long, val end: Long, val color: Int)

/**
 * Everything the widget and the Today card show: today, or tomorrow from [EVENING] on. A null section is one with no calendar chosen.
 * [nextChange] is when something on it changes next (a phase or event starts or ends, the minutes left, 21:00, midnight).
 * Nothing here is ever saved: it is read from the phone's calendars each time it is drawn.
 */
data class Agenda(
    val access: Boolean,
    val now: Long,
    val day: LocalDate,
    val tomorrow: Boolean,
    val dayStart: Long,
    val birthdays: Int?,
    val allDay: List<String>?,
    val phases: Boolean,
    val phase: PhaseNow?,
    val events: List<Ev>?,
    val endedToday: Int,
    val nextChange: Long,
)

/** From this hour the agenda shows tomorrow. */
const val EVENING = 21

private const val DAY = 86_400_000L
// Google Calendar's colours, for the sample day.
private const val BLUE = 0xFF039BE5.toInt()
private const val GREEN = 0xFF33B679.toInt()
private const val ORANGE = 0xFFF4511E.toInt()
private const val MIN = 60_000L
private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun hm(t: Long): String = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(HM)

/** "25 min", "1 h 10", "2 h". */
fun durText(c: Context, ms: Long): String {
    val m = ((ms + MIN - 1) / MIN).coerceAtLeast(1)
    return when {
        m < 60 -> c.getString(R.string.ritmo_min, m.toInt())
        m % 60 == 0L -> c.getString(R.string.ritmo_hours, (m / 60).toInt())
        else -> c.getString(R.string.ritmo_hours_min, (m / 60).toInt(), (m % 60).toInt())
    }
}

/** "25 min left", "ancora 25 min". */
fun leftText(c: Context, ms: Long) = c.getString(R.string.ritmo_left, durText(c, ms))

/** "venerdì 11 dicembre" or "Friday, December 11": the day without the year, for beside "Today" / "Tomorrow". */
fun shortDateText(c: Context, d: LocalDate): String {
    val locale = c.resources.configuration.locales[0]
    return d.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale))
}

/** "Today" or "Tomorrow", the title above the agenda, with a sun or a moon beside it. */
fun dayTitle(c: Context, a: Agenda): String = c.getString(if (a.tomorrow) R.string.ritmo_tomorrow else R.string.ritmo_today)
fun dayIcon(a: Agenda): Int = if (a.tomorrow) R.drawable.ritmo_ic_moon else R.drawable.ritmo_ic_sun

/** "+3 more events". */
fun moreText(c: Context, n: Int): String = c.resources.getQuantityString(R.plurals.ritmo_more_events, n, n)

/** The second line of the phase tile when no phase is running: "Next phase · in 40 min", in the evening "in 9 h 40", or nothing. */
fun phaseSecondLine(c: Context, a: Agenda): String {
    val p = a.phase ?: return ""
    return when {
        a.tomorrow -> c.getString(R.string.ritmo_in, durText(c, p.start - a.now))
        p.current -> ""
        else -> c.getString(R.string.ritmo_next_phase_in, durText(c, p.start - a.now))
    }
}

/** The phase tile's title when there is no phase left. */
fun noPhaseText(c: Context, a: Agenda): String = c.getString(if (a.tomorrow) R.string.ritmo_no_phase_tomorrow else R.string.ritmo_day_over)

/** "No events today", "No more events today" once some have ended, or in the evening "No events tomorrow". */
fun noEventsText(c: Context, a: Agenda): String = c.getString(
    when {
        a.tomorrow -> R.string.ritmo_no_events_tomorrow
        a.endedToday > 0 -> R.string.ritmo_no_more_events
        else -> R.string.ritmo_no_events
    },
)

/** The time beside an event: "now" while it runs, 00:00 when it began the day before. */
fun eventTime(c: Context, e: Ev, a: Agenda): String = when {
    e.start <= a.now && a.now < e.end -> c.getString(R.string.ritmo_now)
    e.start < a.dayStart -> "00:00"
    else -> hm(e.start)
}

object AgendaBuilder {
    fun build(c: Context, now: Long = System.currentTimeMillis()): Agenda {
        val zone = ZoneId.systemDefault()
        val local = Instant.ofEpochMilli(now).atZone(zone)
        // In the evening the day is over: show tomorrow.
        val tomorrow = local.hour >= EVENING
        val day: LocalDate = local.toLocalDate().let { if (tomorrow) it.plusDays(1) else it }
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val evening = local.toLocalDate().atTime(EVENING, 0).atZone(zone).toInstant().toEpochMilli()
        val p = SettingsStore.load(c)
        // Nothing is read while the agenda is turned off, even if the permission was given earlier (or to an older version).
        if (!p.enabled || !CalendarSource.granted(c)) return Agenda(false, now, day, tomorrow, dayStart, null, null, false, null, null, 0, if (tomorrow) dayStart else evening)

        val cals = CalendarSource.calendars(c)
        val r = SettingsStore.resolve(p, cals)
        val wanted = r.events + r.allDay + setOfNotNull(r.phase, r.birthday?.takeIf { it >= 0 })
        // All-day events are stored at UTC midnight: a day either side catches them in any time zone.
        val all = CalendarSource.instances(c, dayStart - DAY, dayEnd + DAY, wanted).filter { !it.skipped }
        fun onDay(i: Inst): Boolean {
            val b = Instant.ofEpochMilli(i.begin).atZone(ZoneOffset.UTC).toLocalDate()
            val e = Instant.ofEpochMilli(i.end).atZone(ZoneOffset.UTC).toLocalDate().let { if (it <= b) b.plusDays(1) else it }
            return !day.isBefore(b) && day.isBefore(e)
        }
        val allDayOnDay = all.filter { it.allDay && onDay(it) }
        val timed = all.filter { !it.allDay && it.begin < dayEnd && it.end > dayStart }

        val birthdays = when (r.birthday) {
            null -> null
            CONTACTS -> ContactsSource.birthdays(c, day)
            else -> allDayOnDay.count { it.calId == r.birthday }
        }
        val allDay = if (r.allDay.isEmpty()) null else allDayOnDay.filter { it.calId in r.allDay }.map { it.title }.distinct()

        val phases = if (r.phase != null) timed.filter { it.calId == r.phase }.sortedBy { it.begin } else emptyList()
        val cur = phases.lastOrNull { it.begin <= now && now < it.end }
        val next = phases.firstOrNull { it.begin > now }
        val phase = cur?.let { PhaseNow(it.title, it.begin, it.end, true) } ?: next?.let { PhaseNow(it.title, it.begin, it.end, false) }

        val dayEvents = timed.filter { it.calId in r.events }.distinctBy { it.title to it.begin }.sortedBy { it.begin }
        val ended = dayEvents.count { it.end <= now }
        val events = if (r.events.isEmpty()) null else dayEvents.filter { p.showPast || it.end > now }.map { Ev(it.title, it.begin, it.end, it.color) }

        // The next moment something on the widget changes.
        val marks = buildList {
            add(dayEnd)
            if (!tomorrow) add(evening)
            phases.forEach { add(it.begin); add(it.end) }
            dayEvents.forEach { add(it.begin); add(it.end) }
            // While a phase runs, the time left counts down: every 5 minutes, then every minute in its last quarter of an hour.
            cur?.let { add(now + if (it.end - now <= 15 * MIN) MIN else 5 * MIN) }
            // "in X" before the next phase.
            if (cur == null && next != null) add(now + 5 * MIN)
        }
        val nextChange = marks.filter { it > now }.minOrNull() ?: dayEnd
        return Agenda(true, now, day, tomorrow, dayStart, birthdays, allDay, r.phase != null, phase, events, ended, nextChange)
    }

    /**
     * A made-up day, the same every time, in the phone's language: for the widget picker's preview, the one on the settings page,
     * and the prototype. Each section is there only when asked for; [colors] are the event calendars' colours, if any are chosen.
     */
    fun sample(
        c: Context,
        birthdays: Boolean = true, allDay: Boolean = true, phases: Boolean = true, events: Boolean = true,
        showPast: Boolean = false, colors: List<Int> = emptyList(),
    ): Agenda {
        val zone = ZoneId.systemDefault()
        val d = LocalDate.now(zone)
        fun at(h: Int, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        val t = at(13, 35)
        val pal = colors.ifEmpty { listOf(GREEN, BLUE, ORANGE) }
        fun col(i: Int) = pal[i % pal.size]
        val names = c.resources.getStringArray(R.array.ritmo_sample_events)
        val times = listOf(at(7, 30) to at(8, 30), at(15) to at(15, 30), at(17, 30) to at(18), at(18, 30) to at(20, 15), at(20, 45) to at(23))
        val cols = listOf(2, 0, 1, 2, 1)
        val day = names.indices.map { Ev(names[it], times[it].first, times[it].second, col(cols[it])) }
        return Agenda(
            true, t, d, false, at(0),
            if (birthdays) 2 else null,
            if (allDay) c.resources.getStringArray(R.array.ritmo_sample_all_day).toList() else null,
            phases, if (phases) PhaseNow(c.getString(R.string.ritmo_sample_phase), at(13), at(14), true) else null,
            if (events) day.filter { showPast || it.end > t } else null,
            1, at(13, 40),
        )
    }

    /** The sample day with only the sections chosen in [p], as the settings page previews it. */
    fun sampleFor(c: Context, p: Prefs, cals: List<Cal>): Agenda {
        val r = SettingsStore.resolve(p, cals)
        return sample(
            c, birthdays = r.birthday != null, allDay = r.allDay.isNotEmpty(), phases = r.phase != null, events = r.events.isNotEmpty(),
            showPast = p.showPast, colors = cals.filter { it.id in r.events }.map { it.color },
        )
    }
}
