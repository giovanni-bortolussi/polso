package com.polso.app

import com.polso.ui.*

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/* ---------------- what the coach knows about you, with where each fact came from ---------------- */

/** Who wrote a fact: you, or the AI that wrote it down from a chat (its name, e.g. "Opus 5.5"). Old facts say "earlier". */
object FactSource {
    const val YOU = "you"
    const val EARLIER = "earlier"
    /** Moved over from the old Settings › Goal page. */
    const val SETTINGS = "settings"
}

/** One lasting fact the coach keeps, e.g. "Knee hurts on long downhills". [added] is null for facts kept before Polso noted dates. */
data class Fact(val id: String, val text: String, val added: LocalDateTime?, val source: String, val chatDay: LocalDate?,
    /** Where it sits on the Coach memory page: [MemoryGroup] name, or null to sort it by its words. */ val group: String? = null)

/** One change to the list: added, edited or deleted, when, and by whom. */
data class FactChange(val at: LocalDateTime, val action: String, val text: String, val before: String?, val by: String)

object Facts {
    private const val FACTS = "coach_facts"
    private const val HISTORY = "coach_facts_history"
    /** The old list of plain lines, read once and moved into [FACTS]. */
    private const val OLD = "coach_notes"
    private const val KEEP_HISTORY = 1000

    private val day = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    fun all(c: Context): List<Fact> {
        val raw = Vault.get(c, FACTS) ?: return migrate(c)
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                Fact(
                    it.getString("id"), it.getString("text"),
                    it.optString("added").ifEmpty { null }?.let { s -> runCatching { LocalDateTime.parse(s) }.getOrNull() },
                    it.optString("source", FactSource.EARLIER),
                    it.optString("chatDay").ifEmpty { null }?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull() },
                    it.optString("group").ifEmpty { null },
                )
            }
        }.getOrDefault(emptyList())
    }

    fun history(c: Context): List<FactChange> = runCatching {
        val a = JSONArray(Vault.get(c, HISTORY) ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            FactChange(LocalDateTime.parse(it.getString("at")), it.getString("action"), it.getString("text"), it.optString("before").ifEmpty { null }, it.getString("by"))
        }
    }.getOrDefault(emptyList())

    /** Adds a fact unless the same words are already there. [source] is [FactSource.YOU] or the AI's name. */
    fun add(c: Context, text: String, source: String, chatDay: LocalDate? = null, group: String? = null): Boolean {
        val t = text.trim(); if (t.isEmpty()) return false
        val list = all(c); if (list.any { it.text.equals(t, true) }) return false
        save(c, list + Fact(UUID.randomUUID().toString(), t, LocalDateTime.now(), source, chatDay, group))
        log(c, FactChange(LocalDateTime.now(), "added", t, null, source))
        return true
    }

    fun edit(c: Context, id: String, text: String) {
        val t = text.trim(); if (t.isEmpty()) return
        val list = all(c); val old = list.firstOrNull { it.id == id } ?: return
        if (old.text == t) return
        save(c, list.map { if (it.id == id) it.copy(text = t) else it })
        log(c, FactChange(LocalDateTime.now(), "edited", t, old.text, FactSource.YOU))
    }

    /** Moves a fact to another group in What the coach remembers. */
    fun regroup(c: Context, id: String, group: String) {
        val list = all(c); if (list.none { it.id == id }) return
        save(c, list.map { if (it.id == id) it.copy(group = group) else it })
    }

    fun delete(c: Context, id: String) {
        val list = all(c); val old = list.firstOrNull { it.id == id } ?: return
        save(c, list.filter { it.id != id })
        log(c, FactChange(LocalDateTime.now(), "deleted", old.text, null, FactSource.YOU))
    }

    fun deleteAll(c: Context) {
        val list = all(c); if (list.isEmpty()) return
        save(c, emptyList())
        log(c, FactChange(LocalDateTime.now(), "deleted all", "${list.size} facts", null, FactSource.YOU))
    }

    /** Sample facts for screenshots: only when the list is empty. */
    fun seed(c: Context, texts: List<String>) { if (all(c).isEmpty()) texts.forEach { add(c, it, FactSource.YOU) } }

    /** "You added it", "Opus 5.5 from the chat on 2 Dec", or "Kept from before Polso noted where facts came from". */
    fun sourceText(f: Fact): String = when (f.source) {
        FactSource.YOU -> "You added it"
        FactSource.EARLIER -> "Kept from earlier chats"
        FactSource.SETTINGS -> "Moved from Settings"
        else -> modelName(f.source) + (f.chatDay?.let { " from the chat on ${it.format(day)}" } ?: " from a chat")
    }

    fun byText(by: String): String = when (by) { FactSource.YOU -> "You"; FactSource.EARLIER -> "Earlier"; FactSource.SETTINGS -> "Settings"; else -> modelName(by) }

    private fun modelName(m: String) = if (m == OLD_NANO || m.startsWith("Claude")) m else "Claude $m"

    /** Everything Polso knows about you, plus the full history of changes, as one JSON file in Downloads. */
    fun export(c: Context): Uri {
        val o = JSONObject()
            .put("exported", LocalDateTime.now().toString())
            .put("about", "What the Polso coach knows about you, where each fact came from, and every change. Your goal and profile are included too.")
            .put("facts", JSONArray(all(c).map { factJson(it) }))
            .put("history", JSONArray(history(c).map { changeJson(it) }))
        Goals.load(c)?.let { g -> o.put("goal", JSONObject().put("type", g.type.name).put("title", g.title()).put("note", g.note)) }
        Profiles.load(c).let { p -> o.put("profile", JSONObject().put("birth", p.birthText() ?: "").put("heightCm", p.heightCm ?: JSONObject.NULL)) }
        return Downloads.saveJson(c, "polso-what-the-coach-knows", o.toString(2))
    }

    private fun factJson(f: Fact) = JSONObject().put("id", f.id).put("text", f.text).put("added", f.added?.toString() ?: "")
        .put("source", f.source).put("chatDay", f.chatDay?.toString() ?: "").apply { f.group?.let { put("group", it) } }

    private fun changeJson(h: FactChange) = JSONObject().put("at", h.at.toString()).put("action", h.action).put("text", h.text)
        .put("before", h.before ?: "").put("by", h.by)

    private fun save(c: Context, list: List<Fact>) = Vault.put(c, FACTS, JSONArray(list.map { factJson(it) }).toString())

    private fun log(c: Context, h: FactChange) =
        Vault.put(c, HISTORY, JSONArray((listOf(h) + history(c)).take(KEEP_HISTORY).map { changeJson(it) }).toString())

    /** The first time: move the old plain lines into facts marked "earlier", and drop the old list. */
    private fun migrate(c: Context): List<Fact> {
        val old = runCatching { JSONArray(Vault.get(c, OLD) ?: "[]").let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
        val list = old.map { it.trim() }.filter { it.isNotEmpty() }.distinct().map { Fact(UUID.randomUUID().toString(), it, null, FactSource.EARLIER, null) }
        save(c, list)
        Vault.put(c, OLD, null)
        return list
    }
}

/** Writes a JSON file to the phone's Downloads folder and returns where it is. */
object Downloads {
    fun saveJson(context: Context, name: String, text: String): Uri {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm"))
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "$name-$stamp.json")
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Could not create the file in Downloads")
        resolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
        return uri
    }
}
