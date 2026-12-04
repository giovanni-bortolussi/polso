package com.polso.app

import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* ---------------- Polso's look: one font, calm neutrals, colour only where it means something ---------------- */

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/**
 * Polso's type scale: Material 3's named roles, in Inter, at the sizes Polso's screens use.
 * Screens pick a role (`style = MaterialTheme.typography.bodySmall`) instead of a size, so every page shares one rhythm.
 */
private fun role(size: Float, line: Float, weight: FontWeight = FontWeight.Normal, tracking: Float = 0f) =
    TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp)

val PolsoType = Typography(
    displayLarge = role(57f, 64f, tracking = -1f),
    displayMedium = role(52f, 58f, FontWeight.Bold, -1f),      // the big number on a metric's page
    displaySmall = role(34f, 40f, FontWeight.Bold, -0.8f),
    headlineLarge = role(30f, 36f, FontWeight.Bold, -0.6f),    // page titles: Coach, Trends
    headlineMedium = role(26f, 32f, FontWeight.Bold, -0.4f),   // numbers on trend cards
    headlineSmall = role(24f, 30f, FontWeight.Bold, -0.4f),    // sub-page titles
    titleLarge = role(21f, 26f, FontWeight.Bold, -0.3f),       // the note's headline, sheet titles
    titleMedium = role(18f, 24f, FontWeight.SemiBold),
    titleSmall = role(16f, 22f, FontWeight.SemiBold),          // card titles
    bodyLarge = role(15f, 22f, tracking = 0.15f),              // running text
    bodyMedium = role(14f, 20f, tracking = 0.15f),
    bodySmall = role(13f, 18f, tracking = 0.2f),               // quiet lines under a title
    labelLarge = role(14f, 20f, FontWeight.Medium, 0.1f),      // buttons
    labelMedium = role(12.5f, 16f, tracking = 0.2f),   // captions, small labels
    labelSmall = role(11f, 16f, tracking = 0.3f),      // the smallest labels
)

/** The name on notes and answers written by the phone's own AI, before Polso became Claude only. */
internal const val OLD_NANO = "Gemini Nano"

/** False for a page kept ready under the one on screen: it must not react to Back or grab focus. */
val LocalPageOnTop = androidx.compose.runtime.compositionLocalOf { true }

/** Polso's corners, from small to large, used by every Material component and card. */
val PolsoShapes = androidx.compose.material3.Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Polso's pill button: a Material 3 Expressive button (it squeezes a little when pressed, has a 48 dp touch area and reads as a button
 * to TalkBack): filled in the theme's primary colour, or [soft] on the page's own background.
 */
@Composable
internal fun PolsoButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, soft: Boolean = false, small: Boolean = false, softColor: Color? = null) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Button(
        onClick = onClick, modifier = if (small) modifier.heightIn(min = 32.dp) else modifier.heightIn(min = 44.dp),
        shapes = androidx.compose.material3.ButtonDefaults.shapes(),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = if (soft) softColor ?: cs.background else cs.primary, contentColor = if (soft) cs.onSurface else cs.onPrimary,
        ),
        contentPadding = if (small) PaddingValues(horizontal = 12.dp, vertical = 4.dp) else PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(text, fontSize = if (small) 12.5.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The outlined version, for a secondary action like "+ Add your own session". */
@Composable
internal fun PolsoOutlinedButton(text: String, onClick: () -> Unit, line: Color, modifier: Modifier = Modifier) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick, modifier = modifier, shapes = androidx.compose.material3.ButtonDefaults.shapes(),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, line),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) { Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) }
}

/** A round icon button on the page's header, in a soft tint; it squeezes into a rounded square when pressed. */
@Composable
internal fun HeaderIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.material3.FilledTonalIconButton(
        onClick = onClick, modifier = modifier, shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
        colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = CardColor.copy(alpha = 0.6f), contentColor = MaterialTheme.colorScheme.onBackground,
        ),
        content = content,
    )
}

/** Space at the end of a list: [extra] plus the gesture bar's height, so the last row can scroll clear of it. */
@Composable
internal fun endPadding(extra: Dp) = extra + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

