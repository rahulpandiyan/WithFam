package app.withfam.mobile

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.Manrope
import app.withfam.mobile.ui.WithFamMotion
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

internal const val MEMBER_SHEET_PEEK_SELF = 0.295f
internal const val MEMBER_SHEET_PEEK_PEER = 0.39f
private const val MEMBER_SHEET_EXPANDED = 0.76f

/**
 * Splits a raw reverse-geocoded address into a crisp 1-line headline and optional sub-address.
 * Avoids showing bare state+PIN when street/locality segments are present.
 */
private fun splitAddressHeadline(shortArea: String?, fullAddress: String?): Pair<String?, String?> {
    val cleanFull = fullAddress?.trim()?.takeIf { it.isNotBlank() }
    val cleanShort = shortArea?.trim()?.takeIf { it.isNotBlank() }
    if (cleanShort != null) {
        val secondary = cleanFull?.takeIf { !it.equals(cleanShort, ignoreCase = true) }
        return cleanShort to secondary
    }
    if (cleanFull == null) return null to null
    val parts = cleanFull.split(",").map { it.trim() }.filter { it.isNotBlank() }
    if (parts.size <= 2) return cleanFull to null
    // Drop trailing "India" when choosing a compact headline if we have richer local segments.
    val localParts = if (parts.last().equals("India", ignoreCase = true) && parts.size > 2) parts.dropLast(1) else parts
    val headline = localParts.take(2).joinToString(", ")
    val remaining = cleanFull.removePrefix(headline).trimStart(',', ' ').ifBlank { null }
    return headline to remaining
}

