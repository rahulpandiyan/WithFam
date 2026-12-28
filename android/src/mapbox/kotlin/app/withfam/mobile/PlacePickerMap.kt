package app.withfam.mobile

import app.withfam.mobile.ui.WithFamTheme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.MapView
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.generated.fillLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.plugin.animation.MapAnimationOptions.Companion.mapAnimationOptions
import com.mapbox.maps.plugin.animation.flyTo
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.scalebar.scalebar

private const val PICKER_RADIUS_SRC = "wf-picker-radius-src"
private const val PICKER_RADIUS_FILL = "wf-picker-radius-fill"
private const val PICKER_RADIUS_LINE = "wf-picker-radius-line"

@Composable
fun PlacePickerMap(
    initialLat: Double,
    initialLon: Double,
    radiusMeters: Double,
    recenterTrigger: Int,
    recenterLat: Double,
    recenterLon: Double,
    onCenterChanged: (lat: Double, lon: Double, dragging: Boolean) -> Unit,
    onAvailable: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val dark = WithFamTheme.isDark
    val latestCallback by rememberUpdatedState(onCenterChanged)

    var styleRef by remember { mutableStateOf<Style?>(null) }
    var ringLat by remember { mutableDoubleStateOf(initialLat) }
    var ringLon by remember { mutableDoubleStateOf(initialLon) }

    val mapView = remember {
        MapView(context).apply {
            compass.enabled = false
            scalebar.enabled = false
            mapboxMap.setCamera(
                CameraOptions.Builder()
                    .center(Point.fromLngLat(initialLon, initialLat))
                    .zoom(16.0)
                    .pitch(0.0)
                    .build()
            )
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        val moveListener = object : OnMoveListener {
            override fun onMoveBegin(detector: MoveGestureDetector) {
                val c = mapView.mapboxMap.cameraState.center
                ringLat = c.latitude(); ringLon = c.longitude()
                latestCallback(c.latitude(), c.longitude(), true)
            }
            override fun onMove(detector: MoveGestureDetector): Boolean {
                val c = mapView.mapboxMap.cameraState.center
                ringLat = c.latitude(); ringLon = c.longitude()
                return false
            }
            override fun onMoveEnd(detector: MoveGestureDetector) {
                val c = mapView.mapboxMap.cameraState.center
                ringLat = c.latitude(); ringLon = c.longitude()
                onAvailable(true)
                latestCallback(c.latitude(), c.longitude(), false)
            }
        }
        mapView.gestures.addOnMoveListener(moveListener)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            mapView.gestures.removeOnMoveListener(moveListener)
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView, dark) {
        mapView.mapboxMap.loadStyle(if (dark) Style.DARK else Style.MAPBOX_STREETS) { style ->
            style.addSource(geoJsonSource(PICKER_RADIUS_SRC) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })
            style.addLayer(fillLayer(PICKER_RADIUS_FILL, PICKER_RADIUS_SRC) {
                fillColor(if (dark) "rgba(255,89,106,0.20)" else "rgba(255,89,106,0.16)")
                fillAntialias(true)
            })
            style.addLayer(lineLayer(PICKER_RADIUS_LINE, PICKER_RADIUS_SRC) {
                lineColor("#FF596A"); lineWidth(2.0); lineOpacity(0.75)
            })
            styleRef = style
            onAvailable(true)
        }
    }

    LaunchedEffect(styleRef, ringLat, ringLon, radiusMeters) {
        val style = styleRef ?: return@LaunchedEffect
        val ring = accuracyRingCoords(ringLat, ringLon, radiusMeters, sides = 72)
            .map { (lon, lat) -> Point.fromLngLat(lon, lat) }
        style.getSourceAs<GeoJsonSource>(PICKER_RADIUS_SRC)?.featureCollection(
            FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)))))
        )
    }

    LaunchedEffect(recenterTrigger) {
        if (recenterTrigger == 0) return@LaunchedEffect
        mapView.mapboxMap.flyTo(
            CameraOptions.Builder().center(Point.fromLngLat(recenterLon, recenterLat)).zoom(16.0).pitch(0.0).build(),
            mapAnimationOptions { duration(450) },
        )
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}
