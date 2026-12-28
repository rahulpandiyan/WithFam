package app.withfam.mobile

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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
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
    var tab by rememberSaveable(m.name) { mutableStateOf(AppTab.MAP) }
    var settings by rememberSaveable(m.name) { mutableStateOf<PreferencePage?>(null) }
    var placesRoute by remember(m.name) { mutableStateOf<PlacesRoute?>(null) }
    var sosPracticeMode by remember(m.name) { mutableStateOf<Boolean?>(null) }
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
        tab = when (link.tab) {
            "safety" -> AppTab.SAFETY
            "journeys" -> AppTab.JOURNEYS
            "family" -> AppTab.FAMILY
            else -> AppTab.MAP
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

    LaunchedEffect(rideState.deadline) { if (rideState.deadline > 0L) { settings = null; placesRoute = null; sosPracticeMode = null } }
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
        FullScreenMapScreen(
            m = m,
            onSettings = { settings=PreferencePage.Home },
            onPermissions = { settings=PreferencePage.Permissions },
            onSharing = { settings=PreferencePage.Sharing },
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
            Box(Modifier.fillMaxWidth()) {
            when(tab) {
                AppTab.JOURNEYS -> PageIntro("Driving","Your weekly report", R.drawable.wf_car)
                AppTab.SAFETY -> PageIntro("Safety","SOS and emergency contacts", R.drawable.wf_shield)
                AppTab.FAMILY -> PageIntro(m.family?.name ?: "Family",m.name.orEmpty() + "  ·  " + (m.family?.people.orEmpty().size + 1) + " in your circle", R.drawable.place_3d_home)
                else -> Unit
            }
                Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top=5.dp,end=14.dp)) {
                    SettingsButton({settings=PreferencePage.Home})
                }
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
                    DismissibleBanner(err, colors.error, onDismiss = m::clearError)
                }
                m.notice?.let { msg ->
                    DismissibleBanner(msg, colors.onSurface, onDismiss = m::clearNotice)
                }
                when (tab) {
                    AppTab.JOURNEYS -> JourneysScreen(m, onOpenFamily = { settings=PreferencePage.Sharing }, onRideSettings={settings=PreferencePage.Rides})
                    AppTab.SAFETY -> SafetyScreen(m, onOpenSos = { sosPracticeMode = it }, onContacts = { settings = PreferencePage.Contacts })
                    AppTab.FAMILY -> FamilyScreen(m,onManage={settings=PreferencePage.Sharing})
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

@Composable
private fun DismissibleBanner(text: String, textColor: Color, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, textColor.copy(alpha = 0.25f)),
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, Modifier.weight(1f), color = textColor, fontSize = 13.sp)
            TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("Dismiss", fontSize = 12.sp, color = textColor.copy(alpha = 0.75f))
            }
        }
    }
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
    val dark = WithFamTheme.isDark
    val colors = MaterialTheme.colorScheme
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val tabs = AppTab.entries
    val selectedIndex = tabs.indexOf(selected).coerceAtLeast(0)

    val glassFill = if (dark) Color(0xE0211927) else Color(0xF0FFFFFF)
    val rimColor = if (dark) Color(0x42FFFFFF) else Color(0xE6FFFFFF)
    val restingLensFill = if (dark) Color(0x36FF596A) else Color(0x22FF596A)
    val restingActiveTint = if (dark) Color(0xFFFF7A88) else Color(0xFFD92F47)
    val inactiveTint = colors.onSurfaceVariant.copy(alpha = if (dark) 0.78f else 0.85f)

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
                    elevation = if (dark) 18.dp else 14.dp,
                    shape = CircleShape,
                    ambientColor = Color(0x26150B14),
                    spotColor = Color(0x2E150B14),
                ),
            shape = CircleShape,
            color = glassFill,
            border = BorderStroke(
                width = 0.9.dp,
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(
                        rimColor,
                        if (dark) Color(0x18FFFFFF) else Color(0x22150B14),
                    )
                ),
            ),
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
                        .background(restingLensFill, CircleShape)
                        .border(
                            width = 0.7.dp,
                            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color(0x88FFFFFF), Color(0x28FF596A))
                            ),
                            shape = CircleShape,
                        ),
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
                                    contentDescription = item.label
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                TabIcon(item, active, tint)
                                Text(
                                    item.label,
                                    fontFamily = Manrope,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 10.5.sp,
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
        contentDescription = tab.label,
        tint = tint,
        modifier = Modifier.size(23.dp),
    )
}

