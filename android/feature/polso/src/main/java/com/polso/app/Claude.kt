package com.polso.app

import com.polso.ui.*

import androidx.core.content.edit
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.polso.core.Agent
import com.polso.core.Answer
import com.polso.core.Llm
import com.polso.core.Msg
import com.polso.core.Part
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/* ---------------- a small safe on this phone ---------------- */

/**
 * Encrypts text with a key that lives in the Android Keystore (the phone's hardware-backed safe).
 * The key never leaves the Keystore, so the stored text is useless without this phone.
 */
object Vault {
    private const val ALIAS = "polso_vault"
    private const val PREFS = "polso_vault"

    /** The key's handle, fetched from the Keystore once: asking the Keystore for it on every read is slow. */
    @Volatile private var cached: SecretKey? = null
    /** Which names hold something this phone can open, so screens can ask "is a key saved?" without decrypting each time. */
    private val present = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** One at a time: two threads that both found no key would each make one, and the second would make the first one's data unreadable. */
    private fun key(): SecretKey = cached ?: synchronized(this) {
        cached?.let { return it }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val have = (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        val key = have ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
        cached = key
        key
    }

    fun put(context: Context, name: String, value: String?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (value == null) { prefs.edit { remove(name) }; present[name] = false; return }
        prefs.edit { putString(name, Base64.encodeToString(seal(value), Base64.NO_WRAP)) }
        present[name] = true
    }

    /** Encrypts text for a file of its own (bigger things than fit nicely in settings). */
    fun seal(value: String): ByteArray = sealBytes(value.toByteArray(Charsets.UTF_8))

    /** Encrypts bytes for a file of its own. */
    fun sealBytes(value: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(value)
    }

    /** The bytes inside [sealBytes]'s (or [seal]'s) bytes, or null if they can't be opened on this phone. */
    fun openBytes(bytes: ByteArray): ByteArray? = try {
        if (bytes.size < 28) null else {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            c.doFinal(bytes, 12, bytes.size - 12)
        }
    } catch (_: Exception) { null }

    /** The text inside [seal]'s bytes, or null if they can't be opened on this phone. */
    fun open(bytes: ByteArray): String? = try {
        // 12 bytes of nonce, then at least the 16-byte check GCM adds: anything shorter is not ours.
        if (bytes.size < 28) null else {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            String(c.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }
    } catch (_: Exception) { null }

    fun get(context: Context, name: String): String? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(name, null)
        val text = raw?.let { runCatching { open(Base64.decode(it, Base64.NO_WRAP)) }.getOrNull() }
        present[name] = text != null
        return text
    }

    /** Is something readable saved under [name]? Decrypts the first time only, then remembers the answer. */
    fun has(context: Context, name: String): Boolean = present[name] ?: (get(context, name) != null)
}

/* ---------------- what Claude may see ---------------- */

enum class Level(val title: String, val means: String) {
    OFF("Off", "Nothing is sent. Polso works only on this phone."),
    SUMMARIES("Summaries", "A summary of your WHOOP and Garmin data: the last 14 days day by day, 40 weeks week by week, your last 150 runs, and your normal ranges. " +
        "Also your goals, your age and height if you added them, what the coach knows about you, the last few days' notes and today's chat. " +
        "When the summary is not enough, Claude can look things up in your data on this phone: only the rows it asks for are sent. " +
        "No positions, no name or email, never your exact birth date."),
}

/** Prices in US dollars per million tokens (input, output, and input read back from Claude's cache), from Anthropic's price list. */
enum class Model(val id: String, val title: String, val cost: String, val inPrice: Double, val outPrice: Double, val cacheReadPrice: Double) {
    HAIKU("claude-haiku-5-5", "Haiku 5.5", "fastest, well under 1 cent per note or answer", 0.10, 0.50, 0.01),
    SONNET("claude-sonnet-5-5", "Sonnet 5.5", "about 1 cent per note or answer", 2.0, 10.0, 0.10),
    OPUS("claude-opus-5-5", "Opus 5.5", "most careful, about 2 cents per note or answer", 4.0, 20.0, 0.20),
}

/** Polso always asks Claude for medium effort, whatever the model. */
const val EFFORT = "medium"

data class Sent(val at: String, val level: String, val model: String, val chars: Int, val usd: Double = 0.0)

object ClaudeSettings {
    private const val PREFS = "polso_claude"
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasKey(c: Context) = Vault.has(c, "claude_key")
    fun setKey(c: Context, key: String?) = Vault.put(c, "claude_key", key?.trim()?.takeIf { it.isNotEmpty() })

