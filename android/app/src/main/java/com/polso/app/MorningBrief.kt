package com.polso.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * The morning note, written by itself. Every 15 minutes between 7:00 and 10:00 Polso looks whether last night's sleep is in
 * Health Connect (WHOOP writes it once you're up and it syncs). As soon as it is, the coach writes today's note once, the widget
 * is redrawn and a notification says so. At 10:00, with no sleep yet, the note is written anyway and says the sleep is missing.
 *
 * Gemini Nano only runs while Polso is on screen (Google's AICore refuses background use), so with Nano Polso tries it, then
 * uses Claude if a key is saved, and otherwise only tells you the note is waiting: a tap opens Coach and writes it.
 */
object MorningBrief {
    private const val PREFS = "polso_morning"
    private const val WORK = "morning_brief"
    private const val CH_NOTE = "morning_note"
    private const val CH_PLAN = "plan_updates"
    private const val ID_NOTE = 21
    private const val ID_PLAN = 22

    private val START = LocalTime.of(7, 0)
    /** From here the note is written even without last night's sleep. */
    private val SAFETY = LocalTime.of(10, 0)
    /** After this nothing happens: a note at lunchtime would only surprise. */
    private val END = LocalTime.of(12, 0)

    val BACKGROUND = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The morning note on or off (on by default once the coach is on). */
    fun on(c: Context) = p(c).getBoolean("on", true)
    fun setOn(c: Context, v: Boolean) { p(c).edit().putBoolean("on", v).apply(); schedule(c) }

    /** Notifications for the note and for plan changes (on by default; Android still asks once). */
    fun notifyOn(c: Context) = p(c).getBoolean("notify", true)
    fun setNotifyOn(c: Context, v: Boolean) = p(c).edit().putBoolean("notify", v).apply()

    /** You closed the "get your note when you wake up" card on Coach. */
    fun inviteClosed(c: Context) = p(c).getBoolean("invite_closed", false)
    fun closeInvite(c: Context) = p(c).edit().putBoolean("invite_closed", true).apply()

    private fun doneOn(c: Context) = p(c).getString("done", null)
    private fun setDone(c: Context, d: LocalDate) = p(c).edit().putString("done", d.toString()).remove("fails").apply()

    fun canNotify(c: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** True when this phone's Health Connect lets apps read in the background at all. */
    fun backgroundAvailable(client: HealthConnectClient) = runCatching {
        client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
    }.getOrDefault(false)

    suspend fun backgroundAllowed(client: HealthConnectClient) = runCatching { BACKGROUND in client.permissionController.getGrantedPermissions() }.getOrDefault(false)

    /** Checks every 15 minutes while the morning note and the coach are on; stops otherwise. Outside the morning a check ends at once. */
    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (on(c) && ClaudeSettings.coachOn(c))
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<MorningWorker>(15, TimeUnit.MINUTES).build())
        else wm.cancelUniqueWork(WORK)
    }

    /** Has a night of at least two hours that ended today arrived? A quick read, so most checks stay light. */
    private suspend fun sleptLastNight(client: HealthConnectClient, today: LocalDate): Boolean {
        val zone = ZoneId.systemDefault()
        val from = today.atStartOfDay(zone).minusHours(12).toInstant()
        val r = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(from, Instant.now())))
        return r.records.any { it.endTime.atZone(zone).toLocalDate() == today && Duration.between(it.startTime, it.endTime).toMinutes() >= 120 }
    }

    /** Has WHOOP's own API sent a night of at least two hours that ended today? */
    private fun whoopSleptLastNight(c: Context, today: LocalDate): Boolean = runCatching {
        val zone = ZoneId.systemDefault()
        WhoopStore.load(c).sleeps.any { s ->
            if (s.optBoolean("nap")) return@any false
            val start = Instant.parse(s.optString("start")); val end = Instant.parse(s.optString("end"))
            end.atZone(zone).toLocalDate() == today && Duration.between(start, end).toMinutes() >= 120
        }
    }.getOrDefault(false)

    /** One look, from the background worker. */
    suspend fun check(c: Context) {
        if (!on(c) || !ClaudeSettings.coachOn(c)) return
        val now = LocalTime.now()
        val today = LocalDate.now()
        if (now.isBefore(START) || !now.isBefore(END)) return
        if (doneOn(c) == today.toString()) return
        // You already got today's note yourself: nothing to do today.
        if (CoachStore.day(c, today).note != null) { setDone(c, today); return }
        // The app is writing a note right now.
        if (CoachJobs.noteBusy.value) return

        // Fetch last night from WHOOP too: it has the sleep stages and HRV the note can use.
        runCatching { WhoopSync.maybe(c) }
        // And yesterday's run from Garmin.
        runCatching { GarminSync.maybe(c) }

        val late = !now.isBefore(SAFETY)
        val client = if (HealthConnectClient.getSdkStatus(c) == HealthConnectClient.SDK_AVAILABLE) HealthConnectClient.getOrCreate(c) else null
        val canRead = client != null && backgroundAllowed(client)
        val slept = (canRead && runCatching { sleptLastNight(client!!, today) }.getOrDefault(false)) || whoopSleptLastNight(c, today)
        if (!slept && !late) return

        if (!canRead) {
            // Health Connect won't let Polso read while it's closed: all it can do is remind you.
            tapToGet(c, "Your morning note is waiting", "Tap and the coach writes today's note.")
            setDone(c, today); return
        }
        val days = WhoopMerge.apply(GarminMerge.apply(HealthData.load(client!!), GarminStore.load(c)), WhoopStore.load(c))
        val hint = if (slept) null else "Last night's sleep has not arrived from the watch yet (it is ${now.format(DateTimeFormatter.ofPattern("HH:mm"))}). " +
            "Say so briefly in \"today\", and give advice from the other data."

        val nanoChosen = ClaudeSettings.nano(c)
        val plansBefore = PlanStore.all(c).filter { it.source == PlanSource.COACH }.map { it.id }.toSet()
        val proposalsBefore = PlanStore.proposals(c).map { it.id }.toSet()
        var note: CoachNote? = null
        var error: String? = null
        CoachJobs.noteBusy.value = true
        try {
            // Nano first, in case Google ever lets it run in the background; then Claude if there's a key.
            if (nanoChosen) note = runCatching { Coach.note(c, days, today, nano = true, hint = hint) }.getOrNull()
            if (note == null && (!nanoChosen || ClaudeSettings.hasKey(c))) {
                try { note = Coach.note(c, days, today, nano = false, hint = hint) } catch (e: Exception) { error = Claude.explain(e, c) }
            }
            note?.let { n -> CoachStore.put(c, CoachStore.day(c, today).copy(note = n)) }
        } finally {
            CoachJobs.noteBusy.value = false
        }

        if (note == null) {
            if (error == null) {
                // Gemini Nano, no Claude key: say the night is in; a tap writes the note on screen.
                tapToGet(c, "Your morning note is waiting", if (slept) "Last night's sleep is in. Tap and Gemini Nano writes today's note."
                    else "Tap and Gemini Nano writes today's note.")
                setDone(c, today)
            } else {
                // Claude failed (no internet, no credit…). Try again in 15 minutes; after three tries, say so and stop.
                val fails = p(c).getInt("fails", 0) + 1
                p(c).edit().putInt("fails", fails).apply()
                if (fails >= 3 || !now.plusMinutes(15).isBefore(END)) {
                    tapToGet(c, "Today's note couldn't be written", "$error Tap to try again.")
                    setDone(c, today)
                }
            }
            WidgetData.refresh(c, days, today)
            return
        }
        setDone(c, today)
        CoachJobs.version.value++
        WidgetData.refresh(c, days, today)
        notifyNote(c, note)

        // The note may have planned the coming days, or proposed a change: say that too.
        val newPlans = PlanStore.all(c).filter { it.source == PlanSource.COACH && it.id !in plansBefore && it.status == PlanStatus.PLANNED }.sortedBy { it.date }
        val newProposal = PlanStore.proposals(c).any { it.id !in proposalsBefore && it.status == "pending" }
        if (newProposal) notifyPlan(c, "Your coach suggests a change to your plan", "Open Coach to keep yours or use the new one.")
        else if (newPlans.isNotEmpty()) notifyPlan(c, "Your coach planned the coming days",
            newPlans.joinToString("\n") { "${it.date.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH))}: ${it.title}" + (it.km?.let { k -> " · ${kmText(k)}" } ?: "") })
    }

    /* ---------------- notifications ---------------- */

    private fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_NOTE, "Morning note", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When the coach has written today's note"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(CH_PLAN, "Plan changes", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "When the coach plans your coming days or suggests a change"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
    }

    /** Opens Coach on today. [write]: write the note on opening if there's none yet. */
    private fun openCoach(c: Context, code: Int, write: Boolean) = PendingIntent.getActivity(c, code,
        Intent(c, MainActivity::class.java).putExtra("tab", Tab.COACH.name).putExtra("brief", write)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun post(c: Context, id: Int, channel: String, title: String, text: String, open: PendingIntent) {
        if (!notifyOn(c) || !canNotify(c)) return
        channels(c)
        val n = NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_stat_sparkle)
            .setContentTitle(title)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(if (channel == CH_NOTE) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open).setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(id, n) }
    }

    private fun notifyNote(c: Context, n: CoachNote) =
        post(c, ID_NOTE, CH_NOTE, "Your coach note is ready", listOf(n.title, n.today).filter { it.isNotBlank() }.joinToString("\n"), openCoach(c, ID_NOTE, false))

    private fun tapToGet(c: Context, title: String, text: String) = post(c, ID_NOTE, CH_NOTE, title, text, openCoach(c, ID_NOTE, true))

    private fun notifyPlan(c: Context, title: String, text: String) = post(c, ID_PLAN, CH_PLAN, title, text, openCoach(c, ID_PLAN, false))
}

class MorningWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { MorningBrief.check(applicationContext) }
        return Result.success()
    }
}

/* ---------------- asking for what it needs, kindly ---------------- */

/** What the morning note still needs: Health Connect's "read while closed" and notifications. Read again each time Polso comes back. */
private class MorningAccess(val available: Boolean, val background: Boolean, val notifications: Boolean)

@Composable
private fun rememberMorningAccess(): Pair<MorningAccess?, () -> Unit> {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var access by remember { mutableStateOf<MorningAccess?>(null) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    LaunchedEffect(tick) {
        val client = if (HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE) HealthConnectClient.getOrCreate(context) else null
        access = MorningAccess(client != null && MorningBrief.backgroundAvailable(client), client != null && MorningBrief.backgroundAllowed(client), MorningBrief.canNotify(context))
    }
    return access to { tick++ }
}

/** Asks Health Connect for "read while closed", then Android for notifications if they're not allowed yet. */
@Composable
private fun rememberMorningAsk(onDone: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onDone() }
    val hc = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        if (Build.VERSION.SDK_INT >= 33 && !MorningBrief.canNotify(context)) notif.launch(Manifest.permission.POST_NOTIFICATIONS) else onDone()
    }
    return {
        MorningBrief.setOn(context, true); MorningBrief.setNotifyOn(context, true)
        hc.launch(setOf(MorningBrief.BACKGROUND))
    }
}

