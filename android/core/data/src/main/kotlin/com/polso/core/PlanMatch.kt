package com.polso.core

/**
 * Which planned sessions were done: each planned training on a day is paired with one workout of that day, one to one,
 * in time order. A plan and a workout pair when they are the same sport, or when either sport is unknown
 * ("Group session", a workout with no name). A run is never paired with a ride.
 */
object PlanMatch {
    /** The sport a title or workout name speaks of, or null when it doesn't say. */
    fun sportOf(text: String): String? {
        val t = text.lowercase()
        return when {
            listOf("run", "jog", "corsa", "tempo", "interval", "fartlek", "strides").any { it in t } -> "run"
            listOf("ride", "cycl", "bike", "bici", "spin").any { it in t } -> "ride"
            listOf("swim", "nuoto").any { it in t } -> "swim"
            listOf("walk", "hike", "cammin").any { it in t } -> "walk"
            listOf("strength", "gym", "weight", "pesi", "functional").any { it in t } -> "strength"
            listOf("yoga", "pilates", "mobility", "stretch").any { it in t } -> "yoga"
            else -> null
        }
    }

    /**
     * Pairs [plans] with [workouts] of the same day, both already in time order, given each one's sport (null = unknown).
     * Returns plan index → workout index. Same-sport pairs are made first, so a known run takes the run and leaves the
     * unnamed workout for a plan that doesn't say its sport.
     */
    fun pair(planSports: List<String?>, workoutSports: List<String?>): Map<Int, Int> {
        val out = LinkedHashMap<Int, Int>()
        val used = BooleanArray(workoutSports.size)
        fun take(p: Int, ok: (String?) -> Boolean) {
            if (p in out) return
            val w = workoutSports.indices.firstOrNull { !used[it] && ok(workoutSports[it]) } ?: return
            used[w] = true; out[p] = w
        }
        // Both known and equal.
        planSports.forEachIndexed { p, s -> if (s != null) take(p) { it == s } }
        // Either unknown.
        planSports.forEachIndexed { p, s -> take(p) { s == null || it == null } }
        return out.toSortedMap()
    }
}