    /** Optional: the Console workspace to use, for keys made outside a workspace. */
    fun workspace(c: Context) = cleanWorkspace(p(c).getString("workspace", "")!!)
    fun setWorkspace(c: Context, w: String) = p(c).edit { putString("workspace", cleanWorkspace(w)) }
    /** Keeps only the characters a Workspace ID can have. A copy from a phone browser can carry hidden characters
     *  (zero-width spaces, line breaks) that make the request fail before it ever reaches Claude. */
    fun cleanWorkspace(w: String) = w.filter { it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-' }
    fun looksLikeWorkspace(w: String) = cleanWorkspace(w).let { it.isEmpty() || it.startsWith("wrkspc_") }

    fun level(c: Context) = runCatching { Level.valueOf(p(c).getString("level", null)!!) }.getOrDefault(Level.OFF)
    fun setLevel(c: Context, l: Level) = p(c).edit { putString("level", l.name) }

    /** The coach is on: switched on, and a Claude key saved. */
    fun coachOn(c: Context) = level(c) != Level.OFF && hasKey(c)

    /** The name shown under notes, e.g. "Opus 5.5". */
    fun brainTitle(c: Context) = model(c).title

    fun model(c: Context) = runCatching { Model.valueOf(p(c).getString("model", null)!!) }.getOrDefault(Model.OPUS)
    fun setModel(c: Context, m: Model) = p(c).edit { putString("model", m.name) }

    /** The last sends, newest first. Only when, what level, which model and how much: never the data itself. */
    fun log(c: Context): List<Sent> = p(c).getString("log", "")!!.lines().filter { it.isNotBlank() }.mapNotNull {
        val f = it.split('|')
        if (f.size >= 4) Sent(f[0], f[1], f[2], f[3].toIntOrNull() ?: 0, f.getOrNull(4)?.toDoubleOrNull() ?: 0.0) else null
    }
    fun addLog(c: Context, s: Sent) {
        fun line(x: Sent) = "${x.at}|${x.level}|${x.model}|${x.chars}|${x.usd}"
        val lines = listOf(line(s)) + log(c).map { line(it) }
        p(c).edit { putString("log", lines.take(200).joinToString("\n")) }
    }

    /** Estimated spend this calendar month, in dollars, from the tokens Claude reported. */
    fun spentThisMonth(c: Context): Double {
        val month = p(c).getString("month", "")
        val now = LocalDate.now().toString().take(7)
        return if (month == now) p(c).getFloat("spent", 0f).toDouble() else 0.0
    }
    fun addSpend(c: Context, usd: Double) {
        val total = spentThisMonth(c) + usd
        p(c).edit { putString("month", LocalDate.now().toString().take(7)).putFloat("spent", total.toFloat()) }
    }

    /** Set when Claude said the account has no credit left; cleared by the next answer that works. */
    fun noCredit(c: Context) = p(c).getBoolean("no_credit", false)
    fun setNoCredit(c: Context, v: Boolean) = p(c).edit { putBoolean("no_credit", v) }
    fun clearAll(c: Context) {
        setKey(c, null); p(c).edit { clear() }
    }
}

/* ---------------- asking Claude ---------------- */

object Claude {
    /**
     * Sends one conversation to Claude and returns its answer. With [tools], Claude may look things up in the data on this phone
     * and draw charts before it answers; everything it looked at comes back with the answer.
     * Logs when, which model and the cost, never the text. Runs off the main thread.
     */
    suspend fun run(context: Context, system: String, start: List<Msg>, tools: Boolean): Answer = withContext(Dispatchers.IO) {
        val level = ClaudeSettings.level(context)
        check(level != Level.OFF) { "Claude is off" }
        val model = ClaudeSettings.model(context)
        val chars = system.length + start.sumOf { m -> m.parts.sumOf { p -> (p as? Part.Text)?.text?.length ?: 0 } }
        val at = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH))
        // Demo mode (screenshots and tests on an emulator) answers from a script on the phone: nothing is sent.
        val demo = Demo.llm
        val llm: Llm = demo ?: ClaudeLlm(Vault.get(context, "claude_key") ?: error("No Claude key saved"), model.id, ClaudeSettings.workspace(context))
        try {
            val db = Data.db(context)
            val a = try {
                Agent.run(llm, db, system, start, withTools = tools)
            } catch (e: Exception) {
                ClaudeSettings.addLog(context, Sent(at, level.title, model.title, chars))
                if (isNoCredit(e)) ClaudeSettings.setNoCredit(context, true)
                throw e
            }
            // What Claude read from its cache costs far less (each model has its own price); what it wrote to the cache costs a quarter more.
            val usd = if (demo != null) 0.0 else (a.inputTokens * model.inPrice + a.outputTokens * model.outPrice +
                a.cacheReadTokens * model.cacheReadPrice + a.cacheWriteTokens * model.inPrice * 1.25) / 1_000_000
            ClaudeSettings.addLog(context, Sent(at, level.title, model.title, chars, usd))
            ClaudeSettings.addSpend(context, usd)
            ClaudeSettings.setNoCredit(context, false)
            LookupLog.add(context, a.lookups)
            a
        } finally {
            (llm as? AutoCloseable)?.close()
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
            // "No internet" only when the phone really has none: a cut connection with the phone online is something else.
            generateSequence(e) { it.cause }.take(8).any { it is java.io.IOException } ->
                if (context != null && !Net.online(context)) "No internet connection."
                else "Couldn't reach Claude. Try again in a moment."
            else -> "Claude didn't answer: ${msg.take(300)}"
        }
    }
}
