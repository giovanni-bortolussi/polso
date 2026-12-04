package com.polso.app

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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Settings › WHOOP: your own WHOOP app's ID and secret, sign in once, and a test read. */
@Composable
fun WhoopScreen(signInNote: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    val hasApp = remember(version) { Whoop.hasApp(context) }
    val signedIn = remember(version, signInNote) { Whoop.signedIn(context) }
    var id by remember { mutableStateOf(Whoop.clientId(context)) }
    var secret by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    SubPage("WHOOP", onBack) {
        item { Hint("Reads your nights (sleep stages, HRV, recovery) and your day strain straight from WHOOP: the last 9 months the first time, then what's new. " +
            "It uses your own WHOOP developer app, so nothing goes through a Polso server.") }

        item { GroupLabel("1. Your WHOOP app") }
        item {
            ListGroup {
                Column(Modifier.padding(16.dp)) {
                    Text("On the WHOOP developer site, create an app, tick every \"read\" box and \"offline\", and add this redirect URL exactly:",
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Whoop.REDIRECT, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Redirect URL", Whoop.REDIRECT))
                            copied = true
                        }) { Text(if (copied) "Copied" else "Copy") }
                    }
                    TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Whoop.DEV_SITE))) } },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Open the WHOOP developer site") }
                    val idOk = id.isBlank() || Whoop.looksLikeId(id)
                    OutlinedTextField(id, { id = it }, label = { Text("Client ID") }, singleLine = true, isError = !idOk,
                        supportingText = if (idOk) null else ({ Text("That doesn't look like a WHOOP Client ID (8-4-4-4-12 letters and digits). Clear the field and paste it again.") }),
                        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
                    OutlinedTextField(secret, { secret = it }, label = { Text(if (Whoop.hasSecret(context)) "Client secret (saved, paste to change)" else "Client secret") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = MaterialTheme.shapes.medium)
                    FilledTonalButton(onClick = { Whoop.setApp(context, id, secret); secret = ""; version++ },
                        enabled = Whoop.looksLikeId(id) && (secret.isNotBlank() || Whoop.hasSecret(context)),
                        modifier = Modifier.padding(top = 8.dp)) { Text("Save") }
                }
            }
        }
        item { Hint("The secret is locked in this phone's Keystore and is only ever sent to WHOOP.") }

        item { GroupLabel("2. Sign in") }
        item {
            ListGroup {
                Column(Modifier.padding(16.dp)) {
                    Text(when {
                        signedIn -> "Signed in to WHOOP."
                        !hasApp -> "Save your app's ID and secret first."
                        else -> "Opens WHOOP in the browser once. After that Polso stays signed in."
                    }, style = MaterialTheme.typography.bodyMedium)
                    signInNote?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = if (signedIn) Muted else BadColor, modifier = Modifier.padding(top = 4.dp)) }
                    Row(Modifier.padding(top = 8.dp)) {
                        Button(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Whoop.signInUrl(context))) } }, enabled = hasApp) {
                            Text(if (signedIn) "Sign in again" else "Sign in with WHOOP")
                        }
                        if (signedIn) TextButton(onClick = { Whoop.signOut(context); version++ }) { Text("Sign out", color = BadColor) }
                    }
                }
            }
        }

        if (signedIn || WhoopStore.load(context).sleeps.isNotEmpty()) {
            item { GroupLabel("3. Saved on this phone") }
            item {
                val d = remember(version, signInNote) { WhoopStore.load(context) }
                val last = remember(version, signInNote) { WhoopSync.lastOk(context) }
                val err = remember(version, signInNote) { WhoopSync.lastError(context) }
                val latest = remember(version, signInNote) { Whoop.latest(context) }
                ListGroup {
                    Column(Modifier.padding(16.dp)) {
                        Text("${d.nights} nights, ${d.cycles.size} days and ${d.workouts.size} workouts, encrypted on this phone.",
                            style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
                        Text(when {
                            syncing -> "Updating from WHOOP…"
                            err != null -> "Last update failed: $err"
                            last > 0 -> "Updated " + java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault())
                                .format(java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm", java.util.Locale.ENGLISH)) +
                                ". Polso updates when you open it and before the morning note."
                            else -> "Not updated yet."
                        }, style = MaterialTheme.typography.labelMedium, color = if (err != null && !syncing) BadColor else Muted, modifier = Modifier.padding(top = 4.dp))
                        if (signedIn) FilledTonalButton(onClick = {
                            syncing = true
                            scope.launch { WhoopSync.maybe(context, force = true); syncing = false; version++ }
                        }, enabled = !syncing, modifier = Modifier.padding(top = 8.dp)) { Text(if (syncing) "Updating…" else "Update now") }
                    }
                    latest.forEach { c ->
                        RowDivider()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(c.title, style = MaterialTheme.typography.labelMedium, color = Muted)
                            Text(c.text, style = MaterialTheme.typography.bodyLarge, lineHeight = 21.sp)
                        }
                    }
                }
            }
        }

        if (hasApp) item {
            TextButton(onClick = { Whoop.signOut(context, app = true); id = ""; version++ }) { Text("Remove WHOOP and its saved data from Polso", color = BadColor) }
        }
    }
}
