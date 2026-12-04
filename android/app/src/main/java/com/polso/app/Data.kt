package com.polso.app

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.os.CancellationSignal
import com.polso.core.GarminDetail
import com.polso.core.Loader
import com.polso.core.Lookup
import com.polso.core.Raw
import com.polso.core.Schema
import com.polso.core.Sql
import com.polso.core.Table
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Timer
import kotlin.concurrent.schedule

/* ---------------- the phone's SQLite, as the data layer sees it ---------------- */

/**
 * Android's SQLite behind the small [Sql] door the data layer uses. The database lives in memory only:
 * it is rebuilt from the encrypted WHOOP and Garmin records, so nothing readable is ever written to disk.
 */
class AndroidSql(private val db: SQLiteDatabase) : Sql {
    override fun exec(sql: String, args: List<Any?>) {
        if (args.isEmpty()) db.execSQL(sql) else db.execSQL(sql, args.toTypedArray())
    }

    /** A query that runs longer than [TIMEOUT_MS] is stopped, so a careless one can't hang the coach. */
    override fun query(sql: String, args: List<Any?>, maxRows: Int): Table {
        val signal = CancellationSignal()
        val stop = watchdog.schedule(TIMEOUT_MS) { signal.cancel() }
        var cursor: Cursor? = null
        try {
            cursor = db.rawQueryWithFactory({ _, driver, editTable, q ->
                args.forEachIndexed { i, a ->
                    when (a) {
                        null -> q.bindNull(i + 1)
                        is Long -> q.bindLong(i + 1, a)
                        is Int -> q.bindLong(i + 1, a.toLong())
                        is Double -> q.bindDouble(i + 1, a)
                        is Float -> q.bindDouble(i + 1, a.toDouble())
                        else -> q.bindString(i + 1, a.toString())
                    }
                }
                SQLiteCursor(driver, editTable, q)
            }, sql, null, "", signal)
            val cur = cursor!!
            val n = cur.columnCount
            val cols = (0 until n).map { cur.getColumnName(it) }
            val rows = ArrayList<List<Any?>>()
            var more = false
            while (cur.moveToNext()) {
                if (rows.size >= maxRows) { more = true; break }
                rows += (0 until n).map { i ->
                    when (cur.getType(i)) {
                        Cursor.FIELD_TYPE_INTEGER -> cur.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> cur.getDouble(i)
                        Cursor.FIELD_TYPE_STRING -> cur.getString(i)
                        else -> null
                    }
                }
            }
            return Table(cols, rows, more)
        } catch (e: android.os.OperationCanceledException) {
            throw IllegalStateException("The query took longer than ${TIMEOUT_MS / 1000} seconds and was stopped. Make it smaller: fewer rows, or a simpler join.")
        } finally {
            stop.cancel()
            runCatching { cursor?.close() }
        }
    }

    override fun <T> tx(block: () -> T): T {
        db.beginTransaction()
        try { val r = block(); db.setTransactionSuccessful(); return r } finally { db.endTransaction() }
    }

    /**
     * Asks SQLite itself to refuse every change (its "query only" switch). The coach's queries are already checked
     * word by word before they run; this is the second lock, inside the database, in case a query ever slips past that check.
     */
    fun readOnly(on: Boolean) = db.execSQL("PRAGMA query_only = " + if (on) "1" else "0")

    companion object {
        const val TIMEOUT_MS = 5000L
        /** One shared clock for stopping slow queries, instead of a new thread for every query. */
        private val watchdog = Timer("polso-query-timeout", true)
    }
}

/* ---------------- the clean tables, built from what WHOOP and Garmin sent ---------------- */

/**
 * The database the coach reads. Built in memory from the raw records the first time it is needed,
 * and again whenever those records, the coach's notebook, the goal or the date change.
 */
object Data {
    /** Sample records for demo mode (screenshots and tests on an emulator): used instead of the phone's own. */
    @Volatile var override: Raw? = null

