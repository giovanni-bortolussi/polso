package com.polso.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateDp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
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
            // Material 3 Expressive: springy motion and Polso's shape scale for every Material component.
            // Colours come from the wallpaper (Material You) on Android 12 and later, like Pixel's own apps; Polso's calm neutrals before that.
            // Green, red and the coach's note colours stay fixed everywhere, because they carry meaning.
            val ctx = LocalContext.current
            val scheme = when {
                android.os.Build.VERSION.SDK_INT >= 31 -> if (dark) androidx.compose.material3.dynamicDarkColorScheme(ctx) else androidx.compose.material3.dynamicLightColorScheme(ctx)
                else -> if (dark) DarkColors else LightColors
            }
            androidx.compose.material3.MaterialExpressiveTheme(
                colorScheme = scheme, typography = PolsoType, shapes = PolsoShapes,
                motionScheme = androidx.compose.material3.MotionScheme.expressive(),
            ) { PolsoApp() }
        }
    }
}

enum class Tab(val label: String) { COACH("Coach"), TRENDS("Trends") }

fun tabIcon(t: Tab) = when (t) { Tab.COACH -> SparkleIcon; Tab.TRENDS -> TrendIcon }

/* ---------------- moving between pages ---------------- */

/**
 * Polso's pages as a stack: Coach at the bottom, each page opened on top of the one it was opened from.
 * Keys: "coach", "trends", "detail:<SERIES>", "settings", "claude", "goal", "profile",
 * and the smaller pages "knows", "apps", "sees", "requests", "advanced", "morning", "privacy".
 */
private fun startStack(launch: Intent?): List<String> = buildList {
    add("coach")
    if (launch?.getStringExtra("tab") == Tab.TRENDS.name) add("trends")
    val page = launch?.getStringExtra("page")
    when {
        page == null -> {}
        page.startsWith("detail:") -> if (runCatching { Series.valueOf(page.removePrefix("detail:")) }.isSuccess) add(page)
        page == "settings" -> add("settings")
        page in setOf("claude", "goal", "profile") -> { add("settings"); add(page) }
    }
}

/** Material's emphasized easing: quick to start, long gentle landing. */
private val EmphasizedDecelerate = androidx.compose.animation.core.CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val EmphasizedAccelerate = androidx.compose.animation.core.CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

/** Opening a page: it slides in a little from the right and fades up, while the page below drifts left and fades (Material's shared X axis). */
private fun openTransition(): androidx.compose.animation.ContentTransform {
    val slide = tween<IntOffset>(300, easing = EmphasizedDecelerate)
    return (slideInHorizontally(slide) { it / 5 } + fadeIn(tween(150, delayMillis = 30))) togetherWith
        (slideOutHorizontally(slide) { -it / 12 } + fadeOut(tween(90, easing = EmphasizedAccelerate)))
}

/**
 * Going back, by button or by swipe: the page shrinks a little toward the edge and fades, and the page below slides back into place.
 * The same movement follows the finger during a back swipe, so you can see where you are going before you let go.
 */
