package app.withfam.mobile

import android.content.Intent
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

@Composable
fun SafetyScreen(
    m: FamilyModel,
    onOpenSos: (Boolean) -> Unit,
    onContacts: () -> Unit,
    onStartFakeCall: (caller: String, delaySeconds: Int) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val circle = m.family?.people.orEmpty()
    val saved = remember(m.currentUid) { loadTrustedContacts(context) }
    if (RideGuard.ui.deadline > 0L) RideCard(m)

    val myFix = LiveLocationService.lastFix ?: bestUserCoords(context)?.let { (lat, lon) ->
        Pin("self", lat, lon, 50.0, java.time.Instant.now())
    }
    var vehicleCard by remember { mutableStateOf(VehicleSafetyStore.load(context)) }
    var showVehicleDialog by remember { mutableStateOf(false) }
    var medicalCard by remember { mutableStateOf(MedicalIdStore.load(context)) }
    var showMedicalDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var pinConfigured by remember { mutableStateOf(DuressPinStore.isConfigured(context)) }
    var duressConfigured by remember { mutableStateOf(DuressPinStore.hasDuressPin(context)) }
    var showGuestLabelDialog by remember { mutableStateOf(false) }
    var pendingGuestMins by remember { mutableIntStateOf(60) }
    var showFakeCallDialog by remember { mutableStateOf(false) }
    var checkTimer by remember { mutableStateOf(SafetyCheckTimerStore.load(context)) }
    var dailyState by remember { mutableStateOf(DailyCheckInStore.load(context)) }
    var timerNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(checkTimer?.endAtMs) {
        if (checkTimer != null) {
            while (checkTimer != null) {
                timerNowMs = System.currentTimeMillis()
                kotlinx.coroutines.delay(1000L)
            }
        }
    }

    // 0a. Status-only privacy pill (FR-07) when live pin uploads are paused.
    if (m.statusOnlyMode) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = Coral.copy(alpha = if (WithFamTheme.isDark) 0.18f else 0.08f),
            border = BorderStroke(1.dp, Coral.copy(alpha = 0.28f)),
        ) {
            Text(
                words("Places only mode active — live pin uploads are paused."),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
            )
        }
    }

    // 0b. Daily Parent Check-In ("Good morning · I'm OK", FR-51).
    val checkedToday = dailyState.isCheckedInToday(timerNowMs)
    val seniorLarge = dailyState.seniorMode
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = if (checkedToday) Color(0xFF16A34A).copy(alpha = if (WithFamTheme.isDark) 0.18f else 0.08f) else wfColors.cardSurface,
        shadowElevation = if (checkedToday) 0.dp else 1.dp,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(if (seniorLarge) 22.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(if (seniorLarge) 48.dp else 38.dp)
                        .background(
                            (if (checkedToday) Color(0xFF16A34A) else Color(0xFFD97706)).copy(alpha = 0.14f),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Iconsax.Outline.Sun1,
                        null,
                        Modifier.size(if (seniorLarge) 26.dp else 20.dp),
                        tint = if (checkedToday) Color(0xFF16A34A) else Color(0xFFD97706),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (checkedToday) words("Checked in today") else words("Daily check-in"),
                        style = if (seniorLarge) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (checkedToday) "You tapped I’m OK at ${dailyState.formattedTime() ?: "today"}."
                        else words("Let your circle know you’re doing well today."),
                        style = if (seniorLarge) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (!checkedToday) {
                ClayButton(
                    label = words("Good morning · I’m OK"),
                    modifier = Modifier.fillMaxWidth(),
                    height = if (seniorLarge) 58.dp else 46.dp,
                    onClick = {
                        m.sendDailyOk {
                            dailyState = DailyCheckInStore.load(context)
                        }
                    },
                )
            }
            ClayOutlineButton(
                label = "On my way home",
                modifier = Modifier.fillMaxWidth(),
                height = 42.dp,
                onClick = { m.sendOnMyWayHome("Home") },
            )
        }
    }

    // 0. Active circle SOS / Ride Check alerts with Human Acknowledgement ("I'm checking on them", FR-41).
    val nowMsAlert = System.currentTimeMillis()
    val activeCircleAlerts = m.events.filter { ev ->
        ev.type in setOf("SOS", "RIDE_CHECK") &&
            ev.subject != m.currentUid &&
            (nowMsAlert - ev.observedAt.toEpochMilli()) <= 6 * 3_600_000L
    }.take(2)
    activeCircleAlerts.forEach { ev ->
        val acks = m.alertAcks[ev.eventId].orEmpty()
        val ackSummary = formatAlertAckSummary(acks)
        val iAcked = acks.any { it.uid == m.currentUid }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFFDC2626).copy(alpha = if (WithFamTheme.isDark) 0.24f else 0.10f),
            border = BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.35f)),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (ev.type == "SOS") "${ev.subjectName} triggered SOS" else "${ev.subjectName} · Unconfirmed ride check",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFB91C1C),
                )
                if (ackSummary != null) {
                    Text(ackSummary, style = MaterialTheme.typography.bodySmall, color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!iAcked) {
                        ClayButton(
                            label = "I’m checking on them",
                            fillWidth = false,
                            height = 40.dp,
                            horizontalPadding = 14.dp,
                            containerColor = Color(0xFFB91F37),
                            contentColor = Color.White,
                            onClick = { m.ackAlert(ev.eventId, "CHECKING") },
                        )
                    }
                    circle.find { it.id == ev.subject }?.phone?.let(::profilePhone)?.let { phone ->
                        ClayOutlineButton(
                            label = "Call",
                            fillWidth = false,
                            height = 40.dp,
                            horizontalPadding = 14.dp,
                            onClick = {
                                runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) }
                            },
                        )
                    }
                }
            }
        }
    }

    // 1. Apple-style Circle SOS hero surface (no heavy borders, clean focus).
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = if (WithFamTheme.isDark) Color(0xFF391C27) else Color(0xFFFFE9E5),
        contentColor = colors.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .background(Color(0xFFB91F37).copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic3d_mega),
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        words("Circle SOS"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Text(
                        if (circle.isEmpty()) "Add family to receive live alerts."
                        else "Send an instant alert with your live spot.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { onOpenSos(true) },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Text(words("Practice"), color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                }
            }
            ClayButton(
                label = words("Open SOS"),
                modifier = Modifier.fillMaxWidth(),
                height = 52.dp,
                containerColor = Color(0xFFB91F37),
                containerTopColor = Color(0xFFD22843),
                lipColorOverride = Color(0xFF831325),
                contentColor = Color.White,
                leadingIcon = { Icon(Iconsax.Outline.Danger, null, Modifier.size(20.dp), tint = Color.White) },
                onClick = { onOpenSos(false) },
            )
        }
    }

    // 2. Actionable roadside connect tools (Share exact location + NHAI 1033 tow/patrol dispatch).
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            words("Roadside actions"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickActionTile(
                icon = Iconsax.Outline.Share,
                tint = Coral,
                title = words("Share spot"),
                subtitle = "Send live pin",
                modifier = Modifier.weight(1f),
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
            )
            QuickActionTile(
                icon = Iconsax.Outline.TruckFast,
                tint = Color(0xFFD97706),
                title = words("Highway tow"),
                subtitle = "NHAI 1033 crane",
                modifier = Modifier.weight(1f),
                onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:1033"))) }
                        .onFailure { Toast.makeText(context, "Couldn’t open the dialer. Call 1033 directly.", Toast.LENGTH_LONG).show() }
                },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickActionTile(
                icon = Iconsax.Outline.Car,
                tint = Color(0xFF4F46E5),
                title = "Ride card",
                subtitle = vehicleCard?.plate ?: "Save cab plate",
                modifier = Modifier.weight(1f),
                onClick = { showVehicleDialog = true },
            )
            QuickActionTile(
                icon = Iconsax.Outline.Sms,
                tint = Color(0xFF0284C7),
                title = "Offline SMS",
                subtitle = "No-data SOS",
                modifier = Modifier.weight(1f),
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
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickActionTile(
                icon = Iconsax.Outline.CallIncoming,
                tint = Color(0xFF16A34A),
                title = "Fake call",
                subtitle = "Step out safely",
                modifier = Modifier.weight(1f),
                onClick = { showFakeCallDialog = true },
            )
            QuickActionTile(
                icon = Iconsax.Outline.Health,
                tint = Color(0xFFE11D48),
                title = "Medical ID",
                subtitle = medicalCard.summary,
                modifier = Modifier.weight(1f),
                onClick = { showMedicalDialog = true },
            )
        }
    }

    // 2b. Safety Check-In Timer ("Walk With Me", FR-47).
    val activeTimer = checkTimer
    val timerExpired = activeTimer?.isExpired(timerNowMs) == true
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = if (timerExpired) Color(0xFFDC2626).copy(alpha = if (WithFamTheme.isDark) 0.25f else 0.10f) else wfColors.cardSurface,
        border = if (timerExpired) BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.4f)) else null,
        shadowElevation = if (timerExpired) 0.dp else 1.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(38.dp)
                        .background(
                            (if (timerExpired) Color(0xFFDC2626) else Coral).copy(alpha = 0.13f),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Iconsax.Outline.Timer1, null, Modifier.size(20.dp), tint = if (timerExpired) Color(0xFFDC2626) else Coral)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (timerExpired) "Check-in timer ended" else "Safety check-in timer",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (timerExpired) Color(0xFFB91C1C) else colors.onSurface,
                    )
                    Text(
                        when {
                            timerExpired -> "Confirm you’re safe or alert your circle right now."
                            activeTimer != null -> "Check in before the timer hits 00:00."
                            else -> "Set a timer for late walks or unfamiliar errands."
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        if (timerExpired) "00:00" else formatCountdownMmSs(activeTimer.remainingMillis(timerNowMs)),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (timerExpired) Color(0xFFB91C1C) else Coral,
                        modifier = Modifier.weight(1f),
                    )
                    if (timerExpired) {
                        ClayButton(
                            label = "Open SOS",
                            fillWidth = false,
                            height = 40.dp,
                            containerColor = Color(0xFFB91F37),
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
                        ClayOutlineButton(
                            label = label,
                            height = 42.dp,
                            modifier = Modifier.weight(1f),
                            borderColor = Coral.copy(alpha = 0.45f),
                            onClick = {
                                checkTimer = SafetyCheckTimerStore.start(context, mins)
                                timerNowMs = System.currentTimeMillis()
                            },
                        )
                    }
                }
            }
        }
    }

    if (showFakeCallDialog) {
        var callerDraft by remember { mutableStateOf("Amma") }
        AlertDialog(
            onDismissRequest = { showFakeCallDialog = false },
            title = { Text("Fake incoming call") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Triggers a realistic local-only call screen so you can calmly step away. Nothing is recorded or sent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Amma", "Dad", "Home").forEach { preset ->
                            FilterChip(
                                selected = callerDraft == preset,
                                onClick = { callerDraft = preset },
                                label = { Text(preset) },
                            )
                        }
                    }
                    FamField(
                        value = callerDraft,
                        onValueChange = { callerDraft = it.take(24) },
                        label = { Text("Caller name") },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = callerDraft.trim().ifBlank { "Home" }
                    showFakeCallDialog = false
                    onStartFakeCall(name, 0)
                }) { Text("Ring now", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    val name = callerDraft.trim().ifBlank { "Home" }
                    showFakeCallDialog = false
                    onStartFakeCall(name, 10)
                }) { Text("In 10 s") }
            },
        )
    }

    if (showMedicalDialog) {
        var bloodDraft by remember { mutableStateOf(medicalCard.bloodGroup) }
        var allergiesDraft by remember { mutableStateOf(medicalCard.allergies) }
        var medsDraft by remember { mutableStateOf(medicalCard.medications) }
        var hospDraft by remember { mutableStateOf(medicalCard.hospital) }
        var noteDraft by remember { mutableStateOf(medicalCard.note) }
        AlertDialog(
            onDismissRequest = { showMedicalDialog = false },
            title = { Text("Medical ID (on this phone)") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Encrypted locally on this phone — never uploaded. Mirror it on your phone’s lock screen so first responders can see it while locked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    FamField(bloodDraft, { bloodDraft = it.take(12) }, label = { Text("Blood group (e.g. O+)") })
                    FamField(allergiesDraft, { allergiesDraft = it.take(120) }, label = { Text("Allergies") })
                    FamField(medsDraft, { medsDraft = it.take(120) }, label = { Text("Key medications") })
                    FamField(hospDraft, { hospDraft = it.take(100) }, label = { Text("Preferred hospital") })
                    FamField(noteDraft, { noteDraft = it.take(160) }, label = { Text("Emergency note") })
                    ClayOutlineButton(
                        label = "Phone lock-screen Medical Info",
                        height = 42.dp,
                        onClick = { openPhoneMedicalInfoSettings(context) },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val updated = MedicalIdCard(bloodDraft, allergiesDraft, medsDraft, hospDraft, noteDraft)
                    MedicalIdStore.save(context, updated)
                    medicalCard = updated
                    showMedicalDialog = false
                }) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showMedicalDialog = false }) { Text("Cancel") }
            },
        )
    }

    // 2c. Guest trip link (FR-34) + Optional SOS Cancel/Duress PIN (FR-56).
    val activeGuest = m.guestTripLink?.takeUnless { it.isExpired() }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = wfColors.cardSurface,
        shadowElevation = 1.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(38.dp).background(Color(0xFF0284C7).copy(alpha = 0.13f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Iconsax.Outline.Link, null, Modifier.size(20.dp), tint = Color(0xFF0284C7))
                }
                Column(Modifier.weight(1f)) {
                    Text("Guest trip link", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        if (activeGuest != null) "${activeGuest.label} · Active until revoked or expired"
                        else "Share a temporary link with non-WithFam contacts.",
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
                        borderColor = colors.error.copy(alpha = 0.45f),
                        contentColor = colors.error,
                        onClick = { m.revokeGuestTripLink() },
                    )
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(60 to "1 h", 180 to "3 h", 360 to "6 h").forEach { (mins, label) ->
                        ClayOutlineButton(
                            label = label,
                            height = 42.dp,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                pendingGuestMins = mins
                                showGuestLabelDialog = true
                            },
                        )
                    }
                }
            }
            HorizontalDivider(color = wfColors.glassBorder)
            Row(
                Modifier.fillMaxWidth().clickable { showPinDialog = true }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(36.dp).background(Coral.copy(alpha = 0.13f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Iconsax.Outline.Key, null, Modifier.size(18.dp), tint = Coral)
                }
                Column(Modifier.weight(1f)) {
                    Text("SOS cancel & duress PIN", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            pinConfigured && duressConfigured -> "Cancel PIN & silent duress PIN set"
                            pinConfigured -> "4-digit cancel PIN set"
                            else -> "Optional PIN protection when cancelling SOS"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showGuestLabelDialog) {
        var labelDraft by remember { mutableStateOf("Cab ride") }
        AlertDialog(
            onDismissRequest = { showGuestLabelDialog = false },
            title = { Text("Create guest trip link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "High-entropy read-only link expiring in ${pendingGuestMins / 60} h. Zero search indexing. Revoke anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    FamField(labelDraft, { labelDraft = it.take(64) }, label = { Text("Trip label (e.g. Cab to airport)") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val label = labelDraft.trim().ifBlank { "Live trip" }
                    showGuestLabelDialog = false
                    m.createGuestTripLink(label, pendingGuestMins)
                }) { Text("Create link", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showGuestLabelDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showPinDialog) {
        var cancelPin by remember { mutableStateOf("") }
        var duressPin by remember { mutableStateOf("") }
        var pinErr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("SOS cancel & duress PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Require a 4-digit PIN to cancel an SOS countdown. Entering the optional duress PIN closes SOS visually while quietly alerting your circle.\n\nLimit: cannot guarantee safety if someone watches closely or controls your phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    FamField(
                        cancelPin,
                        { cancelPin = it.filter(Char::isDigit).take(4); pinErr = null },
                        label = { Text("4-digit Cancel PIN") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                        ),
                    )
                    FamField(
                        duressPin,
                        { duressPin = it.filter(Char::isDigit).take(4); pinErr = null },
                        label = { Text("Optional 4-digit Duress PIN") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                        ),
                    )
                    pinErr?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (DuressPinStore.savePins(context, cancelPin, duressPin.ifBlank { null })) {
                        pinConfigured = true
                        duressConfigured = duressPin.length == 4
                        showPinDialog = false
                    } else {
                        pinErr = "Use 4 digits. Duress PIN must differ from Cancel PIN."
                    }
                }) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (pinConfigured) {
                        DuressPinStore.clear(context)
                        pinConfigured = false
                        duressConfigured = false
                    }
                    showPinDialog = false
                }) { Text(if (pinConfigured) "Clear PINs" else "Cancel") }
            },
        )
    }
    if (showVehicleDialog) {
        var plateDraft by remember { mutableStateOf(vehicleCard?.plate.orEmpty()) }
        var noteDraft by remember { mutableStateOf(vehicleCard?.note.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showVehicleDialog = false },
            title = { Text("Cab / Auto safety card") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Saved privately on this phone and attached automatically when you send an offline SMS SOS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    FamField(
                        value = plateDraft,
                        onValueChange = { plateDraft = it.take(20) },
                        label = { Text("Plate number (e.g. KA 01 AB 1234)") },
                    )
                    FamField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it.take(80) },
                        label = { Text("Driver or ride note (optional)") },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    VehicleSafetyStore.save(context, plateDraft, noteDraft)
                    vehicleCard = VehicleSafetyStore.load(context)
                    showVehicleDialog = false
                }) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                Row {
                    if (vehicleCard != null) {
                        TextButton(onClick = {
                            VehicleSafetyStore.clear(context)
                            vehicleCard = null
                            showVehicleDialog = false
                        }) { Text("Clear", color = colors.error) }
                    }
                    TextButton(onClick = { showVehicleDialog = false }) { Text("Cancel") }
                }
            },
        )
    }

    // 3. Live nearby rescue & breakdown services via Mappls Nearby API (iOS inset-grouped list).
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
        // Fetch live traffic driving ETAs from each nearby place -> user so they know how far help is.
        if (results.isNotEmpty()) {
            val origins = results.mapIndexed { idx, item -> idx.toString() to (item.lat to item.lon) }
            val etas = withContext(Dispatchers.IO) { mapplsDistanceMatrixEta(origins, fix.lat, fix.lon) }
            serviceEtas = etas
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            words("Nearby services"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        CircleTabs(
            labels = HelpCategory.entries.map { it.label },
            selected = selectedCategory,
            select = { selectedCategory = it },
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = wfColors.cardSurface,
            shadowElevation = 1.dp,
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
                loadingServices && servicePlaces.isEmpty() -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Coral, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Finding nearby ${activeCategory.label.lowercase()}…", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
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
                            height = 40.dp,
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
                                    modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                                    thickness = 0.6.dp,
                                    color = wfColors.glassBorder,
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

    // 4. Apple-clean Emergency contacts card (overlapping avatars + '+' button).
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            words("Emergency contacts"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = wfColors.cardSurface,
            shadowElevation = 1.dp,
        ) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                ContactStack(circle, saved, onContacts)
            }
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
    val wfColors = WithFamTheme.colors
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = wfColors.cardSurface,
        shadowElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(38.dp).background(tint.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(19.dp), tint = tint)
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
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
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(40.dp).background(accent.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(20.dp), tint = accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item.name,
                style = MaterialTheme.typography.titleSmall,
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
        // Real 1-tap Call button (green when Mappls provides a direct phone number).
        val hasPhone = item.phone != null
        Surface(
            onClick = onCall,
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = if (hasPhone) wfColors.statusLive.copy(alpha = 0.15f) else colors.surfaceContainerLow,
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
            color = colors.surfaceContainerLow,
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
        Modifier.fillMaxWidth().clickable(onClickLabel = "Manage emergency contacts", onClick = open)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy((-11).dp), verticalAlignment = Alignment.CenterVertically) {
            people.take(4).forEachIndexed { i, person ->
                Avatar(person, listOf(Ink, Color(0xFF24675F), Color(0xFF91465C), Color(0xFF545380))[i], 50.dp)
            }
            if (people.size > 4) {
                Surface(shape = CircleShape, color = colors.surfaceVariant, border = BorderStroke(2.dp, colors.surface)) {
                    Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) { Text("+${people.size - 4}") }
                }
            }
            Box(
                Modifier.size(50.dp).background(colors.surface, CircleShape).padding(2.dp).background(Coral, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Iconsax.Outline.Add, "Add or manage contacts", Modifier.size(24.dp), tint = Ink)
            }
        }
        Text(
            if (people.isEmpty()) "Add a trusted contact" else "${circle.size} in your circle · ${saved.size} saved on this phone",
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
