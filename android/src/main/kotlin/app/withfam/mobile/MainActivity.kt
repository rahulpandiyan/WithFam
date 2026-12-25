package app.withfam.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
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
    private val model by viewModels<FamilyModel>()
    private var pendingDeepLink by mutableStateOf<NotificationDeepLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WithFamNotifications.ensureChannels(this)
        pendingDeepLink = parseDeepLink(intent)
        setContent {
            WithFamTheme {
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
    JOURNEYS("Journeys"),
    SAFETY("Safety"),
    FAMILY("Family"),
}

private val stamp = DateTimeFormatter.ofPattern("d MMM · h:mm a").withZone(ZoneId.systemDefault())

@Composable
private fun WithFamApp(
    m: FamilyModel,
    deepLink: NotificationDeepLink? = null,
    onConsumeDeepLink: () -> Unit = {},
) {
    var tab by rememberSaveable(m.name) { mutableStateOf(AppTab.MAP) }
    var focusedMemberId by remember { mutableStateOf<String?>(null) }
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

    if (m.name == null) {
        Scaffold { inset ->
            Column(
                Modifier
                    .padding(inset)
                    .imePadding()
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AppHeader(m)
                Welcome(m)
            }
        }
        return
    }

    if (tab == AppTab.MAP) {
        FullScreenMapScreen(
            m = m,
            initialFocusId = focusedMemberId,
            onFocusConsumed = { focusedMemberId = null },
            onSelectTab = { tab = it },
        )
        return
    }

    val colors = MaterialTheme.colorScheme
    Scaffold(
        bottomBar = {
            CoralPopBottomBar(
                selected = tab,
                onSelect = { next ->
                    if (next != tab) m.clearNotice()
                    tab = next
                },
            )
        },
    ) { inset ->
        Column(
            Modifier
                .padding(inset)
                .imePadding()
                .fillMaxSize()
                .verticalScroll(key(tab) { rememberScrollState() })
                .padding(horizontal = 22.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AppHeader(m)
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
                            "Stopped on this phone. Waiting for server confirmation.",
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
                AppTab.JOURNEYS -> JourneysScreen(m, onOpenFamily = { tab = AppTab.FAMILY })
                AppTab.SAFETY -> SafetyScreen(m)
                AppTab.FAMILY -> FamilyScreen(m)
                AppTab.MAP -> Unit
            }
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

@Composable
private fun AppHeader(m: FamilyModel) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Image(
            painterResource(if (isSystemInDarkTheme()) R.drawable.withfam_dark else R.drawable.withfam),
            "WithFam",
            Modifier.width(136.dp),
        )
        if (m.name != null) OutlinedButton(m::refresh, enabled = !m.busy) {
            Text("Refresh", color = colors.onSurface)
        }
    }
}

@Composable
private fun CoralPopBottomBar(selected: AppTab, onSelect: (AppTab) -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val barBg = if (dark) Color(0xFF1F1625) else Color(0xFFFFFFFF)
    val border = if (dark) Color(0x26FFFFFF) else Color(0x16231725)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = barBg,
        shadowElevation = 10.dp,
        border = BorderStroke(0.5.dp, border),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            AppTab.entries.forEach { item ->
                val active = item == selected
                val tint = when {
                    active && item == AppTab.SAFETY -> Color(0xFFB91C1C)
                    active -> Ink
                    else -> colors.onSurfaceVariant
                }
                val bg = when {
                    active && item == AppTab.SAFETY -> Color(0xFFFEE2E2)
                    active -> PeachAccent
                    else -> Color.Transparent
                }
                Surface(
                    onClick = { onSelect(item) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(18.dp),
                    color = bg,
                ) {
                    Column(
                        Modifier.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        TabIcon(item, tint)
                        Text(
                            item.label,
                            fontFamily = Manrope,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 11.sp,
                            color = tint,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: AppTab, tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (tab) {
            AppTab.MAP -> {
                val pin = Path().apply {
                    moveTo(w * 0.5f, h * 0.90f)
                    cubicTo(w * 0.18f, h * 0.58f, w * 0.18f, h * 0.16f, w * 0.5f, h * 0.14f)
                    cubicTo(w * 0.82f, h * 0.16f, w * 0.82f, h * 0.58f, w * 0.5f, h * 0.90f)
                    close()
                }
                drawPath(pin, tint, style = stroke)
                drawCircle(tint, w * 0.13f, Offset(w * 0.5f, h * 0.42f))
            }
            AppTab.JOURNEYS -> {
                drawCircle(tint, w * 0.12f, Offset(w * 0.24f, h * 0.74f))
                drawCircle(tint, w * 0.12f, Offset(w * 0.76f, h * 0.26f))
                val route = Path().apply {
                    moveTo(w * 0.34f, h * 0.74f)
                    cubicTo(w * 0.70f, h * 0.74f, w * 0.30f, h * 0.26f, w * 0.66f, h * 0.26f)
                }
                drawPath(route, tint, style = stroke)
            }
            AppTab.SAFETY -> {
                val shield = Path().apply {
                    moveTo(w * 0.5f, h * 0.10f)
                    lineTo(w * 0.84f, h * 0.24f)
                    lineTo(w * 0.84f, h * 0.52f)
                    cubicTo(w * 0.84f, h * 0.74f, w * 0.66f, h * 0.86f, w * 0.5f, h * 0.92f)
                    cubicTo(w * 0.34f, h * 0.86f, w * 0.16f, h * 0.74f, w * 0.16f, h * 0.52f)
                    lineTo(w * 0.16f, h * 0.24f)
                    close()
                }
                drawPath(shield, tint, style = stroke)
                drawLine(tint, Offset(w * 0.5f, h * 0.36f), Offset(w * 0.5f, h * 0.64f), strokeWidth = 1.9.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.50f), Offset(w * 0.64f, h * 0.50f), strokeWidth = 1.9.dp.toPx(), cap = StrokeCap.Round)
            }
            AppTab.FAMILY -> {
                drawCircle(tint, w * 0.16f, Offset(w * 0.36f, h * 0.32f), style = stroke)
                drawCircle(tint, w * 0.13f, Offset(w * 0.70f, h * 0.38f), style = stroke)
                val p1 = Path().apply {
                    moveTo(w * 0.12f, h * 0.84f)
                    cubicTo(w * 0.12f, h * 0.60f, w * 0.60f, h * 0.60f, w * 0.60f, h * 0.84f)
                }
                val p2 = Path().apply {
                    moveTo(w * 0.62f, h * 0.82f)
                    cubicTo(w * 0.64f, h * 0.64f, w * 0.88f, h * 0.64f, w * 0.88f, h * 0.82f)
                }
                drawPath(p1, tint, style = stroke)
                drawPath(p2, tint, style = stroke)
            }
        }
    }
}

/** Sleek full-bleed map experience with floating frosted header, floating SOS pill & bottom sheet. */
@Composable
private fun FullScreenMapScreen(
    m: FamilyModel,
    initialFocusId: String? = null,
    onFocusConsumed: () -> Unit = {},
    onSelectTab: (AppTab) -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val mapState = rememberFamilyMapState(m)
    var follow by remember { mutableStateOf("all") }
    var sheetExpanded by rememberSaveable { mutableStateOf(false) }
    var detailMemberId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialFocusId, mapState.pins) {
        val target = initialFocusId ?: return@LaunchedEffect
        if (mapState.pins.any { it.subject == target }) {
            follow = target
            detailMemberId = target
            onFocusConsumed()
        }
    }

    val glass = if (dark) Color(0xE8231926) else Color(0xECFFF5F3)
    val sheetBg = if (dark) Color(0xFF17111D) else Color(0xFFFFF5F3)
    val pillBorder = if (dark) Color(0x2EFFFFFF) else Color(0x18231725)
    val sheetHeight = if (sheetExpanded) 370.dp else 258.dp
    val navBarHeight = 64.dp

    val inset = WindowInsets.systemBars.asPaddingValues()
    val topBarClearance = inset.calculateTopPadding() + 74.dp
    val bottomClearance = sheetHeight + navBarHeight + inset.calculateBottomPadding()

    val detailPerson = detailMemberId?.let { id -> mapState.members.find { it.id == id } }
    val detailPin = detailMemberId?.let { id -> mapState.pins.find { it.subject == id } }
    val selfPin = mapState.pins.find { it.subject == "self" }
    val showingDetail = detailPerson != null && detailPin != null
    BackHandler(showingDetail) {
        detailMemberId = null
        follow = "all"
    }

    val screenHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    val mapBottomPad = if (showingDetail) {
        (screenHeight * 0.62f) + 12.dp
    } else bottomClearance

    Box(Modifier.fillMaxSize()) {
        FullScreenFamilyMap(
            state = mapState,
            follow = if (showingDetail) detailPerson!!.id else follow,
            select = { id ->
                follow = id
                if (id.isNotEmpty() && id != "all") detailMemberId = id
            },
            topOverlayPadding = topBarClearance,
            bottomOverlayPadding = mapBottomPad,
            showControls = !showingDetail,
            modifier = Modifier.fillMaxSize(),
        )

        if (showingDetail) {
            val age = ((mapState.now - detailPin!!.time.toEpochMilli()) / 1000).coerceAtLeast(0)
            MemberDetailOverlay(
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
            )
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
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = glass,
                border = BorderStroke(1.dp, pillBorder),
                shadowElevation = 6.dp,
            ) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    AppHeader(m)
                }
            }
            m.stop?.let {
                FloatingBanner("Stopped on this phone. Confirming removal with server…", colors.error, glass, pillBorder, actionLabel = "Retry", onAction = m::refresh)
            }
            m.error?.let { FloatingBanner(it, colors.error, glass, pillBorder, actionLabel = "×", onAction = m::clearError) }
            m.notice?.let { FloatingBanner(it, colors.onSurface, glass, pillBorder, actionLabel = "×", onAction = m::clearNotice) }
            Surface(
                onClick = { onSelectTab(AppTab.SAFETY) },
                shape = RoundedCornerShape(50),
                color = if (dark) Color(0xFF3A161D) else Color(0xFFFFFFFF),
                contentColor = Color(0xFFB91C1C),
                border = BorderStroke(1.5.dp, Color(0xFFB91C1C)),
                shadowElevation = 5.dp,
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(8.dp).background(Color(0xFFB91C1C), CircleShape))
                    Text("SOS", fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }

        // Collapsible bottom sheet + anchored 4-tab Coral Pop bottom bar
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(16.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .animateContentSize(),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = sheetBg,
                border = BorderStroke(1.dp, pillBorder),
            ) {
                Column(Modifier.fillMaxWidth().heightIn(max = sheetHeight)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { sheetExpanded = !sheetExpanded }
                            .padding(top = 10.dp, bottom = 8.dp, start = 20.dp, end = 20.dp),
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
                                f?.name ?: "Family map",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (f?.id != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        Modifier.size(8.dp).background(
                                            if (m.connected) Color(0xFF1F9D55) else Color(0xFFD97706),
                                            CircleShape,
                                        )
                                    )
                                    Text(
                                        if (m.connected) "Connected" else "Reconnecting…",
                                        fontSize = 12.sp,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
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
                                PrimaryShowMe(mapState.requestLocation)
                            } else if (p == null) {
                                Text(
                                    member.name + " · " + when {
                                        member.id == "self" -> "Waiting for location. Check device location settings."
                                        m.error != null -> "Couldn’t refresh"
                                        member.sharesLocation -> "Sharing enabled · Waiting for a recent fix"
                                        else -> "Not sharing with you"
                                    },
                                    color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            } else {
                                val age = ((mapState.now - p.time.toEpochMilli()) / 1000).coerceAtLeast(0)
                                val matchedPlace = m.matchPlace(p.lat, p.lon)
                                key(member.id) {
                                    MemberRow(member, p, age, follow == member.id, matchedPlace) {
                                        follow = member.id
                                        detailMemberId = member.id
                                    }
                                }
                            }
                        }

                        val f = m.family
                        if (f != null) {
                            Spacer(Modifier.height(2.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (f.grants.isNotEmpty()) {
                                    val active = LiveLocationService.active
                                    val sharingLabel = if (active.isEmpty()) "Sharing paused"
                                    else "Sharing with " + f.people
                                        .filter { p -> f.grants.any { it.viewer == p.id && it.id in active } }
                                        .joinToString { it.name }
                                    Text(
                                        sharingLabel,
                                        Modifier.weight(1f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onSurfaceVariant,
                                    )
                                    OutlinedButton(
                                        onClick = { m.stopSharing() },
                                        enabled = m.stop == null,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text("Stop", fontSize = 12.sp, color = colors.error, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Text(
                                        if (f.id == null) "Create or join a circle to start"
                                        else "Not sharing your location",
                                        Modifier.weight(1f),
                                        fontSize = 13.sp,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onSelectTab(AppTab.FAMILY) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(if (f.id == null) "Set up" else "Manage", fontSize = 12.sp, color = colors.onSurface, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
            CoralPopBottomBar(selected = AppTab.MAP, onSelect = onSelectTab)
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
private fun Primary(label: String, enabled: Boolean, click: () -> Unit) {
    Button(
        click,
        Modifier.fillMaxWidth().heightIn(min = 54.dp),
        enabled = enabled,
        border = if (enabled) BorderStroke(1.5.dp, Ink) else null,
        colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
    ) { Text(label, style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium)

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Welcome(m: FamilyModel) {
    val signup = m.creating
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var alias by rememberSaveable { mutableStateOf("") }
    var adult by rememberSaveable { mutableStateOf(false) }
    Landscape()
    Heading("Your family, on one map.")
    Text(if (signup) "New here? Create your own account with an email you can verify." else "Sign in with your verified WithFam account.")
    OutlinedButton({ m.toggleAuth(); password = "" }, enabled = !m.busy, modifier = Modifier.fillMaxWidth()) {
        Text(if (signup) "Already registered? Sign in" else "Create a new account", color = MaterialTheme.colorScheme.onSurface)
    }
    OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Email") })
    OutlinedTextField(
        password,
        { password = it },
        Modifier.fillMaxWidth(),
        singleLine = true,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        label = { Text("Password") },
    )
    if (signup) {
        OutlinedTextField(
            alias,
            { alias = it.take(32) },
            Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Display name") },
            shape = RoundedCornerShape(16.dp),
        )
        Row(
            Modifier.fillMaxWidth().toggleable(adult, role = Role.Checkbox) { adult = it }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(adult, null)
            Text("I’m 18 or older. I understand my chosen recipients can see my shared location.")
        }
    }
    m.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    m.notice?.let { Text(it) }
    Primary(
        if (m.busy) "Connecting…" else if (signup) "Create account" else "Sign in",
        !m.busy && email.contains("@") && password.length >= 6 && (!signup || (adult && alias.isNotBlank())),
    ) {
        m.authenticate(email.trim(), password, if (signup) alias.trim() else null)
        password = ""
    }
    Text("Use at least 6 characters for your password. Verify your email before signing in.")
}

@Composable
private fun FamilyScreen(m: FamilyModel) {
    var selected by remember { mutableStateOf<Person?>(null) }
    var shareAll by remember { mutableStateOf(false) }
    var ongoing by remember { mutableStateOf(true) }
    var explain by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val request = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val notifOk = android.os.Build.VERSION.SDK_INT < 33 ||
            context.getSystemService(android.app.NotificationManager::class.java)?.areNotificationsEnabled() == true
        if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == 0 && notifOk) {
            if (ongoing && !backgroundAllowed(context)) explain = true
            if (shareAll) {
                m.shareWithCircle(ongoing)
            } else {
                selected?.let { m.share(it, ongoing) }
            }
        } else {
            m.health = "Permission declined. Enable precise location and notifications to share."
        }
        selected = null
        shareAll = false
    }
    val background = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { explain = false }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("Keep sharing after a restart?") },
        text = { Text("WithFam uses precise location even when closed to update the people you selected. To resume after a restart, choose Permissions → Location → Allow all the time. You can stop sharing from the notification or Family.") },
        confirmButton = {
            TextButton(onClick = {
                explain = false
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    context.startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:${context.packageName}"),
                        )
                    )
                } else background.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }) { Text("Location settings", color = MaterialTheme.colorScheme.onSurface) }
        },
        dismissButton = { TextButton({ explain = false }) { Text("Later", color = MaterialTheme.colorScheme.onSurface) } },
    )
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
        var title by rememberSaveable { mutableStateOf("") }
        var code by rememberSaveable { mutableStateOf("") }
        Heading("Your circle")
        Text("Create a circle on one phone. On the other phone, join with its invitation code. Members see your display name. Sharing starts only when you choose a recipient.")
        Panel {
            OutlinedTextField(title, { title = it.take(48) }, Modifier.fillMaxWidth(), label = { Text("Circle name") }, singleLine = true)
            Primary("Create circle", ready && title.isNotBlank()) { m.create(title.trim()) }
        }
        Panel {
            OutlinedTextField(code, { code = it.trim().take(64) }, Modifier.fillMaxWidth(), label = { Text("Invitation code") })
            val id = runCatching { UUID.fromString(code) }.getOrNull()
            Primary("Join circle", ready && id != null) { m.join(id!!) }
        }
        OutlinedButton(m::signOut, enabled = ready) {
            Text("Sign out", color = MaterialTheme.colorScheme.onSurface)
        }
        return
    }
    Heading(f.name.orEmpty())
    Text("${m.name} (you) · ${f.people.size + 1} members")

    Text("My profile", style = MaterialTheme.typography.titleMedium)
    Panel {
        PhotoSettings(m, f)
        val canSignOut = f.grants.isEmpty() && LiveLocationService.active.isEmpty()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(m::signOut, enabled = ready && canSignOut) {
                Text("Sign out", color = if (canSignOut) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!canSignOut) {
                Text("Stop sharing first to sign out", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    Text("Circle & invites", style = MaterialTheme.typography.titleMedium)
    if (f.grants.any { it.until == null } && !backgroundAllowed(context)) {
        OutlinedButton({ explain = true }) { Text("Set up all-time access", color = MaterialTheme.colorScheme.onSurface) }
    }
    if (f.people.isEmpty()) Text("Invite another adult to join your circle. Only share the code with the intended person.")
    if (m.invite == null) Primary("Create invitation", ready, m::generate)
    m.invite?.let { code ->
        val clipboard = LocalClipboardManager.current
        Panel {
            Text("Single use · Valid for 7 days")
            SelectionContainer { Text(code) }
            Primary("Copy code", true) { clipboard.setText(AnnotatedString(code)) }
            OutlinedButton({ m.invite = null }) { Text("Hide code", color = MaterialTheme.colorScheme.onSurface) }
        }
    }
    if (f.people.isNotEmpty()) {
        Text("Location sharing", style = MaterialTheme.typography.titleMedium)
        val everyoneActive = f.people.all { person ->
            val g = f.grants.find { it.viewer == person.id }
            g != null && g.id in LiveLocationService.active
        }
        if (!everyoneActive) {
            Panel {
                Text(
                    "Share with all ${f.people.size} ${if (f.people.size == 1) "member" else "members"} in ${f.name.orEmpty()} at once (battery sharing included). You can still pause any person below.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Primary("Share with whole circle", ready) {
                    shareAll = true
                    selected = null
                    ongoing = true
                    val required = mutableListOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION)
                    if (android.os.Build.VERSION.SDK_INT >= 33) required.add(android.Manifest.permission.POST_NOTIFICATIONS)
                    request.launch(required.toTypedArray())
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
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
                Text("Share precise GPS with ${person.name} even when WithFam is closed. Stop anytime from the notification. Includes speed and direction when available. Last point visible for up to 15 minutes. Your latest location is stored in Firebase.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (m.health.contains("declined")) Text(m.health, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                fun begin(continuous: Boolean) {
                    selected = person
                    ongoing = continuous
                    val required = mutableListOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION)
                    if (android.os.Build.VERSION.SDK_INT >= 33) required.add(android.Manifest.permission.POST_NOTIFICATIONS)
                    request.launch(required.toTypedArray())
                }
                Primary(if (grant == null) "Share until I turn it off" else "Resume sharing", ready) {
                    begin(grant?.until == null)
                }
                if (grant == null) OutlinedButton({ begin(false) }, enabled = ready) {
                    Text("Share for 1 hour", color = MaterialTheme.colorScheme.onSurface)
                }
            }
            if (grant != null) {
                Text("Precise location · ${grant.until?.let { "Until ${stamp.format(it)}" } ?: "Until stopped"}")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Share my battery percentage with ${person.name}", Modifier.weight(1f))
                    Switch(checked = grant.battery, onCheckedChange = { m.shareBattery(grant, it) }, enabled = ready)
                }
                OutlinedButton({ m.stopSharing(grant.id) }, enabled = m.stop == null) {
                    Text("Remove access", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    Text("Phone health", style = MaterialTheme.typography.titleMedium)
    LocationHealthCard()
}
