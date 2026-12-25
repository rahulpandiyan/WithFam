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
import com.mappls.sdk.maps.geometry.LatLngBounds
import com.mappls.sdk.maps.style.expressions.Expression
import com.mappls.sdk.maps.style.layers.FillLayer
import com.mappls.sdk.maps.style.layers.LineLayer
import com.mappls.sdk.maps.style.layers.Property
import com.mappls.sdk.maps.style.layers.PropertyFactory.*
import com.mappls.sdk.maps.style.layers.SymbolLayer
import com.mappls.sdk.maps.style.sources.GeoJsonSource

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

    val fixes = state.pins
    val members = state.members
    val now = state.now
    val pins = fixes.map { key(it.subject) { movingPin(it) } }
    val deviceHeading = rememberDeviceHeading()
    var tilt3d by remember { mutableStateOf(false) }
    var mapReady by remember { mutableStateOf(false) }
    var mapLoadFailed by remember { mutableStateOf(false) }
    var styleLoadToken by remember { mutableIntStateOf(0) }
    var hasRetriedStyle by remember { mutableStateOf(false) }
    var hasSnappedCamera by remember { mutableStateOf(false) }
    var mapRef by remember { mutableStateOf<MapplsMap?>(null) }
    var styleRef by remember { mutableStateOf<Style?>(null) }
    val loadedIcons = remember { mutableStateMapOf<String, Boolean>() }

    remember(context) {
        com.mappls.sdk.services.account.MapplsApiManager.getInstance().init(context.applicationContext)
        Mappls.getInstance(context.applicationContext)
        true
    }

    val surfacePill = if (dark) Color(0xEC2C202E) else Color(0xF5FFFFFF)
    val pillText = if (dark) Color(0xFFFFF5F3) else Color(0xFF231725)
    val pillBorder = if (dark) Color(0x33FFFFFF) else Color(0x1C231725)
    val cardBg = if (dark) Color(0xFF17111D) else Color(0xFFFFF6F4)

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> {
                    mapView.onResume()
                    // Recover gracefully if GL surface or style was dropped while in background / notification launch.
                    mapRef?.let { map ->
                        map.getStyle { s ->
                            if (!s.isFullyLoaded || s.getSource(PIN_SOURCE) == null) {
                                styleLoadToken++
                            } else {
                                map.triggerRepaint()
                            }
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Always pause before stop/destroy so Mappls GL thread shuts down cleanly when switching tabs.
            runCatching { mapView.onPause() }
            runCatching { mapView.onStop() }
            runCatching { mapView.onDestroy() }
        }
    }

    // Load or recover Mappls style cleanly; retry once on failure and surface a Reload pill if still offline.
    LaunchedEffect(mapRef, dark, styleLoadToken) {
        val map = mapRef ?: return@LaunchedEffect
        val targetStyle = if (dark) "standard_night" else "standard_day"
        val attach: (Style) -> Unit = { style ->
            if (style.getSource(PIN_SOURCE) == null) installMapplsLayers(style, dark)
            loadedIcons.clear()
            styleRef = style
            mapReady = true
            mapLoadFailed = false
            map.triggerRepaint()
        }
        if (dark || styleLoadToken > 0) {
            map.setMapplsStyle(targetStyle, Style.OnStyleLoaded { style -> attach(style) })
        } else {
            map.getStyle { style ->
                if (style.isFullyLoaded) {
                    attach(style)
                } else {
                    map.setMapplsStyle(targetStyle, Style.OnStyleLoaded { loaded -> attach(loaded) })
                }
            }
        }
    }

    LaunchedEffect(mapRef, topOverlayPadding, bottomOverlayPadding, density) {
        val map = mapRef ?: return@LaunchedEffect
        map.uiSettings?.apply {
            isCompassEnabled = false
            setLogoMargins((14f * density).toInt(), 0, 0, ((bottomOverlayPadding.value + 10f) * density).toInt())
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
        (style.getSource(ACCURACY_SOURCE) as? GeoJsonSource)?.setGeoJson(FeatureCollection.fromFeatures(ringFeatures))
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
        (style.getSource(HEADING_SOURCE) as? GeoJsonSource)?.setGeoJson(FeatureCollection.fromFeatures(headingFeatures))
        (style.getSource(PIN_SOURCE) as? GeoJsonSource)?.setGeoJson(FeatureCollection.fromFeatures(pinFeatures))
    }

    LaunchedEffect(mapRef, mapReady, fixes, follow, tilt3d, topOverlayPadding, bottomOverlayPadding) {
        val map = mapRef ?: return@LaunchedEffect
        if (!mapReady || follow.isEmpty()) return@LaunchedEffect
        val pitch = if (tilt3d) 45.0 else 0.0
        val topPad = ((topOverlayPadding.value + 88f) * density).toInt()
        val botPad = ((bottomOverlayPadding.value + 36f) * density).toInt()
        val leftPad = (60f * density).toInt()
        val rightPad = (96f * density).toInt()
        val targets = fixes.filter { it.subject == follow }.ifEmpty { fixes }
        if (targets.isEmpty()) {
            map.setPadding(0, 0, 0, 0)
            val cam = CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(12.9716, 77.5946)).zoom(12.0).tilt(0.0).build()
            )
            if (!hasSnappedCamera) map.moveCamera(cam) else map.animateCamera(cam, 450)
        } else if (targets.size == 1) {
            val t = targets.first()
            // Shift map optical center cleanly into the visible strip above the sheet/detail card.
            val singleTop = (topOverlayPadding.value * density).toInt()
            val singleBot = (bottomOverlayPadding.value * density).toInt()
            map.setPadding(0, singleTop, 0, singleBot)
            val cam = CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(t.lat, t.lon)).zoom(16.0).tilt(pitch).build()
            )
            if (!hasSnappedCamera) { map.moveCamera(cam); hasSnappedCamera = true } else map.animateCamera(cam, 450)
        } else {
            map.setPadding(0, 0, 0, 0)
            val bounds = LatLngBounds.Builder().apply {
                targets.forEach { include(LatLng(it.lat, it.lon)) }
            }.build()
            val cam = CameraUpdateFactory.newLatLngBounds(bounds, leftPad, topPad, rightPad, botPad)
            if (!hasSnappedCamera) { map.moveCamera(cam); hasSnappedCamera = true } else map.animateCamera(cam, 450)
        }
    }

    Box(modifier.fillMaxSize().background(cardBg)) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                if (mapRef == null) {
                    view.addOnDidFailLoadingMapListener {
                        if (!hasRetriedStyle) {
                            hasRetriedStyle = true
                            styleLoadToken++
                        } else {
                            mapLoadFailed = true
                        }
                    }
                    view.getMapAsync(object : com.mappls.sdk.maps.OnMapReadyCallback {
                        override fun onMapReady(map: MapplsMap) {
                            map.addOnCameraMoveStartedListener { reason ->
                                if (reason == MapplsMap.OnCameraMoveStartedListener.REASON_API_GESTURE) select("")
                            }
                            map.addOnMapClickListener { point ->
                                val screen = map.projection.toScreenLocation(point)
                                val hit = map.queryRenderedFeatures(screen, PIN_LAYER)
                                    .firstOrNull()?.getStringProperty("id")
                                if (hit != null) {
                                    select(hit)
                                    true
                                } else false
                            }
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(12.9716, 77.5946))
                                .zoom(12.0)
                                .tilt(0.0)
                                .build()
                            mapRef = map
                        }

                        override fun onMapError(code: Int, message: String?) {
                            if (!hasRetriedStyle) {
                                hasRetriedStyle = true
                                styleLoadToken++
                            } else {
                                mapLoadFailed = true
                            }
                        }
                    })
                }
            },
        )

        if (mapLoadFailed) {
            Surface(
                onClick = {
                    mapLoadFailed = false
                    hasRetriedStyle = false
                    styleLoadToken++
                },
                shape = RoundedCornerShape(50),
                color = surfacePill,
                contentColor = pillText,
                border = BorderStroke(1.dp, pillBorder),
                shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.Center),
            ) {
                Text(
                    "Map unavailable · Tap to reload",
                    Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    fontFamily = Manrope,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }
        }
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
                    mapRef?.let { map ->
                        map.animateCamera(
                            CameraUpdateFactory.newCameraPosition(
                                CameraPosition.Builder(map.cameraPosition).tilt(if (tilt3d) 45.0 else 0.0).build()
                            ),
                            400,
                        )
                    }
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
                        mapRef?.animateCamera(CameraUpdateFactory.zoomBy(delta), 220)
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

