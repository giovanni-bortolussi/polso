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
 * Android's SQLite behind the small [Sql] door the data layer uses. The database is a file in Polso's own private
 * storage, which other apps cannot read, which the phone encrypts, and which is left out of every backup and transfer.
 * It only holds what can be built again from the WHOOP and Garmin records.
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

    fun close() = runCatching { db.close() }

    companion object {
        const val TIMEOUT_MS = 5000L
        /** One shared clock for stopping slow queries, instead of a new thread for every query. */
        private val watchdog = Timer("polso-query-timeout", true)
    }
}

/* ---------------- the clean tables, built from what WHOOP and Garmin sent ---------------- */

/**
 * The database the coach and the Trends read. It is kept on the phone between openings of the app, so opening it is quick.
 * The small tables are refilled whenever the raw records, the coach's notebook, the goal or the date change;
 * the detail of each run is read once, when it arrives, and then stays.
 */
object Data {
    /** Sample records for demo mode (screenshots and tests on an emulator): used instead of the phone's own. */
    @Volatile var override: Raw? = null

    private const val FILE = "polso-data.db"
    private var sql: AndroidSql? = null
    private var demo = false
    private var stamp: String? = null

    /** The raw records on this phone, with the coach's notebook and the goal as notes. The detail of each run is not in here: [details] brings it in. */
    fun raw(c: Context): Raw {
        override?.let { return it }
        val w = WhoopStore.load(c)
        val notes = Facts.all(c).map { Triple(it.added?.toLocalDate() ?: it.chatDay, if (MemoryGroups.of(it) == MemoryGroup.GOALS) "goal" else "about the person", it.text) }
        return Raw(w.sleeps, w.recoveries, w.cycles, w.workouts, GarminStore.load(c), emptyMap(), notes,
            runWeather = WeatherStore.runs(c), nights = WeatherStore.nights(c), forecast = WeatherStore.forecast(c), whoopBody = w.body)
    }

    /** Opens the file, or starts it again from nothing when it is from an older Polso or cannot be read. Demo mode gets its own, in memory. */
    private fun open(app: Context, forDemo: Boolean): AndroidSql {
        if (forDemo) return AndroidSql(SQLiteDatabase.create(null)).also { Schema.create(it) }
        val file = File(app.noBackupFilesDir, FILE)
        fun fresh(): AndroidSql {
            SQLiteDatabase.deleteDatabase(file)
            val d = SQLiteDatabase.openOrCreateDatabase(file, null)
            return AndroidSql(d).also { s -> s.tx { Schema.create(s) }; d.version = Schema.VERSION }
        }
        if (!file.exists()) return fresh()
        return runCatching {
            val d = SQLiteDatabase.openOrCreateDatabase(file, null)
            if (d.version != Schema.VERSION) { d.close(); null } else AndroidSql(d)
        }.getOrNull() ?: fresh()
    }

    /** Brings in the detail of runs that arrived or changed since last time, and takes out those that are gone. Only those files are opened. */
    private fun details(app: Context, db: AndroidSql) {
        val files = GarminDetailStore.stamps(app)
        val have = Loader.detailStamps(db)
        val todo = files.filter { (id, st) -> have[id] != st }
        val gone = have.keys - files.keys
        if (todo.isEmpty() && gone.isEmpty()) return
        val starts = GarminStore.load(app).associate { it.optString("activityId") to Loader.garminStart(it) }
        // In steps, so a first fill of hundreds of runs does not hold one huge transaction, and keeps what it did if the app is closed half way.
        todo.entries.chunked(20).forEach { part ->
            db.tx { part.forEach { (id, st) -> GarminDetailStore.read(app, id)?.let { Loader.detail(db, id, it, st, starts[id]) } } }
        }
        if (gone.isNotEmpty()) db.tx { gone.forEach { Loader.dropDetail(db, it) } }
    }

