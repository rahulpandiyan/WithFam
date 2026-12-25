package app.withfam.mobile

import android.content.Context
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
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Planned Journey local state machine (PRD FR-17, FR-18).
 * Never infers danger or safety from silence; missing evidence is shown as
 * "Arrival not confirmed by <time>".
 */
enum class JourneyState { ACTIVE, ARRIVED, CANCELLED, OVERDUE }

data class PlannedJourney(
    val id: String,
    val destinationLabel: String,
    val startedAt: Instant,
    val deadlineAt: Instant,
    val graceMinutes: Int = 10,
    val modeLabel: String = "Status-only",
    val state: JourneyState = JourneyState.ACTIVE,
)

object JourneyStore {
    private const val PREF_KEY = "active_journey_json"

    fun load(context: Context): PlannedJourney? {
        val raw = runCatching {
            EncryptedCheckInQueueStore(context).preferences.getString(PREF_KEY, null)
        }.getOrNull() ?: return null
        return runCatching {
            val o = JSONObject(raw)
            PlannedJourney(
                id = o.getString("id"),
                destinationLabel = o.getString("destination"),
                startedAt = Instant.parse(o.getString("startedAt")),
                deadlineAt = Instant.parse(o.getString("deadlineAt")),
                graceMinutes = o.optInt("graceMinutes", 10),
                modeLabel = o.optString("mode", "Status-only"),
                state = runCatching { JourneyState.valueOf(o.getString("state")) }.getOrDefault(JourneyState.ACTIVE),
            )
        }.getOrNull()
    }

    fun save(context: Context, journey: PlannedJourney?) {
        val editor = EncryptedCheckInQueueStore(context).preferences.edit()
        if (journey == null) {
            editor.remove(PREF_KEY).apply()
            return
        }
        val json = JSONObject()
            .put("id", journey.id)
            .put("destination", journey.destinationLabel)
            .put("startedAt", journey.startedAt.toString())
            .put("deadlineAt", journey.deadlineAt.toString())
            .put("graceMinutes", journey.graceMinutes)
            .put("mode", journey.modeLabel)
            .put("state", journey.state.name)
        editor.putString(PREF_KEY, json.toString()).apply()
    }
}

private val timeFmt = DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault())

