package com.polso.app

import com.polso.ui.*

import androidx.core.net.toUri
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

/** Settings › Garmin: your own Personal API key, and one "Check connection" button. */
@Composable
fun GarminScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    val hasKey = remember(version) { Garmin.hasKey(context) }
    var key by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var check by remember { mutableStateOf<List<String>?>(null) }

    fun runCheck() {
        checking = true; check = null
        scope.launch { check = ConnectionCheck.garmin(context); checking = false; version++ }
    }

    SubPage("Garmin", onBack) {
        item { Hint("Reads your runs and other workouts straight from Garmin, with heart rate, cadence and training effect: everything since January 2025 the first time, then what's new. " +
            "It uses your own Garmin Personal API key, so nothing goes through a Polso server.") }

        item { GroupLabel("1. Your key") }
        item {
            ListGroup {
                Column(Modifier.padding(16.dp)) {
                    Text("On Garmin Connect in a browser, open your account settings, find Personal API, create a key and copy it. Pick the longest life it offers.",
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                    TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Garmin.KEY_PAGE.toUri())) } },
                        contentPadding = PaddingValues(0.dp)) { Text("Open Garmin Connect settings") }
                    OutlinedTextField(key, { key = it }, label = { Text(if (hasKey) "API key (saved, paste to change)" else "API key") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
                    FilledTonalButton(onClick = { Garmin.setKey(context, key); key = ""; version++; runCheck() },
                        enabled = key.isNotBlank(), modifier = Modifier.padding(top = 8.dp)) { Text("Save and connect") }
                }
            }
        }
        item { Hint("The key is locked in this phone's Keystore and is only ever sent to Garmin.") }

        if (hasKey) {
            item { GroupLabel("2. Connection") }
            item {
                val all = remember(version) { GarminStore.load(context) }
                val runs = remember(version) { GarminStore.runs(all).size }
                val detail = remember(version) { GarminDetailStore.count(context) }
                ConnectionStatus(
                    saved = if (all.isNotEmpty()) "$runs run${if (runs == 1) "" else "s"} and ${all.size - runs} other workouts saved on this phone, " +
                        "with km splits for $detail. Your name and where you ran are left out." else null,
                    lastOk = remember(version) { GarminSync.lastOk(context) },
                    lastError = remember(version) { GarminSync.lastError(context) },
                    checking = checking, result = check, onCheck = ::runCheck,
                )
            }
            item {
                TextButton(onClick = { Garmin.remove(context); check = null; version++ }) { Text("Remove Garmin from Polso", color = BadColor) }
            }
        }
    }
}
