package com.polso.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.roundToInt

/* ---------------- a small safe on this phone ---------------- */

/**
 * Encrypts text with a key that lives in the Android Keystore (the phone's hardware-backed safe).
 * The key never leaves the Keystore, so the stored text is useless without this phone.
 */
object Vault {
    private const val ALIAS = "polso_vault"
    private const val PREFS = "polso_vault"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun put(context: Context, name: String, value: String?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (value == null) { prefs.remove(name).apply(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = c.iv + c.doFinal(value.toByteArray())
        prefs.putString(name, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    /** Encrypts text for a file of its own (bigger things than fit nicely in settings). */
    fun seal(value: String): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(value.toByteArray())
    }

    /** The text inside [seal]'s bytes, or null if they can't be opened on this phone. */
    fun open(bytes: ByteArray): String? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(c.doFinal(bytes, 12, bytes.size - 12))
    } catch (_: Exception) { null }

    fun get(context: Context, name: String): String? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(name, null) ?: return null
        return try {
            val bytes = Base64.decode(raw, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            String(c.doFinal(bytes, 12, bytes.size - 12))
        } catch (_: Exception) { null }
    }
}

/* ---------------- what Claude may see ---------------- */

enum class Level(val title: String, val means: String) {
    OFF("Off", "Nothing is sent. Polso works only on this phone."),
    SUMMARIES("Summaries", "One line per day for the last 14 days (sleep, resting HR, breathing, oxygen, workouts, and from WHOOP deep and REM sleep, HRV, recovery and strain), " +
        "weekly averages for 8 weeks, your normal ranges, your goal, your age, height and latest weight if you added them, " +
        "what the coach knows about you, the last few days' notes and today's chat. " +
        "No times of day, no samples, no name or email, never your exact birth date."),
}

/** Prices in US dollars per million tokens (input, output), from Anthropic's price list. */
enum class Model(val id: String, val title: String, val cost: String, val inPrice: Double, val outPrice: Double) {
    HAIKU("claude-haiku-5-5", "Haiku 5.5", "fastest, well under 1 cent per note or answer", 0.10, 0.50),
    SONNET("claude-sonnet-5-5", "Sonnet 5.5", "about 1 cent per note or answer", 2.0, 10.0),
    OPUS("claude-opus-5-5", "Opus 5.5", "most careful, about 2 cents per note or answer", 4.0, 20.0),
}

/** Polso always asks Claude for medium effort, whatever the model. */
const val EFFORT = "medium"

data class Sent(val at: String, val level: String, val model: String, val chars: Int, val usd: Double = 0.0)

object ClaudeSettings {
    private const val PREFS = "polso_claude"
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasKey(c: Context) = Vault.get(c, "claude_key") != null
    fun setKey(c: Context, key: String?) = Vault.put(c, "claude_key", key?.trim()?.takeIf { it.isNotEmpty() })

    /** Optional: the Console workspace to use, for keys made outside a workspace. */
    fun workspace(c: Context) = cleanWorkspace(p(c).getString("workspace", "")!!)
    fun setWorkspace(c: Context, w: String) = p(c).edit().putString("workspace", cleanWorkspace(w)).apply()
    /** Keeps only the characters a Workspace ID can have. A copy from a phone browser can carry hidden characters
     *  (zero-width spaces, line breaks) that make the request fail before it ever reaches Claude. */
    fun cleanWorkspace(w: String) = w.filter { it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-' }
    fun looksLikeWorkspace(w: String) = cleanWorkspace(w).let { it.isEmpty() || it.startsWith("wrkspc_") }

    fun level(c: Context) = runCatching { Level.valueOf(p(c).getString("level", null)!!) }.getOrDefault(Level.OFF)
    fun setLevel(c: Context, l: Level) = p(c).edit().putString("level", l.name).apply()

    /** True when the coach uses Gemini Nano on the phone instead of Claude. */
    fun nano(c: Context) = p(c).getBoolean("nano", false)
    fun setNano(c: Context, v: Boolean) = p(c).edit().putBoolean("nano", v).apply()

    /** The coach is on: switched on, and Nano chosen or a Claude key saved. */
    fun coachOn(c: Context) = level(c) != Level.OFF && (nano(c) || hasKey(c))

    /** The name shown under notes: "Opus 5.5" or "Gemini Nano". */
    fun brainTitle(c: Context) = if (nano(c)) Nano.TITLE else model(c).title

    fun model(c: Context) = runCatching { Model.valueOf(p(c).getString("model", null)!!) }.getOrDefault(Model.OPUS)
    fun setModel(c: Context, m: Model) = p(c).edit().putString("model", m.name).apply()

    /** The last sends, newest first. Only when, what level, which model and how much: never the data itself. */
    fun log(c: Context): List<Sent> = p(c).getString("log", "")!!.lines().filter { it.isNotBlank() }.mapNotNull {
        val f = it.split('|')
        if (f.size >= 4) Sent(f[0], f[1], f[2], f[3].toIntOrNull() ?: 0, f.getOrNull(4)?.toDoubleOrNull() ?: 0.0) else null
    }
    fun addLog(c: Context, s: Sent) {
        fun line(x: Sent) = "${x.at}|${x.level}|${x.model}|${x.chars}|${x.usd}"
        val lines = listOf(line(s)) + log(c).map { line(it) }
        p(c).edit().putString("log", lines.take(200).joinToString("\n")).apply()
    }

    /** Estimated spend this calendar month, in dollars, from the tokens Claude reported. */
    fun spentThisMonth(c: Context): Double {
        val month = p(c).getString("month", "")
        val now = LocalDate.now().toString().take(7)
        return if (month == now) p(c).getFloat("spent", 0f).toDouble() else 0.0
    }
    fun addSpend(c: Context, usd: Double) {
        val total = spentThisMonth(c) + usd
        p(c).edit().putString("month", LocalDate.now().toString().take(7)).putFloat("spent", total.toFloat()).apply()
    }

    /** Set when Claude said the account has no credit left; cleared by the next answer that works. */
    fun noCredit(c: Context) = p(c).getBoolean("no_credit", false)
    fun setNoCredit(c: Context, v: Boolean) = p(c).edit().putBoolean("no_credit", v).apply()
    fun clearAll(c: Context) {
        setKey(c, null); p(c).edit().clear().apply()
    }
}

/* ---------------- the text Claude gets (also shown in "See what Claude gets") ---------------- */

object ClaudeData {
    private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)

    fun summaries(context: Context, days: List<Day>, today: LocalDate, back: Int = 14): String = buildString {
        appendLine("Today is ${today.format(dayFmt)}. A night's sleep belongs to the day the person woke up.")
        appendLine()
        val pr = Profiles.load(context)
        val w = latestWeight(days)
        val about = listOfNotNull(
            pr.age(today)?.let { "age $it" }, pr.heightCm?.let { "height $it cm" },
            w?.let { "weight %.1f kg (measured %s)".format(java.util.Locale.ENGLISH, it.kg, it.date.format(dayFmt)) },
        )
        if (about.isNotEmpty()) { appendLine("About the person: ${about.joinToString(", ")}."); appendLine() }
        Goals.load(context)?.let { g ->
            appendLine(GoalMath.status(g, days, today).forClaude)
            appendLine()
        }
        // Only what this person's watches measure: without WHOOP's API there are no deep sleep or HRV lines.
        val shown = Metric.entries.filter { m -> days.any { m.of(it) != null } }
        appendLine("Normal ranges (average ± one spread of up to 30 earlier days):")
        shown.forEach { m ->
            val n = HealthData.normal(days, m, today)
            appendLine("- ${m.title}: " + (n?.let { "${m.format(it.low)} to ${m.format(it.high)} (${it.days} days)" } ?: "not enough days yet"))
        }
        appendLine()
        appendLine("Last $back days (– means no data):")
        val recent = days.filter { it.date.isAfter(today.minusDays(back.toLong())) }
        for (d in recent) {
            val parts = shown.map { m -> "${m.title} " + (m.of(d)?.let { m.format(it) } ?: "–") } +
                listOfNotNull(d.strain?.let { "Day strain %.1f".format(java.util.Locale.ENGLISH, it) })
            val w = d.workouts.joinToString("; ") { workout(it) }
            appendLine("- ${d.date.format(dayFmt)}: ${parts.joinToString(", ")}" + if (w.isNotEmpty()) ". Workouts: $w" else "")
        }
        val weekWorkouts = recent.filter { it.date.isAfter(today.minusDays(7)) }.flatMap { it.workouts }
        appendLine()
        appendLine("Last 7 days: ${weekWorkouts.size} workouts, ${weekWorkouts.sumOf { it.minutes }} min, " +
            "%.1f km.".format(java.util.Locale.ENGLISH, weekWorkouts.sumOf { it.km ?: 0.0 }))
    }.trim()

    /** One workout in words, e.g. "Run 10.2 km 52 min 5:05 /km avg HR 148 …". [short] leaves out the finer details for older days. */
    private fun workout(wk: Workout, short: Boolean = false): String {
        val en = java.util.Locale.ENGLISH
        return listOfNotNull(wk.name, wk.km?.let { "%.1f km".format(en, it) }, "${wk.minutes} min",
            wk.paceSec?.let { "${it / 60}:${"%02d".format(it % 60)} /km" },
            wk.strain?.let { "strain %.1f".format(en, it) }, wk.avgHr?.let { "avg HR $it" },
            wk.maxHr?.takeIf { !short }?.let { "max HR $it" }, wk.hardMin?.takeIf { !short }?.let { "$it min in HR zones 4-5" },
            wk.cadence?.takeIf { !short }?.let { "cadence $it" }, wk.climbM?.let { "climb $it m" },
            if (short) wk.effectLabel?.let { "($it)" }
            else wk.effect?.let { "training effect %.1f".format(en, it) + (wk.effectLabel?.let { l -> " ($l)" } ?: "") },
            wk.vo2max?.takeIf { !short }?.let { "VO2max %.0f".format(en, it) }).joinToString(" ")
    }

    /**
     * The days before the last [back] days, back to [oldest] days ago, one short line each: so the coach can answer about
     * an older run or night ("how did my run at the end of September go?"). Kept short to keep the cost low:
     * the night's main numbers without units, and each workout without the finer details.
     */
    fun older(days: List<Day>, today: LocalDate, back: Int = 14, oldest: Int = 100): String = buildString {
        val shown = Metric.entries.filter { m -> days.any { m.of(it) != null } }
        val old = days.filter { !it.date.isAfter(today.minusDays(back.toLong())) && it.date.isAfter(today.minusDays(oldest.toLong())) }
            .filter { d -> d.workouts.isNotEmpty() || shown.any { it.of(d) != null } || d.strain != null }
        if (old.isEmpty()) return@buildString
        val cols = shown.map { it.title } + listOfNotNull("Day strain".takeIf { old.any { it.strain != null } })
        appendLine("Older days, short form, oldest first (${old.first().date.format(dayFmt)} to ${old.last().date.format(dayFmt)}).")
        appendLine("Each line: date, then ${cols.joinToString(", ")} (– = no data; sleep as hours:minutes), then workouts:")
        for (d in old) {
            val strain = if ("Day strain" in cols) listOf(d.strain?.let { "%.1f".format(java.util.Locale.ENGLISH, it) } ?: "–") else emptyList()
            val nums = shown.map { m -> m.of(d)?.let { short(m, it) } ?: "–" } + strain
            val w = d.workouts.joinToString("; ") { workout(it, short = true) }
            appendLine("- ${d.date.format(dayFmt)}: ${nums.joinToString(" ")}" + if (w.isNotEmpty()) ". $w" else "")
        }
    }.trim()

    /** A number without its unit: 7:10 for sleep, 52 for heart rate, 14.8 for breathing. */
    private fun short(m: Metric, v: Double): String = when (m) {
        Metric.SLEEP, Metric.DEEP_SLEEP, Metric.REM_SLEEP -> { val x = v.roundToInt(); "${x / 60}:${"%02d".format(x % 60)}" }
        Metric.BREATHING, Metric.OXYGEN -> "%.1f".format(java.util.Locale.ENGLISH, v)
        else -> v.roundToInt().toString()
    }
}

/* ---------------- asking Claude ---------------- */

object Claude {
    /**
     * Sends one conversation to Claude and returns its text. [turns] are (fromPerson, text), starting with the person.
     * Logs when, which model and the cost, never the text. Runs off the main thread.
     */
    suspend fun ask(context: Context, system: String, turns: List<Pair<Boolean, String>>, chars: Int): String = withContext(Dispatchers.IO) {
        val key = Vault.get(context, "claude_key") ?: error("No Claude key saved")
        val level = ClaudeSettings.level(context)
        check(level != Level.OFF) { "Claude is off" }
        val model = ClaudeSettings.model(context)

        val client = AnthropicOkHttpClient.builder().apiKey(key).timeout(Duration.ofSeconds(90)).apply {
            ClaudeSettings.workspace(context).takeIf { it.isNotEmpty() }?.let { putHeader("anthropic-workspace-id", it) }
        }.build()
        try {
            val params = MessageCreateParams.builder()
                .model(model.id)
                .maxTokens(4000L)
                .system(system)
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
                .apply { turns.forEach { (me, text) -> if (me) addUserMessage(text) else addAssistantMessage(text) } }
                .build()
            val at = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH))
            val response = try {
                client.messages().create(params)
            } catch (e: Exception) {
                ClaudeSettings.addLog(context, Sent(at, level.title, model.title, chars))
                if (isNoCredit(e)) ClaudeSettings.setNoCredit(context, true)
                throw e
            }
            val usage = response.usage()
            val usd = (usage.inputTokens() * model.inPrice + usage.outputTokens() * model.outPrice) / 1_000_000
            ClaudeSettings.addLog(context, Sent(at, level.title, model.title, chars, usd))
            ClaudeSettings.addSpend(context, usd)
            ClaudeSettings.setNoCredit(context, false)
            val text = response.content().mapNotNull { b -> b.text().orElse(null)?.text() }.joinToString("\n").trim()
            if (text.isEmpty()) error("Claude sent an empty answer")
            text
        } finally {
            client.close()
        }
    }

