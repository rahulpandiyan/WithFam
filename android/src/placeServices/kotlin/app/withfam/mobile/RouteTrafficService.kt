package app.withfam.mobile

import android.util.Log
import com.mappls.sdk.geojson.Point
import com.mappls.sdk.services.api.directions.DirectionsCriteria
import com.mappls.sdk.services.api.directions.MapplsDirectionManager
import com.mappls.sdk.services.api.directions.MapplsDirections
import com.mappls.sdk.services.api.directions.models.DirectionsResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

private data class CachedRoute(
    val fetchedAtMs: Long,
    val estimate: RouteTrafficEstimate?,
)

private val routeCache = LinkedHashMap<String, CachedRoute>(32, 0.75f, true)
private const val ROUTE_CACHE_TTL_MS = 180_000L
private const val ROUTE_ERROR_CACHE_TTL_MS = 20_000L
private const val MAPPLS_COOLDOWN_MS = 15 * 60_000L

@Volatile
private var mapplsRouteCooldownUntilMs = 0L

/**
 * Fetches route geometry, ETA, and traffic congestion with automatic fallback:
 *   1. Mappls Route Traffic / Route ETA (skipped for 15 min after HTTP 403/429 quota limits)
 *   2. Mapbox Directions `driving-traffic` API (when [mapboxToken] is available)
 *   3. Free OSRM public router (`router.project-osrm.org`) as last-resort road ETA/geometry
 */
internal suspend fun fetchRouteTraffic(
    originLat: Double,
    originLon: Double,
    destLat: Double,
    destLon: Double,
    destinationLabel: String,
    mapboxToken: String? = null,
): RouteTrafficEstimate? = withContext(Dispatchers.IO) {
    // Round origin to ~110m grid so tiny GPS jitter reuses the cached estimate.
    val key = String.format(Locale.US, "%.3f,%.3f->%.4f,%.4f", originLat, originLon, destLat, destLon)
    val nowMs = System.currentTimeMillis()
    synchronized(routeCache) {
        routeCache[key]?.let { cached ->
            val ttl = if (cached.estimate != null) ROUTE_CACHE_TTL_MS else ROUTE_ERROR_CACHE_TTL_MS
            if (nowMs - cached.fetchedAtMs < ttl) {
                return@withContext cached.estimate?.copy(destinationLabel = destinationLabel)
            }
        }
    }

    val estimate = fetchMapplsRoute(originLat, originLon, destLat, destLon, destinationLabel, nowMs)
        ?: fetchMapboxRoute(originLat, originLon, destLat, destLon, destinationLabel, mapboxToken, nowMs)
        ?: fetchOsrmRoute(originLat, originLon, destLat, destLon, destinationLabel, nowMs)

    synchronized(routeCache) {
        if (routeCache.size >= 32) routeCache.clear()
        routeCache[key] = CachedRoute(nowMs, estimate)
    }
    estimate
}

private fun fetchMapplsRoute(
    originLat: Double,
    originLon: Double,
    destLat: Double,
    destLon: Double,
    destinationLabel: String,
    nowMs: Long,
): RouteTrafficEstimate? {
    if (nowMs < mapplsRouteCooldownUntilMs) return null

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
                if (resp.responseCode == 403 || resp.responseCode == 429) {
                    mapplsRouteCooldownUntilMs = nowMs + MAPPLS_COOLDOWN_MS
                }
                null
            }
        } catch (e: Throwable) {
            Log.w("WithFamTraffic", "Mappls directions($resource) failed: ${e.message}")
            null
        }
    }

    val trafficBody = callDirections(DirectionsCriteria.RESOURCE_ROUTE_TRAFFIC, includeGeometry = true)
        ?: if (nowMs < mapplsRouteCooldownUntilMs) null else callDirections(DirectionsCriteria.RESOURCE_ROUTE_ETA, includeGeometry = true)
    val trafficRoute = trafficBody?.routes()?.firstOrNull() ?: return null

    val trafficDuration = trafficRoute.duration() ?: return null
    val distanceMeters = trafficRoute.distance() ?: 0.0
    val encoded = trafficRoute.geometry().orEmpty()
    val decodedPoints = decodeSmartPolyline(encoded)

    val annotation = trafficRoute.legs()?.firstOrNull()?.annotation()
    val congestionList = annotation?.congestion()
    val durationList = annotation?.duration()
    val baseDurList = annotation?.baseDuration()
    val annotatedBase = baseDurList?.takeIf { it.isNotEmpty() }?.sum()?.takeIf { it > 0.0 }
    val baseDuration = annotatedBase
        ?: if (nowMs < mapplsRouteCooldownUntilMs) null
        else callDirections(DirectionsCriteria.RESOURCE_ROUTE, includeGeometry = false)?.routes()?.firstOrNull()?.duration()

    val (level, delayMinutes) = classifyRouteDelay(trafficDuration, baseDuration)
    val segments = buildTrafficSegments(
        points = decodedPoints,
        congestion = congestionList,
        durations = durationList,
        baseDurations = baseDurList,
        fallbackLevel = level,
    )
    return RouteTrafficEstimate(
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
}

