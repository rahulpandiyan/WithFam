package app.withfam.mobile

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.*

/**
 * FR-07: Status-only ("Places only") mode.
 * When enabled, WithFam evaluates saved places locally for arrival/departure alerts
 * but skips uploading live GPS coordinates to Firestore.
 */
object StatusOnlyStore {
    private const val KEY = "status_only_mode"

    fun isEnabled(context: Context): Boolean =
        EncryptedCheckInQueueStore(context.applicationContext).preferences.getBoolean(KEY, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .putBoolean(KEY, enabled)
            .apply()
    }
}

/**
 * FR-51: Daily Parent Check-In ("Good morning · I'm OK") local state.
 * Stores today's date (yyyy-MM-dd) and whether the user prefers the large senior-friendly card.
 */
data class DailyCheckInState(
    val seniorMode: Boolean = false,
    val lastDateIso: String? = null,
    val lastAtMs: Long = 0L,
) {
    fun isCheckedInToday(nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()
        return lastDateIso == today && lastAtMs > 0L
    }

    fun formattedTime(zone: ZoneId = ZoneId.systemDefault()): String? =
        if (lastAtMs <= 0L) null
        else DateTimeFormatter.ofPattern("h:mm a").withZone(zone).format(Instant.ofEpochMilli(lastAtMs))
}

internal fun isSameLocalDay(firstMs: Long, secondMs: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
    if (firstMs <= 0L || secondMs <= 0L) return false
    val d1: LocalDate = Instant.ofEpochMilli(firstMs).atZone(zone).toLocalDate()
    val d2: LocalDate = Instant.ofEpochMilli(secondMs).atZone(zone).toLocalDate()
    return d1 == d2
}

object DailyCheckInStore {
    private const val KEY_SENIOR = "daily_checkin_senior"
    private const val KEY_DATE = "daily_checkin_date"
    private const val KEY_AT = "daily_checkin_at_ms"

    fun load(context: Context): DailyCheckInState {
        val prefs = EncryptedCheckInQueueStore(context.applicationContext).preferences
        return DailyCheckInState(
            seniorMode = prefs.getBoolean(KEY_SENIOR, false),
            lastDateIso = prefs.getString(KEY_DATE, null),
            lastAtMs = prefs.getLong(KEY_AT, 0L),
        )
    }

    fun setSeniorMode(context: Context, enabled: Boolean): DailyCheckInState {
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .putBoolean(KEY_SENIOR, enabled)
            .apply()
        return load(context)
    }

    fun markCheckedIn(context: Context, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): DailyCheckInState {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .putString(KEY_DATE, today)
            .putLong(KEY_AT, nowMs)
            .apply()
        return load(context)
    }
}

/**
 * FR-55: Preview returned before joining a circle with an invite code.
 */
data class InvitePreview(
    val code: String,
    val circleName: String,
    val createdByName: String?,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val paused: Boolean = false,
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs in 1..nowMs
}

/**
 * FR-48: Quiet route deviation detector for active planned trips with a destination.
 * Uses local cross-track distance from the great-circle segment between start and destination.
 * Never triggers on poor GPS accuracy or a single noisy fix (requires >= 2 consecutive off-route fixes).
 */
data class DeviationCheckResult(
    val offRoute: Boolean,
    val distanceMeters: Double,
    val nextConsecutiveCount: Int,
)

object RouteDeviationDetector {
    const val DEFAULT_THRESHOLD_METERS = 1200.0
    const val MAX_ACCURACY_METERS = 50.0
    const val REQUIRED_CONSECUTIVE_FIXES = 2
    private const val EARTH_RADIUS_M = 6_371_000.0

    /**
     * Shortest distance (meters) from point P to great-circle segment A -> B.
     * Falls back to endpoint distance when P projects outside the segment.
     */
    fun segmentDistanceMeters(
        aLat: Double, aLon: Double,
        bLat: Double, bLon: Double,
        pLat: Double, pLon: Double,
    ): Double {
        val ab = ArrivalEngine.haversineMeters(aLat, aLon, bLat, bLon)
        if (ab < 20.0) return ArrivalEngine.haversineMeters(aLat, aLon, pLat, pLon)
        val ap = ArrivalEngine.haversineMeters(aLat, aLon, pLat, pLon)
        val bp = ArrivalEngine.haversineMeters(bLat, bLon, pLat, pLon)

        // Law of cosines check for obtuse angles at A or B (clamped to segment endpoints).
        val cosA = ((ab * ab) + (ap * ap) - (bp * bp)) / (2.0 * ab * ap).coerceAtLeast(1e-6)
        if (ap < 1.0 || cosA <= 0.0) return ap
        val cosB = ((ab * ab) + (bp * bp) - (ap * ap)) / (2.0 * ab * bp).coerceAtLeast(1e-6)
        if (bp < 1.0 || cosB <= 0.0) return bp

        val sinCross = sqrt((1.0 - (cosA * cosA).coerceIn(-1.0, 1.0)).coerceAtLeast(0.0))
        return (ap * sinCross).coerceAtMost(EARTH_RADIUS_M)
    }

    fun evaluate(
        startLat: Double, startLon: Double,
        destLat: Double, destLon: Double,
        curLat: Double, curLon: Double,
        accuracyMeters: Double,
        previousConsecutiveOffRoute: Int,
        thresholdMeters: Double = DEFAULT_THRESHOLD_METERS,
    ): DeviationCheckResult {
        if (accuracyMeters <= 0.0 || accuracyMeters > MAX_ACCURACY_METERS) {
            return DeviationCheckResult(offRoute = false, distanceMeters = 0.0, nextConsecutiveCount = previousConsecutiveOffRoute)
        }
        val dist = segmentDistanceMeters(startLat, startLon, destLat, destLon, curLat, curLon)
        val isFar = dist > thresholdMeters
        val nextCount = if (isFar) previousConsecutiveOffRoute + 1 else 0
        return DeviationCheckResult(
            offRoute = nextCount >= REQUIRED_CONSECUTIVE_FIXES,
            distanceMeters = dist,
            nextConsecutiveCount = nextCount,
        )
    }
}
