package app.withfam.mobile

import java.time.Instant
import java.time.ZoneId

internal data class RoutineJourney(val place: SavedPlace, val eta: Long, val due: Long)

internal fun rideGrace(mode: String?, now: Long, zone: ZoneId = ZoneId.systemDefault()): Int =
    if (mode == Travel.MOTO.badge || mode == Travel.CYCLE.badge ||
        Instant.ofEpochMilli(now).atZone(zone).hour !in 6..18) 5 else 10

/** Reuse the same fixes and local history as the map. A clock match alone
 * cannot start a check. A competing destination vetoes automatic scheduling. */
internal fun predictRoutine(
    uid: String, current: AutoTrip, places: List<SavedPlace>, history: List<AutoTrip>,
    samples: List<ArrivalSample>, now: Long, zone: ZoneId = ZoneId.systemDefault()
): RoutineJourney? {
    if (!current.isActive || current.distanceMeters < 300 || current.currentSpeedKmh < 5) return null
    val instant = Instant.ofEpochMilli(now)
    val today = instant.atZone(zone)
    val own = samples.filter { it.subject == uid && now - it.observedAtMs in 1..2592000000L }
    val patterns = ArrivalPatternModel.learnPatterns(own,instant,zone)
    val routes = history.distinctBy { it.id }.filter { past ->
        past.endedAt != null && past.endedAt < current.startedAt &&
            ArrivalEngine.haversineMeters(past.startLat,past.startLon,current.startLat,current.startLon) <= 200 &&
            past.points.any { (lat,lon) ->
                ArrivalEngine.haversineMeters(lat,lon,current.endLat,current.endLon) <= 120
            }
    }
    return places.mapNotNull { place ->
        val remaining = ArrivalEngine.haversineMeters(place.lat,place.lon,current.endLat,current.endLon)
        val initial = ArrivalEngine.haversineMeters(place.lat,place.lon,current.startLat,current.startLon)
        if (remaining <= place.exitRadiusMeters || initial - remaining < 200) return@mapNotNull null
        val similar = routes.filter {
            ArrivalEngine.haversineMeters(it.endLat,it.endLon,place.lat,place.lon) <= place.entryRadiusMeters
        }
        val pattern = patterns.find { it.placeId == place.id }
        val usual = pattern?.let {
            today.toLocalDate().atStartOfDay(zone).plusMinutes(it.typicalMinute.toLong()).toInstant().toEpochMilli()
        }
        val familiarTime = usual != null && usual-now in 60000L..7200000L
        // Require a repeated route, or an established arrival window plus a matching route.
        if (similar.size < 2 && !(similar.size == 1 && familiarTime &&
            pattern?.confidence in listOf(PatternConfidence.MEDIUM, PatternConfidence.HIGH))) return@mapNotNull null
        val durations = similar.map { it.endedAt!! - it.startedAt }.sorted()
        val eta = current.startedAt + durations[durations.size/2]
        if (eta-now !in 60000L..14400000L) return@mapNotNull null
        val grace = rideGrace(current.mode,now,zone)
        val learnedEnd = if (familiarTime && pattern != null && usual != null &&
            kotlin.math.abs(usual-eta) <= 1800000L)
            usual + (pattern.windowEndMinute-pattern.typicalMinute)*60000L else eta
        RoutineJourney(place,eta,maxOf(learnedEnd,eta)+grace*60000L)
    }.singleOrNull()
}
