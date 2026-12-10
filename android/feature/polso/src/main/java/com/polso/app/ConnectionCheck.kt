package com.polso.app

import com.polso.ui.*

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One "Check connection" for WHOOP and for Garmin: runs every test there is (sign-in or key, a fresh read,
 * Garmin's run detail) and returns the problems in plain words. An empty list means all good.
 */
object ConnectionCheck {
    suspend fun whoop(c: Context): List<String> {
        if (!Whoop.hasApp(c)) return listOf("Your WHOOP app's Client ID and secret aren't saved yet (step 1).")
        if (!Whoop.signedIn(c)) return listOf("Polso isn't signed in to WHOOP. Tap \"Sign in with WHOOP\" (step 2).")
        val problems = mutableListOf<String>()
        // A fresh read from WHOOP: this also renews the sign-in when it has expired.
        WhoopSync.maybe(c, force = true)?.let { problems += "Reading from WHOOP didn't work: $it" }
        val d = WhoopStore.load(c)
        if (problems.isEmpty() && d.nights == 0) problems += "WHOOP answered but sent no nights. Wear the strap tonight, or check that your WHOOP app has every \"read\" box ticked."
        return problems
    }

    suspend fun garmin(c: Context): List<String> {
        if (!Garmin.hasKey(c)) return listOf("No Garmin API key saved yet (step 1).")
        val t = runCatching { Garmin.test(c) }.getOrElse { return listOf(it.message ?: "Garmin didn't answer.") }
        if (!t.ok) return listOf(t.lines.lastOrNull()?.second ?: "Garmin didn't accept the key.")
        val problems = mutableListOf<String>()
        if (t.lines.any { it.first == "Activities" && it.second.startsWith("None") }) problems += "Garmin accepted the key but sent no activities."
        GarminSync.maybe(c, force = true)?.let { problems += "Saving your activities didn't work: $it" }
        // Run detail (km splits, heart rate along the run) is an unpublished part of Garmin's API: say so plainly if it fails.
        if (GarminStore.runs(GarminStore.load(c)).isNotEmpty()) {
            val probe = runCatching { GarminDetailSync.probe(c) }.getOrElse { listOf("Samples" to (it.message ?: "No answer.")) }
            probe.firstOrNull { it.first == "Samples" && it.second != "Garmin answered." }?.let {
                problems += "Run detail didn't come through (${it.second.trimEnd('.')}). Runs still sync, but without km splits and heart rate along the way."
            }
        }
        return problems
    }
}

private val whenFmt = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)

/** The connection card: what is saved, when it last updated (or what failed), and the one Check button with its answer. */
@Composable
fun ConnectionStatus(saved: String?, lastOk: Long, lastError: String?, checking: Boolean, result: List<String>?, onCheck: () -> Unit) {
    ListGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            saved?.let { Text(it, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp) }
            Text(when {
                checking -> "Checking…"
                lastError != null && result == null -> "Last update failed. Tap Check connection to see why."
                lastOk > 0 -> "Updated " + Instant.ofEpochMilli(lastOk).atZone(ZoneId.systemDefault()).format(whenFmt) + ". Polso updates when you open it."
                else -> "Not updated yet."
            }, style = MaterialTheme.typography.labelMedium, color = if (lastError != null && result == null && !checking) BadColor else Muted)
            FilledTonalButton(onClick = onCheck, enabled = !checking, modifier = Modifier.padding(top = 6.dp)) { Text(if (checking) "Checking…" else "Check connection") }
        }
        result?.let { problems ->
            RowDivider()
            if (problems.isEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(CheckIcon, contentDescription = null, tint = GoodColor, modifier = Modifier.size(18.dp).padding(end = 0.dp))
                Text("  All good. Connected, and the latest data came through.", style = MaterialTheme.typography.bodyMedium)
            } else Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (problems.size == 1) "One problem" else "${problems.size} problems", style = MaterialTheme.typography.labelMedium, color = BadColor)
                problems.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp) }
            }
        }
    }
}
