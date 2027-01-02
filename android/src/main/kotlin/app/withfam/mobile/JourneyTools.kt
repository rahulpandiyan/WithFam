package app.withfam.mobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Manrope
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.ArrowRight3
import io.github.rabehx.iconsax.outline.Clock
import io.github.rabehx.iconsax.outline.ShieldTick
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class ArrivalTimer(val id: String, val placeId: String, val due: Long)

internal fun commutePrediction(current: AutoTrip, corrected: List<AutoTrip>): Travel? {
    // Never guess from speed alone. Require two independently corrected trips
    // starting nearby and following the same corridor at a comparable speed.
    if (current.distanceMeters < 600 || current.peakSpeedKmh < 10) return null
    val matches = corrected.distinctBy { it.id }.filter { past ->
        past.id != current.id && past.endedAt != null && past.distanceMeters >= 600 &&
            kotlin.math.abs(past.peakSpeedKmh - current.peakSpeedKmh) <= 20 &&
            ArrivalEngine.haversineMeters(past.startLat,past.startLon,current.startLat,current.startLon) <= 150 &&
            past.points.any { (lat,lon) ->
                ArrivalEngine.haversineMeters(lat,lon,current.endLat,current.endLon) <= 100
            }
    }
    if (matches.size < 2) return null
    val mode = matches.map { it.mode }.distinct().singleOrNull() ?: return null
    return listOf(Travel.MOTO, Travel.AUTO, Travel.CAR, Travel.BUS, Travel.RAIL).find { it.badge == mode }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun JourneyTools(m: FamilyModel, trips: List<AutoTrip>, now: Long, personal: Boolean = false) {
    val uid = m.currentUid ?: return
    val context = LocalContext.current
    val prefs = remember(uid) { EncryptedCheckInQueueStore(context.applicationContext).preferences }
    val api = remember(uid) { CheckInApi() }
    val scope = rememberCoroutineScope()
    var timer by remember(uid) { mutableStateOf<ArrivalTimer?>(null) }
    var error by remember(uid) { mutableStateOf(false) }
    var busy by remember(uid) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var setup by remember { mutableStateOf(false) }
    var correction by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var duration by remember { mutableIntStateOf(30) }
    val autoKey = "automaticArrival.$uid"
    var automatic by remember(uid) { mutableStateOf(prefs.getBoolean(autoKey,false)) }
    val trip = LiveLocationService.currentTrip
    val mode = trip?.mode ?: LiveLocationService.lastFix?.travel?.badge
    val active = timer
    val circle = m.family?.id
    val destination = m.places.find { it.id == chosen }
    val grace = rideGrace(mode,now)
    val clock = remember { DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault()) }
    var offRouteCount by remember(active?.id) { mutableIntStateOf(0) }
    var deviationDismissed by remember(active?.id) { mutableStateOf(false) }
    val latestFix = LiveLocationService.lastFix
    LaunchedEffect(active?.id, latestFix?.time) {
        val target = active?.let { t -> m.places.find { it.id == t.placeId } } ?: return@LaunchedEffect
        val fix = latestFix ?: return@LaunchedEffect
        val originLat = trip?.startLat ?: fix.lat
        val originLon = trip?.startLon ?: fix.lon
        val result = RouteDeviationDetector.evaluate(
            startLat = originLat, startLon = originLon,
            destLat = target.lat, destLon = target.lon,
            curLat = fix.lat, curLon = fix.lon,
            accuracyMeters = fix.accuracy,
            previousConsecutiveOffRoute = offRouteCount,
        )
        offRouteCount = result.nextConsecutiveCount
    }
    LaunchedEffect(uid,attempt) {
        try { api.timerUpdates().collect { timer = it } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    fun submit(action: () -> Unit) {
        busy = true
        error = false
        scope.launch {
            try { withContext(Dispatchers.IO) { action() }; setup = false }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    val colors = MaterialTheme.colorScheme
    val dark = WithFamTheme.isDark
    val dividerColor = colors.outlineVariant.copy(alpha = if (dark) 0.40f else 0.55f)
    if (personal || active != null || error || trips.isNotEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = WithFamTheme.colors.cardSurface,
        ) {
            Column(Modifier.fillMaxWidth()) {
                if (personal) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Coral.copy(alpha = if (dark) 0.22f else 0.11f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Iconsax.Outline.ShieldTick, null, Modifier.size(20.dp), tint = Coral)
                        }
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                words("Automatic arrival checks"),
                                fontFamily = Manrope,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = colors.onSurface,
                            )
                            Text(
                                words("On familiar trips, notify my circle if I miss my usual arrival window."),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        FamSettingSwitch(checked = automatic) {
                            automatic = it
                            prefs.edit().putBoolean(autoKey, it).apply()
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 64.dp),
                        thickness = 0.5.dp,
                        color = dividerColor,
                    )
                }
                if (active == null) {
                    if (personal) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) { setup = true }
                                .heightIn(min = 60.dp)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(WithFamTheme.colors.selfAccent.copy(alpha = if (dark) 0.26f else 0.10f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Iconsax.Outline.Clock,
                                    null,
                                    Modifier.size(20.dp),
                                    tint = if (dark) androidx.compose.ui.graphics.Color(0xFFF3CBE8) else WithFamTheme.colors.selfAccent,
                                )
                            }
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    words("One-time arrival check"),
                                    fontFamily = Manrope,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = colors.onSurface,
                                )
                                Text(
                                    words("Alert your circle if you don’t confirm arrival on time"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Icon(
                                Iconsax.Outline.ArrowRight3,
                                null,
                                Modifier.size(18.dp),
                                tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            m.places.find { it.id == active.placeId }?.label ?: words("Arrival check"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            words(if (now >= active.due) "Arrival unconfirmed" else "Circle alert if unconfirmed") +
                                " " + clock.format(Instant.ofEpochMilli(active.due)),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        if (offRouteCount >= RouteDeviationDetector.REQUIRED_CONSECUTIVE_FIXES && !deviationDismissed) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.errorContainer.copy(alpha = 0.65f),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        words("You look off your usual path — everything OK?"),
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onErrorContainer,
                                    )
                                    TextButton(onClick = { deviationDismissed = true; offRouteCount = 0 }) {
                                        Text("I’m OK")
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ClayButton(
                                label = words("I arrived"),
                                enabled = !busy,
                                height = 44.dp,
                                fillWidth = false,
                                modifier = Modifier.widthIn(min = 120.dp),
                                onClick = { submit { api.closeTimer(active.id) } },
                            )
                            TextButton(enabled = !busy, onClick = { submit { api.closeTimer(active.id) } }) {
                                Text(words("Cancel"))
                            }
                        }
                    }
                }
                if (error) {
                    TextButton(
                        onClick = { error = false; attempt++ },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) { Text(words("Check connection and retry")) }
                }
                if (!personal && trips.isNotEmpty()) {
                    if (active != null || error) HorizontalDivider(color = dividerColor)
                    TextButton(
                        onClick = { correction = true },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) { Text(words("Correct a trip")) }
                }
            }
        }
    }
    if (setup && active == null) {
        FamModalSheet(
            title = words("One-time arrival check"),
            subtitle = words("Alert your circle if you don’t confirm arrival on time"),
            onDismissRequest = { setup = false },
        ) {
            if (m.places.isEmpty()) {
                Text(
                    words("Add a saved place first"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            } else {
                Text(
                    "DESTINATION",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    m.places.forEach { place ->
                        val isSelected = chosen == place.id
                        Surface(
                            onClick = { chosen = place.id },
                            shape = CircleShape,
                            color = if (isSelected) Coral.copy(alpha = if (dark) 0.25f else 0.14f) else colors.surfaceContainer,
                        ) {
                            Text(
                                place.label,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) Coral else colors.onSurface,
                            )
                        }
                    }
                }
                Text(
                    "EXPECTED IN",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurfaceVariant,
                )
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (minutes in listOf(15, 30, 60, 90)) {
                        val isSelected = duration == minutes
                        Surface(
                            onClick = { duration = minutes },
                            shape = CircleShape,
                            color = if (isSelected) Coral.copy(alpha = if (dark) 0.25f else 0.14f) else colors.surfaceContainer,
                        ) {
                            Text(
                                "$minutes min",
                                modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) Coral else colors.onSurface,
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = WithFamTheme.colors.cardSurface,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            words("Arrival check") + " · " + clock.format(Instant.ofEpochMilli(now + duration * 60000L)),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            words("Circle alert if unconfirmed") + " " +
                                clock.format(Instant.ofEpochMilli(now + (duration + grace) * 60000L)) + " (+$grace min)",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            words("Confirm manually if location is off"),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                ClayButton(
                    label = if (busy) "Starting…" else words("Start check"),
                    enabled = !busy && destination != null && circle != null && m.family?.people?.isNotEmpty() == true,
                    modifier = Modifier.fillMaxWidth(),
                    height = 50.dp,
                    onClick = {
                        if (destination != null && circle != null) {
                            val due = System.currentTimeMillis() + (duration + grace) * 60000L
                            submit { api.startTimer(circle, destination.id, due, uid) }
                        }
                    },
                )
            }
        }
    }
    if (correction) {
        var selected by remember { mutableStateOf<AutoTrip?>(null) }
        val target = selected
        FamModalSheet(
            title = words("Correct a trip"),
            subtitle = if (target == null) "Pick a recent trip to correct its mode." else words("Saved on this phone"),
            onDismissRequest = { correction = false },
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = WithFamTheme.colors.cardSurface,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    if (target == null) {
                        val date = DateTimeFormatter.ofPattern("d MMM, h:mm a").withZone(ZoneId.systemDefault())
                        trips.forEachIndexed { idx, t ->
                            if (idx > 0) {
                                HorizontalDivider(Modifier.padding(start = 14.dp), thickness = 0.5.dp, color = dividerColor)
                            }
                            SheetOptionRow(
                                title = date.format(Instant.ofEpochMilli(t.startedAt)),
                                subtitle = t.mode,
                                onClick = { selected = t },
                            )
                        }
                    } else {
                        val modes = listOf(Travel.MOTO, Travel.AUTO, Travel.CAR, Travel.BUS, Travel.RAIL, Travel.CYCLE, Travel.WALK)
                        modes.forEachIndexed { idx, mode ->
                            if (idx > 0) {
                                HorizontalDivider(Modifier.padding(start = 14.dp), thickness = 0.5.dp, color = dividerColor)
                            }
                            SheetOptionRow(
                                title = words(if (mode == Travel.RAIL) "Metro or train" else mode.badge),
                                selected = target.mode == mode.badge,
                                onClick = {
                                    val updated = AutoTripStore.load(context).map {
                                        if (it.id == target.id) it.copy(mode = mode.badge) else it
                                    }
                                    AutoTripStore.save(context, updated)
                                    LiveLocationService.refreshTripHistory(updated)
                                    if (prefs.getBoolean("learn.$uid", true)) {
                                        val key = "corrected.$uid"
                                        val valid = updated.map { it.id }.toSet()
                                        prefs.edit().putStringSet(key, (prefs.getStringSet(key, emptySet()).orEmpty() + target.id).intersect(valid)).apply()
                                    }
                                    correction = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
