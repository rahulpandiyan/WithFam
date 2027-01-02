package app.withfam.mobile

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.*
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class HelpCategory(val label: String, val accent: Color) {
    TOW("Tow", Color(0xFFD97706)),
    FUEL("Fuel", Color(0xFF0284C7)),
    MEDICAL("Medical", Color(0xFFE11D48)),
    POLICE("Police", Color(0xFF4F46E5)),
}

private val EmergencyRed = Color(0xFFD92D45)
private val EmergencyRedDark = Color(0xFFFF5C70)
private const val KEY_DISMISSED_ALERTS = "wf_dismissed_safety_alerts"
private const val ALERT_ACTIVE_WINDOW_MS = 2 * 3_600_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SafetyScreen(
    m: FamilyModel,
    onOpenSos: (Boolean) -> Unit,
    onContacts: () -> Unit,
    onStartFakeCall: (caller: String, delaySeconds: Int) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val prefs = remember(context) { EncryptedCheckInQueueStore(context.applicationContext).preferences }
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val dark = WithFamTheme.isDark
    val cardBg = wfColors.cardSurface
    val dividerColor = colors.outlineVariant.copy(alpha = if (dark) 0.40f else 0.55f)
    val sosTint = if (dark) EmergencyRedDark else EmergencyRed
    val circle = m.family?.people.orEmpty()
    val saved = remember(m.currentUid) { loadTrustedContacts(context) }

    if (RideGuard.ui.deadline > 0L) RideCard(m)

    val myFix = LiveLocationService.lastFix ?: bestUserCoords(context)?.let { (lat, lon) ->
        Pin("self", lat, lon, 50.0, java.time.Instant.now())
    }
    var vehicleCard by remember { mutableStateOf(VehicleSafetyStore.load(context)) }
    var showVehicleSheet by remember { mutableStateOf(false) }
    var medicalCard by remember { mutableStateOf(MedicalIdStore.load(context)) }
    var showMedicalSheet by remember { mutableStateOf(false) }
    var showPinSheet by remember { mutableStateOf(false) }
    var pinConfigured by remember { mutableStateOf(DuressPinStore.isConfigured(context)) }
    var duressConfigured by remember { mutableStateOf(DuressPinStore.hasDuressPin(context)) }
    var showGuestLabelSheet by remember { mutableStateOf(false) }
    var pendingGuestMins by remember { mutableIntStateOf(60) }
    var showFakeCallSheet by remember { mutableStateOf(false) }
    var checkTimer by remember { mutableStateOf(SafetyCheckTimerStore.load(context)) }
    var dailyState by remember { mutableStateOf(DailyCheckInStore.load(context)) }
    var dismissedAlerts by remember {
        mutableStateOf(prefs.getStringSet(KEY_DISMISSED_ALERTS, emptySet()).orEmpty().toSet())
    }
    var timerNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Stay live-synced with Settings toggles (e.g., turning Daily check-in off/on).
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("daily_checkin_")) {
                dailyState = DailyCheckInStore.load(context)
            }
            if (key == null || key == KEY_DISMISSED_ALERTS) {
                dismissedAlerts = prefs.getStringSet(KEY_DISMISSED_ALERTS, emptySet()).orEmpty().toSet()
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        dailyState = DailyCheckInStore.load(context)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    LaunchedEffect(checkTimer?.endAtMs) {
        if (checkTimer != null) {
            while (checkTimer != null) {
                timerNowMs = System.currentTimeMillis()
                kotlinx.coroutines.delay(1000L)
            }
        }
    }

    fun dismissAlert(eventId: String) {
        val next = (dismissedAlerts + eventId).toList().takeLast(60).toSet()
        dismissedAlerts = next
        prefs.edit().putStringSet(KEY_DISMISSED_ALERTS, next).apply()
    }

    // =========================================================================
    // 1. RIGHT NOW — Active unresolved circle alerts (auto-cleared on reply / dismissible)
    // =========================================================================
    val nowMsAlert = System.currentTimeMillis()
    val activeCircleAlerts = m.events.filter { ev ->
        if (ev.type !in setOf("SOS", "RIDE_CHECK")) return@filter false
        if (ev.subject == m.currentUid) return@filter false
        if (ev.eventId in dismissedAlerts) return@filter false
        val evMs = ev.observedAt.toEpochMilli()
        if ((nowMsAlert - evMs) > ALERT_ACTIVE_WINDOW_MS) return@filter false
        // Hide if the same person sent a newer confirmation/reply after this alert.
        val resolvedByNewer = m.events.any { later ->
            later.subject == ev.subject &&
                later.observedAt.toEpochMilli() > evMs &&
                when (ev.type) {
                    "RIDE_CHECK" -> later.type in setOf("RIDE_REPLY", "DAILY_OK")
                    else -> later.type == "DAILY_OK"
                }
        }
        !resolvedByNewer
    }.take(2)

    activeCircleAlerts.forEach { ev ->
        val acks = m.alertAcks[ev.eventId].orEmpty()
        val ackSummary = formatAlertAckSummary(acks)
        val iAcked = acks.any { it.uid == m.currentUid }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = sosTint.copy(alpha = if (dark) 0.22f else 0.10f),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SafetyIconMedallion(Iconsax.Outline.Danger, sosTint)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (ev.type == "SOS") "${ev.subjectName} triggered SOS" else "${ev.subjectName} · Unconfirmed ride check",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = sosTint,
                        )
                        if (ackSummary != null) {
                            Text(
                                ackSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    Surface(
                        onClick = { dismissAlert(ev.eventId) },
                        shape = CircleShape,
                        color = colors.surface.copy(alpha = if (dark) 0.35f else 0.72f),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("×", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!iAcked) {
                        ClayButton(
                            label = "I’m checking on them",
                            fillWidth = false,
                            height = 42.dp,
                            horizontalPadding = 14.dp,
                            containerColor = EmergencyRed,
                            contentColor = Color.White,
                            onClick = { m.ackAlert(ev.eventId, "CHECKING") },
                        )
                    }
                    circle.find { it.id == ev.subject }?.phone?.let(::profilePhone)?.let { phone ->
                        ClayOutlineButton(
                            label = "Call",
                            fillWidth = false,
                            height = 42.dp,
                            horizontalPadding = 16.dp,
                            onClick = {
                                runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) }
                            },
                        )
                    }
                    if (iAcked) {
                        ClayOutlineButton(
                            label = "Dismiss",
                            fillWidth = false,
                            height = 42.dp,
                            horizontalPadding = 16.dp,
                            onClick = { dismissAlert(ev.eventId) },
                        )
                    }
                }
            }
        }
    }

    // Status-only privacy pill (FR-07) when live pin uploads are paused.
    if (m.statusOnlyMode) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Coral.copy(alpha = if (dark) 0.18f else 0.09f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Iconsax.Outline.ShieldTick, null, Modifier.size(16.dp), tint = Coral)
                Text(
                    words("Places only mode active — live pin uploads are paused."),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurface,
                )
            }
        }
    }

    // =========================================================================
    // 2. EMERGENCY — Circle SOS + immediate lifelines (Offline SMS, Share spot)
    // =========================================================================
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = if (dark) Color(0xFF331822) else Color(0xFFFFEFEF),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(EmergencyRed.copy(alpha = if (dark) 0.25f else 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic3d_mega),
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        words("Circle SOS"),
                        fontFamily = Manrope,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Text(
                        if (circle.isEmpty()) "Add family to receive live alerts."
                        else "Alert ${circle.size} ${if (circle.size == 1) "member" else "members"} with your live location.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Surface(
                    onClick = { onOpenSos(true) },
                    shape = CircleShape,
                    color = colors.surface.copy(alpha = if (dark) 0.35f else 0.72f),
                ) {
                    Text(
                        words("Practice"),
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                }
            }
            ClayButton(
                label = words("Open SOS"),
                modifier = Modifier.fillMaxWidth(),
                height = 50.dp,
                containerColor = EmergencyRed,
                contentColor = Color.White,
                leadingIcon = { Icon(Iconsax.Outline.Danger, null, Modifier.size(19.dp), tint = Color.White) },
                onClick = { onOpenSos(false) },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = {
                        val who = m.name?.takeIf { it.isNotBlank() } ?: "I"
                        val place = myFix?.let { m.matchPlace(it.lat, it.lon)?.label }
                        val msg = buildOfflineSosSmsBody(who, myFix, place, vehicleCard, BatteryHealth.fromAndroid(context).percent)
                        val nums = buildList {
                            circle.mapNotNull { it.phone }.forEach(::add)
                            saved.map { it.phone }.forEach(::add)
                        }
                        openOfflineSmsComposer(context, nums, msg)
                    },
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = CircleShape,
                    color = colors.surface.copy(alpha = if (dark) 0.35f else 0.80f),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Iconsax.Outline.Sms, null, Modifier.size(16.dp), tint = colors.onSurface)
                        Text("Offline SMS", fontFamily = Manrope, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    }
                }
                Surface(
                    onClick = {
                        val fix = myFix
                        if (fix == null) {
                            Toast.makeText(context, "Waiting for a GPS fix to share.", Toast.LENGTH_SHORT).show()
                        } else {
                            val coords = String.format(Locale.US, "%.6f,%.6f", fix.lat, fix.lon)
                            val shareText = "I need help here:\nhttps://maps.google.com/?q=$coords\n($coords)"
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            runCatching { context.startActivity(Intent.createChooser(send, "Share my location")) }
                                .onFailure { Toast.makeText(context, "Could not open share sheet.", Toast.LENGTH_SHORT).show() }
                        }
                    },
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = CircleShape,
                    color = colors.surface.copy(alpha = if (dark) 0.35f else 0.80f),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Iconsax.Outline.Share, null, Modifier.size(16.dp), tint = colors.onSurface)
                        Text(words("Share spot"), fontFamily = Manrope, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    }
                }
            }
        }
    }

    // Immediate quick-access tiles right under Circle SOS: Ride card + Fake call.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        QuickActionTile(
            icon = Iconsax.Outline.Car,
            tint = wfColors.selfAccent.let { if (dark) Color(0xFFF3CBE8) else it },
            title = "Ride card",
            subtitle = vehicleCard?.plate ?: "Save cab plate",
            modifier = Modifier.weight(1f),
            onClick = { showVehicleSheet = true },
        )
        QuickActionTile(
            icon = Iconsax.Outline.CallIncoming,
            tint = wfColors.statusLive,
            title = "Fake call",
            subtitle = "Step out safely",
            modifier = Modifier.weight(1f),
            onClick = { showFakeCallSheet = true },
        )
    }

    // Optional Daily Check-In — strictly hidden when turned OFF in Settings.
    if (dailyState.seniorMode) {
        val checkedToday = dailyState.isCheckedInToday(timerNowMs)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = if (checkedToday) wfColors.statusLive.copy(alpha = if (dark) 0.18f else 0.08f) else cardBg,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SafetyIconMedallion(
                        icon = if (checkedToday) Iconsax.Outline.TickCircle else Iconsax.Outline.Sun1,
                        tint = if (checkedToday) wfColors.statusLive else Color(0xFFD97706),
                        size = 44.dp,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (checkedToday) words("Checked in today") else words("Daily check-in"),
                            fontFamily = Manrope,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = colors.onSurface,
                        )
                        Text(
                            if (checkedToday) "You tapped I’m OK at ${dailyState.formattedTime() ?: "today"}."
                            else words("Let your circle know you’re doing well today."),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (!checkedToday) {
                    ClayButton(
                        label = words("I’m OK"),
                        modifier = Modifier.fillMaxWidth(),
                        height = 52.dp,
                        onClick = {
                            m.sendDailyOk {
                                dailyState = DailyCheckInStore.load(context)
                            }
                        },
                    )
                }
            }
        }
    }

    // =========================================================================
    // 3. WHO TO CALL — Emergency contacts + Highway 1033
    // =========================================================================
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SafetySectionHeading("Who to call")
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = cardBg,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClickLabel = "Manage emergency contacts", onClick = onContacts)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        ContactStack(circle, saved, onContacts)
                    }
                    Icon(
                        Iconsax.Outline.ArrowRight3,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = colors.onSurfaceVariant.copy(alpha = 0.6f),
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = dividerColor)
                SafetyActionRow(
                    icon = Iconsax.Outline.TruckFast,
                    tint = Color(0xFFD97706),
                    title = words("Highway 1033"),
                    subtitle = "24×7 tow & highway patrol",
                    trailing = {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFFD97706).copy(alpha = if (dark) 0.22f else 0.11f),
                        ) {
                            Text(
                                "Call",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFD97706),
                            )
                        }
                    },
                    onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:1033"))) }
                            .onFailure { Toast.makeText(context, "Couldn’t open the dialer. Call 1033 directly.", Toast.LENGTH_LONG).show() }
                    },
                )
            }
        }
    }

    // =========================================================================
    // 4. ON A TRIP OR WALK — Preventive safety tools used before trouble hits
    // =========================================================================
    val activeTimer = checkTimer
    val timerExpired = activeTimer?.isExpired(timerNowMs) == true
    val activeGuest = m.guestTripLink?.takeUnless { it.isExpired() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SafetySectionHeading("On a trip or walk")
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = cardBg,
        ) {
            Column(Modifier.fillMaxWidth()) {
                // Safety check-in timer
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (timerExpired) sosTint.copy(alpha = if (dark) 0.16f else 0.07f)
                            else Color.Transparent,
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SafetyIconMedallion(
                            icon = Iconsax.Outline.Timer1,
                            tint = if (timerExpired) sosTint else Coral,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                if (timerExpired) "Check-in timer ended" else "Safety check-in timer",
                                fontFamily = Manrope,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = if (timerExpired) sosTint else colors.onSurface,
                            )
                            Text(
                                when {
                                    timerExpired -> "Confirm you’re safe or alert your circle now."
                                    activeTimer != null -> "Check in before the countdown hits 00:00."
                                    else -> "For late walks or unfamiliar errands."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    if (activeTimer != null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                if (timerExpired) "00:00" else formatCountdownMmSs(activeTimer.remainingMillis(timerNowMs)),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (timerExpired) sosTint else Coral,
                                modifier = Modifier.weight(1f),
                            )
                            if (timerExpired) {
                                ClayButton(
                                    label = "Open SOS",
                                    fillWidth = false,
                                    height = 40.dp,
                                    containerColor = EmergencyRed,
                                    contentColor = Color.White,
                                    onClick = { onOpenSos(false) },
                                )
                            }
                            ClayOutlineButton(
                                label = "I’m safe",
                                fillWidth = false,
                                height = 40.dp,
                                onClick = {
                                    SafetyCheckTimerStore.clear(context)
                                    checkTimer = null
                                },
                            )
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15 to "15 min", 30 to "30 min", 60 to "60 min").forEach { (mins, label) ->
                                DurationPillChip(
                                    label = label,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        checkTimer = SafetyCheckTimerStore.start(context, mins)
                                        timerNowMs = System.currentTimeMillis()
                                    },
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = dividerColor)

                // Guest trip link
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SafetyIconMedallion(Iconsax.Outline.Link, Color(0xFF0284C7))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "Guest trip link",
                                fontFamily = Manrope,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = colors.onSurface,
                            )
                            Text(
                                if (activeGuest != null) "${activeGuest.label} · Active until revoked"
                                else "Temporary read-only link for non-WithFam contacts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    if (activeGuest != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ClayButton(
                                label = "Share link",
                                modifier = Modifier.weight(1f),
                                height = 42.dp,
                                onClick = {
                                    val who = m.name?.takeIf { it.isNotBlank() } ?: "Someone"
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, GuestTripLinkStore.buildShareMessage(who, activeGuest))
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(share, "Share guest trip link")) }
                                },
                            )
                            ClayOutlineButton(
                                label = "Revoke",
                                fillWidth = false,
                                height = 42.dp,
                                borderColor = sosTint.copy(alpha = 0.45f),
                                contentColor = sosTint,
                                onClick = { m.revokeGuestTripLink() },
                            )
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(60 to "1 hr", 180 to "3 hr", 360 to "6 hr").forEach { (mins, label) ->
                                DurationPillChip(
                                    label = label,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        pendingGuestMins = mins
                                        showGuestLabelSheet = true
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // 5. NEARBY HELP — Segmented Tow / Fuel / Medical / Police
    // =========================================================================
    var selectedCategory by rememberSaveable { mutableStateOf(0) }
    val activeCategory = HelpCategory.entries[selectedCategory]
    var servicePlaces by remember { mutableStateOf<List<MapplsNearbyItem>>(emptyList()) }
    var serviceEtas by remember { mutableStateOf<Map<String, MatrixEtaResult>>(emptyMap()) }
    var loadingServices by remember { mutableStateOf(false) }
    var quotaExceeded by remember { mutableStateOf(false) }

    val bucketLat = myFix?.lat?.let { (it * 200).toInt() }
    val bucketLon = myFix?.lon?.let { (it * 200).toInt() }

    LaunchedEffect(bucketLat, bucketLon, activeCategory) {
        val fix = myFix ?: return@LaunchedEffect
        loadingServices = true
        quotaExceeded = false
        servicePlaces = emptyList()
        serviceEtas = emptyMap()
        val (results, hitQuota) = withContext(Dispatchers.IO) {
            var limited = false
            val collected = when (activeCategory) {
                HelpCategory.TOW -> {
                    val towRes = mapplsNearbyWithStatus(fix.lat, fix.lon, "towing", "Towing", limit = 2)
                    limited = limited || towRes.quotaExceeded
                    val garageRes = if (!limited) {
                        mapplsNearbyWithStatus(fix.lat, fix.lon, "car service", "Repair", limit = 3)
                    } else NearbySearchResult(emptyList(), true)
                    limited = limited || garageRes.quotaExceeded
                    val mechanic = if (!limited && towRes.items.isEmpty() && garageRes.items.isEmpty()) {
                        mapplsNearbyWithStatus(fix.lat, fix.lon, "garage", "Mechanic", limit = 3).also {
                            limited = limited || it.quotaExceeded
                        }.items
                    } else emptyList()
                    (towRes.items + garageRes.items + mechanic)
                }
                HelpCategory.FUEL -> {
                    val fuelRes = mapplsNearbyWithStatus(fix.lat, fix.lon, "petrol pump", "Fuel", limit = 3)
                    limited = limited || fuelRes.quotaExceeded
                    val tyreRes = if (!limited) {
                        mapplsNearbyWithStatus(fix.lat, fix.lon, "tyre", "Tyre shop", limit = 2)
                    } else NearbySearchResult(emptyList(), true)
                    limited = limited || tyreRes.quotaExceeded
                    (fuelRes.items + tyreRes.items)
                }
                HelpCategory.MEDICAL -> {
                    val hospRes = mapplsNearbyWithStatus(fix.lat, fix.lon, "hospital", "Hospital", limit = 3)
                    limited = limited || hospRes.quotaExceeded
                    val pharmRes = if (!limited) {
                        mapplsNearbyWithStatus(fix.lat, fix.lon, "pharmacy", "Pharmacy", limit = 2)
                    } else NearbySearchResult(emptyList(), true)
                    limited = limited || pharmRes.quotaExceeded
                    (hospRes.items + pharmRes.items)
                }
                HelpCategory.POLICE -> {
                    val polRes = mapplsNearbyWithStatus(fix.lat, fix.lon, "police station", "Police", limit = 4)
                    limited = polRes.quotaExceeded
                    polRes.items
                }
            }.distinctBy { it.name.lowercase(Locale.ROOT) }
                .sortedBy { it.distanceMeters ?: Long.MAX_VALUE }
                .take(5)
            collected to limited
        }
        servicePlaces = results
        quotaExceeded = hitQuota
        loadingServices = false
        if (results.isNotEmpty()) {
            val origins = results.mapIndexed { idx, item -> idx.toString() to (item.lat to item.lon) }
            val etas = withContext(Dispatchers.IO) { mapplsDistanceMatrixEta(origins, fix.lat, fix.lon) }
            serviceEtas = etas
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SafetySectionHeading("Nearby help")
        CircleTabs(
            labels = HelpCategory.entries.map { it.label },
            selected = selectedCategory,
            select = { selectedCategory = it },
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = cardBg,
        ) {
            when {
                myFix == null -> {
                    Box(Modifier.fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "Turn on location to find nearby breakdown, fuel, and medical services.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                loadingServices -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Coral, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Finding nearby ${activeCategory.label.lowercase()}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                servicePlaces.isEmpty() -> {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            if (quotaExceeded) "In-app nearby search limit reached for today."
                            else "No nearby ${activeCategory.label.lowercase()} services found right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        val mapsQuery = when (activeCategory) {
                            HelpCategory.TOW -> "towing car repair near me"
                            HelpCategory.FUEL -> "petrol pump tyre shop near me"
                            HelpCategory.MEDICAL -> "hospital pharmacy near me"
                            HelpCategory.POLICE -> "police station near me"
                        }
                        ClayOutlineButton(
                            label = "Search in Google Maps",
                            fillWidth = false,
                            height = 42.dp,
                            horizontalPadding = 16.dp,
                            leadingIcon = { Icon(Iconsax.Outline.SearchNormal1, null, Modifier.size(16.dp), tint = colors.onSurface) },
                            onClick = { openNearbyInGoogleMaps(context, myFix?.lat, myFix?.lon, mapsQuery) },
                        )
                    }
                }
                else -> {
                    Column(Modifier.fillMaxWidth()) {
                        servicePlaces.forEachIndexed { idx, item ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                                    thickness = 0.5.dp,
                                    color = dividerColor,
                                )
                            }
                            ServicePlaceRow(
                                item = item,
                                accent = activeCategory.accent,
                                eta = serviceEtas[idx.toString()],
                                onCall = {
                                    val phone = item.phone
                                    if (phone != null) {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) }
                                            .onFailure { Toast.makeText(context, "Couldn’t open the dialer.", Toast.LENGTH_SHORT).show() }
                                    } else {
                                        val query = Uri.encode("${item.name} ${item.address} phone number".trim())
                                        Toast.makeText(context, "No direct number listed — searching online.", Toast.LENGTH_SHORT).show()
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$query")))
                                        }
                                    }
                                },
                                onNavigate = {
                                    val coords = String.format(Locale.US, "%.6f,%.6f", item.lat, item.lon)
                                    val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$coords")
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // 6. SETUP & PROTECTION — Configure once ahead of time
    // =========================================================================
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SafetySectionHeading("Setup & protection")
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = cardBg,
        ) {
            Column(Modifier.fillMaxWidth()) {
                SafetyActionRow(
                    icon = Iconsax.Outline.Health,
                    tint = sosTint,
                    title = "Medical ID",
                    subtitle = medicalCard.summary,
                    onClick = { showMedicalSheet = true },
                )
                HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = dividerColor)
                SafetyActionRow(
                    icon = Iconsax.Outline.Key,
                    tint = Coral,
                    title = "SOS cancel & duress PIN",
                    subtitle = when {
                        pinConfigured && duressConfigured -> "Cancel PIN & silent duress PIN set"
                        pinConfigured -> "4-digit cancel PIN set"
                        else -> "Optional PIN protection when cancelling SOS"
                    },
                    onClick = { showPinSheet = true },
                )
            }
        }
    }

    // Bottom sheets for all Safety pickers & forms (Apple HIG UX).
    if (showFakeCallSheet) {
        var callerDraft by remember { mutableStateOf("Amma") }
        FamModalSheet(
            title = "Fake incoming call",
            subtitle = "Triggers a realistic local-only call screen so you can calmly step away. Nothing is recorded or sent.",
            onDismissRequest = { showFakeCallSheet = false },
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Amma", "Dad", "Home").forEach { preset ->
                    val selected = callerDraft == preset
                    Surface(
                        onClick = { callerDraft = preset },
                        shape = CircleShape,
                        color = if (selected) Coral.copy(alpha = if (dark) 0.25f else 0.14f) else colors.surfaceContainer,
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
                value = callerDraft,
                onValueChange = { callerDraft = it.take(24) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Caller name") },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ClayOutlineButton(
                    label = "In 10 s",
                    height = 48.dp,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val name = callerDraft.trim().ifBlank { "Home" }
                        showFakeCallSheet = false
                        onStartFakeCall(name, 10)
                    },
                )
                ClayButton(
                    label = "Ring now",
                    height = 48.dp,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val name = callerDraft.trim().ifBlank { "Home" }
                        showFakeCallSheet = false
                        onStartFakeCall(name, 0)
                    },
                )
            }
        }
    }

    if (showMedicalSheet) {
        var bloodDraft by remember { mutableStateOf(medicalCard.bloodGroup) }
        var allergiesDraft by remember { mutableStateOf(medicalCard.allergies) }
        var medsDraft by remember { mutableStateOf(medicalCard.medications) }
        var hospDraft by remember { mutableStateOf(medicalCard.hospital) }
        var noteDraft by remember { mutableStateOf(medicalCard.note) }
        FamModalSheet(
            title = "Medical ID",
            subtitle = "Encrypted locally on this phone — never uploaded. Mirror it on your lock screen for first responders.",
            onDismissRequest = { showMedicalSheet = false },
        ) {
            FamField(bloodDraft, { bloodDraft = it.take(12) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Blood group (e.g. O+)") })
            FamField(allergiesDraft, { allergiesDraft = it.take(120) }, Modifier.fillMaxWidth(), label = { Text("Allergies") })
            FamField(medsDraft, { medsDraft = it.take(120) }, Modifier.fillMaxWidth(), label = { Text("Key medications") })
            FamField(hospDraft, { hospDraft = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Preferred hospital") })
            FamField(noteDraft, { noteDraft = it.take(160) }, Modifier.fillMaxWidth(), label = { Text("Emergency note") })
            ClayOutlineButton(
                label = "Phone lock-screen Medical Info",
                height = 46.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = { openPhoneMedicalInfoSettings(context) },
            )
            ClayButton(
                label = "Save Medical ID",
                height = 50.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val updated = MedicalIdCard(bloodDraft, allergiesDraft, medsDraft, hospDraft, noteDraft)
                    MedicalIdStore.save(context, updated)
                    medicalCard = updated
                    showMedicalSheet = false
                },
            )
        }
    }

    if (showGuestLabelSheet) {
        var labelDraft by remember { mutableStateOf("Cab ride") }
        FamModalSheet(
            title = "Create guest trip link",
            subtitle = "Read-only link expiring in ${pendingGuestMins / 60} h. Zero search indexing. Revoke anytime.",
            onDismissRequest = { showGuestLabelSheet = false },
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Cab ride", "Auto ride", "Night commute").forEach { preset ->
                    val selected = labelDraft == preset
                    Surface(
                        onClick = { labelDraft = preset },
                        shape = CircleShape,
                        color = if (selected) Coral.copy(alpha = if (dark) 0.25f else 0.14f) else colors.surfaceContainer,
                    ) {
                        Text(
                            preset,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) Coral else colors.onSurface,
                        )
                    }
                }
            }
            FamField(
                labelDraft,
                { labelDraft = it.take(64) },
                Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Trip label (e.g. Cab to airport)") },
            )
            ClayButton(
                label = "Create link",
                height = 50.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val label = labelDraft.trim().ifBlank { "Live trip" }
                    showGuestLabelSheet = false
                    m.createGuestTripLink(label, pendingGuestMins)
                },
            )
        }
    }

    if (showPinSheet) {
        var cancelPin by remember { mutableStateOf("") }
        var duressPin by remember { mutableStateOf("") }
        var pinErr by remember { mutableStateOf<String?>(null) }
        FamModalSheet(
            title = "SOS cancel & duress PIN",
            subtitle = "Require a 4-digit PIN to cancel an SOS countdown. The optional duress PIN closes SOS visually while quietly alerting your circle.",
            onDismissRequest = { showPinSheet = false },
        ) {
            FamField(
                cancelPin,
                { cancelPin = it.filter(Char::isDigit).take(4); pinErr = null },
                Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("4-digit Cancel PIN") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                ),
            )
            FamField(
                duressPin,
                { duressPin = it.filter(Char::isDigit).take(4); pinErr = null },
                Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Optional 4-digit Duress PIN") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                ),
            )
            Text(
                "Limit: cannot guarantee safety if someone watches closely or controls your phone.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            pinErr?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
            ClayButton(
                label = "Save PINs",
                height = 50.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (DuressPinStore.savePins(context, cancelPin, duressPin.ifBlank { null })) {
                        pinConfigured = true
                        duressConfigured = duressPin.length == 4
                        showPinSheet = false
                    } else {
                        pinErr = "Use 4 digits. Duress PIN must differ from Cancel PIN."
                    }
                },
            )
            if (pinConfigured) {
                TextButton(
                    onClick = {
                        DuressPinStore.clear(context)
                        pinConfigured = false
                        duressConfigured = false
                        showPinSheet = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Clear PINs", color = colors.error) }
            }
        }
    }

    if (showVehicleSheet) {
        var plateDraft by remember { mutableStateOf(vehicleCard?.plate.orEmpty()) }
        var noteDraft by remember { mutableStateOf(vehicleCard?.note.orEmpty()) }
        FamModalSheet(
            title = "Cab / Auto safety card",
            subtitle = "Saved privately on this phone and attached automatically when you send an offline SMS SOS.",
            onDismissRequest = { showVehicleSheet = false },
        ) {
            FamField(
                value = plateDraft,
                onValueChange = { plateDraft = it.take(20) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Plate number (e.g. KA 01 AB 1234)") },
            )
            FamField(
                value = noteDraft,
                onValueChange = { noteDraft = it.take(80) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Driver or ride note (optional)") },
            )
            ClayButton(
                label = "Save ride card",
                height = 50.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    VehicleSafetyStore.save(context, plateDraft, noteDraft)
                    vehicleCard = VehicleSafetyStore.load(context)
                    showVehicleSheet = false
                },
            )
            if (vehicleCard != null) {
                TextButton(
                    onClick = {
                        VehicleSafetyStore.clear(context)
                        vehicleCard = null
                        showVehicleSheet = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Clear ride card", color = colors.error) }
            }
        }
    }
}

@Composable
private fun SafetySectionHeading(text: String) {
    Text(
        text = text.uppercase(Locale.getDefault()),
        modifier = Modifier.padding(start = 6.dp, top = 4.dp),
        fontFamily = Manrope,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SafetyIconMedallion(
    icon: ImageVector,
    tint: Color,
    size: androidx.compose.ui.unit.Dp = 38.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = if (WithFamTheme.isDark) 0.22f else 0.11f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(size * 0.52f), tint = tint)
    }
}

@Composable
private fun SafetyActionRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SafetyIconMedallion(icon, tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                Iconsax.Outline.ArrowRight3,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = colors.onSurfaceVariant.copy(alpha = 0.6f),
            )
        }
    }
}

