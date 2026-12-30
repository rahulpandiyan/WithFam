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
import app.withfam.mobile.ui.WithFamTheme
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapView
import com.mapbox.maps.MapboxMap
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.image.addImage
import com.mapbox.maps.extension.style.image.image
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.generated.symbolLayer
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.logo.logo
import com.mapbox.maps.plugin.scalebar.scalebar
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
 * Compact interactive Mapbox map highlighting a completed trip's route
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
    val dark = WithFamTheme.isDark
    val density = LocalDensity.current.density
    val wfColors = WithFamTheme.colors
    val styleUri = if (dark) Style.DARK else Style.MAPBOX_STREETS
    var mapboxMapRef by remember { mutableStateOf<MapboxMap?>(null) }

    val mapView = remember {
        MapView(context).apply {
            compass.enabled = false
            scalebar.enabled = false
            logo.enabled = true
            mapboxMapRef = mapboxMap
            mapboxMap.loadStyle(styleUri) { style ->
                ensureMapboxTripLayers(context, style, dark, startLabel, endLabel, density)
                updateMapboxTripRoute(style, points)
                fitMapboxTripCamera(mapboxMap, points)
            }
        }
    }

    LaunchedEffect(points, styleUri, startLabel, endLabel) {
        val map = mapboxMapRef ?: return@LaunchedEffect
        map.getStyle { style ->
            ensureMapboxTripLayers(context, style, dark, startLabel, endLabel, density)
            updateMapboxTripRoute(style, points)
            fitMapboxTripCamera(map, points)
        }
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

private fun makeMapboxPlaceMarkerBitmap(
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
    canvas.drawCircle(cx, cy + 1.5f * density, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 })
    canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ringColor })
    canvas.drawCircle(cx, cy, r - 2.5f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
    ContextCompat.getDrawable(context, drawableRes)?.let { d ->
        val pad = (sizePx * 0.19f).toInt()
        d.setBounds(pad, pad, sizePx - pad, sizePx - pad)
        d.draw(canvas)
    }
    return bmp
}

private fun ensureMapboxTripLayers(
    context: Context,
    style: Style,
    dark: Boolean,
    startLabel: String?,
    endLabel: String?,
    density: Float,
) {
    style.addImage(image(TRIP_START_ICON) { bitmap(makeMapboxPlaceMarkerBitmap(context, placeArt(startLabel.orEmpty()), 0xFF150B14.toInt(), density)) })
    style.addImage(image(TRIP_END_ICON) { bitmap(makeMapboxPlaceMarkerBitmap(context, placeArt(endLabel.orEmpty()), 0xFF16A34A.toInt(), density)) })
    if (!style.styleSourceExists(TRIP_ROUTE_SRC)) style.addSource(geoJsonSource(TRIP_ROUTE_SRC) {})
    if (!style.styleSourceExists(TRIP_START_SRC)) style.addSource(geoJsonSource(TRIP_START_SRC) {})
    if (!style.styleSourceExists(TRIP_END_SRC)) style.addSource(geoJsonSource(TRIP_END_SRC) {})
    if (!style.styleLayerExists(TRIP_ROUTE_CASING)) {
        style.addLayer(
            lineLayer(TRIP_ROUTE_CASING, TRIP_ROUTE_SRC) {
                lineColor(if (dark) "#1F1220" else "#FFFFFF")
                lineWidth(9.0)
                lineCap(LineCap.ROUND)
                lineJoin(LineJoin.ROUND)
            },
        )
    }
    if (!style.styleLayerExists(TRIP_ROUTE_LINE)) {
        style.addLayer(
            lineLayer(TRIP_ROUTE_LINE, TRIP_ROUTE_SRC) {
                lineColor("#FF596A")
                lineWidth(5.5)
                lineCap(LineCap.ROUND)
                lineJoin(LineJoin.ROUND)
            },
        )
    }
    if (!style.styleLayerExists(TRIP_START_LAYER)) {
        style.addLayer(
            symbolLayer(TRIP_START_LAYER, TRIP_START_SRC) {
                iconImage(TRIP_START_ICON)
                iconAllowOverlap(true)
                iconIgnorePlacement(true)
            },
        )
    }
    if (!style.styleLayerExists(TRIP_END_LAYER)) {
        style.addLayer(
            symbolLayer(TRIP_END_LAYER, TRIP_END_SRC) {
                iconImage(TRIP_END_ICON)
                iconAllowOverlap(true)
                iconIgnorePlacement(true)
            },
        )
    }
}

private fun updateMapboxTripRoute(style: Style, points: List<Pair<Double, Double>>) {
    val routeSrc = style.getSourceAs<GeoJsonSource>(TRIP_ROUTE_SRC)
    val startSrc = style.getSourceAs<GeoJsonSource>(TRIP_START_SRC)
    val endSrc = style.getSourceAs<GeoJsonSource>(TRIP_END_SRC)
    if (points.isEmpty()) {
        routeSrc?.featureCollection(FeatureCollection.fromFeatures(emptyList()))
        startSrc?.featureCollection(FeatureCollection.fromFeatures(emptyList()))
        endSrc?.featureCollection(FeatureCollection.fromFeatures(emptyList()))
        return
    }
    val geoPoints = points.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
    routeSrc?.featureCollection(
        if (geoPoints.size >= 2) FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(geoPoints)))
        else FeatureCollection.fromFeatures(emptyList()),
    )
    startSrc?.featureCollection(FeatureCollection.fromFeature(Feature.fromGeometry(geoPoints.first())))
    endSrc?.featureCollection(
        if (geoPoints.size >= 2) FeatureCollection.fromFeature(Feature.fromGeometry(geoPoints.last()))
        else FeatureCollection.fromFeatures(emptyList()),
    )
}

@Suppress("DEPRECATION")
private fun fitMapboxTripCamera(map: MapboxMap, points: List<Pair<Double, Double>>) {
    if (points.isEmpty()) return
    val first = points.first()
    val hasDistinct = points.any { abs(it.first - first.first) > 0.0002 || abs(it.second - first.second) > 0.0002 }
    if (!hasDistinct) {
        map.setCamera(CameraOptions.Builder().center(Point.fromLngLat(first.second, first.first)).zoom(15.0).build())
        return
    }
    val coords = points.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
    val options = map.cameraForCoordinates(coords, EdgeInsets(120.0, 95.0, 120.0, 95.0))
    map.setCamera(options)
}
