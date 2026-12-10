package com.polso.core

import org.json.JSONObject

/* ---------------- a small, plain picture of a conversation with Claude ---------------- */

sealed interface Part {
    data class Text(val text: String) : Part
    /** Claude asks for a tool: [input] is the JSON it wrote. */
    data class ToolUse(val id: String, val name: String, val input: JSONObject) : Part
    /** The phone's answer to a tool request. */
    data class ToolResult(val id: String, val text: String, val error: Boolean = false) : Part
}

/**
 * One turn. For Claude's own turns, [raw] is the answer exactly as the Claude library returned it:
 * it must be sent back untouched on the next request (Claude's thinking is part of it), so the app keeps it here.
 */
class Msg(val fromPerson: Boolean, val parts: List<Part>, val raw: Any? = null)

class Reply(val parts: List<Part>, val stop: String, val raw: Any?, val inputTokens: Long = 0, val outputTokens: Long = 0,
    val cacheReadTokens: Long = 0, val cacheWriteTokens: Long = 0)

class ToolDef(val name: String, val description: String, val schema: JSONObject)

/** The app's bridge to Claude. Called from a background thread; throws when Claude cannot be reached. */
fun interface Llm {
    fun send(system: String, messages: List<Msg>, tools: List<ToolDef>): Reply
}

class Answer(val text: String, val lookups: List<Lookup>, val charts: List<ChartData>, val inputTokens: Long, val outputTokens: Long,
    val cacheReadTokens: Long, val cacheWriteTokens: Long, val requests: Int)

/**
 * Lets Claude answer with the database at hand: it may run queries and draw charts, a few times, before it writes its answer.
 * Everything Claude looked at is returned with the answer, so the app can show it ("Looked at ...").
 */
object Agent {
    const val MAX_LOOKUPS = 6
    const val MAX_CHARTS = 2
    private const val MAX_ROUNDS = 10
    /** Queries that failed do not count as lookups, but they are not free either: after this many tries of any kind, Claude has to answer. */
    private const val MAX_TRIES = 16

    val queryTool = ToolDef(
        "query",
        "Look something up in the person's data: runs one read-only SQLite SELECT on their phone and returns the rows (at most ${Query.MAX_ROWS}). " +
            "Use it whenever the summary you were given is not enough to answer well: an older run, km splits, a comparison between months, a pattern over many days. " +
            "Tables and columns are in the data dictionary. Prefer one well-aimed query with GROUP BY over several small ones. " +
            "You can make at most $MAX_LOOKUPS lookups per answer.",
        JSONObject("""{"type":"object","additionalProperties":false,"required":["why","sql"],"properties":{
            "why":{"type":"string","description":"What you are looking at, in 3 to 8 plain words the person will read under your answer, e.g. \"Sunday's run, km by km\" or \"Sleep, last 3 months\". No SQL words."},
            "sql":{"type":"string","description":"One SQLite SELECT statement."}}}"""),
    )

    val chartTool = ToolDef(
        "chart",
        "Draw a chart for the person, under your answer. You send a query and say which columns to draw; the phone runs it and draws the chart in the app's own style. " +
            "Use it when the person asks to see something, or when a picture explains the answer better than words (a trend over months, heart rate along a run). " +
            "Kinds: \"line\" for something over time or along a run (any number of rows; long ones are thinned), \"bars\" for totals per week or month (at most ${Charts.MAX_BARS} bars). " +
            "x is the column for the horizontal axis (a date, a week, a month, km, or t_sec / 60.0 for minutes). Up to ${Charts.MAX_SERIES} series; two series with different units are each drawn on their own scale. " +
            "For pace use a *_sec_per_km column: the app writes it as m:ss. For sleep use *_min columns: the app writes h:mm. Sort the rows by x. At most $MAX_CHARTS charts per answer.",
        JSONObject("""{"type":"object","additionalProperties":false,"required":["title","kind","sql","x","y"],"properties":{
            "title":{"type":"string","description":"A short plain title, e.g. \"Heart rate on easy runs, by month\"."},
            "kind":{"type":"string","enum":["line","bars"]},
            "sql":{"type":"string","description":"One SQLite SELECT that returns the x column and the y columns, sorted by x."},
            "x":{"type":"string","description":"Name of the result column for the horizontal axis."},
            "y":{"type":"array","minItems":1,"maxItems":${Charts.MAX_SERIES},"items":{"type":"object","additionalProperties":false,"required":["column","label"],"properties":{
                "column":{"type":"string"},"label":{"type":"string","description":"Plain words for the legend, e.g. \"Heart rate\"."},"unit":{"type":"string","description":"e.g. bpm, km, ms, %. Leave empty for pace and sleep."}}}}}}"""),
    )

