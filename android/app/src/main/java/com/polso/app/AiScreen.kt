package com.polso.app

import androidx.compose.foundation.background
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

/* ---------------- Coach AI: on or off, and which AI ---------------- */

@Composable
fun CoachAiScreen(days: List<Day>, today: LocalDate, onBack: () -> Unit, onChanged: () -> Unit, onSees: () -> Unit, onRequests: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(ClaudeSettings.level(context) != Level.OFF) }
    var nano by remember { mutableStateOf(ClaudeSettings.nano(context)) }
    var model by remember { mutableStateOf(ClaudeSettings.model(context)) }
    var hasKey by remember { mutableStateOf(ClaudeSettings.hasKey(context)) }
    var keyText by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var nanoState by remember { mutableStateOf<Nano.State?>(null) }
    LaunchedEffect(nano, on) { if (nano && on) nanoState = Nano.state() }
    val log = remember(hasKey, on, nano) { ClaudeSettings.log(context) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { PageTitle("Coach AI", onBack) }
        item {
            ListGroup {
                ToggleRow("Enable coach", "Writes a note and answers your questions from your data, only when you tap.", on) { v ->
                    on = v; ClaudeSettings.setLevel(context, if (v) Level.SUMMARIES else Level.OFF); onChanged()
                }
            }
        }
        if (!on) {
            item { Text("The coach is off. Nothing leaves this phone.", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp)) }
            return@LazyColumn
        }

        item { GroupLabel("Model") }
        item {
            ListGroup {
                Box {
                    ListRow(if (nano) Nano.TITLE else "Claude ${model.title}", onClick = { menu = true }) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Choose a model", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(16.dp), containerColor = CardColor) {
                        Model.entries.reversed().forEach { m ->
                            DropdownMenuItem(
                                text = { Text("Claude ${m.title}", fontWeight = FontWeight.Medium) },
                                trailingIcon = { if (!nano && model == m) Icon(Icons.Filled.Check, contentDescription = "Chosen") },
                                onClick = { model = m; nano = false; ClaudeSettings.setModel(context, m); ClaudeSettings.setNano(context, false); menu = false; onChanged() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(Nano.TITLE, fontWeight = FontWeight.Medium) },
                            trailingIcon = { if (nano) Icon(Icons.Filled.Check, contentDescription = "Chosen") },
                            onClick = { nano = true; ClaudeSettings.setNano(context, true); menu = false; onChanged() },
                        )
                    }
                }
            }
        }
        item {
            Hint(if (nano) "Free and works offline. Simpler notes than Claude." else "Uses your own Claude key. ${model.cost.replaceFirstChar { it.uppercase() }}.")
        }

        if (nano) {
            item { GroupLabel(Nano.TITLE) }
            item {
                val prog by Nano.progress.collectAsState()
                val dlError by Nano.downloadError.collectAsState()
                var version by remember { mutableStateOf<String?>(null) }
                // Ask the phone again every few seconds while the model is downloading, so the status changes on its own.
                LaunchedEffect(nanoState, prog) {
                    while (nanoState == Nano.State.DOWNLOADING || prog != null) {
                        kotlinx.coroutines.delay(4000)
                        nanoState = Nano.state()
                        if (nanoState == Nano.State.READY) onChanged()
                    }
                    if (nanoState == Nano.State.READY) version = Nano.modelName()
                }
                val aicore = remember { Nano.aicoreVersion(context) }
                ListGroup {
                    val downloading = prog != null || nanoState == Nano.State.DOWNLOADING
                    ListRow("Status", when {
                        downloading && prog != null && prog!!.second > 0 ->
                            "Downloading… %d%% (%.1f of %.1f GB)".format(Locale.ENGLISH, (prog!!.first * 100 / prog!!.second).toInt(),
                                prog!!.first / 1e9, prog!!.second / 1e9)
                        downloading -> "Downloading… The phone hasn't said how far along yet."
                        else -> nanoState?.words ?: "Checking…"
                    })
                    if (downloading) {
                        val p = prog
                        if (p != null && p.second > 0) LinearProgressIndicator(progress = { (p.first.toFloat() / p.second).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp).height(6.dp).clip(CircleShape),
                            color = GoodColor, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh, drawStopIndicator = {})
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp).height(6.dp).clip(CircleShape),
                            color = GoodColor, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    }
                    dlError?.let { Text(it, fontSize = 13.sp, color = BadColor, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) }
                    if (nanoState == Nano.State.DOWNLOADABLE && prog == null) {
                        RowDivider()
                        TextButton(onClick = { Nano.startDownload() }, modifier = Modifier.padding(horizontal = 4.dp)) { Text("Download Gemini Nano") }
                    }
                    if (nanoState == Nano.State.READY) { RowDivider(); ListRow("Model", value = version ?: "Gemini Nano") }
                    RowDivider()
                    ListRow("Last updated", "When Polso last saw Gemini Nano or AICore change", value = NanoWatch.lastUpdated(context)
                        ?.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) ?: "No change seen yet")
                    RowDivider()
                    var tell by remember { mutableStateOf(NanoWatch.notifyOn(context)) }
                    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                        tell = ok; NanoWatch.setNotifyOn(context, ok)
                    }
                    ToggleRow("Tell me when it updates", "A note on Coach, and a phone notification. Polso checks once a day.", tell) { v ->
                        tell = v; NanoWatch.setNotifyOn(context, v)
                        if (v && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                    RowDivider()
                    ListRow("Google AICore", "The phone service that downloads and runs Gemini Nano", value = aicore?.substringBefore(".release") ?: "not found")
                    RowDivider()
                    Text("Nano is a small AI that runs on the phone. Nothing leaves it and it costs nothing. " +
                        "It reads one week of your data instead of two, its notes are simpler than Claude's, and it only answers while Polso is open. " +
                        "The download keeps going if you leave Polso.",
                        fontSize = 13.sp, lineHeight = 18.sp, color = Muted, modifier = Modifier.padding(16.dp))
                }
            }
        } else {
            item { GroupLabel("Claude") }
            item {
                ListGroup {
                    if (ClaudeSettings.noCredit(context)) Box(Modifier.padding(12.dp)) { NoCreditBanner() }
                    if (hasKey) {
                        ListRow("API key", "Saved, encrypted with this phone's Keystore") {
                            TextButton(onClick = { ClaudeSettings.setKey(context, null); hasKey = false; onChanged() }) { Text("Remove", color = BadColor) }
                        }
                    } else Column(Modifier.padding(16.dp)) {
                        Text("API key", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text("Create one in the Claude Console (console.anthropic.com → API keys) and paste it here. Set a monthly spend limit there too.",
                            fontSize = 13.sp, lineHeight = 18.sp, color = Muted)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(keyText, { keyText = it }, singleLine = true, placeholder = { Text("sk-ant-…") }, modifier = Modifier.fillMaxWidth(),
                            visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp))
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = { ClaudeSettings.setKey(context, keyText); keyText = ""; hasKey = ClaudeSettings.hasKey(context); onChanged() },
                            enabled = keyText.trim().length > 20) { Text("Save key") }
                    }
                    RowDivider()
                    ListRow("Spent this month", value = "about $" + "%.2f".format(Locale.ENGLISH, ClaudeSettings.spentThisMonth(context)))
                    RowDivider()
                    ListRow("Effort", value = "${EFFORT.replaceFirstChar { it.uppercase() }}, always")
                    RowDivider()
                    var ws by remember { mutableStateOf(ClaudeSettings.workspace(context)) }
                    var saved by remember { mutableStateOf(false) }
                    Column(Modifier.padding(16.dp)) {
                        Text("Workspace ID (optional)", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text("Only if Claude says the key isn't inside a workspace.", fontSize = 13.sp, color = Muted)
                        Spacer(Modifier.height(8.dp))
                        Row {
                            OutlinedTextField(ws, { ws = it; saved = false }, singleLine = true, placeholder = { Text("wrkspc_…") },
                                modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp))
                            TextButton(onClick = { ClaudeSettings.setWorkspace(context, ws); saved = true }, modifier = Modifier.padding(start = 4.dp, top = 6.dp)) {
                                Text(if (saved) "Saved" else "Save")
                            }
                        }
                    }
                }
            }
        }

        item { GroupLabel("Privacy") }
        item {
            ListGroup {
                ListRow("What the AI sees", "The exact text the coach gets, word for word", onClick = onSees)
                RowDivider()
                ListRow("Recent requests", log.firstOrNull()?.let { "Last one ${it.at} · ${log.size} kept" } ?: "Nothing sent yet", onClick = onRequests)
            }
        }
        item {
            Text("Polso sends data only when you tap, straight from this phone. With Claude it goes to Anthropic, which does not train on API data by default; " +
                "the spend is an estimate from what Claude reports. With Gemini Nano nothing leaves the phone.",
                fontSize = 12.5.sp, lineHeight = 18.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
        }
    }
}
