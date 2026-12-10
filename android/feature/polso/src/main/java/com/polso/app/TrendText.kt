package com.polso.app

import android.content.Context
import com.polso.core.TrendCatalog
import com.polso.feature.polso.R

/**
 * Trend names, explanations and units in the phone's language. [TrendCatalog] itself stays in English: it is also what the
 * coach reads. A trend this list doesn't know (a new one) shows its English name.
 */
object TrendText {
    fun title(c: Context, d: TrendCatalog.Def): String = texts[d.id]?.let { c.getString(it.first) } ?: sports[d.id]?.let { c.getString(it.first) } ?: d.title
    fun long(c: Context, d: TrendCatalog.Def): String = texts[d.id]?.let { c.getString(it.second) } ?: sports[d.id]?.let { c.getString(it.second) } ?: d.long
    fun means(c: Context, d: TrendCatalog.Def): String = texts[d.id]?.let { c.getString(it.third) } ?: d.means
    fun unit(c: Context, d: TrendCatalog.Def): String = unitId(d.unit)?.let { c.getString(it) } ?: d.unit
    fun group(c: Context, g: TrendCatalog.Group): String = c.getString(groupId(g))
    /** "One night" / "Nights". */
    fun point(c: Context, k: TrendCatalog.Kind): String = c.getString(kindIds(k).first)
    fun points(c: Context, k: TrendCatalog.Kind): String = c.getString(kindIds(k).second)

    private fun unitId(u: String): Int? = when (u) {
        "min/wk" -> R.string.trend_unit_min_wk
        "km/wk" -> R.string.trend_unit_km_wk
        "/wk" -> R.string.trend_unit_wk
        "m/wk" -> R.string.trend_unit_m_wk
        "m/beat" -> R.string.trend_unit_m_beat
        "spm" -> R.string.trend_unit_spm
        else -> null
    }

    private fun groupId(g: TrendCatalog.Group): Int = when (g) {
        TrendCatalog.Group.SLEEP -> R.string.trend_group_sleep
        TrendCatalog.Group.BODY -> R.string.trend_group_body
        TrendCatalog.Group.DAY -> R.string.trend_group_day
        TrendCatalog.Group.RUN -> R.string.trend_group_run
        TrendCatalog.Group.RUN_FORM -> R.string.trend_group_run_form
        TrendCatalog.Group.TRAINING -> R.string.trend_group_training
        TrendCatalog.Group.BOTH -> R.string.trend_group_both
    }

    private fun kindIds(k: TrendCatalog.Kind): Pair<Int, Int> = when (k) {
        TrendCatalog.Kind.NIGHT -> R.string.trend_kind_night to R.string.trend_kind_night_n
        TrendCatalog.Kind.DAY -> R.string.trend_kind_day to R.string.trend_kind_day_n
        TrendCatalog.Kind.RUN -> R.string.trend_kind_run to R.string.trend_kind_run_n
        TrendCatalog.Kind.WORKOUT -> R.string.trend_kind_workout to R.string.trend_kind_workout_n
        TrendCatalog.Kind.WEEK -> R.string.trend_kind_week to R.string.trend_kind_week_n
        TrendCatalog.Kind.MEASURE -> R.string.trend_kind_measure to R.string.trend_kind_measure_n
        TrendCatalog.Kind.STAGES -> R.string.trend_kind_night to R.string.trend_kind_night_n
    }

    private val sports: Map<String, Pair<Int, Int>> = mapOf(
        "SPORT_STRENGTH" to Pair(R.string.trend_sport_strength, R.string.trend_sport_strength_l),
        "SPORT_RIDE" to Pair(R.string.trend_sport_ride, R.string.trend_sport_ride_l),
        "SPORT_WALK" to Pair(R.string.trend_sport_walk, R.string.trend_sport_walk_l),
        "SPORT_HIKE" to Pair(R.string.trend_sport_hike, R.string.trend_sport_hike_l),
        "SPORT_SWIM" to Pair(R.string.trend_sport_swim, R.string.trend_sport_swim_l),
        "SPORT_YOGA" to Pair(R.string.trend_sport_yoga, R.string.trend_sport_yoga_l),
        "SPORT_OTHER" to Pair(R.string.trend_sport_other, R.string.trend_sport_other_l),
    )

