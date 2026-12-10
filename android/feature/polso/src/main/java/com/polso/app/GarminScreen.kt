package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.pluralStringResource

import androidx.compose.ui.res.stringResource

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
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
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
    val keyField = rememberTextFieldState()
    val key = keyField.text.toString()
    var checking by remember { mutableStateOf(false) }
    var check by remember { mutableStateOf<List<String>?>(null) }

    fun runCheck() {
        checking = true; check = null
        scope.launch { check = ConnectionCheck.garmin(context); checking = false; version++ }
    }

    SubPage("Garmin", onBack) {
        item { Hint(stringResource(R.string.garmin_hint)) }

        item { GroupLabel(stringResource(R.string.garmin_step_key)) }
        item {
            ListGroup {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.garmin_key_help),
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                    TextButton(onClick = { quietly { context.startActivity(Intent(Intent.ACTION_VIEW, Garmin.KEY_PAGE.toUri())) } },
                        contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.garmin_open)) }
                    OutlinedSecureTextField(keyField, label = { Text(stringResource(if (hasKey) R.string.garmin_key_saved else R.string.garmin_key)) },
                        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
                    FilledTonalButton(onClick = { Garmin.setKey(context, key); keyField.clearText(); version++; runCheck() },
                        enabled = key.isNotBlank(), modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.garmin_save)) }
                }
            }
        }
        item { Hint(stringResource(R.string.garmin_key_locked)) }

        if (hasKey) {
            item { GroupLabel(stringResource(R.string.conn_step_conn_2)) }
            item {
                val all = remember(version) { GarminStore.load(context) }
                val runs = remember(version) { GarminStore.runs(all).size }
                val detail = remember(version) { GarminDetailStore.count(context) }
                ConnectionStatus(
                    saved = if (all.isNotEmpty()) pluralStringResource(R.plurals.garmin_saved, runs, runs, all.size - runs, detail) else null,
                    lastOk = remember(version) { GarminSync.lastOk(context) },
                    lastError = remember(version) { GarminSync.lastError(context) },
                    checking = checking, result = check, onCheck = ::runCheck,
                )
            }
            item {
                TextButton(onClick = { Garmin.remove(context); check = null; version++ }) { Text(stringResource(R.string.garmin_remove), color = BadColor) }
            }
        }
    }
}
