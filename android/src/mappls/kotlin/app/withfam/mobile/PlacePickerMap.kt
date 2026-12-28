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
import com.mappls.sdk.geojson.Feature
import com.mappls.sdk.geojson.FeatureCollection
import com.mappls.sdk.geojson.Point
import com.mappls.sdk.geojson.Polygon
import com.mappls.sdk.maps.MapView
import com.mappls.sdk.maps.Mappls
import com.mappls.sdk.maps.MapplsMap
import com.mappls.sdk.maps.Style
import com.mappls.sdk.maps.camera.CameraPosition
import com.mappls.sdk.maps.camera.CameraUpdateFactory
import com.mappls.sdk.maps.geometry.LatLng
import com.mappls.sdk.maps.style.layers.FillLayer
import com.mappls.sdk.maps.style.layers.LineLayer
import com.mappls.sdk.maps.style.layers.Property
import com.mappls.sdk.maps.style.layers.PropertyFactory.*
import com.mappls.sdk.maps.style.sources.GeoJsonSource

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

    var mapRef by remember { mutableStateOf<MapplsMap?>(null) }
    var styleRef by remember { mutableStateOf<Style?>(null) }
    var ringLat by remember { mutableDoubleStateOf(initialLat) }
    var ringLon by remember { mutableDoubleStateOf(initialLon) }

    remember(context) {
        com.mappls.sdk.services.account.MapplsApiManager.getInstance().init(context.applicationContext)
        Mappls.getInstance(context.applicationContext)
        true
    }

    val mapView = remember {
        MapView(context).apply { onCreate(null) }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.onPause() }
            runCatching { mapView.onStop() }
            runCatching { mapView.onDestroy() }
        }
    }

    LaunchedEffect(styleRef, ringLat, ringLon, radiusMeters) {
        val style = styleRef ?: return@LaunchedEffect
        runCatching {
            if (!style.isFullyLoaded) return@LaunchedEffect
            val ring = accuracyRingCoords(ringLat, ringLon, radiusMeters, sides = 72)
                .map { (lon, lat) -> Point.fromLngLat(lon, lat) }
            val fc = FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)))))
            (style.getSource(PICKER_RADIUS_SRC) as? GeoJsonSource)?.setGeoJson(fc)
        }
    }

    LaunchedEffect(mapRef, recenterTrigger) {
        val map = mapRef ?: return@LaunchedEffect
        if (recenterTrigger == 0) return@LaunchedEffect
        map.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(recenterLat, recenterLon)).zoom(16.0).tilt(0.0).build()
            ),
            450,
        )
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            if (mapRef == null) {
                view.getMapAsync(object : com.mappls.sdk.maps.OnMapReadyCallback {
                    override fun onMapReady(map: MapplsMap) {
                        map.uiSettings?.isCompassEnabled = false
                        map.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(initialLat, initialLon))
                            .zoom(16.0)
                            .tilt(0.0)
                            .build()
                        map.addOnCameraMoveStartedListener {
                            val t = map.cameraPosition.target ?: return@addOnCameraMoveStartedListener
                            ringLat = t.latitude
                            ringLon = t.longitude
                            latestCallback(t.latitude, t.longitude, true)
                        }
                        map.addOnCameraMoveListener {
                            val t = map.cameraPosition.target ?: return@addOnCameraMoveListener
                            ringLat = t.latitude
                            ringLon = t.longitude
                        }
                        map.addOnCameraIdleListener {
                            val t = map.cameraPosition.target ?: return@addOnCameraIdleListener
                            ringLat = t.latitude
                            ringLon = t.longitude
                            latestCallback(t.latitude, t.longitude, false)
                        }
                        val attach: (Style) -> Unit = { style ->
                            runCatching {
                                if (style.getSource(PICKER_RADIUS_SRC) == null) {
                                    style.addSource(GeoJsonSource(PICKER_RADIUS_SRC))
                                    style.addLayer(
                                        FillLayer(PICKER_RADIUS_FILL, PICKER_RADIUS_SRC).withProperties(
                                            fillColor(if (dark) "rgba(255,89,106,0.20)" else "rgba(255,89,106,0.16)"),
                                            fillAntialias(true),
                                        )
                                    )
                                    style.addLayer(
                                        LineLayer(PICKER_RADIUS_LINE, PICKER_RADIUS_SRC).withProperties(
                                            lineColor("#FF596A"),
                                            lineWidth(2.0f),
                                            lineOpacity(0.75f),
                                            lineJoin(Property.LINE_JOIN_ROUND),
                                            lineCap(Property.LINE_CAP_ROUND),
                                        )
                                    )
                                }
                                styleRef = style
                                onAvailable(true)
                            }
                        }
                        map.getStyle { s ->
                            if (runCatching { s.isFullyLoaded }.getOrDefault(false)) attach(s)
                            else map.setMapplsStyle(if (dark) "standard_night" else "standard_day", Style.OnStyleLoaded { loaded -> attach(loaded) })
                        }
                        mapRef = map
                    }

                    override fun onMapError(code: Int, message: String?) { onAvailable(false) }
                })
            }
        },
    )
}
