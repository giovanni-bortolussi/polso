package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.pluralStringResource

import androidx.compose.ui.res.stringResource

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
        if (!Whoop.hasApp(c)) return listOf(c.getString(R.string.conn_whoop_no_app))
        if (!Whoop.signedIn(c)) return listOf(c.getString(R.string.conn_whoop_no_sign))
        val problems = mutableListOf<String>()
        // A fresh read from WHOOP: this also renews the sign-in when it has expired.
        WhoopSync.maybe(c, force = true)?.let { problems += c.getString(R.string.conn_whoop_read_failed, it) }
        val d = WhoopStore.load(c)
        if (problems.isEmpty() && d.nights == 0) problems += c.getString(R.string.conn_whoop_no_nights)
        return problems
    }

    suspend fun garmin(c: Context): List<String> {
        if (!Garmin.hasKey(c)) return listOf(c.getString(R.string.conn_garmin_no_key))
        val t = runCatching { Garmin.test(c) }.getOrElse { return listOf(it.message ?: c.getString(R.string.conn_garmin_no_answer)) }
        if (!t.ok) return listOf(t.lines.lastOrNull()?.second ?: c.getString(R.string.conn_garmin_refused))
        val problems = mutableListOf<String>()
        if (t.lines.any { it.first == "Activities" && it.second == c.getString(R.string.gerr_acts_none) }) problems += c.getString(R.string.conn_garmin_no_acts)
        GarminSync.maybe(c, force = true)?.let { problems += c.getString(R.string.conn_garmin_save_failed, it) }
        // Run detail (km splits, heart rate along the run) is an unpublished part of Garmin's API: say so plainly if it fails.
        if (GarminStore.runs(GarminStore.load(c)).isNotEmpty()) {
            val probe = runCatching { GarminDetailSync.probe(c) }.getOrElse { listOf("Samples" to (it.message ?: c.getString(R.string.conn_no_answer))) }
            probe.firstOrNull { it.first == "Samples" && it.second != "Garmin answered." }?.let {
                problems += c.getString(R.string.conn_detail_failed, it.second.trimEnd('.'))
            }
        }
        return problems
    }
}

private val whenFmt: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())

/** The connection card: what is saved, when it last updated (or what failed), and the one Check button with its answer. */
@Composable
fun ConnectionStatus(saved: String?, lastOk: Long, lastError: String?, checking: Boolean, result: List<String>?, onCheck: () -> Unit) {
    ListGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            saved?.let { Text(it, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp) }
            Text(when {
                checking -> stringResource(R.string.conn_checking)
                lastError != null && result == null -> stringResource(R.string.conn_last_failed)
                lastOk > 0 -> stringResource(R.string.conn_updated, Instant.ofEpochMilli(lastOk).atZone(ZoneId.systemDefault()).format(whenFmt))
                else -> stringResource(R.string.conn_not_updated)
            }, style = MaterialTheme.typography.labelMedium, color = if (lastError != null && result == null && !checking) BadColor else Muted)
            FilledTonalButton(onClick = onCheck, enabled = !checking, modifier = Modifier.padding(top = 6.dp)) { Text(stringResource(if (checking) R.string.conn_checking else R.string.conn_check)) }
        }
        result?.let { problems ->
            RowDivider()
            if (problems.isEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(CheckIcon, contentDescription = null, tint = GoodColor, modifier = Modifier.size(18.dp).padding(end = 0.dp))
                Text("  " + stringResource(R.string.conn_all_good), style = MaterialTheme.typography.bodyMedium)
            } else Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(pluralStringResource(R.plurals.problems, problems.size, problems.size), style = MaterialTheme.typography.labelMedium, color = BadColor)
                problems.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp) }
            }
        }
    }
}
