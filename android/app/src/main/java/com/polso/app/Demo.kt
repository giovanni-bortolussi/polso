package com.polso.app

import androidx.core.content.edit
import android.content.Context
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.polso.core.ChartData
import com.polso.core.ChartSeries
import com.polso.core.GarminDetail
import com.polso.core.Llm
import com.polso.core.Msg
import com.polso.core.Part
import com.polso.core.Raw
import com.polso.core.Reply
import com.polso.core.ToolDef
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sin

/**
 * Sample data, used only when Polso is started with the "demo" extra (for screenshots on an emulator).
 * Never used on a real phone unless started that way.
 */
object Demo {
    /** Set while Polso runs in demo mode: the coach's answers then come from [DemoLlm] on the phone, and nothing is sent. */
    @Volatile var llm: Llm? = null

    /**
     * Test hook, demo mode only (`--ei slow N` on the demo launch): each coach answer takes N seconds and opens a real connection
     * to Claude's server every second meanwhile, the way a long answer keeps a connection open. Lets a test leave the app mid-answer.
     */
    @Volatile var slowSeconds = 0

    fun slowNet() {
        repeat(slowSeconds) {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress("api.anthropic.com", 443), 5000) }
            Thread.sleep(1000)
        }
    }

    /**
     * Demo mode puts sample notes and chats in place, so it is only allowed where there is nothing of yours to write over:
     * a fresh install (an emulator, a test phone) or one that has been in demo mode before. Any app on a phone can start
     * Polso with the "demo" extra; on a phone that holds your own keys or chats that request is ignored.
     */
    fun allowed(c: Context): Boolean {
        if (c.getSharedPreferences("demo", Context.MODE_PRIVATE).contains("seeded")) return true
        return !ClaudeSettings.hasKey(c) && !Whoop.hasApp(c) && !Whoop.signedIn(c) && !Garmin.hasKey(c) && CoachStore.days(c).isEmpty()
    }

    private var made: Pair<LocalDate, Triple<WhoopData, List<JSONObject>, Raw>>? = null

    /** Nine months of sample records in the shapes WHOOP and Garmin send, so demo mode goes through the same code as real data. */
    @Synchronized
    private fun records(today: LocalDate): Triple<WhoopData, List<JSONObject>, Raw> {
        made?.let { if (it.first == today) return it.second }
        val zone = ZoneId.systemDefault()
        fun inst(t: LocalDateTime) = t.atZone(zone).toInstant()
        fun offset(t: LocalDateTime) = zone.rules.getOffset(inst(t)).id.let { if (it == "Z") "+00:00" else it }
        val garminTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH)
        val sleeps = mutableListOf<JSONObject>(); val recs = mutableListOf<JSONObject>(); val cycles = mutableListOf<JSONObject>()
        val runs = mutableListOf<JSONObject>(); val workouts = mutableListOf<JSONObject>(); val details = HashMap<String, JSONObject>()
        for (back in 269 downTo 0) {
            val d = today.minusDays(back.toLong())
            val k = back.toDouble()
            // Sleep gets shorter and breathing goes up over the last two weeks, so the coach has something to say.
            val tired = (14 - back).coerceAtLeast(0)
            val asleep = (440 + 18 * sin(k * 1.3) - tired * 5).toInt()
            val deep = 85 + (8 * sin(k * 0.8)).toInt() - tired; val rem = 100 + (10 * sin(k * 1.7)).toInt() - tired
            val bed = d.minusDays(1).atTime(23, 20); val wake = bed.plusMinutes(asleep + 28L)
            sleeps += JSONObject().put("id", "s$back").put("start", inst(bed).toString()).put("end", inst(wake).toString()).put("timezone_offset", offset(bed)).put("nap", false)
                .put("score_state", "SCORED").put("score", JSONObject()
                    .put("stage_summary", JSONObject().put("total_in_bed_time_milli", (asleep + 28) * 60_000L).put("total_awake_time_milli", 28 * 60_000L)
                        .put("total_light_sleep_time_milli", (asleep - deep - rem) * 60_000L).put("total_slow_wave_sleep_time_milli", deep * 60_000L)
                        .put("total_rem_sleep_time_milli", rem * 60_000L).put("disturbance_count", 6 + back % 5).put("sleep_cycle_count", 4 + back % 2))
                    .put("sleep_needed", JSONObject().put("baseline_milli", 460 * 60_000L).put("need_from_sleep_debt_milli", 15 * 60_000L)
                        .put("need_from_recent_strain_milli", 10 * 60_000L).put("need_from_recent_nap_milli", 0))
                    .put("respiratory_rate", 14.5 + 0.15 * sin(k * 0.7) + tired * 0.06).put("sleep_performance_percentage", 86.0 - tired)
                    .put("sleep_consistency_percentage", 74.0).put("sleep_efficiency_percentage", 93.0))
            recs += JSONObject().put("sleep_id", "s$back").put("score_state", "SCORED").put("score", JSONObject()
                .put("recovery_score", if (back < 7) listOf(41, 82, 45, 69, 71, 28, 66)[back] else (66 + 14 * sin(k * 0.9) - tired * 2).toInt()).put("resting_heart_rate", (52.0 + 1.2 * sin(k * 0.9) + tired * 0.2).toInt())
                .put("hrv_rmssd_milli", 62.0 + 6 * sin(k * 0.6) - tired * 0.8 + (269 - back) * 0.02).put("spo2_percentage", 96.4 + 0.4 * sin(k * 1.1)).put("skin_temp_celsius", 33.4))
            val run = back % 3 == 1
            cycles += JSONObject().put("id", 5000 + back).put("start", inst(bed).toString()).put("timezone_offset", offset(bed)).put("score_state", "SCORED")
                .put("score", JSONObject().put("strain", (if (run) 13.5 else 8.0) + 1.5 * sin(k * 1.9)).put("kilojoule", 10200.0).put("average_heart_rate", 62).put("max_heart_rate", if (run) 172 else 128))
            if (run) {
                val km = listOf(6.2, 8.0, 5.1, 10.4, 7.3)[back % 5]
                // A little faster every month, at the same heart rate: the sample runner is getting fitter.
                val pace = 372 + back * 0.12 + 6 * sin(k)
                val secs = km * pace
                val start = d.atTime(18, 30)
                val id = (70_000_000 + (269 - back)).toString()
                runs += JSONObject().put("activityId", id.toLong()).put("startTimeLocal", start.format(garminTime))
                    .put("startTimeGMT", inst(start).atZone(java.time.ZoneOffset.UTC).toLocalDateTime().format(garminTime))
                    .put("activityType", JSONObject().put("typeKey", "running"))
                    .put("distance", km * 1000).put("duration", secs).put("elapsedDuration", secs + 45).put("movingDuration", secs - 10)
                    .put("averageHR", 148 + (3 * sin(k * 0.5)).toInt()).put("maxHR", 171).put("averageRunningCadenceInStepsPerMinute", 170.0).put("avgStrideLength", 102.0)
                    .put("elevationGain", 40.0 + back % 30).put("elevationLoss", 38.0 + back % 30).put("aerobicTrainingEffect", 3.1).put("anaerobicTrainingEffect", 0.3)
                    .put("trainingEffectLabel", if (back % 5 == 3) "TEMPO" else "AEROBIC_BASE").put("vO2MaxValue", 50.0 + (269 - back) / 135.0).put("calories", km * 68)
                    .put("hrTimeInZone_1", 200.0).put("hrTimeInZone_2", secs * 0.5).put("hrTimeInZone_3", secs * 0.3).put("hrTimeInZone_4", secs * 0.12).put("hrTimeInZone_5", 30.0)
                    .put("avgPower", 265.0 + back % 7).put("normPower", 272.0 + back % 7).put("avgGroundContactTime", 248.0).put("avgVerticalOscillation", 8.6).put("avgVerticalRatio", 8.1)
                    .put("activityTrainingLoad", 60.0 + km * 9).put("differenceBodyBattery", -(6 + km * 1.4)).put("steps", km * 1180)
                    .put("fastestSplit_1000", pace * 0.95).let { if (km >= 5) it.put("fastestSplit_5000", pace * 5 * 0.98) else it }
                workouts += JSONObject().put("id", "w$back").put("start", inst(start.plusMinutes(1)).toString()).put("end", inst(start.plusSeconds(secs.toLong())).toString())
                    .put("timezone_offset", offset(start)).put("sport_name", "running").put("score_state", "SCORED")
                    .put("score", JSONObject().put("strain", 11.0 + km * 0.35).put("average_heart_rate", 147).put("max_heart_rate", 170).put("kilojoule", km * 280))
                // The last runs have their detail, like a phone that has just started saving it.
                if (back < 30) details[id] = GarminDetail.pack(detail(km, pace))
            }
        }
        val notes = listOf<Triple<LocalDate?, String, String>>(Triple(null, "goal", "25 km a week. Build up for a half marathon in spring."),
            Triple(null, "about the person", "Knee hurts on long downhills"), Triple(null, "about the person", "Prefers running in the morning"))
        val whoop = WhoopData(sleeps, recs, cycles, workouts)
        val list = runs.reversed()
        return Triple(whoop, list, Raw(sleeps, recs, cycles, workouts, list, details, notes,
            whoopBody = listOf(JSONObject().put("date", today.minusDays(40).toString()).put("weight_kilogram", 72.4).put("height_meter", 1.80).put("max_heart_rate", 188),
                JSONObject().put("date", today.toString()).put("weight_kilogram", 71.6).put("height_meter", 1.80).put("max_heart_rate", 188)))).also { made = today to it }
    }

    /** Garmin's two answers for one run, in the shapes Garmin Connect uses: a lap per km and a sample every 5 seconds. */
    private fun detail(km: Double, pace: Double): JSONObject {
        val laps = JSONArray()
        val whole = km.toInt()
        for (i in 1..whole) {
            val p = pace + 8 * sin(i * 1.3) - i
            laps.put(JSONObject().put("distance", 1000.0).put("duration", p).put("movingDuration", p).put("averageHR", 138 + i * 2).put("maxHR", 146 + i * 2)
                .put("averageRunCadence", 85.0).put("elevationGain", 4.0 + i % 3 * 3).put("elevationLoss", 3.0 + i % 2 * 4))
        }
        val rest = km - whole
        if (rest > 0.05) laps.put(JSONObject().put("distance", rest * 1000).put("duration", rest * pace).put("movingDuration", rest * pace).put("averageHR", 152).put("maxHR", 160).put("averageRunCadence", 86.0))
        val keys = listOf("sumDuration", "sumDistance", "directHeartRate", "directSpeed", "directElevation", "directDoubleCadence")
        val desc = JSONArray(keys.mapIndexed { i, key -> JSONObject().put("metricsIndex", i).put("key", key) })
        val rows = JSONArray()
        val speed = 1000.0 / pace
        var t = 0
        while (t <= km * pace) {
            rows.put(JSONObject().put("metrics", JSONArray(listOf(t.toDouble(), t * speed, 132.0 + 22.0 * t / (km * pace) + 3 * sin(t / 90.0), speed + 0.15 * sin(t / 120.0), 110.0 + 12 * sin(t / 400.0), 170.0 + 2 * sin(t / 60.0)))))
            t += 5
        }
        return JSONObject().put("splits", JSONObject().put("lapDTOs", laps)).put("details", JSONObject().put("metricDescriptors", desc).put("activityDetailMetrics", rows))
    }

    /** The sample records as the data layer reads them. */
    fun raw(today: LocalDate): Raw = records(today).third

    /** The same sample records as Polso's days (for the widget, the goal and the plan). */
    fun days(today: LocalDate): List<Day> = records(today).let { (whoop, garmin, _) -> WhoopMerge.apply(GarminMerge.apply(emptyList(), garmin), whoop) }

    /** Puts a sample goal, profile, Claude setting, notes and chats in place, so every screen has something to show. */
    fun seed(c: Context, today: LocalDate) {
        if (Profiles.load(c).isEmpty) Profiles.save(c, Profile(null, YearMonth.of(1988, 5), 180))
        if (!ClaudeSettings.hasKey(c)) {
            ClaudeSettings.setKey(c, "sk-ant-demo-key-for-screenshots-only")
            ClaudeSettings.setLevel(c, Level.SUMMARIES)
        }
        // The agenda on, with a made-up calendar for every section, unless it was already set.
        if (!com.polso.ritmo.SettingsStore.load(c).enabled) com.polso.ritmo.SettingsStore.save(c, com.polso.ritmo.AgendaSource.demoPrefs(c))
        Facts.seed(c, listOf("Half marathon in spring, under 1:45", "Build up to 25 km a week", "Knee hurts on long downhills", "Sleeps worse after late dinners", "Prefers running in the morning", "Goes by feel more than by scores"))
        // Seeded once a day (and again when these samples change), so the notes always quote this week's sample runs.
        val prefs = c.getSharedPreferences("demo", Context.MODE_PRIVATE)
        val mark = "$today/5"
        if (prefs.getString("seeded", null) == mark) return
        prefs.edit { putString("seeded", mark) }
        // A few days of plan from the coach, from today on, so Schedule and the widget show the plan.
        val now = LocalDateTime.now()
        PlanStore.all(c).filter { it.source == PlanSource.COACH }.forEach { PlanStore.remove(c, it.id) }
        listOf(
            Triple(0L, "Easy run", 6.0) to "Chatty pace, flat route. Keep it relaxed.",
            Triple(1L, "Rest day", 0.0) to "A walk is fine.",
            Triple(2L, "Intervals · 6 × 800 m", 9.0) to "Warm up 2 km, 6 × 800 m at 4:35 /km with 2 min easy jog, cool down.",
            Triple(4L, "Long run", 14.0) to "Slow and steady. Flat if your knee complains.",
            Triple(6L, "Easy run", 7.0) to "Chatty pace.",
            // Behind: two the sample runs did (yesterday, 4 days ago) and one with no run that day (2 days ago).
            Triple(-1L, "Easy run", 7.0) to "Easy, chatty pace.",
            Triple(-2L, "Tempo run", 6.0) to "2 km easy, 3 km at 4:50 /km, 1 km easy.",
            Triple(-4L, "Long run", 10.0) to "Slow and steady.",
        ).forEach { (t, detail) ->
            val (plus, title, km) = t
            PlanStore.put(c, PlanItem(java.util.UUID.randomUUID().toString(), today.plusDays(plus), title, detail, km.takeIf { it > 0 }, PlanStore.kindOf(title, km),
                PlanSource.COACH, false, PlanStatus.PLANNED, null, "Planned with coach", now, now))
        }
        fun at(d: LocalDate, h: Int, m: Int) = LocalDateTime.of(d, java.time.LocalTime.of(h, m))
        val model = ClaudeSettings.model(c).title
        // The notes quote the sample data, so every screen tells the same story (Coach, Plan, the widget).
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
            listOf(Why("Sleep $sleepText ↓", null), Why("Breathing $breathText ↑", null), Why("${km(done)} of 25 km", null)),
            emptyMap(), at(today, 7, 40), model),
            listOf(ChatMsg(true, "I feel fine actually. Can I do the ${km(left)} km today?"),
                ChatMsg(false, "You can, and you'd likely finish it. But short nights and a higher breathing rate often show up as a heavy run and a slower week after. ${km(first)} today and ${km(second)} on Sunday gets you to 25 with less risk."),
                ChatMsg(true, "Is my pace improving?"),
                ChatMsg(false, "Yes. Your runs are about 30 seconds per km faster than nine months ago, at the same heart rate. Keep most runs easy and it will keep moving.", model = model,
                    looked = listOf("Your runs, month by month"), charts = listOf(paceChart(sample, today))),
                ChatMsg(true, "My left calf gets tight on hills lately."),
                ChatMsg(false, "Then keep the next runs flat and add a few calf raises after each one. If it still pulls in a week, have it looked at.", model = model,
                    suggest = "Left calf gets tight on hills")),
        ))
    }

    /** A chart like the ones the coach draws: the average pace of each month's runs. */
    private fun paceChart(sample: List<Day>, today: LocalDate): ChartData {
        val months = (8 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) }
        val pace = months.map { m -> sample.filter { YearMonth.from(it.date) == m }.flatMap { it.workouts }.mapNotNull { it.paceSec }.takeIf { it.isNotEmpty() }?.average() }
        return ChartData("Pace on your runs, by month", "line", months.map { it.toString() }, listOf(ChartSeries("Pace", "", "pace", pace)))
    }
}

