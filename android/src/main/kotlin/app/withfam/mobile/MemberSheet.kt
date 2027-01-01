package app.withfam.mobile

import io.github.rabehx.iconsax.outline.Car
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription

import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import io.github.rabehx.iconsax.filled.*

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.Manrope
import app.withfam.mobile.ui.WithFamMotion
import app.withfam.mobile.ui.WithFamTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Sleek Coral Pop v2 Member Detail overlay shown when tapping a pin on the map
 * or a member row in the bottom sheet. Leaves the live map visible at the top
 * with an overlapping avatar, clean status cards, and a pinned horizontal action bar.
 */
@Composable
fun MemberDetailOverlay(
    m: FamilyModel,
    person: Person,
    pin: Pin,
    selfPin: Pin?,
    age: Long,
    onRefresh: () -> Unit,
    onOpenJourneys: () -> Unit,
    onBack: () -> Unit,
    members: List<Person>,
    detached: Boolean,
    onRecenter: () -> Unit,
    memberIndex: Int = 0,
    memberCount: Int = 1,
    onSwipeMember: ((Int) -> Unit)? = null,
    onRouteEstimate: (RouteTrafficEstimate?) -> Unit = {},
    onViewRoute: () -> Unit = {},
) {
    val context = LocalContext.current
    val dark = WithFamTheme.isDark
    val colors = MaterialTheme.colorScheme
    val isSelf = person.id == "self"
    val isPeerBubbled = BubblePrivacy.isPeerBubbled(person)
    val isSelfBubbled = isSelf && m.family?.isMyBubbleActive() == true

    val wfColors = WithFamTheme.colors
    val sheetBg = colors.surface
    val cardBg = wfColors.cardSurface
    val glass = wfColors.glassSurface
    val border = wfColors.glassBorder
    val accent = if (isSelf) wfColors.selfAccent else Coral
    val saver = remember { EncryptedCheckInQueueStore(context.applicationContext).preferences.getBoolean("travelDataSaver",false) }
    val fresh = age in 0..120
    val freshnessLabel = formatLastUpdated(age, verbose = true)

    // Roughly one street segment. Avoid repeating network lookups for GPS jitter.
    val streetX = (pin.lon * 2000).roundToInt()
    val streetY = (pin.lat * 2000).roundToInt()
    var fullAddress by remember(person.id, streetX, streetY) { mutableStateOf<String?>(null) }
    var addressLoaded by remember(person.id, streetX, streetY) { mutableStateOf(false) }
    var showSavePlace by remember { mutableStateOf(false) }
    var placeName by remember { mutableStateOf("") }
    var savingPlace by remember { mutableStateOf(false) }
    var savedMsg by remember { mutableStateOf<String?>(null) }
    var savedIsError by remember { mutableStateOf(false) }
    var routeEstimate by remember(person.id) { mutableStateOf<RouteTrafficEstimate?>(null) }
    var elocPin by remember(person.id, streetX, streetY) { mutableStateOf<String?>(null) }
    var routeStops by remember(person.id) { mutableStateOf<List<RoutePoiItem>>(emptyList()) }

    val matchedPlace = remember(m.places, pin.lat, pin.lon, isPeerBubbled) {
        if (isPeerBubbled) null else m.matchPlace(pin.lat, pin.lon)
    }
    val memberUidForRoute = if (isSelf) m.currentUid else person.id
    var manualDestId by remember(person.id) { mutableStateOf<String?>(null) }
    var routePickerOpen by remember(person.id) { mutableStateOf(false) }
    val otherPlaces = remember(m.places, matchedPlace, isPeerBubbled) {
        if (isPeerBubbled) emptyList() else m.places.filter { it.id != matchedPlace?.id }
    }
    val targetDestPlace = remember(m.places, m.lateArrivalAlerts, matchedPlace, memberUidForRoute, manualDestId, pin.lat, pin.lon, isPeerBubbled) {
        if (isPeerBubbled) return@remember null
        val manual = manualDestId?.let { id -> m.places.firstOrNull { it.id == id && it.id != matchedPlace?.id } }
        val latePlaceId = m.lateArrivalAlerts.firstOrNull { it.pattern.subject == memberUidForRoute }?.pattern?.placeId
        val fromLate = latePlaceId?.let { id -> m.places.firstOrNull { it.id == id && it.id != matchedPlace?.id } }
        val homeFallback = m.places.firstOrNull {
            it.label.equals("Home", ignoreCase = true) && it.id != matchedPlace?.id
        }
        // Only auto-route to an overdue late-arrival place or back to Home.
        // Never draw an unsolicited route away from Home to another saved place.
        val chosen = manual ?: fromLate ?: homeFallback
        chosen?.takeIf {
            ArrivalEngine.haversineMeters(pin.lat, pin.lon, it.lat, it.lon) > maxOf(it.radiusMeters + 150.0, 250.0)
        }
    }
    LaunchedEffect(person.id, fresh, manualDestId, targetDestPlace?.id, isPeerBubbled, (pin.lat * 400).roundToInt(), (pin.lon * 400).roundToInt()) {
        val dest = targetDestPlace
        if (isPeerBubbled || dest == null || !fresh || (saver && manualDestId == null)) {
            routeEstimate = null
            onRouteEstimate(null)
            return@LaunchedEffect
        }
        val est = fetchRouteTraffic(pin.lat, pin.lon, dest.lat, dest.lon, dest.label)
        routeEstimate = est
        onRouteEstimate(est)
    }
    DisposableEffect(person.id) {
        onDispose { onRouteEstimate(null) }
    }
    val arrivedAt = remember(m.events, matchedPlace, person.id, pin.lat, pin.lon, pin.time, pin.speed, isPeerBubbled) {
        if (isPeerBubbled) null else m.staySince(person.id, pin, matchedPlace)
    }
    val canRemoveMatched = matchedPlace != null && m.currentUid != null && matchedPlace.createdBy == m.currentUid

    LaunchedEffect(person.id, streetX, streetY, isPeerBubbled) {
        if (isPeerBubbled) {
            elocPin = null
            fullAddress = null
            addressLoaded = true
            return@LaunchedEffect
        }
        val rev = mapplsReverseGeocode(pin.lat, pin.lon)
        elocPin = rev?.mapplsPin
        val mapplsAddr = rev?.formattedAddress?.takeIf { addr -> addr.count { it == ',' } >= 3 }
        fullAddress = mapplsAddr ?: withContext(Dispatchers.IO) {
            lookupAddress(context.applicationContext, pin.lat, pin.lon)
        } ?: rev?.formattedAddress
        addressLoaded = true
    }

    LaunchedEffect(routeEstimate?.encodedGeometry) {
        val geom = routeEstimate?.encodedGeometry.orEmpty()
        if (saver || geom.isBlank()) {
            routeStops = emptyList()
            return@LaunchedEffect
        }
        val fuel = mapplsPoiAlongRoute(geom, "TRNPMP", "Fuel", bufferMeters = 500, limit = 2)
        val hosp = mapplsPoiAlongRoute(geom, "HLTHSP", "Hospital", bufferMeters = 600, limit = 2)
            .ifEmpty { mapplsPoiAlongRoute(geom, "HSP", "Hospital", bufferMeters = 600, limit = 2) }
        routeStops = (hosp + fuel).take(3)
    }

    val coords = remember(pin.lat, pin.lon) { String.format(Locale.US, "%.5f, %.5f", pin.lat, pin.lon) }
    val distanceText = remember(selfPin, pin) {
        if (isSelf || selfPin == null) null else {
            val m = separation(selfPin, pin)
            if (m < 1000f) "${m.roundToInt()} m"
            else String.format(Locale.US, "%.1f km", m / 1000f)
        }
    }
    val movement = pin.sheetMovement(age, matchedPlace, includeHeading = true)

    val inset = WindowInsets.systemBars.asPaddingValues()
    val density = LocalDensity.current
    val screenHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }.coerceAtLeast(1f)
    val peekFraction = if (isSelf) 0.255f else 0.33f
    val expandedFraction = 0.71f
    val sheetFraction = remember(person.id) { Animatable(peekFraction) }
    var sheetExpanded by remember(person.id) { mutableStateOf(false) }
    val sheetScope = rememberCoroutineScope()
    val detailScroll = rememberScrollState()

    fun snapDetail(expand: Boolean) {
        sheetExpanded = expand
        sheetScope.launch {
            sheetFraction.animateTo(
                targetValue = if (expand) expandedFraction else peekFraction,
                animationSpec = WithFamMotion.spatialSpring(),
            )
            if (!expand) detailScroll.animateScrollTo(0)
        }
    }

    // Automatically expand smoothly when the user scrolls down inside the detail content.
    LaunchedEffect(detailScroll.isScrollInProgress, detailScroll.value) {
        if (detailScroll.isScrollInProgress && detailScroll.value > 24 && !sheetExpanded) {
            snapDetail(true)
        }
    }

    val dragState = rememberDraggableState { delta ->
        sheetScope.launch {
            val next = (sheetFraction.value - delta / screenHeightPx).coerceIn(peekFraction, expandedFraction)
            sheetFraction.snapTo(next)
        }
    }

    val swipeThresholdPx = with(density) { 64.dp.toPx() }
    val latestOnSwipe by rememberUpdatedState(onSwipeMember)
    val latestMemberCount by rememberUpdatedState(memberCount)
    val swipeOffsetX = remember { Animatable(0f) }
    LaunchedEffect(person.id) { swipeOffsetX.snapTo(0f) }
    var swipeTriggered by remember { mutableStateOf(false) }
    val horizontalDragState = rememberDraggableState { delta ->
        if (latestMemberCount > 1 && latestOnSwipe != null) {
            sheetScope.launch {
                val next = (swipeOffsetX.value + delta * 0.55f).coerceIn(-swipeThresholdPx * 1.6f, swipeThresholdPx * 1.6f)
                swipeOffsetX.snapTo(next)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Floating top bar over the live map (Back · Name + freshness · Refresh)
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = inset.calculateTopPadding() + 8.dp, start = 14.dp, end = 14.dp),
            shape = RoundedCornerShape(24.dp),
            color = glass,
            border = BorderStroke(1.dp, border),
            shadowElevation = 6.dp,
        ) {
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = onBack,
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SmallCanvasIcon("back", colors.onSurface)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (isSelf) "Your location" else person.name,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 16.sp,
                    )
                    Text(freshnessLabel, style = MaterialTheme.typography.bodySmall, color = if(fresh) colors.onSurfaceVariant else wfColors.statusWarning)
                }
                Surface(
                    onClick = onRefresh,
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SmallCanvasIcon("refresh", colors.onSurface)
                    }
                }
            }
        }

        if (members.size > 1 || detached) {
            Column(Modifier.align(Alignment.TopEnd)
                .padding(top=inset.calculateTopPadding()+88.dp,end=12.dp)
                .heightIn(max=LocalConfiguration.current.screenHeightDp.dp * .29f)
                .verticalScroll(rememberScrollState()).padding(4.dp),
                horizontalAlignment=Alignment.End, verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if (detached) Surface(onClick=onRecenter,shape=CircleShape,color=glass,shadowElevation=3.dp) {
                    Text("Recenter",Modifier.padding(14.dp),style=MaterialTheme.typography.labelLarge)
                }
                members.forEachIndexed { index, member ->
                    if (index != memberIndex) Surface(
                        onClick={ onSwipeMember?.invoke(index-memberIndex) },
                        modifier=Modifier.size(48.dp).semantics { contentDescription="Show "+member.name },
                        shape=CircleShape,color=cardBg,shadowElevation=3.dp
                    ) {
                        Box(contentAlignment=Alignment.Center) {
                            Avatar(member, if(member.id=="self") wfColors.selfAccent else Ink, 41.dp)
                        }
                    }
                }
            }
        }

        // Compact peek detail sheet (~25.5-33% height) hides the duplicate overlapping avatar
        // while the map pin is right above; pulling up (~60%) smoothly fades & scales it in.
        val expandProgress = ((sheetFraction.value - peekFraction) / (expandedFraction - peekFraction)).coerceIn(0f, 1f)
        val avatarTopSpace = 34.dp * expandProgress
        val contentTopClearance = 10.dp + (28.dp * expandProgress)

        // Ultra-clean floating 1-tap emoji quick-ping pills right above the bottom sheet.
        val screenHeightDp = LocalConfiguration.current.screenHeightDp.dp
        val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
        var activePill by remember(person.id) { mutableStateOf<String?>(null) }
        val quickPings = remember {
            listOf(
                "🛵 On my way",
                "📍 Reached safely",
                "📞 Call me now",
                "❓ Are you safe?",
                "⏰ Running late",
                "🚦 Stuck in traffic",
                "🙋 Wait for me",
                "🚗 Pick me up?",
                "⚠️ Low battery",
                "👍 Everything OK?",
            )
        }
        LaunchedEffect(activePill) {
            if (activePill != null) {
                kotlinx.coroutines.delay(900L)
                activePill = null
            }
        }

        if (!isSelf && expandProgress < 0.45f) {
            val barAlpha = (1f - expandProgress * 2.2f).coerceIn(0f, 1f)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = (screenHeightDp * sheetFraction.value) + 12.dp)
                    .fillMaxWidth()
                    .graphicsLayer { alpha = barAlpha }
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickPings.forEach { label ->
                    val highlighted = activePill == label
                    val pillBg = if (highlighted) {
                        if (WithFamTheme.isDark) Color(0xFF471C28) else Color(0xFFFFE5EA)
                    } else {
                        WithFamTheme.colors.cardSurface
                    }
                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            activePill = label
                            m.sendCircleMessage(person.id, person.name, label)
                        },
                        shape = CircleShape,
                        color = pillBg,
                        border = BorderStroke(1.dp, if (highlighted) Coral else border),
                        shadowElevation = 5.dp,
                    ) {
                        Text(
                            text = label,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                    }
                }
            }
        }

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(sheetFraction.value)
                .draggable(
                    orientation = Orientation.Vertical,
                    state = dragState,
                    onDragStopped = { velocity ->
                        val mid = (peekFraction + expandedFraction) / 2f
                        val shouldExpand = when {
                            velocity < -300f -> true
                            velocity > 300f -> false
                            else -> sheetFraction.value >= mid
                        }
                        snapDetail(shouldExpand)
                    },
                ),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = avatarTopSpace)
                    .shadow(18.dp, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)),
                shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
                color = sheetBg,
            ) {
                Column(Modifier.fillMaxSize().then(if(isSelf) Modifier.navigationBarsPadding() else Modifier)) {
                    Box(Modifier.fillMaxWidth().clickable(onClickLabel=if(sheetExpanded) "Collapse details" else "Expand details") {
                        snapDetail(!sheetExpanded)
                    }.padding(top=contentTopClearance,bottom=12.dp),contentAlignment=Alignment.Center) {
                        Box(Modifier.width(42.dp).height(4.dp).background(colors.onSurfaceVariant.copy(alpha=.32f),CircleShape))
                    }

                    // Scrollable detail body (clipped strictly below the avatar);
                    // swipe left/right anywhere here to jump to next/previous family member.
                    Column(
                        Modifier
                            .weight(1f)
                            .graphicsLayer { translationX = swipeOffsetX.value }
                            .then(
                                if (memberCount > 1 && onSwipeMember != null) {
                                    Modifier.draggable(
                                        orientation = Orientation.Horizontal,
                                        state = horizontalDragState,
                                        onDragStarted = { swipeTriggered = false },
                                        onDragStopped = { velocity ->
                                            if (swipeTriggered) return@draggable
                                            val deltaX = swipeOffsetX.value
                                            android.util.Log.i("WithFamSwipe", "person=${person.name} idx=$memberIndex deltaX=$deltaX vel=$velocity")
                                            when {
                                                velocity < -350f || deltaX <= -swipeThresholdPx -> {
                                                    swipeTriggered = true
                                                    sheetScope.launch { swipeOffsetX.snapTo(0f) }
                                                    latestOnSwipe?.invoke(1)
                                                }
                                                velocity > 350f || deltaX >= swipeThresholdPx -> {
                                                    swipeTriggered = true
                                                    sheetScope.launch { swipeOffsetX.snapTo(0f) }
                                                    latestOnSwipe?.invoke(-1)
                                                }
                                                else -> sheetScope.launch {
                                                    swipeOffsetX.animateTo(
                                                        0f,
                                                        WithFamMotion.quickSpring(),
                                                    )
                                                }
                                            }
                                        },
                                    )
                                } else Modifier
                            )
                            .verticalScroll(detailScroll)
                            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Name + freshness dot + Battery pill row
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                person.name,
                                style = MaterialTheme.typography.headlineMedium,
                                fontSize = 26.sp,
                                modifier = Modifier.weight(1f,fill=false),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Box(
                                Modifier.size(9.dp).background(
                                    if (fresh) wfColors.statusLive else wfColors.statusWarning,
                                    CircleShape,
                                )
                            )
                            pin.battery?.let { pct ->
                                val charging = pin.charging == true
                                val levelColor = when {
                                    pct <= BatteryHealth.LOW_THRESHOLD_PERCENT -> Color(0xFFDC2626)
                                    pct <= 40 -> Color(0xFFD97706)
                                    else -> Color(0xFF16A34A)
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = levelColor.copy(alpha = if (WithFamTheme.isDark) 0.20f else 0.12f),
                                    border = BorderStroke(1.dp, levelColor.copy(alpha = 0.45f)),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        BatteryGaugeIcon(
                                            percent = pct,
                                            charging = charging,
                                            modifier = Modifier.size(width = 20.dp, height = 11.dp),
                                            outlineColor = levelColor,
                                        )
                                        Text(
                                            if (charging) "$pct% charging" else "$pct%",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = levelColor,
                                        )
                                    }
                                }
                            }
                        }

                        if (isPeerBubbled || isSelfBubbled) {
                            Surface(
                                shape = CircleShape,
                                color = Coral.copy(alpha = if (WithFamTheme.isDark) 0.22f else 0.12f),
                                border = BorderStroke(1.dp, Coral.copy(alpha = 0.45f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Iconsax.Outline.ShieldTick, null, Modifier.size(16.dp), tint = Coral)
                                    Text(
                                        if (isSelfBubbled) "Bubble on · Others see ~1 km" else "Bubble · ~1 km",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Coral,
                                    )
                                }
                            }
                        }

                        // Keep the place and time visible even when the address is long.
                        if (isPeerBubbled) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Approximate area (~1 km)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 17.sp,
                                )
                                Text(
                                    "${person.name} has Bubble turned on. Exact street, speed, and heading are hidden. SOS always overrides Bubble.",
                                    fontSize = 13.sp,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        } else {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                matchedPlace?.let { if (fresh) "At ${it.label}" else "Last seen at ${it.label}" }
                                    ?: fullAddress
                                    ?: if (addressLoaded) "Address unavailable" else "Looking up address…",
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 17.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (arrivedAt != null && fresh) {
                                Text(
                                    formatSinceTime(arrivedAt),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        if (matchedPlace != null) androidx.compose.foundation.Image(
                            painterResource(placeArt(matchedPlace.label)),null,Modifier.size(58.dp))
                        }
                        Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            if (matchedPlace != null && fullAddress != null) {
                                Text(fullAddress!!, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                buildString {
                                    if (fullAddress == null && matchedPlace == null && addressLoaded) append("$coords · ")
                                    append("Within about ${pin.accuracy.roundToInt()} m")
                                    distanceText?.let { append(" · $it away") }
                                },
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant,
                            )
                            elocPin?.let { code ->
                                var elocCopied by remember(code) { mutableStateOf(false) }
                                Surface(
                                    onClick = {
                                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("WithFam eLoc", code))
                                        elocCopied = true
                                    },
                                    shape = CircleShape,
                                    color = colors.surfaceContainerLow,
                                    border = BorderStroke(1.dp, border),
                                ) {
                                    Text(
                                        if (elocCopied) "eLoc copied: $code" else "eLoc: $code · Tap to copy",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                            if (!fresh && pin.battery in 0..14 && pin.charging == false) {
                                Text("Low battery. Location updates may be paused.", color = wfColors.statusWarning)
                            }
                            if (movement != null) {
                                val modeAnim = remember(pin.travel, pin.speed, age) {
                                    travelAnimationRes(pin.travel ?: Travel.estimate(pin.speed))
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = Coral.copy(alpha = if (WithFamTheme.isDark) 0.18f else 0.10f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(
                                            start = if (modeAnim != null) 4.dp else 10.dp,
                                            end = 10.dp,
                                            top = 2.dp,
                                            bottom = 2.dp,
                                        ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (modeAnim != null) {
                                            TravelModeStaticIcon(drawableRes = modeAnim, size = 26.dp)
                                        }
                                        Text(
                                            movement,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.onSurface,
                                        )
                                    }
                                }
                            }
                            val traffic = remember(pin.lat, pin.lon, pin.speed, pin.travel, age, matchedPlace) {
                                assessTraffic(pin, age, matchedPlace != null)
                            }
                            if (traffic != null) {
                                Spacer(Modifier.height(2.dp))
                                TrafficBadgePill(traffic)
                            }
                        }
                        }

                        // Action Card 1: Shared circle Saved Place (Firestore, PRD FR-15)
                        if (!isPeerBubbled && (matchedPlace == null || canRemoveMatched)) DetailRowCard(
                            iconKind = "place",
                            title = if (matchedPlace != null) "Manage ${matchedPlace.label}" else "Save this place",
                            subtitle = if (matchedPlace != null) {
                                "Added by ${if (canRemoveMatched) "you" else matchedPlace.createdByName} · ${matchedPlace.radiusMeters.toInt()} m zone"
                            } else {
                                "Share this spot with your circle."
                            },
                            cardBg = cardBg,
                            border = border,
                            accent = accent,
                            onClick = { showSavePlace = !showSavePlace },
                        )

                        if (showSavePlace && !isPeerBubbled) {
                            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = cardBg, border = BorderStroke(1.dp, border)) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (matchedPlace != null && canRemoveMatched) {
                                        OutlinedButton(
                                            onClick = {
                                                m.deletePlace(matchedPlace.id)
                                                showSavePlace = false
                                                savedMsg = "Removed \"${matchedPlace.label}\"."
                                                savedIsError = false
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text("Remove \"${matchedPlace.label}\"", color = colors.error)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("Home", "Office", "College").forEach { preset ->
                                            OutlinedButton(
                                                onClick = { placeName = preset },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            ) { Text(preset, fontSize = 12.sp, color = colors.onSurface) }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        FamField(
                                            value = placeName,
                                            onValueChange = { placeName = it },
                                            modifier = Modifier.weight(1f),
                                            singleLine = false, maxLines = 3,
                                            label = { Text("Place name") },
                                        )
                                        ClayButton(
                                            label = if (savingPlace) "…" else "Save",
                                            enabled = !savingPlace && placeName.isNotBlank() && m.family?.id != null,
                                            height = 46.dp,
                                            horizontalPadding = 16.dp,
                                            fillWidth = false,
                                            modifier = Modifier.widthIn(min = 78.dp),
                                            onClick = {
                                                val trimmed = placeName.trim()
                                                savingPlace = true
                                                savedMsg = null
                                                m.addPlace(trimmed, pin.lat, pin.lon, 100.0) { ok, err ->
                                                    savingPlace = false
                                                    if (ok) {
                                                        savedMsg = "Saved \"$trimmed\" for your circle."
                                                        savedIsError = false
                                                        placeName = ""
                                                        showSavePlace = false
                                                    } else {
                                                        savedMsg = err ?: "Couldn’t save place."
                                                        savedIsError = true
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        savedMsg?.let {
                            Text(
                                it,
                                fontSize = 12.sp,
                                color = if (savedIsError) colors.error else Color(0xFF1F9D55),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        val uid = if (isSelf) m.currentUid else person.id
                        val memberLateAlerts = m.lateArrivalAlerts.filter { it.pattern.subject == uid }
                        if (memberLateAlerts.isNotEmpty()) {
                            LateArrivalsCard(
                                alerts = memberLateAlerts,
                                members = m.family?.people.orEmpty(),
                                pins = m.pins + listOfNotNull(pin.takeIf { isSelf }),
                                places = m.places,
                            )
                        }

                        // Optional manual destination picker ("Check route to…") so users can
                        // check traffic to any saved place without auto-routing away from Home.
                        if (otherPlaces.isNotEmpty()) {
                            Box {
                                Surface(
                                    onClick = { routePickerOpen = true },
                                    shape = RoundedCornerShape(50),
                                    color = colors.surfaceContainerLow,
                                    border = BorderStroke(1.dp, border),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Iconsax.Outline.Routing, null, Modifier.size(15.dp), tint = Coral)
                                        Text(
                                            if (manualDestId != null && targetDestPlace != null) "Route to ${targetDestPlace.label} · Change"
                                            else "Check route to…",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onSurface,
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = routePickerOpen,
                                    onDismissRequest = { routePickerOpen = false },
                                ) {
                                    otherPlaces.forEach { place ->
                                        DropdownMenuItem(
                                            text = { Text(place.label) },
                                            onClick = {
                                                manualDestId = place.id
                                                routePickerOpen = false
                                            },
                                        )
                                    }
                                    if (manualDestId != null) {
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = { Text("Clear route", color = colors.error) },
                                            onClick = {
                                                manualDestId = null
                                                routePickerOpen = false
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Real Mappls Traffic ETA & multi-segment congestion card
                        routeEstimate?.let { est ->
                            RouteTrafficCard(
                                estimate = est,
                                onViewRoute = {
                                    snapDetail(false)
                                    onViewRoute()
                                },
                            )
                            if (routeStops.isNotEmpty()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(18.dp),
                                    color = colors.surfaceContainerLow,
                                    border = BorderStroke(1.dp, border),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            "Along this route",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.onSurfaceVariant,
                                        )
                                        routeStops.forEach { stop ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        val coords = String.format(Locale.US, "%.6f,%.6f", stop.lat, stop.lon)
                                                        val dirUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$coords")
                                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, dirUri)) }
                                                    }
                                                    .padding(vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Text(
                                                    stop.categoryLabel,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Coral,
                                                )
                                                Text(
                                                    stop.name,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                stop.distanceMeters?.let { dist ->
                                                    Text(
                                                        formatRouteDistance(dist.toDouble()),
                                                        fontSize = 11.sp,
                                                        color = colors.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Action Card 2: Automatic rides & trip history
                        if (isSelf) DetailRowCard(
                            iconKind = "car",
                            title = "Driving & trips",
                            subtitle = "Your weekly report and saved rides",
                            cardBg = cardBg,
                            border = border,
                            accent = accent,
                            onClick = onOpenJourneys,
                        )

                        // Honest note on freshness (PRD principle 2)
                        if (!fresh) Text(
                            "This location is over 2 minutes old. Check in directly if you’re concerned.",
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp,
                        )

                        // Honest OS guidance when a family member isn't picking up at Home (PRD FR-53).
                        if (!isSelf && (matchedPlace != null || !fresh)) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = colors.surfaceContainerLow,
                                border = BorderStroke(1.dp, border),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            "Not answering · Phone on silent?",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.onSurface,
                                        )
                                        Text(
                                            "Ring works if enabled in their Settings, or open Find My Device.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        ClayButton(
                                            label = "Ring phone",
                                            height = 38.dp,
                                            modifier = Modifier.weight(1f),
                                            onClick = { m.ringMemberPhone(person.id, person.name) },
                                        )
                                        ClayOutlineButton(
                                            label = "Find My Device",
                                            height = 38.dp,
                                            fillWidth = false,
                                            onClick = { openFindMyDevice(context) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Pinned horizontal quick-action bar for other family members (Directions · Call · WhatsApp)
                    val peerPhone = person.phone?.let(::profilePhone)
                    if (!isSelf && (!isPeerBubbled || peerPhone != null)) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = cardBg,
                            border = BorderStroke(0.5.dp, border),
                            shadowElevation = 8.dp,
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (!isPeerBubbled) ActionPill(
                                    label = "Directions",
                                    icon = "directions",
                                    tint = accent,
                                    border = border,
                                    bg = sheetBg,
                                ) {
                                    val uri = Uri.parse(
                                        "https://www.google.com/maps/dir/?api=1&destination=${
                                            String.format(Locale.US, "%.6f,%.6f", pin.lat, pin.lon)
                                        }"
                                    )
                                    val mapsIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                                        setPackage("com.google.android.apps.maps")
                                    }
                                    runCatching { context.startActivity(mapsIntent) }
                                        .onFailure { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } }
                                }
                                peerPhone?.let { number ->
                                    ActionPill(label = "Call", icon = "call", tint = colors.onSurface, border = border, bg = sheetBg) {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",number,null))) }
                                    }
                                    ActionPill(label = "WhatsApp", icon = "message", tint = colors.onSurface, border = border, bg = sheetBg) {
                                        openWhatsApp(context,number,"Hey ${person.name}, is everything okay?")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Overlapping avatar straddles the sheet edge only as the user pulls/scrolls up.
            if (expandProgress > 0.02f) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer {
                            alpha = expandProgress
                            val s = 0.55f + 0.45f * expandProgress
                            scaleX = s
                            scaleY = s
                        }
                        .shadow(8.dp, CircleShape),
                ) {
                    Avatar(person, accent, 68.dp)
                }
            }
        }
    }
}

@Composable
private fun DetailRowCard(
    iconKind: String,
    title: String,
    subtitle: String,
    cardBg: Color,
    border: Color,
    accent: Color,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = cardBg,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accent.copy(alpha = 0.12f),
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    SmallCanvasIcon(iconKind, accent)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = colors.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: String,
    tint: Color,
    border: Color,
    bg: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = bg,
        border = BorderStroke(1.dp, border),
        shadowElevation = 1.dp,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            SmallCanvasIcon(icon, tint)
            Text(label, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = tint)
        }
    }
}

@Composable
internal fun SmallCanvasIcon(kind: String, tint: Color) {
    if (kind == "directions") {
        Icon(
            painter = painterResource(R.drawable.ic_solar_directions),
            contentDescription = "Directions",
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        return
    }
    val res = when (kind) {
        "back" -> Iconsax.Outline.ArrowLeft2
        "refresh" -> Iconsax.Outline.Refresh
        "place" -> Iconsax.Outline.Location
        "car" -> Iconsax.Outline.Car
        "call" -> Iconsax.Outline.Call
        "message" -> Iconsax.Outline.Message
        else -> Iconsax.Outline.Location
    }
    Icon(
        imageVector = res,
        contentDescription = kind,
        tint = tint,
        modifier = Modifier.size(20.dp),
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun MissingLocationSheet(
    person: Person,
    busy: Boolean,
    refreshFailed: Boolean,
    refresh: () -> Unit,
    close: () -> Unit,
) {
    val self = person.id == "self"
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = close,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (self) Text("Your location", style = MaterialTheme.typography.titleLarge)
            else ContactLine(person)
            Text(
                when {
                    refreshFailed -> "Couldn’t update the map. Check your connection and try again."
                    self -> "Waiting for this phone to find your location."
                    !person.sharesLocation -> "Location sharing is off for this member."
                    else -> "Waiting for a new location from ${person.name}. Their pin will appear when it arrives."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Primary(if (busy) "Refreshing…" else "Refresh map", !busy, refresh)
        }
    }
}