    private val texts: Map<String, Triple<Int, Int, Int>> = mapOf(
        "SLEEP_STAGES" to Triple(R.string.trend_sleep_stages_t, R.string.trend_sleep_stages_l, R.string.trend_sleep_stages_m),
        "SLEEP" to Triple(R.string.trend_sleep_t, R.string.trend_sleep_l, R.string.trend_sleep_m),
        "DEEP" to Triple(R.string.trend_deep_t, R.string.trend_deep_l, R.string.trend_deep_m),
        "REM" to Triple(R.string.trend_rem_t, R.string.trend_rem_l, R.string.trend_rem_m),
        "LIGHT" to Triple(R.string.trend_light_t, R.string.trend_light_l, R.string.trend_light_m),
        "AWAKE" to Triple(R.string.trend_awake_t, R.string.trend_awake_l, R.string.trend_awake_m),
        "IN_BED" to Triple(R.string.trend_in_bed_t, R.string.trend_in_bed_l, R.string.trend_in_bed_m),
        "SLEEP_PERFORMANCE" to Triple(R.string.trend_sleep_performance_t, R.string.trend_sleep_performance_l, R.string.trend_sleep_performance_m),
        "SLEEP_EFFICIENCY" to Triple(R.string.trend_sleep_efficiency_t, R.string.trend_sleep_efficiency_l, R.string.trend_sleep_efficiency_m),
        "SLEEP_CONSISTENCY" to Triple(R.string.trend_sleep_consistency_t, R.string.trend_sleep_consistency_l, R.string.trend_sleep_consistency_m),
        "SLEEP_NEED" to Triple(R.string.trend_sleep_need_t, R.string.trend_sleep_need_l, R.string.trend_sleep_need_m),
        "SLEEP_DEBT" to Triple(R.string.trend_sleep_debt_t, R.string.trend_sleep_debt_l, R.string.trend_sleep_debt_m),
        "SLEEP_CYCLES" to Triple(R.string.trend_sleep_cycles_t, R.string.trend_sleep_cycles_l, R.string.trend_sleep_cycles_m),
        "DISTURBANCES" to Triple(R.string.trend_disturbances_t, R.string.trend_disturbances_l, R.string.trend_disturbances_m),
        "NAPS" to Triple(R.string.trend_naps_t, R.string.trend_naps_l, R.string.trend_naps_m),
        "BEDTIME" to Triple(R.string.trend_bedtime_t, R.string.trend_bedtime_l, R.string.trend_bedtime_m),
        "WAKE" to Triple(R.string.trend_wake_t, R.string.trend_wake_l, R.string.trend_wake_m),
        "RECOVERY" to Triple(R.string.trend_recovery_t, R.string.trend_recovery_l, R.string.trend_recovery_m),
        "HRV" to Triple(R.string.trend_hrv_t, R.string.trend_hrv_l, R.string.trend_hrv_m),
        "RESTING_HR" to Triple(R.string.trend_resting_hr_t, R.string.trend_resting_hr_l, R.string.trend_resting_hr_m),
        "BREATHING" to Triple(R.string.trend_breathing_t, R.string.trend_breathing_l, R.string.trend_breathing_m),
        "SPO2" to Triple(R.string.trend_spo2_t, R.string.trend_spo2_l, R.string.trend_spo2_m),
        "SKIN_TEMP" to Triple(R.string.trend_skin_temp_t, R.string.trend_skin_temp_l, R.string.trend_skin_temp_m),
        "WEIGHT" to Triple(R.string.trend_weight_t, R.string.trend_weight_l, R.string.trend_weight_m),
        "STRAIN" to Triple(R.string.trend_strain_t, R.string.trend_strain_l, R.string.trend_strain_m),
        "DAY_KCAL" to Triple(R.string.trend_day_kcal_t, R.string.trend_day_kcal_l, R.string.trend_day_kcal_m),
        "DAY_HR" to Triple(R.string.trend_day_hr_t, R.string.trend_day_hr_l, R.string.trend_day_hr_m),
        "DAY_HR_MAX" to Triple(R.string.trend_day_hr_max_t, R.string.trend_day_hr_max_l, R.string.trend_day_hr_max_m),
        "DISTANCE" to Triple(R.string.trend_distance_t, R.string.trend_distance_l, R.string.trend_distance_m),
        "RUNS" to Triple(R.string.trend_runs_t, R.string.trend_runs_l, R.string.trend_runs_m),
        "LONGEST" to Triple(R.string.trend_longest_t, R.string.trend_longest_l, R.string.trend_longest_m),
        "EASY_PACE" to Triple(R.string.trend_easy_pace_t, R.string.trend_easy_pace_l, R.string.trend_easy_pace_m),
        "PACE" to Triple(R.string.trend_pace_t, R.string.trend_pace_l, R.string.trend_pace_m),
        "GAP" to Triple(R.string.trend_gap_t, R.string.trend_gap_l, R.string.trend_gap_m),
        "RUN_HR" to Triple(R.string.trend_run_hr_t, R.string.trend_run_hr_l, R.string.trend_run_hr_m),
        "RUN_HR_MAX" to Triple(R.string.trend_run_hr_max_t, R.string.trend_run_hr_max_l, R.string.trend_run_hr_max_m),
        "EFFICIENCY" to Triple(R.string.trend_efficiency_t, R.string.trend_efficiency_l, R.string.trend_efficiency_m),
        "DRIFT" to Triple(R.string.trend_drift_t, R.string.trend_drift_l, R.string.trend_drift_m),
        "VO2MAX" to Triple(R.string.trend_vo2max_t, R.string.trend_vo2max_l, R.string.trend_vo2max_m),
        "BEST_1K" to Triple(R.string.trend_best_1k_t, R.string.trend_best_1k_l, R.string.trend_best_1k_m),
        "BEST_MILE" to Triple(R.string.trend_best_mile_t, R.string.trend_best_mile_l, R.string.trend_best_mile_m),
        "BEST_5K" to Triple(R.string.trend_best_5k_t, R.string.trend_best_5k_l, R.string.trend_best_5k_m),
        "AEROBIC_EFFECT" to Triple(R.string.trend_aerobic_effect_t, R.string.trend_aerobic_effect_l, R.string.trend_aerobic_effect_m),
        "ANAEROBIC_EFFECT" to Triple(R.string.trend_anaerobic_effect_t, R.string.trend_anaerobic_effect_l, R.string.trend_anaerobic_effect_m),
        "TRAINING_LOAD" to Triple(R.string.trend_training_load_t, R.string.trend_training_load_l, R.string.trend_training_load_m),
        "BODY_BATTERY" to Triple(R.string.trend_body_battery_t, R.string.trend_body_battery_l, R.string.trend_body_battery_m),
        "CLIMB" to Triple(R.string.trend_climb_t, R.string.trend_climb_l, R.string.trend_climb_m),
        "RUN_KCAL" to Triple(R.string.trend_run_kcal_t, R.string.trend_run_kcal_l, R.string.trend_run_kcal_m),
        "CADENCE" to Triple(R.string.trend_cadence_t, R.string.trend_cadence_l, R.string.trend_cadence_m),
        "STRIDE" to Triple(R.string.trend_stride_t, R.string.trend_stride_l, R.string.trend_stride_m),
        "POWER" to Triple(R.string.trend_power_t, R.string.trend_power_l, R.string.trend_power_m),
        "POWER_NORM" to Triple(R.string.trend_power_norm_t, R.string.trend_power_norm_l, R.string.trend_power_norm_m),
        "GROUND_CONTACT" to Triple(R.string.trend_ground_contact_t, R.string.trend_ground_contact_l, R.string.trend_ground_contact_m),
        "VERTICAL_OSC" to Triple(R.string.trend_vertical_osc_t, R.string.trend_vertical_osc_l, R.string.trend_vertical_osc_m),
        "VERTICAL_RATIO" to Triple(R.string.trend_vertical_ratio_t, R.string.trend_vertical_ratio_l, R.string.trend_vertical_ratio_m),
        "RUN_STEPS" to Triple(R.string.trend_run_steps_t, R.string.trend_run_steps_l, R.string.trend_run_steps_m),
        "TRAINING_MIN" to Triple(R.string.trend_training_min_t, R.string.trend_training_min_l, R.string.trend_training_min_m),
        "HARD_MIN" to Triple(R.string.trend_hard_min_t, R.string.trend_hard_min_l, R.string.trend_hard_min_m),
        "EASY_SHARE" to Triple(R.string.trend_easy_share_t, R.string.trend_easy_share_l, R.string.trend_easy_share_m),
        "LOAD" to Triple(R.string.trend_load_t, R.string.trend_load_l, R.string.trend_load_m),
        "LOAD_RATIO" to Triple(R.string.trend_load_ratio_t, R.string.trend_load_ratio_l, R.string.trend_load_ratio_m),
        "WORKOUT_STRAIN" to Triple(R.string.trend_workout_strain_t, R.string.trend_workout_strain_l, R.string.trend_workout_strain_m),
        "RECOVERY_RUN_DAYS" to Triple(R.string.trend_recovery_run_days_t, R.string.trend_recovery_run_days_l, R.string.trend_recovery_run_days_m),
        "SLEEP_AFTER_HARD" to Triple(R.string.trend_sleep_after_hard_t, R.string.trend_sleep_after_hard_l, R.string.trend_sleep_after_hard_m),
        "HRV_AFTER_HARD" to Triple(R.string.trend_hrv_after_hard_t, R.string.trend_hrv_after_hard_l, R.string.trend_hrv_after_hard_m),
    )
}
