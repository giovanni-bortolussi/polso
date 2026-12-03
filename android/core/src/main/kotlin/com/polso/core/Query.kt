package com.polso.core

/** One lookup the coach made: why (in its own words, shown under the answer), the query, and how it went. */
data class Lookup(val why: String, val sql: String, val rows: Int, val error: String? = null)

/**
 * The free question tool: Claude writes a query, the phone runs it, and only the result goes back.
 * Queries can only read. Results are capped, so a careless query cannot send the whole database.
 */
object Query {
    const val MAX_ROWS = 200
    const val MAX_CHARS = 8000

    private val forbidden = Regex("""\b(insert|update|delete|drop|alter|create|attach|detach|pragma|vacuum|reindex|load_extension)\b|\breplace\s+into\b""", RegexOption.IGNORE_CASE)

    /** The query with comments and a trailing semicolon removed, or an error that says what is not allowed. */
    fun check(sql: String): Result<String> {
        val clean = sql.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), " ").lines().joinToString("\n") { stripLineComment(it) }.trim().trimEnd(';').trim()
        if (clean.isEmpty()) return fail("The query is empty.")
        // Words inside quotes are data, not commands: look at the query without its text values.
        val bare = clean.replace(Regex("""'(?:[^']|'')*'"""), "''").replace(Regex(""""[^"]*""""), "\"\"")
        if (';' in bare) return fail("Send one query at a time, without ';'.")
        if (!Regex("""^\s*(select|with)\b""", RegexOption.IGNORE_CASE).containsMatchIn(bare)) return fail("Only SELECT queries are allowed (they may start with WITH).")
        forbidden.find(bare)?.let { return fail("'${it.value}' is not allowed: the data can only be read.") }
        return Result.success(clean)
    }

    private fun stripLineComment(line: String): String {
        var inText = false
        for (i in line.indices) {
            if (line[i] == '\'') inText = !inText
            if (!inText && line.startsWith("--", i)) return line.substring(0, i)
        }
        return line
    }

    private fun fail(why: String) = Result.failure<String>(IllegalArgumentException(why))

    /** Runs a checked query. Errors come back as text, so Claude can read them and correct itself. */
    fun run(db: Sql, sql: String, why: String, maxRows: Int = MAX_ROWS): Pair<String, Lookup> {
        val q = check(sql).getOrElse { return "Error: ${it.message}" to Lookup(why, sql, 0, it.message) }
        return try {
            val t = db.query(q, maxRows = maxRows)
            format(t) to Lookup(why, q, t.rows.size)
        } catch (e: Exception) {
            val msg = (e.message ?: "The query failed.").lines().first().take(300)
            "Error: $msg\nCheck the table and column names in the data dictionary and try again." to Lookup(why, q, 0, msg)
        }
    }

    /** A result as compact text: a header line, then one line per row, values separated by " | ". */
    fun format(t: Table): String {
        if (t.rows.isEmpty()) return "No rows. (Columns: ${t.columns.joinToString()})"
        val sb = StringBuilder(t.columns.joinToString(" | ")).append('\n')
        var shown = 0
        for (r in t.rows) {
            val line = r.joinToString(" | ") { cell(it) }
            if (sb.length + line.length > MAX_CHARS) break
            sb.append(line).append('\n'); shown++
        }
        if (shown < t.rows.size || t.truncated) sb.append("(Only the first $shown rows are shown. Narrow the query, or add it up with GROUP BY.)\n")
        return sb.toString().trimEnd()
    }

    internal fun cell(v: Any?): String = when (v) {
        null -> ""
        is Double -> if (v == Math.rint(v) && kotlin.math.abs(v) < 1e12) v.toLong().toString() else ((v * 1000).let { Math.round(it) } / 1000.0).toString()
        is Float -> cell(v.toDouble())
        else -> v.toString().replace('\n', ' ')
    }
}
