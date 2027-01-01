package app.withfam.mobile

import androidx.compose.ui.semantics.*
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import io.github.rabehx.iconsax.filled.*

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.withfam.mobile.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID

data class NotificationDeepLink(
    val tab: String,
    val type: String,
    val subjectUid: String,
    val title: String,
    val body: String,
    val eventId: String,
)

private fun parseDeepLink(intent: android.content.Intent?): NotificationDeepLink? {
    intent ?: return null
    val tab = intent.getStringExtra("wf_tab") ?: when(intent.getStringExtra("type")) {
        "RIDE_CHECK","RIDE_REPLY","SOS" -> "safety"
        else -> return null
    }
    val type = intent.getStringExtra("wf_type").orEmpty()
    val subjectUid = intent.getStringExtra("wf_subject_uid").orEmpty()
    val title = intent.getStringExtra("wf_title").orEmpty()
    val body = intent.getStringExtra("wf_body").orEmpty()
    val eventId = intent.getStringExtra("wf_event_id").orEmpty()
    return NotificationDeepLink(tab, type, subjectUid, title, body, eventId)
}

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        LiveLocationService.viewing(true)
    }
    override fun onStop() {
        LiveLocationService.viewing(false)
        super.onStop()
    }

    private val model by viewModels<FamilyModel>()
    private var pendingDeepLink by mutableStateOf<NotificationDeepLink?>(null)
    private var themeMode by mutableStateOf(ThemeMode.SYSTEM)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        themeMode = ThemePrefs.load(this)
        if (BuildConfig.MAP_PROVIDER == "hybrid") initPlaceServices(this)
        NearbyDiskCache.init(applicationContext)
        WithFamNotifications.ensureChannels(this)
        pendingDeepLink = parseDeepLink(intent)
        setContent {
            val systemDark = isSystemInDarkTheme()
            val dark = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            WithFamTheme(dark = dark) {
                val lightBars = !dark
                SideEffect {
                    androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply {
                        isAppearanceLightStatusBars = lightBars
                        isAppearanceLightNavigationBars = lightBars
                    }
                }
                LaunchedEffect(model.name, model.stop) {
                    if (model.name != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        model.refresh()
                        while (model.name != null && (model.family == null || model.stop != null)) {
                            delay(15000)
                            if (model.family == null || model.stop != null) model.refresh()
                        }
                    }
                }
                val circleId = model.family?.id
                LaunchedEffect(circleId, model.name) {
                    if (circleId != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        model.watch(circleId)
                    }
                }
                WithFamApp(
                    m = model,
                    deepLink = pendingDeepLink,
                    onConsumeDeepLink = { pendingDeepLink = null },
                    themeMode = themeMode,
                    onThemeChange = { next ->
                        themeMode = next
                        ThemePrefs.save(this@MainActivity, next)
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseDeepLink(intent)?.let { pendingDeepLink = it }
    }
}

private enum class AppTab(val label: String) {
    MAP("Map"),
    JOURNEYS("Driving"),
    SAFETY("Safety"),
    FAMILY("Family"),
}

private val stamp = DateTimeFormatter.ofPattern("d MMM · h:mm a").withZone(ZoneId.systemDefault())

@Composable
private fun WithFamApp(
    m: FamilyModel,
    deepLink: NotificationDeepLink? = null,
    onConsumeDeepLink: () -> Unit = {},
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeChange: (ThemeMode) -> Unit = {},
) {
    val deferPermissions = rememberSaveable(m.name) { mutableStateOf(false) }
    var tab by rememberSaveable(m.name) { mutableStateOf(AppTab.MAP) }
    var settings by rememberSaveable(m.name) { mutableStateOf<PreferencePage?>(null) }
    var placesRoute by remember(m.name) { mutableStateOf<PlacesRoute?>(null) }
    var inviteOpen by rememberSaveable(m.name) { mutableStateOf(false) }
    var manageCircleOpen by rememberSaveable(m.name) { mutableStateOf(false) }
    var rideCheckOpen by rememberSaveable(m.name) { mutableStateOf(false) }
    var selectedTripMemberId by rememberSaveable(m.name) { mutableStateOf<String?>(null) }
    var sosPracticeMode by remember(m.name) { mutableStateOf<Boolean?>(null) }
    var fakeCallConfig by remember(m.name) { mutableStateOf<Pair<String, Int>?>(null) }
    var focusedMemberId by remember(m.name) { mutableStateOf<String?>(null) }
    val rideState=RideGuard.ui
    if (rideState.deadline>0 && tab!=AppTab.SAFETY && m.name!=null) {
        AlertDialog(onDismissRequest={tab=AppTab.SAFETY},
            title={ Text(if(rideState.practice) "Practice ride check" else "Possible impact. Are you okay?") },
            text={Text(rideState.message)},
            confirmButton={TextButton({LiveLocationService.running?.ride?.dismiss()}){Text("Cancel check")}},
            dismissButton={TextButton({tab=AppTab.SAFETY}){Text("Open Safety")}})
    }
    BackHandler(m.name != null && tab != AppTab.MAP) { tab = AppTab.MAP }

    LaunchedEffect(deepLink, m.name) {
        val link = deepLink ?: return@LaunchedEffect
        if (m.name == null) return@LaunchedEffect
        settings = null
        placesRoute = null
        if (link.tab == "sos") {
            tab = AppTab.SAFETY
            sosPracticeMode = false
        } else {
            tab = when (link.tab) {
                "safety" -> AppTab.SAFETY
                "journeys" -> AppTab.JOURNEYS
                "family" -> AppTab.FAMILY
                else -> AppTab.MAP
            }
        }
        if (link.title.isNotBlank()) {
            m.showBanner(
                text = listOf(link.title, link.body).filter { it.isNotBlank() }.joinToString(" · "),
                isAlert = link.type in setOf("SOS","RIDE_CHECK"),
            )
        }
        if (link.tab == "map" && link.subjectUid.isNotBlank()) {
            focusedMemberId = link.subjectUid
        }
        onConsumeDeepLink()
    }

    if (m.name!=null && m.family!=null && m.family?.id==null && rideState.deadline==0L) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val setupStore = remember { context.getSharedPreferences("permission_setup",android.content.Context.MODE_PRIVATE) }
        val uid = m.currentUid
        var reviewed by remember(uid) { mutableStateOf(uid==null || setupStore.getBoolean(uid,false)) }
        if(!reviewed && uid!=null) {
            PermissionSetup(firstRun=true) {
                setupStore.edit().putBoolean(uid,true).apply()
                reviewed=true
            }
            return
        }
    }
    if (m.name == null || (m.family != null && m.family?.id == null)) {
        AccountFlow(m)
        return
    }

    LaunchedEffect(rideState.deadline) { if (rideState.deadline > 0L) { settings = null; placesRoute = null; inviteOpen = false; manageCircleOpen = false; rideCheckOpen = false; selectedTripMemberId = null; sosPracticeMode = null } }
    fakeCallConfig?.let { (caller, delaySec) ->
        FakeCallScreen(
            callerName = caller,
            delaySeconds = delaySec,
            onClose = { fakeCallConfig = null },
        )
        return
    }
    sosPracticeMode?.let { practice ->
        SosScreen(
            m = m,
            initialPractice = practice,
            onOpenContacts = {
                sosPracticeMode = null
                settings = PreferencePage.Contacts
            },
        ) { sosPracticeMode = null }
        return
    }
    if (inviteOpen) {
        InviteScreen(m) { inviteOpen = false }
        return
    }
    if (manageCircleOpen) {
        CircleManagementScreen(
            m = m,
            onInvite = { inviteOpen = true },
            onClose = { manageCircleOpen = false },
        )
        return
    }
    if (rideCheckOpen) {
        RideCheckScreen(
            m = m,
            onRideSettings = {
                rideCheckOpen = false
                settings = PreferencePage.Rides
            },
        ) { rideCheckOpen = false }
        return
    }
    selectedTripMemberId?.let { memberId ->
        MemberTripsScreen(
            m = m,
            memberId = memberId,
            onClose = { selectedTripMemberId = null },
        )
        return
    }
    placesRoute?.let { route ->
        PlacesFlowHost(m, route) { placesRoute = null }
        return
    }
    settings?.let { initial ->
        SettingsScreen(
            m = m,
            initial = initial,
            onPlaces = { placesRoute = PlacesRoute.List },
            themeMode = themeMode,
            onThemeChange = onThemeChange,
        ) { settings = null }
        return
    }

    if (tab == AppTab.MAP) {
        val appContext = LocalContext.current
        FullScreenMapScreen(
            deferPermissions = deferPermissions,
            m = m,
            onSettings = { settings=PreferencePage.Home },
            onPermissions = { settings=PreferencePage.Permissions },
            onSharing = {
                if (m.family?.id == null) tab = AppTab.FAMILY
                else if (appContext.sharingReady()) m.shareWithCircle(true)
                else settings = PreferencePage.Permissions
            },
            onOpenPlaces = { route -> placesRoute = route },
            onOpenSos = { sosPracticeMode = false },
            initialFocusId = focusedMemberId,
            onFocusConsumed = { focusedMemberId = null },
            onSelectTab = { tab = it },
        )
        return
    }

    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.surface)) {
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .imePadding()
                .fillMaxSize()
                .verticalScroll(key(tab) { rememberScrollState() })
                .padding(bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val openSettings = { settings = PreferencePage.Home }
            when (tab) {
                AppTab.JOURNEYS -> PageIntro(
                    "Driving",
                    if (m.family?.people.orEmpty().isNotEmpty()) "Family trips & crash detection"
                    else "Trips & crash detection",
                    R.drawable.header_3d_driving,
                    openSettings,
                )
                AppTab.SAFETY -> PageIntro("Safety", "SOS and roadside rescue", R.drawable.header_3d_safety, openSettings)
                AppTab.FAMILY -> PageIntro(m.family?.name ?: "Family",
                    (m.family?.people.orEmpty().size + 1).toString() + " in your circle",
                    R.drawable.place_3d_home, openSettings)
                AppTab.MAP -> Unit
            }
            Column(Modifier.padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                m.stop?.let {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, colors.error),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "Sharing stopped here. Waiting to confirm access was removed.",
                                Modifier.weight(1f),
                                color = colors.error,
                                fontSize = 13.sp,
                            )
                            TextButton(onClick = m::refresh, enabled = !m.busy) {
                                Text("Retry", color = colors.error, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                m.error?.let { err ->
                    AppleSnackbar(text = err, isError = true, onDismiss = m::clearError)
                }
                m.notice?.let { msg ->
                    LaunchedEffect(msg) {
                        kotlinx.coroutines.delay(3200L)
                        m.clearNotice()
                    }
                    AppleSnackbar(text = msg, isError = false, onDismiss = m::clearNotice)
                }
                when (tab) {
                    AppTab.JOURNEYS -> JourneysScreen(
                        m = m,
                        onOpenFamily = { tab = AppTab.FAMILY },
                        onRideSettings = { settings = PreferencePage.Rides },
                        onOpenRideCheck = { rideCheckOpen = true },
                        onOpenMemberTrips = { selectedTripMemberId = it },
                    )
                    AppTab.SAFETY -> SafetyScreen(
                        m = m,
                        onOpenSos = { sosPracticeMode = it },
                        onContacts = { settings = PreferencePage.Contacts },
                        onStartFakeCall = { caller, delay -> fakeCallConfig = caller to delay },
                    )
                    AppTab.FAMILY -> FamilyScreen(
                        m = m,
                        onInvite = { inviteOpen = true },
                        onManageCircle = { manageCircleOpen = true },
                    )
                    AppTab.MAP -> Unit
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            CoralPopBottomBar(
                selected = tab,
                onSelect = { next ->
                    if (next != tab) m.clearNotice()
                    tab = next
                },
            )
        }
    }
}

/**
 * Modern Apple Dynamic Island / iOS-style floating capsule snackbar.
 * High-contrast dark ink pill with crisp status badge, smooth shadow, and clean dismiss/action.
 */
@Composable
internal fun AppleSnackbar(
    text: String,
    isError: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val isDark = WithFamTheme.isDark
    val capsuleBg = when {
        isError -> Color(0xFF3A1018)
        isDark -> Color(0xFF2B2029)
        else -> Color(0xFF150B14)
    }
    val badgeBg = if (isError) Color(0xFFFF453A) else Color(0xFF34C759)
    val borderCol = Color.White.copy(alpha = if (isDark) 0.14f else 0.08f)

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 180.dp, max = 420.dp)
                .shadow(14.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f)),
            shape = RoundedCornerShape(26.dp),
            color = capsuleBg,
            border = BorderStroke(0.75.dp, borderCol),
            onClick = { onDismiss?.invoke() },
        ) {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = if (actionLabel != null || onDismiss != null) 8.dp else 16.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier.size(22.dp).background(badgeBg, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(12.dp)) {
                        if (isError) {
                            drawLine(
                                color = Color.White,
                                start = Offset(size.width / 2f, size.height * 0.12f),
                                end = Offset(size.width / 2f, size.height * 0.62f),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                            drawCircle(
                                color = Color.White,
                                radius = 1.2.dp.toPx(),
                                center = Offset(size.width / 2f, size.height * 0.86f),
                            )
                        } else {
                            val check = Path().apply {
                                moveTo(size.width * 0.14f, size.height * 0.54f)
                                lineTo(size.width * 0.40f, size.height * 0.80f)
                                lineTo(size.width * 0.88f, size.height * 0.22f)
                            }
                            drawPath(
                                path = check,
                                color = Color.White,
                                style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                    }
                }
                Text(
                    text = text,
                    modifier = Modifier.weight(1f, fill = false),
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (actionLabel != null && onAction != null) {
                    Surface(
                        onClick = onAction,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.16f),
                    ) {
                        Text(
                            actionLabel,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else if (onDismiss != null) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .background(Color.White.copy(alpha = 0.12f), CircleShape)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.size(9.dp)) {
                            val sw = 1.8.dp.toPx()
                            drawLine(Color.White.copy(alpha = 0.9f), Offset(0f, 0f), Offset(size.width, size.height), sw, StrokeCap.Round)
                            drawLine(Color.White.copy(alpha = 0.9f), Offset(size.width, 0f), Offset(0f, size.height), sw, StrokeCap.Round)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DismissibleBanner(text: String, textColor: Color, onDismiss: () -> Unit) {
    AppleSnackbar(text = text, isError = textColor == MaterialTheme.colorScheme.error, onDismiss = onDismiss)
}

/**
 * Apple HIG / iOS 26-style floating translucent Liquid Glass capsule tab bar.
 *
 * Interactive finger-tracking:
 * - Tap any tab OR press & slide horizontally across the bar: the frosted glass lens pill
 *   tracks your finger smoothly in real time, lifts slightly with a brighter specular rim,
 *   plays a gentle haptic tick as it crosses each tab, and springs cleanly into place on release.
 */
@Composable
private fun CoralPopBottomBar(selected: AppTab, onSelect: (AppTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val tabs = AppTab.entries
    val selectedIndex = tabs.indexOf(selected).coerceAtLeast(0)

    val glassFill = WithFamTheme.colors.glassSurface
    val rimColor = WithFamTheme.colors.glassBorder
    // Apple HIG iOS 26 tab bar: subtle neutral glass lens pill + primary brand Coral icon & label.
    val isDark = WithFamTheme.isDark
    val restingLensFill = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFF150B14).copy(alpha = 0.07f)
    val restingActiveTint = Coral
    val inactiveTint = colors.onSurfaceVariant

    // Continuous tab position in [0f, tabs.size - 1] driven by drag OR spring animation on tap.
    val lensIndex = remember { Animatable(selectedIndex.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var hoverIndex by remember { mutableIntStateOf(selectedIndex) }
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestSelected by rememberUpdatedState(selected)

    LaunchedEffect(selectedIndex, dragging) {
        if (!dragging) {
            hoverIndex = selectedIndex
            lensIndex.animateTo(
                targetValue = selectedIndex.toFloat(),
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }

    val activeDisplayIndex = if (dragging) hoverIndex else selectedIndex

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, bottom = 10.dp, top = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .shadow(
                    elevation = 6.dp,
                    shape = CircleShape,
                    ambientColor = Color(0x26150B14),
                    spotColor = Color(0x2E150B14),
                ),
            shape = CircleShape,
            color = glassFill,
            border = BorderStroke(1.dp, rimColor),
        ) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .padding(5.dp)
                    .pointerInput(tabs.size) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val slotW = w / tabs.size
                            fun indexAt(x: Float): Float =
                                ((x - slotW / 2f) / slotW).coerceIn(0f, (tabs.size - 1).toFloat())

                            val startX = down.position.x
                            val startIdx = (startX / slotW).toInt().coerceIn(0, tabs.size - 1)
                            var movedFar = false
                            dragging = true
                            hoverIndex = startIdx
                            scope.launch { lensIndex.snapTo(indexAt(startX)) }

                            var released = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) {
                                    released = change != null
                                    break
                                }
                                change.consume()
                                val curX = change.position.x
                                if (kotlin.math.abs(curX - startX) > viewConfiguration.touchSlop * 0.5f) {
                                    movedFar = true
                                }
                                val contIdx = indexAt(curX)
                                val nearest = kotlin.math.round(contIdx).toInt().coerceIn(0, tabs.size - 1)
                                if (nearest != hoverIndex) {
                                    hoverIndex = nearest
                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                }
                                scope.launch { lensIndex.snapTo(contIdx) }
                            }

                            val finalIdx = if (movedFar) hoverIndex else startIdx
                            dragging = false
                            if (released) {
                                val targetTab = tabs[finalIdx]
                                if (targetTab != latestSelected) {
                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                    latestOnSelect(targetTab)
                                }
                            }
                            scope.launch {
                                lensIndex.animateTo(
                                    targetValue = finalIdx.toFloat(),
                                    animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                                )
                            }
                        }
                    },
            ) {
                val tabWidth = maxWidth / tabs.size

                // Gliding finger-tracked pill: SAME soft Coral blush color & size at rest AND while swiping (no zoom, no color flash).
                Box(
                    Modifier
                        .offset(x = tabWidth * lensIndex.value)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .background(restingLensFill, CircleShape),
                )

                Row(Modifier.fillMaxSize()) {
                    tabs.forEachIndexed { idx, item ->
                        val active = idx == activeDisplayIndex
                        val tint = if (active) restingActiveTint else inactiveTint
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .semantics {
                                    role = Role.Tab
                                    this.selected = item == latestSelected
                                    onClick { latestOnSelect(item); true }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                TabIcon(item, active, tint)
                                Text(
                                    words(item.label),
                                    fontFamily = Manrope,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 12.sp,
                                    letterSpacing = 0.1.sp,
                                    color = tint,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: AppTab, active: Boolean, tint: Color) {
    val res = when (tab) {
        AppTab.MAP -> if (active) Iconsax.Filled.Location else Iconsax.Outline.Location
        AppTab.JOURNEYS -> if (active) Iconsax.Filled.Car else Iconsax.Outline.Car
        AppTab.SAFETY -> if (active) Iconsax.Filled.ShieldTick else Iconsax.Outline.ShieldTick
        AppTab.FAMILY -> if (active) Iconsax.Filled.People else Iconsax.Outline.People
    }
    Icon(
        imageVector = res,
        contentDescription = words(tab.label),
        tint = tint,
        modifier = Modifier.size(23.dp),
    )
}

/** Sleek full-bleed map experience with floating frosted header, floating SOS pill & bottom sheet. */
@Composable
private fun FullScreenMapScreen(
    deferPermissions: androidx.compose.runtime.MutableState<Boolean>,
    m: FamilyModel,
    onSettings: () -> Unit,
    onPermissions: () -> Unit,
    onSharing: () -> Unit,
    onOpenPlaces: (PlacesRoute) -> Unit = {},
    onOpenSos: () -> Unit = {},
    initialFocusId: String? = null,
    onFocusConsumed: () -> Unit = {},
    onSelectTab: (AppTab) -> Unit,
) {
    val dark = WithFamTheme.isDark
    val colors = MaterialTheme.colorScheme
    val mapContext = LocalContext.current
    val mapLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var permRefresh by remember { mutableIntStateOf(0) }
    DisposableEffect(mapLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) permRefresh++
        }
        mapLifecycle.addObserver(observer)
        onDispose { mapLifecycle.removeObserver(observer) }
    }
    val missingSteps = remember(permRefresh) { missingAccessSteps(mapContext) }
    val corePermsReady = remember(permRefresh) {
        mapContext.sharingReady() && isDeviceLocationEnabled(mapContext)
    }
    val nextMissingStep = if (deferPermissions.value) null else missingSteps.firstOrNull()
    val mapState = rememberFamilyMapState(m)
    var follow by remember { mutableStateOf("all") }
    var section by rememberSaveable(m.family?.id) { mutableStateOf(0) }
    var sheetExpanded by rememberSaveable { mutableStateOf(false) }
    var detailMemberId by remember { mutableStateOf<String?>(null) }
    val sheetScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val availableHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    val maxExpandDp = (availableHeight - 334.dp).coerceIn(122.dp, 620.dp)
    val middle = (302.dp / maxExpandDp).coerceIn(0.55f, 1f)
    var fullyOpen by rememberSaveable { mutableStateOf(false) }
    val maxExpandPx = with(density) { maxExpandDp.toPx() }.coerceAtLeast(1f)
    val sheetProgress = remember { Animatable(if (!sheetExpanded) 0f else if(fullyOpen) 1f else middle) }

    fun snapSheet(expand: Boolean, full: Boolean = false) {
        fullyOpen = full
        sheetExpanded = expand
        sheetScope.launch {
            sheetProgress.animateTo(
                targetValue = if (!expand) 0f else if(full) 1f else middle,
                animationSpec = WithFamMotion.spatialSpring(),
            )
        }
    }

    val sheetDragState = rememberDraggableState { delta ->
        sheetScope.launch {
            val next = (sheetProgress.value - delta / maxExpandPx).coerceIn(0f, 1f)
            sheetProgress.snapTo(next)
        }
    }

    LaunchedEffect(initialFocusId, mapState.pins) {
        val target = initialFocusId ?: return@LaunchedEffect
        if (mapState.pins.any { it.subject == target }) {
            follow = target
            detailMemberId = target
            onFocusConsumed()
        }
    }

    val wfColors = WithFamTheme.colors
    val glass = wfColors.glassSurface
    val sheetBg = wfColors.sheetSurface
    val pillBorder = wfColors.glassBorder
    val inset = WindowInsets.systemBars.asPaddingValues()
    val topBarClearance = inset.calculateTopPadding() + 74.dp
    // Measure the fixed portions including navigation insets. Use the same animated
    // body height for layout and both controls so they track the drag in this frame.
    var headerHeight by remember { mutableStateOf(64.dp) }
    var barHeight by remember { mutableStateOf(78.dp + inset.calculateBottomPadding()) }
    val sheetBase = headerHeight + barHeight
    val bodyHeight = if (sheetProgress.value > 0.005f) maxExpandDp * sheetProgress.value else 0.dp
    val bottomClearance = sheetBase + if (sheetExpanded) maxExpandDp * (if (fullyOpen) 1f else middle) else 0.dp

    val detailPerson = detailMemberId?.let { id -> mapState.members.find { it.id == id } }
    val detailPin = detailMemberId?.let { id -> mapState.pins.find { it.subject == id } }
    val selfPin = mapState.pins.find { it.subject == "self" }
    val showingDetail = detailPerson != null && detailPin != null
    if (detailPerson != null && detailPin == null) {
        MissingLocationSheet(detailPerson, m.busy, m.error != null, m::refresh) {
            detailMemberId = null
            follow = "all"
        }
    }
    BackHandler(showingDetail || sheetExpanded) {
        if (showingDetail) {
            detailMemberId = null
            follow = "all"
        } else {
            snapSheet(false)
        }
    }

    val screenHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    val controlsBottomPad = sheetBase + bodyHeight
    val mapBottomPad = if (showingDetail) {
        val peek = if (detailPerson!!.id == "self") 0.255f else 0.33f
        (screenHeight * peek) + 12.dp
    } else bottomClearance

    Box(Modifier.fillMaxSize()) {
        var activeRoute by remember { mutableStateOf<RouteTrafficEstimate?>(null) }
        var fitRouteTick by remember { mutableIntStateOf(0) }
        FullScreenFamilyMap(
            state = mapState,
            follow = follow,
            select = { id ->
                follow = id
                if (id.isNotEmpty() && id != "all") detailMemberId = id
                if (id == "all") activeRoute = null
                if (id.isEmpty() && detailMemberId == null && sheetExpanded) snapSheet(false)
            },
            topOverlayPadding = topBarClearance,
            bottomOverlayPadding = mapBottomPad,
            controlsBottomPadding = controlsBottomPad,
            showControls = !showingDetail,
            activeRoute = if (showingDetail) activeRoute else null,
            fitRouteTick = fitRouteTick,
            modifier = Modifier.fillMaxSize(),
        )

        if (showingDetail) {
            val viewable = mapState.members.filter { member -> mapState.pins.any { it.subject == member.id } }
            val currentIdx = viewable.indexOfFirst { it.id == detailPerson!!.id }.coerceAtLeast(0)
            val age = ((mapState.now - detailPin!!.time.toEpochMilli()) / 1000).coerceAtLeast(0)
            key(detailPerson!!.id) {
            MemberDetailOverlay(
                members = viewable,
                onRecenter = { follow = detailPerson.id },
                detached = follow.isEmpty(),
                m = m,
                person = detailPerson!!,
                pin = detailPin,
                selfPin = selfPin,
                age = age,
                onRefresh = m::refresh,
                onOpenJourneys = {
                    detailMemberId = null
                    follow = "all"
                    onSelectTab(AppTab.JOURNEYS)
                },
                onBack = {
                    activeRoute = null
                    detailMemberId = null
                    follow = "all"
                },
                onRouteEstimate = { activeRoute = it },
                onViewRoute = {
                    follow = ""
                    fitRouteTick++
                },
                memberIndex = currentIdx,
                memberCount = viewable.size,
                onSwipeMember = { step ->
                    if (viewable.size > 1) {
                        val nextIdx = (currentIdx + step + viewable.size) % viewable.size
                        val nextId = viewable[nextIdx].id
                        follow = nextId
                        detailMemberId = nextId
                    }
                },
            )
            }
            return@Box
        }

        // Compact floating frosted top header (logo + Refresh) + SOS pill right below left (zero overlap with Mappls logo)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = inset.calculateTopPadding() + 8.dp, start = 14.dp, end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Surface(shape=CircleShape,color=wfColors.glassSurface,shadowElevation=3.dp) {
                    Signature(Modifier.width(126.dp).height(48.dp).padding(horizontal=12.dp), WithFamTheme.isDark)
                }
                Spacer(Modifier.weight(1f))
                Surface(onClick=m::refresh,enabled=!m.busy,color=wfColors.glassSurface,contentColor=colors.onSurface,shape=CircleShape,shadowElevation=3.dp,modifier=Modifier.size(48.dp)) {
                    Box(contentAlignment=Alignment.Center) {
                        Icon(Iconsax.Outline.Refresh,"Refresh",Modifier.size(23.dp),tint=colors.onSurface)
                    }
                }
                SettingsButton(onSettings,floating=true)
            }
            m.stop?.let {
                AppleSnackbar(
                    text = "Sharing stopped here. Checking access…",
                    isError = true,
                    actionLabel = "Retry",
                    onAction = m::refresh,
                )
            }
            m.error?.let { AppleSnackbar(text = it, isError = true, onDismiss = m::clearError) }
            m.notice?.let { msg ->
                LaunchedEffect(msg) {
                    kotlinx.coroutines.delay(3200L)
                    m.clearNotice()
                }
                AppleSnackbar(text = msg, isError = false, onDismiss = m::clearNotice)
            }
        }

        // Floating live speed pill (only visible while someone is moving >= 5 km/h after noise filtering).
        val movingMember = remember(mapState.pins, mapState.members, mapState.now) {
            mapState.pins.mapNotNull { pin ->
                val age = (mapState.now - pin.time.toEpochMilli()) / 1000L
                if (age !in 0..90) return@mapNotNull null
                val kmh = cleanSpeedKmh(pin.speed, pin.accuracy.toFloat())
                if (kmh < 5) return@mapNotNull null
                val name = mapState.members.find { it.id == pin.subject }?.name ?: return@mapNotNull null
                Triple(pin.subject, name, kmh)
            }.maxByOrNull { it.third }
        }
        movingMember?.let { (memberId, name, kmh) ->
            Surface(
                onClick = {
                    follow = memberId
                    detailMemberId = memberId
                },
                shape = CircleShape,
                color = wfColors.glassSurface,
                contentColor = colors.onSurface,
                shadowElevation = 7.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = controlsBottomPad + 74.dp)
                    .height(44.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(8.dp).background(wfColors.statusLive, CircleShape))
                    Icon(Iconsax.Outline.Car, null, Modifier.size(18.dp), tint = colors.onSurface)
                    Text("$name · $kmh km/h", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        Surface(
            onClick = onOpenSos,
            shape = CircleShape,
            color = wfColors.cardSurface,
            contentColor = colors.onSurface,
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, bottom = controlsBottomPad + 14.dp)
                .heightIn(min = 52.dp),
        ) {
            Row(
                Modifier.padding(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Canvas(Modifier.size(24.dp)) {
                    // Life ring with four contrasting bands.
                    val unit = size.minDimension / 24f
                    val rim = Stroke(width = 2f * unit)
                    drawCircle(colors.onSurface, radius = 10.5f * unit, style = rim)
                    drawCircle(colors.onSurface, radius = 5f * unit, style = rim)
                    repeat(4) { index ->
                        drawArc(
                            color = colors.onSurface, startAngle = 30f + 90f * index,
                            sweepAngle = 30f, useCenter = false,
                            topLeft = androidx.compose.ui.geometry.Offset(4.25f * unit, 4.25f * unit),
                            size = androidx.compose.ui.geometry.Size(15.5f * unit, 15.5f * unit),
                            style = Stroke(width = 5.5f * unit),
                        )
                    }
                }
                Text("SOS", style = MaterialTheme.typography.titleMedium, letterSpacing = 0.4.sp)
            }
        }

        // Pull-to-expand bottom sheet + anchored 4-tab Coral Pop bottom bar
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            val dragModifier = Modifier.draggable(
                orientation = Orientation.Vertical,
                state = sheetDragState,
                onDragStopped = { velocity ->
                    val at = sheetProgress.value
                    when {
                        velocity < -300f -> snapSheet(true, sheetExpanded || at > middle)
                        velocity > 300f -> snapSheet(fullyOpen && at > middle / 2)
                        else -> snapSheet(at > middle / 2, at > (1f + middle) / 2)
                    }
                },
            )
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(7.dp, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .then(dragModifier),
                shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
                color = sheetBg,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { headerHeight = with(density) { it.height.toDp() } }
                            .clickable(onClickLabel = if (sheetExpanded) "Collapse circle" else "Expand circle") { snapSheet(!sheetExpanded) }
                            .padding(
                                top = 10.dp,
                                bottom = 12.dp,
                                start = 20.dp,
                                end = 20.dp,
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .width(40.dp)
                                .height(4.dp)
                                .background(colors.onSurfaceVariant.copy(alpha = 0.35f), CircleShape)
                        )
                        val f = m.family
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                f?.name ?: "My circle",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium, fontSize=22.sp, maxLines=1, overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            if (f?.id != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        Modifier.size(8.dp).background(
                                            if (m.connected) wfColors.statusLive else wfColors.statusWarning,
                                            CircleShape,
                                        )
                                    )
                                    Text(
                                        if (m.connected) if (f.people.isEmpty()) "Only you" else (f.people.size + 1).toString() + " members" else "Connecting…",
                                        fontSize = 12.sp,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    if (bodyHeight > 0.dp) Column(
                        Modifier
                            .fillMaxWidth()
                            .height(bodyHeight)
                            .clipToBounds()
                            .graphicsLayer { alpha = (sheetProgress.value * 3f).coerceIn(0f, 1f) }
                            .verticalScroll(key(section) { rememberScrollState() })
                            .padding(horizontal = 18.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CircleTabs(listOf("People", "Places", "Nearby"), section) {
                            if(it==1) onOpenPlaces(PlacesRoute.List) else {
                                section=it
                                if (it==2) snapSheet(true, true)
                                else if (fullyOpen) snapSheet(true)
                            }
                        }
                        if (section == 0) {
                            val f = m.family
                            val sharingOff = f != null && when {
                                !corePermsReady -> true
                                f.id == null -> true
                                m.connected && (f.grants.isEmpty() || LiveLocationService.active.isEmpty()) -> true
                                else -> false
                            }
                            if (sharingOff) {
                                Spacer(Modifier.height(6.dp))
                                Surface(
                                    onClick = {
                                        if (missingSteps.isNotEmpty()) deferPermissions.value = false
                                        else onSharing()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.medium,
                                    color = wfColors.statusWarning.copy(alpha = 0.12f),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(Iconsax.Outline.LocationSlash, null, Modifier.size(20.dp), tint = wfColors.statusWarning)
                                        Text(
                                            when {
                                                !isDeviceLocationEnabled(mapContext) -> "Phone location is off"
                                                !corePermsReady -> "Permissions needed"
                                                f?.id == null -> "Create or join a circle to start"
                                                f.grants.isEmpty() -> "Your location is off"
                                                else -> "Location sharing is paused"
                                            },
                                            Modifier.weight(1f),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = wfColors.statusWarning,
                                        )
                                        Text(
                                            if (f?.id == null) "Set up" else if (!corePermsReady) "Fix" else "Turn on",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                        if (section == 2) {
                            Spacer(Modifier.height(8.dp))
                            FamilyNearby(mapState, onPlaces = { onOpenPlaces(PlacesRoute.List) },
                                onMember = { id -> follow = id; detailMemberId = id })
                            LateArrivalsCard(
                                alerts = m.lateArrivalAlerts,
                                members = m.family?.people.orEmpty(),
                                pins = mapState.pins,
                                places = mapState.places,
                                nowMs = mapState.now,
                                onViewMember = { id -> follow = id; detailMemberId = id },
                            )
                        } else {
                            val peers = m.family?.people.orEmpty()
                            if (peers.isEmpty()) {
                                Text(
                                    "When someone shares with you, their pin will appear here.",
                                    color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            mapState.members.forEach { member ->
                                val p = mapState.pins.find { it.subject == member.id }
                                if (member.id == "self" && !mapState.granted) {
                                    PrimaryShowMe(onPermissions)
                                } else if (p == null) {
                                    Surface(color = sheetBg, onClick = { detailMemberId = member.id }) {
                                        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp, vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                            Avatar(member, wfColors.selfAccent, 52.dp)
                                            Column(Modifier.weight(1f)) {
                                                Text(member.name, style=MaterialTheme.typography.titleMedium, fontSize=17.sp)
                                                Text(when {
                                                    member.id == "self" -> "Waiting for your location"
                                                    m.error != null -> "Couldn’t refresh"
                                                    member.sharesLocation -> "Waiting for a fresh location"
                                                    else -> "Not sharing with you"
                                                },style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                                            }
                                        }
                                    }
                                } else {
                                    val age = ((mapState.now - p.time.toEpochMilli()) / 1000).coerceAtLeast(0)
                                    val matchedPlace = m.matchPlace(p.lat, p.lon)
                                    val arrivedAt = m.staySince(member.id, p, matchedPlace)
                                    key(member.id) {
                                        MemberRow(member, p, age, follow == member.id, matchedPlace, arrivedAt) {
                                            follow = member.id
                                            detailMemberId = member.id
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            ClayOutlineButton(
                                label = "Invite family",
                                modifier = Modifier.fillMaxWidth(),
                                height = 48.dp,
                                leadingIcon = { Icon(Iconsax.Outline.UserAdd, null, Modifier.size(20.dp), tint = colors.onSurface) },
                                onClick = { onSelectTab(AppTab.FAMILY) },
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.surface)
                .onSizeChanged { barHeight = with(density) { it.height.toDp() } }) {
                CoralPopBottomBar(selected = AppTab.MAP, onSelect = onSelectTab)
            }
        }
        if (nextMissingStep != null) {
            SequentialPermissionSheet(
                step = nextMissingStep,
                onDoneStep = { permRefresh++ },
                onSkip = { deferPermissions.value = true },
            )
        }
    }
}

@Composable
private fun FloatingBanner(
    text: String,
    textColor: Color,
    bg: Color,
    border: Color,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    AppleSnackbar(
        text = text,
        isError = textColor == MaterialTheme.colorScheme.error,
        actionLabel = actionLabel?.takeIf { it != "×" },
        onAction = if (actionLabel != "×") onAction else null,
        onDismiss = if (actionLabel == "×") onAction else null,
    )
}

@Composable
internal fun Primary(label: String, enabled: Boolean, click: () -> Unit) {
    ClayButton(
        label = label,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        onClick = click,
    )
}

/**
 * Clean, modern fully-curved primary pill button (flat Apple-HIG clarity, no 3D lip).
 */
@Composable
internal fun ClayButton(
    label: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 54.dp,
    containerColor: Color = Coral,
    containerTopColor: Color? = null,
    lipColorOverride: Color? = null,
    contentColor: Color = Ink,
    horizontalPadding: androidx.compose.ui.unit.Dp = 18.dp,
    fillWidth: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val dark = WithFamTheme.isDark
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && enabled) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessHigh),
        label = "pillScale",
    )

    val fill = when {
        !enabled -> if (dark) Color(0xFF2D2534) else Color(0xFFE7E2E7)
        pressed -> Color(
            red = (containerColor.red * 0.90f).coerceIn(0f, 1f),
            green = (containerColor.green * 0.90f).coerceIn(0f, 1f),
            blue = (containerColor.blue * 0.90f).coerceIn(0f, 1f),
            alpha = 1f,
        )
        else -> containerColor
    }
    val textColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        else -> contentColor
    }
    val fontSizeSp = if (height <= 46.dp) 14.sp else 16.sp

    Box(
        modifier = modifier
            .then(if (fillWidth) Modifier else Modifier.width(IntrinsicSize.Max))
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(fill, CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides textColor) {
                leadingIcon?.invoke()
            }
            Text(
                label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = fontSizeSp,
                    letterSpacing = 0.1.sp,
                ),
                color = textColor,
                maxLines = 1,
            )
            CompositionLocalProvider(LocalContentColor provides textColor) {
                trailingIcon?.invoke()
            }
        }
    }
}

/**
 * Clean, modern fully-curved secondary outline pill button (flat crisp border, no 3D lip).
 */
@Composable
internal fun ClayOutlineButton(
    label: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 48.dp,
    fillWidth: Boolean = true,
    horizontalPadding: androidx.compose.ui.unit.Dp = 18.dp,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color? = null,
    lipColorOverride: Color? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val dark = WithFamTheme.isDark
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && enabled) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessHigh),
        label = "pillOutScale",
    )

    val rimColor = when {
        !enabled -> if (dark) Color(0xFF352B3B) else Color(0xFFE5E0E5)
        borderColor != null -> borderColor
        else -> if (dark) Color(0xFF47394D) else Color(0xFFDAD4DC)
    }
    val fill = when {
        !enabled -> if (dark) Color(0xFF1F1924) else Color(0xFFF3EFF2)
        pressed -> if (dark) Color(0xFF2B2231) else Color(0xFFEFECF0)
        else -> WithFamTheme.colors.cardSurface
    }
    val textTint = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val fontSizeSp = if (height <= 44.dp) 13.5.sp else 14.5.sp

    Box(
        modifier = modifier
            .then(if (fillWidth) Modifier else Modifier.width(IntrinsicSize.Max))
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(fill, CircleShape)
            .border(1.dp, rimColor, CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides textTint) {
                leadingIcon?.invoke()
            }
            Text(
                label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = fontSizeSp,
                    letterSpacing = 0.05.sp,
                ),
                color = textTint,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium)

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    ModernCard(content = content)
}

@Composable
internal fun FamilyScreen(
    m: FamilyModel,
    onInvite: () -> Unit = {},
    onManageCircle: () -> Unit = {},
) {
    val f = m.family
    if (f == null) {
        Panel {
            Text(
                if (m.busy) "Loading your circle…" else "Couldn’t load your circle yet.",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                "Check your internet connection and tap Retry.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClayOutlineButton(label = "Retry", enabled = !m.busy, height = 44.dp, fillWidth = false, onClick = m::refresh)
                ClayOutlineButton(label = "Sign out", enabled = !m.busy, height = 44.dp, fillWidth = false, onClick = m::signOut)
            }
        }
        return
    }
    val ready = !m.busy && m.stop == null
    if (f.id == null) {
        CircleSetup(m)
        return
    }

    ModernCard {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        f.name ?: "My circle",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (f.isAdmin(m.currentUid)) {
                        Surface(
                            shape = CircleShape,
                            color = Coral.copy(alpha = if (WithFamTheme.isDark) 0.22f else 0.12f),
                        ) {
                            Text(
                                "Admin",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Coral,
                            )
                        }
                    }
                }
                Text(
                    if (f.isAdmin(m.currentUid)) "Rename circle, Bubble access, members"
                    else "Bubble privacy, members, leave circle",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ClayOutlineButton(
                label = "Manage circle",
                enabled = !m.busy,
                height = 42.dp,
                horizontalPadding = 14.dp,
                fillWidth = false,
                onClick = onManageCircle,
            )
        }
    }

    ModernCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.header_3d_invite), null, Modifier.size(52.dp))
            Column(Modifier.weight(1f)) {
                Text("Invite family", style = MaterialTheme.typography.titleMedium)
                Text("One person per code · Valid for 7 days", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (f.people.isEmpty()) {
            Text("Invite another adult to join your circle. Only share the code with the intended person.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Primary("Create invitation", ready, onInvite)
    }

    ModernCard {
        Text("Circle members", style = MaterialTheme.typography.titleMedium)
        if (f.people.isEmpty()) {
            Text(
                "Invite family members to add them to your circle.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        f.people.forEachIndexed { idx, person ->
            if (idx > 0) HorizontalDivider(color = WithFamTheme.colors.glassBorder)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Avatar(person, WithFamTheme.colors.selfAccent, 46.dp)
                Column(Modifier.weight(1f)) {
                    Text(person.name, style = MaterialTheme.typography.titleSmall)
                    if (!person.phone.isNullOrBlank()) {
                        Text(
                            person.phone,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                FamilyCall(person)
            }
        }
    }
}
