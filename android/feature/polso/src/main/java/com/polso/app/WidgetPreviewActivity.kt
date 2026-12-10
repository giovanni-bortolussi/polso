package com.polso.app

import com.polso.ui.*

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import android.util.TypedValue
import android.widget.FrameLayout
import androidx.lifecycle.lifecycleScope
import androidx.activity.ComponentActivity
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Shows the Polso widget inside the app, the way a launcher would. Used for screenshots on an emulator
 * (the emulator needs `adb shell appwidget grantbind --package com.polso.app` first).
 */
class WidgetPreviewActivity : ComponentActivity() {
    private lateinit var host: AppWidgetHost

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val today = LocalDate.now()
        // This screen is open to other apps in debug and preview builds. Sample data replaces the coach's plan, so it is put in
        // place only where [Demo.allowed] says there is nothing of yours to write over, exactly as for the main screen.
        val demo = intent.getBooleanExtra("demo", false) && Demo.allowed(this)
        if (demo) Demo.seed(this, today)
        host = AppWidgetHost(this, 4242)
        val manager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, PolsoWidgetReceiver::class.java)
        val id = host.allocateAppWidgetId()
        val frame = FrameLayout(this)
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        frame.setBackgroundColor(if (night) 0xFF1E3A36.toInt() else 0xFFB9E3DA.toInt())
        setContentView(frame)
        if (!manager.bindAppWidgetIdIfAllowed(id, provider)) return
        val info = manager.getAppWidgetInfo(id)
        val view = host.createView(this, id, info)
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
        val w = intent.getIntExtra("w", 360); val h = intent.getIntExtra("h", 190)
        // Tell the widget its size, as a launcher does; without this it draws for its smallest size.
        manager.updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(android.util.SizeF(w.toFloat(), h.toFloat())))
        })
        frame.addView(view, FrameLayout.LayoutParams(dp(w.toFloat()), dp(h.toFloat())).apply { leftMargin = dp(16f); topMargin = dp(160f) })
        lifecycleScope.launch {
            if (demo) WidgetData.refresh(this@WidgetPreviewActivity, Demo.days(today), today, force = true)
            else PolsoWidget().update(this@WidgetPreviewActivity, androidx.glance.appwidget.GlanceAppWidgetManager(this@WidgetPreviewActivity).getGlanceIdBy(id))
        }
    }

    override fun onStart() { super.onStart(); host.startListening() }
    override fun onStop() { super.onStop(); host.stopListening() }
}
