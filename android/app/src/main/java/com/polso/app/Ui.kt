package com.polso.app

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

private fun TextStyle.inter() = copy(fontFamily = Inter)

val PolsoType = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.inter(), displayMedium = t.displayMedium.inter(), displaySmall = t.displaySmall.inter(),
        headlineLarge = t.headlineLarge.inter(), headlineMedium = t.headlineMedium.inter(), headlineSmall = t.headlineSmall.inter(),
        titleLarge = t.titleLarge.inter(), titleMedium = t.titleMedium.inter(), titleSmall = t.titleSmall.inter(),
        bodyLarge = t.bodyLarge.inter(), bodyMedium = t.bodyMedium.inter(), bodySmall = t.bodySmall.inter(),
        labelLarge = t.labelLarge.inter(), labelMedium = t.labelMedium.inter(), labelSmall = t.labelSmall.inter(),
    )
}

@Composable
internal fun isDark() = MaterialTheme.colorScheme.background.red < 0.5f

/** The surface of a card or grouped list: white in light mode, a lifted grey in dark mode. */
internal val CardColor @Composable get() = if (isDark()) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest

/** Green when a number moves the good way, red the bad way. */
internal val GoodColor @Composable get() = if (isDark()) Color(0xFF6FD69A) else Color(0xFF1E9457)
internal val BadColor @Composable get() = if (isDark()) Color(0xFFFF8A9B) else Color(0xFFC4314B)
internal val FlatColor @Composable get() = MaterialTheme.colorScheme.outline

@Composable
internal fun toneColor(t: Tone) = when (t) { Tone.GOOD -> GoodColor; Tone.BAD -> BadColor; Tone.FLAT -> FlatColor }

/**
 * A big page title, with a small line above it (a date or a range), an optional pill next to that line, and the settings gear.
 * It sits fixed at the top of each tab with the same margins, so the title and the gear never move between tabs.
 */
@Composable
internal fun BigTitle(title: String, over: String?, onSettings: (() -> Unit)?, overColor: Color = Muted, pill: (@Composable () -> Unit)? = null, onTrends: (() -> Unit)? = null,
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
                over?.let { Text(it, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = overColor, maxLines = 1) }
                overPill?.let { Spacer(Modifier.width(8.dp)); it() }
            }
            // The pill sits next to the big title, where there is always room, and never wraps.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, color = MaterialTheme.colorScheme.onBackground)
                pill?.let { Spacer(Modifier.width(10.dp)); it() }
            }
        }
        // Trends sits just left of the gear, in the same round style.
        onTrends?.let {
            IconButton(onClick = it, modifier = Modifier.padding(bottom = 2.dp, end = 8.dp).clip(CircleShape).background(CardColor.copy(alpha = 0.6f))) {
                Icon(TrendIcon, contentDescription = "Trends", tint = MaterialTheme.colorScheme.onBackground)
            }
        }
        onSettings?.let {
            IconButton(onClick = it, modifier = Modifier.padding(bottom = 2.dp).clip(CircleShape).background(CardColor.copy(alpha = 0.6f))) {
                Icon(Icons.Outlined.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onBackground)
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
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        trailing?.let { Spacer(Modifier.width(10.dp)); it() }
    }
}

/** Rows grouped on one rounded surface, like iOS Settings or Apple Health. */
@Composable
internal fun ListGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardColor), content = content)
}

@Composable
internal fun GroupLabel(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp))
}

@Composable
internal fun RowDivider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

/** One row: a title, a quiet line under it, and on the right a value, a chevron or anything else. */
@Composable
internal fun ListRow(title: String, sub: String? = null, value: String? = null, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            sub?.let { Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = Muted) }
        }
        value?.let { Spacer(Modifier.width(12.dp)); Text(it, fontSize = 14.sp, color = Muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp)) }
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
 * A small solid pill with the name of the AI that wrote something: Google blue for Gemini Nano, terracotta for Claude.
 * Solid colours with white text, the same by day and by night, so it stands out on any bubble or card.
 */
@Composable
internal fun ModelPill(model: String, modifier: Modifier = Modifier) {
    val nano = model == Nano.TITLE
    val bg = if (nano) Color(0xFF1A73E8) else Color(0xFFC15F3C)
    Text(if (nano || model.startsWith("Claude")) model else "Claude $model", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false,
        modifier = modifier.clip(androidx.compose.foundation.shape.CircleShape).background(bg).padding(horizontal = 9.dp, vertical = 3.dp))
}

/**
 * A quiet grey line under a message: when it was sent or arrived, and for the coach's, which AI wrote it.
 * "12:14 · by Claude", "by Gemini Nano", or just "12:15" under yours.
 */
@Composable
internal fun ModelBy(model: String?, modifier: Modifier = Modifier, at: java.time.LocalDateTime? = null, end: Boolean = false) {
    val parts = listOfNotNull(at?.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")),
        model?.let { "by " + (if (it == Nano.TITLE) it else "Claude") })
    if (parts.isEmpty()) return
    Text(parts.joinToString(" · "), fontSize = 11.5.sp, color = Muted, maxLines = 1,
        modifier = modifier.padding(start = if (end) 0.dp else 6.dp, end = if (end) 6.dp else 0.dp, top = 4.dp))
}
