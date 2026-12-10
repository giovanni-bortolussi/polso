package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.stringResource

import com.polso.ui.*

import androidx.core.net.toUri
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Settings › WHOOP: your own WHOOP app's ID and secret, sign in once, and one "Check connection" button. */
@Composable
fun WhoopScreen(signInNote: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    val hasApp = remember(version) { Whoop.hasApp(context) }
    val signedIn = remember(version, signInNote) { Whoop.signedIn(context) }
    var id by remember { mutableStateOf(Whoop.clientId(context)) }
    val secretField = rememberTextFieldState()
    val secret = secretField.text.toString()
    var checking by remember { mutableStateOf(false) }
    var check by remember { mutableStateOf<List<String>?>(null) }
    var copied by remember { mutableStateOf(false) }

    SubPage("WHOOP", onBack) {
        item { Hint(stringResource(R.string.whoop_hint)) }

        item { GroupLabel(stringResource(R.string.whoop_step_app)) }
        item {
            ListGroup {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.whoop_app_help),
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Whoop.REDIRECT, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(res.getString(R.string.whoop_redirect), Whoop.REDIRECT))
                            copied = true
                        }) { Text(stringResource(if (copied) R.string.common_copied else R.string.common_copy)) }
                    }
                    TextButton(onClick = { quietly { context.startActivity(Intent(Intent.ACTION_VIEW, Whoop.DEV_SITE.toUri())) } },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(stringResource(R.string.whoop_open)) }
                    val idOk = id.isBlank() || Whoop.looksLikeId(id)
                    OutlinedTextField(id, { id = it }, label = { Text("Client ID") }, singleLine = true, isError = !idOk,
                        supportingText = if (idOk) null else ({ Text(stringResource(R.string.whoop_bad_id)) }),
                        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
                    OutlinedSecureTextField(secretField, label = { Text(stringResource(if (Whoop.hasSecret(context)) R.string.whoop_secret_saved else R.string.whoop_secret)) },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = MaterialTheme.shapes.medium)
                    FilledTonalButton(onClick = { Whoop.setApp(context, id, secret); secretField.clearText(); version++ },
                        enabled = Whoop.looksLikeId(id) && (secret.isNotBlank() || Whoop.hasSecret(context)),
                        modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.f_save)) }
                }
            }
        }
        item { Hint(stringResource(R.string.whoop_secret_locked)) }

        item { GroupLabel(stringResource(R.string.whoop_step_sign)) }
        item {
            ListGroup {
                Column(Modifier.padding(16.dp)) {
                    Text(when {
                        signedIn -> stringResource(R.string.whoop_signed)
                        !hasApp -> stringResource(R.string.whoop_save_first)
                        else -> stringResource(R.string.whoop_opens)
                    }, style = MaterialTheme.typography.bodyMedium)
                    signInNote?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = if (signedIn) Muted else BadColor, modifier = Modifier.padding(top = 4.dp)) }
                    Row(Modifier.padding(top = 8.dp)) {
                        Button(onClick = { quietly { context.startActivity(Intent(Intent.ACTION_VIEW, Whoop.signInUrl(context))) } }, enabled = hasApp) {
                            Text(stringResource(if (signedIn) R.string.whoop_sign_again else R.string.whoop_sign_in))
                        }
                        if (signedIn) TextButton(onClick = { Whoop.signOut(context); version++ }) { Text(stringResource(R.string.whoop_sign_out), color = BadColor) }
                    }
                }
            }
        }

        if (hasApp) {
            item { GroupLabel(stringResource(R.string.conn_step_conn_3)) }
            item {
                val d = remember(version, signInNote) { WhoopStore.load(context) }
                ConnectionStatus(
                    saved = if (d.nights > 0) stringResource(R.string.whoop_saved, d.nights, d.cycles.size, d.workouts.size) else null,
                    lastOk = remember(version, signInNote) { WhoopSync.lastOk(context) },
                    lastError = remember(version, signInNote) { WhoopSync.lastError(context) },
                    checking = checking, result = check,
                    onCheck = { checking = true; check = null; scope.launch { check = ConnectionCheck.whoop(context); checking = false; version++ } },
                )
            }
        }

        if (hasApp) item {
            TextButton(onClick = { Whoop.signOut(context, app = true); id = ""; check = null; version++ }) { Text(stringResource(R.string.whoop_remove), color = BadColor) }
        }
    }
}
