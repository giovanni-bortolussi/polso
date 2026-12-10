package com.polso.ritmo

import com.polso.ui.quietly

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract

/** A calendar on the phone, as Google Calendar syncs it. */
data class Cal(val id: Long, val name: String, val account: String, val color: Int, val owner: String, val visible: Boolean)

/** One occurrence of an event (a repeating event has one per day). All-day ones are stored at UTC midnight. */
data class Inst(val calId: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean, val color: Int, val skipped: Boolean)

object CalendarSource {
    /**
     * Made-up calendars for the prototype and for screenshots, so the settings page can be tried without reading the phone's
     * real calendars. Their ids are negative, so they can never match a real calendar.
     */
    fun sample(c: Context): List<Cal> {
        val names = c.resources.getStringArray(R.array.ritmo_sample_calendars)
        val colors = listOf(0xFF039BE5, 0xFFF4511E, 0xFF33B679, 0xFF8E24AA, 0xFF0B8043).map { it.toInt() }
        return names.mapIndexed { i, n -> Cal(-100L - i, n, if (i == 4) "Google" else "you@gmail.com", colors[i % colors.size], "", true) }
    }

    fun granted(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun calendars(c: Context): List<Cal> {
        if (!granted(c)) return emptyList()
        val cols = arrayOf(
            CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR, CalendarContract.Calendars.OWNER_ACCOUNT, CalendarContract.Calendars.VISIBLE,
        )
        val out = mutableListOf<Cal>()
        quietly {
            c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, cols, null, null, null)?.use { k ->
                while (k.moveToNext()) out += Cal(
                    k.getLong(0), k.getString(1) ?: "", k.getString(2) ?: "", k.getInt(3), k.getString(4) ?: "", k.getInt(5) == 1,
                )
            }
        }
        return out.sortedWith(compareBy({ it.account.lowercase() }, { it.name.lowercase() }))
    }

    /** Every occurrence between [from] and [to] in the calendars [ids], in time order. */
    fun instances(c: Context, from: Long, to: Long, ids: Set<Long>): List<Inst> {
        if (!granted(c) || ids.isEmpty()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from); ContentUris.appendId(it, to)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.CALENDAR_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS, CalendarContract.Instances.STATUS,
        )
        val where = "${CalendarContract.Instances.CALENDAR_ID} IN (${ids.joinToString(",")})"
        val out = mutableListOf<Inst>()
        quietly {
            c.contentResolver.query(uri, cols, where, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { k ->
                while (k.moveToNext()) {
                    // Events you declined, and cancelled ones, are left out.
                    val skipped = k.getInt(6) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED ||
                        k.getInt(7) == CalendarContract.Events.STATUS_CANCELED
                    out += Inst(k.getLong(0), k.getString(1)?.trim().orEmpty().ifEmpty { c.getString(R.string.ritmo_untitled) },
                        k.getLong(2), k.getLong(3), k.getInt(4) == 1, k.getInt(5), skipped)
                }
            }
        }
        return out
    }
}
