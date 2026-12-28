package app.withfam.mobile

import kotlin.math.*

/**
 * Pure-Kotlin uncertainty-aware arrival/departure engine (PRD FR-16, Section 10.3).
 *
 * Rules:
 * - Inside candidate when:  d + a <= entryRadiusMeters (default 100 m)
 * - Outside candidate when: d - a >= exitRadiusMeters  (default 130 m)
 * - Otherwise:              UNCERTAIN (resets pending dwell candidate)
 * - Requires >= minEligibleFixes fresh fixes spanning >= dwellMillis (or the opted-in stable stop window), with no gap > maxGapMillis.
 * - Deduplicates transitions by cycle index so repeated samples never fire duplicate events.
 * - Zero raw coordinates leave this module; emits semantic place events only (PRD FR-07).
 */
data class SavedPlace(
    val id: String,
    val label: String,
    val lat: Double,
    val lon: Double,
    val entryRadiusMeters: Double = 100.0,
    val exitRadiusMeters: Double = 130.0,
    val dwellMillis: Long = 90_000L,
    val maxGapMillis: Long = 120_000L,
    val minEligibleFixes: Int = 2,
    val version: Int = 1,
    val fastArrival: Boolean = false,
) {
    init {
        require(entryRadiusMeters > 0) { "entryRadiusMeters must be positive" }
        require(exitRadiusMeters > entryRadiusMeters) { "exitRadiusMeters must exceed entryRadiusMeters" }
        require(dwellMillis >= 0) { "dwellMillis must be non-negative" }
        require(minEligibleFixes >= 2) { "minEligibleFixes must be at least 2" }
    }
}

enum class PlacePresence { UNKNOWN, OUTSIDE, INSIDE }
enum class PlaceTransitionType { ARRIVED, DEPARTED }

data class GeoFix(
    val lat: Double,
    val lon: Double,
    val accuracyMeters: Float,
    val elapsedMillis: Long,
    val observedEpochMillis: Long,
    val speedMps: Double? = null,
    val ageMillis: Long = 0L,
)

data class PlaceEvent(
    val eventId: String,
    val placeId: String,
    val placeLabel: String,
    val placeVersion: Int,
    val type: PlaceTransitionType,
    val observedEpochMillis: Long,
    val cycle: Int,
)

class ArrivalEngine(val place: SavedPlace, recentlyInside: Boolean=false) {
    var presence: PlacePresence = if (recentlyInside) PlacePresence.INSIDE else PlacePresence.UNKNOWN
        private set
    val hasPendingTransition: Boolean
        get() = candidate != null
    private var candidate: PlacePresence? = null
    private var candidateStartElapsed: Long? = null
    private var candidateLastElapsed: Long? = null
    private var candidateCount: Int = 0
    private var cycle: Int = 0
    private var anchor: GeoFix? = null
    private var stableCount = 0
    private var exitStart: GeoFix?=null
    val confirmingExit get() = exitStart!=null
    private fun movingExit(fix: GeoFix, distance: Double, gap: Long?): Boolean {
        if (!place.fastArrival || presence!=PlacePresence.INSIDE || fix.ageMillis !in 0..10000 ||
            fix.accuracyMeters>25f || (fix.speedMps ?: 0.0) !in .8..75.0 ||
            distance-fix.accuracyMeters<place.exitRadiusMeters) {
            exitStart=null
            return false
        }
        val first=exitStart
        if (first==null || gap==null || gap !in 1..20000) {
            exitStart=fix
            return false
        }
        val initial=haversineMeters(first.lat,first.lon,place.lat,place.lon)
        return fix.elapsedMillis-first.elapsedMillis>=8000 &&
            distance-initial>=maxOf(8.0,fix.accuracyMeters.toDouble(),first.accuracyMeters.toDouble())
    }
    val confirmingStop get() = anchor != null

