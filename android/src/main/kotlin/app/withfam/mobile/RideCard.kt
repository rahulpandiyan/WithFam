package app.withfam.mobile

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun RideCard(m: FamilyModel) {
    val state=RideGuard.ui
    val family=m.family
    val peers=family?.people.orEmpty()
    val ready=LiveLocationService.active.isNotEmpty() && LiveLocationService.running!=null
    val ride=if (ready) LiveLocationService.running?.ride else null
    var dialog by remember { mutableStateOf(false) }
    val context=androidx.compose.ui.platform.LocalContext.current
    val uid=CheckInApi.auth.currentUser?.uid
    val prefs=remember(uid){ EncryptedCheckInQueueStore(context.applicationContext).preferences }
    var summary by remember(uid,state.active) { mutableStateOf(prefs.getString("ride.summary.$uid",null)) }
    var saveSummary by remember { mutableStateOf(false) }
    var automatic by remember { mutableStateOf(false) }
    var picking by remember(state.started) { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.active,state.deadline) {
        while(state.active) { now=SystemClock.elapsedRealtime(); delay(1000) }
    }
    val colors=MaterialTheme.colorScheme
    if (dialog && family != null && ride != null) {
        FamModalSheet(
            title = "Start this ride check?",
            subtitle = "Uses motion sensors and GPS for up to two hours while sharing.",
            onDismissRequest = { dialog = false },
        ) {
            Text(
                "It can miss crashes or mistake a phone drop for an impact. Motion readings stay on this phone, and your regular location sharing settings stay the same.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = app.withfam.mobile.ui.WithFamTheme.colors.cardSurface,
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Checkbox(saveSummary, { saveSummary = it })
                        Text(
                            "Keep the last ride summary encrypted on this phone (mode, peak speed, signal gaps — no route).",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (peers.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = colors.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            Checkbox(automatic, { automatic = it })
                            Text(
                                "Ask my whole circle to call if I don’t answer in 60 seconds",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
            if (automatic && peers.isNotEmpty()) {
                Text(
                    "Real alert to ${peers.joinToString { it.name }}. No coordinates are attached and no emergency services are called.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            ClayButton(
                label = if (automatic) "Start with circle alerts" else "Check on this phone only",
                enabled = !automatic || peers.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                height = 50.dp,
                onClick = { dialog = false; ride.start(family, automatic, saveSummary) },
            )
        }
    }
    ModernCard(
        containerColor = if (state.deadline > 0) colors.errorContainer else app.withfam.mobile.ui.WithFamTheme.colors.cardSurface,
    ) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Ride check", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Surface(shape = RoundedCornerShape(50), color = colors.secondaryContainer) {
                    Text("Experimental", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            when {
                state.deadline>0 -> {
                    val left=((state.deadline-now+999)/1000).coerceAtLeast(0)
                    Text(if(state.practice) "Practice · $left s" else "Possible impact · $left s",style=MaterialTheme.typography.headlineSmall)
                    Text(state.message, style = MaterialTheme.typography.bodySmall)
                    ClayButton(label = "Cancel check", modifier = Modifier.fillMaxWidth(), height = 48.dp, onClick = { ride?.dismiss() })
                }
                state.active -> {
                    if(state.detected) Text("Ride detected automatically",style=MaterialTheme.typography.labelLarge)
                    Text(if(state.automatic) "Circle alerts on" else "Local checks only",fontWeight=FontWeight.Bold)
                    Text("${((state.ends-now+59999)/60000).coerceIn(0,120)} min left · ${state.samples} speed readings · Peak ${state.peak} km/h", style = MaterialTheme.typography.bodySmall)
                    Text(state.chosenMode?.let { "Selected for this ride · $it" } ?: state.mode?.let { "Motion estimate · $it" } ?: "Travel mode uncertain", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    TextButton({ picking = true }) { Text("Correct ride type") }
                    if (picking) {
                        val rideModes = listOf("Use estimate", "Walk", "Bicycle", "Scooter or motorcycle", "Auto-rickshaw", "Car", "Bus", "Train or metro", "Other")
                        FamModalSheet(
                            title = "Correct ride type",
                            subtitle = "Your choice never changes alerts.",
                            onDismissRequest = { picking = false },
                        ) {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = app.withfam.mobile.ui.WithFamTheme.colors.cardSurface,
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    rideModes.forEachIndexed { idx, option ->
                                        if (idx > 0) {
                                            HorizontalDivider(Modifier.padding(start = 14.dp), thickness = 0.5.dp, color = colors.outlineVariant.copy(alpha = 0.5f))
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
                    Text("Your choice never changes alerts. Manage sharing and learning in Ride settings.",style=MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if(state.repliedTo!=null) ClayButton(label = "Tell my circle I’ve responded", height = 46.dp, onClick = { ride?.respond() })
                    ClayOutlineButton(label = "End ride check", modifier = Modifier.fillMaxWidth(), height = 48.dp, onClick = { LiveLocationService.running?.endRide() })
                }
                else -> {
                    Text("If your phone detects a hard impact followed by a stop, it asks if you’re okay before alerting your circle.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClayButton(
                            label = "Start check",
                            enabled = ready && family?.id != null,
                            modifier = Modifier.weight(1f),
                            height = 48.dp,
                            onClick = { automatic=false;saveSummary=false;dialog=true },
                        )
                        ClayOutlineButton(label = "Practice 15 s", enabled = ready, modifier = Modifier.weight(1f), height = 48.dp, onClick = { ride?.practice() })
                    }
                }
            }
            if(state.message.isNotEmpty() && state.deadline==0L) Text(state.message, style = MaterialTheme.typography.bodySmall)
            Text("An unanswered check doesn’t confirm a crash. Phone shutdown, lost signal or a muted alert can interrupt this feature.",style=MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (!state.active) summary?.let { saved ->
                HorizontalDivider(color = app.withfam.mobile.ui.WithFamTheme.colors.glassBorder)
                Text("Last saved ride · Only on this phone",fontWeight=FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                Text(saved, style = MaterialTheme.typography.bodySmall)
                TextButton({prefs.edit().remove("ride.summary.$uid").apply(); summary=null}) {Text("Delete summary")}
            }
            m.events.firstOrNull { it.type in setOf("RIDE_CHECK","RIDE_REPLY") && it.subject!=CheckInApi.auth.currentUser?.uid }?.let {
                HorizontalDivider(color = app.withfam.mobile.ui.WithFamTheme.colors.glassBorder)
                Text(WithFamNotifications.formatTitle(it.type,it.subjectName,""),fontWeight=FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                Text(WithFamNotifications.formatBody(it.type,""), style = MaterialTheme.typography.bodySmall)
                Text(it.observedAt.atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd MMM, HH:mm")),style=MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
    }
}
