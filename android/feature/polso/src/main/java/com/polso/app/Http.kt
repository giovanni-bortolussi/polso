package com.polso.app

import com.polso.ui.*

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection

/** The most Polso reads from one answer of WHOOP or Garmin. Real answers are far smaller; this only stops a broken one from filling the phone's memory. */
private const val MAX_ANSWER_BYTES = 16 * 1024 * 1024

/** Reads an answer as text, but never more than [max] bytes. */
fun InputStream.readTextCapped(max: Int = MAX_ANSWER_BYTES): String = use { input ->
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        if (out.size() + n > max) throw IOException("The answer was too large to read.")
        out.write(buf, 0, n)
    }
    out.toString("UTF-8")
}

/** The status code and the body (the error body when the request failed), then lets go of the connection. */
fun HttpURLConnection.answer(): Pair<Int, String> = try {
    val code = responseCode
    code to ((if (code in 200..299) inputStream else errorStream)?.readTextCapped() ?: "")
} finally {
    disconnect()
}
