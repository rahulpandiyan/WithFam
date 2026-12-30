package app.withfam.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.withfam.mobile.ui.WithFamTheme
import com.mappls.sdk.geojson.Feature
import com.mappls.sdk.geojson.FeatureCollection
import com.mappls.sdk.geojson.LineString
import com.mappls.sdk.geojson.Point
import com.mappls.sdk.maps.MapView
import com.mappls.sdk.maps.Mappls
import com.mappls.sdk.maps.MapplsMap
import com.mappls.sdk.maps.Style
import com.mappls.sdk.maps.camera.CameraUpdateFactory
import com.mappls.sdk.maps.geometry.LatLng
import com.mappls.sdk.maps.geometry.LatLngBounds
import com.mappls.sdk.maps.style.layers.LineLayer
import com.mappls.sdk.maps.style.layers.Property
import com.mappls.sdk.maps.style.layers.PropertyFactory.*
import com.mappls.sdk.maps.style.layers.SymbolLayer
import com.mappls.sdk.maps.style.sources.GeoJsonSource
import kotlin.math.abs

private const val TRIP_ROUTE_SRC = "wf-trip-route-src"
private const val TRIP_ROUTE_CASING = "wf-trip-route-casing"
private const val TRIP_ROUTE_LINE = "wf-trip-route-line"
private const val TRIP_START_SRC = "wf-trip-start-src"
private const val TRIP_END_SRC = "wf-trip-end-src"
private const val TRIP_START_LAYER = "wf-trip-start-layer"
private const val TRIP_END_LAYER = "wf-trip-end-layer"
private const val TRIP_START_ICON = "wf-trip-start-icon"
private const val TRIP_END_ICON = "wf-trip-end-icon"

/**
 * Compact interactive Mappls map that highlights a completed trip's route
 * with 3D place icon markers at start/end and auto-fitted camera bounds.
 */
@Composable
fun TripRouteMap(
    points: List<Pair<Double, Double>>,
    startLabel: String? = null,
    endLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val dark = WithFamTheme.isDark
    val density = LocalDensity.current.density
    val wfColors = WithFamTheme.colors

    remember(context) {
        com.mappls.sdk.services.account.MapplsApiManager.getInstance().init(context.applicationContext)
        Mappls.getInstance(context.applicationContext)
        true
    }

    var mapRef by remember { mutableStateOf<MapplsMap?>(null) }
    var styleRef by remember { mutableStateOf<Style?>(null) }

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            getMapAsync(object : com.mappls.sdk.maps.OnMapReadyCallback {
                override fun onMapReady(map: MapplsMap) {
                    mapRef = map
                    map.uiSettings?.isLogoEnabled = true
                    map.uiSettings?.isAttributionEnabled = true
                    map.uiSettings?.logoGravity = android.view.Gravity.BOTTOM or android.view.Gravity.START
                    val marginPx = (10f * density).toInt()
                    map.uiSettings?.setLogoMargins(marginPx, 0, 0, marginPx)
                    map.uiSettings?.isCompassEnabled = false
                    map.uiSettings?.isRotateGesturesEnabled = false
                    map.uiSettings?.isTiltGesturesEnabled = false
                    map.setMapplsStyle("standard_day", Style.OnStyleLoaded { style ->
                        styleRef = style
                        ensureTripLayers(context, style, dark, startLabel, endLabel, density)
                        updateTripRoute(style, points)
                        fitTripCamera(map, points, density)
                    })
                }

                override fun onMapError(code: Int, message: String?) = Unit
            })
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(styleRef, points, dark, startLabel, endLabel) {
        val style = styleRef ?: return@LaunchedEffect
        ensureTripLayers(context, style, dark, startLabel, endLabel, density)
        updateTripRoute(style, points)
        mapRef?.let { fitTripCamera(it, points, density) }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp)),
    ) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
        )
        val badgeText = when {
            !startLabel.isNullOrBlank() && !endLabel.isNullOrBlank() -> "$startLabel → $endLabel"
            !startLabel.isNullOrBlank() -> startLabel
            !endLabel.isNullOrBlank() -> endLabel
            else -> null
        }
        if (badgeText != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
                shape = CircleShape,
                color = wfColors.glassSurface,
                border = BorderStroke(1.dp, wfColors.glassBorder),
                shadowElevation = 2.dp,
            ) {
                Text(
                    badgeText,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun makePlaceMarkerBitmap(
    context: Context,
    drawableRes: Int,
    ringColor: Int,
    density: Float,
): Bitmap {
    val sizePx = (40f * density).toInt().coerceAtLeast(64)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = sizePx / 2f
    val cy = sizePx / 2f
    val r = sizePx / 2f - (2f * density)

    // Soft shadow circle.
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33000000
    }
    canvas.drawCircle(cx, cy + 1.5f * density, r, shadow)

    // Colored outer ring + white badge background.
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ringColor }
    canvas.drawCircle(cx, cy, r, ring)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    canvas.drawCircle(cx, cy, r - 2.5f * density, fill)

    // Draw the 3D place icon centered inside the circle.
    ContextCompat.getDrawable(context, drawableRes)?.let { d ->
        val pad = (sizePx * 0.19f).toInt()
        d.setBounds(pad, pad, sizePx - pad, sizePx - pad)
        d.draw(canvas)
    }
    return bmp
}

