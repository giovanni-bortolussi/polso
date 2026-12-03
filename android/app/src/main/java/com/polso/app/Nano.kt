package com.polso.app

import android.content.Context
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import java.time.LocalDateTime
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter

/* ---------------- Gemini Nano: the AI that runs on the phone itself ---------------- */

/**
 * Gemini Nano through Google's ML Kit Prompt API. Nothing leaves the phone and nothing is paid.
 * Nano is small: it reads under about 4000 tokens, so it gets a shorter summary than Claude.
 * It only answers while Polso is on screen (Android blocks it in the background).
 */
object Nano {
    enum class State(val words: String) {
        READY("Ready on this phone"),
        DOWNLOADABLE("Needs a one-time download from Google"),
        DOWNLOADING("Downloading…"),
        UNAVAILABLE("Not available on this phone"),
    }

    const val TITLE = "Gemini Nano"

    private val client by lazy { Generation.getClient() }

    suspend fun state(): State = try {
        when (client.checkStatus()) {
            FeatureStatus.AVAILABLE -> State.READY
            FeatureStatus.DOWNLOADABLE -> State.DOWNLOADABLE
            FeatureStatus.DOWNLOADING -> State.DOWNLOADING
            else -> State.UNAVAILABLE
        }
    } catch (_: Throwable) { State.UNAVAILABLE }

    /** Download progress, kept outside any screen so it survives leaving the page: bytes so far and total (0 if unknown). */
    val progress = kotlinx.coroutines.flow.MutableStateFlow<Pair<Long, Long>?>(null)
    val downloadError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    /** Starts the one-time model download; Google's AICore does the work. */
    fun startDownload() {
        if (progress.value != null) return
        progress.value = 0L to 0L; downloadError.value = null
        scope.launch {
            var total = 0L
            try {
                client.download().collect { s ->
                    when (s) {
                        is DownloadStatus.DownloadStarted -> { total = s.bytesToDownload; progress.value = 0L to total }
                        is DownloadStatus.DownloadProgress -> progress.value = s.totalBytesDownloaded to total
                        is DownloadStatus.DownloadFailed -> throw s.e
                        else -> {}
                    }
                }
            } catch (e: Exception) { downloadError.value = "Download failed: ${explain(e)}" }
            progress.value = null
        }
    }

    /** The model's own name as Google reports it (for example nano-v3), if the API tells us. */
    suspend fun modelName(): String? = try { client.getBaseModelName().takeIf { it.isNotBlank() } } catch (_: Throwable) { null }

    /** The version of Google AICore, the phone service that holds and runs Gemini Nano. */
    fun aicoreVersion(context: Context): String? = try {
        context.packageManager.getPackageInfo("com.google.android.aicore", 0).versionName
    } catch (_: Throwable) { null }

    /** One answer from Nano. [turns] are (fromPerson, text), as for Claude. */
    suspend fun ask(context: Context, system: String, turns: List<Pair<Boolean, String>>, chars: Int): String {
        if (state() != State.READY) error("Gemini Nano isn't ready on this phone. Open Settings, then Coach AI.")
        // Nano has no chat roles: write the conversation as one text and let it continue as the coach.
        val prompt = buildString {
            appendLine(system); appendLine()
            turns.forEach { (me, t) -> appendLine(if (me) "PERSON:" else "COACH:"); appendLine(t); appendLine() }
            append("COACH:")
        }
        val at = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH))
        ClaudeSettings.addLog(context, Sent(at, "On this phone", TITLE, chars, 0.0))
        val response = client.generateContent(generateContentRequest(TextPart(prompt)) {
            temperature = 0.4f
            maxOutputTokens = 700
        })
        val text = response.candidates.firstOrNull()?.text?.trim().orEmpty()
        if (text.isEmpty()) error("Gemini Nano sent an empty answer")
        return text
    }

    fun explain(e: Throwable): String {
        val msg = e.message ?: e.javaClass.simpleName
        return when {
            "BACKGROUND" in msg.uppercase() -> "Gemini Nano only answers while Polso is open. Try again."
            "BUSY" in msg.uppercase() || "QUOTA" in msg.uppercase() -> "Gemini Nano is busy. Try again in a minute."
            else -> msg.take(300)
        }
    }
}

/** The coach's brain: Claude through your key, or Gemini Nano on the phone. */
object CoachAI {
    suspend fun ask(c: Context, system: String, turns: List<Pair<Boolean, String>>, chars: Int, nano: Boolean = ClaudeSettings.nano(c)): String =
        if (nano) Nano.ask(c, system, if (turns.size > 7) listOf(turns.first()) + turns.takeLast(6) else turns, chars) else Claude.ask(c, system, turns, chars)

    fun explain(c: Context, e: Throwable) = if (ClaudeSettings.nano(c)) Nano.explain(e) else Claude.explain(e, c)
}