    fun isNoCredit(e: Throwable): Boolean = (e.message ?: "").lowercase().let { "credit balance" in it || "billing" in it }

    /** Turns an error into one line a person can act on. Pass [context] so the advice can take the saved settings into account. */
    fun explain(e: Throwable, context: Context? = null): String {
        val msg = (e.message ?: e.javaClass.simpleName)
        val low = msg.lowercase()
        val ws = context?.let { ClaudeSettings.workspace(it) }.orEmpty()
        return when {
            isNoCredit(e) -> "Your Claude credit has run out. Add credit in the Claude Console, then try again."
            // Only Claude's own "this key needs a workspace" answer. Other errors that mention a workspace are shown as they are.
            "anthropic-workspace-id" in low || "not scoped to a workspace" in low -> if (ws.isEmpty())
                "This key isn't inside a workspace. Paste your Workspace ID in Claude settings, " +
                    "or create the key from inside a workspace in the Claude Console."
            else "Claude didn't accept the Workspace ID saved in Claude settings. Copy it again from the key's page in the Claude Console " +
                "(the Workspace ID row), paste it, tap Save, then try again. Claude said: ${msg.take(200)}"
            "401" in msg || "authentication" in low -> "Claude refused the key. Check it in the Claude Console and paste it again."
            "429" in msg -> "Claude is busy or your limit is reached. Try again in a minute."
            e is java.net.UnknownHostException || e.cause is java.net.UnknownHostException -> "No internet connection."
            else -> "Claude didn't answer: ${msg.take(300)}"
        }
    }
}
