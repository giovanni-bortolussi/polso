package com.polso.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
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
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import android.content.Context
import androidx.lifecycle.compose.LifecycleResumeEffect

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

/**
 * Material 3 Expressive: springy motion and Polso's shape scale for every Material component.
 * Colours come from the wallpaper (Material You), like Pixel's own apps. Green, red and the coach's note colours stay fixed
 * everywhere, because they carry meaning. Polso's own calm neutrals ([LightColors], [DarkColors]) are kept for screenshots that
 * should not depend on a wallpaper.
 */
@Composable
fun PolsoTheme(dark: Boolean, wallpaper: Boolean = true, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        wallpaper -> if (dark) androidx.compose.material3.dynamicDarkColorScheme(ctx) else androidx.compose.material3.dynamicLightColorScheme(ctx)
        else -> if (dark) DarkColors else LightColors
    }
    androidx.compose.material3.MaterialExpressiveTheme(
        colorScheme = scheme, typography = PolsoType, shapes = PolsoShapes,
        motionScheme = androidx.compose.material3.MotionScheme.expressive(), content = content,
    )
}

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

    override fun onStart() { super.onStart(); AppVisible.now = true }
    override fun onStop() { super.onStop(); AppVisible.now = false }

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
            PolsoTheme(dark) { PolsoApp(opened.value) }
        }
    }
}

enum class Tab(val label: String) { TODAY("Today"), COACH("Coach") }

/** What the tabs share across pages: the tab shown, a question for the coach, and the Trends range. */
class HomeState(val tab: HomeTab, val onTab: (HomeTab) -> Unit, val draft: androidx.compose.runtime.MutableState<String?>, val range: TrendRange, val onRange: (TrendRange) -> Unit)

/** The tab an intent asks for ("tab" extra: TODAY, COACH, SCHEDULE or TRENDS; MEMORY, the old tab, opens Settings › What the coach remembers). */
private fun tabFrom(i: Intent?): HomeTab? = i?.getStringExtra("tab")?.let { t -> HomeTab.entries.firstOrNull { it.name.equals(t, true) } }

/* ---------------- moving between pages ---------------- */

/**
 * Polso's pages as a stack: Coach at the bottom, each page opened on top of the one it was opened from.
 * Keys: "home" (the tabs), "settings", "claude", "profile", "trend:NAME",
 * and the smaller pages "notifications", "data", "lookups", "sees", "requests", "advanced", "privacy", "whoop", "garmin", "weather", "agenda".
 * ("coach", "goal" and "morning" are the old pages, no longer opened from Settings.)
 */
