package app.withfam.mobile

import android.content.Context

// Use the shared Android geocoder fallback for this provider.
internal fun providerSuggestions(context: Context, lat: Double, lon: Double): List<PlaceCandidate> = emptyList()

internal fun providerSearch(
    context: Context, query: String, lat: Double?, lon: Double?, submitted: Boolean,
): List<PlaceCandidate> = emptyList()

internal fun initPlaceServices(context: Context) = Unit