private fun fetchMapboxRoute(
    originLat: Double,
    originLon: Double,
    destLat: Double,
    destLon: Double,
    destinationLabel: String,
    mapboxToken: String?,
    nowMs: Long,
): RouteTrafficEstimate? {
    val token = mapboxToken?.trim()?.takeIf { it.startsWith("pk.") || it.length > 20 } ?: return null
    return try {
        val encodedToken = URLEncoder.encode(token, "UTF-8")
        val url = "https://api.mapbox.com/directions/v5/mapbox/driving-traffic/" +
            String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", originLon, originLat, destLon, destLat) +
            "?geometries=polyline6&overview=full&annotations=congestion,duration&access_token=$encodedToken"
        val json = httpGetJson(url) ?: return null
        val route = json.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val trafficDuration = route.optDouble("duration", Double.NaN).takeIf { !it.isNaN() && it > 0 } ?: return null
        val distanceMeters = route.optDouble("distance", 0.0)
        val encoded = route.optString("geometry", "")
        val decodedPoints = decodeSmartPolyline(encoded)
        val leg = route.optJSONArray("legs")?.optJSONObject(0)
        val annotation = leg?.optJSONObject("annotation")
        val congestionArr = annotation?.optJSONArray("congestion")
        val congestionList = if (congestionArr != null) {
            List(congestionArr.length()) { congestionArr.optString(it, "") }
        } else null
        val durationArr = annotation?.optJSONArray("duration")
        val durationList = if (durationArr != null) {
            List(durationArr.length()) { durationArr.optDouble(it, 0.0) }
        } else null

        val heavyCount = congestionList?.count { it.equals("heavy", true) || it.equals("severe", true) } ?: 0
        val slowCount = congestionList?.count { it.equals("moderate", true) } ?: 0
        val totalCount = (congestionList?.size ?: 0).coerceAtLeast(1)
        val level = when {
            heavyCount * 100 / totalCount >= 20 -> TrafficLevel.HEAVY
            (heavyCount + slowCount) * 100 / totalCount >= 30 -> TrafficLevel.SLOW
            slowCount > 0 -> TrafficLevel.MODERATE
            else -> TrafficLevel.CLEAR
        }
        val segments = buildTrafficSegments(
            points = decodedPoints,
            congestion = congestionList,
            durations = durationList,
            baseDurations = null,
            fallbackLevel = level,
        )
        Log.i(
            "WithFamTraffic",
            "Mapbox route to $destinationLabel: ${formatRouteDistance(distanceMeters)}, " +
                "${(trafficDuration / 60.0).roundToInt()} min, pts=${decodedPoints.size}, segs=${segments.size}, level=$level",
        )
        RouteTrafficEstimate(
            destinationLabel = destinationLabel,
            distanceMeters = distanceMeters,
            trafficDurationSec = trafficDuration,
            baseDurationSec = null,
            delayMinutes = 0,
            etaInstant = Instant.ofEpochMilli(nowMs + (trafficDuration * 1000.0).roundToInt()),
            level = level,
            points = decodedPoints,
            segments = segments,
            encodedGeometry = encoded,
        )
    } catch (e: Throwable) {
        Log.w("WithFamTraffic", "Mapbox directions failed: ${e.message}")
        null
    }
}

private fun fetchOsrmRoute(
    originLat: Double,
    originLon: Double,
    destLat: Double,
    destLon: Double,
    destinationLabel: String,
    nowMs: Long,
): RouteTrafficEstimate? {
    return try {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
            String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", originLon, originLat, destLon, destLat) +
            "?overview=full&geometries=polyline6"
        val json = httpGetJson(url) ?: return null
        val route = json.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val duration = route.optDouble("duration", Double.NaN).takeIf { !it.isNaN() && it > 0 } ?: return null
        val distanceMeters = route.optDouble("distance", 0.0)
        val encoded = route.optString("geometry", "")
        val decodedPoints = decodeSmartPolyline(encoded)
        val segments = if (decodedPoints.size >= 2) {
            listOf(TrafficRouteSegment(TrafficLevel.CLEAR, decodedPoints))
        } else emptyList()
        Log.i(
            "WithFamTraffic",
            "OSRM route to $destinationLabel: ${formatRouteDistance(distanceMeters)}, ${(duration / 60.0).roundToInt()} min, pts=${decodedPoints.size}",
        )
        RouteTrafficEstimate(
            destinationLabel = destinationLabel,
            distanceMeters = distanceMeters,
            trafficDurationSec = duration,
            baseDurationSec = null,
            delayMinutes = 0,
            etaInstant = Instant.ofEpochMilli(nowMs + (duration * 1000.0).roundToInt()),
            level = TrafficLevel.CLEAR,
            points = decodedPoints,
            segments = segments,
            encodedGeometry = encoded,
        )
    } catch (e: Throwable) {
        Log.w("WithFamTraffic", "OSRM route failed: ${e.message}")
        null
    }
}

private fun decodeSmartPolyline(encoded: String): List<Pair<Double, Double>> {
    if (encoded.isBlank()) return emptyList()
    return decodePolyline(encoded, precision = 1e6).takeIf { pts ->
        pts.isNotEmpty() && pts.first().first in -90.0..90.0 && pts.first().second in -180.0..180.0
    } ?: decodePolyline(encoded, precision = 1e5)
}

private fun httpGetJson(urlStr: String): JSONObject? {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 7000
        readTimeout = 8000
        setRequestProperty("User-Agent", "WithFam-Android/1.0")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) {
            Log.w("WithFamTraffic", "HTTP $code for routing fallback")
            null
        } else {
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body)
        }
    } finally {
        conn.disconnect()
    }
}
