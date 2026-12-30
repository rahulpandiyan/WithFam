package app.withfam.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * Indian-English driving habit categories shown on the Driving tab and member screens.
 * Uses everyday, friendly wording instead of generic telematics labels.
 */
enum class DrivingHabit(
    val title: String,
    val shortCaption: String,
    val meaning: String,
    val safeTip: String,
    val localOnly: Boolean = false,
) {
    OVERSPEEDING(
        title = "Overspeeding",
        shortCaption = "Above 60 km/h",
        meaning = "Crossing 60 km/h for a few seconds during a ride. Quick overtakes usually don’t count — only steady high speed.",
        safeTip = "On busy city roads, staying closer to 40–50 km/h gives you far more time to react to autos, bikes, and crossings.",
    ),
    PHONE_ON_ROAD(
        title = "Phone use",
        shortCaption = "Screen on in motion",
        meaning = "Your phone screen stayed awake and active while moving faster than 15 km/h. This stays privately on your phone and is never broadcast to your circle.",
        safeTip = "Put navigation on before starting or pull over to the side if you need to check a message or answer a call.",
        localOnly = true,
    ),
    QUICK_PICKUP(
        title = "Quick pickup",
        shortCaption = "Sharp acceleration",
        meaning = "A sudden jump in speed in just a couple of seconds — like shooting off a green signal or accelerating hard between lanes.",
        safeTip = "Smooth starts save petrol, feel gentler for pillion riders, and reduce the chance of clipping traffic ahead.",
    ),
    SUDDEN_BRAKE(
        title = "Sudden brake",
        shortCaption = "Hard stopping",
        meaning = "Dropping speed sharply while riding or driving. It often happens when vehicles ahead stop unexpectedly or speed breakers appear late.",
        safeTip = "Keeping a two-second gap behind buses, autos, and cabs lets you slow down smoothly instead of jamming the brakes.",
    ),
}

data class HabitCounts(
    val overspeeding: Int = 0,
    val phoneOnRoad: Int = 0,
    val quickPickup: Int = 0,
    val suddenBrake: Int = 0,
) {
    fun get(habit: DrivingHabit): Int = when (habit) {
        DrivingHabit.OVERSPEEDING -> overspeeding
        DrivingHabit.PHONE_ON_ROAD -> phoneOnRoad
        DrivingHabit.QUICK_PICKUP -> quickPickup
        DrivingHabit.SUDDEN_BRAKE -> suddenBrake
    }

    operator fun plus(other: HabitCounts) = HabitCounts(
        overspeeding = overspeeding + other.overspeeding,
        phoneOnRoad = phoneOnRoad + other.phoneOnRoad,
        quickPickup = quickPickup + other.quickPickup,
        suddenBrake = suddenBrake + other.suddenBrake,
    )
}

data class HabitEvent(
    val habit: DrivingHabit,
    val atMillis: Long,
)

/**
 * Pure-Kotlin detector that inspects consecutive GPS fixes and flags real
 * overspeeding, quick pickup, sudden brake, and phone-on-road events with cooldowns
 * so one moment never double-counts.
 */
