package app.withfam.mobile

import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import io.github.rabehx.iconsax.filled.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
import androidx.compose.ui.res.painterResource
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
import app.withfam.mobile.ui.WithFamTheme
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
private const val ROUTE_SOURCE = "wf-route-src"
private const val ROUTE_CASING_LAYER = "wf-route-casing"
private const val ROUTE_LAYER = "wf-route-layer"

@Composable
fun FullScreenFamilyMap(
    state: FamilyMapState,
    follow: String,
    select: (String) -> Unit,
    topOverlayPadding: Dp,
    bottomOverlayPadding: Dp,
    controlsBottomPadding: Dp = bottomOverlayPadding,
    showControls: Boolean = true,
    activeRoute: RouteTrafficEstimate? = null,
    fitRouteTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val dark = WithFamTheme.isDark
    val density = LocalDensity.current.density

    val fixes = state.pins
    val members = state.members
    val now = state.now
    val places = state.places
    val pins = fixes.map { key(it.subject) { movingPin(it) } }
    // Render the avatar and its decorations from the same interpolated frame.
    // Raw fixes are reserved for camera targets and location decisions.
    val pinGroups = remember(pins, members, now) {
        val (bubbled, normal) = pins.partition { pin ->
            BubblePrivacy.isPeerBubbled(members.find { it.id == pin.subject }, now)
        }
        groupPinsAtSamePlace(normal) + bubbled.map { listOf(it) }
    }
    val deviceHeading = rememberDeviceHeading()
    var tilt3d by remember { mutableStateOf(false) }
    val mapPrefs = remember(context) { context.getSharedPreferences("map_display", android.content.Context.MODE_PRIVATE) }
    var traffic by remember { mutableStateOf(mapPrefs.getBoolean("traffic", false)) }
    var externalTraffic by remember { mutableStateOf(mapPrefs.getBoolean("traffic_tiles_unavailable", false)) }
    var showViewMenu by remember { mutableStateOf(false) }
    var selectedStyleName by remember { mutableStateOf<String?>(null) }
    var availableStyles by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    var mapReady by remember { mutableStateOf(false) }
    var mapLoadFailed by remember { mutableStateOf(false) }
    var styleLoadToken by remember { mutableIntStateOf(0) }
    var hasRetriedStyle by remember { mutableStateOf(false) }
    var hasSnappedCamera by remember { mutableStateOf(false) }
    var mapRef by remember { mutableStateOf<MapplsMap?>(null) }
    var styleRef by remember { mutableStateOf<Style?>(null) }
    var cameraTick by remember { mutableIntStateOf(0) }
    var cameraZoomBucket by remember { mutableIntStateOf(130) } // zoom * 10
    val loadedIcons = remember { mutableStateMapOf<String, Boolean>() }

    remember(context) {
        com.mappls.sdk.services.account.MapplsApiManager.getInstance().init(context.applicationContext)
        Mappls.getInstance(context.applicationContext)
        true
    }

    val wfColors = WithFamTheme.colors
    val surfacePill = wfColors.glassSurface
    val pillText = MaterialTheme.colorScheme.onSurface
    val pillBorder = wfColors.glassBorder
    val cardBg = MaterialTheme.colorScheme.background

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
                            runCatching {
                                if (!s.isFullyLoaded || s.getSource(PIN_SOURCE) == null) {
                                    styleRef = null
                                    mapReady = false
                                    styleLoadToken++
                                } else {
                                    map.triggerRepaint()
                                }
                            }.onFailure {
                                styleRef = null
                                mapReady = false
                                styleLoadToken++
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
    LaunchedEffect(mapRef, dark, selectedStyleName, styleLoadToken) {
        val map = mapRef ?: return@LaunchedEffect
        val targetStyle = selectedStyleName ?: if (dark) "standard_night" else "standard_day"
        val attach: (Style) -> Unit = { style ->
            if (style.getSource(PIN_SOURCE) == null) installMapplsLayers(style, dark)
            loadedIcons.clear()
            styleRef = style
            mapReady = true
            mapLoadFailed = false
            map.triggerRepaint()
        }
        if (dark || selectedStyleName != null || styleLoadToken > 0) {
            // Invalidate stale Compose style reference immediately before switching Mappls styles.
            styleRef = null
            mapReady = false
            loadedIcons.clear()
            android.util.Log.i("WithFamMap", "Applying Mappls style=$targetStyle")
            map.setMapplsStyle(targetStyle, Style.OnStyleLoaded { style ->
                android.util.Log.i("WithFamMap", "setMapplsStyle($targetStyle) loaded OK")
                runCatching { attach(style) }
            })
        } else {
            map.getStyle { style ->
                val ready = runCatching { style.isFullyLoaded }.getOrDefault(false)
                if (ready) {
                    runCatching { attach(style) }
                } else {
                    styleRef = null
                    mapReady = false
                    map.setMapplsStyle(targetStyle, Style.OnStyleLoaded { loaded ->
                        runCatching { attach(loaded) }
                    })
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

    LaunchedEffect(mapRef, styleRef, traffic, externalTraffic) {
        val map = mapRef ?: return@LaunchedEffect
        if (externalTraffic || styleRef?.isFullyLoaded != true) return@LaunchedEffect
        runCatching {
            if (map.isEnableTraffic != traffic) map.enableTraffic(traffic)
            if (traffic && map.isEnableTraffic) {
                runCatching { map.enableTrafficFreeFlow(true) }
                runCatching { map.enableTrafficNonFreeFlow(true) }
                runCatching { map.enableTrafficClosure(true) }
                runCatching { map.enableTrafficStopIcon(true) }
            }
        }
        // Mappls can decline traffic without throwing if tile access is unavailable.
        if (traffic && !map.isEnableTraffic) {
            traffic = false
            externalTraffic = true
            mapPrefs.edit()
                .putBoolean("traffic", false)
                .putBoolean("traffic_tiles_unavailable", true)
                .apply()
        }
    }

    LaunchedEffect(styleRef, activeRoute, dark) {
        val style = styleRef ?: return@LaunchedEffect
        runCatching {
            if (!style.isFullyLoaded) return@LaunchedEffect
            val routeSrc = style.getSource(ROUTE_SOURCE) as? GeoJsonSource ?: return@LaunchedEffect
            val route = activeRoute
            if (route == null || route.points.size < 2) {
                routeSrc.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
                return@LaunchedEffect
            }
            val segments = route.segments.ifEmpty {
                listOf(TrafficRouteSegment(route.level, route.points))
            }
            val features = segments.mapNotNull { seg ->
                if (seg.points.size < 2) return@mapNotNull null
                val colorHex = when (seg.level) {
                    TrafficLevel.HEAVY -> if (dark) "#F87171" else "#DC2626"
                    TrafficLevel.SLOW -> if (dark) "#FBBF24" else "#F59E0B"
                    TrafficLevel.MODERATE -> if (dark) "#60A5FA" else "#2563EB"
                    TrafficLevel.CLEAR -> if (dark) "#4ADE80" else "#16A34A"
                }
                val line = com.mappls.sdk.geojson.LineString.fromLngLats(
                    seg.points.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
                )
                Feature.fromGeometry(line).apply { addStringProperty("color", colorHex) }
            }
            routeSrc.setGeoJson(FeatureCollection.fromFeatures(features))
        }
    }

    LaunchedEffect(mapRef, fitRouteTick) {
        if (fitRouteTick <= 0) return@LaunchedEffect
        val map = mapRef ?: return@LaunchedEffect
        val pts = activeRoute?.points.orEmpty().distinct()
        if (pts.isEmpty()) return@LaunchedEffect
        if (pts.size == 1) {
            val (lat, lon) = pts.first()
            map.setPadding(0, (topOverlayPadding.value * density).toInt(), 0, (bottomOverlayPadding.value * density).toInt())
            runCatching {
                map.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder().target(LatLng(lat, lon)).zoom(15.5).tilt(0.0).build()
                    ),
                    550,
                )
            }
            return@LaunchedEffect
        }
        val minLat = pts.minOf { it.first }
        val maxLat = pts.maxOf { it.first }
        val minLon = pts.minOf { it.second }
        val maxLon = pts.maxOf { it.second }
        if (kotlin.math.abs(maxLat - minLat) < 0.0002 && kotlin.math.abs(maxLon - minLon) < 0.0002) return@LaunchedEffect
        val bounds = LatLngBounds.Builder().apply {
            pts.forEach { (lat, lon) -> include(LatLng(lat, lon)) }
        }.build()
        val pad = (44f * density).toInt()
        // Reset optical padding from single-member focus so newLatLngBounds doesn't double-pad the route.
        map.setPadding(0, 0, 0, 0)
        runCatching {
            map.animateCamera(
                CameraUpdateFactory.newLatLngBounds(
                    bounds,
                    pad,
                    (topOverlayPadding.value * density).toInt() + pad,
                    pad,
                    (bottomOverlayPadding.value * density).toInt() + pad,
                ),
                650,
            )
        }
    }

    LaunchedEffect(styleRef, pins, members, now, dark) {
        val style = styleRef ?: return@LaunchedEffect
        val ringFeatures = pins.map { pin ->
            val person = members.find { it.id == pin.subject }
            val bubbled = BubblePrivacy.isPeerBubbled(person, now)
            val stale = now - pin.time.toEpochMilli() > 120000
            val kind = when {
                bubbled -> "bubble"
                stale -> "stale"
                pin.subject == "self" -> "self"
                else -> "family"
            }
            val radius = if (bubbled) BubblePrivacy.BUBBLE_RADIUS_METERS else displayRingRadiusMeters(pin.accuracy, pin.subject == "self")
            val ring = accuracyRingCoords(pin.lat, pin.lon, radius)
                .map { (lon, lat) -> Point.fromLngLat(lon, lat) }
            Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply {
                addStringProperty("kind", kind)
            }
        }
        // Guard against a style invalidated mid-recomposition while a newer style is loading.
        runCatching {
            if (!style.isFullyLoaded) return@LaunchedEffect
            (style.getSource(ACCURACY_SOURCE) as? GeoJsonSource)?.setGeoJson(FeatureCollection.fromFeatures(ringFeatures))
        }
    }

    LaunchedEffect(styleRef, pins, members, places, now, dark, deviceHeading, follow) {
        val style = styleRef ?: return@LaunchedEffect
        runCatching {
            if (!style.isFullyLoaded) return@LaunchedEffect
            val bold = runCatching { ResourcesCompat.getFont(context, R.font.manrope_bold) }.getOrNull()
            val regular = runCatching { ResourcesCompat.getFont(context, R.font.manrope_regular) }.getOrNull()
            val pinFeatures = mutableListOf<Feature>()
            val headingFeatures = mutableListOf<Feature>()

            pinGroups.forEach { group ->
                val resolved = group.mapNotNull { p -> members.find { it.id == p.subject }?.let { p to it } }
                if (resolved.isEmpty()) return@forEach
                val groupContainsFollow = resolved.any { it.first.subject == follow }

                if (resolved.size >= 2 && !groupContainsFollow) {
                    val anchor = resolved.first().first
                    val placeLabel = matchCirclePlace(places, anchor.lat, anchor.lon)?.label
                    val anyStale = resolved.any { now - it.first.time.toEpochMilli() > 120000 }
                    val keyParts = resolved.joinToString("_") { (p, person) ->
                        "${p.subject}:${person.photo?.toBytes()?.contentHashCode() ?: 0}:${now - p.time.toEpochMilli() > 120000}"
                    }
                    val groupKey = "wf_grp_3d_${placeLabel}_${anyStale}_${dark}_$keyParts"
                    if (loadedIcons[groupKey] != true) {
                        style.addImage(groupKey, createGroupPinBitmap(resolved, dark, density, bold, placeLabel, anyStale, context))
                        loadedIcons[groupKey] = true
                    }
                    val avgLat = resolved.map { it.first.lat }.average()
                    val avgLon = resolved.map { it.first.lon }.average()
                    pinFeatures.add(Feature.fromGeometry(Point.fromLngLat(avgLon, avgLat)).apply {
                        addStringProperty("id", "group:" + resolved.joinToString(",") { it.first.subject })
                        addStringProperty("icon", groupKey)
                        addNumberProperty("sort", 5)
                    })
                } else {
                    resolved.sortedBy { if (it.first.subject == follow) 1 else 0 }.forEach { (pin, person) ->
                        val stale = now - pin.time.toEpochMilli() > 120000
                        val bubbled = BubblePrivacy.isPeerBubbled(person, now)
                        val isSelected = pin.subject == follow
                        val photoHash = person.photo?.toBytes()?.contentHashCode() ?: 0
                        val battBucket = if (pin.subject == "self") -1 else if (pin.charging == true) 3 else (pin.battery?.let { if (it <= BatteryHealth.LOW_THRESHOLD_PERCENT) 1 else 2 } ?: 0)
                        val activity = if (bubbled) null else pin.travelLabel(((now - pin.time.toEpochMilli()) / 1000L).coerceAtLeast(0))
                        val placeLabel = if (bubbled) "Bubble · ~1 km" else matchCirclePlace(places, pin.lat, pin.lon)?.label
                        val hasAnimBadge = !bubbled && !stale && canPlayAnimatedWebp() && travelAnimatedWebpResForBadge(activity) != null
                        val pinKey = "wf_pin_3d_${isSelected}_${bubbled}_${placeLabel}_${activity}_${hasAnimBadge}_${pin.subject}_${person.name.hashCode()}_${photoHash}_${stale}_${battBucket}_${dark}"
                        if (loadedIcons[pinKey] != true) {
                            style.addImage(pinKey, createAvatarPinBitmap(person, pin.subject == "self", stale, pin.battery, dark, density, bold, regular, activity, placeLabel, pin.charging == true, isSelected, context, showStaticTravelBadge = !hasAnimBadge))
                            loadedIcons[pinKey] = true
                        }
                        val geom = Point.fromLngLat(pin.lon, pin.lat)
                        pinFeatures.add(Feature.fromGeometry(geom).apply {
                            addStringProperty("id", pin.subject)
                            addStringProperty("icon", pinKey)
                            addNumberProperty("sort", if (isSelected) 10 else 0)
                        })
                        val coneBearing: Double? = when {
                            bubbled -> null
                            pin.subject == "self" -> deviceHeading?.toDouble() ?: pin.heading
                            !stale -> pin.heading
                            else -> null
                        }
                        coneBearing?.let { bearing ->
                            val headingKey = if (pin.subject == "self") "wf_heading_self" else "wf_heading_family"
                            if (loadedIcons[headingKey] != true) {
                                val color = android.graphics.Color.parseColor(
                                    if (pin.subject == "self") (if (dark) "#8C527D" else "#46273F") else "#FF596A"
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
                }
            }
            (style.getSource(HEADING_SOURCE) as? GeoJsonSource)?.setGeoJson(FeatureCollection.fromFeatures(headingFeatures))
            (style.getSource(PIN_SOURCE) as? GeoJsonSource)?.setGeoJson(FeatureCollection.fromFeatures(pinFeatures))
            mapRef?.triggerRepaint()
        }
    }

    LaunchedEffect(mapRef, mapReady, fixes, follow, tilt3d, topOverlayPadding, bottomOverlayPadding) {
        val map = mapRef ?: return@LaunchedEffect
        if (!mapReady || follow.isEmpty()) return@LaunchedEffect
        val pitch = if (tilt3d) 45.0 else 0.0
        val topPad = ((topOverlayPadding.value + 168f) * density).toInt()
        val botPad = ((bottomOverlayPadding.value + 135f) * density).toInt()
        val leftPad = (92f * density).toInt()
        val rightPad = (92f * density).toInt()
        val targets = if (follow == "all") {
            clusterLocalPins(fixes).first
        } else {
            fixes.filter { it.subject == follow }.ifEmpty { clusterLocalPins(fixes).first }
        }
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
            val distinct = targets.map { it.lat to it.lon }.distinct()
            val singleSpot = distinct.size == 1 ||
                (targets.maxOf { it.lat } - targets.minOf { it.lat } < 0.0002 &&
                    targets.maxOf { it.lon } - targets.minOf { it.lon } < 0.0002)
            if (singleSpot) {
                val t = targets.first()
                map.setPadding(0, (topOverlayPadding.value * density).toInt(), 0, (bottomOverlayPadding.value * density).toInt())
                val cam = CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(LatLng(t.lat, t.lon)).zoom(16.0).tilt(pitch).build()
                )
                if (!hasSnappedCamera) { map.moveCamera(cam); hasSnappedCamera = true } else map.animateCamera(cam, 450)
            } else {
                map.setPadding(0, 0, 0, 0)
                val bounds = LatLngBounds.Builder().apply {
                    targets.forEach { include(LatLng(it.lat, it.lon)) }
                }.build()
                runCatching {
                    val cam = CameraUpdateFactory.newLatLngBounds(bounds, leftPad, topPad, rightPad, botPad)
                    if (!hasSnappedCamera) {
                        map.moveCamera(cam)
                        hasSnappedCamera = true
                    } else {
                        map.animateCamera(cam, 450)
                    }
                }
            }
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
                            map.addOnCameraMoveListener { cameraTick++ }
                            map.addOnCameraIdleListener {
                                cameraTick++
                                val z = (map.cameraPosition.zoom * 10.0).toInt()
                                if (kotlin.math.abs(z - cameraZoomBucket) >= 3) cameraZoomBucket = z
                            }
                            map.addOnMapClickListener { point ->
                                val screen = map.projection.toScreenLocation(point)
                                val hitFeature = map.queryRenderedFeatures(screen, PIN_LAYER).firstOrNull()
                                val hit = hitFeature?.getStringProperty("id")
                                if (hit != null) {
                                    if (hit.startsWith("group:")) {
                                        val ids = hit.removePrefix("group:").split(",").filter { it.isNotBlank() }
                                        val shownIds = ids.take(4)
                                        val geom = hitFeature.geometry() as? Point
                                        val anchorPt = geom?.let { map.projection.toScreenLocation(LatLng(it.latitude(), it.longitude())) }
                                        val chosen = if (anchorPt != null && shownIds.size >= 2) {
                                            val stepPx = 34f * density
                                            val relX = screen.x - anchorPt.x
                                            val mid = (shownIds.size - 1) / 2f
                                            val idx = shownIds.indices.minByOrNull { i -> kotlin.math.abs((i - mid) * stepPx - relX) } ?: 0
                                            shownIds[idx]
                                        } else shownIds.first()
                                        select(chosen)
                                    } else {
                                        select(hit)
                                    }
                                    true
                                } else false
                            }
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(12.9716, 77.5946))
                                .zoom(12.0)
                                .tilt(0.0)
                                .build()
                            val list = runCatching {
                                map.mapplsAvailableStyles.orEmpty()
                                    .mapNotNull { s ->
                                        val name = s.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                                        val display = s.displayName?.takeIf { it.isNotBlank() } ?: name
                                        name to display
                                    }
                                    .distinctBy { it.first }
                            }.getOrDefault(emptyList())
                            android.util.Log.i("WithFamMap", "Mappls availableStyles=$list")
                            availableStyles = list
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

        val edgeIndicators = remember(mapRef, mapReady, pins, members, now, cameraTick, topOverlayPadding, controlsBottomPadding, density) {
            val map = mapRef ?: return@remember emptyList()
            if (!mapReady || !showControls) return@remember emptyList()
            val w = mapView.width.toFloat()
            val h = mapView.height.toFloat()
            computeEdgeIndicators(
                pins = pins,
                members = members,
                now = now,
                viewWidth = w,
                viewHeight = h,
                topSafePx = (topOverlayPadding.value + 34f) * density,
                bottomSafePx = (controlsBottomPadding.value + 42f) * density,
                sideMarginPx = 30f * density,
                minSpacingPx = 64f * density,
            ) { pin ->
                runCatching {
                    val pt = map.projection.toScreenLocation(LatLng(pin.lat, pin.lon))
                    pt.x to pt.y
                }.getOrNull()
            }
        }
        if (edgeIndicators.isNotEmpty()) {
            EdgeMemberBubbles(
                items = edgeIndicators,
                dark = dark,
                density = density,
                onTap = { id -> select(id) },
            )
        }

        val animatedPinBadges = remember(mapRef, mapReady, pinGroups, members, now, cameraTick, follow, density) {
            val map = mapRef ?: return@remember emptyList()
            if (!mapReady || !canPlayAnimatedWebp()) return@remember emptyList()
            val w = mapView.width.toFloat()
            val h = mapView.height.toFloat()
            val result = mutableListOf<AnimatedPinBadge>()
            pinGroups.forEach { group ->
                val resolved = group.mapNotNull { p -> members.find { it.id == p.subject }?.let { p to it } }
                val groupContainsFollow = resolved.any { it.first.subject == follow }
                if (resolved.size >= 2 && !groupContainsFollow) return@forEach
                resolved.forEach { (pin, person) ->
                    val age = ((now - pin.time.toEpochMilli()) / 1000L).coerceAtLeast(0)
                    val stale = now - pin.time.toEpochMilli() > 120000
                    if (stale || BubblePrivacy.isPeerBubbled(person, now)) return@forEach
                    val activity = pin.travelLabel(age) ?: return@forEach
                    if (activity == Travel.STILL.badge) return@forEach
                    val animRes = travelAnimatedWebpResForBadge(activity) ?: return@forEach
                    val staticRes = travelAnimationResForBadge(activity) ?: return@forEach
                    val pt = runCatching { map.projection.toScreenLocation(LatLng(pin.lat, pin.lon)) }.getOrNull() ?: return@forEach
                    if (pt.x < -80f || pt.x > w + 80f || pt.y < -80f || pt.y > h + 80f) return@forEach
                    result.add(
                        AnimatedPinBadge(
                            id = pin.subject,
                            tipXPx = pt.x,
                            tipYPx = pt.y,
                            animatedRes = animRes,
                            fallbackStaticRes = staticRes,
                            selected = pin.subject == follow,
                        ),
                    )
                }
            }
            result
        }
        if (animatedPinBadges.isNotEmpty()) {
            AnimatedPinTravelBadges(
                items = animatedPinBadges,
                density = density,
                dark = dark,
                onTap = { id -> select(id) },
            )
        }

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
                    "Map unavailable Â· Tap to reload",
                    Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    fontFamily = Manrope,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }
        }
        if (showControls) Box(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = controlsBottomPadding + 14.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (showViewMenu) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = surfacePill,
                        contentColor = pillText,
                        border = BorderStroke(1.dp, pillBorder),
                        shadowElevation = 8.dp,
                        modifier = Modifier.width(202.dp).weight(1f, fill = false),
                    ) {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                "Map view",
                                fontFamily = Manrope,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = pillText.copy(alpha = 0.7f),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(false to "2D", true to "3D").forEach { (is3d, label) ->
                                    val active = tilt3d == is3d
                                    Surface(
                                        onClick = {
                                            tilt3d = is3d
                                            showViewMenu = false
                                            mapRef?.let { map ->
                                                map.animateCamera(
                                                    CameraUpdateFactory.newCameraPosition(
                                                        CameraPosition.Builder(map.cameraPosition).tilt(if (is3d) 45.0 else 0.0).build()
                                                    ),
                                                    400,
                                                )
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (active) Coral else Color.Transparent,
                                        contentColor = if (active) Ink else pillText,
                                        border = BorderStroke(1.dp, if (active) Ink.copy(alpha = 0.25f) else pillBorder),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                            Text(label, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                            if (externalTraffic) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text("Route traffic · On", color = pillText, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Tap a family member to see live green, amber & red traffic along their route.",
                                        color = pillText.copy(alpha = 0.72f),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    TrafficLegendRow(Modifier.padding(top = 2.dp))
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth().toggleable(traffic, role = Role.Switch) { enabled ->
                                        traffic = enabled
                                        mapPrefs.edit().putBoolean("traffic", enabled).apply()
                                    }.padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("Traffic", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    Switch(checked = traffic, onCheckedChange = null)
                                }
                                if (traffic) {
                                    TrafficLegendRow(Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                }
                            }
                            val styles = availableStyles.map { (name, display) ->
                                val pretty = when (display) {
                                    "standard_day" -> "Standard"
                                    "standard_night", "night", "dark" -> "Night"
                                    else -> display
                                }
                                name to pretty
                            }.take(4)
                            styles.forEach { (name, display) ->
                                val active = (selectedStyleName ?: if (dark) "standard_night" else "standard_day") == name
                                Surface(
                                    onClick = {
                                        if (selectedStyleName != name) {
                                            styleRef = null
                                            mapReady = false
                                            loadedIcons.clear()
                                            selectedStyleName = name
                                        }
                                        showViewMenu = false
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) Coral.copy(alpha = 0.18f) else Color.Transparent,
                                    contentColor = pillText,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        display,
                                        Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        fontFamily = Manrope,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                Surface(
                    onClick = { showViewMenu = !showViewMenu },
                    shape = CircleShape,
                    color = if (showViewMenu || tilt3d || traffic) Coral else surfacePill,
                    contentColor = if (showViewMenu || tilt3d || traffic) Ink else pillText,
                    border = if (showViewMenu || tilt3d || traffic) BorderStroke(1.dp, Ink.copy(alpha = 0.2f)) else null,
                    shadowElevation = 7.dp,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Iconsax.Outline.Layer,
                            contentDescription = "Map view",
                            tint = if (showViewMenu || tilt3d || traffic) Ink else pillText,
                            modifier = Modifier.size(25.dp),
                        )
                    }
                }
                if (follow.isEmpty()) {
                    Surface(
                        onClick = {
                            showViewMenu = false
                            select("all")
                        },
                        shape = CircleShape,
                        color = surfacePill,
                        contentColor = pillText,
                        shadowElevation = 7.dp,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Iconsax.Outline.Gps,
                                contentDescription = "Locate all members",
                                tint = pillText,
                                modifier = Modifier.size(25.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun installMapplsLayers(style: Style, dark: Boolean) {
    style.addSource(GeoJsonSource(ACCURACY_SOURCE))
    style.addSource(GeoJsonSource(ROUTE_SOURCE))
    style.addSource(GeoJsonSource(HEADING_SOURCE))
    style.addSource(GeoJsonSource(PIN_SOURCE))

    val fillMatch = Expression.match(
        Expression.get("kind"),
        Expression.literal(if (dark) "rgba(255,89,106,0.16)" else "rgba(255,89,106,0.13)"),
        Expression.stop("self", Expression.literal(if (dark) "rgba(96,165,250,0.16)" else "rgba(37,99,235,0.13)")),
        Expression.stop("stale", Expression.literal(if (dark) "rgba(180,165,180,0.13)" else "rgba(90,75,92,0.10)")),
        Expression.stop("bubble", Expression.literal(if (dark) "rgba(255,89,106,0.22)" else "rgba(255,89,106,0.14)")),
    )
    val lineMatch = Expression.match(
        Expression.get("kind"),
        Expression.literal("#FF596A"),
        Expression.stop("self", Expression.literal(if (dark) "#8C527D" else "#46273F")),
        Expression.stop("stale", Expression.literal(if (dark) "#A896AA" else "#5A4B5C")),
        Expression.stop("bubble", Expression.literal("#FF596A")),
    )
    style.addLayer(FillLayer(ACCURACY_FILL_LAYER, ACCURACY_SOURCE).withProperties(fillColor(fillMatch), fillAntialias(true)))
    style.addLayer(LineLayer(ACCURACY_LINE_LAYER, ACCURACY_SOURCE).withProperties(lineColor(lineMatch), lineWidth(1.6f), lineOpacity(0.55f), lineJoin(Property.LINE_JOIN_ROUND), lineCap(Property.LINE_CAP_ROUND)))
    style.addLayer(LineLayer(ROUTE_CASING_LAYER, ROUTE_SOURCE).withProperties(
        lineColor(if (dark) "#0F0A10" else "#FFFFFF"),
        lineWidth(9.5f),
        lineOpacity(0.85f),
        lineJoin(Property.LINE_JOIN_ROUND),
        lineCap(Property.LINE_CAP_ROUND),
    ))
    style.addLayer(LineLayer(ROUTE_LAYER, ROUTE_SOURCE).withProperties(
        lineColor(Expression.get("color")),
        lineWidth(6.0f),
        lineOpacity(0.95f),
        lineJoin(Property.LINE_JOIN_ROUND),
        lineCap(Property.LINE_CAP_ROUND),
    ))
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
        symbolSortKey(Expression.get("sort")),
        iconAllowOverlap(true),
        iconIgnorePlacement(true),
    ))
}
