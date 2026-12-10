package com.polso.app

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The agenda's place in Polso's screens: its card on Today and whether it is on (for Settings).
 * The app module fills it in from :feature:ritmo, so this module never depends on the agenda, and the agenda never on the coach.
 */
open class AgendaSlot {
    /** Whether the agenda is turned on. Read again each time Today or Settings is back on top. */
    open fun isOn(context: Context): Boolean = false

    /** Today's agenda card, on [container] (the colour of Polso's other cards). */
    @Composable open fun Card(container: Color) {}

    /**
     * Today's agenda in words for the coach, or null: only when the agenda and "Coach can read my agenda" are both on.
     * Built for one request and never saved. Reads the calendars: call it off the main thread.
     */
    open fun forCoach(context: Context): String? = null

    companion object {
        /** The agenda for code outside the screens (the coach, the morning note): the app sets it when it starts. */
        @Volatile var installed: AgendaSlot = AgendaSlot()
    }
}

/** The agenda the screens below show. Without one (for example in a test), the agenda is simply off. */
val LocalAgenda = staticCompositionLocalOf { AgendaSlot() }
