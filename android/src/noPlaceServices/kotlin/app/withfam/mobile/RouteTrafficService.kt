package app.withfam.mobile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

internal suspend fun fetchRouteTraffic(
    originLat: Double,
    originLon: Double,
    destLat: Double,
    destLon: Double,
    destinationLabel: String,
    mapboxToken: String? = null,
): RouteTrafficEstimate? = withContext(Dispatchers.IO) {
    val nowMs = System.currentTimeMillis()
    val token = mapboxToken?.trim()?.takeIf { it.startsWith("pk.") || it.length > 20 }
    if (token != null) {
        try {
            val encodedToken = URLEncoder.encode(token, "UTF-8")
            val url = "https://api.mapbox.com/directions/v5/mapbox/driving-traffic/" +
                String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", originLon, originLat, destLon, destLat) +
                "?geometries=polyline6&overview=full&annotations=congestion,duration&access_token=$encodedToken"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7000
                readTimeout = 8000
                setRequestProperty("User-Agent", "WithFam-Android/1.0")
            }
            val json = try {
                if (conn.responseCode in 200..299) {
                    JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                } else null
            } finally {
                conn.disconnect()
            }
            val route = json?.optJSONArray("routes")?.optJSONObject(0)
            val duration = route?.optDouble("duration", Double.NaN)?.takeIf { !it.isNaN() && it > 0 }
            if (route != null && duration != null) {
                val encoded = route.optString("geometry", "")
                val pts = decodePolyline(encoded, 1e6).takeIf {
                    it.isNotEmpty() && it.first().first in -90.0..90.0 && it.first().second in -180.0..180.0
                } ?: decodePolyline(encoded, 1e5)
                val annotation = route.optJSONArray("legs")?.optJSONObject(0)?.optJSONObject("annotation")
                val congArr = annotation?.optJSONArray("congestion")
                val congList = congArr?.let { a -> List(a.length()) { a.optString(it, "") } }
                return@withContext RouteTrafficEstimate(
                    destinationLabel = destinationLabel,
                    distanceMeters = route.optDouble("distance", 0.0),
                    trafficDurationSec = duration,
                    baseDurationSec = null,
                    delayMinutes = 0,
                    etaInstant = Instant.ofEpochMilli(nowMs + (duration * 1000.0).roundToInt()),
                    level = TrafficLevel.CLEAR,
                    points = pts,
                    segments = buildTrafficSegments(pts, congList, null, null, TrafficLevel.CLEAR),
                    encodedGeometry = encoded,
                )
            }
        } catch (_: Throwable) {
        }
    }
    null
}
