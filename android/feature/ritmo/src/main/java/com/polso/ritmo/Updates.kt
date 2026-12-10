package com.polso.ritmo

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Keeps the Ritmo widget current, as the Ritmo app did, with three things:
 * an alarm at the next moment something changes (a phase or event starts or ends, the minutes left, 21:00, midnight);
 * a watch on the calendars and contacts, so an event added or moved in Google Calendar, or a new birthday, shows within seconds;
 * and a check every 15 minutes, in case either was missed. All of it stops when the last widget is removed.
 */
object Updates {
    private const val ACTION_TICK = "com.polso.ritmo.TICK"
    private const val PERIODIC = "ritmo-periodic"
    private const val WATCH_WORK = "ritmo-watch"
    private const val NOW = "ritmo-now"
    const val WATCH = "watch"

    private suspend fun ids(c: Context) = GlanceAppWidgetManager(c).getGlanceIds(RitmoWidget::class.java)

    /** Redraws every Ritmo widget and sets the next alarm. False when no widget is on the home screen. */
    suspend fun refresh(c: Context): Boolean {
        val ids = try { ids(c) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        if (ids.isEmpty()) { cancelAlarm(c); return false }
        val widget = RitmoWidget()
        ids.forEach { id ->
            updateAppWidgetState(c, id) { it[RitmoWidget.TICK] = System.currentTimeMillis() }
            widget.update(c, id)
        }
        val next = withContext(Dispatchers.IO) { AgendaBuilder.build(c).nextChange }
        setAlarm(c, next)
        return true
    }

    /** A widget was added or the phone restarted: make sure everything is running, and redraw now. */
    fun ensure(c: Context) {
        val wm = WorkManager.getInstance(c)
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<RitmoRefreshWorker>(15, TimeUnit.MINUTES).build())
        watch(c, ExistingWorkPolicy.KEEP)
        now(c)
    }

    /** Redraw as soon as possible, off the main thread. */
    fun now(c: Context) {
        WorkManager.getInstance(c).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<RitmoRefreshWorker>().build())
    }

    /** The last widget was removed. */
    fun stop(c: Context) {
        WorkManager.getInstance(c).apply { cancelUniqueWork(PERIODIC); cancelUniqueWork(WATCH_WORK); cancelUniqueWork(NOW) }
        cancelAlarm(c)
    }

    /** Runs once the calendars (or contacts) change; each run queues the next one behind itself. */
    fun watch(c: Context, policy: ExistingWorkPolicy) {
        val constraints = Constraints.Builder()
            .addContentUriTrigger(CalendarContract.CONTENT_URI, true)
            // Contacts can be watched only once Polso may read them.
            .apply { if (ContactsSource.granted(c)) addContentUriTrigger(ContactsContract.Contacts.CONTENT_URI, true) }
            .setTriggerContentUpdateDelay(Duration.ofSeconds(3))
            .setTriggerContentMaxDelay(Duration.ofSeconds(20))
            .build()
        val req = OneTimeWorkRequestBuilder<RitmoRefreshWorker>().setConstraints(constraints).setInputData(workDataOf(WATCH to true)).build()
        WorkManager.getInstance(c).enqueueUniqueWork(WATCH_WORK, policy, req)
    }

    private fun pending(c: Context) = PendingIntent.getBroadcast(
        c, 0, Intent(c, RitmoTickReceiver::class.java).setAction(ACTION_TICK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Not exact and not waking the phone: when the screen is off nobody looks at the widget, and it catches up when it turns on. */
    private fun setAlarm(c: Context, at: Long) {
        c.getSystemService(AlarmManager::class.java)?.set(AlarmManager.RTC, at, pending(c))
    }

    private fun cancelAlarm(c: Context) {
        c.getSystemService(AlarmManager::class.java)?.cancel(pending(c))
    }
}

class RitmoRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val placed = try { Updates.refresh(applicationContext) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { true }
        if (!placed) Updates.stop(applicationContext)
        else if (inputData.getBoolean(Updates.WATCH, false)) Updates.watch(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }
}

/** The next-change alarm, a restart, an app update, or a new time, time zone or language. */
class RitmoTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Updates.ensure(context)
            else -> Updates.now(context)
        }
    }
}
