package app.withfam.mobile

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.ArrowDown2
import io.github.rabehx.iconsax.outline.ArrowUp2
import io.github.rabehx.iconsax.outline.Car
import io.github.rabehx.iconsax.outline.Routing
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.max

/**
 * Optional arrival-timer state machine (PRD FR-17, FR-18).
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
private val tripDateFmt = DateTimeFormatter.ofPattern("MMM d · h:mm a").withZone(ZoneId.systemDefault())

private fun formatDistance(meters: Double): String =
    if (meters < 1000.0) "${meters.toInt()} m"
    else String.format(Locale.US, "%.1f km", meters / 1000.0)

@Composable
fun JourneysScreen(
    m: FamilyModel,
    onOpenFamily: () -> Unit = {},
    onRideSettings: () -> Unit = {},
    onOpenRideCheck: () -> Unit = {},
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    var journey by remember { mutableStateOf(JourneyStore.load(context)) }
    var now by remember { mutableStateOf(Instant.now()) }
    val liveActive = LiveLocationService.active.isNotEmpty()
    val currentTrip = LiveLocationService.currentTrip
    val savedTrips = remember(context) { AutoTripStore.load(context) }
    val recentTrips = LiveLocationService.recentTrips.ifEmpty { savedTrips }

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

    // 1. Urgent active Ride Check takes top priority.
    val rideActive = RideGuard.ui.deadline > 0L
    if (rideActive) RideCard(m)

    // 2. Automatic live trip card when riding/driving, otherwise a rich summary card (never bare text!).
    if (currentTrip != null) {
        LiveAutoTripCard(
            trip = currentTrip,
            onEnd = { LiveLocationService.running?.finishCurrentTrip() },
        )
    }
    var week by rememberSaveable { mutableStateOf(0) }
    var selected by rememberSaveable(week) { mutableStateOf<Int?>(null) }
    val zone = java.time.ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    val days = reportDays(today, week)
    val monday = days.first()
    val daily = reportTrips(recentTrips, days, zone)
    val distances = daily.map { list -> list.sumOf { it.distanceMeters } }
    val peak = distances.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
    val trips = (selected?.let { daily[it] } ?: daily.flatten()).sortedByDescending { it.startedAt }
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CircleTabs(listOf("This week", "Last week"), week) { week = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(selected?.let { days[it].format(fmt) } ?: (monday.format(fmt) + " – " + days.last().format(fmt)),
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                if (trips.isNotEmpty()) Text(formatDistance(trips.sumOf { it.distanceMeters }), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
            }
        }
        if (daily.any { it.isNotEmpty() }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                days.forEachIndexed { i, date ->
                    val active = selected == i
                    val day = date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())
                    Column(Modifier.weight(1f).clickable(enabled=date<=today, onClickLabel="Show trips for $day") {
                        selected = if (active) null else i
                    }.padding(vertical=6.dp), horizontalAlignment=Alignment.CenterHorizontally) {
                        Box(Modifier.height(76.dp),contentAlignment=Alignment.BottomCenter) {
                            Box(Modifier.width(20.dp).height((3 + 73 * distances[i] / peak).dp)
                                .background(when {
                                    active -> colors.onSurface
                                    distances[i] == 0.0 -> colors.outlineVariant
                                    selected != null -> Coral.copy(alpha=.38f)
                                    else -> Coral
                                },CircleShape))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(day, style=MaterialTheme.typography.labelSmall, fontWeight=if(active) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                listOf("Trips" to trips.size.toString(), "Time" to (trips.sumOf { it.durationMinutes }.toString()+" min"),
                    "Top speed" to (trips.maxOfOrNull { it.peakSpeedKmh }?.let { "$it km/h" } ?: "—")).forEach { (label,value) ->
                    Column {
                        Text(value,style=MaterialTheme.typography.titleMedium)
                        Text(label,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    }
                }
            }
            HorizontalDivider(color=colors.outlineVariant)
        }
        if (trips.isEmpty()) {
            Text(if(selected!=null) "No trips on this day" else if (week==1) "No saved trips last week" else "No saved trips this week",style=MaterialTheme.typography.titleMedium)
            Text(if(selected!=null) "Tap the selected day again to see the whole week."
                else if (week==1) "This report includes only rides saved on this phone."
                else if (liveActive) "Completed rides will appear here with distance, time and top speed."
                else "Turn on location sharing to record rides on this phone.",style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
        } else {
            Text("Trips saved on this phone",style=MaterialTheme.typography.titleMedium)
            trips.forEach { trip -> key(trip.id) { AutoTripHistoryCard(trip) } }
        }
    }

    // 3. Show late-arrival alerts ONLY when someone is actually overdue (learning stays silent!).
    LateArrivalsCard(m.lateArrivalAlerts, m.family?.people.orEmpty())

    // 4. Compact Crash detection status card (runs automatically when travelling).
    if (!rideActive) {
        val rs = RideGuard.ui
        val statusLabel = if (rs.active) "Active" else "On"
        val statusColor = if (rs.active) wfColors.statusLive else Coral
        ModernCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenRideCheck),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .background(statusColor.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Iconsax.Outline.Car, null, Modifier.size(24.dp), tint = statusColor)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Crash detection", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                        Surface(shape = CircleShape, color = statusColor.copy(alpha = 0.14f)) {
                            Text(
                                statusLabel,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor,
                            )
                        }
                    }
                    Text(
                        if (rs.active) "Monitoring this trip · Peak ${rs.peak} km/h"
                        else "Turns on automatically when you travel",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // Legacy active timer banner shown ONLY if an old timer is still running.
    val active = journey
    if (active != null && (active.state == JourneyState.ACTIVE || active.state == JourneyState.OVERDUE)) {
        val isOverdue = active.state == JourneyState.OVERDUE
        val warning = wfColors.statusWarning
        ModernCard(border = BorderStroke(1.5.dp, if (isOverdue) warning else colors.primary)) {
            Text(
                if (isOverdue) "Arrival not confirmed by ${timeFmt.format(active.deadlineAt)}"
                else "Timer to ${active.destinationLabel}",
                style = MaterialTheme.typography.titleMedium,
                color = if (isOverdue) warning else colors.onSurface,
            )
            Text(
                "${active.modeLabel} · Started ${timeFmt.format(active.startedAt)} · Expected by ${timeFmt.format(active.deadlineAt)}",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val done = active.copy(state = JourneyState.ARRIVED)
                        journey = done
                        JourneyStore.save(context, done)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                ) { Text("Arrived", style = MaterialTheme.typography.labelLarge) }
                OutlinedButton(
                    onClick = {
                        val cancelled = active.copy(state = JourneyState.CANCELLED)
                        journey = cancelled
                        JourneyStore.save(context, cancelled)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Cancel", color = colors.error) }
            }
        }
    }


}

@Composable
private fun TripSummaryTile(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(value, style = MaterialTheme.typography.titleSmall)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LiveAutoTripCard(trip: AutoTrip, onEnd: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val startLabel = trip.startPlace ?: timeFmt.format(Instant.ofEpochMilli(trip.startedAt))
    ModernCard(
        containerColor = wfColors.cardSurface,
        border = BorderStroke(1.5.dp, Coral),
        shadowElevation = 3.dp,
    ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(wfColors.statusLive, CircleShape)
                )
                Spacer(Modifier.width(8.dp))
                Text("Trip in progress · ${trip.mode}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Surface(
                    shape = CircleShape,
                    color = Coral.copy(alpha = 0.16f),
                ) {
                    Text(
                        "${trip.currentSpeedKmh} km/h",
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurface,
                    )
                }
            }
            Text(
                "From $startLabel",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            TripRouteSparkline(
                points = trip.points,
                active = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(78.dp)
                    .background(colors.surfaceContainerLow, RoundedCornerShape(16.dp)),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TripSummaryTile(formatDistance(trip.distanceMeters), "Distance", Modifier.weight(1f))
                TripSummaryTile("${trip.durationMinutes} min", "Time", Modifier.weight(1f))
                TripSummaryTile("${trip.peakSpeedKmh} km/h", "Top speed", Modifier.weight(1f))
            }
            OutlinedButton(
                onClick = onEnd,
                modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                shape = CircleShape,
            ) {
                Text("End trip", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            }
    }
}

@Composable
private fun AutoTripHistoryCard(trip: AutoTrip) {
    val colors = MaterialTheme.colorScheme
    val routeTitle = when {
        trip.startPlace != null && trip.endPlace != null -> "${trip.startPlace} → ${trip.endPlace}"
        trip.startPlace != null -> "From ${trip.startPlace}"
        trip.endPlace != null -> "To ${trip.endPlace}"
        else -> "${trip.mode} trip"
    }
    ModernCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TripRouteSparkline(
                points = trip.points,
                active = false,
                modifier = Modifier
                    .size(width = 76.dp, height = 58.dp)
                    .background(colors.surfaceContainerLow, RoundedCornerShape(14.dp)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(routeTitle, style = MaterialTheme.typography.titleSmall)
                Text(
                    tripDateFmt.format(Instant.ofEpochMilli(trip.startedAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    "${trip.mode} · ${formatDistance(trip.distanceMeters)} · ${trip.durationMinutes} min · Top ${trip.peakSpeedKmh} km/h",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TripRouteSparkline(
    points: List<Pair<Double, Double>>,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val lineColor = Coral
    val startColor = MaterialTheme.colorScheme.onSurfaceVariant
    val endColor = if (active) WithFamTheme.colors.statusLive else MaterialTheme.colorScheme.onSurface
    Canvas(modifier = modifier.padding(10.dp)) {
        if (points.size < 2) {
            drawCircle(endColor, 5.dp.toPx(), center)
            return@Canvas
        }
        val minLat = points.minOf { it.first }
        val maxLat = points.maxOf { it.first }
        val minLon = points.minOf { it.second }
        val maxLon = points.maxOf { it.second }
        val latSpan = max(maxLat - minLat, 0.0004)
        val lonSpan = max(maxLon - minLon, 0.0004)
        val pad = 4.dp.toPx()
        val usableW = (size.width - pad * 2).coerceAtLeast(1f)
        val usableH = (size.height - pad * 2).coerceAtLeast(1f)

        fun toOffset(pt: Pair<Double, Double>): Offset {
            val x = pad + ((pt.second - minLon) / lonSpan).toFloat() * usableW
            val y = pad + (1f - ((pt.first - minLat) / latSpan).toFloat()) * usableH
            return Offset(x, y)
        }

        val path = Path()
        val start = toOffset(points.first())
        path.moveTo(start.x, start.y)
        for (i in 1 until points.size) {
            val p = toOffset(points[i])
            path.lineTo(p.x, p.y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawCircle(startColor, 3.5.dp.toPx(), start)
        drawCircle(endColor, 5.dp.toPx(), toOffset(points.last()))
    }
}


internal fun reportDays(today: java.time.LocalDate, weeksAgo: Int): List<java.time.LocalDate> {
    val monday = today.minusDays(today.dayOfWeek.value - 1L + 7L * weeksAgo)
    return (0..6).map { monday.plusDays(it.toLong()) }
}

internal fun reportTrips(trips: List<AutoTrip>, days: List<java.time.LocalDate>, zone: java.time.ZoneId): List<List<AutoTrip>> {
    val grouped = trips.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
    return days.map { grouped[it].orEmpty() }
}