    private var sql: AndroidSql? = null
    private var stamp: String? = null

    /** The raw records on this phone, with the coach's notebook and the goal as notes. */
    fun raw(c: Context): Raw {
        override?.let { return it }
        val w = WhoopStore.load(c)
        val notes = Facts.all(c).map { Triple(it.added?.toLocalDate() ?: it.chatDay, "about the person", it.text) } +
            listOfNotNull(Goals.load(c)?.let { g -> Triple<LocalDate?, String, String>(null, "goal", listOf(g.title(), g.note).filter { it.isNotBlank() }.joinToString(". ")) })
        return Raw(w.sleeps, w.recoveries, w.cycles, w.workouts, GarminStore.load(c), GarminDetailStore.all(c), notes)
    }

    /** The database, up to date. Call it off the main thread: the first build reads and sorts nine months of records. */
    @Synchronized
    fun db(c: Context): Sql {
        val app = c.applicationContext
        val today = LocalDate.now()
        val w = WhoopStore.load(app); val g = GarminStore.load(app)
        val now = listOf(System.identityHashCode(override), System.identityHashCode(w), System.identityHashCode(g), GarminDetailStore.version,
            Facts.all(app).joinToString("|") { it.text }.hashCode(), Goals.load(app)?.let { it.title() + it.note }.hashCode(), today).joinToString("/")
        val have = sql
        if (have != null && stamp == now) return have
        val db = have ?: AndroidSql(SQLiteDatabase.create(null)).also { Schema.create(it); sql = it }
        // Writing is switched on only while Polso itself refills the tables, and off again before anyone reads them.
        db.readOnly(false)
        try {
            Loader.load(db, raw(app), ZoneId.systemDefault(), today)
            stamp = now
        } finally {
            runCatching { db.readOnly(true) }
        }
        return db
    }

    /** One line per kind of data: what is there, from when to when. For the "Your data" page. */
    fun coverage(c: Context): List<Coverage> = db(c).query("SELECT source, what, first_date, last_date, rows FROM coverage").rows.map { r ->
        Coverage(r[0] as String, r[1] as String, r[2] as? String, r[3] as? String, (r[4] as Number).toInt())
    }
}

data class Coverage(val source: String, val what: String, val first: String?, val last: String?, val rows: Int)

/* ---------------- Garmin's detail for each run: km splits and samples ---------------- */

/**
 * One small encrypted file per run, holding only the km and sample rows Polso uses ([GarminDetail.pack]):
 * no positions, nothing else Garmin sent.
 */
object GarminDetailStore {
    private const val DIR = "garmin_detail"
    /** Goes up on every change, so the database knows to rebuild. */
    @Volatile var version = 0
        private set
    private var cache: MutableMap<String, JSONObject>? = null

    private fun dir(c: Context) = File(c.filesDir, DIR)
    private fun safe(id: String) = id.filter { it.isLetterOrDigit() }

    @Synchronized
    fun all(c: Context): Map<String, JSONObject> {
        cache?.let { return HashMap(it) }
        val m = HashMap<String, JSONObject>()
        dir(c).listFiles()?.forEach { f ->
            if (f.name.endsWith(".bin")) runCatching { Vault.open(f.readBytes())?.let { m[f.name.removeSuffix(".bin")] = JSONObject(it) } }
        }
        cache = m
        return HashMap(m)
    }

    @Synchronized
    fun has(c: Context, id: String) = File(dir(c), safe(id) + ".bin").exists()

    @Synchronized
    fun count(c: Context) = dir(c).listFiles()?.count { it.name.endsWith(".bin") } ?: 0

    @Synchronized
    fun put(c: Context, id: String, packed: JSONObject) {
        val d = dir(c); d.mkdirs()
        val name = safe(id); if (name.isEmpty()) return
        val tmp = File(d, "$name.tmp")
        tmp.writeBytes(Vault.seal(packed.toString()))
        tmp.renameTo(File(d, "$name.bin"))
        cache?.put(name, packed)
        version++
    }

