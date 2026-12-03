package com.polso.app

import android.content.Context
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.sin

/**
 * Sample data, used only when Polso is started with the "demo" extra (for screenshots on an emulator).
 * Never used on a real phone unless started that way.
 */
object Demo {
    fun days(today: LocalDate): List<Day> {
        val zone = ZoneId.systemDefault()
        return (55 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            val k = back.toDouble()
            val run = back % 3 == 1
            val workouts = if (run) {
                val km = listOf(6.2, 8.0, 5.1, 10.4, 7.3)[back % 5]
                val pace = 395 - (55 - back) * 0.45
                val start = d.atTime(18, 30).atZone(zone).toInstant()
                listOf(Workout(start, start.plusSeconds((km * pace).toLong()), "Run", km, "Garmin"))
            } else emptyList()
            // Sleep gets shorter and breathing goes up over the last two weeks, so Trends has something to show.
            val tired = (14 - back).coerceAtLeast(0)
            Day(
                date = d,
                sleepMin = (440 + 18 * sin(k * 1.3) - tired * 5).toInt(),
                sleepApp = "WHOOP",
                restingHr = 52.0 + 1.2 * sin(k * 0.9),
                breathing = 14.5 + 0.15 * sin(k * 0.7) + tired * 0.06,
                oxygen = 96.4 + 0.4 * sin(k * 1.1),
                workouts = workouts,
                weightKg = if (back % 2 == 0) 74.8 - (55 - back) * 0.01 + 0.2 * sin(k) else null,
                weightApp = "Feelfit",
            )
        }
    }

    /** Puts a sample goal, profile, Claude setting, notes and chats in place, so every screen has something to show. */
    fun seed(c: Context, today: LocalDate) {
        if (Goals.load(c) == null) Goals.save(c, Goal(GoalType.WEEKLY_KM, 25.0, note = "Build up for a half marathon in spring."))
        if (Profiles.load(c).isEmpty) Profiles.save(c, Profile(null, YearMonth.of(1988, 5), 180))
        if (!ClaudeSettings.hasKey(c)) {
            ClaudeSettings.setKey(c, "sk-ant-demo-key-for-screenshots-only")
            ClaudeSettings.setLevel(c, Level.SUMMARIES)
        }
        Facts.seed(c, listOf("Knee hurts on long downhills", "Prefers running in the morning"))
        // Seeded once a day (and again when these samples change), so the notes always quote this week's sample runs.
        val prefs = c.getSharedPreferences("demo", Context.MODE_PRIVATE)
        val mark = "$today/2"
        if (prefs.getString("seeded", null) == mark) return
        prefs.edit().putString("seeded", mark).apply()
        fun at(d: LocalDate, h: Int, m: Int) = LocalDateTime.of(d, java.time.LocalTime.of(h, m))
        val model = ClaudeSettings.model(c).title
        // The notes quote the sample data, so every screen tells the same story (Coach, Plan, Trends, the widget).
        val sample = days(today)
        fun weekKm(upTo: LocalDate): Double {
            val monday = upTo.with(java.time.DayOfWeek.MONDAY)
            return sample.filter { !it.date.isBefore(monday) && !it.date.isAfter(upTo) }.sumOf { d -> d.workouts.sumOf { it.km ?: 0.0 } }
        }
        fun km(v: Double) = if (v % 1.0 == 0.0) "%.0f".format(java.util.Locale.ENGLISH, v) else "%.1f".format(java.util.Locale.ENGLISH, v)
        val goal = 25.0
        val done = weekKm(today)
        val left = (goal - done).coerceAtLeast(0.0)
        val first = kotlin.math.round(left / 2)
        val second = left - first
        val sleepMin = sample.last().sleepMin ?: 0
        val sleepText = "${sleepMin / 60}h ${"%02d".format(sleepMin % 60)}m"
        val breathText = "%.1f".format(java.util.Locale.ENGLISH, sample.last().breathing ?: 0.0)
        CoachStore.put(c, CoachDay(today.minusDays(3), CoachNote("A good week to build.", "Rested, go for 7 km easy", "Run 7 km easy.",
            "Sleep and breathing are in your normal, so aim for the full 25 km in three runs.", "rested · steady sleep", "fresh",
            emptyList(), emptyMap(), at(today.minusDays(3), 7, 35), model), emptyList()))
        CoachStore.put(c, CoachDay(today.minusDays(2), CoachNote("Rest, or a 20 minute walk.", "A bit tired, rest today", "Rest today. Two runs in a row and a short night.",
            "${km(weekKm(today.minusDays(2)))} of 25 km so far, still easy to reach.", "two runs in a row", "tired", emptyList(), emptyMap(), at(today.minusDays(2), 7, 41), model),
            listOf(ChatMsg(true, "Can I do a gym session instead?"),
                ChatMsg(false, "Yes, keep it light: upper body and core, no legs. Your legs need the day for tomorrow's run."))))
        CoachStore.put(c, CoachDay(today.minusDays(1), CoachNote("Keep it easy today.", "Breathing up, keep it easy", "6 km easy, no speed work.",
            "Your breathing rate is starting to rise, so keep this week gentle.", "breathing rising", "steady", emptyList(), emptyMap(), at(today.minusDays(1), 7, 38), model),
            listOf(ChatMsg(true, "Ran 6 km, felt heavy."),
                ChatMsg(false, model = model, text = "That fits your short sleep. Tomorrow's note will take it into account. Try to be in bed by 23:00 tonight."))))
        CoachStore.put(c, CoachDay(today, CoachNote(
            "Split the last ${km(left)} km in two.",
            "Short sleep, run an easy ${km(first)} km",
            "Run an easy ${km(first)} km, slow enough to talk. Skip the hills, your knee will thank you.",
            "You have ${km(done)} of 25 km. You slept little and your breathing is up, so two short runs are kinder than one long one. Do the other ${km(second)} km on Sunday if you feel good.",
            "short sleep · breathing up",
            "tired",
            listOf(Why("Sleep $sleepText ↓", "SLEEP"), Why("Breathing $breathText ↑", "BREATHING"), Why("${km(done)} of 25 km", "KM")),
            mapOf("SLEEP" to "Down for 2 weeks. The late runs may play a part.",
                "BREATHING" to "Above your normal this week. This often goes with short sleep. Easy days help.",
                "PACE" to "About 25 seconds per km faster than two months ago. Your base is growing.",
                "KM" to "Most weeks fall short by one run, not by distance."),
            at(today, 7, 40), model),
            listOf(ChatMsg(true, "I feel fine actually. Can I do the ${km(left)} km today?"),
                ChatMsg(false, "You can, and you'd likely finish it. But short nights and a higher breathing rate often show up as a heavy run and a slower week after. ${km(first)} today and ${km(second)} on Sunday gets you to 25 with less risk."),
                ChatMsg(true, "Is my pace improving?"),
                ChatMsg(false, "Yes. Your runs are about 25 seconds per km faster than two months ago, at a similar effort. Keep most runs easy and it will keep moving.", "PACE")),
        ))
    }
}
