package com.polso.core

import kotlin.math.roundToInt

/**
 * Reads a FIT file: the recording the Garmin watch itself makes of an activity, usually one point every second.
 *
 * Only what Polso uses is read: for each point the time, distance, heart rate, speed, height, cadence and power,
 * and the moments the watch's stopwatch was stopped and started again. Where you ran (the positions in the file)
 * is never read. A file that is cut short or damaged gives the points up to there, never an error.
 */
object Fit {
    /** Seconds between 1 January 1970 (the usual clock of computers) and 31 December 1989 (where FIT starts counting). */
    private const val EPOCH = 631065600L
    /** More points than this in one activity are thinned evenly (11 hours at one a second). */
    const val MAX_SAMPLES = 40_000

    private class Field(val num: Int, val size: Int)
    private class Def(val global: Int, val big: Boolean, val fields: List<Field>, val extra: Int) {
        val size = fields.sumOf { it.size } + extra
    }

    /** What was read: the samples, in the shape [GarminDetail.samples] gives, and how long the stopwatch ran. */
    class Result(val samples: List<Map<String, Any?>>, val timerSec: Int, val pauses: Int)

    fun read(bytes: ByteArray): Result {
        val out = ArrayList<Map<String, Any?>>()
        var timer = 0L          // seconds the stopwatch has run so far
        var running = false     // is the stopwatch running?
        var seenEvent = false
        var mark = 0L           // the time up to which [timer] is counted
        var last = 0L           // the last full time seen, for the short times some files use
        var pauses = 0
        var pos = 0
        try {
            // A file can hold several FIT files one after another.
            while (pos + 12 <= bytes.size) {
                val head = bytes[pos].toInt() and 0xFF
                if (head < 12 || pos + head > bytes.size || String(bytes, pos + 8, 4, Charsets.ISO_8859_1) != ".FIT") break
                val dataSize = u(bytes, pos + 4, 4, false)
                var p = pos + head
                val end = minOf(p + dataSize, bytes.size.toLong()).toInt()
                val defs = arrayOfNulls<Def>(16)
                while (p < end) {
                    val h = bytes[p++].toInt() and 0xFF
                    val compressed = h and 0x80 != 0
                    if (!compressed && h and 0x40 != 0) {
                        // A definition: what the next messages of this local type look like.
                        if (p + 5 > end) break
                        val big = bytes[p + 1].toInt() == 1
                        val global = u(bytes, p + 2, 2, big).toInt()
                        val n = bytes[p + 4].toInt() and 0xFF
                        p += 5
                        if (p + n * 3 > end) break
                        val fields = (0 until n).map { i -> Field(bytes[p + i * 3].toInt() and 0xFF, bytes[p + i * 3 + 1].toInt() and 0xFF) }
                        p += n * 3
                        var extra = 0
                        if (h and 0x20 != 0) {
                            // Fields added by apps on the watch: skipped, but their size counts.
                            if (p >= end) break
                            val m = bytes[p++].toInt() and 0xFF
                            if (p + m * 3 > end) break
                            for (i in 0 until m) extra += bytes[p + i * 3 + 1].toInt() and 0xFF
                            p += m * 3
                        }
                        defs[h and 0x0F] = Def(global, big, fields, extra)
                        continue
                    }
                    val def = defs[if (compressed) (h shr 5) and 3 else h and 0x0F] ?: break
                    if (p + def.size > end) break
                    if (def.global == 20 || def.global == 21) {
                        var time = -1L
                        if (compressed) {
                            val off = (h and 0x1F).toLong()
                            time = if (off >= (last and 0x1F)) (last and 0x1FL.inv()) + off else (last and 0x1FL.inv()) + off + 0x20
                        }
                        var q = p
                        var dist: Long? = null; var hr: Long? = null; var cad: Long? = null; var frac: Long? = null
                        var speed: Long? = null; var speedE: Long? = null; var alt: Long? = null; var altE: Long? = null; var power: Long? = null
                        var event: Long? = null; var type: Long? = null
                        for (f in def.fields) {
                            // Only whole numbers of the usual sizes are read; anything else (and every position) is stepped over.
                            val v = if (f.size == 1 || f.size == 2 || f.size == 4) u(bytes, q, f.size, def.big).takeIf { it != (1L shl (f.size * 8)) - 1 } else null
                            if (f.num == 253) { if (v != null) time = v }
                            else if (def.global == 20) when (f.num) {
                                2 -> alt = v; 3 -> hr = v; 4 -> cad = v; 5 -> dist = v; 6 -> speed = v; 7 -> power = v
                                53 -> frac = v; 73 -> speedE = v; 78 -> altE = v
                            } else when (f.num) { 0 -> event = v; 1 -> type = v }
                            q += f.size
                        }
                        if (time >= 0) {
                            last = time
                            if (def.global == 21) {
                                // The stopwatch: 0 = started; 1, 4, 8 and 9 = stopped (by hand or by auto-pause).
                                if (event == 0L) {
                                    seenEvent = true
                                    val stop = type == 1L || type == 4L || type == 8L || type == 9L
                                    if (type == 0L && !running) { running = true; mark = time }
                                    else if (stop && running) { timer += (time - mark).coerceAtLeast(0); running = false; pauses++ }
                                }
                            } else {
                                // A file without stopwatch events: the stopwatch is taken to run from the first point on.
                                if (!seenEvent && !running) { running = true; mark = time }
                                if (running) { timer += (time - mark).coerceAtLeast(0); mark = time }
                                val mps = (speedE ?: speed)?.let { it / 1000.0 }
                                val cadence = cad?.takeIf { it > 0 }?.let { it + (frac ?: 0) / 128.0 }
                                out += mapOf(
                                    "t_sec" to timer.toInt(),
                                    "epoch_sec" to time + EPOCH,
                                    "distance_km" to dist?.let { (it / 100.0).roundToInt() / 1000.0 },
                                    "hr_bpm" to hr?.takeIf { it > 0 }?.toInt(),
                                    "speed_kmh" to mps?.let { (it * 3.6).round1() },
                                    // Slower than 20 min/km is standing or walking to a stop: no pace then.
                                    "pace_sec_per_km" to mps?.takeIf { it > 0.83 }?.let { (1000 / it).roundToInt() },
                                    "altitude_m" to (altE ?: alt)?.let { (it / 5.0 - 500).round1() },
                                    // The watch counts one foot (or one turn of the pedals): doubled when it is clearly a run.
                                    "cadence_spm" to cadence?.let { if (it < 120) it * 2 else it }?.roundToInt(),
                                    "power_w" to power?.toInt(),
                                )
                            }
                        }
                    }
                    p += def.size
                }
                // On to the next file in the chain: past the data and its two check bytes.
                pos += head + dataSize.toInt() + 2
                if (dataSize <= 0) break
            }
        } catch (_: RuntimeException) {
            // A damaged file: keep what was read before the damage.
        }
        val samples = if (out.size <= MAX_SAMPLES) out else { val step = out.size.toDouble() / MAX_SAMPLES; (0 until MAX_SAMPLES).map { out[(it * step).toInt()] } }
        return Result(samples, timer.toInt(), pauses)
    }

    /** A whole number of [size] bytes at [at], lowest byte first unless [big]. */
    private fun u(b: ByteArray, at: Int, size: Int, big: Boolean): Long {
        var v = 0L
        for (i in 0 until size) { val x = (b[at + if (big) i else size - 1 - i].toLong() and 0xFF); v = (v shl 8) or x }
        return v
    }
}