@Composable
internal fun isDark() = MaterialTheme.colorScheme.background.red < 0.5f

/** The surface of a card or grouped list: white in light mode, a lifted grey in dark mode. */
internal val CardColor @Composable get() = if (isDark()) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest

/** Green when a number moves the good way, red the bad way. */
internal val GoodColor @Composable get() = if (isDark()) Color(0xFF6FD69A) else Color(0xFF1E9457)
internal val BadColor @Composable get() = if (isDark()) Color(0xFFFF8A9B) else Color(0xFFC4314B)
/** Steady: a quiet grey that still reads as text (4.5:1 or better). */
internal val FlatColor @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
internal fun toneColor(t: Tone) = when (t) { Tone.GOOD -> GoodColor; Tone.BAD -> BadColor; Tone.FLAT -> FlatColor }

/**
 * A big page title, with a small line above it (a date or a range), an optional pill next to that line, and the settings gear.
 * It sits fixed at the top of each tab with the same margins, so the title and the gear never move between tabs.
 */
@Composable
internal fun BigTitle(title: String, over: String?, onSettings: (() -> Unit)?, overColor: Color = Muted, pill: (@Composable () -> Unit)? = null,
                      overPill: (@Composable () -> Unit)? = null, onBack: (() -> Unit)? = null) {
    // The same row on every top page, so the title and the gear never move between them; a back arrow only adds itself in front.
    Row(Modifier.fillMaxWidth().padding(start = if (onBack != null) 4.dp else 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
        onBack?.let {
            IconButton(onClick = it, modifier = Modifier.padding(bottom = 2.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground)
            }
        }
        Column(Modifier.weight(1f)) {
            // A fixed height, so the Today pill appearing next to the date never makes the header taller (and the gear never moves).
            Row(Modifier.height(26.dp), verticalAlignment = Alignment.CenterVertically) {
                over?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = overColor, maxLines = 1) }
                overPill?.let { Spacer(Modifier.width(8.dp)); it() }
            }
            // The pill sits next to the big title, where there is always room, and never wraps.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineLarge, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() })
                pill?.let { Spacer(Modifier.width(10.dp)); it() }
            }
        }
        onSettings?.let {
            HeaderIconButton(onClick = it, modifier = Modifier.padding(bottom = 2.dp)) {
                Icon(Icons.Outlined.Settings, contentDescription = "Settings")
            }
        }
    }
}

/** A sub-page title with a back arrow. */
@Composable
internal fun PageTitle(title: String, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground) }
        // One line: long titles like "What the coach knows" fit, and only cut off with "…" as a last resort.
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
        trailing?.let { Spacer(Modifier.width(10.dp)); it() }
    }
}

/** True inside a [ListGroup], where rows are separate tiles and [RowDivider] draws nothing. */
private val LocalInGroup = androidx.compose.runtime.staticCompositionLocalOf { false }

/** A row tile's own corners inside a [ListGroup]; the group's clip rounds the outer ones. */
internal val RowTileShape = RoundedCornerShape(4.dp)

/**
 * Rows grouped the way Android 16 and Pixel's Settings draw them: each row is its own tile, 2 dp apart, with large
 * rounded corners on the outside of the group and small ones between rows.
 */
@Composable
internal fun ListGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val tile = CardColor
    // Where the column put each row, recorded while it arranges them, so the tiles can be drawn behind exactly those rows.
    val rows = androidx.compose.runtime.remember { TileRows() }
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).drawBehind {
            val outer = 20.dp.toPx(); val inner = 4.dp.toPx()
            val n = rows.tops.size
            for (i in 0 until n) {
                val top = if (i == 0) outer else inner
                val bottom = if (i == n - 1) outer else inner
                val path = androidx.compose.ui.graphics.Path().apply {
                    addRoundRect(androidx.compose.ui.geometry.RoundRect(
                        0f, rows.tops[i].toFloat(), size.width, (rows.tops[i] + rows.heights[i]).toFloat(),
                        topLeftCornerRadius = androidx.compose.ui.geometry.CornerRadius(top), topRightCornerRadius = androidx.compose.ui.geometry.CornerRadius(top),
                        bottomLeftCornerRadius = androidx.compose.ui.geometry.CornerRadius(bottom), bottomRightCornerRadius = androidx.compose.ui.geometry.CornerRadius(bottom),
                    ))
                }
                drawPath(path, tile)
            }
        },
        verticalArrangement = rows.arrangement(2.dp),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalInGroup provides true) { content() }
    }
}

