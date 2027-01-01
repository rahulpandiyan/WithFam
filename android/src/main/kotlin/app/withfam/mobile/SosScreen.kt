package app.withfam.mobile

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowInsetsControllerCompat
import io.github.rabehx.iconsax.outline.Sms
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.WithFamMotion
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.Add
import io.github.rabehx.iconsax.outline.ArrowLeft2
import io.github.rabehx.iconsax.outline.ArrowRight2
import io.github.rabehx.iconsax.outline.Call
import io.github.rabehx.iconsax.outline.Message
import io.github.rabehx.iconsax.outline.ShieldTick
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private enum class SosStage { READY, HOLDING, COUNTDOWN, SENT }

private const val SOS_ARM_MS = 500L
private const val SOS_COUNTDOWN_SECONDS = 7

/**
 * Calm, completely silent hold-until-safe SOS screen.
 *
 * Flow:
 * 1. READY — Overlapping avatar stack (circle members + trusted contacts + "+" circle)
 *    with when {
                            practiceMode -> "Practice only · No alerts"
                            circlePeople.isEmpty() -> "No circle members to alert"
                            circlePeople.size == 1 -> "SOS alerts ${circlePeople.first().name}"
                            else -> "SOS alerts ${circlePeople.size} circle members"
                        }, concise 1-line instructions, and centered HOLD circle.
 * 2. HOLDING — Silent arming (~0.5 s progress arc + haptic tick). Zero sound plays on this
 *    phone. Accidental quick taps or cancelled gestures safely return to READY.
 * 3. COUNTDOWN — Completely silent 7 → 1 ring with subtle haptic ticks and full-width
 *    "Slide to cancel". If cancelled before 0, NO alert or message is sent.
 * 4. SENT — Sends SOS so OTHER family members' phones ring loudly on `sos_alerts_v6`.
 *    Unlocks pinned "Call 112" dialer, "SMS trusted contacts", Call/WhatsApp list, and "I’m OK".
 */
