package app.withfam.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.Manrope
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapView
import com.mapbox.maps.MapboxMap
import com.mapbox.maps.RenderedQueryGeometry
import com.mapbox.maps.RenderedQueryOptions
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.expressions.dsl.generated.match
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.generated.fillLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.generated.symbolLayer
import com.mapbox.maps.extension.style.layers.properties.generated.IconAnchor
import com.mapbox.maps.extension.style.layers.properties.generated.IconPitchAlignment
import com.mapbox.maps.extension.style.layers.properties.generated.IconRotationAlignment
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.plugin.animation.MapAnimationOptions.Companion.mapAnimationOptions
import com.mapbox.maps.plugin.animation.flyTo
import com.mapbox.maps.plugin.attribution.attribution
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.gestures.OnMapClickListener
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.logo.logo
import com.mapbox.maps.plugin.scalebar.scalebar

private const val ACCURACY_SOURCE = "wf-accuracy-src"
private const val ACCURACY_FILL_LAYER = "wf-accuracy-fill"
private const val ACCURACY_LINE_LAYER = "wf-accuracy-line"
private const val HEADING_SOURCE = "wf-heading-src"
private const val HEADING_LAYER = "wf-heading-layer"
private const val PIN_SOURCE = "wf-pin-src"
private const val PIN_LAYER = "wf-pin-layer"