/** Sleek full-bleed map experience with floating frosted header, floating SOS pill & bottom sheet. */
@Composable
private fun FullScreenMapScreen(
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
    val mapState = rememberFamilyMapState(m)
    var follow by remember { mutableStateOf("all") }
    var section by rememberSaveable(m.family?.id) { mutableStateOf(0) }
    var sheetExpanded by rememberSaveable { mutableStateOf(true) }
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
    val collapsedSheetHeight = 64.dp
    val sheetHeight = collapsedSheetHeight + (maxExpandDp * sheetProgress.value)
    val navBarHeight = 64.dp

    val inset = WindowInsets.systemBars.asPaddingValues()
    val topBarClearance = inset.calculateTopPadding() + 74.dp
    val bottomClearance = (if (sheetExpanded) collapsedSheetHeight + maxExpandDp * (if (fullyOpen) 1f else middle) else collapsedSheetHeight) + navBarHeight + inset.calculateBottomPadding()

    val detailPerson = detailMemberId?.let { id -> mapState.members.find { it.id == id } }
    val detailPin = detailMemberId?.let { id -> mapState.pins.find { it.subject == id } }
    val selfPin = mapState.pins.find { it.subject == "self" }
    val showingDetail = detailPerson != null && detailPin != null
    BackHandler(showingDetail || sheetExpanded) {
        if (showingDetail) {
            detailMemberId = null
            follow = "all"
        } else {
            snapSheet(false)
        }
    }

    val screenHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    val controlsBottomPad = sheetHeight + navBarHeight + inset.calculateBottomPadding()
    val mapBottomPad = if (showingDetail) {
        val peek = if (detailPerson!!.id == "self") 0.255f else 0.33f
        (screenHeight * peek) + 12.dp
    } else bottomClearance

    Box(Modifier.fillMaxSize()) {
        FullScreenFamilyMap(
            state = mapState,
            follow = follow,
            select = { id ->
                follow = id
                if (id.isNotEmpty() && id != "all") detailMemberId = id
                if (id.isEmpty() && detailMemberId == null && sheetExpanded) snapSheet(false)
            },
            topOverlayPadding = topBarClearance,
            bottomOverlayPadding = mapBottomPad,
            controlsBottomPadding = controlsBottomPad,
            showControls = !showingDetail,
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
                    detailMemberId = null
                    follow = "all"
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
                Surface(shape=CircleShape,color=Coral,shadowElevation=5.dp,border=BorderStroke(1.dp,Ink)) {
                    Signature(Modifier.width(154.dp).height(48.dp).padding(horizontal=5.dp))
                }
                Spacer(Modifier.weight(1f))
                Surface(onClick=m::refresh,enabled=!m.busy,color=wfColors.glassSurface,contentColor=colors.onSurface,shape=CircleShape,shadowElevation=6.dp,modifier=Modifier.size(52.dp)) {
                    Box(contentAlignment=Alignment.Center) {
                        Icon(Iconsax.Outline.Refresh,"Refresh",Modifier.size(23.dp),tint=colors.onSurface)
                    }
                }
                SettingsButton(onSettings,floating=true)
            }
            m.stop?.let {
                FloatingBanner("Sharing stopped here. Checking that access was removed…", colors.error, glass, pillBorder, actionLabel = "Retry", onAction = m::refresh)
            }
            m.error?.let { FloatingBanner(it, colors.error, glass, pillBorder, actionLabel = "×", onAction = m::clearError) }
            m.notice?.let { FloatingBanner(it, colors.onSurface, glass, pillBorder, actionLabel = "×", onAction = m::clearNotice) }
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

        // Larger thumb-friendly SOS pill anchored bottom-left, gliding right above the bottom sheet.
        val sosTint = wfColors.statusAlert
        Surface(
            onClick = onOpenSos,
            shape = CircleShape,
            color = wfColors.statusAlertBg,
            contentColor = sosTint,
            border = BorderStroke(1.5.dp, sosTint),
            shadowElevation = 7.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, bottom = controlsBottomPad + 14.dp)
                .height(52.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Iconsax.Outline.Danger,
                    contentDescription = "SOS",
                    tint = sosTint,
                    modifier = Modifier.size(20.dp),
                )
                Text("SOS", fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
                    .shadow(16.dp, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .then(dragModifier),
                shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
                color = sheetBg,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = if (sheetExpanded) "Collapse circle" else "Expand circle") { snapSheet(!sheetExpanded) }
                            .padding(
                                top = 10.dp,
                                bottom = if (sheetProgress.value > 0.05f) 8.dp else 14.dp,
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

                    if (sheetProgress.value > 0.005f) Column(
                        Modifier
                            .fillMaxWidth()
                            .height(maxExpandDp * sheetProgress.value)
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
                        if (section == 2) {
                            Spacer(Modifier.height(8.dp))
                            FamilyNearby(mapState, onPlaces = { onOpenPlaces(PlacesRoute.List) },
                                onMember = { id -> follow = id; detailMemberId = id })
                            LateArrivalsCard(m.lateArrivalAlerts, m.family?.people.orEmpty())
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
                                    Surface(color = colors.surface) {
                                        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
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

                            val f = m.family
                            val sharingOff = f != null && (f.id == null || f.grants.isEmpty() || LiveLocationService.active.isEmpty())
                            if (sharingOff) {
                                Spacer(Modifier.height(8.dp))
                                Surface(
                                    onClick = onSharing,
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
                                                f?.id == null -> "Create or join a circle to start"
                                                f.grants.isEmpty() -> "Your location is off"
                                                else -> "Location sharing is paused"
                                            },
                                            Modifier.weight(1f),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = wfColors.statusWarning,
                                        )
                                        Text(if (f?.id == null) "Set up" else "Turn on", style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { onSelectTab(AppTab.FAMILY) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                shape = CircleShape,
                            ) {
                                Icon(Iconsax.Outline.UserAdd, null, Modifier.size(20.dp), tint = colors.onSurface)
                                Spacer(Modifier.width(8.dp))
                                Text("Invite family", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(colors.surface)) {
                CoralPopBottomBar(selected = AppTab.MAP, onSelect = onSelectTab)
            }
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
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        shadowElevation = 4.dp,
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = if (actionLabel != null) 6.dp else 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, Modifier.weight(1f), color = textColor, fontSize = 13.sp)
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(actionLabel, color = textColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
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
 * Modern tactile 3D claymorphism primary button (Apple HIG clarity + soft clay depth).
 * Features a subtle bottom thickness lip, top studio specular rim, glossy coral gradient,
 * and physical press-down spring feedback.
 */
@Composable
internal fun ClayButton(
    label: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    trailingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val dark = WithFamTheme.isDark
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressOffset by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (pressed && enabled) 1.5.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessHigh),
        label = "clayPressY",
    )
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && enabled) 0.99f else 1f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessHigh),
        label = "clayScale",
    )

    val lipColor = when {
        !enabled -> if (dark) Color(0xFF2B2232) else Color(0xFFD9D1D7)
        else -> Color(0xFFD93B50)
    }
    val bodyBrush = if (enabled) {
        androidx.compose.ui.graphics.Brush.verticalGradient(
            if (pressed) listOf(Color(0xFFFA5062), Color(0xFFEE4458))
            else listOf(Color(0xFFFF6877), Color(0xFFFF596A), Color(0xFFF64D5E))
        )
    } else {
        androidx.compose.ui.graphics.Brush.verticalGradient(
            if (dark) listOf(Color(0xFF3A2F42), Color(0xFF33293A))
            else listOf(Color(0xFFE9E2E7), Color(0xFFDFD7DD))
        )
    }
    val textColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
        else -> Ink
    }
    val heightDp = 54.dp

    Box(
        modifier = modifier
            .height(heightDp + 1.8.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (enabled && !pressed) 5.dp else 1.dp,
                shape = CircleShape,
                ambientColor = if (enabled) Color(0x38FF596A) else Color.Transparent,
                spotColor = if (enabled) Color(0x45FF596A) else Color.Transparent,
            )
            .background(lipColor, CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp)
                .offset(y = pressOffset)
                .background(bodyBrush, CircleShape)
                .border(
                    width = 0.75.dp,
                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                        if (enabled) listOf(Color(0x4DFFFFFF), Color(0x10B91C1C))
                        else listOf(Color(0x33FFFFFF), Color.Transparent)
                    ),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                        letterSpacing = 0.1.sp,
                    ),
                    color = textColor,
                    maxLines = 1,
                )
                trailingIcon?.invoke()
            }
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
internal fun FamilyScreen(m: FamilyModel, sharingOnly:Boolean=false, onManage:()->Unit={}, onPermissions:()->Unit={}) {
    val context = androidx.compose.ui.platform.LocalContext.current
    fun startSharing(action:()->Unit) {
        if (context.sharingReady()) action() else onPermissions()
    }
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
                OutlinedButton(onClick = m::refresh, enabled = !m.busy) {
                    Text("Retry", color = MaterialTheme.colorScheme.onSurface)
                }
                OutlinedButton(onClick = m::signOut, enabled = !m.busy && m.stop == null && LiveLocationService.active.isEmpty()) {
                    Text("Sign out", color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        return
    }
    val ready = !m.busy && m.stop == null
    if (f.id == null) {
        CircleSetup(m)
        return
    }

    if (!sharingOnly) {
        ModernCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(painterResource(R.drawable.wf_invite), null, Modifier.size(48.dp))
                Column(Modifier.weight(1f)) {
                    Text("Invite family", style = MaterialTheme.typography.titleMedium)
                    Text("One person per code · Valid for 7 days", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (f.people.isEmpty()) Text("Invite another adult to join your circle. Only share the code with the intended person.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (m.invite == null) Primary("Create invitation", ready, m::generate)
            m.invite?.let { rawCode ->
                val displayCode = InviteCodes.formatDisplayCode(rawCode)
                val qrPayload = InviteCodes.qrPayload(rawCode)
                val qrBitmap = remember(qrPayload) {
                    InviteCodes.generateQrBitmap(qrPayload, sizePx = 560)?.asImageBitmap()
                }
                val clipboard = LocalClipboardManager.current
                val ctx = LocalContext.current
                var copied by remember(rawCode) { mutableStateOf(false) }
                LaunchedEffect(copied) {
                    if (copied) {
                        delay(1800L)
                        copied = false
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            "Scan to join ${f.name.orEmpty().ifBlank { "circle" }}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (qrBitmap != null) {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = Color.White,
                                shadowElevation = 2.dp,
                                border = BorderStroke(1.dp, WithFamTheme.colors.glassBorder),
                            ) {
                                Image(
                                    bitmap = qrBitmap,
                                    contentDescription = "Invitation QR code",
                                    modifier = Modifier.size(196.dp).padding(10.dp),
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, WithFamTheme.colors.glassBorder),
                        ) {
                            SelectionContainer {
                                Text(
                                    displayCode,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 3.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            android.content.Intent.EXTRA_TEXT,
                                            "Join my WithFam circle (${f.name.orEmpty().ifBlank { "Family" }})!\nUse invite code: $displayCode",
                                        )
                                    }
                                    runCatching {
                                        ctx.startActivity(android.content.Intent.createChooser(share, "Share invite code"))
                                    }
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                            ) {
                                Text("Share", style = MaterialTheme.typography.labelLarge)
                            }
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(displayCode))
                                    copied = true
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Text(if (copied) "Copied!" else "Copy", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        TextButton({ m.invite = null }) {
                            Text("Hide code", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        ModernCard {
            Text("Who can see me", style = MaterialTheme.typography.titleMedium)
            if (f.people.isEmpty()) Text("When someone joins, you can choose whether to share your location.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            f.people.forEachIndexed { idx, person ->
                if (idx > 0) HorizontalDivider(color = WithFamTheme.colors.glassBorder)
                val grant = f.grants.find { it.viewer == person.id }
                val activeNow = grant != null && grant.id in LiveLocationService.active
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onManage).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Avatar(person, WithFamTheme.colors.selfAccent, 46.dp)
                    Column(Modifier.weight(1f)) {
                        Text(person.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            when {
                                grant == null -> "Not sharing"
                                !activeNow -> "Sharing paused"
                                grant.battery -> "Location and battery"
                                else -> "Location only"
                            },
                            color = if (activeNow) WithFamTheme.colors.statusLive else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    FamilyCall(person)
                    Icon(Iconsax.Outline.ArrowRight2, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (f.people.isNotEmpty()) OutlinedButton(onManage, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Manage sharing", color = MaterialTheme.colorScheme.onSurface)
            }
        }
        return
    }
    if (f.people.isEmpty()) {
        ModernCard { Text("Invite someone from Family to start sharing.", style = MaterialTheme.typography.bodyMedium) }
        return
    }
    if (f.people.isNotEmpty()) {
        Text("People you choose can see your precise location, speed and direction, even when the app is closed. We store your latest location online and show it for up to 15 minutes.", style=MaterialTheme.typography.bodyMedium)
        val everyoneActive = f.people.all { person ->
            val g = f.grants.find { it.viewer == person.id }
            g != null && g.id in LiveLocationService.active
        }
        if (!everyoneActive) {
            Panel {
                Text(
                    "Sharing with everyone also shares your battery level. You can change this for each person below.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Primary("Share with everyone", ready) {
                    startSharing { m.shareWithCircle(true) }
                }
            }
        }
    }
    f.people.forEach { person ->
        val grant = f.grants.find { it.viewer == person.id }
        val isActiveNow = grant != null && grant.id in LiveLocationService.active
        val statusText = when {
            isActiveNow -> "Active"
            grant != null -> "Paused"
            else -> "Off"
        }
        val statusColor = when {
            isActiveNow -> Color(0xFF1F9D55)
            grant != null -> Color(0xFFB45309)
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Panel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Avatar(person,Ink,42.dp)
                Text(person.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusColor.copy(alpha = 0.14f),
                ) {
                    Text(
                        statusText,
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                    )
                }
            }
            if (grant == null || grant.id !in LiveLocationService.active) {
                fun begin(continuous: Boolean) = startSharing { m.share(person,continuous) }
                Primary(if (grant == null) "Share until I turn it off" else "Resume sharing", ready) {
                    begin(grant?.until == null)
                }
                if (grant == null) OutlinedButton({ begin(false) }, enabled = ready) {
                    Text("Share for 1 hour", color = MaterialTheme.colorScheme.onSurface)
                }
            }
            if (grant != null) {
                Text(grant.until?.let { "Sharing until ${stamp.format(it)}" } ?: "Sharing until you stop",style=MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Battery level, charging and low battery alerts", Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    Switch(checked = grant.battery, onCheckedChange = { m.shareBattery(grant, it) }, enabled = ready)
                }
                OutlinedButton({ m.stopSharing(grant.id) }, enabled = m.stop == null) {
                    Text("Stop sharing", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
