@file:OptIn(androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi::class)

package com.polso.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.reflect.KClass

/** One kind of Health Connect data that Polso can read. */
data class Kind(val type: KClass<out Record>, val name: String, val days: Long, val feature: Int? = null)

/** What the export found for one kind of data. */
data class KindResult(val name: String, val count: Int, val apps: Map<String, Int>, val error: String?)

object HealthExport {
    // Dense types (many samples a day) are kept to 14 days so the file stays small enough to upload.
    val KINDS = listOf(
        Kind(SleepSessionRecord::class, "Sleep", 90),
        Kind(ExerciseSessionRecord::class, "Workouts", 90),
        Kind(RestingHeartRateRecord::class, "Resting heart rate", 90),
        Kind(HeartRateVariabilityRmssdRecord::class, "HRV", 90),
        Kind(RespiratoryRateRecord::class, "Breathing rate", 90),
        Kind(OxygenSaturationRecord::class, "Blood oxygen", 90),
        Kind(SkinTemperatureRecord::class, "Skin temperature", 90, HealthConnectFeatures.FEATURE_SKIN_TEMPERATURE),
        Kind(BodyTemperatureRecord::class, "Body temperature", 90),
        Kind(Vo2MaxRecord::class, "VO2 max", 90),
        Kind(WeightRecord::class, "Weight", 90),
        Kind(BodyFatRecord::class, "Body fat", 90),
        Kind(LeanBodyMassRecord::class, "Lean body mass", 90),
        Kind(BoneMassRecord::class, "Bone mass", 90),
        Kind(BodyWaterMassRecord::class, "Body water", 90),
        Kind(BasalMetabolicRateRecord::class, "Basal metabolic rate", 90),
        Kind(HeightRecord::class, "Height", 365),
        Kind(MindfulnessSessionRecord::class, "Mindfulness", 90, HealthConnectFeatures.FEATURE_MINDFULNESS_SESSION),
        Kind(StepsRecord::class, "Steps", 30),
        Kind(DistanceRecord::class, "Distance", 30),
        Kind(ActiveCaloriesBurnedRecord::class, "Active calories", 30),
        Kind(TotalCaloriesBurnedRecord::class, "Total calories", 30),
        Kind(FloorsClimbedRecord::class, "Floors", 30),
        Kind(ElevationGainedRecord::class, "Elevation", 30),
        Kind(HydrationRecord::class, "Water", 90),
        Kind(NutritionRecord::class, "Nutrition", 30),
        Kind(BloodPressureRecord::class, "Blood pressure", 90),
        Kind(BloodGlucoseRecord::class, "Blood glucose", 90),
        Kind(PlannedExerciseSessionRecord::class, "Planned workouts", 90, HealthConnectFeatures.FEATURE_PLANNED_EXERCISE),
        Kind(HeartRateRecord::class, "Heart rate", 14),
        Kind(SpeedRecord::class, "Speed", 14),
        Kind(PowerRecord::class, "Power", 14),
        Kind(StepsCadenceRecord::class, "Step cadence", 14),
        Kind(CyclingPedalingCadenceRecord::class, "Cycling cadence", 14),
        Kind(WheelchairPushesRecord::class, "Wheelchair pushes", 14),
    )

    private fun featureOn(client: HealthConnectClient, feature: Int?): Boolean =
        feature == null || client.features.getFeatureStatus(feature) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    /** The permissions to ask for: every kind this phone supports, plus reading older history. */
    fun permissions(client: HealthConnectClient): Set<String> {
        val set = KINDS.filter { featureOn(client, it.feature) }
            .map { HealthPermission.getReadPermission(it.type) }.toMutableSet()
        if (featureOn(client, HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)) {
            set += HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
        }
        return set
    }

