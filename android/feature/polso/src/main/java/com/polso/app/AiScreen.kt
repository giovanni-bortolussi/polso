package com.polso.app

import com.polso.feature.polso.R

import androidx.compose.ui.res.stringResource

import com.polso.ui.*

import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.background
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale


/* ---------------- Coach: on or off, and who writes the notes ---------------- */

@Composable
fun CoachAiScreen(days: List<Day>, today: LocalDate, onBack: () -> Unit, onChanged: () -> Unit, onAdvanced: () -> Unit) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(ClaudeSettings.level(context) != Level.OFF) }
    var model by remember { mutableStateOf(ClaudeSettings.model(context)) }
    var hasKey by remember { mutableStateOf(ClaudeSettings.hasKey(context)) }
    val keyField = androidx.compose.foundation.text.input.rememberTextFieldState()
    val keyText = keyField.text.toString()
    var menu by remember { mutableStateOf(false) }

    SubPage(stringResource(R.string.settings_coach), onBack) {
        item {
            ListGroup {
                ToggleRow(stringResource(R.string.settings_coach), stringResource(if (on) R.string.ai_coach_on_sub else R.string.ai_coach_off_sub), on) { v ->
                    on = v; ClaudeSettings.setLevel(context, if (v) Level.SUMMARIES else Level.OFF); onChanged()
                }
            }
        }
        if (!on) return@SubPage

        item { GroupLabel("Claude") }
        item {
            ListGroup {
                if (ClaudeSettings.noCredit(context)) Box(Modifier.padding(12.dp)) { NoCreditBanner() }
                if (hasKey) {
                    ListRow(stringResource(R.string.ai_your_key), stringResource(R.string.ai_key_saved)) {
                        TextButton(onClick = { ClaudeSettings.setKey(context, null); hasKey = false; onChanged() }) { Text(stringResource(R.string.ai_remove), color = BadColor) }
                    }
                } else Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.ai_your_key), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.ai_key_help),
                        style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = Muted)
                    Spacer(Modifier.height(10.dp))
                    androidx.compose.material3.OutlinedSecureTextField(keyField, placeholder = { Text("sk-ant-…") }, modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { ClaudeSettings.setKey(context, keyText); keyField.clearText(); hasKey = ClaudeSettings.hasKey(context); onChanged() },
                        enabled = keyText.trim().length > 20) { Text(stringResource(R.string.ai_save_key)) }
                }
                RowDivider()
                Box {
                    ListRow(stringResource(R.string.ai_model), value = model.title, onClick = { menu = true }) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.ai_choose_model), tint = MaterialTheme.colorScheme.outline)
                    }
                    DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.medium, containerColor = CardColor) {
                        Model.entries.reversed().forEach { m ->
                            DropdownMenuItem(
                                text = { Column { Text("Claude ${m.title}", fontWeight = FontWeight.Medium); Text(stringResource(m.cost).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, color = Muted) } },
                                trailingIcon = { if (model == m) Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.ai_chosen)) },
                                onClick = { model = m; ClaudeSettings.setModel(context, m); menu = false; onChanged() },
                            )
                        }
                    }
                }
                RowDivider()
                ListRow(stringResource(R.string.ai_spent), value = stringResource(R.string.ai_spent_value, "%.2f".format(screenLocale(), ClaudeSettings.spentThisMonth(context))))
            }
        }
        item { Hint(stringResource(R.string.ai_lookups_hint)) }
        item { Spacer(Modifier.height(8.dp)) }
        item { ListGroup { ListRow(stringResource(R.string.ai_advanced), stringResource(R.string.ai_advanced_sub), onClick = onAdvanced) } }
    }
}

/* ---------------- Coach › Advanced: the technical bits most people never need ---------------- */

@Composable
fun CoachAdvancedScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    SubPage(stringResource(R.string.ai_advanced), onBack) {
            item { GroupLabel("Claude") }
            item {
                ListGroup {
                    ListRow(stringResource(R.string.ai_effort), value = stringResource(R.string.ai_effort_value, stringResource(R.string.ai_effort_medium)))
                    RowDivider()
                    var ws by remember { mutableStateOf(ClaudeSettings.workspace(context)) }
                    var saved by remember { mutableStateOf(false) }
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.ai_ws), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(stringResource(R.string.ai_ws_help), style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = Muted)
                        val uri = androidx.compose.ui.platform.LocalUriHandler.current
                        TextButton(onClick = { runCatching { uri.openUri("https://platform.claude.com/settings/workspaces") } },
                            contentPadding = PaddingValues(horizontal = 0.dp)) { Text(stringResource(R.string.ai_ws_open)) }
                        Spacer(Modifier.height(8.dp))
                        Row {
                            OutlinedTextField(ws, { ws = it; saved = false }, singleLine = true, placeholder = { Text("wrkspc_…") },
                                modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium)
                            TextButton(onClick = { ClaudeSettings.setWorkspace(context, ws); ws = ClaudeSettings.workspace(context); saved = true },
                                modifier = Modifier.padding(start = 4.dp, top = 6.dp)) {
                                Text(stringResource(if (saved) R.string.ai_saved else R.string.f_save))
                            }
                        }
                        if (!ClaudeSettings.looksLikeWorkspace(ws)) Text(stringResource(R.string.ai_ws_bad),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                        else if (saved && ws.isNotEmpty()) Text(stringResource(R.string.ai_ws_saved),
                            style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            item { Hint(stringResource(R.string.ai_spend_hint)) }
    }
}