@Composable
private fun DurationPillChip(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                fontFamily = Manrope,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = WithFamTheme.colors.cardSurface,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SafetyIconMedallion(icon, tint, size = 36.dp)
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    fontFamily = Manrope,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ServicePlaceRow(
    item: MapplsNearbyItem,
    accent: Color,
    eta: MatrixEtaResult? = null,
    onCall: () -> Unit,
    onNavigate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val icon = when (item.categoryLabel) {
        "Towing" -> Iconsax.Outline.TruckFast
        "Mechanic", "Repair" -> Iconsax.Outline.Setting2
        "Fuel" -> Iconsax.Outline.GasStation
        "Tyre shop", "Tyre & puncture" -> Iconsax.Outline.Car
        "Hospital" -> Iconsax.Outline.Hospital
        "Pharmacy" -> Iconsax.Outline.Health
        "Police" -> Iconsax.Outline.ShieldTick
        else -> Iconsax.Outline.Location
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onNavigate)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SafetyIconMedallion(icon, accent, size = 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item.name,
                fontFamily = Manrope,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val distText = (eta?.distanceMeters ?: item.distanceMeters?.toDouble())?.let { formatRouteDistance(it) }
            val etaMin = eta?.let { (it.durationSec / 60.0).toInt().coerceAtLeast(1) }
            val meta = listOfNotNull(
                item.categoryLabel,
                distText,
                etaMin?.let { "$it min away" },
            ).joinToString(" · ")
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val hasPhone = item.phone != null
        Surface(
            onClick = onCall,
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = if (hasPhone) wfColors.statusLive.copy(alpha = 0.14f) else colors.surfaceContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Iconsax.Outline.Call,
                    if (hasPhone) "Call ${item.name}" else "Find phone for ${item.name}",
                    Modifier.size(17.dp),
                    tint = if (hasPhone) wfColors.statusLive else colors.onSurfaceVariant,
                )
            }
        }
        Surface(
            onClick = onNavigate,
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = colors.surfaceContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(R.drawable.ic_solar_directions),
                    "Navigate to ${item.name}",
                    Modifier.size(18.dp),
                    tint = colors.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun ContactStack(circle: List<Person>, saved: List<TrustedContact>, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val people = circle + saved.filter { contact ->
        circle.none { it.phone?.let(::internationalNumber) == contact.phone }
    }.map { Person(it.phone, it.name) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            words("Emergency contacts"),
            fontFamily = Manrope,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            color = colors.onSurface,
        )
        Row(horizontalArrangement = Arrangement.spacedBy((-10).dp), verticalAlignment = Alignment.CenterVertically) {
            people.take(4).forEachIndexed { i, person ->
                Avatar(person, listOf(Ink, Color(0xFF24675F), Color(0xFF91465C), Color(0xFF545380))[i], 42.dp)
            }
            if (people.size > 4) {
                Surface(shape = CircleShape, color = colors.surfaceContainer, border = BorderStroke(2.dp, colors.surface)) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        Text("+${people.size - 4}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Box(
                Modifier.size(42.dp).background(colors.surface, CircleShape).padding(2.dp).background(Coral, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Iconsax.Outline.Add, "Add or manage contacts", Modifier.size(20.dp), tint = Ink)
            }
        }
        Text(
            if (people.isEmpty()) "Add a trusted contact" else "${circle.size} in your circle · ${saved.size} saved on this phone",
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
