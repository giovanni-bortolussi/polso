package com.polso.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Tells you when Gemini Nano changed on this phone. Google's AICore updates Nano by itself and there is no way to ask
 * whether a newer one exists, so Polso remembers the model name and the AICore version and compares them each time it looks.
 */
object NanoWatch {
    private const val PREFS = "polso_nano"
    private const val CHANNEL = "nano_updates"
    private const val WORK = "nano_update_check"
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A change you haven't closed yet, for the card on Coach. Null when there is nothing to say. */
    data class News(val text: String, val needsDownload: Boolean)

    val news = MutableStateFlow<News?>(null)

    fun load(c: Context) { news.value = p(c).getString("news", null)?.let { News(it, p(c).getBoolean("news_download", false)) } }

    fun dismiss(c: Context) { p(c).edit().remove("news").remove("news_download").apply(); news.value = null }

    /** When Polso last saw Nano or AICore change, or null if it never did. */
    fun lastUpdated(c: Context): LocalDate? = p(c).getString("updated", null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Notifications on or off (on by default; Android still asks once for permission). */
    fun notifyOn(c: Context) = p(c).getBoolean("notify", true)
    fun setNotifyOn(c: Context, on: Boolean) = p(c).edit().putBoolean("notify", on).apply()

    /**
     * Looks at Nano now and compares with last time. The first look only remembers. A new model name, or a model that
     * needs downloading again after it was ready, becomes news (a card, and a notification if allowed).
     * An AICore update alone is only noted as "last updated": it happens often and rarely changes the model.
     */
    suspend fun check(c: Context, notify: Boolean) {
        if (!ClaudeSettings.nano(c)) return
        val prefs = p(c)
        val aicore = Nano.aicoreVersion(c)?.substringBefore(".release")
        val state = Nano.state()
        // The model name can fail in the background; then only the rest is compared.
        val model = if (state == Nano.State.READY) Nano.modelName() else null
        val oldModel = prefs.getString("model", null)
        val oldAicore = prefs.getString("aicore", null)
        val oldState = prefs.getString("state", null)
        val first = oldModel == null && oldAicore == null && oldState == null
        val edit = prefs.edit()
        model?.let { edit.putString("model", it) }
        aicore?.let { edit.putString("aicore", it) }
        edit.putString("state", state.name)

        var text: String? = null
        var download = false
        if (!first) {
            if (model != null && oldModel != null && model != oldModel) text = "Gemini Nano was updated: $oldModel → $model"
            else if (state == Nano.State.DOWNLOADABLE && oldState == Nano.State.READY.name) {
                text = "A new Gemini Nano is ready to download"; download = true
            }
            if (text != null || (aicore != null && oldAicore != null && aicore != oldAicore) || (model != null && oldModel != null && model != oldModel))
                edit.putString("updated", LocalDate.now().toString())
        }
        if (text != null) edit.putString("news", text).putBoolean("news_download", download)
        edit.apply()
        if (text != null) {
            news.value = News(text, download)
            if (notify) notify(c, text)
        }
    }

    private fun notify(c: Context, text: String) {
        if (!notifyOn(c)) return
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Gemini Nano updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "When Gemini Nano changes on this phone"
        })
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).putExtra("page", "claude"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_sparkle)
            .setContentTitle("Gemini Nano")
            .setContentText(text)
            .setContentIntent(open).setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(7, n) }
    }

    /** Checks once a day in the background while Nano is the coach; stops when it isn't. */
    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (ClaudeSettings.nano(c) && ClaudeSettings.level(c) != Level.OFF)
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<NanoCheckWorker>(1, TimeUnit.DAYS).build())
        else wm.cancelUniqueWork(WORK)
    }
}

class NanoCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { NanoWatch.check(applicationContext, notify = true) }
        return Result.success()
    }
}
