package com.polso.core

import org.json.JSONArray
import org.json.JSONObject

/** One line or set of bars on a chart. [format] says how to write its values: "number", "pace" (seconds as m:ss) or "duration" (minutes as h:mm). */
data class ChartSeries(val label: String, val unit: String, val format: String, val values: List<Double?>)

/**
 * A chart ready to draw: Claude sends a recipe (a query and which columns to draw), the phone runs the query
 * and keeps the numbers here. So a chart always shows exactly what is in the database, and it can be drawn again
 * later without asking anything.
 */
data class ChartData(val title: String, val kind: String, val x: List<String>, val series: List<ChartSeries>, val note: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("title", title).put("kind", kind).put("x", JSONArray(x)).put("note", note ?: JSONObject.NULL)
        .put("series", JSONArray(series.map { s ->
            JSONObject().put("label", s.label).put("unit", s.unit).put("format", s.format)
                .put("values", JSONArray(s.values.map { it ?: JSONObject.NULL }))
        }))

    companion object {
        fun fromJson(o: JSONObject): ChartData? = runCatching {
            val xs = o.getJSONArray("x").let { a -> (0 until a.length()).map { a.getString(it) } }
            val series = o.getJSONArray("series").objects().map { s ->
                val v = s.getJSONArray("values")
                ChartSeries(s.optString("label"), s.optString("unit"), s.optString("format", "number"), (0 until v.length()).map { if (v.isNull(it)) null else v.getDouble(it) })
            }
            ChartData(o.optString("title"), o.optString("kind", "line"), xs, series, if (o.isNull("note")) null else o.optString("note").ifEmpty { null })
        }.getOrNull()
    }
}

object Charts {
    /** More points than this on a line are averaged into groups, so a one-hour run still fits a phone screen. */
    const val MAX_LINE_POINTS = 240
    const val MAX_BARS = 60
    const val MAX_SERIES = 3

    /**
     * Turns Claude's recipe into a chart, or an error text Claude can act on.
     * The recipe: {"title", "kind": "line" or "bars", "sql", "x": column, "y": [{"column", "label", "unit"}]}.
     */
    fun build(db: Sql, recipe: JSONObject): Pair<ChartData?, Lookup> {
        val title = recipe.optString("title").trim().ifEmpty { "Chart" }
        val sql = recipe.optString("sql")
        fun bad(why: String) = null to Lookup(title, sql, 0, why)
        val kind = recipe.optString("kind", "line").lowercase().let { if (it == "bar") "bars" else it }
        if (kind != "line" && kind != "bars") return bad("kind must be \"line\" or \"bars\".")
        val ys = recipe.optJSONArray("y")?.objects().orEmpty()
        if (ys.isEmpty() || ys.size > MAX_SERIES) return bad("Give 1 to $MAX_SERIES series in \"y\".")
        val q = Query.check(sql).getOrElse { return bad(it.message ?: "The query is not allowed.") }
        val t = try { db.query(q, maxRows = 20_000) } catch (e: Exception) { return bad((e.message ?: "The query failed.").lines().first().take(300)) }
        if (t.rows.size < 2) return bad("The query returned ${t.rows.size} rows; a chart needs at least 2.")
        val xi = t.col(recipe.optString("x"))
        if (xi < 0) return bad("Column \"${recipe.optString("x")}\" for x is not in the result (${t.columns.joinToString()}).")
        val cols = ys.map { y -> t.col(y.optString("column")).also { if (it < 0) return bad("Column \"${y.optString("column")}\" is not in the result (${t.columns.joinToString()}).") } }
        if (kind == "bars" && t.rows.size > MAX_BARS) return bad("${t.rows.size} bars are too many for a phone: group by week or month, or use a line.")

        var xs = t.rows.map { Query.cell(it[xi]) }
        var vals = cols.map { c -> t.rows.map { (it[c] as? Number)?.toDouble() } }
        if (vals.all { v -> v.all { it == null } }) return bad("The chosen columns have no numbers in these rows.")
        if (xs.size > MAX_LINE_POINTS) {
            val step = xs.size.toDouble() / MAX_LINE_POINTS
            val groups = (0 until MAX_LINE_POINTS).map { (it * step).toInt() until minOf(((it + 1) * step).toInt().coerceAtLeast((it * step).toInt() + 1), xs.size) }
            val oldXs = xs
            xs = groups.map { oldXs[it.first] }
            vals = vals.map { v -> groups.map { g -> g.mapNotNull { v[it] }.takeIf { it.isNotEmpty() }?.average() } }
        }
        val series = ys.mapIndexed { i, y ->
            val col = t.columns[cols[i]]
            ChartSeries(y.optString("label").ifEmpty { col }, y.optString("unit"), format(col, y.optString("unit")), vals[i])
        }
        return ChartData(title, kind, xs, series, recipe.optString("note").ifEmpty { null }) to Lookup(title, q, t.rows.size)
    }

    /** How to write a series' values, from its column name: paces as m:ss, sleep and other minutes as h:mm. */
    internal fun format(column: String, unit: String): String {
        val c = column.lowercase()
        return when {
            c.endsWith("sec_per_km") || unit.contains("/km") -> "pace"
            c.endsWith("_min") && !c.contains("zone") && !c.contains("hard") || unit == "h:mm" -> "duration"
            else -> "number"
        }
    }

    /** What Claude gets back after a chart is drawn: enough to talk about it without seeing it. */
    fun describe(c: ChartData): String = buildString {
        append("Chart drawn for the person: \"${c.title}\", ${c.x.size} points from ${c.x.first()} to ${c.x.last()}.")
        c.series.forEach { s ->
            val v = s.values.filterNotNull()
            if (v.isNotEmpty()) append(" ${s.label}: first ${Query.cell(v.first().round1())}, last ${Query.cell(v.last().round1())}, lowest ${Query.cell(v.min().round1())}, highest ${Query.cell(v.max().round1())}${if (s.unit.isNotEmpty()) " " + s.unit else ""}.")
        }
        append(" The person sees the chart under your answer: say in words what it shows, do not list its numbers.")
    }
}
