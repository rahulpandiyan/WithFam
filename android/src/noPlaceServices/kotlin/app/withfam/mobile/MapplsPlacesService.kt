package app.withfam.mobile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private val fallbackNearbyCache = LinkedHashMap<String, Pair<Long, List<MapplsNearbyItem>>>(48, 0.75f, true)
private const val FALLBACK_NEARBY_TTL_MS = 5 * 60_000L

internal suspend fun mapplsAutosuggest(query: String, biasLat: Double?, biasLon: Double?): List<MapplsSearchItem> = emptyList()
internal suspend fun mapplsPlaceDetail(mapplsPin: String): MapplsSearchItem? = null
internal suspend fun mapplsReverseGeocode(lat: Double, lon: Double): MapplsRevGeoResult? = null
internal suspend fun mapplsNearbyWithStatus(
    lat: Double,
    lon: Double,
    keyword: String,
    categoryLabel: String = keyword,
    limit: Int = 5,
): NearbySearchResult = withContext(Dispatchers.IO) {
    val key = String.format(Locale.US, "%.3f,%.3f:%s", lat, lon, keyword.lowercase(Locale.ROOT))
    val nowMs = System.currentTimeMillis()
    synchronized(fallbackNearbyCache) {
        fallbackNearbyCache[key]?.takeIf { nowMs - it.first < FALLBACK_NEARBY_TTL_MS }?.let {
            return@withContext NearbySearchResult(it.second.take(limit), quotaExceeded = false)
        }
    }
    NearbyDiskCache.read(lat, lon, keyword, nowMs)?.let { cached ->
        synchronized(fallbackNearbyCache) {
            if (fallbackNearbyCache.size >= 48) fallbackNearbyCache.clear()
            fallbackNearbyCache[key] = nowMs to cached
        }
        return@withContext NearbySearchResult(cached.take(limit), quotaExceeded = false)
    }
    val items = OverpassNearbyService.search(lat, lon, keyword, categoryLabel, limit) ?: emptyList()
    if (items.isNotEmpty()) {
        synchronized(fallbackNearbyCache) {
            if (fallbackNearbyCache.size >= 48) fallbackNearbyCache.clear()
            fallbackNearbyCache[key] = nowMs to items
        }
        NearbyDiskCache.write(lat, lon, keyword, items, nowMs)
    }
    NearbySearchResult(items, quotaExceeded = false)
}

internal suspend fun mapplsNearby(
    lat: Double,
    lon: Double,
    keyword: String,
    categoryLabel: String = keyword,
    limit: Int = 5,
): List<MapplsNearbyItem> = mapplsNearbyWithStatus(lat, lon, keyword, categoryLabel, limit).items
internal suspend fun mapplsDistanceMatrixEta(
    origins: List<Pair<String, Pair<Double, Double>>>,
    destLat: Double,
    destLon: Double,
): Map<String, MatrixEtaResult> = emptyMap()
internal suspend fun mapplsPoiAlongRoute(
    encodedPolyline: String,
    categoryCode: String,
    categoryLabel: String,
    bufferMeters: Int = 500,
    limit: Int = 3,
): List<RoutePoiItem> = emptyList()
