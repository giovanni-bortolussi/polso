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
    /** Whether this build has the agenda at all (releases leave it out while it is a prototype). */
    open fun isAvailable(context: Context): Boolean = false

    /** Whether the agenda is turned on. Read again each time Today or Settings is back on top. */
    open fun isOn(context: Context): Boolean = false

    /** Today's agenda card, on [container] (the colour of Polso's other cards). */
    @Composable open fun Card(container: Color) {}
}

/** The agenda the screens below show. Without one (for example in a test), the agenda is simply off. */
val LocalAgenda = staticCompositionLocalOf { AgendaSlot() }