    /** The database, up to date. Call it off the main thread: the very first time it reads the detail of every run. */
    @Synchronized
    fun db(c: Context): Sql {
        val app = c.applicationContext
        val today = LocalDate.now()
        val forDemo = override != null
        val tOpen = android.os.SystemClock.elapsedRealtime()
        val w = WhoopStore.load(app); val g = GarminStore.load(app)
        (android.os.SystemClock.elapsedRealtime() - tOpen).let { if (it > 20) android.util.Log.i("PolsoTime", "database: waited $it ms for the records") }
        val now = listOf(System.identityHashCode(override), System.identityHashCode(w), System.identityHashCode(g), GarminDetailStore.version, WeatherStore.version,
            Facts.all(app).joinToString("|") { it.text + it.group }.hashCode(), today).joinToString("/")
        var have = sql
        if (have != null && demo != forDemo) { have.close(); have = null; sql = null; stamp = null }
        if (have != null && stamp == now) return have
        val db = have ?: open(app, forDemo).also { sql = it; demo = forDemo }
        // Writing is switched on only while Polso itself refills the tables, and off again before anyone reads them.
        db.readOnly(false)
        try {
            val t0 = android.os.SystemClock.elapsedRealtime()
            if (!forDemo) details(app, db)
            val t1 = android.os.SystemClock.elapsedRealtime()
            val r = raw(app)
            val t2 = android.os.SystemClock.elapsedRealtime()
            Loader.load(db, r, ZoneId.systemDefault(), today)
            android.util.Log.i("PolsoTime", "database: run detail ${t1 - t0} ms, records ${t2 - t1} ms, tables ${android.os.SystemClock.elapsedRealtime() - t2} ms")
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
 * no positions, nothing else Garmin sent. The watch's own recording (the FIT file) is read and then let go, never kept.
 */
object GarminDetailStore {
    private const val DIR = "garmin_detail"
    /** Goes up on every change, so the database knows to look again. */
    @Volatile var version = 0
        private set

    private fun dir(c: Context) = File(c.filesDir, DIR)
    private fun safe(id: String) = id.filter { it.isLetterOrDigit() }

    /** Every run that has its detail here, with a stamp that changes when its file does. No file is opened. */
    @Synchronized
    fun stamps(c: Context): Map<String, String> = dir(c).listFiles()?.filter { it.name.endsWith(".bin") }
        ?.associate { it.name.removeSuffix(".bin") to "${it.lastModified()}:${it.length()}" } ?: emptyMap()

    /** One run's detail, or null when it is not here or cannot be read. */
    @Synchronized
    fun read(c: Context, id: String): JSONObject? = runCatching {
        val b = Vault.openBytes(File(dir(c), safe(id) + ".bin").readBytes()) ?: return@runCatching null
        // Squeezed (gzip) since Polso keeps one sample a second; plain text in files saved before that.
        val text = if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) java.util.zip.GZIPInputStream(b.inputStream()).use { it.readBytes() }.toString(Charsets.UTF_8) else b.toString(Charsets.UTF_8)
        JSONObject(text)
    }.getOrNull()

    private var thinAt = -1
    private var thinIds: Set<String> = emptySet()

    /**
     * The runs whose detail here is the thinner kind (a sample every few seconds), not the watch's own recording with one
     * a second. Only the first few bytes of each file are looked at, and the answer is remembered until a file changes.
     */
    @Synchronized
    fun thin(c: Context): Set<String> {
        if (thinAt == version) return thinIds
        val out = HashSet<String>()
        dir(c).listFiles()?.forEach { f ->
            if (!f.name.endsWith(".bin")) return@forEach
            val v = runCatching {
                val b = Vault.openBytes(f.readBytes()) ?: return@runCatching 0
                val head = if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte())
                    java.util.zip.GZIPInputStream(b.inputStream()).use { z -> ByteArray(64).let { buf -> String(buf, 0, maxOf(z.read(buf), 0), Charsets.UTF_8) } }
                else String(b, 0, minOf(b.size, 64), Charsets.UTF_8)
                Regex("\"v\":(\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
            }.getOrDefault(0)
            if (v < 3) out += f.name.removeSuffix(".bin")
        }
        thinIds = out; thinAt = version
        return out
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
        val squeezed = java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(packed.toString().toByteArray(Charsets.UTF_8)) } }.toByteArray()
        tmp.writeBytes(Vault.sealBytes(squeezed))
        tmp.renameTo(File(d, "$name.bin"))
        version++
    }

