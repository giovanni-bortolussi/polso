package com.polso.ritmo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import java.time.LocalDate
import java.time.MonthDay

/**
 * Birthdays from Google Contacts. Google's "Birthdays" calendar shows on calendar.google.com and in the Google Calendar app,
 * but it is not synced into Android's calendar database, so Ritmo reads the birthdays where they really are: in the contacts.
 */
object ContactsSource {
    fun granted(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** How many people have their birthday on [day]. Null without access to the contacts. */
    fun birthdays(c: Context, day: LocalDate): Int? {
        if (!granted(c)) return null
        val cols = arrayOf(ContactsContract.CommonDataKinds.Event.CONTACT_ID, ContactsContract.CommonDataKinds.Event.START_DATE)
        val where = "${ContactsContract.Data.MIMETYPE} = ? AND ${ContactsContract.CommonDataKinds.Event.TYPE} = ?"
        val args = arrayOf(ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString())
        val people = mutableSetOf<Long>()
        runCatching {
            c.contentResolver.query(ContactsContract.Data.CONTENT_URI, cols, where, args, null)?.use { k ->
                while (k.moveToNext()) {
                    val md = monthDay(k.getString(1) ?: continue) ?: continue
                    if (falls(md, day)) people += k.getLong(0)
                }
            }
        }.onFailure { return null }
        return people.size
    }

    /** Feb 29 birthdays are counted on Feb 28 in years that have no Feb 29. */
    private fun falls(md: MonthDay, day: LocalDate) =
        MonthDay.from(day) == md || (md.monthValue == 2 && md.dayOfMonth == 29 && !day.isLeapYear && day.monthValue == 2 && day.dayOfMonth == 28)

    /** "--02-13" (no year), "1929-09-24", and the rarer "19290924" or "02-13". */
    internal fun monthDay(raw: String): MonthDay? {
        val s = raw.trim()
        val m = Regex("""^(?:--|\d{4}-)?(\d{1,2})-(\d{1,2})""").find(s) ?: Regex("""^\d{4}(\d{2})(\d{2})$""").find(s) ?: return null
        return runCatching { MonthDay.of(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }.getOrNull()
    }
}
