package app.withfam.mobile

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.ArrowDown2
import io.github.rabehx.iconsax.outline.ArrowLeft2
import io.github.rabehx.iconsax.outline.ArrowUp2
import io.github.rabehx.iconsax.outline.Car
import io.github.rabehx.iconsax.outline.Clock
import io.github.rabehx.iconsax.outline.Danger
import io.github.rabehx.iconsax.outline.Flash
import io.github.rabehx.iconsax.outline.Mobile
import io.github.rabehx.iconsax.outline.Routing
import io.github.rabehx.iconsax.outline.Speedometer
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

/**
 * Unified trip item for both your local on-device [AutoTrip] records (with route sparkline)
 * and shared `TRIP_END` summaries published by family members in your circle.
 */
data class MemberTripRecord(
    val id: String,
    val subjectUid: String,
    val title: String,
    val timestampMillis: Long,
    val distanceMeters: Double = 0.0,
    val durationMinutes: Int = 0,
    val avgSpeedKmh: Int = 0,
    val peakSpeedKmh: Int = 0,
    val modeLabel: String? = null,
    val localTrip: AutoTrip? = null,
    val rawSummary: String? = null,
)

private val tripDistRegex = Regex("""(\d+(?:\.\d+)?)\s*(km|m)\b""", RegexOption.IGNORE_CASE)
private val tripDurRegex = Regex("""(\d+)\s*min\b""", RegexOption.IGNORE_CASE)
private val tripAvgRegex = Regex("""Avg\s+(\d+)\s*km/h""", RegexOption.IGNORE_CASE)
private val tripTopRegex = Regex("""Top\s+(\d+)\s*km/h""", RegexOption.IGNORE_CASE)

internal fun AutoTrip.toMemberTrip(uid: String): MemberTripRecord {
    val title = when {
        startPlace != null && endPlace != null -> "$startPlace → $endPlace"
        startPlace != null -> "From $startPlace"
        endPlace != null -> "To $endPlace"
        else -> "$mode trip"
    }
    return MemberTripRecord(
        id = id,
        subjectUid = uid,
        title = title,
        timestampMillis = startedAt,
        distanceMeters = distanceMeters,
        durationMinutes = durationMinutes,
        avgSpeedKmh = avgSpeedKmh,
        peakSpeedKmh = peakSpeedKmh,
        modeLabel = mode,
        localTrip = this,
    )
}

/**
 * Parses a circle `TRIP_END` event produced by `LiveLocationService.publishCompletedTrip`:
 * e.g. `"Home → Office: 6.1 km in 28 min · Avg 13 km/h · Top 42 km/h"`.
 */
internal fun parseCircleTripEvent(event: CircleEvent): MemberTripRecord? {
    if (event.type != "TRIP_END") return null
    val raw = event.placeLabel.trim()
    val colonIdx = raw.indexOf(':')
    val title = if (colonIdx > 0) raw.substring(0, colonIdx).trim() else "Trip"
    val stats = if (colonIdx > 0) raw.substring(colonIdx + 1) else raw
    val distMatch = tripDistRegex.find(stats)
    val distanceMeters = distMatch?.let { m ->
        val value = m.groupValues[1].toDoubleOrNull() ?: 0.0
        if (m.groupValues[2].equals("km", ignoreCase = true)) value * 1000.0 else value
    } ?: 0.0
    val durationMinutes = tripDurRegex.find(stats)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val avgSpeedKmh = tripAvgRegex.find(stats)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val peakSpeedKmh = tripTopRegex.find(stats)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    return MemberTripRecord(
        id = event.eventId,
        subjectUid = event.subject,
        title = title.ifBlank { "Trip" },
        timestampMillis = event.observedAt.toEpochMilli(),
        distanceMeters = distanceMeters,
        durationMinutes = durationMinutes,
        avgSpeedKmh = avgSpeedKmh,
        peakSpeedKmh = peakSpeedKmh,
        rawSummary = raw.ifBlank { null },
    )
}

private fun memberTripsForWeek(
    records: List<MemberTripRecord>,
    today: java.time.LocalDate,
    weeksAgo: Int,
    zone: java.time.ZoneId,
): List<MemberTripRecord> {
    val days = reportDays(today, weeksAgo).toSet()
    return records.filter {
        Instant.ofEpochMilli(it.timestampMillis).atZone(zone).toLocalDate() in days
    }.sortedByDescending { it.timestampMillis }
}

private fun isWithinLast30Days(timestampMillis: Long, nowMillis: Long): Boolean =
    timestampMillis >= nowMillis - TRIP_RETENTION_MILLIS

private fun last30Days(today: java.time.LocalDate): List<java.time.LocalDate> =
    (29L downTo 0L).map { today.minusDays(it) }

private fun liveMovementForPin(pin: Pin?, now: Instant): String? {
    if (pin == null) return null
    val ageSec = (now.epochSecond - pin.time.epochSecond)
    if (ageSec !in 0..120) return null
    val speedKmh = cleanSpeedKmh(pin.speed, pin.accuracy.toFloat())
    val mode = pin.travelLabel(ageSec)?.takeUnless { it == Travel.STILL.badge || (speedKmh == 0 && it in setOf(Travel.WALK.badge, Travel.MOVING.badge)) }
    return when {
        speedKmh >= 8 -> listOfNotNull(mode ?: Travel.RIDE.badge, "$speedKmh km/h").joinToString(" · ")
        mode != null && mode !in setOf(Travel.WALK.badge, Travel.STILL.badge) && speedKmh > 0 -> "$mode · $speedKmh km/h"
        else -> null
    }
}

