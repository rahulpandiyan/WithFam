package app.withfam.mobile

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.ArrowLeft2
import io.github.rabehx.iconsax.outline.Car
import io.github.rabehx.iconsax.outline.Setting2
import kotlinx.coroutines.delay
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun RideCheckScreen(
    m: FamilyModel,
    onRideSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val state = RideGuard.ui
    val ready = LiveLocationService.active.isNotEmpty() && LiveLocationService.running != null
    val ride = if (ready) LiveLocationService.running?.ride else null
    val context = LocalContext.current
    val uid = CheckInApi.auth.currentUser?.uid
    val prefs = remember(uid) { EncryptedCheckInQueueStore(context.applicationContext).preferences }

    var summary by remember(uid, state.active) { mutableStateOf(prefs.getString("ride.summary.$uid", null)) }
    var picking by remember(state.started) { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    LaunchedEffect(state.active, state.deadline) {
        while (state.active) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }

    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val isDark = WithFamTheme.isDark
    val autoEnabled = prefs.getBoolean("autoRide.$uid", true)

    BackHandler { onClose() }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.surface,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .navigationBarsPadding(),
        ) {
            FamPageBar("Crash detection", onClose) {
                IconButton(onClick = onRideSettings) {
                    Icon(Iconsax.Outline.Setting2, "Crash detection settings", Modifier.size(22.dp))
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val heroBg = when {
                    state.deadline > 0L -> colors.errorContainer
                    else -> colors.surfaceContainerLow
                }
                val badgeTint = when {
                    state.deadline > 0L -> colors.error
                    state.active -> wfColors.statusLive
                    autoEnabled -> Coral
                    else -> colors.onSurfaceVariant
                }
                val badgeLabel = when {
                    state.deadline > 0L -> if (state.practice) "Practice" else "Impact detected"
                    state.active -> "Active on this trip"
                    autoEnabled -> "On"
                    else -> "Off"
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    color = heroBg,
                    border = BorderStroke(1.dp, if (state.deadline > 0L) colors.error.copy(alpha = 0.4f) else wfColors.glassBorder),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .background(badgeTint.copy(alpha = if (isDark) 0.20f else 0.14f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Iconsax.Outline.Car,
                                contentDescription = null,
                                modifier = Modifier.size(34.dp),
                                tint = badgeTint,
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = badgeTint.copy(alpha = if (isDark) 0.22f else 0.14f),
                        ) {
                            Text(
                                badgeLabel,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = badgeTint,
                            )
                        }

                        when {
                            state.deadline > 0L -> {
                                val left = ((state.deadline - now + 999) / 1000).coerceAtLeast(0)
                                Text(
                                    if (state.practice) "Practice · $left s" else "Possible impact · $left s",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = colors.onErrorContainer,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    state.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onErrorContainer,
                                    textAlign = TextAlign.Center,
                                )
                                ClayButton(
                                    label = "I’m okay · Cancel alert",
                                    modifier = Modifier.fillMaxWidth(),
                                    height = 52.dp,
                                    containerColor = colors.error,
                                    contentColor = Color.White,
                                    onClick = { ride?.dismiss() },
                                )
                            }

                            state.active -> {
                                Text(
                                    "Monitoring your trip",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    if (state.automatic) "Your circle is notified if you don’t answer a check."
                                    else "Alerts stay on this phone.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    RideMetricTile(
                                        "${((state.ends - now + 59999) / 60000).coerceIn(0, 120)}m",
                                        "Left",
                                        Modifier.weight(1f),
                                    )
                                    RideMetricTile("${state.peak} km/h", "Peak", Modifier.weight(1f))
                                    RideMetricTile("${state.samples}", "Readings", Modifier.weight(1f))
                                }
                                Text(
                                    state.chosenMode?.let { "Ride type: $it" }
                                        ?: state.mode?.let { "Detected: $it" }
                                        ?: "Detecting ride type…",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onSurface,
                                )
                                OutlinedButton(onClick = { picking = true }, shape = CircleShape) {
                                    Text("Change ride type", color = colors.onSurface)
                                }
                                if (picking) {
                                    val rideModes = listOf(
                                        "Use estimate",
                                        "Walk",
                                        "Bicycle",
                                        "Scooter or motorcycle",
                                        "Auto-rickshaw",
                                        "Car",
                                        "Bus",
                                        "Train or metro",
                                        "Other",
                                    )
                                    FamModalSheet(
                                        title = "Change ride type",
                                        subtitle = "Your choice never changes alerts.",
                                        onDismissRequest = { picking = false },
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(22.dp),
                                            color = WithFamTheme.colors.cardSurface,
                                        ) {
                                            Column(Modifier.fillMaxWidth()) {
                                                rideModes.forEachIndexed { idx, option ->
                                                    if (idx > 0) {
                                                        HorizontalDivider(
                                                            Modifier.padding(start = 14.dp),
                                                            thickness = 0.5.dp,
                                                            color = colors.outlineVariant.copy(alpha = 0.5f),
                                                        )
                                                    }
                                                    val isSelected = if (option == "Use estimate") state.chosenMode == null else state.chosenMode == option
                                                    SheetOptionRow(
                                                        title = option,
                                                        selected = isSelected,
                                                        onClick = {
                                                            ride?.choose(option.takeUnless { it == "Use estimate" })
                                                            picking = false
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                if (state.repliedTo != null) {
                                    ClayButton(
                                        label = "Tell my circle I’ve responded",
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                                    ) { ride?.respond() }
                                }
                            }

                            else -> {
                                Text(
                                    if (autoEnabled) "Always ready while travelling" else "Crash detection is off",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = colors.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    if (autoEnabled) "Starts automatically when you begin travelling. If a hard impact and stop are detected, we ask if you’re okay before alerting your circle."
                                    else "Turn it back on in settings to monitor trips automatically.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                OutlinedButton(
                                    onClick = { ride?.practice() },
                                    enabled = ready,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                                    shape = CircleShape,
                                ) {
                                    Text("Practice 15 s alert", color = colors.onSurface)
                                }
                            }
                        }

                        if (state.message.isNotEmpty() && state.deadline == 0L) {
                            Text(
                                state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                if (!state.active) {
                    summary?.let { saved ->
                        ModernCard {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Last saved ride", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                TextButton(onClick = {
                                    prefs.edit().remove("ride.summary.$uid").apply()
                                    summary = null
                                }) {
                                    Text("Delete", color = colors.error)
                                }
                            }
                            Text(saved, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }

                m.events.firstOrNull {
                    it.type in setOf("RIDE_CHECK", "RIDE_REPLY") && it.subject != uid
                }?.let { ev ->
                    ModernCard {
                        Text(
                            WithFamNotifications.formatTitle(ev.type, ev.subjectName, ""),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            WithFamNotifications.formatBody(ev.type, ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            ev.observedAt.atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("dd MMM, HH:mm")),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    "An unanswered alert doesn’t confirm a crash. Phone shutdown, lost signal or muted alerts can interrupt detection.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun RideMetricTile(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, WithFamTheme.colors.glassBorder),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
