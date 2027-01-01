package app.withfam.mobile

import android.content.Context
import com.mappls.sdk.services.api.autosuggest.MapplsAutoSuggest
import com.mappls.sdk.services.api.autosuggest.MapplsAutosuggestManager
import com.mappls.sdk.services.api.textsearch.MapplsTextSearch
import com.mappls.sdk.services.api.textsearch.MapplsTextSearchManager
import com.mappls.sdk.services.api.nearby.MapplsNearby
import com.mappls.sdk.services.api.nearby.MapplsNearbyManager

internal fun providerSuggestions(context: Context, lat: Double, lon: Double): List<PlaceCandidate> {
    return try {
        com.mappls.sdk.services.account.MapplsApiManager.getInstance().init(context.applicationContext)
        val request = MapplsNearby.builder().setLocation(lat,lon)
            .keyword("park;school;hospital;shopping mall").radius(5000).build()
        val data = MapplsNearbyManager.newInstance(request).executeCall().response
        data?.suggestedLocations.orEmpty().mapNotNull {
            val name = it.placeName?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val x = it.latitude ?: return@mapNotNull null
            val y = it.longitude ?: return@mapNotNull null
            if (ArrivalEngine.haversineMeters(lat,lon,x,y) > 5000) return@mapNotNull null
            PlaceCandidate(name,it.placeAddress.orEmpty(),x,y)
        }.distinctBy { it.title.lowercase() }.take(6)
    } catch (_: Exception) { emptyList() }
}

internal fun providerSearch(
    context: Context, query: String, lat: Double?, lon: Double?, submitted: Boolean,
): List<PlaceCandidate> {
    try {
        com.mappls.sdk.services.account.MapplsApiManager.getInstance().init(context.applicationContext)
        val result = if (submitted) {
            val builder = MapplsTextSearch.builder().query(query)
            if (lat != null && lon != null) builder.setLocation(lat, lon)
            MapplsTextSearchManager.newInstance(builder.build()).executeCall()
        } else {
            val builder = MapplsAutoSuggest.builder().query(query)
            if (lat != null && lon != null) builder.setLocation(lat, lon)
            MapplsAutosuggestManager.newInstance(builder.build()).executeCall()
        }
        val locations = result.response?.suggestedLocations.orEmpty()
        val places = locations.mapNotNull { item ->
            val name = item.placeName?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            var x = item.latitude ?: item.entryLatitude
            var y = item.longitude ?: item.entryLongitude
            // Mappls Autosuggest often returns an eLoc/mapplsPin without coordinates — resolve via Place Detail.
            if ((x == null || y == null || (x == 0.0 && y == 0.0)) && !item.mapplsPin.isNullOrBlank()) {
                val detail = try {
                    com.mappls.sdk.services.api.placedetail.MapplsPlaceDetailManager.newInstance(
                        com.mappls.sdk.services.api.placedetail.MapplsPlaceDetail.builder().mapplsPin(item.mapplsPin).build()
                    ).executeCall().response
                } catch (_: Throwable) { null }
                x = detail?.latitude
                y = detail?.longitude
            }
            if (x == null || y == null || x !in -90.0..90.0 || y !in -180.0..180.0 || (x == 0.0 && y == 0.0)) return@mapNotNull null
            PlaceCandidate(name, cleanPlaceAddress(item.placeAddress.orEmpty()), x, y)
        }.distinctBy { Triple(it.title.lowercase(),it.lat,it.lon) }
        if (BuildConfig.DEBUG) android.util.Log.d("PlaceSearch", "text=$submitted status=${result.responseCode} results=${locations.size} usable=${places.size}")
        return places
    } catch (e: Exception) {
        if (BuildConfig.DEBUG) android.util.Log.d("PlaceSearch", e.javaClass.simpleName)
        return emptyList()
    }
}

internal fun initPlaceServices(context: Context) {
    com.mappls.sdk.services.account.MapplsApiManager.getInstance().init(context.applicationContext)
}