@Composable
fun JourneysScreen(
    m: FamilyModel,
    onOpenFamily: () -> Unit = {},
    onRideSettings: () -> Unit = {},
    onOpenRideCheck: () -> Unit = {},
    onOpenMemberTrips: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    var journey by remember { mutableStateOf(JourneyStore.load(context)) }
    var now by remember { mutableStateOf(Instant.now()) }
    val currentTrip = LiveLocationService.currentTrip
    val nowMillis = now.toEpochMilli()
    val savedTrips = remember(context) { AutoTripStore.load(context) }
    val myLocalTrips = remember(LiveLocationService.recentTrips, savedTrips, nowMillis) {
        pruneTripsOlderThan30Days(LiveLocationService.recentTrips.ifEmpty { savedTrips }, nowMillis)
    }
    val myUid = m.currentUid ?: "self"
    val myRecords = remember(myLocalTrips, myUid) { myLocalTrips.map { it.toMemberTrip(myUid) } }
    val sharedTripsByMember = remember(m.events, nowMillis) {
        m.events
            .mapNotNull(::parseCircleTripEvent)
            .filter { isWithinLast30Days(it.timestampMillis, nowMillis) }
            .groupBy { it.subjectUid }
    }
    val peers = m.family?.people.orEmpty()
    val zone = java.time.ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    val pinsById = remember(m.pins) { m.pins.associateBy { it.subject } }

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

    // 2. Automatic live trip card when riding/driving (starts & ends automatically).
    if (currentTrip != null) {
        LiveAutoTripCard(trip = currentTrip)
    }

    // 3. Show late-arrival alerts ONLY when someone is actually overdue (learning stays silent!).
    LateArrivalsCard(m.lateArrivalAlerts, peers, m.pins, m.places)

    // Period selector: 0 = This week, 1 = Last week, 2 = 30 days
    var period by rememberSaveable { mutableStateOf(0) }
    var selectedHabit by remember { mutableStateOf<DrivingHabit?>(null) }

    val selfPerson = Person(
        id = "self",
        name = m.name?.takeIf { it.isNotBlank() } ?: "You",
        sharesLocation = LiveLocationService.active.isNotEmpty(),
        photo = m.family?.photo,
    )
    val myLiveLabel = currentTrip?.let { trip -> "${trip.mode} · ${trip.currentSpeedKmh} km/h" }
    val savedHabits = remember(context) { DrivingHabitStore.load(context) }
    val myHabitEvents = remember(LiveLocationService.recentHabits, savedHabits) {
        LiveLocationService.recentHabits.ifEmpty { savedHabits }
    }

    val periodDays = remember(today, period) {
        if (period == 2) last30Days(today).toSet() else reportDays(today, period).toSet()
    }
    val prevPeriodDays = remember(today, period) {
        if (period == 2) emptySet() else reportDays(today, period + 1).toSet()
    }
    val periodLabel = when (period) {
        1 -> "last week"
        2 -> "in 30 days"
        else -> "this week"
    }
    val reportTitle = when (period) {
        1 -> "Last Week’s Road Report"
        2 -> "30-Day Road Report"
        else -> "Weekly Road Report"
    }

    fun recordsForPeriod(records: List<MemberTripRecord>, daysSet: Set<java.time.LocalDate>): List<MemberTripRecord> =
        records.filter {
            Instant.ofEpochMilli(it.timestampMillis).atZone(zone).toLocalDate() in daysSet
        }.sortedByDescending { it.timestampMillis }

    val myPeriodTrips = remember(myRecords, periodDays, zone) { recordsForPeriod(myRecords, periodDays) }
    val myPrevTrips = remember(myRecords, prevPeriodDays, zone) { recordsForPeriod(myRecords, prevPeriodDays) }
    val peerPeriodTrips = remember(peers, sharedTripsByMember, periodDays, zone) {
        peers.associate { p -> p.id to recordsForPeriod(sharedTripsByMember[p.id].orEmpty(), periodDays) }
    }
    val allPeriodTrips = remember(myPeriodTrips, peerPeriodTrips) {
        myPeriodTrips + peerPeriodTrips.values.flatten()
    }

    // Circle habit counts + trend vs previous week (for your phone's sensors + circle overspeeding).
    val currentHabits = remember(myHabitEvents, allPeriodTrips, periodDays, zone) {
        val raw = aggregateHabitCounts(myHabitEvents, periodDays, zone)
        val circleOverspeed = allPeriodTrips.count { it.peakSpeedKmh >= 60 }
        if (raw.overspeeding >= circleOverspeed) raw else raw.copy(overspeeding = circleOverspeed)
    }
    val prevHabits = remember(myHabitEvents, myPrevTrips, prevPeriodDays, zone) {
        val raw = aggregateHabitCounts(myHabitEvents, prevPeriodDays, zone)
        val fromTrips = myPrevTrips.count { it.peakSpeedKmh >= 60 }
        if (raw.overspeeding >= fromTrips) raw else raw.copy(overspeeding = fromTrips)
    }

    // 4. Period selector pills (This week | Last week | 30 days)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf("This week", "Last week", "30 days").forEachIndexed { idx, label ->
            val active = period == idx
            Surface(
                onClick = { period = idx },
                shape = CircleShape,
                color = if (active) Ink else colors.surfaceContainerLow,
                border = if (active) null else BorderStroke(1.dp, wfColors.glassBorder),
            ) {
                Text(
                    label,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (active) Color.White else colors.onSurface,
                    maxLines = 1,
                )
            }
        }
    }

    // 5. Bold report heading
    Text(
        reportTitle,
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.ExtraBold,
        color = colors.onSurface,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )

    // 6. Single horizontal row of 4 compact icon-only habit pills with count + trend arrow.
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DrivingHabit.entries.forEach { habit ->
            val tint = habitTint(habit)
            val count = currentHabits.get(habit)
            val prevCount = prevHabits.get(habit)
            val trendGlyph = when {
                period == 2 || count == prevCount -> "→"
                count < prevCount -> "↘"
                else -> "↗"
            }
            val trendColor = when {
                period == 2 || count == prevCount -> colors.onSurfaceVariant
                count < prevCount -> wfColors.statusLive
                else -> colors.error
            }
            Surface(
                onClick = { selectedHabit = habit },
                modifier = Modifier.weight(1f),
                shape = CircleShape,
                color = wfColors.cardSurface,
                border = BorderStroke(1.dp, wfColors.glassBorder),
                shadowElevation = 2.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier.size(26.dp).background(tint.copy(alpha = 0.16f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        HabitIcon(habit, tint, 14.dp)
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(
                        count.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        trendGlyph,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = trendColor,
                    )
                }
            }
        }
    }

    // 7. Side-by-side compact summary cards: Top speed (with rider photo) + Rides & Total km.
    val fastestRecord = allPeriodTrips.maxByOrNull { it.peakSpeedKmh }?.takeIf { it.peakSpeedKmh > 0 }
    val fastestPerson = fastestRecord?.let { rec ->
        if (rec.subjectUid == myUid || rec.subjectUid == "self") selfPerson
        else peers.firstOrNull { it.id == rec.subjectUid }
    } ?: selfPerson
    val fastestColor = if (fastestPerson.id == "self") Color(0xFF46273F) else memberAvatarColor(fastestPerson.id)
    val totalRides = allPeriodTrips.size
    val totalKm = allPeriodTrips.sumOf { it.distanceMeters }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(22.dp),
            color = wfColors.cardSurface,
            border = BorderStroke(1.dp, wfColors.glassBorder),
            shadowElevation = 2.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Avatar(fastestPerson, fastestColor, 40.dp)
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        "Top speed",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Text(
                        fastestRecord?.let { "${it.peakSpeedKmh} km/h" } ?: "—",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(22.dp),
            color = wfColors.cardSurface,
            border = BorderStroke(1.dp, wfColors.glassBorder),
            shadowElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Rides", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Text(totalRides.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = colors.onSurface)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Total km", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Text(
                        if (totalKm >= 1000.0) String.format(Locale.US, "%.1f", totalKm / 1000.0)
                        else if (totalKm > 0.0) String.format(Locale.US, "%.1f", totalKm / 1000.0)
                        else "0",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.onSurface,
                    )
                }
            }
        }
    }

    // 8. Individual member cards (clean white cards, avatar + name + rides/km + alert pill).
    val myAlertCount = currentHabits.overspeeding + currentHabits.phoneOnRoad + currentHabits.quickPickup + currentHabits.suddenBrake
    val myLiveAnim = currentTrip?.let { travelAnimationResForBadge(it.mode) }
    DrivingMemberCard(
        person = selfPerson,
        displayName = "You",
        avatarColor = Color(0xFF46273F),
        liveStatus = myLiveLabel,
        liveAnimRes = myLiveAnim,
        trips = myPeriodTrips,
        alertCount = myAlertCount,
        onClick = { onOpenMemberTrips("self") },
    )
    peers.forEach { person ->
        val pTrips = peerPeriodTrips[person.id].orEmpty()
        val pAlerts = pTrips.count { it.peakSpeedKmh >= 60 }
        val pPin = pinsById[person.id]
        val pLive = liveMovementForPin(pPin, now)
        val pAnim = if (pLive != null) travelAnimationRes(pPin?.travel ?: Travel.estimate(pPin?.speed)) else null
        DrivingMemberCard(
            person = person,
            displayName = person.name.ifBlank { "Family member" },
            avatarColor = memberAvatarColor(person.id),
            liveStatus = pLive,
            liveAnimRes = pAnim,
            trips = pTrips,
            alertCount = pAlerts,
            onClick = { onOpenMemberTrips(person.id) },
        )
    }

    selectedHabit?.let { habit ->
        HabitMeaningBottomSheet(
            habit = habit,
            count = currentHabits.get(habit),
            periodLabel = periodLabel,
            isSelf = true,
            onDismiss = { selectedHabit = null },
        )
    }

    // 5. Compact Crash detection status card (runs automatically when travelling).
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
                        .background(statusColor.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(painterResource(R.drawable.ic3d_shield), null, Modifier.size(32.dp))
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

private fun memberAvatarColor(id: String): Color {
    val palette = listOf(Color(0xFF007B83), Color(0xFF6B3FA0), Color(0xFFBF4E30), Color(0xFF3E5C76), Color(0xFF46273F))
    return palette[(id.hashCode() and Int.MAX_VALUE) % palette.size]
}

@Composable
private fun DrivingMemberCard(
    person: Person,
    displayName: String,
    avatarColor: Color,
    liveStatus: String?,
    liveAnimRes: Int? = null,
    trips: List<MemberTripRecord>,
    alertCount: Int,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val totalDistance = trips.sumOf { it.distanceMeters }
    val subtitle = when {
        liveStatus != null -> liveStatus
        trips.isNotEmpty() -> "${trips.size} ${if (trips.size == 1) "ride" else "rides"} · ${formatDistance(totalDistance)}"
        else -> "No rides yet"
    }
    val alertTint = if (alertCount > 0) Coral else colors.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = wfColors.cardSurface,
        border = BorderStroke(1.dp, wfColors.glassBorder),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box {
                Avatar(person, avatarColor, 54.dp)
                if (liveStatus != null) {
                    Box(
                        Modifier
                            .size(14.dp)
                            .align(Alignment.BottomEnd)
                            .background(colors.surface, CircleShape)
                            .padding(2.dp)
                            .background(wfColors.statusLive, CircleShape),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (liveStatus != null) wfColors.statusLive else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = CircleShape,
                    color = if (alertCount > 0) Coral.copy(alpha = 0.14f) else colors.surfaceContainerLow,
                ) {
                    Text(
                        "$alertCount ${if (alertCount == 1) "alert" else "alerts"}",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = alertTint,
                    )
                }
            }
            if (liveStatus != null && liveAnimRes != null) {
                Surface(
                    shape = CircleShape,
                    color = wfColors.statusLive.copy(alpha = 0.12f),
                ) {
                    TravelModeStaticIcon(
                        drawableRes = liveAnimRes,
                        modifier = Modifier.padding(4.dp),
                        size = 38.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun DrivingMemberRow(
    person: Person,
    displayName: String,
    avatarColor: Color,
    liveStatus: String?,
    weekTrips: List<MemberTripRecord>,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val totalDistance = weekTrips.sumOf { it.distanceMeters }
    val subtitle = when {
        liveStatus != null -> liveStatus
        weekTrips.isNotEmpty() -> "Active this week"
        else -> "No rides yet"
    }
    val distanceLabel = when {
        totalDistance >= 1000.0 -> String.format(Locale.US, "%.1f km", totalDistance / 1000.0)
        totalDistance > 0.0 -> "${totalDistance.toInt()} m"
        else -> "0 km"
    }
    val ridesLabel = "${weekTrips.size} ${if (weekTrips.size == 1) "ride" else "rides"}"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box {
            Avatar(person, avatarColor, 48.dp)
            if (liveStatus != null) {
                Box(
                    Modifier
                        .size(13.dp)
                        .align(Alignment.BottomEnd)
                        .background(colors.surface, CircleShape)
                        .padding(2.dp)
                        .background(wfColors.statusLive, CircleShape),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (liveStatus != null) wfColors.statusLive else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (liveStatus != null) {
            Surface(shape = CircleShape, color = wfColors.statusLive.copy(alpha = 0.14f)) {
                Text(
                    "Live",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = wfColors.statusLive,
                )
            }
        } else {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    distanceLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (weekTrips.isNotEmpty()) colors.onSurface else colors.onSurfaceVariant,
                )
                Text(
                    ridesLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

private fun habitTint(habit: DrivingHabit): Color = when (habit) {
    DrivingHabit.OVERSPEEDING -> Color(0xFFE11D48)
    DrivingHabit.PHONE_ON_ROAD -> Color(0xFF0284C7)
    DrivingHabit.QUICK_PICKUP -> Color(0xFFD97706)
    DrivingHabit.SUDDEN_BRAKE -> Color(0xFF7C3AED)
}

@Composable
private fun HabitIcon(habit: DrivingHabit, tint: Color, size: androidx.compose.ui.unit.Dp) {
    val icon = when (habit) {
        DrivingHabit.OVERSPEEDING -> Iconsax.Outline.Speedometer
        DrivingHabit.PHONE_ON_ROAD -> Iconsax.Outline.Mobile
        DrivingHabit.QUICK_PICKUP -> Iconsax.Outline.Flash
        DrivingHabit.SUDDEN_BRAKE -> Iconsax.Outline.Danger
    }
    Icon(icon, null, Modifier.size(size), tint = tint)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoadHabitsCard(
    title: String,
    subtitle: String,
    counts: HabitCounts,
    showLocalOnlyCounts: Boolean,
    onTapHabit: (DrivingHabit) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ModernCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DrivingHabit.entries.forEach { habit ->
                val tint = habitTint(habit)
                val countValue = if (showLocalOnlyCounts || habit == DrivingHabit.OVERSPEEDING) {
                    counts.get(habit).toString()
                } else {
                    "—"
                }
                Surface(
                    onClick = { onTapHabit(habit) },
                    shape = CircleShape,
                    color = tint.copy(alpha = if (WithFamTheme.isDark) 0.16f else 0.10f),
                    border = BorderStroke(1.dp, tint.copy(alpha = 0.22f)),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 5.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .background(tint.copy(alpha = 0.18f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            HabitIcon(habit, tint, 13.dp)
                        }
                        Text(
                            habit.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                        )
                        Surface(
                            shape = CircleShape,
                            color = colors.surface.copy(alpha = if (WithFamTheme.isDark) 0.65f else 0.92f),
                        ) {
                            Text(
                                countValue,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = tint,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HabitMeaningBottomSheet(
    habit: DrivingHabit,
    count: Int?,
    periodLabel: String,
    isSelf: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = habitTint(habit)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier.size(48.dp).background(tint.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    HabitIcon(habit, tint, 24.dp)
                }
                Column(Modifier.weight(1f)) {
                    Text(habit.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = colors.onSurface)
                    Text(
                        if (count != null) "$count ${if (count == 1) "time" else "times"} $periodLabel"
                        else "Private on rider’s phone",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (count != null && count > 0) tint else colors.onSurfaceVariant,
                        fontWeight = if (count != null && count > 0) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.surfaceContainerLow,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("What this means", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    Text(habit.meaning, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = tint.copy(alpha = 0.08f),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Safe road tip", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = tint)
                    Text(habit.safeTip, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                }
            }
            if (!isSelf && habit != DrivingHabit.OVERSPEEDING) {
                Text(
                    "For privacy, detailed sensor and screen checks stay only on the rider’s own phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
            ) {
                Text("Got it", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun MemberTripsScreen(
    m: FamilyModel,
    memberId: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val isSelf = memberId == "self" || memberId == m.currentUid
    val person = if (isSelf) {
        Person(
            id = "self",
            name = m.name?.takeIf { it.isNotBlank() } ?: "You",
            sharesLocation = LiveLocationService.active.isNotEmpty(),
            photo = m.family?.photo,
        )
    } else {
        m.family?.people?.firstOrNull { it.id == memberId }
    }
    val displayName = if (isSelf) "Your trips" else "${person?.name?.ifBlank { "Family member" } ?: "Member"}’s trips"
    val avatarColor = if (isSelf) Color(0xFF46273F) else memberAvatarColor(memberId)
    val savedTrips = remember(context) { AutoTripStore.load(context) }
    val nowInstant = remember { Instant.now() }
    val nowMillis = nowInstant.toEpochMilli()
    val myLocalTrips = remember(LiveLocationService.recentTrips, savedTrips, nowMillis) {
        pruneTripsOlderThan30Days(LiveLocationService.recentTrips.ifEmpty { savedTrips }, nowMillis)
    }
    val currentTrip = if (isSelf) LiveLocationService.currentTrip else null
    val allRecords = remember(isSelf, memberId, myLocalTrips, m.events, m.currentUid, nowMillis) {
        if (isSelf) myLocalTrips.map { it.toMemberTrip(m.currentUid ?: "self") }
        else m.events
            .mapNotNull(::parseCircleTripEvent)
            .filter { it.subjectUid == memberId && isWithinLast30Days(it.timestampMillis, nowMillis) }
    }
    val liveStatus = if (isSelf) {
        currentTrip?.let { "${it.mode} · ${it.currentSpeedKmh} km/h" }
    } else {
        liveMovementForPin(m.pins.firstOrNull { it.subject == memberId }, nowInstant)
    }

    // 0 = This week, 1 = Last week, 2 = 30 days
    var period by rememberSaveable(memberId) { mutableStateOf(0) }
    var selected by rememberSaveable(memberId, period) { mutableStateOf<Int?>(null) }
    var openTripId by rememberSaveable(memberId) { mutableStateOf<String?>(null) }
    var selectedHabit by remember { mutableStateOf<DrivingHabit?>(null) }
    val zone = java.time.ZoneId.systemDefault()
    val today = nowInstant.atZone(zone).toLocalDate()
    val days = remember(today, period) {
        if (period == 2) last30Days(today) else reportDays(today, period)
    }
    val daysSet = remember(days, selected) { selected?.let { setOf(days[it]) } ?: days.toSet() }
    val grouped = remember(allRecords, days, zone) {
        val byDay = allRecords.groupBy { Instant.ofEpochMilli(it.timestampMillis).atZone(zone).toLocalDate() }
        days.map { byDay[it].orEmpty() }
    }
    val distances = grouped.map { list -> list.sumOf { it.distanceMeters } }
    val peak = distances.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
    val trips = (selected?.let { grouped[it] } ?: grouped.flatten()).sortedByDescending { it.timestampMillis }
    val savedHabits = remember(context) { DrivingHabitStore.load(context) }
    val memberHabitCounts = remember(isSelf, LiveLocationService.recentHabits, savedHabits, trips, daysSet, zone) {
        val tripOverspeed = trips.count { it.peakSpeedKmh >= 60 }
        if (isSelf) {
            val raw = aggregateHabitCounts(LiveLocationService.recentHabits.ifEmpty { savedHabits }, daysSet, zone)
            if (raw.overspeeding >= tripOverspeed) raw else raw.copy(overspeeding = tripOverspeed)
        } else {
            HabitCounts(overspeeding = tripOverspeed)
        }
    }
    val periodLabel = when {
        selected != null -> "on ${days[selected!!].format(DateTimeFormatter.ofPattern("d MMM"))}"
        period == 2 -> "in the last 30 days"
        period == 1 -> "last week"
        else -> "this week"
    }
    val fmt = DateTimeFormatter.ofPattern("d MMM")
    val liveActive = LiveLocationService.active.isNotEmpty()
    val isCompactBars = period == 2

    val openedTrip = openTripId?.let { id -> allRecords.firstOrNull { it.id == id } }
    if (openedTrip != null) {
        TripDetailScreen(
            trip = openedTrip,
            riderName = if (isSelf) "Your trip" else (person?.name?.ifBlank { "Family member" } ?: "Member"),
            places = m.places,
            onClose = { openTripId = null },
        )
        return
    }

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
            // Apple-style clean navigation bar (no duplicate avatar).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onClose,
                    modifier = Modifier.size(38.dp),
                    shape = CircleShape,
                    color = colors.surfaceContainerLow,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Iconsax.Outline.ArrowLeft2, "Back", Modifier.size(20.dp), tint = colors.onSurface)
                    }
                }
                Text(
                    displayName,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(38.dp))
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (currentTrip != null) {
                    LiveAutoTripCard(trip = currentTrip)
                }

                // Segmented period switcher.
                CircleTabs(listOf("This week", "Last week", "30 days"), period) { period = it }

                // Frameless Apple Health-style hero metric header (zero heavy card box!).
                val fastestTrip = trips.maxByOrNull { it.peakSpeedKmh }?.takeIf { it.peakSpeedKmh > 0 }
                val totalKm = trips.sumOf { it.distanceMeters }
                val totalMin = trips.sumOf { it.durationMinutes }
                val rangeLabel = selected?.let { days[it].format(fmt) } ?: "${days.first().format(fmt)} – ${days.last().format(fmt)}"
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box {
                        if (person != null) Avatar(person, avatarColor, 54.dp)
                        if (liveStatus != null) {
                            Box(
                                Modifier
                                    .size(14.dp)
                                    .align(Alignment.BottomEnd)
                                    .background(colors.surface, CircleShape)
                                    .padding(2.dp)
                                    .background(wfColors.statusLive, CircleShape),
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (totalKm >= 1000.0) String.format(Locale.US, "%.1f km", totalKm / 1000.0)
                            else if (totalKm > 0.0) "${totalKm.toInt()} m"
                            else "0 km",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.onSurface,
                        )
                        val metaLine = if (liveStatus != null) liveStatus
                        else if (trips.isNotEmpty()) "${trips.size} ${if (trips.size == 1) "ride" else "rides"} · $totalMin min · $rangeLabel"
                        else "No rides · $rangeLabel"
                        Text(
                            metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (liveStatus != null) wfColors.statusLive else colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = Coral.copy(alpha = if (WithFamTheme.isDark) 0.20f else 0.12f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Iconsax.Outline.Speedometer, null, Modifier.size(15.dp), tint = Coral)
                            Text(
                                fastestTrip?.let { "${it.peakSpeedKmh}" } ?: "—",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = colors.onSurface,
                            )
                        }
                    }
                }

                // Floating single-row Road habits pills directly on the canvas (no bulky card!).
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Road habits",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            "Tap to learn",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DrivingHabit.entries.forEach { habit ->
                            val tint = habitTint(habit)
                            val value = if (isSelf || habit == DrivingHabit.OVERSPEEDING) {
                                memberHabitCounts.get(habit).toString()
                            } else "—"
                            Surface(
                                onClick = { selectedHabit = habit },
                                modifier = Modifier.weight(1f),
                                shape = CircleShape,
                                color = wfColors.cardSurface,
                                shadowElevation = 1.5.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Box(
                                        modifier = Modifier.size(26.dp).background(tint.copy(alpha = 0.14f), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        HabitIcon(habit, tint, 14.dp)
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        value,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }

                selectedHabit?.let { habit ->
                    HabitMeaningBottomSheet(
                        habit = habit,
                        count = if (isSelf || habit == DrivingHabit.OVERSPEEDING) memberHabitCounts.get(habit) else null,
                        periodLabel = periodLabel,
                        isSelf = isSelf,
                        onDismiss = { selectedHabit = null },
                    )
                }

                // Minimal borderless Apple Health chart surface.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = wfColors.cardSurface,
                    shadowElevation = 1.dp,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Distance",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            Text(
                                if (selected != null) "Tap bar to reset" else "Tap a bar to filter",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        if (grouped.any { it.isNotEmpty() }) {
                            if (isCompactBars) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(76.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    days.forEachIndexed { i, date ->
                                        val active = selected == i
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .clickable(enabled = date <= today) {
                                                    selected = if (active) null else i
                                                },
                                            contentAlignment = Alignment.BottomCenter,
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .height((4 + 70 * distances[i] / peak).dp)
                                                    .background(
                                                        when {
                                                            active -> colors.onSurface
                                                            distances[i] == 0.0 -> colors.outlineVariant.copy(alpha = 0.5f)
                                                            selected != null -> Coral.copy(alpha = 0.35f)
                                                            else -> Coral
                                                        },
                                                        CircleShape,
                                                    ),
                                            )
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(days.first().format(fmt), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                    Text("Today", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                }
                            } else {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    days.forEachIndexed { i, date ->
                                        val active = selected == i
                                        val day = date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())
                                        Column(
                                            Modifier
                                                .weight(1f)
                                                .clickable(enabled = date <= today, onClickLabel = "Show trips for $day") {
                                                    selected = if (active) null else i
                                                }
                                                .padding(vertical = 2.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Box(Modifier.height(78.dp), contentAlignment = Alignment.BottomCenter) {
                                                Box(
                                                    Modifier
                                                        .width(18.dp)
                                                        .height((4 + 72 * distances[i] / peak).dp)
                                                        .background(
                                                            when {
                                                                active -> colors.onSurface
                                                                distances[i] == 0.0 -> colors.outlineVariant.copy(alpha = 0.55f)
                                                                selected != null -> Coral.copy(alpha = .38f)
                                                                else -> Coral
                                                            },
                                                            CircleShape,
                                                        ),
                                                )
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                day,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (active) colors.onSurface else colors.onSurfaceVariant,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                when {
                                    selected != null -> "No rides on this day"
                                    period == 2 -> "No rides in the last 30 days"
                                    period == 1 -> "No rides last week"
                                    isSelf -> "No saved rides this week"
                                    else -> "No rides shared this week"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }

                // True iOS inset-grouped Rides list (single rounded container with aligned hairlines).
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (isSelf) "Rides" else "Shared rides",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        if (trips.isNotEmpty()) {
                            Text(
                                "${trips.size} total",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    if (trips.isEmpty()) {
                        Text(
                            when {
                                selected != null -> "Tap the selected bar again to see the full range."
                                isSelf && liveActive -> "Completed rides appear here automatically with route, distance, time and top speed."
                                isSelf -> "Turn on location sharing to record rides automatically on this phone."
                                else -> "Completed rides from ${person?.name ?: "this member"} will appear here automatically."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            color = wfColors.cardSurface,
                            shadowElevation = 1.dp,
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                trips.forEachIndexed { idx, rec ->
                                    if (idx > 0) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 104.dp, end = 16.dp),
                                            thickness = 0.6.dp,
                                            color = wfColors.glassBorder,
                                        )
                                    }
                                    key(rec.id) {
                                        GroupedTripRow(
                                            trip = rec,
                                            places = m.places,
                                            onClick = { openTripId = rec.id },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Text(
                    if (isSelf) "Last 30 days kept automatically on this phone."
                    else "Last 30 days · Detailed sensors stay on the rider’s phone.",
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun GroupedTripRow(
    trip: MemberTripRecord,
    places: List<CirclePlace>,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val local = trip.localTrip
    val (parsedStart, parsedEnd) = remember(trip.title) { parseRouteEndpoints(trip.title) }
    val startPlace = remember(parsedStart, places) {
        parsedStart?.let { label -> places.firstOrNull { it.label.equals(label, ignoreCase = true) } }
    }
    val endPlace = remember(parsedEnd, places) {
        parsedEnd?.let { label -> places.firstOrNull { it.label.equals(label, ignoreCase = true) } }
    }
    var thumbPoints by remember(trip.id, local, startPlace?.id, endPlace?.id) {
        mutableStateOf(local?.points.orEmpty())
    }
    LaunchedEffect(local, startPlace?.id, endPlace?.id) {
        if (local != null) {
            thumbPoints = local.points
            return@LaunchedEffect
        }
        val s = startPlace
        val e = endPlace
        if (s != null && e != null) {
            val estimate = fetchRouteTraffic(s.lat, s.lon, e.lat, e.lon, e.label)
            thumbPoints = estimate?.points?.takeIf { it.size >= 2 }
                ?: listOf(s.lat to s.lon, e.lat to e.lon)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (thumbPoints.size >= 2) {
            TripRouteSparkline(
                points = thumbPoints,
                active = false,
                modifier = Modifier
                    .size(width = 76.dp, height = 56.dp)
                    .background(colors.surfaceContainerLow, RoundedCornerShape(14.dp)),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(width = 76.dp, height = 56.dp)
                    .background(colors.surfaceContainerLow, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Iconsax.Outline.Routing, null, Modifier.size(22.dp), tint = Coral)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                trip.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                tripDateFmt.format(Instant.ofEpochMilli(trip.timestampMillis)),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            val meta = buildList {
                if (trip.distanceMeters > 0) add(formatDistance(trip.distanceMeters))
                if (trip.durationMinutes > 0) add("${trip.durationMinutes} min")
                if (trip.peakSpeedKmh > 0) add("Top ${trip.peakSpeedKmh}")
            }.joinToString(" · ")
            Text(
                meta.ifBlank { trip.rawSummary.orEmpty() },
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatColumn(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SharedTripHistoryCard(
    trip: MemberTripRecord,
    places: List<CirclePlace>,
    onClick: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val (parsedStart, parsedEnd) = remember(trip.title) { parseRouteEndpoints(trip.title) }
    val startPlace = remember(parsedStart, places) {
        parsedStart?.let { label -> places.firstOrNull { it.label.equals(label, ignoreCase = true) } }
    }
    val endPlace = remember(parsedEnd, places) {
        parsedEnd?.let { label -> places.firstOrNull { it.label.equals(label, ignoreCase = true) } }
    }
    var thumbPoints by remember(trip.id, startPlace?.id, endPlace?.id) {
        mutableStateOf<List<Pair<Double, Double>>>(emptyList())
    }
    LaunchedEffect(startPlace?.id, endPlace?.id) {
        val s = startPlace
        val e = endPlace
        if (s != null && e != null) {
            val estimate = fetchRouteTraffic(s.lat, s.lon, e.lat, e.lon, e.label)
            thumbPoints = estimate?.points?.takeIf { it.size >= 2 }
                ?: listOf(s.lat to s.lon, e.lat to e.lon)
        } else if (s != null) {
            thumbPoints = listOf(s.lat to s.lon)
        } else if (e != null) {
            thumbPoints = listOf(e.lat to e.lon)
        }
    }
    ModernCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (thumbPoints.size >= 2) {
                TripRouteSparkline(
                    points = thumbPoints,
                    active = false,
                    modifier = Modifier
                        .size(width = 76.dp, height = 58.dp)
                        .background(colors.surfaceContainerLow, RoundedCornerShape(14.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(width = 76.dp, height = 58.dp)
                        .background(colors.surfaceContainerLow, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Iconsax.Outline.Routing, null, Modifier.size(24.dp), tint = Coral)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(trip.title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                Text(
                    tripDateFmt.format(Instant.ofEpochMilli(trip.timestampMillis)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                val meta = buildList {
                    if (trip.distanceMeters > 0) add(formatDistance(trip.distanceMeters))
                    if (trip.durationMinutes > 0) add("${trip.durationMinutes} min")
                    if (trip.avgSpeedKmh > 0) add("Avg ${trip.avgSpeedKmh} km/h")
                    if (trip.peakSpeedKmh > 0) add("Top ${trip.peakSpeedKmh} km/h")
                }.joinToString(" · ")
                Text(
                    meta.ifBlank { trip.rawSummary.orEmpty() },
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

private fun parseRouteEndpoints(title: String): Pair<String?, String?> = when {
    title.contains("→") -> {
        val parts = title.split("→", limit = 2)
        parts[0].trim().takeIf { it.isNotEmpty() } to parts[1].trim().takeIf { it.isNotEmpty() }
    }
    title.startsWith("From ", ignoreCase = true) -> title.drop(5).trim().takeIf { it.isNotEmpty() } to null
    title.startsWith("To ", ignoreCase = true) -> null to title.drop(3).trim().takeIf { it.isNotEmpty() }
    else -> null to null
}

@Composable
internal fun TripDetailScreen(
    trip: MemberTripRecord,
    riderName: String,
    places: List<CirclePlace>,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val local = trip.localTrip
    val (parsedStart, parsedEnd) = remember(trip.title) { parseRouteEndpoints(trip.title) }
    val startLabel = local?.startPlace ?: parsedStart
    val endLabel = local?.endPlace ?: parsedEnd

    val matchedStartPlace = remember(startLabel, places) {
        startLabel?.let { label -> places.firstOrNull { it.label.equals(label, ignoreCase = true) } }
    }
    val matchedEndPlace = remember(endLabel, places) {
        endLabel?.let { label -> places.firstOrNull { it.label.equals(label, ignoreCase = true) } }
    }

    var estimatedPoints by remember(trip.id, matchedStartPlace?.id, matchedEndPlace?.id) {
        mutableStateOf<List<Pair<Double, Double>>>(emptyList())
    }
    var routeLoading by remember(trip.id) { mutableStateOf(false) }

    LaunchedEffect(local, matchedStartPlace?.id, matchedEndPlace?.id) {
        if (local != null) return@LaunchedEffect
        val s = matchedStartPlace
        val e = matchedEndPlace
        if (s != null && e != null) {
            routeLoading = true
            val estimate = fetchRouteTraffic(s.lat, s.lon, e.lat, e.lon, e.label)
            estimatedPoints = estimate?.points?.takeIf { it.size >= 2 }
                ?: listOf(s.lat to s.lon, e.lat to e.lon)
            routeLoading = false
        } else if (s != null) {
            estimatedPoints = listOf(s.lat to s.lon)
        } else if (e != null) {
            estimatedPoints = listOf(e.lat to e.lon)
        }
    }

    val mapPoints = remember(local, estimatedPoints) {
        if (local != null) {
            local.points.ifEmpty {
                listOf(local.startLat to local.startLon, local.endLat to local.endLon)
            }
        } else {
            estimatedPoints
        }
    }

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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    onClick = onClose,
                    modifier = Modifier.size(38.dp),
                    shape = CircleShape,
                    color = colors.surfaceContainerLow,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Iconsax.Outline.ArrowLeft2, "Back", Modifier.size(20.dp), tint = colors.onSurface)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        trip.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        tripDateFmt.format(Instant.ofEpochMilli(trip.timestampMillis)),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Short route map highlighting how the user travelled.
                if (mapPoints.isNotEmpty()) {
                    TripRouteMap(
                        points = mapPoints,
                        startLabel = startLabel,
                        endLabel = endLabel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp),
                    )
                    val caption = when {
                        local != null -> "Recorded route on this phone"
                        matchedStartPlace != null && matchedEndPlace != null -> "Estimated road route between saved places"
                        else -> "Showing saved place · Exact GPS route stays on $riderName’s phone"
                    }
                    Text(
                        caption,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth().height(170.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = colors.surfaceContainerLow,
                        border = BorderStroke(1.dp, wfColors.glassBorder),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (routeLoading) {
                                CircularProgressIndicator(color = Coral, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .background(Coral.copy(alpha = 0.14f), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Iconsax.Outline.Routing, null, Modifier.size(24.dp), tint = Coral)
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "Route stays private on $riderName’s phone",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onSurface,
                                )
                                Text(
                                    "Save both places in your circle to preview the road route.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Apple HIG hero summary card.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = wfColors.cardSurface,
                    border = BorderStroke(1.dp, wfColors.glassBorder),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                if (trip.distanceMeters > 0) formatDistance(trip.distanceMeters) else "—",
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            trip.modeLabel?.let { mode ->
                                val modeAnim = travelAnimationResForBadge(mode)
                                Surface(shape = CircleShape, color = Coral.copy(alpha = 0.14f)) {
                                    Row(
                                        modifier = Modifier.padding(
                                            start = if (modeAnim != null) 6.dp else 12.dp,
                                            end = 12.dp,
                                            top = 3.dp,
                                            bottom = 3.dp,
                                        ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (modeAnim != null) {
                                            TravelModeStaticIcon(drawableRes = modeAnim, size = 24.dp)
                                        }
                                        Text(
                                            mode,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Coral,
                                        )
                                    }
                                }
                            }
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = colors.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TripMetricWithIcon(
                                    icon = Iconsax.Outline.Clock,
                                    tint = Color(0xFF0284C7),
                                    value = if (trip.durationMinutes > 0) "${trip.durationMinutes} min" else "—",
                                    label = "Time",
                                    modifier = Modifier.weight(1f),
                                )
                                Box(Modifier.width(1.dp).height(34.dp).background(colors.outlineVariant.copy(alpha = 0.6f)))
                                TripMetricWithIcon(
                                    icon = Iconsax.Outline.Flash,
                                    tint = Color(0xFFD97706),
                                    value = if (trip.avgSpeedKmh > 0) "${trip.avgSpeedKmh} km/h" else "—",
                                    label = "Average",
                                    modifier = Modifier.weight(1f),
                                )
                                Box(Modifier.width(1.dp).height(34.dp).background(colors.outlineVariant.copy(alpha = 0.6f)))
                                TripMetricWithIcon(
                                    icon = Iconsax.Outline.Speedometer,
                                    tint = Coral,
                                    value = if (trip.peakSpeedKmh > 0) "${trip.peakSpeedKmh} km/h" else "—",
                                    label = "Top speed",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                // Route start → end timeline card with 3D place icons instead of plain dots.
                ModernCard(contentPadding = PaddingValues(18.dp)) {
                    Text(
                        "Route timeline",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    val startTimeLabel = local?.let { timeFmt.format(Instant.ofEpochMilli(it.startedAt)) }
                    val endTimeLabel = local?.endedAt?.let { timeFmt.format(Instant.ofEpochMilli(it)) }
                        ?: timeFmt.format(Instant.ofEpochMilli(trip.timestampMillis))
                    val startIcon = placeArt(startLabel.orEmpty())
                    val endIcon = placeArt(endLabel.orEmpty())
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(colors.surfaceContainerLow, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(painterResource(startIcon), startLabel ?: "Start", Modifier.size(28.dp))
                            }
                            Box(Modifier.width(2.dp).height(26.dp).background(Coral.copy(alpha = 0.45f), CircleShape))
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(wfColors.statusLive.copy(alpha = 0.14f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(painterResource(endIcon), endLabel ?: "Destination", Modifier.size(28.dp))
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(26.dp)) {
                            Column(Modifier.heightIn(min = 40.dp), verticalArrangement = Arrangement.Center) {
                                Text(
                                    startLabel ?: "Start location",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                )
                                Text(
                                    startTimeLabel ?: "Trip started",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Column(Modifier.heightIn(min = 40.dp), verticalArrangement = Arrangement.Center) {
                                Text(
                                    endLabel ?: "Destination",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                )
                                Text(
                                    "Arrived $endTimeLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun TripMetricWithIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .background(tint.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(14.dp), tint = tint)
        }
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
private fun LiveAutoTripCard(trip: AutoTrip) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val startLabel = trip.startPlace ?: timeFmt.format(Instant.ofEpochMilli(trip.startedAt))
    ModernCard(
        containerColor = wfColors.cardSurface,
        border = BorderStroke(1.5.dp, Coral),
        shadowElevation = 3.dp,
    ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val tripAnim = travelAnimationResForBadge(trip.mode) ?: R.drawable.mode_3d_bike
                TravelModeStaticIcon(drawableRes = tripAnim, size = 34.dp)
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
            Text(
                "Ends automatically when you stop",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
    }
}

@Composable
private fun AutoTripHistoryCard(trip: AutoTrip, onClick: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val routeTitle = when {
        trip.startPlace != null && trip.endPlace != null -> "${trip.startPlace} → ${trip.endPlace}"
        trip.startPlace != null -> "From ${trip.startPlace}"
        trip.endPlace != null -> "To ${trip.endPlace}"
        else -> "${trip.mode} trip"
    }
    ModernCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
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