    @Synchronized
    fun clear(c: Context) { dir(c).deleteRecursively(); version++ }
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

    /**
     * Runs whose detail was saved before Polso kept the real clock of each sample: they are downloaded once more.
     * The list is made the first time this version runs (every run that has detail then) and shrinks as each one is saved again.
     */
    private fun old(c: Context): Set<String> {
        val prefs = p(c)
        prefs.getStringSet("old_v${GarminDetail.PACK_VERSION}", null)?.let { return it }
        val all = GarminDetailStore.stamps(c).keys
        prefs.edit().putStringSet("old_v${GarminDetail.PACK_VERSION}", all).apply()
        return all
    }
    private fun renewed(c: Context, id: String) {
        val left = old(c) - id
        p(c).edit().putStringSet("old_v${GarminDetail.PACK_VERSION}", left).apply()
    }

    /** Runs that still have no detail on the phone, or an old one without the clock, newest first. */
    fun waiting(c: Context): List<String> {
        val old = old(c)
        // A run that only has the thinner detail is asked for its recording again, once a day at most.
        val prefs = p(c); val now = System.currentTimeMillis()
        val thin = GarminDetailStore.thin(c).filter { now - prefs.getLong("fit_try_$it", 0) > RETRY_MS }.toSet()
        return GarminStore.runs(GarminStore.load(c)).map { it.optString("activityId") }
            .filter { it.isNotEmpty() && it != "null" && (it in old || it in thin || !GarminDetailStore.has(c, it)) }
    }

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
                if (GarminDetail.isEmpty(packed)) { renewed(c, id); prefs.edit().putLong("try_$id", now).putString("note", "Garmin answered, but with nothing Polso could read for the last run it asked about.").apply(); continue }
                withContext(Dispatchers.IO) { GarminDetailStore.put(c, id, packed) }
                renewed(c, id)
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
        fit(c, id)?.let { return it }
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

    /** Where Garmin hands out the watch's own recording of an activity: a zip with the FIT file inside. */
    private fun fitPath(id: String) = "/download-service/files/activity/$id"

    /** The FIT file inside Garmin's zip (or the bytes themselves when Garmin sends the file bare). */
    private fun unzipFit(b: ByteArray): ByteArray? = when {
        b.size >= 12 && String(b, 8, 4, Charsets.ISO_8859_1) == ".FIT" -> b
        b.size >= 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() -> runCatching {
            java.util.zip.ZipInputStream(b.inputStream()).use { z ->
                generateSequence { z.nextEntry }.firstOrNull { it.name.endsWith(".fit", ignoreCase = true) }?.let { z.readBytes() }
            }
        }.getOrNull()
        else -> null
    }

