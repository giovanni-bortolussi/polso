package com.polso.app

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

    SubPage("Coach", onBack) {
        item {
            ListGroup {
                ToggleRow("Coach", if (on) "Claude writes notes and answers, with your own key" else "Off. Nothing leaves this phone.", on) { v ->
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
                        ListRow("Your key", "Saved, encrypted on this phone") {
                            TextButton(onClick = { ClaudeSettings.setKey(context, null); hasKey = false; onChanged() }) { Text("Remove", color = BadColor) }
                        }
                    } else Column(Modifier.padding(16.dp)) {
                        Text("Your key", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text("Create one in the Claude Console (console.anthropic.com → API keys) and paste it here. Set a monthly spend limit there too.",
                            style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = Muted)
                        Spacer(Modifier.height(10.dp))
                        androidx.compose.material3.OutlinedSecureTextField(keyField, placeholder = { Text("sk-ant-…") }, modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium)
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = { ClaudeSettings.setKey(context, keyText); keyField.clearText(); hasKey = ClaudeSettings.hasKey(context); onChanged() },
                            enabled = keyText.trim().length > 20) { Text("Save key") }
                    }
                    RowDivider()
                    Box {
                        ListRow("Model", value = model.title, onClick = { menu = true }) {
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Choose a model", tint = MaterialTheme.colorScheme.outline)
                        }
                        DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.medium, containerColor = CardColor) {
                            Model.entries.reversed().forEach { m ->
                                DropdownMenuItem(
                                    text = { Column { Text("Claude ${m.title}", fontWeight = FontWeight.Medium); Text(m.cost.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, color = Muted) } },
                                    trailingIcon = { if (model == m) Icon(Icons.Filled.Check, contentDescription = "Chosen") },
                                    onClick = { model = m; ClaudeSettings.setModel(context, m); menu = false; onChanged() },
                                )
                            }
                        }
                    }
                    RowDivider()
                    ListRow("Spent this month", value = "about $" + "%.2f".format(Locale.ENGLISH, ClaudeSettings.spentThisMonth(context)))
                }
            }
        item { Hint("The coach starts from a summary of your data and looks up more on this phone when it needs to, so an answer with lookups or charts costs a little more than a plain one.") }
        item { Spacer(Modifier.height(8.dp)) }
        item { ListGroup { ListRow("Advanced", "Effort and workspace ID", onClick = onAdvanced) } }
    }
}

/* ---------------- Coach › Advanced: the technical bits most people never need ---------------- */

@Composable
fun CoachAdvancedScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    SubPage("Advanced", onBack) {
            item { GroupLabel("Claude") }
            item {
                ListGroup {
                    ListRow("Effort", value = "${EFFORT.replaceFirstChar { it.uppercase() }}, always")
                    RowDivider()
                    var ws by remember { mutableStateOf(ClaudeSettings.workspace(context)) }
                    var saved by remember { mutableStateOf(false) }
                    Column(Modifier.padding(16.dp)) {
                        Text("Workspace ID (optional)", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text("Only needed if Claude says your key isn't inside a workspace. A workspace is a folder for your keys in the Claude Console. " +
                            "To make one: open the workspaces page, tap Create workspace, then copy its ID (it starts with wrkspc_) and paste it here.", style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp, color = Muted)
                        val uri = androidx.compose.ui.platform.LocalUriHandler.current
                        TextButton(onClick = { runCatching { uri.openUri("https://platform.claude.com/settings/workspaces") } },
                            contentPadding = PaddingValues(horizontal = 0.dp)) { Text("Open workspaces in the Claude Console") }
                        Spacer(Modifier.height(8.dp))
                        Row {
                            OutlinedTextField(ws, { ws = it; saved = false }, singleLine = true, placeholder = { Text("wrkspc_…") },
                                modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium)
                            TextButton(onClick = { ClaudeSettings.setWorkspace(context, ws); ws = ClaudeSettings.workspace(context); saved = true },
                                modifier = Modifier.padding(start = 4.dp, top = 6.dp)) {
                                Text(if (saved) "Saved" else "Save")
                            }
                        }
                        if (!ClaudeSettings.looksLikeWorkspace(ws)) Text("A Workspace ID starts with wrkspc_. Copy it from the Workspace ID row on your key's page.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                        else if (saved && ws.isNotEmpty()) Text("Saved. Go back to Coach and tap the button again to retry.",
                            style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            item { Hint("The spend is an estimate from what Claude reports. Set a monthly limit in the Claude Console.") }
    }
}