    @Synchronized
    fun clear(c: Context) { dir(c).deleteRecursively(); cache = null; version++ }
}

/**
 * Brings the detail of each run to the phone, a few runs at a time (newest first), so Garmin is never asked for much at once.
 *
 * Garmin has not published this part of its Personal API. Polso asks the two addresses Garmin Connect itself uses;
 * if Garmin does not answer them for a personal key, runs simply stay without km splits and the coach says so.
 */
object GarminDetailSync {
    private const val PREFS = "polso_garmin_detail"
    private const val RETRY_MS = 24 * 3600_000L
    private val lock = Mutex()
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** What happened last time, in words, for the "Your data" page. */
    fun lastNote(c: Context): String? = p(c).getString("note", null)
    fun forget(c: Context) { p(c).edit().clear().apply(); GarminDetailStore.clear(c) }

    private fun splitsPath(id: String) = "/activity-service/activity/$id/splits"
    private fun detailsPath(id: String) = "/activity-service/activity/$id/details?maxChartSize=2000&maxPolylineSize=0"

    /** Runs that still have no detail on the phone, newest first. */
    fun waiting(c: Context): List<String> = GarminStore.runs(GarminStore.load(c)).map { it.optString("activityId") }
        .filter { it.isNotEmpty() && it != "null" && !GarminDetailStore.has(c, it) }

    /**
     * Fetches the detail of every run that has none yet, newest first, with a short pause between runs so Garmin is not flooded.
     * It runs while the app is open and picks up where it stopped the next time. Returns how many were saved. Never throws.
     */
    suspend fun maybe(c: Context, max: Int = 1000): Int = lock.withLock {
        if (!Garmin.hasKey(c)) return@withLock 0
        val prefs = p(c)
        val now = System.currentTimeMillis()
        // Garmin said no to these addresses: ask again tomorrow, not on every open.
        if (now - prefs.getLong("refused_all", 0) < RETRY_MS) return@withLock 0
        val todo = waiting(c).filter { now - prefs.getLong("try_$it", 0) > RETRY_MS }.take(max)
        var saved = 0
        for (id in todo) {
            try {
                val packed = fetch(c, id)
                if (GarminDetail.isEmpty(packed)) { prefs.edit().putLong("try_$id", now).putString("note", "Garmin answered, but with nothing Polso could read for the last run it asked about.").apply(); continue }
                withContext(Dispatchers.IO) { GarminDetailStore.put(c, id, packed) }
                saved++
                prefs.edit().putString("note", "Downloading: ${todo.size - todo.indexOf(id) - 1} runs to go.").apply()
                kotlinx.coroutines.delay(400)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Garmin.GarminError) {
                if (e.code == 429) { prefs.edit().putString("note", "Garmin asked Polso to slow down. It continues next time you open the app.").apply(); break }
                if (e.code in listOf(400, 403, 404, 405)) {
                    prefs.edit().putLong("refused_all", now).putString("note", "Garmin did not give run detail for this key (answer ${e.code}). Polso asks again tomorrow.").apply()
                    break
                }
                prefs.edit().putLong("try_$id", now).putString("note", e.message ?: "Garmin could not be reached.").apply()
                break
            } catch (e: Exception) {
                prefs.edit().putString("note", e.message ?: "Garmin could not be reached.").apply()
                break
            }
        }
        if (saved > 0) prefs.edit().putString("note", "Saved the detail of $saved more ${if (saved == 1) "run" else "runs"}.").apply()
        saved
    }