/**
 * Stands in for Claude in demo mode. It asks for one lookup and two charts, like Claude would, then answers:
 * so a question typed in demo mode goes through the real path (the lookups run on the phone's database and the charts are drawn from it).
 */
object DemoLlm : Llm {
    override fun send(system: String, messages: List<Msg>, tools: List<ToolDef>): Reply {
        if (tools.isNotEmpty() && messages.lastOrNull()?.parts?.none { it is Part.ToolResult } != false) Demo.slowNet()
        if (tools.isEmpty()) return Reply(listOf(Part.Text("""{"title": "Keep it easy today", "short": "A bit tired, run easy", "today": "Run 5 km easy, slow enough to talk.",
            "week": "Your sleep has been short this week, so keep the long run for Sunday.", "state": "steady", "because": "short sleep", "why": [{"label": "Sleep ↓"}]}""")), "end_turn", null)
        val results = messages.lastOrNull()?.parts?.filterIsInstance<Part.ToolResult>().orEmpty()
        if (results.isEmpty()) return Reply(listOf(
            Part.ToolUse("demo_1", "query", JSONObject().put("why", "Your runs, month by month")
                .put("sql", "SELECT substr(date, 1, 7) AS month, count(*) AS runs, round(sum(distance_km), 1) AS km, CAST(avg(pace_sec_per_km) AS INTEGER) AS pace_sec_per_km FROM run GROUP BY 1 ORDER BY 1")),
            Part.ToolUse("demo_2", "chart", JSONObject().put("title", "Running distance, week by week").put("kind", "bars")
                .put("sql", "SELECT week_start, run_km FROM (SELECT week_start, run_km FROM week ORDER BY week_start DESC LIMIT 12) ORDER BY week_start")
                .put("x", "week_start").put("y", JSONArray().put(JSONObject().put("column", "run_km").put("label", "Distance").put("unit", "km")))),
            Part.ToolUse("demo_3", "chart", JSONObject().put("title", "Heart rate and pace along your last run").put("kind", "line")
                .put("sql", "SELECT round(t_sec / 60.0, 1) AS minute, hr_bpm, pace_sec_per_km FROM workout_sample WHERE workout_id = (SELECT max(workout_id) FROM workout_sample) ORDER BY t_sec")
                .put("x", "minute").put("y", JSONArray().put(JSONObject().put("column", "hr_bpm").put("label", "Heart rate").put("unit", "bpm"))
                    .put(JSONObject().put("column", "pace_sec_per_km").put("label", "Pace").put("unit", "")))),
        ), "tool_use", null)
        results.forEach { android.util.Log.i("PolsoDemo", (if (it.error) "LOOKUP FAILED: " else "lookup ok: ") + it.text.take(300).replace('\n', ' ')) }
        val failed = results.filter { it.error }
        val text = if (failed.isEmpty()) "This is a sample answer, written on the phone in demo mode. I looked at your runs month by month and drew two charts from the sample data: your weekly distance, and your heart rate and pace along the last run."
        else "Demo mode: ${failed.size} of ${results.size} lookups failed. ${failed.first().text.take(200)}"
        return Reply(listOf(Part.Text(text)), "end_turn", null)
    }
}
