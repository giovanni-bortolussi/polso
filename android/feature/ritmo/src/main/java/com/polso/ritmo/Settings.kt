package com.polso.ritmo

import android.content.Context
import androidx.core.content.edit

/** Birthdays from Google Contacts, instead of a calendar. */
const val CONTACTS = -2L

/**
 * What the user chose. Nothing is picked automatically: a section of the widget shows only when a calendar is chosen for it
 * (for birthdays, a calendar or Google Contacts).
 */
data class Prefs(
    val eventCals: Set<Long> = emptySet(),
    val allDayCals: Set<Long> = emptySet(),
    val phaseCal: Long? = null,
    val birthdaySource: Long? = null,
    val showPast: Boolean = false,
    /** The agenda as a whole: off until you turn it on in Settings › Agenda (then Polso asks to read the calendars). */
    val enabled: Boolean = false,
    /** Whether the coach (Claude) may read today's agenda. Off unless you turn it on: calendars and birthdays never leave the phone otherwise. */
    val coachCanRead: Boolean = false,
    /** Demo mode and screenshots: made-up calendars and day instead of the phone's. Never set by the settings page. */
    val sample: Boolean = false,
) {
    /**
     * The one question to ask before anything from the agenda is given to the coach: its own switch is on and the agenda
     * itself is on. Turning the agenda off also stops the coach reading it, even if its switch was left on.
     */
    val coachMayRead: Boolean get() = enabled && coachCanRead
}

/** The choices, keeping only calendars that still exist; a calendar used for phases or birthdays is not also used for events. */
data class Resolved(val events: Set<Long>, val allDay: Set<Long>, val phase: Long?, val birthday: Long?)

object SettingsStore {
    private const val PREFS = "ritmo"

    fun load(c: Context): Prefs {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun ids(k: String) = p.getStringSet(k, null)?.mapNotNull { it.toLongOrNull() }?.toSet().orEmpty()
        // -1 is "none". Other negative ids are CONTACTS and the prototype's made-up calendars.
        fun id(k: String) = if (p.contains(k)) p.getLong(k, -1L).takeIf { it != -1L } else null
        return Prefs(
            eventCals = ids("eventCals"), allDayCals = ids("allDayCals"), phaseCal = id("phaseCal"),
            birthdaySource = id("birthdayCal"), showPast = p.getBoolean("past", false),
            enabled = p.getBoolean("enabled", false), coachCanRead = p.getBoolean("coach", false), sample = p.getBoolean("sample", false),
        )
    }

    fun save(c: Context, s: Prefs) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putStringSet("eventCals", s.eventCals.map { it.toString() }.toSet())
            putStringSet("allDayCals", s.allDayCals.map { it.toString() }.toSet())
            if (s.phaseCal == null) remove("phaseCal") else putLong("phaseCal", s.phaseCal)
            if (s.birthdaySource == null) remove("birthdayCal") else putLong("birthdayCal", s.birthdaySource)
            putBoolean("past", s.showPast)
            putBoolean("enabled", s.enabled)
            putBoolean("coach", s.coachCanRead)
            putBoolean("sample", s.sample)
        }
    }

    fun resolve(p: Prefs, cals: List<Cal>): Resolved {
        val known = cals.map { it.id }.toSet()
        val phase = p.phaseCal?.takeIf { it in known }
        val birthday = p.birthdaySource?.takeIf { it == CONTACTS || it in known }
        val special = setOfNotNull(phase, birthday)
        return Resolved(p.eventCals.intersect(known) - special, p.allDayCals.intersect(known) - special, phase, birthday)
    }
}
