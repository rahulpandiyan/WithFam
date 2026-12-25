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
fun SavedPlacesCard(m: FamilyModel) {
    val context = LocalContext.current
    val places = m.places
    val myUid = m.currentUid
    val hasCircle = m.family?.id != null
    var label by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme

    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Shared saved places", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (hasCircle) "Circle DB" else "Join circle",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (hasCircle && !m.placesRuleBlocked) androidx.compose.ui.graphics.Color(0xFF1F9D55) else colors.onSurfaceVariant,
                )
            }
            Text(
                if (hasCircle) "Synced across your circle in Firestore so everyone sees friendly labels like “At Home” or “At Office” (100 m zone). Only the person who adds a place can remove it."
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
                        "Shared places need the updated Firestore rules deployed to your Firebase project before syncing.",
                        Modifier.padding(12.dp),
                        fontSize = 12.sp,
                        color = androidx.compose.ui.graphics.Color(0xFF92400E),
                    )
                }
            }

            if (hasCircle) {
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

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(32) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Place name") },
                )

                Button(
                    onClick = {
                        val live = LiveLocationService.lastFix
                        val loc = currentCachedLocation(context)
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
                    Text(if (saving) "Saving…" else "Save current location for circle")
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
                        color = colors.background,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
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
                                TextButton(onClick = { m.deletePlace(place.id) }) {
                                    Text("Remove", color = colors.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
