package com.polso.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.key
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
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
    /**
     * The intent that opened Polso, or the latest one: Polso runs as a single screen (launchMode singleTask), so a tap on the
     * widget or a notification reaches this same screen instead of stacking another Coach on top (which made Back
     * show Coach again before leaving the app).
     */
    private val opened = mutableStateOf<Intent?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        opened.value = intent
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opened.value = intent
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
            ) { PolsoApp(opened.value) }
        }
    }
}

enum class Tab(val label: String) { COACH("Coach"), TRENDS("Trends") }

fun tabIcon(t: Tab) = when (t) { Tab.COACH -> SparkleIcon; Tab.TRENDS -> TrendIcon }

/* ---------------- moving between pages ---------------- */

/**
 * Polso's pages as a stack: Coach at the bottom, each page opened on top of the one it was opened from.
 * Keys: "coach", "trends", "detail:<SERIES>", "settings", "claude", "goal", "profile",
 * and the smaller pages "knows", "apps", "sees", "requests", "advanced", "morning", "privacy", "whoop", "garmin".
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
    // Back from signing in to WHOOP in the browser.
    if (Whoop.isCallback(launch?.data)) { add("settings"); add("whoop") }
}

/** What the last WHOOP sign-in said, shown on Settings › WHOOP. */
private val whoopNote = mutableStateOf<String?>(null)

/** Material's emphasized easing: quick to start, long gentle landing. */
private val EmphasizedDecelerate = androidx.compose.animation.core.CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val EmphasizedAccelerate = androidx.compose.animation.core.CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

