package com.polso.app

import com.polso.ui.*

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

/* Pieces of Polso's look that carry the coach's own meaning: trend tones and the name of the AI that wrote a note. */

/** The name on notes and answers written by the phone's own AI, before Polso became Claude only. */
const val OLD_NANO = "Gemini Nano"

@Composable
fun toneColor(t: Tone) = when (t) { Tone.GOOD -> GoodColor; Tone.BAD -> BadColor; Tone.FLAT -> FlatColor }

/**
 * A small solid pill with the name of the AI that wrote something, in Claude's terracotta.
 * Solid colours with white text, the same by day and by night, so it stands out on any bubble or card.
 */
@Composable
fun ModelPill(model: String, modifier: Modifier = Modifier) {

/**
 * A quiet grey line under a message: when it was sent or arrived, and for the coach's, which AI wrote it.
 * "12:14 · by Claude", "by Gemini Nano", or just "12:15" under yours.
 */
@Composable
fun ModelBy(model: String?, modifier: Modifier = Modifier, at: java.time.LocalDateTime? = null, end: Boolean = false) {

/** Polso's one screen. It lives in the app module, so notifications and the widget open it by name. */
const val MAIN_SCREEN = "com.polso.app.MainActivity"

/** An intent that opens Polso's screen (add extras such as "tab" to choose where). */
fun openApp(c: android.content.Context): android.content.Intent = android.content.Intent().setClassName(c, MAIN_SCREEN)
