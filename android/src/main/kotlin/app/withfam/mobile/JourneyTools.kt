package app.withfam.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
internal fun JourneyTools(m: FamilyModel, trips: List<AutoTrip>, now: Long) {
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
    ModernCard {
        TravelOption(words("Automatic arrival checks"), words("On familiar trips, notify my circle if I miss my usual arrival window."), automatic) {
            automatic = it
            prefs.edit().putBoolean(autoKey,it).apply()
        }
        if (active == null) {
            TextButton(onClick = { setup = !setup }, enabled = !busy) {
                Text(words("Set a one-time check"),style = MaterialTheme.typography.titleMedium)
            }
            if (setup) {
                if (m.places.isEmpty()) Text(words("Add a saved place first"))
                else {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { expanded = true }) { Text(destination?.label ?: words("Choose a place")) }
                        DropdownMenu(expanded, { expanded = false }) {
                            m.places.forEach { place ->
                                DropdownMenuItem(text = { Text(place.label) },onClick = { chosen = place.id; expanded = false })
                            }
                        }
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        for (minutes in listOf(15,30,60,90)) {
                            FilterChip(duration == minutes, { duration = minutes }, { Text("$minutes min") })
                        }
                    }
                    Text(words("Arrival check") + " / " + clock.format(Instant.ofEpochMilli(now+duration*60000L)))
                    Text(words("Circle alert if unconfirmed") + " " +
                        clock.format(Instant.ofEpochMilli(now+(duration+grace)*60000L)) + " (+$grace min)",
                        style = MaterialTheme.typography.bodyMedium)
                    Text(words("Confirm manually if location is off"), style = MaterialTheme.typography.bodySmall)
                    ClayButton(
                        label = words("Start check"),
                        enabled = !busy && destination != null && circle != null && m.family?.people?.isNotEmpty() == true,
                        modifier = Modifier.fillMaxWidth(),
                        height = 48.dp,
                        onClick = {
                            if (destination != null && circle != null) {
                                val due = System.currentTimeMillis() + (duration + grace)*60000L
                                submit { api.startTimer(circle,destination.id,due,uid) }
                            }
                        },
                    )
                }
            }
        } else {
            Text(m.places.find { it.id == active.placeId }?.label ?: words("Arrival check"),
                style = MaterialTheme.typography.titleMedium)
            Text(words(if (now >= active.due) "Arrival unconfirmed" else "Circle alert if unconfirmed") +
                " " + clock.format(Instant.ofEpochMilli(active.due)))
            if (offRouteCount >= RouteDeviationDetector.REQUIRED_CONSECUTIVE_FIXES && !deviationDismissed) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            words("You look off your usual path — everything OK?"),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        TextButton(onClick = { deviationDismissed = true; offRouteCount = 0 }) {
                            Text("I’m OK")
                        }
                    }
                }
            }
            Row {
                ClayButton(
                    label = words("I arrived"),
                    enabled = !busy,
                    height = 46.dp,
                    fillWidth = false,
                    modifier = Modifier.widthIn(min = 120.dp),
                    onClick = { submit { api.closeTimer(active.id) } },
                )
                TextButton(enabled = !busy, onClick = { submit { api.closeTimer(active.id) } }) { Text(words("Cancel")) }
            }
        }
        if (error) TextButton(onClick = { error=false; attempt++ }) { Text(words("Check connection and retry")) }
        if (trips.isNotEmpty()) {
            HorizontalDivider()
            TextButton(onClick = { correction = true }) { Text(words("Correct a trip")) }
        }
    }
    if (correction) {
        var selected by remember { mutableStateOf<AutoTrip?>(null) }
        AlertDialog(onDismissRequest = { correction = false },
            title = { Text(words("Correct a trip")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val target = selected
                    if (target == null) {
                        val date = DateTimeFormatter.ofPattern("d MMM, h:mm a").withZone(ZoneId.systemDefault())
                        trips.forEach { t ->
                            TextButton(onClick = { selected = t }) {
                                Text(date.format(Instant.ofEpochMilli(t.startedAt)) + " / " + t.mode)
                            }
                        }
                    } else {
                        Text(words("Saved on this phone"))
                        listOf(Travel.MOTO, Travel.AUTO, Travel.CAR, Travel.BUS, Travel.RAIL, Travel.CYCLE, Travel.WALK).forEach { mode ->
                            TextButton(onClick = {
                                val updated = AutoTripStore.load(context).map {
                                    if (it.id == target.id) it.copy(mode=mode.badge) else it
                                }
                                AutoTripStore.save(context,updated)
                                LiveLocationService.refreshTripHistory(updated)
                                if (prefs.getBoolean("learn.$uid",true)) {
                                    val key = "corrected.$uid"
                                    val valid = updated.map { it.id }.toSet()
                                    prefs.edit().putStringSet(key,(prefs.getStringSet(key,emptySet()).orEmpty()+target.id).intersect(valid)).apply()
                                }
                                correction = false
                            }) { Text(words(if (mode == Travel.RAIL) "Metro or train" else mode.badge)) }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { correction=false }) { Text(words("Cancel")) } })
    }
}