/** Which move is playing between the top two pages. */
private enum class Move { NONE, OPEN, BACK }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PolsoApp(launch: Intent?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    /** The intent Polso was first started with; later ones (widget, notifications) arrive as [launch]. */
    val first = remember { launch }
    /** Sample-data mode for screenshots: started with the "demo" extra, never by a normal tap. */
    val demo = remember { first?.getBooleanExtra("demo", false) == true }
    /** Opened from the widget's "Ask your coach": Coach tab with the keyboard up. */
    val askFocus = remember(launch) { launch?.getBooleanExtra("ask", false) == true }
    /** Opened from a "your note is waiting" notification: write today's note straight away. */
    val autoNote = remember(launch) { launch?.getBooleanExtra("brief", false) == true }
    val sdk = remember { HealthConnectClient.getSdkStatus(context) }
    val client = remember { if (sdk == HealthConnectClient.SDK_AVAILABLE) HealthConnectClient.getOrCreate(context) else null }

    var allowed by remember { mutableStateOf<Boolean?>(null) }
    var days by remember { mutableStateOf<List<Day>?>(null) }
    var loading by remember { mutableStateOf(false) }
    val stack = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() })) {
        startStack(launch).toMutableStateList()
    }
    // Opened again from the widget or a notification while Polso is open: go where that intent asks (a plain launcher tap keeps your place).
    androidx.compose.runtime.LaunchedEffect(launch) {
        if (launch !== first && launch != null && (launch.hasExtra("tab") || launch.hasExtra("page") || launch.hasExtra("ask") || launch.hasExtra("brief") || Whoop.isCallback(launch.data))) {
            stack.clear(); stack.addAll(startStack(launch))
        }
        // Finish the WHOOP sign-in once, then forget the link so turning the phone doesn't try it again.
        launch?.data?.takeIf { Whoop.isCallback(it) }?.let { uri ->
            launch.data = null
            whoopNote.value = "Signing in…"
            val err = Whoop.finishSignIn(context, uri)
            if (err != null) whoopNote.value = err
            else {
                whoopNote.value = "Signed in. Saving your last 90 days from WHOOP…"
                whoopNote.value = WhoopSync.maybe(context, force = true)?.let { "Signed in, but saving failed: $it" }
                    ?: "Signed in. Saved ${WhoopStore.load(context).nights} nights from WHOOP."
            }
        }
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
            days = try { WhoopMerge.apply(GarminMerge.apply(HealthData.load(c), GarminStore.load(context)), WhoopStore.load(context)) } catch (e: Exception) { days ?: emptyList() }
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
            // New nights, recoveries and workouts from WHOOP, at most every 15 minutes.
            if (!demo) {
                val before = WhoopSync.lastOk(context)
                WhoopSync.maybe(context)
                // Something new arrived: read the days again so Coach and Trends use it.
                if (WhoopSync.lastOk(context) != before) reload()
                // New activities from Garmin, same rhythm.
                val garminBefore = GarminSync.lastOk(context)
                GarminSync.maybe(context)
                if (GarminSync.lastOk(context) != garminBefore) reload()
            }
        }
        onPauseOrDispose { job.cancel() }
    }

    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        scope.launch { reload() }
    }
    fun askAccess() { client?.let { ask.launch(HealthExport.permissions(it) + HealthData.permissions) } }

    /*
     * The stack, and the move between its top two pages. Both stay composed, so going back only slides a page that is
     * already drawn into view (by button or by swipe), and nothing has to be built while the animation plays.
     * The moves are drawn with graphics layers only, so a frame of animation never recomposes a page.
     */
    val pages = rememberSaveableStateHolder()
    var move by remember { mutableStateOf(Move.NONE) }
    val progress = remember { Animatable(1f) }
    var moving by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    /** Ends the move that is playing, if any, at its last frame. */
    fun settle() {
        moving?.cancel(); moving = null
        if (move == Move.BACK && stack.size > 1) pages.removeState(stack.removeAt(stack.lastIndex))
        move = Move.NONE
    }
    fun open(vararg keys: String) {
        settle()
        stack.addAll(keys); move = Move.OPEN
        moving = scope.launch {
            progress.snapTo(0f)
            // Let the new page be built and laid out first (still invisible), so the slide starts on a ready page and never skips frames.
            androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }
            progress.animateTo(1f, tween(300, easing = EmphasizedDecelerate))
            move = Move.NONE
        }
    }
    fun back() {
        if (stack.size < 2) return
        settle()
        move = Move.BACK
        moving = scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(250, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            // A page you leave starts fresh next time, as before; the pages below keep their scroll and fields.
            pages.removeState(stack.removeAt(stack.lastIndex)); move = Move.NONE
        }
    }
    /** Swaps the top page for another one, like Morning note's "Coach AI" button. */
    fun swapTop(key: String) { settle(); pages.removeState(stack.removeAt(stack.lastIndex)); open(key) }

    // Predictive back: while the finger moves, the page follows it; letting go finishes the move, cancelling puts the page back.
    PredictiveBackHandler(enabled = stack.size > 1 && allowed == true && days != null) { events ->
        settle()
        move = Move.BACK
        progress.snapTo(0f)
        try {
            events.collect { e -> progress.snapTo(e.progress) }
            progress.animateTo(1f, tween(((1f - progress.value) * 250).toInt().coerceAtLeast(60), easing = androidx.compose.animation.core.LinearOutSlowInEasing))
            pages.removeState(stack.removeAt(stack.lastIndex)); move = Move.NONE
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            scope.launch { progress.animateTo(0f, tween(200)); move = Move.NONE }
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
        } else Box(Modifier.fillMaxSize()) {
            val layers = stack.takeLast(2)
            layers.forEachIndexed { i, key ->
                val isTop = i == layers.lastIndex
                key(key) {
                // The page below stays composed, so its own back handling (like Coach's "back to today") is switched off meanwhile.
                androidx.compose.runtime.CompositionLocalProvider(LocalPageOnTop provides isTop) {
                pages.SaveableStateProvider(key) {
                    // Edge to edge: lists scroll behind the transparent gesture bar (they add its height at their end).
                    // Only the pages with a Save button pinned at the bottom keep clear of it.
                    val pinned = key == "goal" || key == "profile"
                    Box(Modifier.fillMaxSize()
                        // The page below is kept ready but not placed (so not drawn or touchable) until a move needs it.
                        .layout { m, c -> val p = m.measure(c); layout(p.width, p.height) { if (isTop || move != Move.NONE) p.place(0, 0) } }
                        .graphicsLayer {
                            val p = progress.value
                            when {
                                // Opening (Material's shared X axis): the new page slides in from the right and fades up; the one below drifts left.
                                move == Move.OPEN && isTop -> { translationX = (1f - p) * size.width / 5f; alpha = (p * 2.5f).coerceAtMost(1f) }
                                move == Move.OPEN -> { translationX = -p * size.width / 12f }
                                // Going back: the page shrinks toward the edge with rounded corners, staying solid until the very end;
                                // the page below slides back into place.
                                move == Move.BACK && isTop -> {
                                    val s = 1f - 0.1f * p; scaleX = s; scaleY = s
                                    translationX = p * size.width / 10f
                                    alpha = if (p < 0.8f) 1f else ((1f - p) / 0.2f)
                                    shape = RoundedCornerShape((32f * (p * 4f).coerceAtMost(1f)).dp); clip = true
                                }
                                move == Move.BACK -> { translationX = -(1f - p) * size.width / 12f }
                                else -> {}
                            }
                        }
                        // Every page is opaque, so the one sliding over never shows through. Coach draws its sky behind the status bar itself.
                        .background(MaterialTheme.colorScheme.background)
                        .then(when {
                            key == "coach" -> Modifier
                            // The other pages draw Material's top bar behind the status bar themselves, so its colour reaches the top edge.
                            pinned -> Modifier.navigationBarsPadding().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.displayCutout.only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal))
                            else -> Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.displayCutout.only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal))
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
            onMorning = { go("morning") }, onKnows = { go("knows") }, onApps = { go("apps") }, onWhoop = { go("whoop") }, onGarmin = { go("garmin") },
            updated = updated, refreshing = loading, onRefresh = onRefresh,
            onAccess = { openHealthConnectSettings(context) }, onPrivacy = { go("privacy") },
        )
        key == "claude" -> CoachAiScreen(days, today, onBack = back, onChanged = onCoachChanged, onAdvanced = { go("advanced") })
        key == "goal" -> GoalScreen(days, today, onBack = back, onSaved = onGoalSaved)
        key == "profile" -> ProfileScreen(days, onBack = back, onSaved = onProfileSaved)
        key == "knows" -> KnowsScreen(onBack = back)
        key == "apps" -> AppsScreen(days, updated, onBack = back)
        key == "whoop" -> WhoopScreen(whoopNote.value, onBack = back)
        key == "garmin" -> GarminScreen(onBack = back)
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
