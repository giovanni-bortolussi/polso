package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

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
    val res = androidx.compose.ui.platform.LocalResources.current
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
                if (found.isEmpty()) note = res.getString(R.string.wx_no_city)
            } catch (e: Exception) {
                note = res.getString(R.string.wx_unreachable)
            }
            busy = false
        }
    }

    SubPage(stringResource(R.string.settings_weather), onBack) {
        item {
            ListGroup {
                ToggleRow(stringResource(R.string.wx_on_runs), stringResource(R.string.wx_on_runs_sub), on) { v ->
                    on = v; WeatherSettings.setOn(context, v)
                    if (v) scope.launch { WeatherSync.maybe(context, force = true); version++ }
                }
                RowDivider()
                ListRow(stringResource(R.string.wx_home), value = home?.name ?: stringResource(R.string.common_not_set), onClick = { editing = !editing; found = emptyList(); note = null })
                if (editing) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                    OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.wx_city)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }))
                    FilledTonalButton(onClick = { search() }, enabled = !busy && query.isNotBlank(), modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(if (busy) R.string.wx_looking else R.string.wx_find)) }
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
                ListRow(stringResource(R.string.wx_past), when {
                    all == 0 -> stringResource(R.string.wx_no_acts)
                    placed == 0 -> stringResource(R.string.wx_waiting)
                    else -> stringResource(R.string.wx_have, wx, all) + (if (all > placed) pluralStringResource(R.plurals.wx_no_gps, all - placed, all - placed) else "")
                })
            }
        }
        item { Hint(stringResource(R.string.wx_hint)) }
        WeatherSync.lastError?.let { e -> item { Hint(stringResource(R.string.wx_last_try, e)) } }
        item { GroupLabel(stringResource(R.string.wx_privacy)) }
        item {
            ListGroup {
                ListRow(stringResource(R.string.wx_rounded), stringResource(R.string.wx_rounded_sub))
                RowDivider()
                ListRow(stringResource(R.string.wx_sent), stringResource(R.string.wx_sent_sub))
                RowDivider()
                ListRow(stringResource(R.string.wx_kept), stringResource(R.string.wx_kept_sub))
            }
        }
    }
}