private fun backTransition(): androidx.compose.animation.ContentTransform {
    val t = tween<Float>(250, easing = androidx.compose.animation.core.FastOutSlowInEasing)
    // The page you leave stays on top while it shrinks away.
    return androidx.compose.animation.ContentTransform(
        slideInHorizontally(tween(250, easing = EmphasizedDecelerate)) { -it / 12 } + fadeIn(t, initialAlpha = 0.6f),
        // It stays solid while it shrinks with the finger, and only fades at the very end.
        scaleOut(t, targetScale = 0.9f) + slideOutHorizontally(tween(250, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it / 10 } + fadeOut(tween(70, delayMillis = 180)),
        targetContentZIndex = -1f,
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PolsoApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // LocalActivity, not LocalContext: newer Compose wraps the context, so it is no longer the Activity itself.
    val launch = androidx.activity.compose.LocalActivity.current?.intent
    /** Sample-data mode for screenshots: started with the "demo" extra, never by a normal tap. */
    val demo = remember { launch?.getBooleanExtra("demo", false) == true }
    /** Opened from the widget's "Ask your coach": Coach tab with the keyboard up. */
    val askFocus = remember { launch?.getBooleanExtra("ask", false) == true }
    /** Opened from a "your note is waiting" notification: write today's note straight away. */
    val autoNote = remember { launch?.getBooleanExtra("brief", false) == true }
    val sdk = remember { HealthConnectClient.getSdkStatus(context) }
    val client = remember { if (sdk == HealthConnectClient.SDK_AVAILABLE) HealthConnectClient.getOrCreate(context) else null }

    var allowed by remember { mutableStateOf<Boolean?>(null) }
    var days by remember { mutableStateOf<List<Day>?>(null) }
    var loading by remember { mutableStateOf(false) }
    val stack = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() })) {
        startStack(launch).toMutableStateList()
    }
    var focus by rememberSaveable { mutableStateOf(launch?.getStringExtra("focus")) }
    /** Kept here so Trends stays where you were after you open a chart and come back. */
    val trendsList = androidx.compose.foundation.lazy.rememberLazyListState()
    var exportNote by remember { mutableStateOf<String?>(null) }
    var exportFile by remember { mutableStateOf<Uri?>(null) }
    var updated by remember { mutableStateOf<String?>(null) }
    var goal by remember { mutableStateOf(Goals.load(context)) }
    var profile by remember { mutableStateOf(Profiles.load(context)) }
    var claudeOn by remember { mutableStateOf(ClaudeSettings.coachOn(context)) }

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
            runCatching { WidgetData.publishPreview(context) }
            if (!demo) { MorningBrief.schedule(context); NanoWatch.load(context); NanoWatch.schedule(context); runCatching { NanoWatch.check(context, notify = false) } }
            reload()
        }
        onPauseOrDispose { job.cancel() }
    }

    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        scope.launch { reload() }
    }
    fun askAccess() { client?.let { ask.launch(HealthExport.permissions(it) + HealthData.permissions) } }

    /* The stack, and the animation between its top two pages. */
    val pages = rememberSaveableStateHolder()
    var goingBack by remember { mutableStateOf(false) }
    fun open(vararg keys: String) { goingBack = false; stack.addAll(keys) }
    fun back() {
        if (stack.size < 2) return
        goingBack = true
        // A page you leave starts fresh next time, as before; the pages below keep their scroll and fields.
        pages.removeState(stack.removeAt(stack.lastIndex))
    }
    /** Swaps the top page for another one, like Morning note's "Coach AI" button. */
    fun swapTop(key: String) { goingBack = false; pages.removeState(stack.removeAt(stack.lastIndex)); stack.add(key) }

    val top = stack.last()
    val seek = remember { SeekableTransitionState(top) }
    LaunchedEffect(top) { if (seek.currentState != top || seek.targetState != top) seek.animateTo(top) }
    // Predictive back: while the finger moves, the page follows it; letting go finishes the move, cancelling puts the page back.
    PredictiveBackHandler(enabled = stack.size > 1 && allowed == true && days != null) { progress ->
        val below = stack[stack.lastIndex - 1]
        goingBack = true
        try {
            progress.collect { e -> seek.seekTo(e.progress, targetState = below) }
            if (stack.last() == top) back()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            scope.launch { seek.animateTo(stack.last()) }
            throw e
        }
    }

    val today = LocalDate.now()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
    ) { _ ->
        val ready = (client != null || demo) && allowed == true && !(days == null || loading && days.isNullOrEmpty())
        if (!ready) Box(Modifier.fillMaxSize().systemBarsPadding()) {
            when {
                client == null && !demo -> MessageScreen(
                    "Health Connect not found",
                    if (sdk == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED)
                        "Update Health Connect from the Play Store, then open Polso again."
                    else "Polso reads your data from Health Connect, and this phone doesn't have it.",
                )
                allowed == false -> ConnectScreen(onConnect = ::askAccess)
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.LoadingIndicator() }
            }
        } else rememberTransition(seek).AnimatedContent(
            transitionSpec = { (if (goingBack) backTransition() else openTransition()) using SizeTransform(clip = false) },
            contentKey = { it },
        ) { key ->
            pages.SaveableStateProvider(key) {
                // Every page is opaque, so the one sliding over never shows through. Coach draws its sky behind the status bar itself.
                // While it leaves by going back, the page's corners round like a card being put away, as on Pixel.
                val corner by transition.animateDp(label = "corner") { if (it == EnterExitState.PostExit && goingBack) 32.dp else 0.dp }
                // Edge to edge: lists scroll behind the transparent gesture bar (they add its height at their end).
                // Only the pages with a Save button pinned at the bottom keep clear of it.
                val pinned = key == "goal" || key == "profile"
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.background)
                    .then(when {
                        key == "coach" -> Modifier
                        pinned -> Modifier.systemBarsPadding()
                        else -> Modifier.statusBarsPadding().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.displayCutout.only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal))
                    })) {
                    Page(
                        key, days!!, today, claudeOn, askFocus, autoNote, goal, profile, focus, trendsList, updated, loading, exportNote, exportFile != null,
                        open = ::open, back = ::back, swapTop = ::swapTop,
                        setFocus = { focus = it },
                        onGoalSaved = {
                            goal = Goals.load(context); back()
                            scope.launch { WidgetData.refresh(context, days!!, today) }
                        },
                        onProfileSaved = { profile = Profiles.load(context); back() },
                        onCoachChanged = {
                            claudeOn = ClaudeSettings.coachOn(context)
                            NanoWatch.schedule(context); MorningBrief.schedule(context)
                            scope.launch { WidgetData.refresh(context, days!!, today) }
                        },
                        onRefresh = { scope.launch { reload() } },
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
                }
            }
        }
    }
}

