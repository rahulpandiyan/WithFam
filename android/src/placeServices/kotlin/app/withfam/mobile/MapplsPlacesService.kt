package app.withfam.mobile

import android.util.Log
import com.mappls.sdk.geojson.Point
import com.mappls.sdk.services.api.alongroute.MapplsPOIAlongRoute
import com.mappls.sdk.services.api.alongroute.MapplsPOIAlongRouteManager
import com.mappls.sdk.services.api.autosuggest.MapplsAutoSuggest
import com.mappls.sdk.services.api.autosuggest.MapplsAutosuggestManager
import com.mappls.sdk.services.api.directions.DirectionsCriteria
import com.mappls.sdk.services.api.distance.MapplsDistanceMatrix
import com.mappls.sdk.services.api.distance.MapplsDistanceMatrixManager
import com.mappls.sdk.services.api.nearby.MapplsNearby
import com.mappls.sdk.services.api.nearby.MapplsNearbyManager
import com.mappls.sdk.services.api.placedetail.MapplsPlaceDetail
import com.mappls.sdk.services.api.placedetail.MapplsPlaceDetailManager
import com.mappls.sdk.services.api.reversegeocode.MapplsReverseGeoCode
import com.mappls.sdk.services.api.reversegeocode.MapplsReverseGeoCodeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val TAG = "WithFamMappls"

private data class CacheEntry<T>(val atMs: Long, val value: T)

private val revGeoCache = LinkedHashMap<String, CacheEntry<MapplsRevGeoResult?>>(120, 0.75f, true)
private val nearbyCache = LinkedHashMap<String, CacheEntry<List<MapplsNearbyItem>>>(48, 0.75f, true)
private val matrixCache = LinkedHashMap<String, CacheEntry<Map<String, MatrixEtaResult>>>(32, 0.75f, true)
private val poiRouteCache = LinkedHashMap<String, CacheEntry<List<RoutePoiItem>>>(24, 0.75f, true)

private const val REV_GEO_TTL_MS = 10 * 60_000L
private const val NEARBY_TTL_MS = 5 * 60_000L
private const val MATRIX_TTL_MS = 2 * 60_000L
private const val POI_ROUTE_TTL_MS = 5 * 60_000L
private const val NEARBY_QUOTA_COOLDOWN_MS = 15 * 60_000L
@Volatile private var nearbyQuotaBlockedUntilMs = 0L
@Volatile private var matrixQuotaBlockedUntilMs = 0L

/** Mappls Autosuggest API for fast Indian address, landmark, and apartment autocomplete. */
internal suspend fun mapplsAutosuggest(
    query: String,
    biasLat: Double?,
    biasLon: Double?,
): List<MapplsSearchItem> = withContext(Dispatchers.IO) {
    val clean = query.trim()
    if (clean.length < 2) return@withContext emptyList()
    try {
        val builder = MapplsAutoSuggest.builder().query(clean)
        if (biasLat != null && biasLon != null) {
            builder.setLocation(biasLat, biasLon)
            builder.setMapCentre(biasLat, biasLon)
        }
        val resp = MapplsAutosuggestManager.newInstance(builder.build()).executeCall()
        val body = resp.response
        if (body == null || resp.responseCode !in 200..299) {
            Log.w(TAG, "Autosuggest HTTP ${resp.responseCode}: ${resp.errorMessage}")
            return@withContext emptyList()
        }
        val items = body.suggestedLocations.orEmpty().take(10).mapNotNull { loc ->
            val title = loc.placeName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            MapplsSearchItem(
                title = title,
                subtitle = loc.placeAddress.orEmpty(),
                lat = loc.latitude?.takeIf { it != 0.0 } ?: loc.entryLatitude?.takeIf { it != 0.0 },
                lon = loc.longitude?.takeIf { it != 0.0 } ?: loc.entryLongitude?.takeIf { it != 0.0 },
                mapplsPin = loc.mapplsPin?.takeIf { it.isNotBlank() },
            )
        }
        Log.i(TAG, "Autosuggest('$clean') -> ${items.size} results")
        items
    } catch (e: Throwable) {
        Log.w(TAG, "Autosuggest failed: ${e.message}")
        emptyList()
    }
}