    /** Reads everything allowed, writes the JSON file to Downloads, and returns its location and a summary. */
    suspend fun run(context: Context, client: HealthConnectClient, progress: (String) -> Unit): Pair<Uri, List<KindResult>> {
        val granted = client.permissionController.getGrantedPermissions()
        val now = Instant.now()
        val data = JSONObject()
        val summary = JSONArray()
        val results = mutableListOf<KindResult>()

        for (kind in KINDS) {
            if (!featureOn(client, kind.feature)) continue
            if (HealthPermission.getReadPermission(kind.type) !in granted) {
                results += KindResult(kind.name, 0, emptyMap(), "not allowed")
                continue
            }
            progress("Reading ${kind.name}…")
            val records = mutableListOf<Record>()
            var error: String? = null
            try {
                var token: String? = null
                do {
                    val response = client.readRecords(
                        ReadRecordsRequest(
                            recordType = kind.type,
                            timeRangeFilter = TimeRangeFilter.between(now.minus(Duration.ofDays(kind.days)), now),
                            pageToken = token,
                        )
                    )
                    records += response.records
                    token = response.pageToken
                } while (token != null && records.size < 50_000)
            } catch (e: Exception) {
                error = e.javaClass.simpleName + ": " + (e.message ?: "")
            }
            val apps = records.groupingBy { it.metadata.dataOrigin.packageName }.eachCount()
            results += KindResult(kind.name, records.size, apps, error)
            data.put(kind.type.simpleName ?: kind.name, JSONArray().apply { records.forEach { put(Json.of(it)) } })
            summary.put(JSONObject().apply {
                put("kind", kind.name); put("recordType", kind.type.simpleName); put("days", kind.days)
                put("count", records.size); put("apps", JSONObject(apps as Map<*, *>))
                if (error != null) put("error", error)
            })
        }

        progress("Saving the file…")
        val root = JSONObject().apply {
            put("exportedAt", now.toString())
            put("timeZone", ZoneId.systemDefault().id)
            put("app", "Polso Health Connect export ${BuildConfigInfo.version(context)}")
            put("note", "Read-only export of this phone's Health Connect data. Nothing was sent anywhere.")
            put("summary", summary)
            put("records", data)
        }
        val uri = save(context, root.toString(1))
        return uri to results
    }

    private fun save(context: Context, text: String): Uri {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm"))
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "polso-health-export-$stamp.json")
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create the file in Downloads")
        resolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
        return uri
    }
}

object BuildConfigInfo {
    fun version(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
}

/** Turns any Health Connect record into JSON by reading its public getters, so every field is kept. */
object Json {
    fun of(value: Any?, depth: Int = 0): Any = when (value) {
        null -> JSONObject.NULL
        is String, is Boolean, is Int, is Long, is Double -> value
        is Float -> value.toDouble()
        is Number -> value.toDouble()
        is Enum<*> -> value.name
        is Instant, is ZoneOffset, is LocalDate, is LocalDateTime, is Duration -> value.toString()
        is Collection<*> -> JSONArray().apply { value.forEach { put(of(it, depth + 1)) } }
        is Map<*, *> -> JSONObject().apply { value.forEach { (k, v) -> put(k.toString(), of(v, depth + 1)) } }
        else -> bean(value, depth)
    }

    private fun bean(value: Any, depth: Int): Any {
        val cls = value.javaClass
        // Units (Length, Mass, Energy...) print nicely, e.g. "5.2 km".
        if (cls.name.startsWith("androidx.health.connect.client.units.") || depth > 6) return value.toString()
        val obj = JSONObject()
        for (m in cls.methods) {
            if (m.parameterCount != 0 || java.lang.reflect.Modifier.isStatic(m.modifiers)) continue
            if (m.declaringClass == Any::class.java) continue
            val raw = m.name.substringBefore('-')
            val key = when {
                raw.startsWith("get") && raw.length > 3 -> raw.substring(3).replaceFirstChar { it.lowercase() }
                raw.startsWith("is") && raw.length > 2 &&
                    (m.returnType == Boolean::class.javaPrimitiveType) -> raw.substring(2).replaceFirstChar { it.lowercase() }
                else -> continue
            }
            if (key == "class" || obj.has(key)) continue
            try { obj.put(key, of(m.invoke(value), depth + 1)) } catch (_: Exception) { }
        }
        return obj
    }
}