/** Remembers the rows' places from the column's arrangement (rows of zero height are skipped). */
private class TileRows {
    var tops: List<Int> = emptyList(); var heights: List<Int> = emptyList()
    fun arrangement(gap: Dp) = object : androidx.compose.foundation.layout.Arrangement.Vertical {
        override val spacing = gap
        override fun androidx.compose.ui.unit.Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
            val g = gap.roundToPx(); var y = 0
            val t = mutableListOf<Int>(); val h = mutableListOf<Int>()
            sizes.forEachIndexed { i, size ->
                outPositions[i] = y
                if (size > 0) { t += y; h += size; y += size + g }
            }
            tops = t; heights = h
        }
    }
}

@Composable
internal fun GroupLabel(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = Muted, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp).semantics { heading() })
}

@Composable
internal fun RowDivider() {
    // Inside a ListGroup the rows are separate tiles; the gap between them is the divider.
    if (LocalInGroup.current) return
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

/** One row: a title, a quiet line under it, and on the right a value, a chevron or anything else. */
@Composable
internal fun ListRow(title: String, sub: String? = null, value: String? = null, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(
        // Clipped to the tile's own small corners, so the press highlight has the tile's shape.
        Modifier.fillMaxWidth().let { if (onClick != null) it.clip(RowTileShape).clickable(role = Role.Button, onClick = onClick) else it }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = Muted) }
        }
        value?.let { Spacer(Modifier.width(12.dp)); Text(it, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp)) }
        trailing?.let { Spacer(Modifier.width(12.dp)); it() }
        if (onClick != null && trailing == null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(22.dp))
    }
}

@Composable
internal fun ToggleRow(title: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    ListRow(title, sub, onClick = { onChange(!on) }) {
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary, checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedBorderColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

/**
 * A small solid pill with the name of the AI that wrote something, in Claude's terracotta.
 * Solid colours with white text, the same by day and by night, so it stands out on any bubble or card.
 */
@Composable
internal fun ModelPill(model: String, modifier: Modifier = Modifier) {
    // Notes written before Polso was Claude only keep the name of the AI that wrote them.
    val claude = model != OLD_NANO
    val bg = if (claude) Color(0xFFC15F3C) else Color(0xFF1A73E8)
    Text(if (!claude || model.startsWith("Claude")) model else "Claude $model", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false,
        modifier = modifier.clip(androidx.compose.foundation.shape.CircleShape).background(bg).padding(horizontal = 9.dp, vertical = 3.dp))
}

/**
 * A quiet grey line under a message: when it was sent or arrived, and for the coach's, which AI wrote it.
 * "12:14 · by Claude", "by Gemini Nano", or just "12:15" under yours.
 */
@Composable
internal fun ModelBy(model: String?, modifier: Modifier = Modifier, at: java.time.LocalDateTime? = null, end: Boolean = false) {
    val parts = listOfNotNull(at?.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")),
        model?.let { "by " + (if (it == OLD_NANO) it else "Claude") })
    if (parts.isEmpty()) return
    Text(parts.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1,
        modifier = modifier.padding(start = if (end) 0.dp else 6.dp, end = if (end) 6.dp else 0.dp, top = 4.dp))
}

/**
 * A Material 3 progress bar as Pixel apps draw it: rounded, with a small gap between the filled part and the track,
 * and the stop dot at the end of the track that marks 100%.
 */
@Composable
internal fun PolsoProgress(share: Double, color: Color, modifier: Modifier = Modifier) {
    androidx.compose.material3.LinearProgressIndicator(
        progress = { share.toFloat().coerceIn(0f, 1f) }, modifier = modifier.fillMaxWidth().height(6.dp),
        color = color, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
}
