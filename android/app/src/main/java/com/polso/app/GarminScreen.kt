package com.polso.app

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Settings › Garmin: your own Personal API key, and a test read of your latest activities. */
@Composable
fun GarminScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    val hasKey = remember(version) { Garmin.hasKey(context) }
    var key by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Garmin.Test?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<List<Pair<String, String>>?>(null) }

    fun runTest() {
        testing = true; result = null
        scope.launch {
            result = Garmin.test(context)
            // It worked: save the last 9 months (or the newest ones) right away.
            if (result?.ok == true) GarminSync.maybe(context, force = true)
            testing = false; version++
        }
    }

    SubPage("Garmin", onBack) {
        item { Hint("Reads your runs and other workouts straight from Garmin, with heart rate, cadence and training effect: the last 9 months the first time, then what's new. " +
            "It uses your own Garmin Personal API key, so nothing goes through a Polso server.") }

        item { GroupLabel("1. Your key") }
        item {
            ListGroup {
                Column(Modifier.padding(16.dp)) {
                    Text("On Garmin Connect in a browser, open your account settings, find Personal API, create a key and copy it. Pick the longest life it offers.",
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                    TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Garmin.KEY_PAGE))) } },
                        contentPadding = PaddingValues(0.dp)) { Text("Open Garmin Connect settings") }
                    OutlinedTextField(key, { key = it }, label = { Text(if (hasKey) "API key (saved, paste to change)" else "API key") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
                    FilledTonalButton(onClick = { Garmin.setKey(context, key); key = ""; version++; runTest() },
                        enabled = key.isNotBlank(), modifier = Modifier.padding(top = 8.dp)) { Text("Save and test") }
                }
            }
        }
        item { Hint("The key is locked in this phone's Keystore and is only ever sent to Garmin.") }

        if (hasKey) {
            item { GroupLabel("2. Test") }
            item {
                ListGroup {
                    Column(Modifier.padding(16.dp)) {
                        Text(when {
                            testing -> "Asking Garmin…"
                            result == null -> "Checks your key and reads your 5 latest activities."
                            result!!.ok -> "Garmin works."
                            else -> "Something went wrong."
                        }, style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { runTest() }, enabled = !testing, modifier = Modifier.padding(top = 8.dp)) { Text(if (testing) "Testing…" else "Test again") }
                    }
                    result?.lines?.forEach { (title, text) ->
                        RowDivider()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(title, style = MaterialTheme.typography.labelMedium, color = Muted)
                            Text(text, style = MaterialTheme.typography.bodyLarge, lineHeight = 21.sp,
                                color = if (result?.ok == false && title == result?.lines?.last()?.first) BadColor else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            item { GroupLabel("3. Saved on this phone") }
            item {
                val all = remember(version) { GarminStore.load(context) }
                val runs = remember(version) { GarminStore.runs(all) }
                val last = remember(version) { GarminSync.lastOk(context) }
                val err = remember(version) { GarminSync.lastError(context) }
                ListGroup {
                    Column(Modifier.padding(16.dp)) {
                        val other = all.size - runs.size
                        Text("${runs.size} run${if (runs.size == 1) "" else "s"}" + (if (other > 0) " and $other other workout${if (other == 1) "" else "s"}" else "") + ", encrypted on this phone. " +
                            "Your name and where you ran are left out.", style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                        Text(when {
                            syncing || testing -> "Updating from Garmin…"
                            err != null -> "Last update failed: $err"
                            last > 0 -> "Updated " + java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault())
                                .format(java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm", java.util.Locale.ENGLISH)) +
                                ". Polso updates when you open it and before the morning note."
                            else -> "Not updated yet."
                        }, style = MaterialTheme.typography.labelMedium, color = if (err != null && !syncing) BadColor else Muted, modifier = Modifier.padding(top = 4.dp))
                        FilledTonalButton(onClick = {
                            syncing = true
                            scope.launch { GarminSync.maybe(context, force = true); syncing = false; version++ }
                        }, enabled = !syncing && !testing, modifier = Modifier.padding(top = 8.dp)) { Text(if (syncing) "Updating…" else "Update now") }
                    }
                    all.take(3).forEach { a ->
                        RowDivider()
                        Text(Garmin.describe(a), style = MaterialTheme.typography.bodyLarge, lineHeight = 21.sp,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                }
            }
            item { GroupLabel("4. Run detail") }
            item {
                val have = remember(version, probe) { GarminDetailStore.count(context) }
                val note = remember(version, probe) { GarminDetailSync.lastNote(context) }
                ListGroup {
                    Column(Modifier.padding(16.dp)) {
                        Text("Km splits and heart rate along each run, so the coach can look inside a run. Saved for $have run${if (have == 1) "" else "s"} so far. " +
                            "Polso fetches a few more each time you open it." + (note?.let { " $it" } ?: ""), style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                        Text("Garmin has not published this part of its Personal API, so it may not work with every key. The test asks for your newest run and says what came back.",
                            style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.padding(top = 4.dp))
                        FilledTonalButton(onClick = {
                            probing = true
                            scope.launch { probe = runCatching { GarminDetailSync.probe(context) }.getOrElse { listOf("Run detail" to (it.message ?: "It did not work.")) }; probing = false }
                        }, enabled = !probing, modifier = Modifier.padding(top = 8.dp)) { Text(if (probing) "Asking Garmin…" else "Test run detail") }
                    }
                    probe?.forEach { (title, text) ->
                        RowDivider()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(title, style = MaterialTheme.typography.labelMedium, color = Muted)
                            Text(text, style = MaterialTheme.typography.bodyLarge, lineHeight = 21.sp)
                        }
                    }
                }
            }
            item {
                TextButton(onClick = { Garmin.remove(context); result = null; probe = null; version++ }) { Text("Remove Garmin from Polso", color = BadColor) }
            }
        }
    }
}