    /**
     * One run's detail from the watch's own recording: a sample every second, with the real clock and the stopwatch.
     * Null when Garmin does not give the file or nothing could be read from it: the caller then asks for the thinner
     * detail as before. Once Garmin has said no to this address, it is asked again only the next day.
     */
    private suspend fun fit(c: Context, id: String): JSONObject? {
        val prefs = p(c)
        /** Not this time: remembered for a day, with the reason in the phone's log. */
        fun no(why: String): JSONObject? {
            prefs.edit().putLong("fit_try_$id", System.currentTimeMillis()).apply()
            android.util.Log.i("PolsoFit", "no recording for run $id: $why")
            return null
        }
        if (System.currentTimeMillis() - prefs.getLong("no_fit", 0) < RETRY_MS) return no("Garmin said no to recordings less than a day ago")
        val a = try { Garmin.file(c, fitPath(id)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return no(e.javaClass.simpleName + " " + (e.message ?: "")) }
        if (a.code == 429) throw Garmin.GarminError("Too many requests to Garmin right now. Try again in a minute.", 429)
        if (a.code in listOf(400, 401, 403, 405)) { prefs.edit().putLong("no_fit", System.currentTimeMillis()).apply(); return no("answer ${a.code}") }
        if (a.code !in 200..299) return no("answer ${a.code}")
        return withContext(Dispatchers.Default) {
            val fit = unzipFit(a.bytes) ?: return@withContext no("${a.bytes.size} bytes with no FIT file inside")
            val samples = com.polso.core.Fit.read(fit).samples
            if (samples.size < 10) no("${fit.size} bytes, only ${samples.size} samples read") else GarminDetail.pack(GarminDetail.kmFromSamples(samples), samples, GarminDetail.PACK_VERSION)
        }
    }

    /**
     * Reads the newest run's FIT file and compares it with what Garmin itself says about that run, in the phone's log
     * (tag PolsoFit): how many samples, how long the stopwatch ran, how far, the average heart rate. Nothing is kept.
     */
    suspend fun fitProbe(c: Context): List<Pair<String, String>> {
        val run = GarminStore.runs(GarminStore.load(c)).firstOrNull() ?: return emptyList()
        val id = run.optString("activityId").takeIf { it.isNotEmpty() && it != "null" } ?: return emptyList()
        val said = try {
            val a = Garmin.file(c, fitPath(id))
            val fit = unzipFit(a.bytes)
            if (fit == null) "answer ${a.code}, ${a.bytes.size} bytes, no FIT file inside" else {
                val r = com.polso.core.Fit.read(fit)
                val s = r.samples
                val hr = s.mapNotNull { it["hr_bpm"] as? Int }
                val span = if (s.isEmpty()) 0 else (s.last()["epoch_sec"] as Long) - (s.first()["epoch_sec"] as Long)
                "${fit.size} bytes, ${s.size} samples, stopwatch ${r.timerSec} s (Garmin: ${run.optDouble("duration").toInt()} s, moving ${run.optDouble("movingDuration").toInt()} s), " +
                    "clock ${span} s (Garmin elapsed ${run.optDouble("elapsedDuration").toInt()} s), stops ${r.pauses}, " +
                    "distance ${s.lastOrNull()?.get("distance_km")} km (Garmin ${(run.optDouble("distance") / 10).toInt() / 100.0} km), " +
                    "heart ${if (hr.isEmpty()) "none" else hr.average().toInt().toString()} (Garmin ${run.optDouble("averageHR").toInt()}), " +
                    "cadence ${s.mapNotNull { it["cadence_spm"] as? Int }.let { if (it.isEmpty()) "none" else it.average().toInt().toString() }}, " +
                    "power ${s.count { it["power_w"] != null }} samples"
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { e.javaClass.simpleName + ": " + (e.message ?: "") }
        android.util.Log.i("PolsoFit", "fit: $said")
        return listOf("FIT file" to said)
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
        val km = packed?.optJSONArray("packed_km")?.length() ?: 0; val samples = packed?.let { GarminDetail.sampleCount(it) } ?: 0
        val worked = if (km == 0 && packed != null) GarminDetail.kmFromSamples(GarminDetail.samples(packed)).size else 0
        lines += "Polso could read" to (if (worked > 0) "$samples samples from your newest run, and worked out $worked km splits from them." else "$km km splits and $samples samples from your newest run.")
        runCatching { fitProbe(c) }
        if (packed != null && !GarminDetail.isEmpty(packed)) {
            // Kept only when this run has no detail yet: what is there may be the fuller one from the watch's recording.
            if (!GarminDetailStore.has(c, id)) withContext(Dispatchers.IO) { GarminDetailStore.put(c, id, packed) }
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
