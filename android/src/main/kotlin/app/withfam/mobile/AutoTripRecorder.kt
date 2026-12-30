package app.withfam.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * An automatically detected ride or drive recorded privately on this phone.
 * Never infers who is driving or safety from silence.
 */
data class AutoTrip(
    val id: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val startPlace: String? = null,
    val endPlace: String? = null,
    val startLat: Double,
    val startLon: Double,
    val endLat: Double,
    val endLon: Double,
    val distanceMeters: Double = 0.0,
    val peakSpeedKmh: Int = 0,
    val currentSpeedKmh: Int = 0,
    val mode: String = Travel.RIDE.badge,
    val points: List<Pair<Double, Double>> = emptyList(),
) {
    val isActive: Boolean get() = endedAt == null
    val durationMinutes: Int
        get() {
            val end = endedAt ?: System.currentTimeMillis()
            return (((end - startedAt).coerceAtLeast(0L)) / 60_000L).toInt().coerceAtLeast(1)
        }
    val avgSpeedKmh: Int
        get() {
            val end = endedAt ?: System.currentTimeMillis()
            val hours = ((end - startedAt).coerceAtLeast(1000L)) / 3_600_000.0
            if (distanceMeters < 50.0 || hours <= 0.0) return 0
            return (distanceMeters / 1000.0 / hours).roundToInt().coerceIn(0, peakSpeedKmh.coerceAtLeast(1))
        }
}

sealed interface AutoTripEvent {
    data class Started(val trip: AutoTrip) : AutoTripEvent
    data class Updated(val trip: AutoTrip) : AutoTripEvent
    data class Finished(val trip: AutoTrip) : AutoTripEvent
}

/**
 * Pure-Kotlin state machine that turns GPS fixes + [TripDetector] transitions
 * into live and completed [AutoTrip] records without any manual user input.
 */
