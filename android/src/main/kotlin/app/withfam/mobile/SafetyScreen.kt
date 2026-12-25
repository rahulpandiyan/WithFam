package app.withfam.mobile

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Manual SOS, Practice Mode, 112 dialer, and "I'm OK" SOS resolution
 * (PRD FR-06, FR-20, FR-21, FR-22, FR-31).
 *
 * Never places automatic calls or claims emergency dispatch.
 */
private val sosTime = DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault())

@Composable
fun SafetyScreen(m: FamilyModel) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var practiceMode by rememberSaveable { mutableStateOf(true) }
    var confirmDialog by remember { mutableStateOf(false) }
    var activeAlertAt by rememberSaveable { mutableStateOf<String?>(null) }
    var activeWasPractice by rememberSaveable { mutableStateOf(true) }
    var resolvedMessage by rememberSaveable { mutableStateOf<String?>(null) }

    if (confirmDialog) {
        AlertDialog(
            onDismissRequest = { confirmDialog = false },
            title = { Text(if (practiceMode) "Run practice SOS?" else "Send a real SOS?") },
            text = {
                Text(
                    if (practiceMode) "Practice mode only tests the flow on this phone. No real emergency call or family alert is sent."
                    else "Sends an SOS event to your circle. Delivery depends on connectivity and the relay. Active location sharing speeds up for two minutes for existing recipients. For any real emergency, call 112 directly."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDialog = false
                        activeAlertAt = sosTime.format(Instant.now())
                        activeWasPractice = practiceMode
                        resolvedMessage = null
                        if (!practiceMode) {
                            val fix = LiveLocationService.lastFix
                            val placeLabel = fix?.let { m.matchPlace(it.lat, it.lon)?.label }.orEmpty()
                            LiveLocationService.running?.sosMode(true)
                            m.sendSosEvent(placeLabel)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (practiceMode) Coral else Color(0xFFB91C1C),
                        contentColor = if (practiceMode) Ink else Color.White,
                    ),
                ) { Text(if (practiceMode) "Start practice" else "Confirm SOS") }
            },
            dismissButton = {
                TextButton({ confirmDialog = false }) { Text("Cancel", color = colors.onSurface) }
            },
        )
    }

    if (RideGuard.ui.deadline>0L) RideCard(m)
    Text("Safety", style = MaterialTheme.typography.headlineMedium)
    Text(
        "WithFam coordinates with trusted contacts. It is not an emergency dispatch service — always dial 112 directly in immediate danger.",
        color = colors.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )

    // User-operated official emergency dialer (PRD FR-22) placed prominently near top — NEVER auto-dials!
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Color(0xFFB91C1C).copy(alpha = 0.25f)),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Immediate emergency", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")))
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFB91C1C),
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Call 112", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { openWhatsApp(context) },
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                ) {
                    Text("WhatsApp", color = colors.onSurface, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                "Choose a WhatsApp recipient, review the help message and tap Send.",
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
    }

    // Practice vs Real toggle (PRD FR-31)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Practice mode", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (practiceMode) "Manual SOS practice only. Ride checks have separate controls."
                    else "Real mode — notifies your circle (dial 112 for emergencies)",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            }
            Switch(checked = practiceMode, onCheckedChange = { practiceMode = it })
        }
    }

    // Active SOS / Practice card with "I'm OK" resolution (PRD FR-06 reserved for SOS!)
    val alertTime = activeAlertAt
    if (alertTime != null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(2.dp, if (activeWasPractice) Color(0xFFD97706) else Color(0xFFB91C1C)),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (activeWasPractice) "Practice alert active · $alertTime" else "SOS active · $alertTime",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (activeWasPractice) Color(0xFFB45309) else Color(0xFFB91C1C),
                )
                Text(
                    "State: Created locally on this phone. No remote recipient receipt confirmed in this pilot build.",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                )
                Button(
                    onClick = {
                        if (!activeWasPractice) LiveLocationService.running?.sosMode(false)
                        resolvedMessage = if (activeWasPractice) "Practice alert resolved with I’m OK."
                        else "Resolved locally with I’m OK at ${sosTime.format(Instant.now())}."
                        activeAlertAt = null
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    border = BorderStroke(1.5.dp, Ink),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F9D55), contentColor = Color.White),
                ) {
                    Text("I’m OK — Resolve", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    } else {
        Button(
            onClick = { confirmDialog = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            border = BorderStroke(1.5.dp, if (practiceMode) Ink else Color(0xFF7F1D1D)),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (practiceMode) Coral else Color(0xFFB91C1C),
                contentColor = if (practiceMode) Ink else Color.White,
            ),
        ) {
            Text(
                if (practiceMode) "Test Practice SOS" else "Send Manual SOS",
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }

    resolvedMessage?.let {
        Text(it, fontSize = 13.sp, color = Color(0xFF1F9D55), fontWeight = FontWeight.SemiBold)
    }

    if (RideGuard.ui.deadline==0L) RideCard(m)
    EmergencyContacts()
    DriveCard()

    // Honest pilot limitations
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Honest safety limits", style = MaterialTheme.typography.titleMedium)
            val peerCount = m.family?.people?.size ?: 0
            Text("Trusted circle members: $peerCount", fontSize = 13.sp)
            Text(
                "• Acknowledgment never proves help has arrived.\n" +
                    "• Offline phones cannot send remote alerts until reconnected.\n" +
                    "• WithFam has no 24×7 rescue center.",
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )
        }
    }
}
