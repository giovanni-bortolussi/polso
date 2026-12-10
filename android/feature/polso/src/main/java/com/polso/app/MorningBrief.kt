package com.polso.app

import androidx.compose.ui.res.stringResource

import com.polso.ui.*
import com.polso.feature.polso.R

import androidx.core.content.edit
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
 * The morning note, written by itself. Every 15 minutes between 7:00 and 10:00 Polso asks WHOOP whether last night's sleep is in
 * (WHOOP has it once you're up and the strap has synced). As soon as it is, the coach writes today's note once, the widget
 * is redrawn and a notification says so. At 10:00, with no sleep yet, the note is written anyway and says the sleep is missing.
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

    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The morning note on or off (on by default once the coach is on). */
    fun on(c: Context) = p(c).getBoolean("on", true)
    fun setOn(c: Context, v: Boolean) { p(c).edit { putBoolean("on", v) }; schedule(c) }

    /**
     * Notifications, on by default (Android still asks once), with a switch each on Settings › Notifications:
     * the note ([noteNotifyOn]: ready, or couldn't be written) and plan changes ([planNotifyOn]).
     * Both start from the old shared "notify" setting.
     */
    fun noteNotifyOn(c: Context) = p(c).getBoolean("notify_note", p(c).getBoolean("notify", true))
    fun planNotifyOn(c: Context) = p(c).getBoolean("notify_plan", p(c).getBoolean("notify", true))
    fun setNoteNotifyOn(c: Context, v: Boolean) = p(c).edit { putBoolean("notify_note", v) }
    fun setPlanNotifyOn(c: Context, v: Boolean) = p(c).edit { putBoolean("notify_plan", v) }
    /** "Your coach answered", when an answer finishes while you're in another app. On by default. */
    fun answerNotifyOn(c: Context) = p(c).getBoolean("notify_answer", true)
    fun setAnswerNotifyOn(c: Context, v: Boolean) = p(c).edit { putBoolean("notify_answer", v) }
    /** Either kind is on. */
    fun notifyOn(c: Context) = noteNotifyOn(c) || planNotifyOn(c)
    /** Both kinds at once, as the Morning note switch and the Coach invite do. */
    fun setNotifyOn(c: Context, v: Boolean) = p(c).edit { putBoolean("notify_note", v).putBoolean("notify_plan", v) }

    /** You closed the "get your note when you wake up" card on Coach. */
    fun inviteClosed(c: Context) = p(c).getBoolean("invite_closed", false)
    fun closeInvite(c: Context) = p(c).edit { putBoolean("invite_closed", true) }

    private fun doneOn(c: Context) = p(c).getString("done", null)
    private fun setDone(c: Context, d: LocalDate) = p(c).edit { putString("done", d.toString()).remove("fails") }

    fun canNotify(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Checks every 15 minutes while the morning note and the coach are on; stops otherwise. Outside the morning a check ends at once. */
    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        // An older version checked daily whether Gemini Nano had changed: that job is no longer needed.
        wm.cancelUniqueWork("nano_update_check")
        if (on(c) && ClaudeSettings.coachOn(c))
            // Only with a connection: without one the check could neither ask WHOOP nor Claude, and would just wake the phone for nothing.
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<MorningWorker>(15, TimeUnit.MINUTES)
                .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build()).build())
        else wm.cancelUniqueWork(WORK)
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
        // And the weather: last night at home and the forecast for today's plan.
        runCatching { WeatherSync.maybe(c) }

        val late = !now.isBefore(SAFETY)
        val slept = whoopSleptLastNight(c, today)
        if (!slept && !late) return
        val days = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { HealthData.load(c) }
        val hint = if (slept) null else "Last night's sleep has not arrived from the watch yet (it is ${now.format(DateTimeFormatter.ofPattern("HH:mm"))}). " +
            "Say so briefly in \"today\", and give advice from the other data."

        val plansBefore = PlanStore.all(c).filter { it.source == PlanSource.COACH }.map { it.id }.toSet()
        val proposalsBefore = PlanStore.proposals(c).map { it.id }.toSet()
        var note: CoachNote? = null
        var error: String? = null
        CoachJobs.noteBusy.value = true
        try {
            val since = java.time.LocalDateTime.now()
            try { note = Coach.note(c, days, today, hint = hint) } catch (e: Exception) { error = Claude.explain(e, c) }
            // The new brief starts a clean chat; the chat before it is kept as yesterday's.
            note?.let { n -> CoachStore.newBrief(c, today, n, since) }
        } finally {
            CoachJobs.noteBusy.value = false
        }

        if (note == null) {
            run {
                // Claude failed (no internet, no credit…). Try again in 15 minutes; after three tries, say so and stop.
                val fails = p(c).getInt("fails", 0) + 1
                p(c).edit { putInt("fails", fails) }
                if (fails >= 3 || !now.plusMinutes(15).isBefore(END)) {
                    tapToGet(c, c.getString(R.string.morning_failed_title), c.getString(R.string.morning_failed_text, error ?: "").trim())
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
        if (newProposal) notifyPlan(c, c.getString(R.string.morning_plan_change), c.getString(R.string.morning_plan_change_text))
        else if (newPlans.isNotEmpty()) notifyPlan(c, c.getString(R.string.morning_planned),
            newPlans.joinToString("\n") { "${it.date.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))}: ${it.title}" + (it.km?.let { k -> " · ${kmText(k)}" } ?: "") })
    }

    /* ---------------- notifications ---------------- */

    private fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_NOTE, c.getString(R.string.channel_note), NotificationManager.IMPORTANCE_HIGH).apply {
            description = c.getString(R.string.channel_note_desc)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
        nm.createNotificationChannel(NotificationChannel(CH_PLAN, c.getString(R.string.channel_plan), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = c.getString(R.string.channel_plan_desc)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
    }

    /** Opens [tab] (Today for the brief, Coach for a plan change). [write]: write the note on opening if there's none yet. */
    private fun openCoach(c: Context, code: Int, write: Boolean, tab: Tab = Tab.TODAY) = PendingIntent.getActivity(c, code,
        openApp(c).putExtra("tab", tab.name).putExtra("brief", write)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun post(c: Context, id: Int, channel: String, title: String, text: String, open: PendingIntent) {
        if (!canNotify(c) || !(if (channel == CH_PLAN) planNotifyOn(c) else noteNotifyOn(c))) return
        channels(c)
        val n = NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_stat_sparkle)
            .setContentTitle(title)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(if (channel == CH_NOTE) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            // Private: the words of the note (how you slept, what to do) follow the phone's own lock screen setting.
            // With "hide sensitive content" on, a locked phone shows only that Polso has a note.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open).setAutoCancel(true)
            .build()
        // Android 13+ may have the notification permission turned off: then nothing is shown.
        try { NotificationManagerCompat.from(c).notify(id, n) } catch (_: SecurityException) { }
    }

    private fun notifyNote(c: Context, n: CoachNote) =
        post(c, ID_NOTE, CH_NOTE, c.getString(R.string.morning_ready), listOf(n.title, n.today).filter { it.isNotBlank() }.joinToString("\n"), openCoach(c, ID_NOTE, false))

    private fun tapToGet(c: Context, title: String, text: String) = post(c, ID_NOTE, CH_NOTE, title, text, openCoach(c, ID_NOTE, true))

    private fun notifyPlan(c: Context, title: String, text: String) = post(c, ID_PLAN, CH_PLAN, title, text, openCoach(c, ID_PLAN, false, Tab.COACH))
}

class MorningWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { MorningBrief.check(applicationContext) }
        return Result.success()
    }
}

/* ---------------- asking for what it needs, kindly ---------------- */

/** What the morning note still needs: Android's permission to show notifications. Read again each time Polso comes back. */
private class MorningAccess(val notifications: Boolean)

@Composable
private fun rememberMorningAccess(): Pair<MorningAccess?, () -> Unit> {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var access by remember { mutableStateOf<MorningAccess?>(null) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    LaunchedEffect(tick) { access = MorningAccess(MorningBrief.canNotify(context)) }
    return access to { tick++ }
}

/** Turns the morning note on and asks Android for notifications if they're not allowed yet. */
@Composable
private fun rememberMorningAsk(onDone: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onDone() }
    return {
        // Your choices on Settings › Notifications stay as they are; Android is asked only if one of them is on.
        MorningBrief.setOn(context, true)
        if (MorningBrief.notifyOn(context) && !MorningBrief.canNotify(context)) notif.launch(Manifest.permission.POST_NOTIFICATIONS) else onDone()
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
    // Nothing to offer without WHOOP: it is WHOOP that says when last night's sleep is in.
    if (closed || !MorningBrief.on(context) || a.notifications || !Whoop.signedIn(context)) return
    Box14 {
        Text(stringResource(R.string.morning_invite_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.morning_invite_text),
            style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp, color = Muted)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = ask) { Text(stringResource(R.string.morning_turn_on)) }
            TextButton(onClick = { MorningBrief.closeInvite(context); closed = true }) { Text(stringResource(R.string.morning_not_now)) }
        }
    }
}