class AutoTripTracker(
    private val detector: TripDetector = TripDetector(),
    private val maxPoints: Int = 60,
    private val minPointSpacingMeters: Double = 25.0,
    private val minCompletedDistanceMeters: Double = 150.0,
) {
    var activeTrip: AutoTrip? = null
        private set

    private var candidateStartTime: Long? = null
    private var candidateStartLat = 0.0
    private var candidateStartLon = 0.0
    private var candidateStartPlace: String? = null
    private var candidatePeak = 0
    private var lastLat = 0.0
    private var lastLon = 0.0
    private var hasLastPoint = false
    private var lastMovedElapsed = -1L

    fun observe(
        elapsedMillis: Long,
        wallTimeMillis: Long,
        lat: Double,
        lon: Double,
        speedMps: Double?,
        accuracyMeters: Float,
        travel: Travel?,
        placeLabel: String?,
    ): AutoTripEvent? {
        val currentBefore = activeTrip
        if (accuracyMeters !in 0.1f..40f) {
            // While indoors at a saved place or getting prolonged noisy/low-accuracy fixes,
            // don't record bad points — just end the trip once stationary long enough.
            if (currentBefore != null && lastMovedElapsed >= 0L) {
                val idleMs = elapsedMillis - lastMovedElapsed
                val atSavedPlace = placeLabel != null && idleMs >= 180_000L
                val prolongedNoisy = accuracyMeters in 0.1f..100f && idleMs >= 300_000L
                if (atSavedPlace || prolongedNoisy) {
                    return finishInternal(wallTimeMillis, placeLabel)
                }
            }
            return null
        }
        val validSpeed = speedMps?.takeIf { it in 0.0..75.0 }
        val speedKmh = cleanSpeedKmh(validSpeed, accuracyMeters)

        // Remember the start of a moving streak so the saved trip starts where they actually rolled off.
        if (activeTrip == null && validSpeed != null && validSpeed >= 2.5) {
            if (candidateStartTime == null) {
                candidateStartTime = wallTimeMillis
                candidateStartLat = lat
                candidateStartLon = lon
                candidateStartPlace = placeLabel
                candidatePeak = speedKmh
            } else {
                candidatePeak = max(candidatePeak, speedKmh)
            }
        } else if (activeTrip == null && (validSpeed == null || validSpeed < 1.2)) {
            candidateStartTime = null
            candidatePeak = 0
        }

        val wasTravelling = detector.travelling
        val hint = travel?.takeUnless { it == Travel.STILL }
        val nowTravelling = detector.observe(elapsedMillis, validSpeed, accuracyMeters, hint)

        if (!wasTravelling && nowTravelling) {
            val startLat = if (candidateStartTime != null) candidateStartLat else lat
            val startLon = if (candidateStartTime != null) candidateStartLon else lon
            val startTime = candidateStartTime ?: wallTimeMillis
            val startPlace = candidateStartPlace ?: placeLabel
            val initialPoints = mutableListOf(startLat to startLon)
            val initDist = ArrivalEngine.haversineMeters(startLat, startLon, lat, lon)
                .takeIf { it in 3.0..1500.0 } ?: 0.0
            if (initDist >= minPointSpacingMeters) {
                initialPoints.add(lat to lon)
            }
            val started = AutoTrip(
                id = UUID.randomUUID().toString(),
                startedAt = startTime,
                startPlace = startPlace,
                startLat = startLat,
                startLon = startLon,
                endLat = lat,
                endLon = lon,
                distanceMeters = initDist,
                peakSpeedKmh = max(candidatePeak, speedKmh),
                currentSpeedKmh = speedKmh,
                mode = pickMode(travel, null),
                points = initialPoints,
            )
            activeTrip = started
            candidateStartTime = null
            candidatePeak = 0
            lastLat = lat
            lastLon = lon
            hasLastPoint = true
            lastMovedElapsed = elapsedMillis
            return AutoTripEvent.Started(started)
        }

        val current = activeTrip
        if (current != null && nowTravelling) {
            val stepMeters = if (hasLastPoint) ArrivalEngine.haversineMeters(lastLat, lastLon, lat, lon) else 0.0
            // Ignore obvious GPS jumps > 1.5 km in a single update and tiny jitter < 3 m.
            val acceptedStep = if (stepMeters in 3.0..1500.0) stepMeters else 0.0
            if ((validSpeed != null && validSpeed >= 2.0) || acceptedStep >= minPointSpacingMeters) {
                lastMovedElapsed = elapsedMillis
            }
            val nextPoints = if (
                current.points.isEmpty() ||
                ArrivalEngine.haversineMeters(
                    current.points.last().first,
                    current.points.last().second,
                    lat,
                    lon,
                ) >= minPointSpacingMeters
            ) {
                downsample(current.points + (lat to lon), maxPoints)
            } else {
                current.points
            }
            val updated = current.copy(
                endLat = lat,
                endLon = lon,
                endPlace = placeLabel ?: current.endPlace,
                distanceMeters = current.distanceMeters + acceptedStep,
                peakSpeedKmh = max(current.peakSpeedKmh, speedKmh),
                currentSpeedKmh = speedKmh,
                mode = pickMode(travel, current.mode),
                points = nextPoints,
            )
            activeTrip = updated
            if (acceptedStep > 0.0) {
                lastLat = lat
                lastLon = lon
                hasLastPoint = true
            }
            // Auto-finish faster once stopped inside a saved place (e.g. College/Home/Office)
            // or after prolonged missing speed fixes so trips never get stuck open indoors.
            if (lastMovedElapsed >= 0L) {
                val idleMs = elapsedMillis - lastMovedElapsed
                val stoppedAtPlace = placeLabel != null && (validSpeed == null || validSpeed < 2.0) && idleMs >= 120_000L
                val missingSpeedIdle = validSpeed == null && idleMs >= 300_000L
                if (stoppedAtPlace || missingSpeedIdle) {
                    return finishInternal(wallTimeMillis, placeLabel)
                }
            }
            return AutoTripEvent.Updated(updated)
        }

        if (wasTravelling && !nowTravelling && current != null) {
            return finishInternal(wallTimeMillis, placeLabel)
        }

        return null
    }

    fun finishNow(wallTimeMillis: Long, placeLabel: String? = null): AutoTripEvent.Finished? {
        if (activeTrip == null) {
            detector.reset()
            lastMovedElapsed = -1L
            return null
        }
        return finishInternal(wallTimeMillis, placeLabel)
    }

    private fun finishInternal(wallTimeMillis: Long, placeLabel: String?): AutoTripEvent.Finished? {
        val current = activeTrip ?: return null
        activeTrip = null
        candidateStartTime = null
        candidatePeak = 0
        hasLastPoint = false
        lastMovedElapsed = -1L
        // Reset detector so leaving this place immediately starts a fresh trip
        // instead of staying stuck with detector.travelling == true.
        detector.reset()
        val finished = current.copy(
            endedAt = max(wallTimeMillis, current.startedAt + 1000L),
            endPlace = placeLabel ?: current.endPlace,
            currentSpeedKmh = 0,
        )
        // Skip tiny false positives that barely moved.
        return if (finished.distanceMeters >= minCompletedDistanceMeters) {
            AutoTripEvent.Finished(finished)
        } else {
            null
        }
    }

    private fun pickMode(travel: Travel?, previous: String?): String {
        val specific = setOf(
            Travel.CAR.badge, Travel.MOTO.badge, Travel.AUTO.badge,
            Travel.BUS.badge, Travel.RAIL.badge, Travel.CYCLE.badge,
        )
        val badge = travel?.takeUnless { it == Travel.STILL || it == Travel.WALK || it == Travel.RUN }?.badge
        return when {
            badge in specific -> badge!!
            previous in specific -> previous!!
            badge != null -> badge
            previous != null -> previous
            else -> Travel.RIDE.badge
        }
    }

    private fun downsample(list: List<Pair<Double, Double>>, cap: Int): List<Pair<Double, Double>> {
        if (list.size <= cap) return list
        val keep = ArrayList<Pair<Double, Double>>(cap)
        keep.add(list.first())
        val inner = cap - 2
        val step = (list.size - 2).toDouble() / inner
        for (i in 0 until inner) {
            val idx = (1 + (i * step).roundToInt()).coerceIn(1, list.size - 2)
            keep.add(list[idx])
        }
        keep.add(list.last())
        return keep
    }
}

