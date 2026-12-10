package com.polso.app

import com.polso.ui.quietly

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.polso.ritmo.AgendaCard
import com.polso.ritmo.AgendaSource
import com.polso.ritmo.SettingsStore
import com.polso.ritmo.calendarIntent
import com.polso.ui.LocalPageOnTop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Ritmo's agenda in Polso's screens: the app joins the two features here, so neither depends on the other. */
object RitmoAgenda : AgendaSlot() {
    override fun isOn(context: Context) = SettingsStore.load(context).enabled

    @Composable override fun Card(container: Color) {
        val context = LocalContext.current
        // Read again, off the main thread, each time the page is back on top (after Settings › Agenda, or another app).
        val onTop = LocalPageOnTop.current
        var agenda by remember { mutableStateOf(AgendaSource.sampleNow(context)) }
        LaunchedEffect(onTop) { agenda = withContext(Dispatchers.IO) { AgendaSource.today(context) } }
        // No card while the agenda is off or the calendars can't be read (Settings › Agenda says why).
        val a = agenda?.takeIf { it.access } ?: return
        AgendaCard(a, container, onOpen = { quietly { context.startActivity(calendarIntent(a.now)) } })
    }

    override fun forCoach(context: Context): String? = AgendaSource.forCoach(context)
}