/** Mappls Place Detail API to resolve exact coordinates and address from a 6-character eLoc/mapplsPin. */
internal suspend fun mapplsPlaceDetail(mapplsPin: String): MapplsSearchItem? = withContext(Dispatchers.IO) {
    val pin = mapplsPin.trim()
    if (pin.isBlank()) return@withContext null
    try {
        val req = MapplsPlaceDetail.builder().mapplsPin(pin).build()
        val resp = MapplsPlaceDetailManager.newInstance(req).executeCall()
        val body = resp.response
        if (body == null || resp.responseCode !in 200..299) {
            Log.w(TAG, "PlaceDetail($pin) HTTP ${resp.responseCode}: ${resp.errorMessage}")
            return@withContext null
        }
        val lat = body.latitude ?: return@withContext null
        val lon = body.longitude ?: return@withContext null
        MapplsSearchItem(
            title = body.placeName?.takeIf { it.isNotBlank() } ?: body.poi?.takeIf { it.isNotBlank() } ?: pin,
            subtitle = body.address.orEmpty(),
            lat = lat,
            lon = lon,
            mapplsPin = body.mapplsPin ?: pin,
        )
    } catch (e: Throwable) {
        Log.w(TAG, "PlaceDetail($pin) failed: ${e.message}")
        null
    }
}

/** Mappls Reverse Geocode API for accurate Indian street, locality, landmark, and eLoc pin. */
internal suspend fun mapplsReverseGeocode(lat: Double, lon: Double): MapplsRevGeoResult? = withContext(Dispatchers.IO) {
    val key = String.format(Locale.US, "%.4f,%.4f", lat, lon)
    val nowMs = System.currentTimeMillis()
    synchronized(revGeoCache) {
        revGeoCache[key]?.takeIf { nowMs - it.atMs < REV_GEO_TTL_MS }?.let { return@withContext it.value }
    }
    try {
        val req = MapplsReverseGeoCode.builder().setLocation(lat, lon).build()
        val resp = MapplsReverseGeoCodeManager.newInstance(req).executeCall()
        val place = resp.response?.places?.firstOrNull()
        val result = if (place != null && resp.responseCode in 200..299) {
            val formatted = place.formattedAddress?.takeIf { it.isNotBlank() } ?: listOfNotNull(
                place.poi?.takeIf { it.isNotBlank() },
                place.street?.takeIf { it.isNotBlank() },
                place.subLocality?.takeIf { it.isNotBlank() },
                place.locality?.takeIf { it.isNotBlank() },
                place.city?.takeIf { it.isNotBlank() },
            ).distinct().joinToString(", ")
            if (formatted.isBlank()) null else {
                val shortArea = listOfNotNull(
                    place.subLocality?.takeIf { it.isNotBlank() },
                    place.locality?.takeIf { it.isNotBlank() },
                    place.city?.takeIf { it.isNotBlank() },
                ).distinct().take(2).joinToString(", ").ifBlank { null }
                MapplsRevGeoResult(
                    formattedAddress = formatted,
                    shortArea = shortArea,
                    mapplsPin = place.mapplsPin?.takeIf { it.isNotBlank() },
                )
            }
        } else {
            Log.w(TAG, "ReverseGeocode HTTP ${resp.responseCode}: ${resp.errorMessage}")
            null
        }
        synchronized(revGeoCache) {
            if (revGeoCache.size >= 120) revGeoCache.clear()
            revGeoCache[key] = CacheEntry(nowMs, result)
        }
        result
    } catch (e: Throwable) {
        Log.w(TAG, "ReverseGeocode failed: ${e.message}")
        null
    }
}