    val tools = listOf(queryTool, chartTool)

    /** What Claude is told about using the tools, added to the coach's own instructions. */
    val rules = """
You can look things up in the person's data with the query tool, and draw charts with the chart tool.
Start from the summary you are given. Look things up when the summary is not enough: do not guess what an older run or night was like.
When the person asks to see something ("show me", "how did X change"), draw a chart and say in one or two sentences what it shows.
Keep lookups few and aimed. Never show SQL, table names or column names to the person: talk about their runs and nights in plain words.
If a lookup returns nothing, say plainly that the data is not there.""".trim()

    fun run(llm: Llm, db: Sql, system: String, start: List<Msg>, maxLookups: Int = MAX_LOOKUPS, withTools: Boolean = true): Answer {
        val messages = start.toMutableList()
        val lookups = mutableListOf<Lookup>(); val charts = mutableListOf<ChartData>()
        var inTok = 0L; var outTok = 0L; var cacheRead = 0L; var cacheWrite = 0L; var requests = 0
        var lastText = ""
        repeat(MAX_ROUNDS) {
            val reply = llm.send(system, messages, if (withTools) tools else emptyList())
            requests++; inTok += reply.inputTokens; outTok += reply.outputTokens; cacheRead += reply.cacheReadTokens; cacheWrite += reply.cacheWriteTokens
            val text = reply.parts.filterIsInstance<Part.Text>().joinToString("\n") { it.text }.trim()
            if (text.isNotEmpty()) lastText = text
            val uses = reply.parts.filterIsInstance<Part.ToolUse>()
            if (reply.stop == "refusal") throw IllegalStateException("Claude declined to answer this one. Try asking in a different way.")
            if (uses.isEmpty() || reply.stop != "tool_use") {
                if (text.isEmpty() && lastText.isEmpty()) throw IllegalStateException("Claude sent an empty answer")
                return Answer(text.ifEmpty { lastText }, lookups, charts, inTok, outTok, cacheRead, cacheWrite, requests)
            }
            messages += Msg(false, reply.parts, reply.raw)
            // Every tool request of this turn is answered in one message, as Claude expects.
            messages += Msg(true, uses.map { u -> result(db, u, lookups, charts, maxLookups) })
        }
        return Answer(lastText.ifEmpty { "I looked at your data but ran out of steps before I could answer. Ask me again, a little more narrowly." },
            lookups, charts, inTok, outTok, cacheRead, cacheWrite, requests)
    }

    private fun result(db: Sql, u: Part.ToolUse, lookups: MutableList<Lookup>, charts: MutableList<ChartData>, maxLookups: Int): Part.ToolResult = when {
        u.name != "query" && u.name != "chart" -> Part.ToolResult(u.id, "There is no tool called ${u.name}.", true)
        lookups.size >= MAX_TRIES -> Part.ToolResult(u.id, "Too many tries for one answer. Answer now with what you have.", true)
        else -> run(db, u, lookups, charts, maxLookups)
    }

    private fun run(db: Sql, u: Part.ToolUse, lookups: MutableList<Lookup>, charts: MutableList<ChartData>, maxLookups: Int): Part.ToolResult = when (u.name) {
        // Charts are kept in the same list but have their own limit.
        "query" -> if (lookups.count { it.error == null } - charts.size >= maxLookups)
            Part.ToolResult(u.id, "You have used all $maxLookups lookups for this answer. Answer now with what you have.", true)
        else {
            val (text, l) = Query.run(db, u.input.optString("sql"), u.input.optString("why").trim().ifEmpty { "Your data" })
            lookups += l
            Part.ToolResult(u.id, text, l.error != null)
        }
        "chart" -> if (charts.size >= MAX_CHARTS) Part.ToolResult(u.id, "You have already drawn $MAX_CHARTS charts for this answer.", true)
        else {
            val (c, l) = Charts.build(db, u.input)
            lookups += l
            if (c == null) Part.ToolResult(u.id, "Error: ${l.error}", true) else { charts += c; Part.ToolResult(u.id, Charts.describe(c)) }
        }
        else -> error("unreachable")
    }
}