@Composable
fun SosScreen(
    m: FamilyModel,
    initialPractice: Boolean = false,
    onOpenContacts: () -> Unit = {},
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors

    val practiceMode = initialPractice
    var stage by remember { mutableStateOf(SosStage.READY) }
    var submitted by remember { mutableStateOf<Boolean?>(null) }
    var armed by remember { mutableStateOf(false) }
    var shortTapHint by remember { mutableStateOf(false) }
    var secondsLeft by remember { mutableIntStateOf(SOS_COUNTDOWN_SECONDS) }
    var showPinCancelDialog by remember { mutableStateOf(false) }
    var pinCancelError by remember { mutableStateOf<String?>(null) }
    val trustedContacts = remember(context) { loadTrustedContacts(context) }
    val circlePeople = m.family?.people.orEmpty()

    val alertBg = when {
        stage == SosStage.COUNTDOWN -> Color(0xFF2B0B10)
        stage == SosStage.SENT && !practiceMode -> Color(0xFF2C0910)
        stage == SosStage.HOLDING -> Color(0xFF240A11)
        else -> colors.background
    }
    val darkStage = stage == SosStage.HOLDING || stage == SosStage.COUNTDOWN || (stage == SosStage.SENT && !practiceMode)
    val onAlertBg = if (darkStage) Color.White else colors.onSurface
    val onAlertSub = if (darkStage) Color.White.copy(alpha = 0.78f) else colors.onSurfaceVariant

    // Keep status bar clock/icons legible on both light and deep crimson stages.
    DisposableEffect(view, darkStage) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, view) }
        val prevLight = controller?.isAppearanceLightStatusBars
        if (controller != null) {
            controller.isAppearanceLightStatusBars = !darkStage
        }
        onDispose {
            if (controller != null && prevLight != null) {
                controller.isAppearanceLightStatusBars = prevLight
            }
        }
    }

    // Silent arming during HOLD — zero sound plays until user genuinely releases after arming.
    LaunchedEffect(stage) {
        if (stage == SosStage.HOLDING) {
            armed = false
            shortTapHint = false
            delay(SOS_ARM_MS)
            if (stage == SosStage.HOLDING) {
                armed = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        } else {
            armed = false
        }
    }

    // Auto-clear brief short-tap nudge after 3 seconds.
    LaunchedEffect(shortTapHint) {
        if (shortTapHint) {
            delay(3000L)
            shortTapHint = false
        }
    }

    fun buildSosMessage(): String {
        val fix = LiveLocationService.lastFix ?: bestUserCoords(context)?.let { (lat, lon) ->
            Pin("self", lat, lon, 50.0, java.time.Instant.now())
        }
        val placeLabel = fix?.let { m.matchPlace(it.lat, it.lon)?.label }
        val vehicle = VehicleSafetyStore.load(context)
        val batteryPct = BatteryHealth.fromAndroid(context).percent
        val who = m.name?.takeIf { it.isNotBlank() } ?: "I"
        return buildOfflineSosSmsBody(who, fix, placeLabel, vehicle, batteryPct)
    }

    LaunchedEffect(stage) {
        if (stage == SosStage.COUNTDOWN) {
            secondsLeft = SOS_COUNTDOWN_SECONDS
            // Completely silent on sender's phone — haptic ticks only.
            while (secondsLeft > 0 && stage == SosStage.COUNTDOWN) {
                delay(1000L)
                if (stage == SosStage.COUNTDOWN) {
                    secondsLeft--
                    if (secondsLeft > 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
            if (stage == SosStage.COUNTDOWN && secondsLeft == 0) {
                stage = SosStage.SENT
                if (!practiceMode) {
                    val fix = LiveLocationService.lastFix
                    val placeLabel = fix?.let { m.matchPlace(it.lat, it.lon)?.label }.orEmpty()
                    LiveLocationService.running?.sosMode(true)
                    // Fires only if NOT cancelled during the 7 s countdown; rings other members' phones.
                    m.sendSosEvent(placeLabel) { submitted = it }
                }
            }
        }
    }

    BackHandler {
        if (stage == SosStage.READY || (stage == SosStage.SENT && practiceMode)) {
            onClose()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(alertBg)
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Minimal header: back arrow (only when safe) + centered title
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (stage == SosStage.READY || (stage == SosStage.SENT && practiceMode)) {
                Surface(
                    onClick = { onClose() },
                    shape = CircleShape,
                    color = wfColors.cardSurface,
                    shadowElevation = 2.dp,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Iconsax.Outline.ArrowLeft2, "Back", Modifier.size(22.dp), tint = colors.onSurface)
                    }
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
            Text(
                if (practiceMode) "Practice SOS" else "SOS",
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                color = onAlertBg,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(48.dp))
        }

        when (stage) {
            SosStage.READY, SosStage.HOLDING -> {
                Spacer(Modifier.height(22.dp))

                // Only circle members receive automatic SOS alerts.
                val visibleCircle = circlePeople.take(5)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.large)
                        .clickable(enabled = stage == SosStage.READY) {
                            onOpenContacts()
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy((-14).dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        visibleCircle.forEachIndexed { idx, person ->
                            Box(
                                Modifier
                                    .size(54.dp)
                                    .zIndex((visibleCircle.size + 1 - idx).toFloat())
                                    .border(3.dp, alertBg, CircleShape)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Avatar(person, wfColors.selfAccent, 50.dp)
                            }
                        }
                        // Trailing "+" circle to add more trusted contacts
                        Box(
                            Modifier
                                .size(54.dp)
                                .zIndex(0f)
                                .border(3.dp, alertBg, CircleShape)
                                .background(
                                    if (darkStage) Color.White.copy(alpha = 0.22f) else wfColors.cardSurface,
                                    CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Iconsax.Outline.Add,
                                contentDescription = "Manage emergency contacts",
                                modifier = Modifier.size(24.dp),
                                tint = onAlertBg,
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        when {
                            practiceMode -> "Practice only · No alerts"
                            circlePeople.isEmpty() -> "No circle members to alert"
                            circlePeople.size == 1 -> "SOS alerts ${circlePeople.first().name}"
                            else -> "SOS alerts ${circlePeople.size} circle members"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = onAlertSub,
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(Modifier.weight(1f))

                // Short, unmistakable emergency guidance right above the HOLD button
                Text(
                    when {
                        stage == SosStage.HOLDING && armed -> "Release to start the timer"
                        stage == SosStage.HOLDING -> "Keep holding…"
                        else -> "Press and hold SOS"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = onAlertBg,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        practiceMode -> "Release to try the countdown. Slide to cancel."
                        stage == SosStage.HOLDING && armed -> "Slide to cancel before the timer ends."
                        stage == SosStage.HOLDING -> "Wait until the button says RELEASE."
                        shortTapHint -> "No alert sent. Hold a little longer."
                        else -> "Release to start a $SOS_COUNTDOWN_SECONDS-second countdown. Slide to cancel."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (shortTapHint && stage == SosStage.READY) Coral else onAlertSub,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )

                Spacer(Modifier.height(22.dp))

                HoldSosCircle(
                    holding = stage == SosStage.HOLDING,
                    armed = armed,
                    practice = practiceMode,
                    onPressStart = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        stage = SosStage.HOLDING
                    },
                    onReleaseArmed = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        stage = SosStage.COUNTDOWN
                    },
                    onReleasedEarly = {
                        stage = SosStage.READY
                        shortTapHint = true
                    },
                    onCancelled = {
                        // Gesture cancelled by system/scroll — NEVER trigger countdown or alarm.
                        stage = SosStage.READY
                    },
                )

                ClayOutlineButton(
                    label = "Offline SMS fallback",
                    fillWidth = false,
                    height = 42.dp,
                    horizontalPadding = 16.dp,
                    leadingIcon = { Icon(Iconsax.Outline.Sms, null, Modifier.size(17.dp), tint = onAlertBg) },
                    contentColor = onAlertBg,
                    borderColor = onAlertBg.copy(alpha = 0.25f),
                    onClick = {
                        val nums = buildList {
                            circlePeople.mapNotNull { it.phone }.forEach(::add)
                            trustedContacts.map { it.phone }.forEach(::add)
                        }
                        openOfflineSmsComposer(context, nums, buildSosMessage())
                    },
                )

                Spacer(Modifier.weight(1.1f))
            }

            SosStage.COUNTDOWN -> {
                Spacer(Modifier.weight(1f))
                Text(
                    if (practiceMode) "Practice countdown" else "Alerting your circle in…",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (practiceMode) "No real alert will be sent."
                    else "WithFam will try to alert your circle when the timer ends.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = onAlertSub,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(28.dp))
                CountdownRing(secondsLeft = secondsLeft, total = SOS_COUNTDOWN_SECONDS)
                Spacer(Modifier.weight(1f))
                SlideToCancelBar(
                    label = "Slide to cancel",
                    onCancelled = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (!practiceMode && DuressPinStore.isConfigured(context)) {
                            pinCancelError = null
                            showPinCancelDialog = true
                        } else {
                            stage = SosStage.READY
                        }
                    },
                )
                if (showPinCancelDialog) {
                    var pinDraft by remember { mutableStateOf("") }
                    AlertDialog(
                        onDismissRequest = { showPinCancelDialog = false },
                        title = { Text("Enter 4-digit PIN") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FamField(
                                    value = pinDraft,
                                    onValueChange = { pinDraft = it.filter(Char::isDigit).take(4); pinCancelError = null },
                                    label = { Text("Cancel PIN") },
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                        keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                                    ),
                                )
                                pinCancelError?.let {
                                    Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                when (DuressPinStore.verify(context, pinDraft)) {
                                    PinVerifyResult.SAFE_CANCEL, PinVerifyResult.NONE -> {
                                        showPinCancelDialog = false
                                        stage = SosStage.READY
                                    }
                                    PinVerifyResult.DURESS_SILENT_SOS -> {
                                        // Looks cancelled locally while quietly sending real Circle SOS.
                                        showPinCancelDialog = false
                                        val fix = LiveLocationService.lastFix
                                        val placeLabel = fix?.let { m.matchPlace(it.lat, it.lon)?.label }.orEmpty()
                                        LiveLocationService.running?.sosMode(true)
                                        m.sendSosEvent(placeLabel) {}
                                        stage = SosStage.READY
                                        onClose()
                                    }
                                    PinVerifyResult.INVALID -> {
                                        pinCancelError = "Incorrect PIN"
                                    }
                                }
                            }) { Text("Confirm") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showPinCancelDialog = false }) { Text("Keep countdown") }
                        },
                    )
                }
                Spacer(Modifier.height(14.dp))
            }

            SosStage.SENT -> {
                if (practiceMode) {
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.size(92.dp).background(wfColors.statusLive.copy(alpha = 0.16f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Iconsax.Outline.ShieldTick, null, Modifier.size(48.dp), tint = wfColors.statusLive)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Practice complete", style = MaterialTheme.typography.headlineMedium, color = colors.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "No real alert or call was sent.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.weight(1f))
                    Primary("Done", true) { onClose() }
                } else {

                    Spacer(Modifier.height(16.dp))
                    Text(when {
                        circlePeople.isEmpty() -> "No circle recipients"
                        submitted == null -> "Sending SOS…"
                        submitted == true -> "SOS submitted"
                        else -> "SOS unconfirmed"
                    }, style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Delivery isn’t confirmed. For WhatsApp, choose a contact and tap Send.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = onAlertSub,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))

                    ClayButton(
                        label = "Call 112",
                        modifier = Modifier.fillMaxWidth(),
                        height = 58.dp,
                        containerColor = Color(0xFFDC2626),
                        containerTopColor = Color(0xFFEF4444),
                        lipColorOverride = Color(0xFF991B1B),
                        contentColor = Color.White,
                        leadingIcon = { Icon(Iconsax.Outline.Call, "Call 112", Modifier.size(22.dp), tint = Color.White) },
                        onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))) }
                        },
                    )

                    // FR-58: "Read this to 112" high-contrast last-mile landmark card with 5-language switcher.
                    Spacer(Modifier.height(10.dp))
                    var scriptLang by remember { mutableIntStateOf(0) }
                    val langLabels = listOf("EN", "KN", "HI", "TA", "TE")
                    val fixNow = LiveLocationService.lastFix
                    val nearPlace = fixNow?.let { m.matchPlace(it.lat, it.lon)?.label }
                    val vehPlate = VehicleSafetyStore.load(context)?.plate
                    val locText = buildString {
                        if (nearPlace != null) append("Near $nearPlace. ")
                        if (fixNow != null) append(String.format(Locale.US, "%.5f, %.5f (±%dm). ", fixNow.lat, fixNow.lon, fixNow.accuracy.toInt()))
                        if (!vehPlate.isNullOrBlank()) append("Vehicle: $vehPlate.")
                    }.ifBlank { "Waiting for GPS lock…" }
                    val headerScript = when (scriptLang) {
                        1 -> "ನನಗೆ ಸಹಾಯ ಬೇಕು — ನನ್ನ ಸ್ಥಳ:"
                        2 -> "मुझे मदद चाहिए — मेरा स्थान:"
                        3 -> "எனக்கு உதவி வேண்டும் — இடம்:"
                        4 -> "నాకు సహాయం కావాలి — స్థలం:"
                        else -> "I need help — my location:"
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                        color = Color(0x26FFFFFF),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Read to 112", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    langLabels.forEachIndexed { idx, tag ->
                                        val active = scriptLang == idx
                                        Text(
                                            tag,
                                            color = if (active) Ink else Color.White.copy(alpha = 0.8f),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(if (active) Color.White else Color.Transparent)
                                                .clickable { scriptLang = idx }
                                                .padding(horizontal = 7.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                            Text(headerScript, color = Color.White, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(locText, color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    ClayButton(
                        label = if (trustedContacts.isNotEmpty()) "SMS trusted contacts" else "Offline SMS fallback",
                        modifier = Modifier.fillMaxWidth(),
                        height = 52.dp,
                        onClick = {
                            val nums = buildList {
                                trustedContacts.map { it.phone }.forEach(::add)
                                circlePeople.mapNotNull { it.phone }.forEach(::add)
                            }
                            openOfflineSmsComposer(context, nums, buildSosMessage())
                        },
                    )

                    if (circlePeople.isNotEmpty() || trustedContacts.isNotEmpty()) {
                        Spacer(Modifier.height(20.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val combined = buildList {
                                circlePeople.forEach { add(Triple(it.name, it.phone, it)) }
                                trustedContacts.filter { tc -> circlePeople.none { it.phone?.let(::internationalNumber) == tc.phone } }
                                    .forEach { add(Triple(it.name, it.phone, null)) }
                            }
                            combined.forEach { (name, phone, person) ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(Color(0x26FFFFFF), CircleShape)
                                        .padding(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (person != null) {
                                        Avatar(person, wfColors.selfAccent, 42.dp)
                                    } else {
                                        Box(
                                            Modifier.size(42.dp).background(Coral, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(name.trim().take(1).uppercase(), color = Ink, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Text(name, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleSmall)
                                    Surface(
                                        onClick = {
                                            val i = if (!phone.isNullOrBlank()) {
                                                Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null))
                                            } else Intent(Intent.ACTION_DIAL)
                                            runCatching { context.startActivity(i) }
                                        },
                                        shape = CircleShape,
                                        color = Color.White,
                                        modifier = Modifier.size(42.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Iconsax.Outline.Call, "Call $name", Modifier.size(20.dp), tint = Ink)
                                        }
                                    }
                                    Surface(
                                        onClick = { openWhatsApp(context, phone, buildSosMessage()) },
                                        shape = CircleShape,
                                        color = Coral,
                                        modifier = Modifier.size(42.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Iconsax.Outline.Message, "WhatsApp $name", Modifier.size(20.dp), tint = Ink)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    Spacer(Modifier.height(14.dp))
                    ClayButton(
                        label = "I’m OK",
                        modifier = Modifier.fillMaxWidth(),
                        height = 54.dp,
                        containerColor = Color(0xFF16804A),
                        containerTopColor = Color(0xFF1E9B5B),
                        lipColorOverride = Color(0xFF0F5A34),
                        contentColor = Color.White,
                        onClick = {
                            LiveLocationService.running?.sosMode(false)
                            stage = SosStage.READY
                            onClose()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HoldSosCircle(
    holding: Boolean,
    armed: Boolean,
    practice: Boolean,
    onPressStart: () -> Unit,
    onReleaseArmed: () -> Unit,
    onReleasedEarly: () -> Unit,
    onCancelled: () -> Unit,
) {
    val infinite = rememberInfiniteTransition(label = "sosPulse")
    val pulse by infinite.animateFloat(
        initialValue = 1f,
        targetValue = if (holding) 1.30f else 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (holding) 600 else 1450, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseScale",
    )
    val armProgress = remember { Animatable(0f) }
    LaunchedEffect(holding) {
        if (holding) {
            armProgress.snapTo(0f)
            armProgress.animateTo(1f, tween(SOS_ARM_MS.toInt(), easing = LinearEasing))
        } else {
            armProgress.snapTo(0f)
        }
    }

    val circleColor = when {
        holding && armed -> Color(0xFFDC2626)
        holding -> Color(0xFF991B1B)
        practice -> Coral
        else -> Color(0xFFB91C1C)
    }
    val textColor = if (!holding && practice) Ink else Color.White

    Box(
        modifier = Modifier
            .size(300.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val downAt = SystemClock.elapsedRealtime()
                    onPressStart()
                    val up = waitForUpOrCancellation()
                    val heldMs = SystemClock.elapsedRealtime() - downAt
                    when {
                        // Gesture cancelled by system/scroll/multi-touch: NEVER start countdown or alarm.
                        up == null -> onCancelled()
                        // User lifted finger after arming: start the 7 s countdown + alarm.
                        heldMs >= SOS_ARM_MS -> onReleaseArmed()
                        // Too-quick accidental tap: safely abort back to READY with hint.
                        else -> onReleasedEarly()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                color = circleColor.copy(alpha = if (holding) 0.28f else 0.16f),
                radius = 104.dp.toPx() * pulse,
            )
            drawCircle(
                color = circleColor.copy(alpha = if (holding) 0.44f else 0.25f),
                radius = 104.dp.toPx() * (0.94f + (pulse - 1f) * 0.5f),
            )
            if (holding) {
                drawArc(
                    color = if (armed) Color.White else Color.White.copy(alpha = 0.85f),
                    startAngle = -90f,
                    sweepAngle = 360f * armProgress.value,
                    useCenter = false,
                    style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
                    topLeft = androidx.compose.ui.geometry.Offset(size.width / 2f - 118.dp.toPx(), size.height / 2f - 118.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(236.dp.toPx(), 236.dp.toPx()),
                )
            }
        }
        Surface(
            shape = CircleShape,
            color = circleColor,
            shadowElevation = if (holding) 20.dp else 12.dp,
            modifier = Modifier.size(216.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    when {
                        holding && armed -> "RELEASE"
                        holding -> "HOLDING"
                        else -> "HOLD"
                    },
                    fontSize = if (holding) 28.sp else 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        holding && armed -> "to start timer"
                        holding -> "keep holding"
                        else -> if (practice) "to practice" else "for SOS"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = textColor.copy(alpha = 0.88f),
                )
            }
        }
    }
}

@Composable
private fun CountdownRing(secondsLeft: Int, total: Int) {
    val progress = secondsLeft.toFloat() / total.toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 850, easing = LinearEasing),
        label = "countdownArc",
    )
    Box(Modifier.size(230.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(12.dp)) {
            drawArc(
                color = Color.White.copy(alpha = 0.16f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round),
            )
            drawArc(
                color = Coral,
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        Text(
            secondsLeft.toString(),
            fontSize = 84.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}

@Composable
private fun SlideToCancelBar(
    label: String,
    onCancelled: () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    val thumbSizeDp = 56.dp
    val thumbSizePx = with(density) { thumbSizeDp.toPx() }
    val padPx = with(density) { 4.dp.toPx() }
    val maxDragPx = (trackWidthPx - thumbSizePx - padPx * 2f).coerceAtLeast(1f)
    val offsetX = remember { Animatable(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
            .background(Color.White.copy(alpha = 0.18f), CircleShape)
            .padding(4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            label,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White.copy(alpha = (1f - (offsetX.value / maxDragPx) * 1.4f).coerceIn(0f, 1f)),
        )
        Surface(
            shape = CircleShape,
            color = Color.White,
            shadowElevation = 6.dp,
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .size(thumbSizeDp)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        scope.launch {
                            offsetX.snapTo((offsetX.value + delta).coerceIn(0f, maxDragPx))
                        }
                    },
                    onDragStopped = {
                        if (offsetX.value >= maxDragPx * 0.78f) {
                            onCancelled()
                        } else {
                            scope.launch {
                                offsetX.animateTo(0f, WithFamMotion.quickSpring())
                            }
                        }
                    },
                ),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Iconsax.Outline.ArrowRight2, "Slide to cancel", Modifier.size(24.dp), tint = Ink)
            }
        }
    }
}