    /**
     * Both answers for one run, reduced to the rows Polso keeps. Either one is enough: without laps, the km splits are
     * worked out from the samples. Once Garmin has said it has no laps address for this key, Polso stops asking for it.
     */
    private suspend fun fetch(c: Context, id: String): JSONObject {
        val prefs = p(c)
        var refused: Garmin.GarminError? = null
        val splits = if (prefs.getBoolean("no_laps", false)) null else try { parse(Garmin.get(c, splitsPath(id))) } catch (e: Garmin.GarminError) {
            if (e.code == 429) throw e
            if (e.code in listOf(400, 403, 404, 405)) prefs.edit().putBoolean("no_laps", true).apply()
            refused = e; null
        }
        val details = try { parse(Garmin.get(c, detailsPath(id))) } catch (e: Garmin.GarminError) { if (e.code == 429) throw e; refused?.let { throw e }; null }
        return withContext(Dispatchers.Default) { GarminDetail.pack(JSONObject().put("splits", splits ?: JSONObject.NULL).put("details", details ?: JSONObject.NULL)) }
    }

    private fun parse(text: String): Any? {
        val t = text.trim()
        return runCatching { if (t.startsWith("[")) org.json.JSONArray(t) else JSONObject(t) }.getOrNull()
    }

    /** Asks Garmin for the newest run's detail and says in words what came back. For the test button on Settings › Garmin. */
    suspend fun probe(c: Context): List<Pair<String, String>> {
        val id = GarminStore.runs(GarminStore.load(c)).firstOrNull()?.optString("activityId")?.takeIf { it.isNotEmpty() && it != "null" }
            ?: return listOf("Run detail" to "No run saved from Garmin yet. Sync first.")
        val lines = mutableListOf<Pair<String, String>>()
        var splits: Any? = null; var details: Any? = null
        try { splits = parse(Garmin.get(c, splitsPath(id))); lines += "Laps" to "Garmin answered." } catch (e: Exception) { lines += "Laps" to "${e.message ?: "No answer."} That is fine: Polso works the km splits out from the samples." }
        try { details = parse(Garmin.get(c, detailsPath(id))); lines += "Samples" to "Garmin answered." } catch (e: Exception) { lines += "Samples" to (e.message ?: "No answer.") }
        val packed = runCatching { GarminDetail.pack(JSONObject().put("splits", splits ?: JSONObject.NULL).put("details", details ?: JSONObject.NULL)) }.getOrNull()
        val km = packed?.optJSONArray("packed_km")?.length() ?: 0; val samples = packed?.optJSONArray("packed_samples")?.length() ?: 0
        val worked = if (km == 0 && packed != null) GarminDetail.kmFromSamples(GarminDetail.samples(packed)).size else 0
        lines += "Polso could read" to (if (worked > 0) "$samples samples from your newest run, and worked out $worked km splits from them." else "$km km splits and $samples samples from your newest run.")
        if (packed != null && !GarminDetail.isEmpty(packed)) {
            withContext(Dispatchers.IO) { GarminDetailStore.put(c, id, packed) }
            p(c).edit().remove("refused_all").remove("note").apply()
        }
        return lines
    }
}

/* ---------------- what the coach looked at ---------------- */

/** One lookup the coach made, kept so you can see it on the "Your data" page: when, what for, how many rows, and whether it worked. */
data class Looked(val at: String, val why: String, val rows: Int, val ok: Boolean)

object LookupLog {
    private const val PREFS = "polso_lookups"
    private const val KEEP = 50
    private val fmt = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)

    fun all(c: Context): List<Looked> = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("log", "")!!.lines().filter { it.isNotBlank() }.mapNotNull {
        val f = it.split('\t')
        if (f.size >= 4) Looked(f[0], f[1], f[2].toIntOrNull() ?: 0, f[3] == "1") else null
    }

    fun add(c: Context, lookups: List<Lookup>) {
        if (lookups.isEmpty()) return
        val at = LocalDateTime.now().format(fmt)
        fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')
        val lines = lookups.reversed().map { "$at\t${clean(it.why)}\t${it.rows}\t${if (it.error == null) 1 else 0}" } +
            all(c).map { "${it.at}\t${it.why}\t${it.rows}\t${if (it.ok) 1 else 0}" }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("log", lines.take(KEEP).joinToString("\n")).apply()
    }

    fun clear(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
}
