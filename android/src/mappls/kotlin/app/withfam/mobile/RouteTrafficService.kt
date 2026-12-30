package app.withfam.mobile

import android.util.Log
import com.mappls.sdk.geojson.Point
import com.mappls.sdk.services.api.directions.DirectionsCriteria
import com.mappls.sdk.services.api.directions.MapplsDirectionManager
import com.mappls.sdk.services.api.directions.MapplsDirections
import com.mappls.sdk.services.api.directions.models.DirectionsResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

private data class CachedRoute(
    val fetchedAtMs: Long,
    val estimate: RouteTrafficEstimate?,
)

private val routeCache = LinkedHashMap<String, CachedRoute>(32, 0.75f, true)
private const val ROUTE_CACHE_TTL_MS = 180_000L

/**
 * Fetches live traffic ETA, baseline duration (for exact "+X min traffic" delay),
 * and full route geometry using your active Mappls Traffic APIs:
 *   - Route Traffic API Traffic (`RESOURCE_ROUTE_TRAFFIC`)
 *   - Route ETA API Traffic (`RESOURCE_ROUTE_ETA`) fallback
 *   - Route ADV API Non Traffic (`RESOURCE_ROUTE`) baseline (only when annotation omits base_duration)
 */
internal suspend fun fetchRouteTraffic(
    originLat: Double,
    originLon: Double,
    destLat: Double,
    destLon: Double,
    destinationLabel: String,
): RouteTrafficEstimate? = withContext(Dispatchers.IO) {
    // Round origin to ~250m grid so tiny GPS jitter reuses the cached estimate.
    val key = String.format(Locale.US, "%.3f,%.3f->%.4f,%.4f", originLat, originLon, destLat, destLon)
    val nowMs = System.currentTimeMillis()
    synchronized(routeCache) {
        routeCache[key]?.takeIf { nowMs - it.fetchedAtMs < ROUTE_CACHE_TTL_MS }?.let {
            return@withContext it.estimate?.copy(destinationLabel = destinationLabel)
        }
    }

    val origin = Point.fromLngLat(originLon, originLat)
    val dest = Point.fromLngLat(destLon, destLat)

    fun callDirections(resource: String, includeGeometry: Boolean): DirectionsResponse? {
        return try {
            val builder = MapplsDirections.builder()
                .origin(origin)
                .destination(dest)
                .profile(DirectionsCriteria.PROFILE_DRIVING)
                .resource(resource)
                .steps(false)
                .alternatives(false)
                .overview(if (includeGeometry) DirectionsCriteria.OVERVIEW_FULL else DirectionsCriteria.OVERVIEW_FALSE)
                .geometries(DirectionsCriteria.GEOMETRY_POLYLINE6)
            if (includeGeometry) {
                builder.annotations(
                    DirectionsCriteria.ANNOTATION_CONGESTION,
                    DirectionsCriteria.ANNOTATION_DURATION,
                    DirectionsCriteria.ANNOTATION_BASE_DURATION,
                )
            }
            val resp = MapplsDirectionManager.newInstance(builder.build()).executeCall()
            val body = resp.response
            if (body != null && resp.responseCode in 200..299) body else {
                Log.w("WithFamTraffic", "Mappls directions($resource) HTTP ${resp.responseCode}: ${resp.errorMessage}")
                null
            }
        } catch (e: Throwable) {
            Log.w("WithFamTraffic", "Mappls directions($resource) failed: ${e.message}")
            null
        }
    }

    val trafficBody = callDirections(DirectionsCriteria.RESOURCE_ROUTE_TRAFFIC, includeGeometry = true)
        ?: callDirections(DirectionsCriteria.RESOURCE_ROUTE_ETA, includeGeometry = true)
    val trafficRoute = trafficBody?.routes()?.firstOrNull() ?: run {
        synchronized(routeCache) { routeCache[key] = CachedRoute(nowMs, null) }
        return@withContext null
    }

    val trafficDuration = trafficRoute.duration() ?: return@withContext null
    val distanceMeters = trafficRoute.distance() ?: 0.0
    val encoded = trafficRoute.geometry().orEmpty()
    val decodedPoints = if (encoded.isNotBlank()) {
        // Mappls polyline6 uses 1e6; guard against unexpected precision.
        decodePolyline(encoded, precision = 1e6).takeIf { pts ->
            pts.isNotEmpty() && pts.first().first in -90.0..90.0 && pts.first().second in -180.0..180.0
        } ?: decodePolyline(encoded, precision = 1e5)
    } else emptyList()

    val annotation = trafficRoute.legs()?.firstOrNull()?.annotation()
    val congestionList = annotation?.congestion()
    val durationList = annotation?.duration()
    val baseDurList = annotation?.baseDuration()
    // Reuse base_duration straight from the traffic annotation to skip a slow extra HTTP round-trip.
    val annotatedBase = baseDurList?.takeIf { it.isNotEmpty() }?.sum()?.takeIf { it > 0.0 }
    val baseDuration = annotatedBase
        ?: callDirections(DirectionsCriteria.RESOURCE_ROUTE, includeGeometry = false)?.routes()?.firstOrNull()?.duration()

    val (level, delayMinutes) = classifyRouteDelay(trafficDuration, baseDuration)
    val segments = buildTrafficSegments(
        points = decodedPoints,
        congestion = congestionList,
        durations = durationList,
        baseDurations = baseDurList,
        fallbackLevel = level,
    )
    val estimate = RouteTrafficEstimate(
        destinationLabel = destinationLabel,
        distanceMeters = distanceMeters,
        trafficDurationSec = trafficDuration,
        baseDurationSec = baseDuration,
        delayMinutes = delayMinutes,
        etaInstant = Instant.ofEpochMilli(nowMs + (trafficDuration * 1000.0).roundToInt()),
        level = level,
        points = decodedPoints,
        segments = segments,
        encodedGeometry = encoded,
    )
    val counts = segments.groupingBy { it.level }.eachCount()
    Log.i(
        "WithFamTraffic",
        "Route to $destinationLabel: ${formatRouteDistance(distanceMeters)}, " +
            "${(trafficDuration / 60.0).roundToInt()} min (base=${baseDuration?.let { (it / 60.0).roundToInt() }} min, +$delayMinutes min, $level, " +
            "pts=${decodedPoints.size}, segs=${segments.size}, cong=${congestionList?.size ?: 0}, counts=$counts)",
    )
    synchronized(routeCache) {
        if (routeCache.size >= 32) routeCache.clear()
        routeCache[key] = CachedRoute(nowMs, estimate)
    }
    estimate
}
