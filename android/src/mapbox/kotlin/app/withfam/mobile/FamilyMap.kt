package app.withfam.mobile

import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import io.github.rabehx.iconsax.filled.*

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

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.mapbox.maps.extension.style.sources.generated.vectorSource
import com.mapbox.maps.extension.style.layers.properties.generated.Visibility

private const val ACCURACY_SOURCE = "wf-accuracy-src"
private const val ACCURACY_FILL_LAYER = "wf-accuracy-fill"
private const val ACCURACY_LINE_LAYER = "wf-accuracy-line"
private const val HEADING_SOURCE = "wf-heading-src"
private const val HEADING_LAYER = "wf-heading-layer"
private const val PIN_SOURCE = "wf-pin-src"
private const val PIN_LAYER = "wf-pin-layer"
private const val TRAFFIC_SOURCE = "wf-traffic-src"
private const val TRAFFIC_LAYER = "wf-traffic-layer"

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
    val tokenConfigured = remember(context) { context.getString(R.string.mapbox_access_token).isNotBlank() }

    val fixes = state.pins
    val members = state.members
    val now = state.now
    val places = state.places
    val pins = fixes.map { key(it.subject) { movingPin(it) } }
    val deviceHeading = rememberDeviceHeading()
    var tilt3d by remember { mutableStateOf(false) }
    val mapPrefs = remember(context) { context.getSharedPreferences("map_display", android.content.Context.MODE_PRIVATE) }
    var traffic by remember { mutableStateOf(mapPrefs.getBoolean("traffic", false)) }
    var showViewMenu by remember { mutableStateOf(false) }
    var selectedStyleUri by remember(dark) { mutableStateOf(if (dark) Style.DARK else Style.MAPBOX_STREETS) }
    var mapReady by remember { mutableStateOf(false) }
    var styleRef by remember { mutableStateOf<Style?>(null) }
    var cameraTick by remember { mutableIntStateOf(0) }
    var cameraZoomBucket by remember { mutableIntStateOf(130) }
    val loadedIcons = remember { mutableStateMapOf<String, Boolean>() }
    var reload by remember { mutableIntStateOf(0) }
    var loadTimedOut by remember { mutableStateOf(false) }

    val wfColors = WithFamTheme.colors
    val surfacePill = wfColors.glassSurface
    val pillText = MaterialTheme.colorScheme.onSurface
    val pillBorder = wfColors.glassBorder
    val cardBg = MaterialTheme.colorScheme.background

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

    val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    LaunchedEffect(bottomOverlayPadding, controlsBottomPadding, showControls, showViewMenu, density, widthDp) {
        // Center the attribution in the gap between the wider SOS pill and layers control.
        val narrow = showControls && widthDp < 330
        val left = if (showControls && !narrow) (widthDp - 116f) / 2f + 24f else 14f
        val marginPx = when {
            narrow -> controlsBottomPadding.value + 72f
            showControls -> controlsBottomPadding.value + 5f
            else -> bottomOverlayPadding.value + 5f
        } * density
        // Keep the native attribution panel accessible from Map view.
        val bottom = if (showControls && showViewMenu) marginPx else 4f * density
        mapView.logo.marginBottom = bottom
        mapView.logo.marginLeft = left * density
        mapView.attribution.marginLeft = (left + 92f) * density
        mapView.attribution.marginBottom = bottom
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
            override fun onMoveBegin(detector: MoveGestureDetector) { select(""); cameraTick++ }
            override fun onMove(detector: MoveGestureDetector): Boolean { cameraTick++; return false }
            override fun onMoveEnd(detector: MoveGestureDetector) {
                cameraTick++
                val z = (mapboxMap.cameraState.zoom * 10.0).toInt()
                if (kotlin.math.abs(z - cameraZoomBucket) >= 3) cameraZoomBucket = z
            }
        }
        mapView.gestures.addOnMoveListener(moveListener)
        val clickListener = OnMapClickListener { point ->
            val screen = mapboxMap.pixelForCoordinate(point)
            mapboxMap.queryRenderedFeatures(
                RenderedQueryGeometry(screen),
                RenderedQueryOptions(listOf(PIN_LAYER), null),
            ) { result ->
                val hitFeature = result.value?.firstOrNull()?.queriedFeature?.feature
                val hit = hitFeature?.getStringProperty("id")
                if (hit != null) {
                    if (hit.startsWith("group:")) {
                        val ids = hit.removePrefix("group:").split(",").filter { it.isNotBlank() }
                        val shownIds = ids.take(4)
                        val geom = hitFeature.geometry() as? Point
                        val anchorPt = geom?.let { mapboxMap.pixelForCoordinate(it) }
                        val chosen = if (anchorPt != null && shownIds.size >= 2) {
                            val stepPx = 34f * density
                            val relX = (screen.x - anchorPt.x).toFloat()
                            val mid = (shownIds.size - 1) / 2f
                            val idx = shownIds.indices.minByOrNull { i -> kotlin.math.abs((i - mid) * stepPx - relX) } ?: 0
                            shownIds[idx]
                        } else shownIds.first()
                        select(chosen)
                    } else {
                        select(hit)
                    }
                }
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

    LaunchedEffect(mapView, selectedStyleUri, reload) {
        loadTimedOut = false
        mapReady = false
        styleRef = null
        mapboxMap.loadStyle(selectedStyleUri) { style ->
            installOverlayLayers(style, selectedStyleUri == Style.DARK, traffic)
            loadedIcons.clear()
            styleRef = style
            mapReady = true
            loadTimedOut = false
        }
        kotlinx.coroutines.delay(12000)
        if (!mapReady) loadTimedOut = true
    }

    LaunchedEffect(styleRef, activeRoute) {
        val source = styleRef?.getSourceAs<GeoJsonSource>("wf-route") ?: return@LaunchedEffect
        val segments = activeRoute?.let { route ->
            route.segments.ifEmpty { listOf(TrafficRouteSegment(route.level, route.points)) }
        }.orEmpty()
        val features = segments.filter { it.points.size >= 2 }.map { segment ->
            val path = segment.points.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
            Feature.fromGeometry(com.mapbox.geojson.LineString.fromLngLats(path)).apply {
                addStringProperty("trafficLevel", segment.level.name)
            }
        }
        source.featureCollection(FeatureCollection.fromFeatures(features))
    }

    LaunchedEffect(mapReady, fitRouteTick, activeRoute?.points) {
        if (!mapReady || fitRouteTick <= 0) return@LaunchedEffect
        val points = activeRoute?.points.orEmpty().map { (lat, lon) -> Point.fromLngLat(lon, lat) }
        if (points.size < 2) return@LaunchedEffect
        val pad = 48.0 * density
        val inset = EdgeInsets(pad + topOverlayPadding.value * density, pad,
            pad + bottomOverlayPadding.value * density, pad)
        mapboxMap.cameraForCoordinates(points, CameraOptions.Builder().pitch(0.0).build(), inset,
            maxZoom = 16.0, offset = null) { mapboxMap.flyTo(it, mapAnimationOptions { duration(600) }) }
    }

    LaunchedEffect(styleRef, traffic) {
        val style = styleRef ?: return@LaunchedEffect
        runCatching {
            style.setStyleLayerProperty(
                TRAFFIC_LAYER,
                "visibility",
                com.mapbox.bindgen.Value.valueOf(if (traffic) "visible" else "none"),
            )
        }
    }

    LaunchedEffect(styleRef, fixes, members, now, dark) {
        val style = styleRef ?: return@LaunchedEffect
        val ringFeatures = fixes.map { pin ->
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
        style.getSourceAs<GeoJsonSource>(ACCURACY_SOURCE)?.featureCollection(
            FeatureCollection.fromFeatures(ringFeatures)
        )
    }

    LaunchedEffect(styleRef, pins, members, places, now, dark, deviceHeading, follow) {
        val style = styleRef ?: return@LaunchedEffect
        val bold = runCatching { ResourcesCompat.getFont(context, R.font.manrope_bold) }.getOrNull()
        val regular = runCatching { ResourcesCompat.getFont(context, R.font.manrope_regular) }.getOrNull()
        val pinFeatures = mutableListOf<Feature>()
        val headingFeatures = mutableListOf<Feature>()

        val (bubbledPins, normalPins) = pins.partition { pin ->
            BubblePrivacy.isPeerBubbled(members.find { it.id == pin.subject }, now)
        }
        val groups = groupPinsAtSamePlace(normalPins) + bubbledPins.map { listOf(it) }
        groups.forEach { group ->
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
                        pin.subject != "self" -> null
                        bubbled -> null
                        else -> deviceHeading?.toDouble() ?: pin.heading
                    }
                    coneBearing?.let { bearing ->
                        val headingKey = "wf_heading_self_v2"
                        if (loadedIcons[headingKey] != true) {
                            val color = android.graphics.Color.parseColor(
                                if (dark) "#D9688E" else "#B0305C"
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
        style.getSourceAs<GeoJsonSource>(HEADING_SOURCE)?.featureCollection(FeatureCollection.fromFeatures(headingFeatures))
        style.getSourceAs<GeoJsonSource>(PIN_SOURCE)?.featureCollection(FeatureCollection.fromFeatures(pinFeatures))
    }

    LaunchedEffect(mapReady, fixes, follow, tilt3d, topOverlayPadding, bottomOverlayPadding) {
        if (!mapReady || follow.isEmpty()) return@LaunchedEffect
        val pitch = if (tilt3d) 45.0 else 0.0
        val insets = EdgeInsets(
            ((topOverlayPadding.value + 168f) * density).toDouble(),
            (92f * density).toDouble(),
            ((bottomOverlayPadding.value + 135f) * density).toDouble(),
            (92f * density).toDouble(),
        )
        val targets = if (follow == "all") {
            clusterLocalPins(fixes).first
        } else {
            fixes.filter { it.subject == follow }.ifEmpty { clusterLocalPins(fixes).first }
        }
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
        val edgeIndicators = remember(mapReady, fixes, members, now, cameraTick, topOverlayPadding, controlsBottomPadding, density, showControls) {
            if (!mapReady || !showControls) return@remember emptyList()
            val w = mapView.width.toFloat()
            val h = mapView.height.toFloat()
            computeEdgeIndicators(
                pins = fixes,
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
                    val pt = mapboxMap.pixelForCoordinate(Point.fromLngLat(pin.lon, pin.lat))
                    pt.x.toFloat() to pt.y.toFloat()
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
        val animatedPinBadges = remember(mapReady, pins, members, now, cameraTick, follow, density) {
            if (!mapReady || !canPlayAnimatedWebp()) return@remember emptyList()
            val w = mapView.width.toFloat()
            val h = mapView.height.toFloat()
            val result = mutableListOf<AnimatedPinBadge>()
            val groups = groupPinsAtSamePlace(pins, radiusMeters = 55.0)
            groups.forEach { group ->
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
                    val pt = runCatching { mapboxMap.pixelForCoordinate(Point.fromLngLat(pin.lon, pin.lat)) }.getOrNull() ?: return@forEach
                    if (pt.x < -80.0 || pt.x > w + 80.0 || pt.y < -80.0 || pt.y > h + 80.0) return@forEach
                    result.add(
                        AnimatedPinBadge(
                            id = pin.subject,
                            tipXPx = pt.x.toFloat(),
                            tipYPx = pt.y.toFloat(),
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
        if (loadTimedOut) {
            Button(onClick = { reload++ }, modifier = Modifier.align(Alignment.Center)) {
                Text("Map unavailable. Tap to retry")
            }
        }
        if (showControls) Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = controlsBottomPadding + 14.dp),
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
                    modifier = Modifier.width(184.dp),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Map view",
                            fontFamily = Manrope,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = pillText.copy(alpha = 0.7f),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        listOf(false to "2D", true to "3D").forEach { (is3d, label) ->
                                val active = tilt3d == is3d
                                Surface(
                                    onClick = {
                                        tilt3d = is3d
                                        showViewMenu = false
                                        mapboxMap.flyTo(CameraOptions.Builder().pitch(if (is3d) 45.0 else 0.0).build(), mapAnimationOptions { duration(400) })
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
                        listOf(
                            Style.MAPBOX_STREETS to "Standard",
                            Style.DARK to "Night",
                            Style.SATELLITE_STREETS to "Satellite",
                        ).forEach { (uri, label) ->
                            val active = selectedStyleUri == uri
                            Surface(
                                onClick = {
                                    selectedStyleUri = uri
                                    showViewMenu = false
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (active) Coral.copy(alpha = 0.18f) else Color.Transparent,
                                contentColor = pillText,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(label, Modifier.padding(horizontal = 10.dp, vertical = 8.dp), fontFamily = Manrope, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 13.sp)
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
                    Icon(Iconsax.Outline.Layer, "Map view", tint = if (showViewMenu || tilt3d || traffic) Ink else pillText, modifier = Modifier.size(25.dp))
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
                        Icon(Iconsax.Outline.Gps, "Locate all members", tint = pillText, modifier = Modifier.size(25.dp))
                    }
                }
            }
        }
    }
}

private fun installOverlayLayers(style: Style, dark: Boolean, trafficEnabled: Boolean = false) {
    style.addSource(vectorSource(TRAFFIC_SOURCE) { url("mapbox://mapbox.mapbox-traffic-v1") })
    style.addLayer(
        lineLayer(TRAFFIC_LAYER, TRAFFIC_SOURCE) {
            sourceLayer("traffic")
            lineWidth(3.0)
            lineColor(
                match {
                    get { literal("congestion") }
                    literal("low"); literal("#16A34A")
                    literal("moderate"); literal("#F59E0B")
                    literal("heavy"); literal("#EA580C")
                    literal("severe"); literal("#DC2626")
                    literal("rgba(0,0,0,0)")
                }
            )
            visibility(if (trafficEnabled) Visibility.VISIBLE else Visibility.NONE)
        }
    )
    style.addSource(geoJsonSource("wf-route") { featureCollection(FeatureCollection.fromFeatures(emptyList())) })
    style.addLayer(lineLayer("wf-route-line", "wf-route") {
        lineWidth(5.0)
        lineColor(match {
            get { literal("trafficLevel") }
            literal("HEAVY"); literal("#DC2626")
            literal("SLOW"); literal("#F59E0B")
            literal("CLEAR"); literal("#16A34A")
            literal("#2563EB")
        })
    })
    style.addSource(geoJsonSource(ACCURACY_SOURCE) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })
    style.addSource(geoJsonSource(HEADING_SOURCE) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })
    style.addSource(geoJsonSource(PIN_SOURCE) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })

    val fillMatch = match {
        get { literal("kind") }
        literal("self"); literal(if (dark) "rgba(96,165,250,0.16)" else "rgba(37,99,235,0.13)")
        literal("stale"); literal(if (dark) "rgba(180,165,180,0.13)" else "rgba(90,75,92,0.10)")
        literal("bubble"); literal(if (dark) "rgba(255,89,106,0.22)" else "rgba(255,89,106,0.14)")
        literal(if (dark) "rgba(255,89,106,0.16)" else "rgba(255,89,106,0.13)")
    }
    val lineMatch = match {
        get { literal("kind") }
        literal("self"); literal(if (dark) "#8C527D" else "#46273F")
        literal("stale"); literal(if (dark) "#A896AA" else "#5A4B5C")
        literal("bubble"); literal("#FF596A")
        literal("#FF596A")
    }
    style.addLayer(fillLayer(ACCURACY_FILL_LAYER, ACCURACY_SOURCE) { fillColor(fillMatch); fillAntialias(true) })
    style.addLayer(lineLayer(ACCURACY_LINE_LAYER, ACCURACY_SOURCE) { lineColor(lineMatch); lineWidth(1.6); lineOpacity(0.55) })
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
        symbolSortKey(Expression.get("sort"))
        iconAllowOverlap(true)
        iconIgnorePlacement(true)
    })
}