private fun ensureTripLayers(
    context: Context,
    style: Style,
    dark: Boolean,
    startLabel: String?,
    endLabel: String?,
    density: Float,
) {
    style.addImage(
        TRIP_START_ICON,
        makePlaceMarkerBitmap(context, placeArt(startLabel.orEmpty()), 0xFF150B14.toInt(), density),
    )
    style.addImage(
        TRIP_END_ICON,
        makePlaceMarkerBitmap(context, placeArt(endLabel.orEmpty()), 0xFF16A34A.toInt(), density),
    )
    if (style.getSource(TRIP_ROUTE_SRC) == null) style.addSource(GeoJsonSource(TRIP_ROUTE_SRC))
    if (style.getSource(TRIP_START_SRC) == null) style.addSource(GeoJsonSource(TRIP_START_SRC))
    if (style.getSource(TRIP_END_SRC) == null) style.addSource(GeoJsonSource(TRIP_END_SRC))
    if (style.getLayer(TRIP_ROUTE_CASING) == null) {
        style.addLayer(
            LineLayer(TRIP_ROUTE_CASING, TRIP_ROUTE_SRC).withProperties(
                lineColor(if (dark) "#1F1220" else "#FFFFFF"),
                lineWidth(9f),
                lineCap(Property.LINE_CAP_ROUND),
                lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
    }
    if (style.getLayer(TRIP_ROUTE_LINE) == null) {
        style.addLayer(
            LineLayer(TRIP_ROUTE_LINE, TRIP_ROUTE_SRC).withProperties(
                lineColor("#FF596A"),
                lineWidth(5.5f),
                lineCap(Property.LINE_CAP_ROUND),
                lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
    }
    if (style.getLayer(TRIP_START_LAYER) == null) {
        style.addLayer(
            SymbolLayer(TRIP_START_LAYER, TRIP_START_SRC).withProperties(
                iconImage(TRIP_START_ICON),
                iconSize(1f),
                iconAllowOverlap(true),
                iconIgnorePlacement(true),
            ),
        )
    }
    if (style.getLayer(TRIP_END_LAYER) == null) {
        style.addLayer(
            SymbolLayer(TRIP_END_LAYER, TRIP_END_SRC).withProperties(
                iconImage(TRIP_END_ICON),
                iconSize(1f),
                iconAllowOverlap(true),
                iconIgnorePlacement(true),
            ),
        )
    }
}

private fun updateTripRoute(style: Style, points: List<Pair<Double, Double>>) {
    val routeSrc = style.getSourceAs<GeoJsonSource>(TRIP_ROUTE_SRC)
    val startSrc = style.getSourceAs<GeoJsonSource>(TRIP_START_SRC)
    val endSrc = style.getSourceAs<GeoJsonSource>(TRIP_END_SRC)
    if (points.isEmpty()) {
        routeSrc?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        startSrc?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        endSrc?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        return
    }
    val geoPoints = points.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
    if (geoPoints.size >= 2) {
        routeSrc?.setGeoJson(FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(geoPoints))))
    } else {
        routeSrc?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
    }
    startSrc?.setGeoJson(FeatureCollection.fromFeature(Feature.fromGeometry(geoPoints.first())))
    endSrc?.setGeoJson(
        if (geoPoints.size >= 2) FeatureCollection.fromFeature(Feature.fromGeometry(geoPoints.last()))
        else FeatureCollection.fromFeatures(emptyList()),
    )
}

@Suppress("DEPRECATION")
private fun fitTripCamera(map: MapplsMap, points: List<Pair<Double, Double>>, density: Float) {
    if (points.isEmpty()) return
    runCatching { map.setPadding(0, 0, 0, 0) }
    val first = points.first()
    val hasDistinct = points.any { abs(it.first - first.first) > 0.0002 || abs(it.second - first.second) > 0.0002 }
    if (!hasDistinct) {
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.first, first.second), 15.5))
        return
    }
    val bounds = LatLngBounds.Builder().apply {
        points.forEach { (lat, lon) -> include(LatLng(lat, lon)) }
    }.build()
    val padPx = (56f * density).toInt()
    map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, padPx))
}
