package com.polso.app

import com.polso.ui.*

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.polso.core.Weather
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings › Weather: on or off, the home city, and what leaves the phone. */
@Composable
fun WeatherScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(WeatherSettings.on(context)) }
    var home by remember { mutableStateOf(WeatherSettings.home(context)) }
    var version by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Weather.Place>>(emptyList()) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val counts = remember(version) {
        val runs = GarminStore.load(context)
        val withPlace = runs.count { it.has(GarminStore.LAT) }
        val withWx = WeatherStore.runs(context).size
        Triple(runs.size, withPlace, withWx)
    }

    fun search() {
        if (query.isBlank() || busy) return
        busy = true; note = null
        scope.launch {
            try {
                found = withContext(Dispatchers.IO) { WeatherSync.search(query) }
                if (found.isEmpty()) note = "No city found with that name."
            } catch (e: Exception) {
                note = "Couldn't reach the weather service. Try again in a moment."
            }
            busy = false
        }
    }

    SubPage("Weather", onBack) {
        item {
            ListGroup {
                ToggleRow("Weather on runs", "Temperature, humidity and wind for past runs, the forecast for planned ones", on) { v ->
                    on = v; WeatherSettings.setOn(context, v)
                    if (v) scope.launch { WeatherSync.maybe(context, force = true); version++ }
                }
                RowDivider()
                ListRow("Home city", value = home?.name ?: "Not set", onClick = { editing = !editing; found = emptyList(); note = null })
                if (editing) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                    OutlinedTextField(query, { query = it }, label = { Text("City") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }))
                    FilledTonalButton(onClick = { search() }, enabled = !busy && query.isNotBlank(), modifier = Modifier.padding(top = 8.dp)) { Text(if (busy) "Looking…" else "Find") }
                    note?.let { Text(it, color = Muted, modifier = Modifier.padding(top = 8.dp)) }
                }
                if (editing) found.forEach { p ->
                    RowDivider()
                    ListRow(p.name, p.detail, onClick = {
                        WeatherSettings.setHome(context, p.name, p.lat, p.lon)
                        home = WeatherSettings.home(context); editing = false; found = emptyList(); query = ""
                        scope.launch { WeatherSync.maybe(context, force = true); version++ }
                    })
                }
                RowDivider()
                val (all, placed, wx) = counts
                ListRow("Weather at past runs", when {
                    all == 0 -> "No Garmin activities yet"
                    placed == 0 -> "Waiting for Garmin to send the start places"
                    else -> "$wx of $all activities have it" + (if (all > placed) " · ${all - placed} had no GPS start" else "")
                })
            }
        }
        item { Hint("Nights and planned runs use your home city. Past runs use where they really started.") }
        WeatherSync.lastError?.let { e -> item { Hint("Last try: $e") } }
        item { GroupLabel("Your privacy") }
        item {
            ListGroup {
                ListRow("Rounded place", "Polso rounds where a run started to about 10 km. The exact spot is never saved.")
                RowDivider()
                ListRow("What is sent", "Only that rounded place and a date go to Open-Meteo, a free weather service. No name, no account, no health data.")
                RowDivider()
                ListRow("Where it is kept", "The weather is kept on this phone, encrypted, with the rest of your data.")
            }
        }
    }
}