/** One page of the stack, by its key. */
@Composable
private fun Page(
    key: String, days: List<Day>, today: LocalDate, claudeOn: Boolean, askFocus: Boolean, autoNote: Boolean, goal: Goal?, profile: Profile,
    focus: String?, trendsList: androidx.compose.foundation.lazy.LazyListState, updated: String?, loading: Boolean, exportNote: String?, canShare: Boolean,
    open: (Array<out String>) -> Unit, back: () -> Unit, swapTop: (String) -> Unit, setFocus: (String?) -> Unit,
    onGoalSaved: () -> Unit, onProfileSaved: () -> Unit, onCoachChanged: () -> Unit, onRefresh: () -> Unit, onExport: () -> Unit, onShare: () -> Unit,
) {
    val context = LocalContext.current
    fun go(vararg k: String) = open(k)
    when {
        key == "coach" -> CoachScreen(
            days, today, claudeOn, askFocus, autoNote,
            // A chip under the note opens that metric's page; Back comes back to Coach. Weekly km has no page: it opens Trends at the goal.
            onWhy = { k -> runCatching { Series.valueOf(k) }.getOrNull()?.let { go("detail:${it.name}") } ?: run { setFocus(k); go("trends") } },
            onSettings = { go("settings") },
            onClaude = { go("settings", "claude") },
            onTrends = { setFocus(null); go("trends") },
            onGoal = { go("settings", "goal") },
        )
        key == "trends" -> {
            val goalStatus = remember(goal, days) { goal?.let { GoalMath.status(it, days, today) } }
            TrendsScreen(
                days, today, goalStatus, focus, trendsList, onMetric = { setFocus(null); go("detail:${it.name}") },
                onGoal = { go("settings", "goal") }, onSettings = { go("settings") },
                onBack = { setFocus(null); back() },
            )
        }
        key.startsWith("detail:") -> DetailScreen(Series.valueOf(key.removePrefix("detail:")), days, today, onBack = back)
        key == "settings" -> SettingsScreen(
            days, today, goal, profile,
            onBack = back, onGoal = { go("goal") }, onProfile = { go("profile") }, onCoach = { go("claude") },
            onMorning = { go("morning") }, onKnows = { go("knows") }, onApps = { go("apps") },
            updated = updated, refreshing = loading, onRefresh = onRefresh,
            onAccess = { openHealthConnectSettings(context) }, onPrivacy = { go("privacy") },
        )
        key == "claude" -> CoachAiScreen(days, today, onBack = back, onChanged = onCoachChanged, onAdvanced = { go("advanced") })
        key == "goal" -> GoalScreen(days, today, onBack = back, onSaved = onGoalSaved)
        key == "profile" -> ProfileScreen(days, onBack = back, onSaved = onProfileSaved)
        key == "knows" -> KnowsScreen(onBack = back)
        key == "apps" -> AppsScreen(days, updated, onBack = back)
        key == "sees" -> AiSeesScreen(days, today, onBack = back)
        key == "requests" -> RequestsScreen(onBack = back)
        key == "advanced" -> CoachAdvancedScreen(onBack = back)
        key == "morning" -> MorningScreen(onBack = back, onCoach = { swapTop("claude") })
        key == "privacy" -> PrivacyScreen(
            onBack = back, onSees = { go("sees") }, onRequests = { go("requests") },
            exportNote = exportNote, canShare = canShare, onExport = onExport, onShare = onShare,
        )
    }
}