/**
 * Modern Apple-HIG + Coral Pop v2 Member Detail Sheet shown when tapping a pin on the map
 * or a member row. Keeps the member identity pinned, groups actions into clear inset cards,
 * eliminates the overlapping duplicate avatar, and preserves floating emoji quick-ping pills.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    val wfColors = WithFamTheme.colors
    val isSelf = person.id == "self"
    val isPeerBubbled = BubblePrivacy.isPeerBubbled(person)
    val isSelfBubbled = isSelf && m.family?.isMyBubbleActive() == true

    val sheetBg = colors.surface
    val cardBg = wfColors.cardSurface
    val glass = wfColors.glassSurface
    val border = wfColors.glassBorder
    val dividerColor = colors.outlineVariant.copy(alpha = if (dark) 0.40f else 0.55f)
    val accent = if (isSelf) wfColors.selfAccent else Coral
    val saver = remember {
        EncryptedCheckInQueueStore(context.applicationContext).preferences.getBoolean("travelDataSaver", false)
    }
    val fresh = age in 0..120
    val freshnessLabel = formatLastUpdated(age, verbose = true)

    // Roughly one street segment; avoid repeating network lookups for GPS jitter.
    val streetX = (pin.lon * 2000).roundToInt()
    val streetY = (pin.lat * 2000).roundToInt()
    var shortArea by remember(person.id, streetX, streetY) { mutableStateOf<String?>(null) }
    var fullAddress by remember(person.id, streetX, streetY) { mutableStateOf<String?>(null) }
    var addressLoaded by remember(person.id, streetX, streetY) { mutableStateOf(false) }
    var showSavePlace by remember { mutableStateOf(false) }
    var placeName by remember { mutableStateOf("") }
    var savingPlace by remember { mutableStateOf(false) }
    var savedMsg by remember { mutableStateOf<String?>(null) }
    var savedIsError by remember { mutableStateOf(false) }
    var routeEstimate by remember(person.id) { mutableStateOf<RouteTrafficEstimate?>(null) }
    var routeLoading by remember(person.id) { mutableStateOf(false) }
    var routeError by remember(person.id) { mutableStateOf<String?>(null) }
    var routeRetryTick by remember(person.id) { mutableIntStateOf(0) }
    val mapboxToken = remember(context) {
        runCatching { context.getString(R.string.mapbox_access_token) }.getOrNull()
    }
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
    val targetDestPlace = remember(
        m.places, m.lateArrivalAlerts, matchedPlace, memberUidForRoute, manualDestId, pin.lat, pin.lon, isPeerBubbled,
    ) {
        if (isPeerBubbled) return@remember null
        val manual = manualDestId?.let { id -> m.places.firstOrNull { it.id == id && it.id != matchedPlace?.id } }
        val latePlaceId = m.lateArrivalAlerts.firstOrNull { it.pattern.subject == memberUidForRoute }?.pattern?.placeId
        val fromLate = latePlaceId?.let { id -> m.places.firstOrNull { it.id == id && it.id != matchedPlace?.id } }
        val homeFallback = m.places.firstOrNull {
            it.label.equals("Home", ignoreCase = true) && it.id != matchedPlace?.id
        }
        val chosen = manual ?: fromLate ?: homeFallback
        chosen?.takeIf {
            ArrivalEngine.haversineMeters(pin.lat, pin.lon, it.lat, it.lon) > maxOf(it.radiusMeters + 150.0, 250.0)
        }
    }
    LaunchedEffect(
        person.id, fresh, manualDestId, targetDestPlace?.id, isPeerBubbled, routeRetryTick,
        (pin.lat * 400).roundToInt(), (pin.lon * 400).roundToInt(),
    ) {
        val dest = targetDestPlace
        val isManual = manualDestId != null
        if (isPeerBubbled || dest == null || (!fresh && !isManual) || (saver && !isManual)) {
            routeEstimate = null
            routeLoading = false
            routeError = null
            onRouteEstimate(null)
            return@LaunchedEffect
        }
        routeLoading = true
        routeError = null
        val est = fetchRouteTraffic(
            originLat = pin.lat,
            originLon = pin.lon,
            destLat = dest.lat,
            destLon = dest.lon,
            destinationLabel = dest.label,
            mapboxToken = mapboxToken,
        )
        routeLoading = false
        routeEstimate = est
        onRouteEstimate(est)
        if (est == null && isManual) {
            routeError = "Couldn’t load route to ${dest.label}."
        }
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
            shortArea = null
            fullAddress = null
            addressLoaded = true
            return@LaunchedEffect
        }
        val rev = mapplsReverseGeocode(pin.lat, pin.lon)
        elocPin = rev?.mapplsPin
        shortArea = rev?.shortArea?.takeIf { it.isNotBlank() }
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
            val meters = separation(selfPin, pin)
            if (meters < 1000f) "${meters.roundToInt()} m away"
            else String.format(Locale.US, "%.1f km away", meters / 1000f)
        }
    }
    val movement = pin.sheetMovement(age, matchedPlace, includeHeading = true)
    val traffic = remember(pin.lat, pin.lon, pin.speed, pin.travel, age, matchedPlace) {
        assessTraffic(pin, age, matchedPlace != null)
    }
    val (addressHeadline, addressDetail) = remember(shortArea, fullAddress) {
        splitAddressHeadline(shortArea, fullAddress)
    }

    val topSafePadding = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    val inset = WindowInsets.systemBars.asPaddingValues()
    val density = LocalDensity.current
    val screenHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }.coerceAtLeast(1f)
    val peekFraction = if (isSelf) MEMBER_SHEET_PEEK_SELF else MEMBER_SHEET_PEEK_PEER
    val expandedFraction = MEMBER_SHEET_EXPANDED
    val sheetFraction = remember(person.id) { Animatable(peekFraction) }
    var sheetExpanded by remember(person.id) { mutableStateOf(false) }
    val sheetScope = rememberCoroutineScope()
    val detailScroll = rememberScrollState()

    fun snapDetail(expand: Boolean) {
        sheetExpanded = expand
        sheetScope.launch {
            if (!expand) {
                detailScroll.scrollTo(0)
            }
            sheetFraction.animateTo(
                targetValue = if (expand) expandedFraction else peekFraction,
                animationSpec = WithFamMotion.spatialSpring(),
            )
        }
    }

    // Automatically expand cleanly to the top of the details when scrolling down from peek.
    LaunchedEffect(detailScroll.isScrollInProgress) {
        if (detailScroll.isScrollInProgress && detailScroll.value > 20 && !sheetExpanded && sheetFraction.value < peekFraction + 0.08f) {
            snapDetail(true)
            detailScroll.scrollTo(0)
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

    val expandProgress = ((sheetFraction.value - peekFraction) / (expandedFraction - peekFraction)).coerceIn(0f, 1f)
    val hasHeaderDivider = detailScroll.value > 4

    Box(Modifier.fillMaxSize()) {
        // Floating top bar over the live map — uses safeDrawing insets so text never clips.
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(topSafePadding)
                .fillMaxWidth()
                .padding(top = 8.dp, start = 14.dp, end = 14.dp),
            shape = CircleShape,
            color = glass,
            border = BorderStroke(0.75.dp, border),
            shadowElevation = 4.dp,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        m.family?.name ?: "Family map",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        color = colors.onSurface,
                    )
                    Text(
                        person.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        color = colors.onSurfaceVariant,
                    )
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

        // Quick member switcher stack & Recenter pill on right edge
        if (members.size > 1 || detached) {
            Column(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = inset.calculateTopPadding() + 74.dp, end = 14.dp)
                    .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.27f)
                    .verticalScroll(rememberScrollState())
                    .padding(2.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (detached) {
                    Surface(
                        onClick = onRecenter,
                        shape = CircleShape,
                        color = glass,
                        border = BorderStroke(0.75.dp, border),
                        shadowElevation = 3.dp,
                    ) {
                        Text(
                            "Recenter",
                            Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurface,
                        )
                    }
                }
                members.forEachIndexed { index, member ->
                    if (index != memberIndex) {
                        Surface(
                            onClick = { onSwipeMember?.invoke(index - memberIndex) },
                            modifier = Modifier
                                .size(46.dp)
                                .semantics { contentDescription = "Show ${member.name}" },
                            shape = CircleShape,
                            color = cardBg,
                            border = BorderStroke(0.75.dp, border),
                            shadowElevation = 3.dp,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Avatar(member, if (member.id == "self") wfColors.selfAccent else Ink, 40.dp)
                            }
                        }
                    }
                }
            }
        }

        // Floating 1-tap emoji quick-ping pills above the peek sheet for peers.
        // Opaque surface, Coral border pulse on tap, no "Sent" text swap, no dialogs.
        val screenHeightDp = LocalConfiguration.current.screenHeightDp.dp
        val haptic = LocalHapticFeedback.current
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
                delay(900L)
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
                        if (dark) Color(0xFF471C28) else Color(0xFFFFE5EA)
                    } else {
                        cardBg
                    }
                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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

        // Main bottom sheet container with single-avatar morph:
        // Peek: avatar sits on the left of the identity row, capsule handle at top center.
        // Expanded: row avatar fades out & one centered avatar rises onto the top edge handle spot.
        val avatarTopSpace = 34.dp * expandProgress
        val handleAreaHeight = 24.dp + (18.dp * expandProgress)
        val rowAvatarAlpha = (1f - expandProgress * 2.1f).coerceIn(0f, 1f)
        val rowAvatarSize = 46.dp * (1f - expandProgress).coerceIn(0f, 1f)
        val centerAvatarAlpha = ((expandProgress - 0.12f) / 0.88f).coerceIn(0f, 1f)
        val handleAlpha = (1f - expandProgress * 2.2f).coerceIn(0f, 1f)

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
                    .shadow(18.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = sheetBg,
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .then(if (isSelf) Modifier.navigationBarsPadding() else Modifier),
                ) {
                    // Header area: handle (peek) / centered avatar clearance (expanded) + pinned identity.
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(sheetBg)
                            .then(
                                if (memberCount > 1 && onSwipeMember != null) {
                                    Modifier.draggable(
                                        orientation = Orientation.Horizontal,
                                        state = horizontalDragState,
                                        onDragStarted = { swipeTriggered = false },
                                        onDragStopped = { velocity ->
                                            if (swipeTriggered) return@draggable
                                            val deltaX = swipeOffsetX.value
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
                                                    swipeOffsetX.animateTo(0f, WithFamMotion.quickSpring())
                                                }
                                            }
                                        },
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(handleAreaHeight)
                                .clickable(
                                    onClickLabel = if (sheetExpanded) "Collapse details" else "Expand details",
                                ) { snapDetail(!sheetExpanded) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .graphicsLayer { alpha = handleAlpha }
                                    .size(width = 36.dp, height = 4.dp)
                                    .clip(CircleShape)
                                    .background(colors.onSurfaceVariant.copy(alpha = if (dark) 0.42f else 0.28f)),
                            )
                        }

                        // Pinned identity header — smoothly transitions from left-aligned (peek)
                        // to centered under the top-edge profile avatar (expanded).
                        if (expandProgress < 0.65f) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp * (1f - expandProgress)),
                            ) {
                                if (rowAvatarSize > 2.dp) {
                                    Box(
                                        Modifier
                                            .size(rowAvatarSize)
                                            .graphicsLayer {
                                                alpha = rowAvatarAlpha
                                                scaleX = (1f - expandProgress * 0.35f).coerceIn(0.6f, 1f)
                                                scaleY = (1f - expandProgress * 0.35f).coerceIn(0.6f, 1f)
                                            },
                                    ) {
                                        Avatar(person, accent, rowAvatarSize)
                                    }
                                }
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            person.name,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 19.sp,
                                            lineHeight = 23.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (isSelf && !person.name.trim().equals("You", ignoreCase = true)) {
                                            Surface(
                                                shape = CircleShape,
                                                color = accent.copy(alpha = if (dark) 0.26f else 0.10f),
                                            ) {
                                                Text(
                                                    "You",
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (dark) Color(0xFFF3CBE8) else accent,
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        val statusColor = if (fresh) wfColors.statusLive else wfColors.statusWarning
                                        Box(
                                            Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(statusColor),
                                        )
                                        Text(
                                            freshnessLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = statusColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                pin.battery?.let { pct ->
                                    val charging = pin.charging == true
                                    val levelColor = when {
                                        charging -> wfColors.statusCharging
                                        pct <= BatteryHealth.LOW_THRESHOLD_PERCENT -> wfColors.statusAlert
                                        pct <= 40 -> wfColors.statusWarning
                                        else -> wfColors.statusLive
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = levelColor.copy(alpha = if (dark) 0.20f else 0.10f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            BatteryGaugeIcon(
                                                percent = pct,
                                                charging = charging,
                                                modifier = Modifier.size(width = 18.dp, height = 10.dp),
                                                outlineColor = levelColor,
                                            )
                                            Text(
                                                "$pct%",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = levelColor,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            // Centered expanded identity right beneath the top-center avatar.
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 18.dp, end = 18.dp, bottom = 12.dp)
                                    .graphicsLayer {
                                        alpha = ((expandProgress - 0.65f) / 0.35f).coerceIn(0f, 1f)
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        person.name,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 20.sp,
                                        lineHeight = 24.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isSelf && !person.name.trim().equals("You", ignoreCase = true)) {
                                        Surface(
                                            shape = CircleShape,
                                            color = accent.copy(alpha = if (dark) 0.26f else 0.10f),
                                        ) {
                                            Text(
                                                "You",
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (dark) Color(0xFFF3CBE8) else accent,
                                            )
                                        }
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val statusColor = if (fresh) wfColors.statusLive else wfColors.statusWarning
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(statusColor),
                                        )
                                        Text(
                                            freshnessLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = statusColor,
                                        )
                                    }
                                    pin.battery?.let { pct ->
                                        val charging = pin.charging == true
                                        val levelColor = when {
                                            charging -> wfColors.statusCharging
                                            pct <= BatteryHealth.LOW_THRESHOLD_PERCENT -> wfColors.statusAlert
                                            pct <= 40 -> wfColors.statusWarning
                                            else -> wfColors.statusLive
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = levelColor.copy(alpha = if (dark) 0.20f else 0.10f),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                BatteryGaugeIcon(
                                                    percent = pct,
                                                    charging = charging,
                                                    modifier = Modifier.size(width = 16.dp, height = 9.dp),
                                                    outlineColor = levelColor,
                                                )
                                                Text(
                                                    "$pct%",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = levelColor,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (isPeerBubbled || isSelfBubbled) {
                            Surface(
                                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp),
                                shape = CircleShape,
                                color = Coral.copy(alpha = if (dark) 0.22f else 0.10f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Iconsax.Outline.ShieldTick, null, Modifier.size(15.dp), tint = Coral)
                                    Text(
                                        if (isSelfBubbled) "Bubble on · Others see ~1 km" else "Bubble · ~1 km",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Coral,
                                    )
                                }
                            }
                        }

                        if (hasHeaderDivider) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        }
                    }

                    // Scrollable sheet body — inset-grouped cards with clear headings.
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
                                                    swipeOffsetX.animateTo(0f, WithFamMotion.quickSpring())
                                                }
                                            }
                                        },
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .verticalScroll(detailScroll)
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        // 1. Primary Location Card
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            color = cardBg,
                        ) {
                            Column(
                                Modifier.padding(15.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (isPeerBubbled) {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        SheetIconMedallion(Iconsax.Outline.ShieldTick, Coral)
                                        Column(
                                            Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                "Approximate area (~1 km)",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = colors.onSurface,
                                            )
                                            Text(
                                                "${person.name} has Bubble turned on. Exact street, speed, and heading are hidden. SOS always overrides Bubble.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.onSurfaceVariant,
                                            )
                                        }
                                    }
                                } else {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        if (matchedPlace != null) {
                                            Image(
                                                painter = painterResource(placeArt(matchedPlace.label)),
                                                contentDescription = null,
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(RoundedCornerShape(14.dp)),
                                            )
                                        } else {
                                            SheetIconMedallion(Iconsax.Outline.Location, accent)
                                        }
                                        Column(
                                            Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            val titleText = matchedPlace?.let {
                                                if (fresh) "At ${it.label}" else "Last seen at ${it.label}"
                                            } ?: addressHeadline ?: if (addressLoaded) {
                                                "Location pinned"
                                            } else {
                                                "Finding address…"
                                            }
                                            Text(
                                                titleText,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 16.5.sp,
                                                lineHeight = 21.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                color = colors.onSurface,
                                            )
                                            val subLine = when {
                                                matchedPlace != null && fullAddress != null -> fullAddress
                                                matchedPlace == null && addressDetail != null -> addressDetail
                                                matchedPlace == null && addressHeadline == null && addressLoaded -> coords
                                                else -> null
                                            }
                                            if (!subLine.isNullOrBlank()) {
                                                Text(
                                                    subLine,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Text(
                                                buildString {
                                                    append("Within ~${pin.accuracy.roundToInt()} m")
                                                    distanceText?.let { append(" · $it") }
                                                },
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = colors.onSurfaceVariant.copy(alpha = 0.85f),
                                            )
                                        }
                                    }

                                    // Compact metadata pills row (arrival time, travel mode, traffic, active route, eLoc)
                                    val showRouteChip = manualDestId != null && (routeLoading || routeEstimate != null || routeError != null)
                                    val hasMetaChips = (arrivedAt != null && fresh) || movement != null || traffic != null || elocPin != null || showRouteChip
                                    if (hasMetaChips) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                            itemVerticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (showRouteChip) {
                                                val est = routeEstimate
                                                val chipText = when {
                                                    routeLoading -> "Routing to ${targetDestPlace?.label ?: "place"}…"
                                                    est != null -> "To ${est.destinationLabel} · ${kotlin.math.max(1, (est.trafficDurationSec / 60.0).roundToInt())} min · ${formatRouteDistance(est.distanceMeters)}"
                                                    else -> "Route unavailable · Tap to retry"
                                                }
                                                Surface(
                                                    onClick = {
                                                        if (routeError != null) routeRetryTick++
                                                        else snapDetail(true)
                                                    },
                                                    modifier = Modifier.height(30.dp),
                                                    shape = CircleShape,
                                                    color = Coral.copy(alpha = if (dark) 0.24f else 0.12f),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 11.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    ) {
                                                        Icon(
                                                            Iconsax.Outline.Routing,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(13.dp),
                                                            tint = Coral,
                                                        )
                                                        Text(
                                                            chipText,
                                                            fontSize = 11.5.sp,
                                                            lineHeight = 14.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = Coral,
                                                        )
                                                    }
                                                }
                                            }
                                            if (arrivedAt != null && fresh) {
                                                MetaTonalPill(
                                                    text = formatSinceTime(arrivedAt),
                                                    bg = colors.surfaceContainer,
                                                    tint = colors.onSurface,
                                                )
                                            }
                                            if (movement != null) {
                                                val modeAnim = remember(pin.travel, pin.speed, age) {
                                                    travelAnimationRes(pin.travel ?: Travel.estimate(pin.speed))
                                                }
                                                Surface(
                                                    shape = CircleShape,
                                                    color = Coral.copy(alpha = if (dark) 0.20f else 0.10f),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(
                                                            start = if (modeAnim != null) 4.dp else 10.dp,
                                                            end = 10.dp,
                                                            top = 3.dp,
                                                            bottom = 3.dp,
                                                        ),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        if (modeAnim != null) {
                                                            TravelModeStaticIcon(drawableRes = modeAnim, size = 22.dp)
                                                        }
                                                        Text(
                                                            movement,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = colors.onSurface,
                                                        )
                                                    }
                                                }
                                            }
                                            if (traffic != null) {
                                                TrafficBadgePill(traffic)
                                            }
                                            elocPin?.let { code ->
                                                var elocCopied by remember(code) { mutableStateOf(false) }
                                                LaunchedEffect(elocCopied) {
                                                    if (elocCopied) {
                                                        delay(1800L)
                                                        elocCopied = false
                                                    }
                                                }
                                                Surface(
                                                    onClick = {
                                                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("WithFam eLoc", code))
                                                        elocCopied = true
                                                    },
                                                    shape = CircleShape,
                                                    color = colors.surfaceContainer,
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Icon(
                                                            if (elocCopied) Iconsax.Outline.TickCircle else Iconsax.Outline.Copy,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(13.dp),
                                                            tint = if (elocCopied) wfColors.statusLive else colors.onSurfaceVariant,
                                                        )
                                                        Text(
                                                            if (elocCopied) "Copied $code" else "eLoc $code",
                                                            fontSize = 11.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = if (elocCopied) wfColors.statusLive else colors.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Calm inline freshness / low-battery notice inside the Location card
                                    if (!fresh) {
                                        val isLowBat = pin.battery in 0..14 && pin.charging == false
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(14.dp),
                                            color = wfColors.statusWarning.copy(alpha = if (dark) 0.16f else 0.09f),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(
                                                    if (isLowBat) Iconsax.Outline.BatteryEmpty else Iconsax.Outline.Clock,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                    tint = wfColors.statusWarning,
                                                )
                                                Text(
                                                    if (isLowBat) {
                                                        "Low battery and location is over 2 min old. Updates may be paused."
                                                    } else {
                                                        "Location is over 2 minutes old. Check in directly if you’re concerned."
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontSize = 12.sp,
                                                    color = colors.onSurface.copy(alpha = 0.88f),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 2. Unified Inset-Grouped "PLACE & ACTIVITY" card
                        val showSaveRow = !isPeerBubbled && (matchedPlace == null || canRemoveMatched)
                        val showRouteRow = otherPlaces.isNotEmpty()
                        val showDrivingRow = isSelf
                        if (showSaveRow || showRouteRow || showDrivingRow) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                SheetSectionHeading("Place & activity")
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(22.dp),
                                    color = cardBg,
                                ) {
                                    Column(Modifier.fillMaxWidth()) {
                                        var needsDivider = false

                                        if (showSaveRow) {
                                            SheetGroupedRow(
                                                icon = Iconsax.Outline.LocationAdd,
                                                tint = accent,
                                                title = if (matchedPlace != null) "Manage ${matchedPlace.label}" else "Save this place",
                                                subtitle = if (matchedPlace != null) {
                                                    "Added by ${if (canRemoveMatched) "you" else matchedPlace.createdByName} · ${matchedPlace.radiusMeters.toInt()} m zone"
                                                } else {
                                                    "Pin this spot and get arrival alerts"
                                                },
                                                trailing = {
                                                    Icon(
                                                        Iconsax.Outline.ArrowRight3,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp),
                                                        tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
                                                    )
                                                },
                                                onClick = { showSavePlace = true },
                                            )
                                            savedMsg?.let { msg ->
                                                Text(
                                                    msg,
                                                    modifier = Modifier.padding(start = 64.dp, end = 16.dp, bottom = 10.dp),
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (savedIsError) colors.error else wfColors.statusLive,
                                                )
                                            }
                                            needsDivider = true
                                        }

                                        if (showRouteRow) {
                                            if (needsDivider) {
                                                HorizontalDivider(
                                                    Modifier.padding(start = 64.dp),
                                                    thickness = 0.5.dp,
                                                    color = dividerColor,
                                                )
                                            }
                                            SheetGroupedRow(
                                                icon = Iconsax.Outline.Routing,
                                                tint = Coral,
                                                title = "Check route & traffic",
                                                subtitle = if (manualDestId != null && targetDestPlace != null) {
                                                    "To ${targetDestPlace.label} · Tap to change"
                                                } else {
                                                    "Live ETA to any saved place"
                                                },
                                                trailing = {
                                                    Icon(
                                                        Iconsax.Outline.ArrowRight3,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp),
                                                        tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
                                                    )
                                                },
                                                onClick = { routePickerOpen = true },
                                            )
                                            needsDivider = true
                                        }

                                        if (showDrivingRow) {
                                            if (needsDivider) {
                                                HorizontalDivider(
                                                    Modifier.padding(start = 64.dp),
                                                    thickness = 0.5.dp,
                                                    color = dividerColor,
                                                )
                                            }
                                            SheetGroupedRow(
                                                icon = Iconsax.Outline.Car,
                                                tint = accent,
                                                title = "Driving & trips",
                                                subtitle = "Weekly report and saved rides",
                                                trailing = {
                                                    Icon(
                                                        Iconsax.Outline.ArrowRight3,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp),
                                                        tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
                                                    )
                                                },
                                                onClick = onOpenJourneys,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 3. Live Route & Along-This-Route card (shows loading & error for manual route checks too)
                        if (routeLoading && manualDestId != null && targetDestPlace != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SheetSectionHeading("Live route")
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(22.dp),
                                    color = cardBg,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.2.dp,
                                            color = Coral,
                                        )
                                        Text(
                                            "Finding best route to ${targetDestPlace.label}…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.onSurface,
                                        )
                                    }
                                }
                            }
                        } else if (routeError != null && targetDestPlace != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SheetSectionHeading("Live route")
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(22.dp),
                                    color = cardBg,
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            routeError!!,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.onSurface,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ClayButton(
                                                label = "Retry",
                                                height = 40.dp,
                                                fillWidth = false,
                                                modifier = Modifier.widthIn(min = 96.dp),
                                                onClick = { routeRetryTick++ },
                                            )
                                            ClayOutlineButton(
                                                label = "Google Maps",
                                                height = 40.dp,
                                                fillWidth = false,
                                                onClick = {
                                                    val uri = Uri.parse(
                                                        "https://www.google.com/maps/dir/?api=1&origin=${
                                                            String.format(Locale.US, "%.6f,%.6f", pin.lat, pin.lon)
                                                        }&destination=${
                                                            String.format(Locale.US, "%.6f,%.6f", targetDestPlace.lat, targetDestPlace.lon)
                                                        }",
                                                    )
                                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        routeEstimate?.let { est ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SheetSectionHeading("Live route")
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
                                        shape = RoundedCornerShape(22.dp),
                                        color = cardBg,
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(vertical = 8.dp),
                                        ) {
                                            Text(
                                                "Along this route",
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = colors.onSurfaceVariant,
                                            )
                                            routeStops.forEachIndexed { idx, stop ->
                                                if (idx > 0) {
                                                    HorizontalDivider(
                                                        Modifier.padding(start = 16.dp),
                                                        thickness = 0.5.dp,
                                                        color = dividerColor,
                                                    )
                                                }
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            val dest = String.format(Locale.US, "%.6f,%.6f", stop.lat, stop.lon)
                                                            val dirUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$dest")
                                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, dirUri)) }
                                                        }
                                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = Coral.copy(alpha = if (dark) 0.20f else 0.10f),
                                                    ) {
                                                        Text(
                                                            stop.categoryLabel,
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = Coral,
                                                        )
                                                    }
                                                    Text(
                                                        stop.name,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.Medium,
                                                        color = colors.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    stop.distanceMeters?.let { dist ->
                                                        Text(
                                                            formatRouteDistance(dist.toDouble()),
                                                            fontSize = 11.5.sp,
                                                            color = colors.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Unified "SAFETY & ARRIVAL" section
                        val uid = if (isSelf) m.currentUid else person.id
                        val memberLateAlerts = m.lateArrivalAlerts.filter { it.pattern.subject == uid }
                        val canShowExpectedArrival = !isSelf &&
                            m.currentUid != null &&
                            m.family?.isAdmin(m.currentUid!!) == true &&
                            person.sharesLocation &&
                            !isPeerBubbled &&
                            m.places.isNotEmpty()
                        val showSilentPhoneHelper = !isSelf && (matchedPlace != null || !fresh)
                        if (isSelf || canShowExpectedArrival || memberLateAlerts.isNotEmpty() || showSilentPhoneHelper) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SheetSectionHeading("Safety & arrival")
                                if (memberLateAlerts.isNotEmpty()) {
                                    LateArrivalsCard(
                                        alerts = memberLateAlerts,
                                        members = m.family?.people.orEmpty(),
                                        pins = m.pins + listOfNotNull(pin.takeIf { isSelf }),
                                        places = m.places,
                                    )
                                }
                                if (isSelf) {
                                    JourneyTools(m, emptyList(), System.currentTimeMillis(), personal = true)
                                } else {
                                    ExpectedArrival(m, person)
                                }
                                if (showSilentPhoneHelper) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(22.dp),
                                        color = cardBg,
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                SheetIconMedallion(Iconsax.Outline.VolumeHigh, Coral)
                                                Column(
                                                    Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Text(
                                                        "Phone on silent?",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = colors.onSurface,
                                                    )
                                                    Text(
                                                        "Ring works if enabled in their Settings, or open Find My Device.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = colors.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                ClayButton(
                                                    label = "Ring phone",
                                                    height = 42.dp,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = { m.ringMemberPhone(person.id, person.name) },
                                                )
                                                ClayOutlineButton(
                                                    label = "Find My Device",
                                                    height = 42.dp,
                                                    fillWidth = false,
                                                    onClick = { openFindMyDevice(context) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Pinned full-width action dock for peers (Directions · Call · WhatsApp)
                    val peerPhone = person.phone?.let(::profilePhone)
                    if (!isSelf && (!isPeerBubbled || peerPhone != null)) {
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = cardBg,
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (!isPeerBubbled) {
                                    DockActionButton(
                                        label = "Directions",
                                        icon = "directions",
                                        primary = true,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        val uri = Uri.parse(
                                            "https://www.google.com/maps/dir/?api=1&destination=${
                                                String.format(Locale.US, "%.6f,%.6f", pin.lat, pin.lon)
                                            }",
                                        )
                                        val mapsIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                                            setPackage("com.google.android.apps.maps")
                                        }
                                        runCatching { context.startActivity(mapsIntent) }
                                            .onFailure { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } }
                                    }
                                }
                                peerPhone?.let { number ->
                                    DockActionButton(
                                        label = "Call",
                                        icon = "call",
                                        primary = isPeerBubbled,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
                                        }
                                    }
                                    DockActionButton(
                                        label = "WhatsApp",
                                        icon = "message",
                                        primary = false,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        openWhatsApp(context, number, "Hey ${person.name}, is everything okay?")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Single centered profile avatar that sits cleanly in the top-center handle spot
            // when the bottom sheet is expanded (never overlaps the map pin when peeking).
            if (centerAvatarAlpha > 0.01f) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer {
                            alpha = centerAvatarAlpha
                            val s = 0.68f + 0.32f * expandProgress
                            scaleX = s
                            scaleY = s
                        }
                        .shadow(10.dp, CircleShape),
                ) {
                    Avatar(person, accent, 68.dp)
                }
            }
        }

        // Bottom sheet for Save / Manage this place
        if (showSavePlace && !isPeerBubbled) {
            FamModalSheet(
                title = if (matchedPlace != null) "Manage ${matchedPlace.label}" else "Save this place",
                subtitle = if (matchedPlace != null) {
                    "Added by ${if (canRemoveMatched) "you" else matchedPlace.createdByName} · ${matchedPlace.radiusMeters.toInt()} m zone"
                } else {
                    "Pin this spot so your circle gets arrival alerts."
                },
                onDismissRequest = { showSavePlace = false },
            ) {
                if (matchedPlace != null && canRemoveMatched) {
                    ClayOutlineButton(
                        label = "Remove \"${matchedPlace.label}\"",
                        height = 46.dp,
                        onClick = {
                            m.deletePlace(matchedPlace.id)
                            showSavePlace = false
                            savedMsg = "Removed \"${matchedPlace.label}\"."
                            savedIsError = false
                        },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Home", "Office", "College").forEach { preset ->
                        val selected = placeName.equals(preset, ignoreCase = true)
                        Surface(
                            onClick = { placeName = preset },
                            shape = CircleShape,
                            color = if (selected) {
                                Coral.copy(alpha = if (dark) 0.25f else 0.14f)
                            } else {
                                colors.surfaceContainer
                            },
                        ) {
                            Text(
                                preset,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) Coral else colors.onSurface,
                            )
                        }
                    }
                }
                FamField(
                    value = placeName,
                    onValueChange = { placeName = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Place name") },
                )
                ClayButton(
                    label = if (savingPlace) "Saving…" else "Save place",
                    enabled = !savingPlace && placeName.isNotBlank() && m.family?.id != null,
                    modifier = Modifier.fillMaxWidth(),
                    height = 50.dp,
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

        // Bottom sheet destination picker for Check route & traffic
        if (routePickerOpen) {
            FamModalSheet(
                title = "Check route & traffic",
                subtitle = "Choose a saved place to check live ETA.",
                onDismissRequest = { routePickerOpen = false },
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = cardBg,
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        otherPlaces.forEachIndexed { idx, place ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    Modifier.padding(start = 60.dp),
                                    thickness = 0.5.dp,
                                    color = dividerColor,
                                )
                            }
                            val meters = ArrivalEngine.haversineMeters(pin.lat, pin.lon, place.lat, place.lon)
                            SheetOptionRow(
                                title = place.label,
                                subtitle = "${formatRouteDistance(meters)} away",
                                selected = manualDestId == place.id,
                                leading = {
                                    Image(
                                        painter = painterResource(placeArt(place.label)),
                                        contentDescription = null,
                                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)),
                                    )
                                },
                                onClick = {
                                    manualDestId = place.id
                                    routeRetryTick++
                                    routePickerOpen = false
                                    snapDetail(false)
                                    onViewRoute()
                                },
                            )
                        }
                    }
                }
                if (manualDestId != null) {
                    ClayOutlineButton(
                        label = "Clear selected route",
                        height = 46.dp,
                        onClick = {
                            manualDestId = null
                            routePickerOpen = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetSectionHeading(text: String) {
    Text(
        text = text.uppercase(Locale.getDefault()),
        modifier = Modifier.padding(start = 6.dp),
        fontFamily = Manrope,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SheetIconMedallion(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = if (WithFamTheme.isDark) 0.22f else 0.11f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint)
    }
}

@Composable
private fun SheetGroupedRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SheetIconMedallion(icon, tint)
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                title,
                fontFamily = Manrope,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun MetaTonalPill(
    text: String,
    bg: Color,
    tint: Color,
) {
    Surface(
        modifier = Modifier.height(30.dp),
        shape = CircleShape,
        color = bg,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                fontSize = 11.5.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = tint,
            )
        }
    }
}

@Composable
private fun DockActionButton(
    label: String,
    icon: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val dark = WithFamTheme.isDark
    val colors = MaterialTheme.colorScheme
    val bg = when {
        primary -> Coral.copy(alpha = if (dark) 0.24f else 0.14f)
        else -> colors.surfaceContainer
    }
    val tint = if (primary) Coral else colors.onSurface
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = bg,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            SmallCanvasIcon(icon, tint)
            Text(
                label,
                fontFamily = Manrope,
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
            modifier = Modifier.size(19.dp),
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
        modifier = Modifier.size(19.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MissingLocationSheet(
    m: FamilyModel,
    person: Person,
    busy: Boolean,
    refreshFailed: Boolean,
    refresh: () -> Unit,
    close: () -> Unit,
) {
    val self = person.id == "self"
    ModalBottomSheet(
        dragHandle = { FamSheetHandle() },
        onDismissRequest = close,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (self) Text("Your location", style = MaterialTheme.typography.titleLarge)
            else {
                ContactLine(person)
                ExpectedArrival(m, person)
            }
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
