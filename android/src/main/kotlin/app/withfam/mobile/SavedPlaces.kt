package app.withfam.mobile

import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Owner-only local Saved Places store (PRD FR-15, FR-07).
 * Place centers stay encrypted on device and are never sent to the server.
 */
object SavedPlaceStore {
    private const val PREF_KEY = "saved_places_json"

    fun load(context: Context): List<SavedPlace> {
        val raw = runCatching {
            EncryptedCheckInQueueStore(context).preferences.getString(PREF_KEY, null)
        }.getOrNull() ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                SavedPlace(
                    id = obj.getString("id"),
                    label = obj.getString("label"),
                    lat = obj.getDouble("lat"),
                    lon = obj.getDouble("lon"),
                    entryRadiusMeters = obj.optDouble("entry", 100.0),
                    exitRadiusMeters = obj.optDouble("exit", 130.0),
                    dwellMillis = obj.optLong("dwell", 90_000L),
                    version = obj.optInt("version", 1),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, places: List<SavedPlace>) {
        val arr = JSONArray()
        places.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("label", p.label)
                    .put("lat", p.lat)
                    .put("lon", p.lon)
                    .put("entry", p.entryRadiusMeters)
                    .put("exit", p.exitRadiusMeters)
                    .put("dwell", p.dwellMillis)
                    .put("version", p.version)
            )
        }
        EncryptedCheckInQueueStore(context).preferences
            .edit()
            .putString(PREF_KEY, arr.toString())
            .apply()
    }
}

private fun currentCachedLocation(context: Context): android.location.Location? {
    if (context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        return null
    }
    val gps = context.getSystemService(LocationManager::class.java) ?: return null
    val providers = buildList {
        if (Build.VERSION.SDK_INT >= 31 && gps.hasProvider("fused")) add("fused")
        add("gps")
        add("network")
    }
    return providers.mapNotNull { provider ->
        runCatching { gps.getLastKnownLocation(provider) }.getOrNull()
    }.filter { it.accuracy > 0 }.maxByOrNull { it.time }
}

@Composable
fun SavedPlacesCard(
    m: FamilyModel,
    onManagePlaces: (() -> Unit)? = null,
    onAddPlace: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val places = m.places
    val myUid = m.currentUid
    val hasCircle = m.family?.id != null
    var label by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    var removal by remember { mutableStateOf<CirclePlace?>(null) }
    removal?.let { target ->
        AlertDialog(onDismissRequest={removal=null},
            title={Text("Remove " + target.label + "?")},
            text={Text("This removes the place for everyone in your circle.")},
            confirmButton={TextButton({removal=null; m.deletePlace(target.id)}) {Text("Remove",color=MaterialTheme.colorScheme.error)}},
            dismissButton={TextButton({removal=null}) {Text("Cancel",color=MaterialTheme.colorScheme.onSurface)}})
    }
    var saving by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme

    ModernCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Saved places", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (hasCircle) places.size.toString() + " / 20" else "Join circle",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasCircle && !m.placesRuleBlocked) app.withfam.mobile.ui.WithFamTheme.colors.statusLive else colors.onSurfaceVariant,
                )
            }
            Text(
                if (hasCircle) "Everyone in your circle can see these places. Only the person who added a place can remove it."
                else "Create or join a circle in Family first to share saved places with your family.",
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )

            if (m.placesRuleBlocked) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = androidx.compose.ui.graphics.Color(0xFFFFFBEB),
                    border = BorderStroke(1.dp, androidx.compose.ui.graphics.Color(0xFFD97706)),
                ) {
                    Text(
                        "Places couldn’t sync. Check your circle access and try again.",
                        Modifier.padding(12.dp),
                        fontSize = 12.sp,
                        color = androidx.compose.ui.graphics.Color(0xFF92400E),
                    )
                }
            }

            if (hasCircle) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (onAddPlace != null) onAddPlace()
                            else { adding = !adding; status = null }
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !saving && places.size < 20,
                    ) {
                        Text(if (adding && onAddPlace == null) "Cancel" else "+  Add a place", color = colors.onSurface)
                    }
                    if (onManagePlaces != null) {
                        OutlinedButton(onClick = onManagePlaces) {
                            Text("View all", color = colors.onSurface)
                        }
                    }
                }
            }
            if (hasCircle && adding) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Home", "College", "Office").forEach { preset ->
                        OutlinedButton(
                            onClick = { label = preset },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(preset, color = colors.onSurface, fontSize = 13.sp)
                        }
                    }
                }

                FamField(
                    value = label,
                    onValueChange = { label = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false, maxLines = 3,
                    label = { Text("Place name") },
                )

                Button(
                    elevation = actionDepth(),
                    onClick = {
                        val now = System.currentTimeMillis()
                        val live = LiveLocationService.lastFix?.takeIf {
                            now - it.time.toEpochMilli() in 0L..120000L && it.accuracy <= 100
                        }
                        val loc = currentCachedLocation(context)?.takeIf { now - it.time in 0L..120000L && it.accuracy <= 100 }

                        val lat = live?.lat ?: loc?.latitude
                        val lon = live?.lon ?: loc?.longitude
                        val acc = live?.accuracy?.toInt() ?: loc?.accuracy?.toInt()
                        if (lat == null || lon == null) {
                            status = "No recent phone location found. Enable location and open Map first."
                        } else {
                            val trimmed = label.trim()
                            saving = true
                            status = null
                            m.addPlace(trimmed, lat, lon, 100.0) { ok, err ->
                                saving = false
                                if (ok) {
                                    status = "Saved \"$trimmed\" to your circle (±${acc ?: 0} m)."
                                    label = ""
                                    adding = false
                                } else {
                                    status = err
                                }
                            }
                        }
                    },
                    enabled = !saving && label.isNotBlank() && places.size < 20,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    border = BorderStroke(1.dp, colors.outline),
                ) {
                    Text(if (saving) "Saving…" else "Save here · 100 m radius")
                }
            }

            status?.let { Text(it, fontSize = 13.sp, color = colors.onSurfaceVariant) }

            if (places.isEmpty()) {
                Text(
                    if (hasCircle) "No shared places yet. Add Home, Office, or College—or save from any member’s pin on the Map."
                    else "No circle places yet.",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            } else {
                val live = LiveLocationService.lastFix
                val loc = remember(places) { currentCachedLocation(context) }
                val myLat = live?.lat ?: loc?.latitude
                val myLon = live?.lon ?: loc?.longitude
                places.forEach { place ->
                    val approxDist = if (myLat != null && myLon != null) {
                        ArrivalEngine.haversineMeters(myLat, myLon, place.lat, place.lon).toInt()
                    } else null
                    val canRemove = myUid != null && place.createdBy == myUid
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceContainerLow,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            androidx.compose.foundation.Image(painterResource(placeArt(place.label)),null,Modifier.size(48.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(place.label, fontWeight = FontWeight.Bold)
                                Text(
                                    buildString {
                                        if (approxDist != null) {
                                            append(if (approxDist < 1000) "$approxDist m away" else String.format(java.util.Locale.US, "%.1f km away", approxDist / 1000.0))
                                            append(" · ")
                                        }
                                        append("${place.radiusMeters.toInt()} m zone · By ${if (canRemove) "you" else place.createdByName}")
                                    },
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            if (canRemove) {
                                TextButton(onClick = { removal=place }) {
                                    Text("Remove", color = colors.error)
                                }
                            }
                        }
                    }
                }
            }
        }
}