/** Keep trips from the last 30 days only; older trips are pruned automatically. */
const val TRIP_RETENTION_DAYS: Long = 30L
const val TRIP_RETENTION_MILLIS: Long = TRIP_RETENTION_DAYS * 24L * 60L * 60L * 1000L

internal fun pruneTripsOlderThan30Days(
    trips: List<AutoTrip>,
    nowMillis: Long = System.currentTimeMillis(),
    maxTrips: Int = 120,
): List<AutoTrip> {
    val cutoff = nowMillis - TRIP_RETENTION_MILLIS
    return trips
        .filter { (it.endedAt ?: it.startedAt) >= cutoff }
        .sortedByDescending { it.startedAt }
        .take(maxTrips)
}

/** Encrypted on-device storage for automatically detected trips (last 30 days). */
object AutoTripStore {
    private const val PREF_KEY = "wf_auto_trips_json"
    private const val MAX_TRIPS = 120

    fun load(context: Context, nowMillis: Long = System.currentTimeMillis()): List<AutoTrip> {
        val raw = runCatching {
            EncryptedCheckInQueueStore(context).preferences.getString(PREF_KEY, null)
        }.getOrNull() ?: return emptyList()
        val decoded = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i -> decode(arr.getJSONObject(i)) }
        }.getOrDefault(emptyList())
        val pruned = pruneTripsOlderThan30Days(decoded, nowMillis, MAX_TRIPS)
        if (pruned.size != decoded.size) save(context, pruned, nowMillis)
        return pruned
    }

    fun save(context: Context, trips: List<AutoTrip>, nowMillis: Long = System.currentTimeMillis()) {
        val pruned = pruneTripsOlderThan30Days(trips, nowMillis, MAX_TRIPS)
        val arr = JSONArray()
        pruned.forEach { arr.put(encode(it)) }
        runCatching {
            EncryptedCheckInQueueStore(context).preferences
                .edit()
                .putString(PREF_KEY, arr.toString())
                .apply()
        }
    }

    fun prepend(context: Context, trip: AutoTrip, nowMillis: Long = System.currentTimeMillis()): List<AutoTrip> {
        val next = pruneTripsOlderThan30Days(
            listOf(trip) + load(context, nowMillis).filterNot { it.id == trip.id },
            nowMillis,
            MAX_TRIPS,
        )
        save(context, next, nowMillis)
        return next
    }

    fun clear(context: Context) {
        runCatching {
            EncryptedCheckInQueueStore(context).preferences.edit().remove(PREF_KEY).apply()
        }
    }

    private fun encode(t: AutoTrip): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("startedAt", t.startedAt)
        t.endedAt?.let { put("endedAt", it) }
        t.startPlace?.let { put("startPlace", it) }
        t.endPlace?.let { put("endPlace", it) }
        put("startLat", t.startLat)
        put("startLon", t.startLon)
        put("endLat", t.endLat)
        put("endLon", t.endLon)
        put("distanceMeters", t.distanceMeters)
        put("peakSpeedKmh", t.peakSpeedKmh)
        put("mode", t.mode)
        val pts = JSONArray()
        t.points.forEach { (lat, lon) ->
            pts.put(JSONArray().put(lat).put(lon))
        }
        put("points", pts)
    }

    private fun decode(o: JSONObject): AutoTrip {
        val ptsArr = o.optJSONArray("points")
        val pts = if (ptsArr != null) {
            (0 until ptsArr.length()).mapNotNull { i ->
                val p = ptsArr.optJSONArray(i) ?: return@mapNotNull null
                if (p.length() >= 2) p.optDouble(0) to p.optDouble(1) else null
            }
        } else emptyList()
        return AutoTrip(
            id = o.getString("id"),
            startedAt = o.getLong("startedAt"),
            endedAt = if (o.has("endedAt")) o.getLong("endedAt") else null,
            startPlace = o.optString("startPlace").takeIf { it.isNotBlank() },
            endPlace = o.optString("endPlace").takeIf { it.isNotBlank() },
            startLat = o.optDouble("startLat"),
            startLon = o.optDouble("startLon"),
            endLat = o.optDouble("endLat"),
            endLon = o.optDouble("endLon"),
            distanceMeters = o.optDouble("distanceMeters", 0.0),
            peakSpeedKmh = o.optInt("peakSpeedKmh", 0),
            currentSpeedKmh = 0,
            mode = o.optString("mode", Travel.RIDE.badge),
            points = pts,
        )
    }
}
