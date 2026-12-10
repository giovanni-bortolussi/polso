package com.polso.app

import com.polso.ui.*

import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.polso.ritmo.AgendaSource
import com.polso.ritmo.RitmoWidget
import com.polso.ritmo.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Screenshots of the new screens and of both widgets, light and dark, drawn on the JVM by Robolectric.
 * `./gradlew :app:recordRoborazziDebug` writes them to app/build/outputs/roborazzi; CI posts them on the pull request.
 * Everything uses sample data (the same as demo mode): nothing real is read.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val today = LocalDate.now()

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    @Before fun seed() {
        FakeAndroidKeyStore.install()
        Demo.seed(context, today)
        SettingsStore.save(context, AgendaSource.demoPrefs(context))
    }

    /* ---------- Today, with the Agenda card on top (and below the brief, to compare) ---------- */

    private fun today(dark: Boolean, agendaFirst: Boolean) {
        val days = Demo.days(today)
        runBlocking { WidgetData.refresh(context, days, today) }
        compose.setContent {
            PolsoTheme(dark) {
                Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalAgenda provides RitmoAgenda) { TodayTab(days, today, claudeOn = true, autoNote = false, onSettings = {}, onClaude = {}, onAsk = {}, onAgenda = {}, agendaFirst = agendaFirst) }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test @Config(qualifiers = "+notnight") fun today_light() { today(false, true); shot("1_today_light") }
    @Test @Config(qualifiers = "+night") fun today_dark() { today(true, true); shot("1_today_dark") }
    @Test @Config(qualifiers = "w411dp-h1400dp-notnight-xxhdpi") fun today_agenda_below_light() { today(false, false); shot("1_today_agenda_below_brief_light") }

    /* ---------- Settings › Agenda ---------- */

    private fun agendaPage(dark: Boolean) {
        compose.setContent { PolsoTheme(dark) { Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) { com.polso.ritmo.AgendaScreen(onBack = {}) } } }
        compose.waitForIdle()
    }

    @Test @Config(qualifiers = "w411dp-h1500dp-notnight-xxhdpi") fun agenda_settings_light() { agendaPage(false); shot("2_settings_agenda_light") }
    @Test @Config(qualifiers = "w411dp-h1500dp-night-xxhdpi") fun agenda_settings_dark() { agendaPage(true); shot("2_settings_agenda_dark") }
    @Test @Config(qualifiers = "it-rIT-w411dp-h1500dp-notnight-xxhdpi") fun agenda_settings_italian() { agendaPage(false); shot("2_settings_agenda_italian") }

    /* ---------- Both widgets, as on a home screen ---------- */

    private fun widgets(dark: Boolean) {
        val days = Demo.days(today)
        runBlocking { WidgetData.refresh(context, days, today, force = true) }
        val size = DpSize(360.dp, 190.dp)
        val ritmo = runBlocking { RitmoWidget().compose(context, size = size) }
        val polso = runBlocking { PolsoWidget().compose(context, size = size) }
        val wallpaper = if (dark) listOf(Color(0xFF0E2A33), Color(0xFF203A2C)) else listOf(Color(0xFFBFE3EC), Color(0xFFD8EBC8))
        compose.setContent {
            Column(
                Modifier.fillMaxSize().background(Brush.verticalGradient(wallpaper)).padding(horizontal = 16.dp, vertical = 48.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                listOf(ritmo, polso).forEach { rv ->
                    AndroidView(factory = { c -> rv.apply(c, FrameLayout(c)) }, modifier = Modifier.size(size).clip(RoundedCornerShape(24.dp)))
                }
            }
        }
        compose.waitForIdle()
    }

    @Test @Config(qualifiers = "+notnight") fun widgets_light() { widgets(false); shot("3_widgets_light") }
    @Test @Config(qualifiers = "+night") fun widgets_dark() { widgets(true); shot("3_widgets_dark") }
    @Test @Config(qualifiers = "+it-rIT") fun widgets_italian() { widgets(false); shot("3_widgets_italian") }


    /* ---------- Trends (last 14 days by default), Settings with You, and the old Memory page, also in Italian ---------- */

    private fun page(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            PolsoTheme(false) {
                Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) { content() }
            }
        }
        compose.waitForIdle()
    }

    private fun trends() {
        val days = Demo.days(today)
        page { TrendsTab(days, today, TrendRange(), onRange = {}, onSettings = {}, onOpen = {}) }
        // The trends are worked out off the main thread: wait until the "Reading your data…" line is gone.
        val loading = context.getString(com.polso.feature.polso.R.string.trend_loading)
        compose.waitUntil(20_000) { compose.onAllNodesWithText(loading).fetchSemanticsNodes().isEmpty() }
    }
    private fun settings() {
        page {
            SettingsScreen(today, Profiles.load(context), onBack = {}, onProfile = {}, onCoach = {}, onNotifications = {},
                onWhoop = {}, onGarmin = {}, onWeather = {}, onAgenda = {}, onMemory = {},
                updated = null, refreshing = false, onRefresh = {}, onPrivacy = {})
        }
    }

    @Test @Config(qualifiers = "it-rIT-w411dp-h915dp-notnight-xxhdpi") fun today_italian() { today(false, true); shot("1_today_italian") }
    @Test @Config(qualifiers = "w411dp-h1500dp-notnight-xxhdpi") fun trends_light() { trends(); shot("4_trends_light") }
    @Test @Config(qualifiers = "it-rIT-w411dp-h1500dp-notnight-xxhdpi") fun trends_italian() { trends(); shot("4_trends_italian") }
    @Test @Config(qualifiers = "w411dp-h1500dp-notnight-xxhdpi") fun settings_light() { settings(); shot("5_settings_light") }
    @Test @Config(qualifiers = "it-rIT-w411dp-h1500dp-notnight-xxhdpi") fun settings_italian() { settings(); shot("5_settings_italian") }
    @Test @Config(qualifiers = "it-rIT-w411dp-h1500dp-notnight-xxhdpi") fun you_memory_italian() { page { MemoryScreen(today, onBack = {}) }; shot("6_you_memory_italian") }
}