    // Only shorten entry dwell for a tight cluster of fresh, slow fixes well inside.
    private fun stableStop(fix: GeoFix, distance: Double, gap: Long?): Boolean {
        val eligible = place.fastArrival && fix.ageMillis in 0..10000 &&
            fix.accuracyMeters <= 25f && distance + fix.accuracyMeters <= .7 * place.entryRadiusMeters &&
            (fix.speedMps == null || fix.speedMps in 0.0..0.8)
        val start = anchor
        if (!eligible || start == null || gap == null || gap !in 1..15000 ||
            haversineMeters(start.lat,start.lon,fix.lat,fix.lon) > 15) {
            anchor = if (eligible) fix else null
            stableCount = if (eligible) 1 else 0
            return false
        }
        stableCount++
        return stableCount >= maxOf(3,place.minEligibleFixes) && fix.elapsedMillis-start.elapsedMillis >= 20000
    }

    fun reset() {
        presence = PlacePresence.UNKNOWN
        clearCandidate()
    }

    private fun clearCandidate() {
        exitStart=null
        anchor = null
        stableCount = 0
        candidate = null
        candidateStartElapsed = null
        candidateLastElapsed = null
        candidateCount = 0
    }

    fun evaluate(fix: GeoFix): PlaceEvent? {
        if (fix.lat !in -90.0..90.0 || fix.lon !in -180.0..180.0 ||
            !fix.accuracyMeters.isFinite() || fix.accuracyMeters <= 0f
        ) {
            clearCandidate()
            return null
        }

        val distance = haversineMeters(fix.lat, fix.lon, place.lat, place.lon)
        val accuracy = fix.accuracyMeters.toDouble()
        val sampleZone = when {
            distance + accuracy <= place.entryRadiusMeters -> PlacePresence.INSIDE
            distance - accuracy >= place.exitRadiusMeters -> PlacePresence.OUTSIDE
            else -> PlacePresence.UNKNOWN
        }

        // Any uncertain reading resets the pending transition candidate (PRD Section 10.3).
        if (sampleZone == PlacePresence.UNKNOWN) {
            clearCandidate()
            return null
        }

        // Same confirmed zone: nothing to transition.
        if (sampleZone == presence) {
            clearCandidate()
            return null
        }

        val lastElapsed = candidateLastElapsed
        val gapTooLarge = lastElapsed != null && (fix.elapsedMillis - lastElapsed) > place.maxGapMillis
        val nonMonotonic = lastElapsed != null && fix.elapsedMillis <= lastElapsed

        if (candidate != sampleZone || gapTooLarge || nonMonotonic) {
            clearCandidate()
            stableStop(fix,distance,null)
            movingExit(fix,distance,null)
            candidate = sampleZone
            candidateStartElapsed = fix.elapsedMillis
            candidateLastElapsed = fix.elapsedMillis
            candidateCount = 1
            return null
        }

        val gap=lastElapsed?.let { fix.elapsedMillis-it }
        val fast = stableStop(fix,distance,gap) || movingExit(fix,distance,gap)
        candidateLastElapsed = fix.elapsedMillis
        candidateCount += 1

        val dwell = fix.elapsedMillis - (candidateStartElapsed ?: fix.elapsedMillis)
        if (candidateCount < place.minEligibleFixes || (!fast && dwell < place.dwellMillis)) {
            return null
        }

        val previous = presence
        presence = sampleZone
        clearCandidate()

        // First confirmed OUTSIDE baseline should not emit a fake departure alert.
        if (previous == PlacePresence.UNKNOWN && sampleZone == PlacePresence.OUTSIDE) {
            return null
        }

        cycle += 1
        val type = if (sampleZone == PlacePresence.INSIDE) PlaceTransitionType.ARRIVED else PlaceTransitionType.DEPARTED
        return PlaceEvent(
            eventId = "${place.id}:v${place.version}:c$cycle:${type.name}",
            placeId = place.id,
            placeLabel = place.label,
            placeVersion = place.version,
            type = type,
            observedEpochMillis = fix.observedEpochMillis,
            cycle = cycle,
        )
    }

    companion object {
        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val earthRadius = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            return 2 * earthRadius * asin(sqrt(a.coerceIn(0.0, 1.0)))
        }
    }
}
