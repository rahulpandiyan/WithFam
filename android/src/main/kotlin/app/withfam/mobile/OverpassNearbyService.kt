package app.withfam.mobile

import android.util.Log
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Free, no-API-key nearby POI lookup backed by public OpenStreetMap Overpass mirrors.
 * Used automatically as a live fallback when Mappls Nearby hits daily quota or errors,
 * and as the primary nearby provider in `noPlaceServices` (Mapbox-only) builds.
 */
object OverpassNearbyService {
    private const val TAG = "WithFamOverpass"
    private const val USER_AGENT = "WithFam/0.6.31 (Android family safety app; https://withfam-ec54d.web.app)"

    private val mirrors = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
    )

    @Volatile
    private var preferredMirrorIdx = 0

    private const val BUNDLE_TTL_MS = 10 * 60_000L
    private data class BundleEntry(val atMs: Long, val byKeyword: Map<String, List<MapplsNearbyItem>>)
    private val bundleCache = LinkedHashMap<String, BundleEntry>(16, 0.75f, true)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(7, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Queries public Overpass mirrors for nearby POIs matching [keyword].
     * Uses a single batched area query per ~1 km cell so switching between Tow, Fuel,
     * Medical, and Police is instant and never triggers public Overpass HTTP 429 rate limits.
     */
    fun search(
        lat: Double,
        lon: Double,
        keyword: String,
        categoryLabel: String = keyword,
        limit: Int = 5,
        radiusMeters: Int = 5_000,
    ): List<MapplsNearbyItem>? {
        val bucketKey = normalizeBucket(keyword)
        val cellKey = String.format(Locale.US, "%.2f,%.2f", lat, lon)
        val nowMs = System.currentTimeMillis()
        if (bucketKey != null) {
            synchronized(bundleCache) {
                bundleCache[cellKey]?.takeIf { nowMs - it.atMs < BUNDLE_TTL_MS }?.let { entry ->
                    val hit = entry.byKeyword[bucketKey].orEmpty().take(limit)
                    if (hit.isNotEmpty() || bucketKey != "towing") return hit
                }
            }
            val bundled = fetchAllCategories(lat, lon, radiusMeters)
            if (bundled != null) {
                synchronized(bundleCache) {
                    if (bundleCache.size >= 16) bundleCache.clear()
                    bundleCache[cellKey] = BundleEntry(nowMs, bundled)
                }
                bundled.forEach { (kw, items) ->
                    if (items.isNotEmpty()) NearbyDiskCache.write(lat, lon, kw, items, nowMs)
                }
                val match = bundled[bucketKey].orEmpty().take(limit)
                if (match.isNotEmpty() || bucketKey != "towing") return match
                // No roadside_assistance tagged in 5 km — widen once just for towing.
                return executeAcrossMirrors(lat, lon, keyword, categoryLabel, limit, 12_000) ?: match
            }
        }
        val primary = executeAcrossMirrors(lat, lon, keyword, categoryLabel, limit, radiusMeters)
            ?: return null
        if (primary.isNotEmpty() || radiusMeters >= 12_000) return primary
        return executeAcrossMirrors(lat, lon, keyword, categoryLabel, limit, 12_000) ?: primary
    }

    private fun normalizeBucket(keyword: String): String? {
        val kw = keyword.trim().lowercase(Locale.ROOT)
        return when {
            kw.contains("tow") -> "towing"
            kw.contains("car service") || kw.contains("garage") || kw.contains("mechanic") || kw.contains("repair") -> "car service"
            kw.contains("petrol") || kw.contains("fuel") || kw.contains("gas") -> "petrol pump"
            kw.contains("tyre") || kw.contains("tire") || kw.contains("puncture") -> "tyre"
            kw.contains("hospital") || kw.contains("medical") || kw.contains("clinic") -> "hospital"
            kw.contains("pharmacy") || kw.contains("chemist") -> "pharmacy"
            kw.contains("police") -> "police station"
            else -> null
        }
    }

    private fun fetchAllCategories(
        lat: Double,
        lon: Double,
        radiusMeters: Int,
    ): Map<String, List<MapplsNearbyItem>>? {
        val query = buildBatchOverpassQuery(lat, lon, radiusMeters)
        val body = FormBody.Builder().add("data", query).build()
        val startIdx = preferredMirrorIdx
        for (offset in mirrors.indices) {
            val idx = (startIdx + offset) % mirrors.size
            val url = mirrors[idx]
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .post(body)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "Overpass batch $url HTTP ${resp.code}")
                        return@use
                    }
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isBlank()) return@use
                    val parsed = parseBatchOverpassResponse(raw, lat, lon)
                    preferredMirrorIdx = idx
                    val total = parsed.values.sumOf { it.size }
                    Log.i(TAG, "Overpass batch(${radiusMeters}m) via $url -> $total POIs across ${parsed.count { it.value.isNotEmpty() }} categories")
                    return parsed
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Overpass batch $url failed: ${e.message}")
            }
        }
        return null
    }

    internal fun buildBatchOverpassQuery(lat: Double, lon: Double, radiusMeters: Int = 5_000): String {
        val around = String.format(Locale.US, "around:%d,%.5f,%.5f", radiusMeters, lat, lon)
        val towAround = String.format(Locale.US, "around:%d,%.5f,%.5f", maxOf(radiusMeters, 8_000), lat, lon)
        return "[out:json][timeout:12];" +
            """(nwr["emergency"="roadside_assistance"]($towAround);nwr["service"="towing"]($towAround);nwr["towing"="yes"]($towAround););out center tags 10;""" +
            """nwr["shop"~"^(car_repair|motorcycle_repair)$"]($around);out center tags 15;""" +
            """nwr["amenity"="car_repair"]($around);out center tags 10;""" +
            """(nwr["shop"="tyres"]($around);nwr["service:vehicle:tyres"="yes"]($around););out center tags 12;""" +
            """nwr["amenity"="fuel"]($around);out center tags 15;""" +
            """nwr["amenity"="police"]($around);out center tags 12;""" +
            """nwr["amenity"~"^(hospital|clinic)$"]($around);out center tags 15;""" +
            """nwr["amenity"="pharmacy"]($around);out center tags 12;"""
    }

    /** Parses one batched Overpass payload into all WithFam nearby category buckets. */
    internal fun parseBatchOverpassResponse(
        json: String,
        originLat: Double,
        originLon: Double,
        perBucketLimit: Int = 6,
    ): Map<String, List<MapplsNearbyItem>> {
        val root = runCatching { MiniJson.parse(json) as? Map<*, *> }.getOrNull() ?: return emptyMap()
        val elements = root["elements"] as? List<*> ?: return emptyMap()
        val buckets = linkedMapOf<String, MutableList<MapplsNearbyItem>>(
            "towing" to mutableListOf(),
            "car service" to mutableListOf(),
            "petrol pump" to mutableListOf(),
            "tyre" to mutableListOf(),
            "hospital" to mutableListOf(),
            "pharmacy" to mutableListOf(),
            "police station" to mutableListOf(),
        )
        elements.forEach { entry ->
            val obj = entry as? Map<*, *> ?: return@forEach
            val tags = obj["tags"] as? Map<*, *> ?: return@forEach
            val amenity = tags.str("amenity")
            val shop = tags.str("shop")
            val classification: Pair<String, String>? = when {
                tags.str("emergency") == "roadside_assistance" || tags.str("service") == "towing" || tags.str("towing") == "yes" ->
                    "towing" to "Towing"
                shop == "tyres" || tags.str("service:vehicle:tyres") == "yes" ->
                    "tyre" to "Tyre shop"
                shop == "car_repair" || shop == "motorcycle_repair" || amenity == "car_repair" ->
                    "car service" to "Repair"
                amenity == "fuel" -> "petrol pump" to "Fuel"
                amenity == "police" -> "police station" to "Police"
                amenity == "pharmacy" -> "pharmacy" to "Pharmacy"
                amenity == "hospital" || amenity == "clinic" -> "hospital" to "Hospital"
                else -> null
            }
            val (bucketKey, categoryLabel) = classification ?: return@forEach
            val item = elementToItem(obj, tags, originLat, originLon, categoryLabel) ?: return@forEach
            buckets[bucketKey]?.add(item)
        }
        return buckets.mapValues { (_, list) ->
            list.distinctBy { it.name.lowercase(Locale.ROOT) }
                .sortedBy { it.distanceMeters ?: Long.MAX_VALUE }
                .take(perBucketLimit)
        }
    }

    private fun executeAcrossMirrors(
        lat: Double,
        lon: Double,
        keyword: String,
        categoryLabel: String,
        limit: Int,
        radiusMeters: Int,
    ): List<MapplsNearbyItem>? {
        val query = buildOverpassQuery(lat, lon, keyword, radiusMeters)
        val body = FormBody.Builder().add("data", query).build()
        var anySucceeded = false
        val startIdx = preferredMirrorIdx
        for (offset in mirrors.indices) {
            val idx = (startIdx + offset) % mirrors.size
            val url = mirrors[idx]
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .post(body)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "Overpass $url HTTP ${resp.code} for '$keyword'")
                        return@use
                    }
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isBlank()) return@use
                    val parsed = parseOverpassResponse(raw, lat, lon, categoryLabel, limit, keyword)
                    anySucceeded = true
                    preferredMirrorIdx = idx
                    Log.i(TAG, "Overpass('$keyword', ${radiusMeters}m) via $url -> ${parsed.size} items")
                    return parsed
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Overpass $url failed for '$keyword': ${e.message}")
            }
        }
        return if (anySucceeded) emptyList() else null
    }

    /** Builds a compact Overpass QL query tailored to WithFam's emergency/roadside categories. */
    internal fun buildOverpassQuery(
        lat: Double,
        lon: Double,
        keyword: String,
        radiusMeters: Int = 5_000,
    ): String {
        val around = String.format(Locale.US, "around:%d,%.5f,%.5f", radiusMeters, lat, lon)
        val kw = keyword.trim().lowercase(Locale.ROOT)
        val filters = when {
            kw.contains("tow") -> listOf(
                """nwr["emergency"="roadside_assistance"]($around);""",
                """nwr["service"="towing"]($around);""",
                """nwr["towing"="yes"]($around);""",
                """nwr["name"~"towing|tow truck|tow service|car tow|vehicle tow|breakdown|roadside assist",i]($around);""",
            )
            kw.contains("car service") || kw.contains("garage") || kw.contains("mechanic") || kw.contains("repair") -> listOf(
                """nwr["shop"~"^(car_repair|motorcycle_repair)$"]($around);""",
                """nwr["amenity"="car_repair"]($around);""",
            )
            kw.contains("petrol") || kw.contains("fuel") || kw.contains("gas") -> listOf(
                """nwr["amenity"="fuel"]($around);""",
            )
            kw.contains("tyre") || kw.contains("tire") || kw.contains("puncture") -> listOf(
                """nwr["shop"="tyres"]($around);""",
                """nwr["service:vehicle:tyres"="yes"]($around);""",
                """nwr["name"~"tyre|tire|puncture",i]($around);""",
            )
            kw.contains("hospital") || kw.contains("medical") || kw.contains("clinic") -> listOf(
                """nwr["amenity"~"^(hospital|clinic)$"]($around);""",
            )
            kw.contains("pharmacy") || kw.contains("chemist") -> listOf(
                """nwr["amenity"="pharmacy"]($around);""",
            )
            kw.contains("police") -> listOf(
                """nwr["amenity"="police"]($around);""",
            )
            else -> {
                val safe = kw.replace(Regex("[^a-z0-9 ]"), "").trim().take(32)
                if (safe.isEmpty()) listOf("""nwr["amenity"="hospital"]($around);""")
                else listOf(
                    """nwr["name"~"$safe",i]($around);""",
                    """nwr["amenity"~"$safe",i]($around);""",
                )
            }
        }
        return "[out:json][timeout:10];(${filters.joinToString("")});out center tags 24;"
    }

    private val towingNameRegex = Regex("""\b(towing|tow\s+truck|tow\s+service|car\s+tow|vehicle\s+tow|breakdown|roadside)\b""", RegexOption.IGNORE_CASE)

    /** Parses an Overpass JSON payload into nearest-first [MapplsNearbyItem] entries (pure Kotlin, JVM-testable). */
    internal fun parseOverpassResponse(
        json: String,
        originLat: Double,
        originLon: Double,
        categoryLabel: String,
        limit: Int = 5,
        keyword: String = categoryLabel,
    ): List<MapplsNearbyItem> {
        val isTowSearch = keyword.contains("tow", ignoreCase = true) || categoryLabel.equals("Towing", ignoreCase = true)
        val root = runCatching { MiniJson.parse(json) as? Map<*, *> }.getOrNull() ?: return emptyList()
        val elements = root["elements"] as? List<*> ?: return emptyList()
        return elements.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val tags = obj["tags"] as? Map<*, *> ?: emptyMap<String, Any?>()
            val item = elementToItem(obj, tags, originLat, originLon, categoryLabel) ?: return@mapNotNull null
            if (isTowSearch) {
                val hasTowTag = tags.str("emergency") == "roadside_assistance" ||
                    tags.str("service") == "towing" ||
                    tags.str("towing") == "yes"
                if (!hasTowTag && !towingNameRegex.containsMatchIn(item.name)) return@mapNotNull null
            }
            item
        }
            .distinctBy { it.name.lowercase(Locale.ROOT) }
            .sortedBy { it.distanceMeters ?: Long.MAX_VALUE }
            .take(limit)
    }

    private fun elementToItem(
        obj: Map<*, *>,
        tags: Map<*, *>,
        originLat: Double,
        originLon: Double,
        categoryLabel: String,
    ): MapplsNearbyItem? {
        val center = obj["center"] as? Map<*, *>
        val rLat = (obj["lat"] as? Number)?.toDouble() ?: (center?.get("lat") as? Number)?.toDouble()
            ?: return null
        val rLon = (obj["lon"] as? Number)?.toDouble() ?: (center?.get("lon") as? Number)?.toDouble()
            ?: return null

        val brand = tags.str("brand")
        val name = tags.str("name")
            ?: tags.str("name:en")
            ?: brand?.let { "$it $categoryLabel" }
            ?: tags.str("operator")?.let { "$it $categoryLabel" }
            ?: return null

        val address = listOfNotNull(
            tags.str("addr:housename"),
            tags.str("addr:street"),
            tags.str("addr:suburb") ?: tags.str("addr:neighbourhood"),
            tags.str("addr:city") ?: tags.str("addr:district"),
        ).distinct().joinToString(", ")

        val rawPhone = tags.str("phone")
            ?: tags.str("contact:phone")
            ?: tags.str("contact:mobile")
            ?: tags.str("emergency:phone")
        val cleanPhone = rawPhone
            ?.split(',', ';', '/')
            ?.firstOrNull { it.any(Char::isDigit) }
            ?.replace(Regex("[^0-9+]"), "")
            ?.takeIf { it.length >= 7 }

        val dist = ArrivalEngine.haversineMeters(originLat, originLon, rLat, rLon).toLong()
        return MapplsNearbyItem(
            name = name,
            address = address,
            lat = rLat,
            lon = rLon,
            distanceMeters = dist,
            mapplsPin = null,
            categoryLabel = categoryLabel,
            phone = cleanPhone,
            hours = tags.str("opening_hours"),
        )
    }

    private fun Map<*, *>.str(key: String): String? =
        (this[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }

    /** Minimal dependency-free JSON parser so unit tests run cleanly on the JVM without Android stubs. */
    private class MiniJson(private val src: String) {
        private var pos = 0

        companion object {
            fun parse(input: String): Any? = MiniJson(input).let { parser ->
                parser.skipWs()
                parser.readValue()
            }
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun readValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> readNumber()
            }
        }

        private fun readObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++ // '{'
            skipWs()
            if (pos < src.length && src[pos] == '}') { pos++; return map }
            while (pos < src.length) {
                skipWs()
                val key = readString()
                skipWs()
                if (pos >= src.length || src[pos] != ':') error("Expected ':'")
                pos++
                val value = readValue()
                map[key] = value
                skipWs()
                if (pos >= src.length) break
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> error("Expected ',' or '}'")
                }
            }
            return map
        }

        private fun readArray(): List<Any?> {
            val list = ArrayList<Any?>()
            pos++ // '['
            skipWs()
            if (pos < src.length && src[pos] == ']') { pos++; return list }
            while (pos < src.length) {
                list.add(readValue())
                skipWs()
                if (pos >= src.length) break
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> error("Expected ',' or ']'")
                }
            }
            return list
        }

        private fun readString(): String {
            if (pos >= src.length || src[pos] != '"') error("Expected '\"'")
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                if (ch == '"') return sb.toString()
                if (ch == '\\' && pos < src.length) {
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (pos + 4 <= src.length) {
                            val code = src.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            error("Unterminated string")
        }

        private fun readLiteral(token: String, value: Any?): Any? {
            if (!src.startsWith(token, pos)) error("Expected $token")
            pos += token.length
            return value
        }

        private fun readNumber(): Number {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            while (pos < src.length && src[pos].isDigit()) pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            val raw = src.substring(start, pos)
            return if (isFloat) raw.toDouble() else raw.toLong()
        }
    }
}
