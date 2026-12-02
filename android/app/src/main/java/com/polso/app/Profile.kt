package com.polso.app

import android.content.Context
import java.time.LocalDate
import java.time.Period
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What you tell Polso about yourself. Kept on this phone only. */
data class Profile(
    /** Full birth date, or null. */
    val birthDate: LocalDate? = null,
    /** Month and year only, the more private choice. */
    val birthMonth: YearMonth? = null,
    val heightCm: Int? = null,
) {
    /** Age in whole years. With month and year only, it is counted from the 1st of that month. */
    fun age(today: LocalDate): Int? = (birthDate ?: birthMonth?.atDay(1))?.let { Period.between(it, today).years }

    fun birthText(): String? = birthDate?.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))
        ?: birthMonth?.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))

    val isEmpty get() = birthDate == null && birthMonth == null && heightCm == null
}

object Profiles {
    private const val PREFS = "polso_profile"
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(c: Context): Profile = Profile(
        p(c).getString("birth_date", null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        p(c).getString("birth_month", null)?.let { runCatching { YearMonth.parse(it) }.getOrNull() },
        p(c).getInt("height_cm", 0).takeIf { it > 0 },
    )

    fun save(c: Context, pr: Profile) {
        p(c).edit().clear()
            .apply { pr.birthDate?.let { putString("birth_date", it.toString()) } }
            .apply { pr.birthMonth?.let { putString("birth_month", it.toString()) } }
            .apply { pr.heightCm?.let { putInt("height_cm", it) } }
            .apply()
    }
}

/** The latest weight in Health Connect (from Feelfit or any scale app). */
data class Weight(val kg: Double, val date: LocalDate, val app: String)

fun latestWeight(days: List<Day>): Weight? =
    days.lastOrNull { it.weightKg != null }?.let { Weight(it.weightKg!!, it.date, it.weightApp ?: "") }
