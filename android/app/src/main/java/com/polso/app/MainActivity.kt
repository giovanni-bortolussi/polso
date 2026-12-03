package com.polso.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import android.content.Context
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Opens Polso's page in Health Connect settings, where the user can change what Polso may read. */
fun openHealthConnectSettings(context: Context) {
    val polsoPage = Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS")
        .putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
    val general = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
    for (i in listOf(polsoPage, general)) {
        try { context.startActivity(i); return } catch (_: Exception) { }
    }
}

/** Calm neutrals: near-black ink on a soft off-white (and the reverse at night). Colour is kept for meaning. */
val LightColors = lightColorScheme(
    primary = Color(0xFF0F1412), onPrimary = Color.White, primaryContainer = Color(0xFFE6EAE8), onPrimaryContainer = Color(0xFF0F1412),
    secondary = Color(0xFF5F6B66), onSecondary = Color.White, secondaryContainer = Color(0xFFE6EAE8), onSecondaryContainer = Color(0xFF0F1412),
    tertiary = Color(0xFF6553D6), onTertiary = Color.White, tertiaryContainer = Color(0xFFE9E5FF), onTertiaryContainer = Color(0xFF1A1452),
    background = Color(0xFFF6F7F6), onBackground = Color(0xFF0F1412), surface = Color(0xFFF6F7F6), onSurface = Color(0xFF0F1412),
    surfaceVariant = Color(0xFFE6EAE8), onSurfaceVariant = Color(0xFF5B6762), outline = Color(0xFF9AA39F), outlineVariant = Color(0xFFE3E6E4),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFBFA), surfaceContainer = Color(0xFFF0F2F1),
    surfaceContainerHigh = Color(0xFFEAEDEB), surfaceContainerHighest = Color(0xFFE2E6E4),
)
val DarkColors = darkColorScheme(
    primary = Color(0xFFF1F4F2), onPrimary = Color(0xFF0F1412), primaryContainer = Color(0xFF2A302D), onPrimaryContainer = Color(0xFFF1F4F2),
    secondary = Color(0xFFA9B3AE), onSecondary = Color(0xFF0F1412), secondaryContainer = Color(0xFF2A302D), onSecondaryContainer = Color(0xFFF1F4F2),
    tertiary = Color(0xFFB4A8FF), onTertiary = Color(0xFF1A1452), tertiaryContainer = Color(0xFF332C6B), onTertiaryContainer = Color(0xFFE9E5FF),
    background = Color(0xFF0E1110), onBackground = Color(0xFFECEFED), surface = Color(0xFF0E1110), onSurface = Color(0xFFECEFED),
    surfaceVariant = Color(0xFF2A302D), onSurfaceVariant = Color(0xFFA3ACA8), outline = Color(0xFF6B7470), outlineVariant = Color(0xFF262B29),
    surfaceContainerLowest = Color(0xFF0A0C0B), surfaceContainerLow = Color(0xFF141817), surfaceContainer = Color(0xFF1A1E1D),
    surfaceContainerHigh = Color(0xFF232826), surfaceContainerHighest = Color(0xFF2C3230),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = isSystemInDarkTheme()
            // Dark clock and icons on the light sky, light ones at night.
            val view = androidx.compose.ui.platform.LocalView.current
            androidx.compose.runtime.SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = PolsoType) { PolsoApp() }
        }
    }
}

enum class Tab(val label: String) { COACH("Coach"), TRENDS("Trends") }