/** The card on Coach that offers the morning note, until it's set up or you close it. */
@Composable
fun MorningInvite() {
    val context = LocalContext.current
    val (access, recheck) = rememberMorningAccess()
    var closed by remember { mutableStateOf(MorningBrief.inviteClosed(context)) }
    val ask = rememberMorningAsk(recheck)
    val a = access ?: return
    if (closed || !MorningBrief.on(context) || !a.available || (a.background && a.notifications)) return
    Box14 {
        Text("Get your note when you wake up", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Between 7 and 10, as soon as your watch sends last night's sleep, the coach can write today's note and let you know. " +
            "Health Connect will ask you to let Polso read your data while it's closed. It still only reads, and nothing else changes.",
            style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp, color = Muted)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = ask) { Text("Turn it on") }
            TextButton(onClick = { MorningBrief.closeInvite(context); closed = true }) { Text("Not now") }
        }
    }
}

/** The morning note's rows in Settings. */
@Composable
fun MorningSettings() {
    val context = LocalContext.current
    val (access, recheck) = rememberMorningAccess()
    var on by remember { mutableStateOf(MorningBrief.on(context)) }
    var tell by remember { mutableStateOf(MorningBrief.notifyOn(context) && MorningBrief.canNotify(context)) }
    val ask = rememberMorningAsk { recheck(); on = MorningBrief.on(context); tell = MorningBrief.notifyOn(context) && MorningBrief.canNotify(context) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> tell = ok; MorningBrief.setNotifyOn(context, ok) }
    val nano = ClaudeSettings.nano(context)
    ListGroup {
        ToggleRow("Write it by itself", "Between 7 and 10, once last night's sleep is in", on) { v ->
            on = v; MorningBrief.setOn(context, v)
        }
        if (on) {
            RowDivider()
            ToggleRow("Notify me", "When the note is ready, and when the coach plans your coming days", tell) { v ->
                tell = v; MorningBrief.setNotifyOn(context, v)
                if (v && !MorningBrief.canNotify(context)) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            val a = access
            if (a != null && !a.background) {
                RowDivider()
                if (a.available) ListRow("Read while Polso is closed", "Not allowed yet. Tap to allow it in Health Connect: it's what lets the coach see your sleep in the morning.", onClick = ask)
                else ListRow("Read while Polso is closed", "This phone's Health Connect can't do it yet. Update Health Connect from the Play Store. Until then Polso reminds you at 10.")
            }
        }
        if (on && nano) {
            RowDivider()
            Text(if (ClaudeSettings.hasKey(context)) "Gemini Nano only works while Polso is open, so the morning note is written by Claude with your saved key. " +
                    "Remove the key in Coach AI if you'd rather not."
                else "Gemini Nano only works while Polso is open, so Polso tells you when your sleep is in, and the note is written when you tap.",
                style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = Muted, modifier = Modifier.padding(16.dp))
        }
    }
}

/** Settings › Morning note. Stays reachable when the coach is off, and says why it can't be turned on. */
@Composable
fun MorningScreen(onBack: () -> Unit, onCoach: () -> Unit) {
    val context = LocalContext.current
    val coachOn = ClaudeSettings.coachOn(context)
    SubPage("Morning note", onBack) {
        if (!coachOn) {
            item { Hint("The coach writes the morning note, and the coach is off.") }
            item { ListGroup { ListRow("Turn on the coach", onClick = onCoach) } }
        } else {
            item { MorningSettings() }
            item { Hint("At 10 the coach writes it anyway and says last night's sleep is missing.") }
        }
    }
}
