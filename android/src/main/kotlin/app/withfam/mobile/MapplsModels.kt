package app.withfam.mobile

data class MapplsSearchItem(
    val title: String,
    val subtitle: String,
    val lat: Double?,
    val lon: Double?,
    val mapplsPin: String?,
)

data class MapplsRevGeoResult(
    val formattedAddress: String,
    val shortArea: String?,
    val mapplsPin: String?,
)

data class MapplsNearbyItem(
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val distanceMeters: Long?,
    val mapplsPin: String?,
    val categoryLabel: String,
    val phone: String? = null,
    val hours: String? = null,
)

data class MatrixEtaResult(
    val durationSec: Double,
    val distanceMeters: Double,
)

data class RoutePoiItem(
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val distanceMeters: Int?,
    val mapplsPin: String?,
    val categoryLabel: String,
)
