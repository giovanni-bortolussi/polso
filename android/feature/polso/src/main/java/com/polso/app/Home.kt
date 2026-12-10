package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.stringResource

import com.polso.ui.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/* ---------------- the home: five tabs (Today, Coach, Schedule, Trends, Memory) with a bottom bar ---------------- */

/** The two places a notification or the widget can open. */
enum class Tab(@androidx.annotation.StringRes val label: Int) { TODAY(R.string.tab_today), COACH(R.string.tab_coach) }

enum class HomeTab(@androidx.annotation.StringRes val label: Int) { TODAY(R.string.tab_today), COACH(R.string.tab_coach), SCHEDULE(R.string.tab_schedule), TRENDS(R.string.tab_trends) }

/** Claude's terracotta, for the coach's pill, the send button, today in Schedule and the plan's dashed edge. */
val ClaudeOrange = Color(0xFFC15F3C)

/** A line icon, drawn the way the mockups draw theirs: round ends, about 2 dp thick, tinted by [Icon]. */
fun lineIcon(name: String, vararg paths: String, width: Float = 1.9f) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    paths.forEach { addPath(addPathNodes(it), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
}.build()

val NewChatIcon = lineIcon("NewChat", "M12 4H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-6", "M17.5 3.5a2.1 2.1 0 0 1 3 3L12 15l-4 1 1-4z")
val BookmarkIcon = lineIcon("Bookmark", "M6 3h12v18l-6-4-6 4z", width = 1.8f)
val ChatIcon = lineIcon("Chat", "M4 5h16v11H9l-5 4z")
val CalendarIcon = lineIcon("Calendar", "M7 5h10a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3z", "M4 10h16M9 3v4M15 3v4")
val TrendLineIcon = lineIcon("TrendLine", "M4 17l5-5 4 3 7-8")
val ThermometerIcon = lineIcon("Thermometer", "M14 14.8V5a2 2 0 1 0-4 0v9.8a4 4 0 1 0 4 0z", width = 2f)
val ChevronDownIcon = lineIcon("ChevronDown", "M6 9l6 6 6-6", width = 2f)
val ChevronRightIcon = lineIcon("ChevronRight", "M9 6l6 6-6 6", width = 2f)
val CloseIcon = lineIcon("Close", "M6 6l12 12M18 6L6 18", width = 2f)
val PlusIcon = lineIcon("Plus", "M12 5v14M5 12h14", width = 2.2f)
val CheckIcon = lineIcon("Check", "M5 12l5 5 9-10", width = 2.2f)
val SendUpIcon = lineIcon("SendUp", "M12 19V5M5 12l7-7 7 7", width = 2.2f)
val BackIcon = lineIcon("Back", "M19 12H5M11 6l-6 6 6 6", width = 2f)

/** Green, grey and red chips: a soft fill with darker words, by day and by night. */
@Composable fun chipBg(t: Tone): Color = when (t) {
    Tone.GOOD -> if (isDark()) Color(0xFF1F3D2E) else Color(0xFFDDF2E5)
    Tone.BAD -> if (isDark()) Color(0xFF45222A) else Color(0xFFFBE3E7)
    Tone.FLAT -> MaterialTheme.colorScheme.surfaceContainerHigh
}
@Composable fun chipInk(t: Tone): Color = when (t) {
    Tone.GOOD -> GoodText
    Tone.BAD -> if (isDark()) Color(0xFFFF8A9B) else Color(0xFFA12A3E)
    Tone.FLAT -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun ToneChip(text: String, tone: Tone, modifier: Modifier = Modifier, big: Boolean = false) {
    Text(text, fontSize = if (big) 13.sp else 12.sp, fontWeight = FontWeight.Bold, color = chipInk(tone), maxLines = 1, softWrap = false,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(chipBg(tone)).padding(horizontal = if (big) 10.dp else 8.dp, vertical = 4.dp))
}

/** The small solid "Claude" pill. */
@Composable
fun ClaudePill() {
    Text("Claude", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(ClaudeOrange).padding(horizontal = 10.dp, vertical = 3.dp))
}

/** A round 48 dp button on a tab's header, in a soft grey, with a tooltip on long press. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoundIconButton(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true, tooltip: String? = null) {
    val cs = MaterialTheme.colorScheme
    val button = @Composable {
        androidx.compose.material3.FilledTonalIconButton(
            onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp), shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
            colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(containerColor = cs.surfaceContainerHigh, contentColor = cs.onSurface),
        ) { Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp)) }
    }
    if (tooltip == null) button() else TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(androidx.compose.material3.TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(tooltip) } }, state = rememberTooltipState(),
    ) { button() }
}

/** The round avatar at the top right of every tab: opens Settings. */
@Composable
fun AvatarButton(onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.FilledTonalIconButton(
        onClick = onClick, modifier = Modifier.size(48.dp), shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
        colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(containerColor = cs.tertiaryContainer, contentColor = cs.onTertiaryContainer),
    ) { Icon(Icons.Filled.Person, contentDescription = stringResource(R.string.cd_settings), modifier = Modifier.size(24.dp)) }
}

/**
 * A tab's header, the same on every tab: the big title, a quiet line under it, and buttons on the right with the avatar
 * last. Every part has a fixed place and height, so moving between tabs the title and the avatar never move, even on a tab
 * with no line under its title.
 */
@Composable
fun TabHeader(title: String, sub: String?, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Box(Modifier.height(48.dp), contentAlignment = Alignment.CenterStart) {
                Text(title, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1, modifier = Modifier.semantics { heading() })
            }
            Text(sub ?: "", fontSize = 13.sp, lineHeight = 18.sp, color = Muted, maxLines = 1, modifier = Modifier.height(18.dp))
        }
        // The buttons sit on the title's line, so the avatar is in the same spot on every tab.
        Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

/**
 * The five tabs and the bar under them. Settings opens from the avatar on each tab. [draft] is a question another tab
 * put in the Coach's Ask field ("Ask coach about this run"): the Coach tab takes it, then clears it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    tab: HomeTab, onTab: (HomeTab) -> Unit, draft: MutableState<String?>,
    days: List<Day>, today: LocalDate, claudeOn: Boolean, askFocus: Boolean, autoNote: Boolean,
    onSettings: () -> Unit, onClaude: () -> Unit, onTrend: (String) -> Unit,
    trendRange: TrendRange, onTrendRange: (TrendRange) -> Unit, onAgenda: () -> Unit = {}, onMemory: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    // Back on any other tab goes to Today first, then leaves the app.
    androidx.activity.compose.BackHandler(enabled = LocalPageOnTop.current && tab != HomeTab.TODAY) { onTab(HomeTab.TODAY) }
    fun ask(text: String) { draft.value = text; onTab(HomeTab.COACH) }
    Column(Modifier.fillMaxSize().background(cs.background)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                HomeTab.TODAY -> TodayTab(days, today, claudeOn, autoNote, onSettings = onSettings, onClaude = onClaude, onAsk = { ask("") }, onAgenda = onAgenda)
                HomeTab.COACH -> CoachTab(days, today, claudeOn, askFocus, draft, onSettings = onSettings, onClaude = onClaude, onToday = { onTab(HomeTab.TODAY) })
                HomeTab.SCHEDULE -> ScheduleTab(days, today, onSettings = onSettings, onAsk = ::ask, onMemory = onMemory)
                HomeTab.TRENDS -> TrendsTab(days, today, trendRange, onTrendRange, onSettings = onSettings, onOpen = onTrend)
            }
        }
        // The bar steps aside while the keyboard is up, so the Ask field sits right on the keyboard.
        if (!WindowInsets.isImeVisible) NavigationBar(containerColor = cs.surfaceContainer) {
            HomeTab.entries.forEach { t ->
                val on = t == tab
                NavigationBarItem(
                    selected = on, onClick = { onTab(t) },
                    icon = { Icon(when (t) { HomeTab.TODAY -> SunIcon; HomeTab.COACH -> ChatIcon; HomeTab.SCHEDULE -> CalendarIcon; HomeTab.TRENDS -> TrendLineIcon }, contentDescription = null, modifier = Modifier.size(22.dp)) },
                    label = { Text(stringResource(t.label), fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium) },
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = cs.primary, selectedIconColor = cs.onPrimary, selectedTextColor = cs.onSurface,
                        unselectedIconColor = cs.onSurfaceVariant, unselectedTextColor = cs.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

/** A small round dot. */
@Composable
fun Dot(color: Color, size: Int = 8) { Box(Modifier.size(size.dp).clip(CircleShape).background(color)) }

@Composable
fun Gap(h: Int) = Spacer(Modifier.size(h.dp))
