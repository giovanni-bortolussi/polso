package com.polso.core

/** The result of a query: column names and rows of plain values (Long, Double, String or null). */
data class Table(val columns: List<String>, val rows: List<List<Any?>>, val truncated: Boolean = false) {
    fun col(name: String): Int = columns.indexOfFirst { it.equals(name, ignoreCase = true) }
}

/**
 * The few things Polso's data layer needs from a database. On the phone this is Android's SQLite;
 * in the tests it is a desktop SQLite. Keeping it this small is what lets the same code run in both.
 */
interface Sql {
    fun exec(sql: String, args: List<Any?> = emptyList())
    /** Runs a query and returns at most [maxRows] rows; [Table.truncated] says whether more were left out. */
    fun query(sql: String, args: List<Any?> = emptyList(), maxRows: Int = Int.MAX_VALUE): Table
    /** Runs [block] as one transaction (all or nothing, and much faster for many inserts). */
    fun <T> tx(block: () -> T): T
}

internal fun Sql.one(sql: String, args: List<Any?> = emptyList()): Any? = query(sql, args, 1).rows.firstOrNull()?.firstOrNull()
