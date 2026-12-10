package com.polso.ui

import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [block] and ignores a failure: for best-effort side effects (opening another app, closing a cursor,
 * redrawing a widget) where nothing useful can be done if it fails. Unlike a bare `runCatching`, it has no
 * result to forget, and it lets coroutine cancellation through.
 */
inline fun quietly(block: () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
    }
}