/** The morning note's rows in Settings. */
@Composable
fun MorningSettings() {
    val context = LocalContext.current
    val (_, recheck) = rememberMorningAccess()
    var on by remember { mutableStateOf(MorningBrief.on(context)) }
    var tell by remember { mutableStateOf(MorningBrief.notifyOn(context) && MorningBrief.canNotify(context)) }
    val ask = rememberMorningAsk { recheck(); on = MorningBrief.on(context); tell = MorningBrief.notifyOn(context) && MorningBrief.canNotify(context) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> tell = ok; MorningBrief.setNotifyOn(context, ok) }
    ListGroup {
        ToggleRow(stringResource(R.string.morning_by_itself), stringResource(R.string.morning_by_itself_sub), on) { v ->
            on = v; MorningBrief.setOn(context, v)
        }
        if (on) {
            RowDivider()
            ToggleRow(stringResource(R.string.morning_notify), stringResource(R.string.morning_notify_sub), tell) { v ->
                tell = v; MorningBrief.setNotifyOn(context, v)
                if (v && !MorningBrief.canNotify(context)) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

/**
 * The Morning note switch on Settings: on or off, nothing else. The timing stays as it was behind it
 * (between 7 and 10, once last night's sleep is in). Turning it on also turns on its notification and asks Android once.
 */
@Composable
fun MorningToggle() {
    val context = LocalContext.current
    val coachOn = ClaudeSettings.coachOn(context)
    var on by remember { mutableStateOf(MorningBrief.on(context)) }
    val ask = rememberMorningAsk { on = MorningBrief.on(context) }
    val sub = stringResource(if (coachOn) R.string.morning_toggle_sub else R.string.morning_needs_coach)
    ListRow(stringResource(R.string.channel_note), sub, onClick = if (coachOn) ({ if (on) { on = false; MorningBrief.setOn(context, false) } else { on = true; ask() } }) else null) {
        androidx.compose.material3.Switch(
            checked = on && coachOn, enabled = coachOn,
            onCheckedChange = { v -> if (v) { on = true; ask() } else { on = false; MorningBrief.setOn(context, false) } },
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary, checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedBorderColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

/** "On", "Off" or "Some": the Notifications row on Settings. */
fun notificationsValue(c: Context): String {
    if (!MorningBrief.canNotify(c)) return c.getString(R.string.common_off)
    val on = listOf(MorningBrief.noteNotifyOn(c), MorningBrief.planNotifyOn(c), MorningBrief.answerNotifyOn(c)).count { it }
    return c.getString(when (on) { 3 -> R.string.common_on; 0 -> R.string.common_off; else -> R.string.common_some })
}

/** Settings › Notifications: a switch for each kind, and what to do when Android blocks them all. */
@Composable
fun NotificationsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(MorningBrief.canNotify(context)) }
    var note by remember { mutableStateOf(MorningBrief.noteNotifyOn(context)) }
    var plan by remember { mutableStateOf(MorningBrief.planNotifyOn(context)) }
    var answer by remember { mutableStateOf(MorningBrief.answerNotifyOn(context)) }
    // Back from Android's settings: look again.
    LifecycleResumeEffect(Unit) { allowed = MorningBrief.canNotify(context); onPauseOrDispose { } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> allowed = ok }
    fun askOnce() { if (!MorningBrief.canNotify(context)) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
    val morningOn = MorningBrief.on(context) && ClaudeSettings.coachOn(context)
    SubPage(stringResource(R.string.settings_notifications), onBack) {
        item { Hint(stringResource(R.string.notif_hint)) }
        if (!allowed) item {
            ListGroup {
                ListRow(stringResource(R.string.notif_blocked), stringResource(R.string.notif_blocked_sub))
                RowDivider()
                ListRow(stringResource(R.string.notif_open_settings), onClick = {
                    runCatching {
                        context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                })
            }
        }
        item {
            ListGroup {
                ToggleRow(stringResource(R.string.notif_note_ready), stringResource(R.string.notif_note_ready_sub), note && allowed) { v ->
                    note = v; MorningBrief.setNoteNotifyOn(context, v); if (v) askOnce()
                }
                RowDivider()
                ToggleRow(stringResource(R.string.channel_plan), stringResource(R.string.notif_plan_sub), plan && allowed) { v ->
                    plan = v; MorningBrief.setPlanNotifyOn(context, v); if (v) askOnce()
                }
                RowDivider()
                ToggleRow(stringResource(R.string.notif_answers), stringResource(R.string.notif_answers_sub), answer && allowed) { v ->
                    answer = v; MorningBrief.setAnswerNotifyOn(context, v); if (v) askOnce()
                }
            }
        }
        if (!morningOn) item { Hint(stringResource(R.string.notif_morning_off)) }
    }
}

/** Settings › Morning note. Stays reachable when the coach is off, and says why it can't be turned on. */
@Composable
fun MorningScreen(onBack: () -> Unit, onCoach: () -> Unit) {
    val context = LocalContext.current
    val coachOn = ClaudeSettings.coachOn(context)
    SubPage(stringResource(R.string.channel_note), onBack) {
        if (!coachOn) {
            item { Hint(stringResource(R.string.morning_coach_off)) }
            item { ListGroup { ListRow(stringResource(R.string.morning_turn_on_coach), onClick = onCoach) } }
        } else {
            item { MorningSettings() }
            item { Hint(stringResource(R.string.morning_at_ten)) }
        }
    }
}