/** Mappls Nearby API with disk cache + free OpenStreetMap Overpass fallback (PRD FR-42). */
internal suspend fun mapplsNearbyWithStatus(
    lat: Double,
    lon: Double,
    keyword: String,
    categoryLabel: String = keyword,
    limit: Int = 5,
): NearbySearchResult = withContext(Dispatchers.IO) {
    val key = String.format(Locale.US, "%.3f,%.3f:%s", lat, lon, keyword.lowercase(Locale.ROOT))
    val nowMs = System.currentTimeMillis()
    synchronized(nearbyCache) {
        nearbyCache[key]?.takeIf { nowMs - it.atMs < NEARBY_TTL_MS }?.let {
            return@withContext NearbySearchResult(it.value, quotaExceeded = false)
        }
    }
    NearbyDiskCache.read(lat, lon, keyword, nowMs)?.let { cached ->
        synchronized(nearbyCache) {
            if (nearbyCache.size >= 48) nearbyCache.clear()
            nearbyCache[key] = CacheEntry(nowMs, cached)
        }
        return@withContext NearbySearchResult(cached.take(limit), quotaExceeded = false)
    }
    var mapplsQuota = nowMs < nearbyQuotaBlockedUntilMs
    if (!mapplsQuota) {
        try {
            val req = MapplsNearby.builder()
                .setLocation(lat, lon)
                .keyword(keyword)
                .build()
            val resp = MapplsNearbyManager.newInstance(req).executeCall()
            val body = resp.response
            if (body != null && resp.responseCode in 200..299) {
                val items = body.suggestedLocations.orEmpty().take(limit).mapNotNull { loc ->
                    val name = loc.placeName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val rLat = loc.latitude ?: return@mapNotNull null
                    val rLon = loc.longitude ?: return@mapNotNull null
                    val rawPhone = loc.mobileNo?.takeIf { it.isNotBlank() } ?: loc.landlineNo?.takeIf { it.isNotBlank() }
                    val cleanPhone = rawPhone
                        ?.split(',', ';', '/')
                        ?.firstOrNull { it.any(Char::isDigit) }
                        ?.replace(Regex("[^0-9+]"), "")
                        ?.takeIf { it.length >= 7 }
                    MapplsNearbyItem(
                        name = name,
                        address = loc.placeAddress.orEmpty(),
                        lat = rLat,
                        lon = rLon,
                        distanceMeters = loc.distance,
                        mapplsPin = loc.mapplsPin?.takeIf { it.isNotBlank() },
                        categoryLabel = categoryLabel,
                        phone = cleanPhone,
                        hours = loc.hourOfOperation?.takeIf { it.isNotBlank() },
                    )
                }
                if (items.isNotEmpty()) {
                    Log.i(TAG, "Nearby('$keyword') -> ${items.size} results (${items.count { it.phone != null }} with phone)")
                    synchronized(nearbyCache) {
                        if (nearbyCache.size >= 48) nearbyCache.clear()
                        nearbyCache[key] = CacheEntry(nowMs, items)
                    }
                    NearbyDiskCache.write(lat, lon, keyword, items, nowMs)
                    return@withContext NearbySearchResult(items, quotaExceeded = false)
                }
            } else {
                mapplsQuota = resp.responseCode == 403 || resp.responseCode == 429 ||
                    resp.errorMessage.orEmpty().contains("limit", ignoreCase = true)
                if (mapplsQuota) nearbyQuotaBlockedUntilMs = nowMs + NEARBY_QUOTA_COOLDOWN_MS
                Log.w(TAG, "Nearby('$keyword') HTTP ${resp.responseCode}: ${resp.errorMessage} — trying Overpass")
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Nearby('$keyword') failed: ${e.message} — trying Overpass")
        }
    }

    // Free, no-key OpenStreetMap Overpass fallback so nearby services stay live even on quota exhaustion.
    val fallback = OverpassNearbyService.search(lat, lon, keyword, categoryLabel, limit)
    if (fallback != null) {
        if (fallback.isNotEmpty()) {
            synchronized(nearbyCache) {
                if (nearbyCache.size >= 48) nearbyCache.clear()
                nearbyCache[key] = CacheEntry(nowMs, fallback)
            }
            NearbyDiskCache.write(lat, lon, keyword, fallback, nowMs)
        }
        return@withContext NearbySearchResult(fallback, quotaExceeded = false)
    }
    NearbySearchResult(emptyList(), quotaExceeded = mapplsQuota)
}

/** Mappls Nearby API for real nearby hospitals, police stations, cafes, gyms, and petrol bunks. */
internal suspend fun mapplsNearby(
    lat: Double,
    lon: Double,
    keyword: String,
    categoryLabel: String = keyword,
    limit: Int = 5,
): List<MapplsNearbyItem> = mapplsNearbyWithStatus(lat, lon, keyword, categoryLabel, limit).items

/**
 * Mappls Distance Matrix ETA API Traffic — fetches live traffic driving times & distances
 * from multiple family members to one destination in a single API call.
 */
internal suspend fun mapplsDistanceMatrixEta(
    origins: List<Pair<String, Pair<Double, Double>>>,
    destLat: Double,
    destLon: Double,
): Map<String, MatrixEtaResult> = withContext(Dispatchers.IO) {
    if (origins.isEmpty()) return@withContext emptyMap()
    val nowMs = System.currentTimeMillis()
    if (nowMs < matrixQuotaBlockedUntilMs) return@withContext emptyMap()
    val sig = origins.joinToString(";") { (id, pt) ->
        "$id@${String.format(Locale.US, "%.3f,%.3f", pt.first, pt.second)}"
    } + "->${String.format(Locale.US, "%.4f,%.4f", destLat, destLon)}"
    synchronized(matrixCache) {
        matrixCache[sig]?.takeIf { nowMs - it.atMs < MATRIX_TTL_MS }?.let { return@withContext it.value }
    }
    try {
        val coords = origins.map { (_, pt) -> Point.fromLngLat(pt.second, pt.first) } +
            Point.fromLngLat(destLon, destLat)
        val sourceIndexes = origins.indices.toList()
        val destIndexes = listOf(origins.size)
        val req = MapplsDistanceMatrix.builder()
            .coordinates(coords)
            .sources(sourceIndexes)
            .destinations(destIndexes)
            .profile(DirectionsCriteria.PROFILE_DRIVING)
            .resource(DirectionsCriteria.RESOURCE_DISTANCE_ETA)
            .build()
        val resp = MapplsDistanceMatrixManager.newInstance(req).executeCall()
        val results = resp.response?.results()
        if (results == null || resp.responseCode !in 200..299) {
            if (resp.responseCode == 403 || resp.responseCode == 429 ||
                resp.errorMessage.orEmpty().contains("limit", ignoreCase = true)
            ) {
                matrixQuotaBlockedUntilMs = nowMs + NEARBY_QUOTA_COOLDOWN_MS
            }
            Log.w(TAG, "DistanceMatrix ETA HTTP ${resp.responseCode}: ${resp.errorMessage}")
            return@withContext emptyMap()
        }
        val durations = results.durations().orEmpty()
        val distances = results.distances().orEmpty()
        val out = mutableMapOf<String, MatrixEtaResult>()
        origins.forEachIndexed { idx, (id, _) ->
            val dur = durations.getOrNull(idx)?.getOrNull(0)
            val dist = distances.getOrNull(idx)?.getOrNull(0)
            if (dur != null && dist != null && dur >= 0.0 && dist >= 0.0) {
                out[id] = MatrixEtaResult(dur, dist)
            }
        }
        Log.i(TAG, "DistanceMatrix ETA -> ${out.size}/${origins.size} members")
        synchronized(matrixCache) {
            if (matrixCache.size >= 32) matrixCache.clear()
            matrixCache[sig] = CacheEntry(nowMs, out)
        }
        out
    } catch (e: Throwable) {
        Log.w(TAG, "DistanceMatrix ETA failed: ${e.message}")
        emptyMap()
    }
}

/**
 * Mappls POI Along the Route API — finds helpful stops (e.g. petrol bunks `FODGAS` / `FINATM` /
 * hospitals `HSHOSP`) along an active route polyline.
 */
internal suspend fun mapplsPoiAlongRoute(
    encodedPolyline: String,
    categoryCode: String,
    categoryLabel: String,
    bufferMeters: Int = 500,
    limit: Int = 3,
): List<RoutePoiItem> = withContext(Dispatchers.IO) {
    if (encodedPolyline.isBlank()) return@withContext emptyList()
    val key = "${encodedPolyline.hashCode()}:$categoryCode"
    val nowMs = System.currentTimeMillis()
    synchronized(poiRouteCache) {
        poiRouteCache[key]?.takeIf { nowMs - it.atMs < POI_ROUTE_TTL_MS }?.let { return@withContext it.value }
    }
    try {
        val req = MapplsPOIAlongRoute.builder()
            .path(encodedPolyline)
            .category(categoryCode)
            .buffer(bufferMeters)
            .geometries("polyline6")
            .sort(true)
            .page(1)
            .build()
        val resp = MapplsPOIAlongRouteManager.newInstance(req).executeCall()
        val pois = resp.response?.suggestedPOIs
        if (pois == null || resp.responseCode !in 200..299) {
            Log.w(TAG, "POIAlongRoute($categoryCode) HTTP ${resp.responseCode}: ${resp.errorMessage}")
            return@withContext emptyList()
        }
        val items = pois.take(limit).mapNotNull { poi ->
            val name = poi.poi?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val lat = poi.latitude ?: return@mapNotNull null
            val lon = poi.longitude ?: return@mapNotNull null
            val addr = poi.address?.takeIf { it.isNotBlank() } ?: listOfNotNull(
                poi.subLocality?.takeIf { it.isNotBlank() },
                poi.locality?.takeIf { it.isNotBlank() },
                poi.city?.takeIf { it.isNotBlank() },
            ).distinct().joinToString(", ")
            RoutePoiItem(
                name = name,
                address = addr,
                lat = lat,
                lon = lon,
                distanceMeters = poi.distance,
                mapplsPin = poi.mapplsPin?.takeIf { it.isNotBlank() },
                categoryLabel = categoryLabel,
            )
        }
        Log.i(TAG, "POIAlongRoute($categoryCode) -> ${items.size} stops")
        synchronized(poiRouteCache) {
            if (poiRouteCache.size >= 24) poiRouteCache.clear()
            poiRouteCache[key] = CacheEntry(nowMs, items)
        }
        items
    } catch (e: Throwable) {
        Log.w(TAG, "POIAlongRoute($categoryCode) failed: ${e.message}")
        emptyList()
    }
}