@Composable
fun FullScreenFamilyMap(
    state: FamilyMapState,
    follow: String,
    select: (String) -> Unit,
    topOverlayPadding: Dp,
    bottomOverlayPadding: Dp,
    showControls: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current.density
    val tokenConfigured = remember(context) { context.getString(R.string.mapbox_access_token).isNotBlank() }

    val fixes = state.pins
    val members = state.members
    val now = state.now
    val pins = fixes.map { key(it.subject) { movingPin(it) } }
    val deviceHeading = rememberDeviceHeading()
    var tilt3d by remember { mutableStateOf(false) }
    var mapReady by remember { mutableStateOf(false) }
    var styleRef by remember { mutableStateOf<Style?>(null) }
    val loadedIcons = remember { mutableStateMapOf<String, Boolean>() }
    val styleUri = if (dark) Style.DARK else Style.MAPBOX_STREETS

    val surfacePill = if (dark) Color(0xEC2C202E) else Color(0xF5FFFFFF)
    val pillText = if (dark) Color(0xFFFFF5F3) else Color(0xFF231725)
    val pillBorder = if (dark) Color(0x33FFFFFF) else Color(0x1C231725)
    val cardBg = if (dark) Color(0xFF17111D) else Color(0xFFFFF6F4)

    if (!tokenConfigured) {
        Box(modifier.fillMaxSize().background(cardBg), contentAlignment = Alignment.Center) {
            Text(
                "Add MAPBOX_ACCESS_TOKEN to local.properties and rebuild to show the map.",
                modifier = Modifier.padding(24.dp),
                color = pillText,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }

    val mapView = remember {
        MapView(context).apply {
            compass.enabled = false
            scalebar.enabled = false
            gestures.pitchEnabled = true
            gestures.rotateEnabled = true
            mapboxMap.setCamera(
                CameraOptions.Builder()
                    .center(Point.fromLngLat(77.5946, 12.9716))
                    .zoom(12.0)
                    .pitch(0.0)
                    .build()
            )
        }
    }
    val mapboxMap: MapboxMap = mapView.mapboxMap

    LaunchedEffect(bottomOverlayPadding, density) {
        val marginPx = (bottomOverlayPadding.value + 10f) * density
        mapView.logo.marginBottom = marginPx
        mapView.logo.marginLeft = 14f * density
        mapView.attribution.marginBottom = marginPx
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
            override fun onMoveBegin(detector: MoveGestureDetector) { select("") }
            override fun onMove(detector: MoveGestureDetector): Boolean = false
            override fun onMoveEnd(detector: MoveGestureDetector) {}
        }
        mapView.gestures.addOnMoveListener(moveListener)
        val clickListener = OnMapClickListener { point ->
            val screen = mapboxMap.pixelForCoordinate(point)
            mapboxMap.queryRenderedFeatures(
                RenderedQueryGeometry(screen),
                RenderedQueryOptions(listOf(PIN_LAYER), null),
            ) { result ->
                val hit = result.value?.firstOrNull()?.queriedFeature?.feature?.getStringProperty("id")
                if (hit != null) select(hit)
            }
            false
        }
        mapView.gestures.addOnMapClickListener(clickListener)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            mapView.gestures.removeOnMapClickListener(clickListener)
            mapView.gestures.removeOnMoveListener(moveListener)
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView, styleUri) {
        mapboxMap.loadStyle(styleUri) { style ->
            installOverlayLayers(style, dark)
            loadedIcons.clear()
            styleRef = style
            mapReady = true
        }
    }

    LaunchedEffect(styleRef, fixes, now, dark) {
        val style = styleRef ?: return@LaunchedEffect
        val ringFeatures = fixes.map { pin ->
            val stale = now - pin.time.toEpochMilli() > 120000
            val kind = if (stale) "stale" else if (pin.subject == "self") "self" else "family"
            val ring = accuracyRingCoords(pin.lat, pin.lon, displayRingRadiusMeters(pin.accuracy, pin.subject == "self"))
                .map { (lon, lat) -> Point.fromLngLat(lon, lat) }
            Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply {
                addStringProperty("kind", kind)
            }
        }
        style.getSourceAs<GeoJsonSource>(ACCURACY_SOURCE)?.featureCollection(
            FeatureCollection.fromFeatures(ringFeatures)
        )
    }

    LaunchedEffect(styleRef, pins, members, now, dark, deviceHeading) {
        val style = styleRef ?: return@LaunchedEffect
        val bold = runCatching { ResourcesCompat.getFont(context, R.font.manrope_bold) }.getOrNull()
        val regular = runCatching { ResourcesCompat.getFont(context, R.font.manrope_regular) }.getOrNull()
        val pinFeatures = mutableListOf<Feature>()
        val headingFeatures = mutableListOf<Feature>()

        pins.forEach { pin ->
            val person = members.find { it.id == pin.subject } ?: return@forEach
            val stale = now - pin.time.toEpochMilli() > 120000
            val photoHash = person.photo?.toBytes()?.contentHashCode() ?: 0
            val battBucket = if (pin.subject == "self") -1 else (pin.battery?.let { if (it <= BatteryHealth.LOW_THRESHOLD_PERCENT) 1 else 2 } ?: 0)
            val activity = pin.travelLabel(((now-pin.time.toEpochMilli())/1000L).coerceAtLeast(0))
            val pinKey = "wf_pin_${activity}_${pin.subject}_${person.name.hashCode()}_${photoHash}_${stale}_${battBucket}_${dark}"
            if (loadedIcons[pinKey] != true) {
                style.addImage(pinKey, createAvatarPinBitmap(person, pin.subject == "self", stale, pin.battery, dark, density, bold, regular, activity))
                loadedIcons[pinKey] = true
            }
            val geom = Point.fromLngLat(pin.lon, pin.lat)
            pinFeatures.add(Feature.fromGeometry(geom).apply {
                addStringProperty("id", pin.subject)
                addStringProperty("icon", pinKey)
            })
            val coneBearing: Double? = when {
                pin.subject == "self" -> deviceHeading?.toDouble() ?: pin.heading
                !stale -> pin.heading
                else -> null
            }
            coneBearing?.let { bearing ->
                val headingKey = if (pin.subject == "self") "wf_heading_self" else "wf_heading_family"
                if (loadedIcons[headingKey] != true) {
                    val color = android.graphics.Color.parseColor(
                        if (pin.subject == "self") (if (dark) "#60A5FA" else "#2563EB") else "#FF596A"
                    )
                    style.addImage(headingKey, createHeadingConeBitmap(color, density))
                    loadedIcons[headingKey] = true
                }
                headingFeatures.add(Feature.fromGeometry(geom).apply {
                    addStringProperty("icon", headingKey)
                    addNumberProperty("heading", bearing)
                })
            }
        }
        style.getSourceAs<GeoJsonSource>(HEADING_SOURCE)?.featureCollection(FeatureCollection.fromFeatures(headingFeatures))
        style.getSourceAs<GeoJsonSource>(PIN_SOURCE)?.featureCollection(FeatureCollection.fromFeatures(pinFeatures))
    }

    LaunchedEffect(mapReady, fixes, follow, tilt3d, topOverlayPadding, bottomOverlayPadding) {
        if (!mapReady || follow.isEmpty()) return@LaunchedEffect
        val pitch = if (tilt3d) 45.0 else 0.0
        val insets = EdgeInsets(
            ((topOverlayPadding.value + 88f) * density).toDouble(),
            (60f * density).toDouble(),
            ((bottomOverlayPadding.value + 36f) * density).toDouble(),
            (60f * density).toDouble(),
        )
        val targets = fixes.filter { it.subject == follow }.ifEmpty { fixes }
        if (targets.isEmpty()) {
            mapboxMap.flyTo(
                CameraOptions.Builder().center(Point.fromLngLat(77.5946, 12.9716)).padding(insets).zoom(12.0).pitch(0.0).build(),
                mapAnimationOptions { duration(500) },
            )
        } else if (targets.size == 1) {
            val t = targets.first()
            mapboxMap.flyTo(
                CameraOptions.Builder().center(Point.fromLngLat(t.lon, t.lat)).padding(insets).zoom(15.8).pitch(pitch).build(),
                mapAnimationOptions { duration(600) },
            )
        } else {
            val center = Point.fromLngLat(
                (targets.minOf { it.lon } + targets.maxOf { it.lon }) / 2.0,
                (targets.minOf { it.lat } + targets.maxOf { it.lat }) / 2.0,
            )
            mapboxMap.cameraForCoordinates(
                targets.map { Point.fromLngLat(it.lon, it.lat) },
                CameraOptions.Builder().center(center).bearing(0.0).pitch(0.0).build(),
                insets,
                maxZoom = 16.0,
                offset = null,
            ) { fitted -> mapboxMap.flyTo(fitted, mapAnimationOptions { duration(600) }) }
        }
    }

    Box(modifier.fillMaxSize().background(cardBg)) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        if (showControls) Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = bottomOverlayPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Surface(onClick = { select("all") }, shape = RoundedCornerShape(50), color = surfacePill, contentColor = pillText, border = BorderStroke(1.dp, pillBorder), shadowElevation = 5.dp) {
                Text("Show all", Modifier.padding(horizontal = 14.dp, vertical = 10.dp), fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Surface(
                onClick = {
                    tilt3d = !tilt3d
                    mapboxMap.flyTo(CameraOptions.Builder().pitch(if (tilt3d) 45.0 else 0.0).build(), mapAnimationOptions { duration(400) })
                },
                shape = CircleShape,
                color = if (tilt3d) Coral else surfacePill,
                contentColor = if (tilt3d) Ink else pillText,
                border = BorderStroke(1.dp, if (tilt3d) Ink.copy(alpha = 0.25f) else pillBorder),
                shadowElevation = 5.dp,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(if (tilt3d) "3D" else "2D", fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            listOf("+" to 1.0, "−" to -1.0).forEach { (glyph, delta) ->
                Surface(
                    onClick = {
                        select("")
                        mapboxMap.flyTo(
                            CameraOptions.Builder().zoom((mapboxMap.cameraState.zoom + delta).coerceIn(1.0, 19.5)).build(),
                            mapAnimationOptions { duration(220) },
                        )
                    },
                    shape = CircleShape, color = surfacePill, contentColor = pillText, border = BorderStroke(1.dp, pillBorder), shadowElevation = 5.dp, modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) { Text(glyph, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
        if (pins.zip(fixes).any { (p, f) -> p.lat != f.lat || p.lon != f.lon }) {
            Surface(
                shape = RoundedCornerShape(50), color = surfacePill, contentColor = pillText, border = BorderStroke(1.dp, pillBorder), shadowElevation = 4.dp,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = bottomOverlayPadding + 42.dp),
            ) {
                Text("Between updates", Modifier.padding(horizontal = 10.dp, vertical = 5.dp), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private fun installOverlayLayers(style: Style, dark: Boolean) {
    style.addSource(geoJsonSource(ACCURACY_SOURCE) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })
    style.addSource(geoJsonSource(HEADING_SOURCE) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })
    style.addSource(geoJsonSource(PIN_SOURCE) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })

    val fillMatch = match {
        get { literal("kind") }
        literal("self"); literal(if (dark) "rgba(96,165,250,0.11)" else "rgba(37,99,235,0.08)")
        literal("stale"); literal(if (dark) "rgba(180,165,180,0.10)" else "rgba(90,75,92,0.07)")
        literal(if (dark) "rgba(255,89,106,0.12)" else "rgba(255,89,106,0.09)")
    }
    val lineMatch = match {
        get { literal("kind") }
        literal("self"); literal(if (dark) "#60A5FA" else "#2563EB")
        literal("stale"); literal(if (dark) "#A896AA" else "#5A4B5C")
        literal("#FF596A")
    }
    style.addLayer(fillLayer(ACCURACY_FILL_LAYER, ACCURACY_SOURCE) { fillColor(fillMatch); fillAntialias(true) })
    style.addLayer(lineLayer(ACCURACY_LINE_LAYER, ACCURACY_SOURCE) { lineColor(lineMatch); lineWidth(1.0); lineOpacity(0.45) })
    style.addLayer(symbolLayer(HEADING_LAYER, HEADING_SOURCE) {
        iconImage(Expression.get("icon"))
        iconRotate(Expression.get("heading"))
        iconRotationAlignment(IconRotationAlignment.MAP)
        iconPitchAlignment(IconPitchAlignment.MAP)
        iconAllowOverlap(true)
        iconIgnorePlacement(true)
    })
    style.addLayer(symbolLayer(PIN_LAYER, PIN_SOURCE) {
        iconImage(Expression.get("icon"))
        iconAnchor(IconAnchor.BOTTOM)
        iconPitchAlignment(IconPitchAlignment.VIEWPORT)
        iconAllowOverlap(true)
        iconIgnorePlacement(true)
    })
}
