package app.withfam.mobile

internal suspend fun mapplsAutosuggest(query: String, biasLat: Double?, biasLon: Double?): List<MapplsSearchItem> = emptyList()
internal suspend fun mapplsPlaceDetail(mapplsPin: String): MapplsSearchItem? = null
internal suspend fun mapplsReverseGeocode(lat: Double, lon: Double): MapplsRevGeoResult? = null
internal suspend fun mapplsNearby(
    lat: Double,
    lon: Double,
    keyword: String,
    categoryLabel: String = keyword,
    limit: Int = 5,
): List<MapplsNearbyItem> = emptyList()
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
