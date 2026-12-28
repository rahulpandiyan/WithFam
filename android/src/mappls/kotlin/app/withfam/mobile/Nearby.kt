package app.withfam.mobile

import android.content.Context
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
