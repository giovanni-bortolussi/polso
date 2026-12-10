package com.polso.app

import com.polso.ui.quietly

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.polso.ritmo.AgendaCard
import com.polso.ritmo.AgendaSource
import com.polso.ritmo.SettingsStore
import com.polso.ritmo.calendarIntent
import com.polso.ui.LocalPageOnTop

/** Ritmo's agenda in Polso's screens: the app joins the two features here, so neither depends on the other. */
object RitmoAgenda : AgendaSlot() {
    override fun isAvailable(context: Context) = context.resources.getBoolean(R.bool.agenda_available)
    override fun isOn(context: Context) = isAvailable(context) && SettingsStore.load(context).enabled

    @Composable override fun Card(container: Color) {
        val context = LocalContext.current
        // Read again each time the page is back on top (after Settings › Agenda).
        val onTop = LocalPageOnTop.current
        val agenda = remember(onTop) { AgendaSource.today(context) } ?: return
        AgendaCard(agenda, container, onOpen = { quietly { context.startActivity(calendarIntent(agenda.now)) } })
    }
}