private fun startStack(launch: Intent?): List<String> = buildList {
    add("home")
    val page = launch?.getStringExtra("page")
    when {
        page == null -> {}
        page == "settings" -> add("settings")
        page in setOf("claude", "profile", "whoop", "garmin", "weather", "agenda", "memory") -> { add("settings"); add(page) }
        page == "data" -> { add("settings"); add("privacy"); add("data") }
        launch?.getStringExtra("tab").equals("MEMORY", ignoreCase = true) -> { add("settings"); add("memory") }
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
    val demo = remember { (first?.getBooleanExtra("demo", false) == true && Demo.allowed(context)).also { if (it) Demo.slowSeconds = first?.getIntExtra("slow", 0) ?: 0 } }
    /** Opened from the widget's "Ask your coach": Coach tab with the keyboard up. */
    val askFocus = remember(launch) { launch?.getBooleanExtra("ask", false) == true }
    /** Opened from a "your note is waiting" notification: Today, writing today's note straight away. */
    val autoNote = remember(launch) { launch?.getBooleanExtra("brief", false) == true }
    var days by remember { mutableStateOf<List<Day>?>(null) }
    var loading by remember { mutableStateOf(false) }
    val stack = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() })) {
        startStack(launch).toMutableStateList()
    }
    /** The tab shown under the bottom bar; the widget opens Schedule. */
    var tab by rememberSaveable { mutableStateOf(tabFrom(launch) ?: HomeTab.TODAY) }
    /** A question another tab put in the Coach's Ask field. */
    val draft = remember { mutableStateOf<String?>(null) }
    var trendRange by rememberSaveable { mutableStateOf(TrendRange.LAST_14) }
    // Opened again from the widget or a notification while Polso is open: go where that intent asks (a plain launcher tap keeps your place).
    androidx.compose.runtime.LaunchedEffect(launch) {
        if (launch !== first && launch != null && (launch.hasExtra("tab") || launch.hasExtra("page") || launch.hasExtra("ask") || launch.hasExtra("brief") || Whoop.isCallback(launch.data))) {
            val want = startStack(launch)
            if (stack.toList() != want) { stack.clear(); stack.addAll(want) }
            tabFrom(launch)?.let { tab = it }
            if (launch.getBooleanExtra("ask", false)) tab = HomeTab.COACH
            if (launch.getBooleanExtra("brief", false)) tab = HomeTab.TODAY
        }
        // From a "Your coach answered" notification: Coach, scrolled to that answer.
        launch?.getStringExtra("answer")?.let { a ->
            launch.removeExtra("answer")
            runCatching { java.time.LocalDateTime.parse(a) }.getOrNull()?.let { CoachJobs.showAnswer.value = it }
        }
        // Finish the WHOOP sign-in once, then forget the link so turning the phone doesn't try it again.
        launch?.data?.takeIf { Whoop.isCallback(it) }?.let { uri ->
            launch.data = null
            whoopNote.value = "Signing in…"
            val err = Whoop.finishSignIn(context, uri)
            if (err != null) whoopNote.value = err
            else {
                whoopNote.value = "Signed in. Saving everything since January 2025 from WHOOP (about a minute)…"
                whoopNote.value = WhoopSync.maybe(context, force = true)?.let { "Signed in, but saving failed: $it" }
                    ?: "Signed in. Saved ${WhoopStore.load(context).nights} nights from WHOOP."
            }
        }
    }
    var updated by remember { mutableStateOf<String?>(null) }
    var goal by remember { mutableStateOf(Goals.load(context)) }
    var profile by remember { mutableStateOf(Profiles.load(context)) }
    var claudeOn by remember { mutableStateOf(ClaudeSettings.coachOn(context)) }

    suspend fun reload() {
        val t = LocalDate.now()
        // A goal from the old Settings › Goal page becomes a note in Memory's Goals group, once.
        Goals.migrate(context)
        if (demo) {
            // Sample records, built off the main thread, then used by every screen and by the coach's lookups.
            val sample = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                Demo.llm = DemoLlm
                Data.override = Demo.raw(t)
                Demo.days(t)
            }
            Demo.seed(context, t)
            goal = Goals.load(context); profile = Profiles.load(context)
            claudeOn = true
            days = sample
            updated = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            WidgetData.refresh(context, sample, t)
            CoachJobs.version.value++
            return
        }
        loading = true
        // Reading and decrypting the saved WHOOP and Garmin records can take a moment: not on the main thread.
        val loaded = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { HealthData.load(context) } } catch (e: Exception) { days ?: emptyList() }
        days = loaded
        updated = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        loading = false
        WidgetData.refresh(context, loaded, t)
    }
    // Read the saved records again every time Polso comes back to the screen, then ask WHOOP and Garmin for anything new.
    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            runCatching { WidgetData.publishPreview(context) }
            runCatching { com.polso.ritmo.RitmoWidget.publishPreview(context) }
            if (!demo) MorningBrief.schedule(context)
            reload()
            // An answer that failed while you were away is asked again, once (after the reload, so it has your days).
            CoachJobs.resumed(context)
            // New nights, recoveries and workouts from WHOOP, at most every 15 minutes.
            if (!demo) {
                val before = WhoopSync.lastOk(context)
                WhoopSync.maybe(context)
                // Something new arrived: read the days again so the coach uses it.
                if (WhoopSync.lastOk(context) != before) reload()
                // New activities from Garmin, same rhythm.
                val garminBefore = GarminSync.lastOk(context)
                GarminSync.maybe(context)
                if (GarminSync.lastOk(context) != garminBefore) reload()
                // The weather at new runs, the home city's nights and its forecast (at most every 3 hours).
                if (WeatherSync.maybe(context)) reload()
                // Then the detail of the runs that have none yet (km splits, heart rate along the way), newest first.
                GarminDetailSync.maybe(context)
            }
        }
        onPauseOrDispose { job.cancel() }
    }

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
        // A page is on the stack once only: a quick second tap on the same button must not open it twice.
        val fresh = keys.filter { it !in stack }
        if (fresh.isEmpty()) return
        stack.addAll(fresh); move = Move.OPEN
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
    PredictiveBackHandler(enabled = stack.size > 1 && days != null) { events ->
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
    ) { pad ->
        val ready = days != null
        // pad is zero (no insets given to the Scaffold): every page handles the system bars itself.
        if (!ready) Box(Modifier.fillMaxSize().padding(pad).systemBarsPadding()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.LoadingIndicator() }
        } else Box(Modifier.fillMaxSize().padding(pad)) {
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
                            key == "home" -> Modifier
                            // The other pages draw Material's top bar behind the status bar themselves, so its colour reaches the top edge.
                            pinned -> Modifier.navigationBarsPadding().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.displayCutout.only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal))
                            else -> Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.displayCutout.only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal))
                        })) {
                    Page(
                        key, days!!, today, claudeOn, askFocus, autoNote, goal, profile, updated, loading,
                        HomeState(tab, { tab = it }, draft, trendRange, { trendRange = it }),
                        open = ::open, back = ::back, swapTop = ::swapTop,
                        onGoalSaved = {
                            goal = Goals.load(context); back()
                            scope.launch { WidgetData.refresh(context, days!!, today) }
                        },
                        onProfileSaved = { profile = Profiles.load(context); back() },
                        onCoachChanged = {
                            claudeOn = ClaudeSettings.coachOn(context)
                            MorningBrief.schedule(context)
                            scope.launch { WidgetData.refresh(context, days!!, today) }
                        },
                        onRefresh = {
                            scope.launch {
                                reload()
                                if (!demo) { WhoopSync.maybe(context, force = true); GarminSync.maybe(context, force = true); WeatherSync.maybe(context, force = true); reload(); GarminDetailSync.maybe(context) }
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
    updated: String?, loading: Boolean, home: HomeState,
    open: (Array<out String>) -> Unit, back: () -> Unit, swapTop: (String) -> Unit,
    onGoalSaved: () -> Unit, onProfileSaved: () -> Unit, onCoachChanged: () -> Unit, onRefresh: () -> Unit,
) {
    fun go(vararg k: String) = open(k)
    /** From a sub-page: back to the tabs, with a question waiting in the Coach's Ask field. */
    fun askCoach(text: String) { home.draft.value = text; home.onTab(HomeTab.COACH); back() }
    if (key.startsWith("trend:")) {
        TrendDetailPage(key.removePrefix("trend:"), days, today, home.range, home.onRange, onBack = back, onAsk = ::askCoach)
        return
    }
    when (key) {
        "home" -> HomeScreen(
            home.tab, home.onTab, home.draft, days, today, claudeOn, askFocus, autoNote,
            onSettings = { go("settings") }, onClaude = { go("settings", "claude") },
            onTrend = { go("trend:" + it) }, trendRange = home.range, onTrendRange = home.onRange,
            onAgenda = { go("settings", "agenda") }, onMemory = { go("settings", "memory") },
        )
        "coach" -> CoachScreen(
            days, today, claudeOn, askFocus, autoNote,
            onSettings = { go("settings") },
            onClaude = { go("settings", "claude") },
            onGoal = { go("settings", "goal") },
            onSources = { go("settings") },
        )
        "settings" -> SettingsScreen(
            today, profile,
            onBack = back, onProfile = { go("profile") }, onCoach = { go("claude") }, onNotifications = { go("notifications") },
            onWhoop = { go("whoop") }, onGarmin = { go("garmin") }, onWeather = { go("weather") }, onAgenda = { go("agenda") }, onMemory = { go("memory") },
            updated = updated, refreshing = loading, onRefresh = onRefresh, onPrivacy = { go("privacy") },
        )
        "claude" -> CoachAiScreen(days, today, onBack = back, onChanged = onCoachChanged, onAdvanced = { go("advanced") })
        "goal" -> GoalScreen(days, today, onBack = back, onSaved = onGoalSaved)
        "profile" -> ProfileScreen(days, onBack = back, onSaved = onProfileSaved)
        "data" -> DataScreen(onBack = back)
        "whoop" -> WhoopScreen(whoopNote.value, onBack = back)
        "garmin" -> GarminScreen(onBack = back)
        "weather" -> WeatherScreen(onBack = back)
        "agenda" -> AgendaScreen(onBack = back)
        "memory" -> MemoryScreen(today, onBack = back)
        "sees" -> AiSeesScreen(days, today, onBack = back)
        "requests" -> RequestsScreen(onBack = back)
        "advanced" -> CoachAdvancedScreen(onBack = back)
        "morning" -> MorningScreen(onBack = back, onCoach = { swapTop("claude") })
        "privacy" -> PrivacyScreen(onBack = back, onSees = { go("sees") }, onRequests = { go("requests") }, onData = { go("data") }, onLookups = { go("lookups") })
        "lookups" -> LookupsScreen(onBack = back)
        "notifications" -> NotificationsScreen(onBack = back)
    }
}
