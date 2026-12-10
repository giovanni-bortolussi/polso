package com.polso.app

import com.polso.ui.*
import com.polso.feature.polso.R

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

/** Whether Polso is on screen right now. Set by [MainActivity] as it starts and stops. */
object AppVisible {
    @Volatile var now = false
}

/** Whether the phone has a working internet connection, as Android sees it. */
object Net {
    fun online(c: Context): Boolean = runCatching {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)
}

/**
 * The coach's answers run as an expedited WorkManager job, not inside the screen. Android cuts the network of an app you've
 * left within seconds (and then freezes it), so an answer that ran only while Polso was on screen failed as soon as you
 * switched apps. A job keeps its network until it's done; the answer is saved to the chat and, if you're elsewhere, a
 * notification says it's there.
 */
object CoachAnswers {
    private const val WORK = "coach_answer"
    private const val CH = "coach_answers"
    private const val ID = 23

    fun start(c: Context, today: LocalDate) {
        val req = OneTimeWorkRequestBuilder<CoachAnswerWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(workDataOf("date" to today.toString()))
            .build()
        // KEEP: an answer already on its way is not asked for twice.
        WorkManager.getInstance(c).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, req)
    }

    private fun channel(c: Context) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH, c.getString(R.string.notif_answers), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = c.getString(R.string.channel_answers_desc)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            })
    }

    private fun open(c: Context, at: LocalDateTime?) = PendingIntent.getActivity(c, ID,
        openApp(c).putExtra("tab", Tab.COACH.name).apply { at?.let { putExtra("answer", it.toString()) } }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** "Your coach answered", only when Polso isn't on screen and the switch on Settings › Notifications is on. */
    fun notifyIfAway(c: Context, m: ChatMsg) {
        if (AppVisible.now || !MorningBrief.answerNotifyOn(c) || !MorningBrief.canNotify(c)) return
        channel(c)
        val first = m.text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val n = NotificationCompat.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_stat_sparkle)
            .setContentTitle(c.getString(R.string.answer_done))
            .setContentText(first)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open(c, m.at)).setAutoCancel(true)
            .build()
        // Android 13+ may have the notification permission turned off: then nothing is shown.
        try { NotificationManagerCompat.from(c).notify(ID, n) } catch (_: SecurityException) { }
    }

    /** Back in Polso: the answer is on screen, so its notification can go. */
    fun clear(c: Context) { runCatching { NotificationManagerCompat.from(c).cancel(ID) } }

    /** Only before Android 12, where an expedited job runs as a short foreground service with a notification of its own. */
    fun workingInfo(c: Context): ForegroundInfo {
        channel(c)
        val n = NotificationCompat.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_stat_sparkle)
            .setContentTitle(c.getString(R.string.answer_working))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true).setSilent(true)
            .build()
        return ForegroundInfo(ID + 1, n)
    }
}

class CoachAnswerWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val today = inputData.getString("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return Result.success()
        CoachJobs.sending.value = true
        try {
            val d = CoachStore.day(c, today)
            // Already answered (or the chat was cleared): nothing to do.
            if (d.chat.lastOrNull()?.fromMe != true) return Result.success()
            val days = CoachJobs.days ?: withContext(Dispatchers.IO) { HealthData.load(c) }
            // The chat runs on over the days: the coach gets its last 40 messages, not only today's.
            val r = Coach.reply(c, days, today, d.note, CoachStore.thread(c, today).map { it.msg }.takeLast(40))
            withContext(Dispatchers.Main) {
                CoachStore.update(c, today) { it.copy(chat = it.chat + r) }
                CoachJobs.version.value++
            }
            CoachAnswers.notifyIfAway(c, r)
        } catch (e: CancellationException) {
            // Android stopped the job: WorkManager starts it again by itself.
            throw e
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { CoachJobs.failed(c, e) }
        } finally {
            CoachJobs.sending.value = false
        }
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = CoachAnswers.workingInfo(applicationContext)
}