@Composable
fun JourneysScreen(m: FamilyModel, onOpenFamily: () -> Unit = {}) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var journey by remember { mutableStateOf(JourneyStore.load(context)) }
    var now by remember { mutableStateOf(Instant.now()) }
    var destination by rememberSaveable { mutableStateOf("") }
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    val liveActive = LiveLocationService.active.isNotEmpty()
    val savedPlaces = m.places

    LaunchedEffect(Unit) {
        while (true) {
            now = Instant.now()
            val cur = journey
            if (cur != null && cur.state == JourneyState.ACTIVE &&
                now.isAfter(cur.deadlineAt.plusSeconds(cur.graceMinutes * 60L))
            ) {
                val overdue = cur.copy(state = JourneyState.OVERDUE)
                journey = overdue
                JourneyStore.save(context, overdue)
            }
            delay(10_000)
        }
    }

    Text("Journeys", style = MaterialTheme.typography.headlineMedium)
    Text(
        "Plan a trip before you leave. If arrival isn’t confirmed by your deadline, WithFam notes it clearly without assuming an emergency.",
        color = colors.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )

    val active = journey
    if (active != null && (active.state == JourneyState.ACTIVE || active.state == JourneyState.OVERDUE)) {
        val isOverdue = active.state == JourneyState.OVERDUE
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.5.dp, if (isOverdue) Color(0xFFB45309) else colors.primary),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (isOverdue) "Arrival not confirmed by ${timeFmt.format(active.deadlineAt)}"
                    else "Trip to ${active.destinationLabel}",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isOverdue) Color(0xFFB45309) else colors.onSurface,
                )
                Text(
                    "${active.modeLabel} · Started ${timeFmt.format(active.startedAt)} · Expected by ${timeFmt.format(active.deadlineAt)} (+${active.graceMinutes} min grace)",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                )
                Text(
                    "Note: Local pilot tracking only. Server-side deadline notifications require backend scheduling before public release.",
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                )
                Button(
                    onClick = {
                        val done = active.copy(state = JourneyState.ARRIVED)
                        journey = done
                        JourneyStore.save(context, done)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    border = BorderStroke(1.5.dp, Ink),
                    colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                ) {
                    Text("Confirm arrival", style = MaterialTheme.typography.titleMedium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val extended = active.copy(
                                deadlineAt = active.deadlineAt.plusSeconds(15 * 60L),
                                state = JourneyState.ACTIVE,
                            )
                            journey = extended
                            JourneyStore.save(context, extended)
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("+15 min", color = colors.onSurface)
                    }
                    OutlinedButton(
                        onClick = {
                            val cancelled = active.copy(state = JourneyState.CANCELLED)
                            journey = cancelled
                            JourneyStore.save(context, cancelled)
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Cancel trip", color = colors.error)
                    }
                }
            }
        }
    } else {
        if (active != null) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (active.state) {
                            JourneyState.ARRIVED -> "Last trip: Confirmed arrived at ${active.destinationLabel}."
                            JourneyState.CANCELLED -> "Last trip to ${active.destinationLabel} was cancelled."
                            else -> ""
                        },
                        Modifier.weight(1f),
                        fontSize = 13.sp,
                        color = colors.onSurfaceVariant,
                    )
                    TextButton({
                        journey = null
                        JourneyStore.save(context, null)
                    }) { Text("Clear", color = colors.onSurface) }
                }
            }
        }

        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Start a planned journey", style = MaterialTheme.typography.titleMedium)
                if (savedPlaces.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        savedPlaces.take(3).forEach { p ->
                            OutlinedButton(
                                onClick = { destination = p.label },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) { Text(p.label, color = colors.onSurface, fontSize = 13.sp) }
                        }
                    }
                }
                OutlinedTextField(
                    value = destination,
                    onValueChange = { destination = it.take(40) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Destination (e.g., Home, Office)") },
                )
                Text("Expected travel time", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 45, 60, 120).forEach { mins ->
                        val selected = minutes == mins
                        Surface(
                            onClick = { minutes = mins },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) Coral else colors.background,
                            contentColor = if (selected) Ink else colors.onSurface,
                            border = BorderStroke(1.dp, if (selected) Ink else colors.outline.copy(alpha = 0.25f)),
                        ) {
                            Box(Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(if (mins >= 60) "${mins / 60}h" else "${mins}m", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (liveActive) "Live sharing is on" else "Status-only (no live GPS)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (liveActive) "Controlled by your grants in Family"
                            else "Manage live sharing in Family if you want route updates",
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onOpenFamily) {
                        Text("Family", color = colors.onSurface)
                    }
                }
                Button(
                    onClick = {
                        val started = Instant.now()
                        val created = PlannedJourney(
                            id = UUID.randomUUID().toString(),
                            destinationLabel = destination.trim(),
                            startedAt = started,
                            deadlineAt = started.plusSeconds(minutes * 60L),
                            modeLabel = if (liveActive) "Live sharing on" else "Status-only",
                        )
                        journey = created
                        JourneyStore.save(context, created)
                        m.sendTripStartEvent(created.destinationLabel)
                        destination = ""
                    },
                    enabled = destination.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    border = BorderStroke(1.5.dp, Ink),
                    colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                ) {
                    Text("Start journey", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }

    SavedPlacesCard(m)

    // Recent check-in / check-out activity from circle events (PRD FR-16)
    if (m.events.isNotEmpty()) {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Recent check-ins", style = MaterialTheme.typography.titleMedium)
                m.events.take(8).forEach { ev ->
                    val label = when (ev.type) {
                        "ARRIVED" -> "${ev.subjectName} arrived at ${ev.placeLabel}"
                        "DEPARTED" -> "${ev.subjectName} left ${ev.placeLabel}"
                        "TRIP_START" -> "${ev.subjectName} started a trip to ${ev.placeLabel}"
                        "RIDE_CHECK" -> "Unanswered ride check for ${ev.subjectName}"
                        "RIDE_REPLY" -> "${ev.subjectName} responded to the ride check"
                        "SOS" -> "SOS from ${ev.subjectName}"
                        else -> "${ev.subjectName} update"
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        Text(timeFmt.format(ev.observedAt), fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