private fun installMapplsLayers(style: Style, dark: Boolean) {
    style.addSource(GeoJsonSource(ACCURACY_SOURCE))
    style.addSource(GeoJsonSource(HEADING_SOURCE))
    style.addSource(GeoJsonSource(PIN_SOURCE))

    val fillMatch = Expression.match(
        Expression.get("kind"),
        Expression.literal(if (dark) "rgba(255,89,106,0.12)" else "rgba(255,89,106,0.09)"),
        Expression.stop("self", Expression.literal(if (dark) "rgba(96,165,250,0.11)" else "rgba(37,99,235,0.08)")),
        Expression.stop("stale", Expression.literal(if (dark) "rgba(180,165,180,0.10)" else "rgba(90,75,92,0.07)")),
    )
    val lineMatch = Expression.match(
        Expression.get("kind"),
        Expression.literal("#FF596A"),
        Expression.stop("self", Expression.literal(if (dark) "#60A5FA" else "#2563EB")),
        Expression.stop("stale", Expression.literal(if (dark) "#A896AA" else "#5A4B5C")),
    )
    style.addLayer(FillLayer(ACCURACY_FILL_LAYER, ACCURACY_SOURCE).withProperties(fillColor(fillMatch), fillAntialias(true)))
    style.addLayer(LineLayer(ACCURACY_LINE_LAYER, ACCURACY_SOURCE).withProperties(lineColor(lineMatch), lineWidth(1.0f), lineOpacity(0.45f)))
    style.addLayer(SymbolLayer(HEADING_LAYER, HEADING_SOURCE).withProperties(
        iconImage(Expression.get("icon")),
        iconRotate(Expression.get("heading")),
        iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
        iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
        iconAllowOverlap(true),
        iconIgnorePlacement(true),
    ))
    style.addLayer(SymbolLayer(PIN_LAYER, PIN_SOURCE).withProperties(
        iconImage(Expression.get("icon")),
        iconAnchor(Property.ICON_ANCHOR_BOTTOM),
        iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
        iconAllowOverlap(true),
        iconIgnorePlacement(true),
    ))
}