fun tabIcon(t: Tab) = when (t) { Tab.COACH -> SparkleIcon; Tab.TRENDS -> TrendIcon }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PolsoApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launch = (context as? android.app.Activity)?.intent
    /** Sample-data mode for screenshots: started with the "demo" extra, never by a normal tap. */
    val demo = remember { launch?.getBooleanExtra("demo", false) == true }
    val startPage = remember { launch?.getStringExtra("page") }
    /** Opened from the widget's "Ask your coach": Coach tab with the keyboard up. */
    val askFocus = remember { launch?.getBooleanExtra("ask", false) == true }
    /** Opened from a "your note is waiting" notification: write today's note straight away. */
    val autoNote = remember { launch?.getBooleanExtra("brief", false) == true }
    val sdk = remember { HealthConnectClient.getSdkStatus(context) }
    val client = remember { if (sdk == HealthConnectClient.SDK_AVAILABLE) HealthConnectClient.getOrCreate(context) else null }

    var allowed by remember { mutableStateOf<Boolean?>(null) }
    var days by remember { mutableStateOf<List<Day>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(launch?.getStringExtra("tab")?.let { runCatching { Tab.valueOf(it) }.getOrNull() } ?: Tab.COACH) }
    var focus by rememberSaveable { mutableStateOf(launch?.getStringExtra("focus")) }
    var detail by rememberSaveable { mutableStateOf(startPage?.removePrefix("detail:")?.takeIf { startPage.startsWith("detail:") }?.let { runCatching { Series.valueOf(it) }.getOrNull() }) }
    /** Kept here so Trends stays where you were after you open a chart and come back. */
    val trendsList = androidx.compose.foundation.lazy.rememberLazyListState()
    var exportNote by remember { mutableStateOf<String?>(null) }
    var exportFile by remember { mutableStateOf<Uri?>(null) }
    var updated by remember { mutableStateOf<String?>(null) }
    var settingsPage by rememberSaveable { mutableStateOf(startPage in setOf("settings", "claude", "goal", "profile")) }
    var claudePage by rememberSaveable { mutableStateOf(startPage == "claude") }
    var goalPage by rememberSaveable { mutableStateOf(startPage == "goal") }
    var goal by remember { mutableStateOf(Goals.load(context)) }
    var profilePage by rememberSaveable { mutableStateOf(startPage == "profile") }
    var profile by remember { mutableStateOf(Profiles.load(context)) }
    var claudeOn by remember { mutableStateOf(ClaudeSettings.coachOn(context)) }
    /** A page opened from Settings or Coach AI: "knows", "apps", "sees" or "requests". Back returns to the page below. */
    var extra by rememberSaveable { mutableStateOf<String?>(null) }

    suspend fun reload() {
        if (demo) {
            val t = LocalDate.now()
            Demo.seed(context, t)
            goal = Goals.load(context); profile = Profiles.load(context)
            claudeOn = true
            days = Demo.days(t); allowed = true
            updated = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            WidgetData.refresh(context, days!!, t)
            return
        }
        val c = client ?: return
        val granted = c.permissionController.getGrantedPermissions()
        allowed = HealthData.permissions.any { it in granted }
        if (allowed == true) {
            loading = true
            days = try { HealthData.load(c) } catch (e: Exception) { days ?: emptyList() }
            updated = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            loading = false
            days?.let { WidgetData.refresh(context, it, LocalDate.now()) }
        }
    }
    // Read Health Connect again every time Polso comes back to the screen, and look whether Gemini Nano changed.
    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            if (!demo) { MorningBrief.schedule(context); NanoWatch.load(context); NanoWatch.schedule(context); runCatching { NanoWatch.check(context, notify = false) } }
            reload()
        }
        onPauseOrDispose { job.cancel() }
    }

    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        scope.launch { reload() }
    }
    fun askAccess() { client?.let { ask.launch(HealthExport.permissions(it) + HealthData.permissions) } }

    val subPage = profilePage || goalPage || claudePage || extra != null
    BackHandler(enabled = subPage || settingsPage || detail != null || tab != Tab.COACH) {
        when {
            extra != null -> extra = if (extra == "sees" || extra == "requests") "privacy" else null
            profilePage -> profilePage = false
            goalPage -> goalPage = false
            claudePage -> claudePage = false
            detail != null -> detail = null
            settingsPage -> settingsPage = false
            else -> tab = Tab.COACH
        }
    }

    val today = LocalDate.now()

    // Coach draws its sky behind the status bar itself; every other page stays clear of the system bars.
    val coachFull = allowed == true && days != null && !subPage && !settingsPage && detail == null && tab == Tab.COACH
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
    ) { _ ->
        Box(Modifier.fillMaxSize()) {
          Box(Modifier.fillMaxSize().then(if (coachFull) Modifier else Modifier.systemBarsPadding())) {
            when {
                client == null && !demo -> MessageScreen(
                    "Health Connect not found",
                    if (sdk == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED)
                        "Update Health Connect from the Play Store, then open Polso again."
                    else "Polso reads your data from Health Connect, and this phone doesn't have it.",
                )
                allowed == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                allowed == false -> ConnectScreen(onConnect = ::askAccess)
                days == null || loading && days.isNullOrEmpty() ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                extra == "knows" -> KnowsScreen(onBack = { extra = null })
                extra == "apps" -> AppsScreen(days!!, updated, onBack = { extra = null })
                extra == "sees" -> AiSeesScreen(days!!, today, onBack = { extra = "privacy" })
                extra == "requests" -> RequestsScreen(onBack = { extra = "privacy" })
                extra == "advanced" -> CoachAdvancedScreen(onBack = { extra = null })
                extra == "morning" -> MorningScreen(onBack = { extra = null }, onCoach = { extra = null; claudePage = true })
                extra == "privacy" -> PrivacyScreen(
                    onBack = { extra = null }, onSees = { extra = "sees" }, onRequests = { extra = "requests" },
                    exportNote = exportNote, canShare = exportFile != null,
                    onExport = {
                        scope.launch {
                            val hc = client ?: run { exportNote = "Health Connect isn't available on this phone."; return@launch }
                            exportNote = "Exporting…"
                            exportNote = try {
                                val (uri, res) = HealthExport.run(context, hc) { exportNote = it }
                                exportFile = uri
                                "Saved in Downloads: ${res.sumOf { it.count }} records."
                            } catch (e: Exception) { "Export failed: ${e.message}" }
                        }
                    },
                    onShare = {
                        exportFile?.let { uri ->
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"; putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(send, "Share the export"))
                        }
                    },
                )
                profilePage -> ProfileScreen(days!!, onBack = { profilePage = false }, onSaved = { profile = Profiles.load(context); profilePage = false })
                goalPage -> GoalScreen(days!!, today, onBack = { goalPage = false }, onSaved = {
                    goal = Goals.load(context); goalPage = false
                    scope.launch { WidgetData.refresh(context, days!!, today) }
                })
                claudePage -> CoachAiScreen(days!!, today, onBack = { claudePage = false }, onChanged = {
                    claudeOn = ClaudeSettings.coachOn(context)
                    NanoWatch.schedule(context); MorningBrief.schedule(context)
                    scope.launch { WidgetData.refresh(context, days!!, today) }
                }, onAdvanced = { extra = "advanced" })
                detail != null -> DetailScreen(detail!!, days!!, today, onBack = { detail = null })
                settingsPage -> SettingsScreen(
                    days!!, today, goal, profile,
                    onBack = { settingsPage = false }, onGoal = { goalPage = true }, onProfile = { profilePage = true }, onCoach = { claudePage = true },
                    onMorning = { extra = "morning" }, onKnows = { extra = "knows" }, onApps = { extra = "apps" },
                    updated = updated, refreshing = loading, onRefresh = { scope.launch { reload() } },
                    onAccess = { openHealthConnectSettings(context) }, onPrivacy = { extra = "privacy" },
                )
                else -> {
                    val goalStatus = remember(goal, days) { goal?.let { GoalMath.status(it, days!!, today) } }
                    when (tab) {
                        Tab.COACH -> CoachScreen(
                            days!!, today, claudeOn, askFocus, autoNote,
                            // A chip under the note opens that metric's page; Back comes back to Coach. Weekly km has no page: it opens Trends at the goal.
                            onWhy = { key -> runCatching { Series.valueOf(key) }.getOrNull()?.let { detail = it } ?: run { focus = key; tab = Tab.TRENDS } },
                            onSettings = { settingsPage = true },
                            onClaude = { settingsPage = true; claudePage = true },
                            onTrends = { focus = null; tab = Tab.TRENDS },
                            onGoal = { settingsPage = true; goalPage = true },
                        )
                        Tab.TRENDS -> TrendsScreen(
                            days!!, today, goalStatus, focus, trendsList, onMetric = { detail = it; focus = null },
                            onGoal = { settingsPage = true; goalPage = true }, onSettings = { settingsPage = true },
                            onBack = { tab = Tab.COACH; focus = null },
                        )
                    }
                }
            }
          }
        }
    }
}