class DrivingHabitDetector(
    private val overspeedThresholdMps: Double = 16.67, // 60 km/h
    private val accelThresholdMps2: Double = 3.0,
    private val brakeThresholdMps2: Double = -3.5,
    private val phoneSpeedThresholdMps: Double = 4.17, // 15 km/h
    private val cooldownMillis: Long = 30_000L,
) {
    private var prevSpeedMps: Double? = null
    private var prevElapsedMs: Long = -1L
    private val lastFired = mutableMapOf<DrivingHabit, Long>()

    fun observe(
        elapsedMillis: Long,
        wallTimeMillis: Long,
        speedMps: Double?,
        accuracyMeters: Float,
        screenInteractive: Boolean,
    ): List<HabitEvent> {
        if (speedMps == null || !speedMps.isFinite() || speedMps !in 0.0..75.0 || accuracyMeters !in 0.1f..25f) {
            prevSpeedMps = null
            prevElapsedMs = -1L
            return emptyList()
        }
        val emitted = mutableListOf<HabitEvent>()

        fun emit(habit: DrivingHabit) {
            val prev = lastFired[habit]
            if (prev == null || elapsedMillis - prev >= cooldownMillis) {
                lastFired[habit] = elapsedMillis
                emitted.add(HabitEvent(habit, wallTimeMillis))
            }
        }

        if (speedMps >= overspeedThresholdMps) {
            emit(DrivingHabit.OVERSPEEDING)
        }
        if (screenInteractive && speedMps >= phoneSpeedThresholdMps) {
            emit(DrivingHabit.PHONE_ON_ROAD)
        }

        val beforeSpeed = prevSpeedMps
        val beforeTime = prevElapsedMs
        if (beforeSpeed != null && beforeTime > 0L) {
            val dtSec = (elapsedMillis - beforeTime) / 1000.0
            if (dtSec in 0.8..8.0) {
                val dv = speedMps - beforeSpeed
                val accel = dv / dtSec
                if (accel >= accelThresholdMps2 && dv >= 2.5) {
                    emit(DrivingHabit.QUICK_PICKUP)
                } else if (accel <= brakeThresholdMps2 && abs(dv) >= 2.5 && beforeSpeed >= 4.0) {
                    emit(DrivingHabit.SUDDEN_BRAKE)
                }
            }
        }

        prevSpeedMps = speedMps
        prevElapsedMs = elapsedMillis
        return emitted
    }

    fun reset() {
        prevSpeedMps = null
        prevElapsedMs = -1L
    }
}

/** Counts habits recorded within a given list of calendar days. */
internal fun aggregateHabitCounts(
    events: List<HabitEvent>,
    days: Set<LocalDate>,
    zone: ZoneId = ZoneId.systemDefault(),
): HabitCounts {
    var over = 0
    var phone = 0
    var accel = 0
    var brake = 0
    for (ev in events) {
        val date = Instant.ofEpochMilli(ev.atMillis).atZone(zone).toLocalDate()
        if (date !in days) continue
        when (ev.habit) {
            DrivingHabit.OVERSPEEDING -> over++
            DrivingHabit.PHONE_ON_ROAD -> phone++
            DrivingHabit.QUICK_PICKUP -> accel++
            DrivingHabit.SUDDEN_BRAKE -> brake++
        }
    }
    return HabitCounts(over, phone, accel, brake)
}

/** Encrypted on-device storage for driving habit events (last 30 days). */
object DrivingHabitStore {
    private const val PREF_KEY = "wf_driving_habits_json"
    private const val MAX_EVENTS = 400

    fun load(context: Context, nowMillis: Long = System.currentTimeMillis()): List<HabitEvent> {
        val raw = runCatching {
            EncryptedCheckInQueueStore(context).preferences.getString(PREF_KEY, null)
        }.getOrNull() ?: return emptyList()
        val cutoff = nowMillis - TRIP_RETENTION_MILLIS
        val parsed = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val habit = DrivingHabit.entries.firstOrNull { it.name == o.optString("h") } ?: return@mapNotNull null
                val t = o.optLong("t", 0L)
                if (t < cutoff) null else HabitEvent(habit, t)
            }
        }.getOrDefault(emptyList())
        return parsed.takeLast(MAX_EVENTS)
    }

    fun append(context: Context, newEvents: List<HabitEvent>, nowMillis: Long = System.currentTimeMillis()): List<HabitEvent> {
        if (newEvents.isEmpty()) return load(context, nowMillis)
        val merged = (load(context, nowMillis) + newEvents)
            .sortedByDescending { it.atMillis }
            .take(MAX_EVENTS)
        val arr = JSONArray()
        merged.forEach { ev ->
            arr.put(JSONObject().put("h", ev.habit.name).put("t", ev.atMillis))
        }
        runCatching {
            EncryptedCheckInQueueStore(context).preferences
                .edit()
                .putString(PREF_KEY, arr.toString())
                .apply()
        }
        return merged
    }

    fun clear(context: Context) {
        runCatching {
            EncryptedCheckInQueueStore(context).preferences.edit().remove(PREF_KEY).apply()
        }
    }
}
