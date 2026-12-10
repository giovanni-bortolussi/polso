package com.polso.app

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle

/**
 * The Ritmo widget's "Reconfigure" (long press on the widget): accepts at once, so the widget stays as it is,
 * and opens Polso on Settings › Agenda. It shows nothing itself.
 */
class AgendaConfigureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        startActivity(Intent(this, MainActivity::class.java).putExtra("page", "agenda").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
