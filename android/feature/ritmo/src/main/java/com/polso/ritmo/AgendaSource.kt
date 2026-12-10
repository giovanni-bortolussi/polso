package com.polso.ritmo

import android.content.Context
import android.content.Intent

/**
 * Where the widget, the Today card and the settings page get the day and the calendars from.
 *
 * Prototype: always the made-up day and calendars, shaped by what is chosen in Settings › Agenda, so the new screens can be tried
 * without reading the phone. The real calendars ([AgendaBuilder.build], [CalendarSource.calendars]) are wired in the next step.
 */
object AgendaSource {
    /** Today's agenda, or null while the agenda is turned off. */
    fun today(c: Context): Agenda? {
        val p = SettingsStore.load(c)
        if (!p.enabled) return null
        return AgendaBuilder.sampleFor(c, p, calendars(c))
    }

    /** The agenda turned on with a calendar for every section, for demo mode and screenshots. */
    fun demoPrefs(c: Context): Prefs {
        val ids = calendars(c).map { it.id }
        return Prefs(eventCals = setOf(ids[0], ids[1]), allDayCals = setOf(ids[4]), phaseCal = ids[2], birthdaySource = CONTACTS, enabled = true)
    }

    /** The calendars to choose from. */
    fun calendars(c: Context): List<Cal> = CalendarSource.sample(c)

    /** Opens the app on Settings › Agenda: the app reads the "page" extra. */
    fun settingsIntent(c: Context): Intent? =
        c.packageManager.getLaunchIntentForPackage(c.packageName)?.putExtra("page", "agenda")?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
