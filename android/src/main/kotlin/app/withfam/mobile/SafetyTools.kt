package app.withfam.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Result wrapper distinguishing an empty nearby area from Mappls daily quota exhaustion. */
data class NearbySearchResult(
    val items: List<MapplsNearbyItem>,
    val quotaExceeded: Boolean = false,
)

/**
 * Disk-backed cache for Mappls Nearby API results (45 min TTL per ~500 m cell)
 * so reopening the app or switching tabs never re-burns daily API quota.
 */
object NearbyDiskCache {
    private const val PREF_NAME = "wf_nearby_disk_cache"
    private const val TTL_MS = 45 * 60_000L
    private const val MAX_ENTRIES = 32
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        // Remove legacy plaintext cache file so zero location-derived data rests unencrypted.
        runCatching { app.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply() }
    }

    private fun bucketKey(lat: Double, lon: Double, keyword: String): String =
        "wf_nb2_" + String.format(Locale.US, "%.2f,%.2f:%s", lat, lon, keyword.trim().lowercase(Locale.ROOT))

    fun read(lat: Double, lon: Double, keyword: String, nowMs: Long = System.currentTimeMillis()): List<MapplsNearbyItem>? {
        val ctx = appContext ?: return null
        val prefs = EncryptedCheckInQueueStore(ctx).preferences
        val key = bucketKey(lat, lon, keyword)
        val raw = prefs.getString(key, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            if (nowMs - obj.optLong("at", 0L) >= TTL_MS) {
                prefs.edit().remove(key).apply()
                return null
            }
            val arr = obj.optJSONArray("items") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("n").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                MapplsNearbyItem(
                    name = name,
                    address = o.optString("a"),
                    lat = o.optDouble("lat"),
                    lon = o.optDouble("lon"),
                    distanceMeters = o.optLong("d", -1L).takeIf { it >= 0L },
                    mapplsPin = o.optString("p").takeIf { it.isNotBlank() },
                    categoryLabel = o.optString("c"),
                    phone = o.optString("ph").takeIf { it.isNotBlank() },
                    hours = o.optString("h").takeIf { it.isNotBlank() },
                )
            }
        }.getOrNull()
    }

    fun write(lat: Double, lon: Double, keyword: String, items: List<MapplsNearbyItem>, nowMs: Long = System.currentTimeMillis()) {
        val ctx = appContext ?: return
        if (items.isEmpty()) return
        runCatching {
            val prefs = EncryptedCheckInQueueStore(ctx).preferences
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject()
                        .put("n", item.name)
                        .put("a", item.address)
                        .put("lat", item.lat)
                        .put("lon", item.lon)
                        .put("d", item.distanceMeters ?: -1L)
                        .put("p", item.mapplsPin.orEmpty())
                        .put("c", item.categoryLabel)
                        .put("ph", item.phone.orEmpty())
                        .put("h", item.hours.orEmpty())
                )
            }
            val editor = prefs.edit()
            val nbKeys = prefs.all.keys.filter { it.startsWith("wf_nb_") }
            if (nbKeys.size >= MAX_ENTRIES) nbKeys.forEach(editor::remove)
            editor.putString(
                bucketKey(lat, lon, keyword),
                JSONObject().put("at", nowMs).put("items", arr).toString(),
            ).apply()
        }
    }
}

/** Opens a direct Google Maps nearby search when Mappls daily quota is unavailable. */
fun openNearbyInGoogleMaps(context: Context, lat: Double?, lon: Double?, query: String) {
    val encoded = Uri.encode(query)
    val uri = if (lat != null && lon != null) {
        Uri.parse("geo:${String.format(Locale.US, "%.5f,%.5f", lat, lon)}?q=$encoded")
    } else {
        Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")
    }
    val intent = Intent(Intent.ACTION_VIEW, uri).apply { setPackage("com.google.android.apps.maps") }
    runCatching { context.startActivity(intent) }
        .onFailure {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")))
            }.onFailure {
                Toast.makeText(context, "Couldn’t open Maps.", Toast.LENGTH_SHORT).show()
            }
        }
}

/**
 * Honest last-seen context label (PRD FR-44 / Academic R2).
 * Never infers "safe" from silence — shows battery/offline context clearly.
 */
fun formatLastSeenContext(
    ageSeconds: Long,
    battery: Int?,
    charging: Boolean?,
    bubbled: Boolean,
    matchedPlaceLabel: String? = null,
): String {
    val safe = ageSeconds.coerceAtLeast(0)
    val shortAge = when {
        safe < 90 -> "just now"
        safe < 3600 -> "${safe / 60} min ago"
        else -> "${safe / 3600} hr ago"
    }
    if (bubbled) return "Bubble · ~1 km · $shortAge"
    if (safe <= 120L) return formatLastUpdated(safe, verbose = false)
    val parts = mutableListOf<String>()
    parts.add(
        if (!matchedPlaceLabel.isNullOrBlank()) "Last seen at $matchedPlaceLabel · $shortAge"
        else "Last seen $shortAge"
    )
    if (battery != null && battery in 0..100) {
        when {
            charging == false && battery <= 14 -> parts.add("Battery $battery% (updates paused)")
            charging == false && battery <= 20 -> parts.add("Low battery $battery%")
            else -> parts.add("Battery $battery%")
        }
    }
    return parts.joinToString(" · ")
}

/** Optional user-entered cab/auto safety card (PRD FR-46), encrypted locally on-device. */
data class VehicleSafetyCard(
    val plate: String,
    val note: String = "",
    val savedAtMs: Long = System.currentTimeMillis(),
)

object VehicleSafetyStore {
    private const val KEY_PLATE = "wf_cab_plate"
    private const val KEY_NOTE = "wf_cab_note"
    private const val KEY_AT = "wf_cab_at"

    fun load(context: Context): VehicleSafetyCard? = runCatching {
        val prefs = EncryptedCheckInQueueStore(context).preferences
        val plate = prefs.getString(KEY_PLATE, null)?.trim()?.takeIf { it.isNotEmpty() } ?: return@runCatching null
        VehicleSafetyCard(
            plate = plate,
            note = prefs.getString(KEY_NOTE, null).orEmpty(),
            savedAtMs = prefs.getLong(KEY_AT, 0L),
        )
    }.getOrNull()

    fun save(context: Context, plate: String, note: String) {
        val cleanPlate = plate.trim().uppercase(Locale.ROOT).take(20)
        val cleanNote = note.trim().take(80)
        runCatching {
            val prefs = EncryptedCheckInQueueStore(context).preferences.edit()
            if (cleanPlate.isEmpty()) {
                prefs.remove(KEY_PLATE).remove(KEY_NOTE).remove(KEY_AT)
            } else {
                prefs.putString(KEY_PLATE, cleanPlate)
                    .putString(KEY_NOTE, cleanNote)
                    .putLong(KEY_AT, System.currentTimeMillis())
            }
            prefs.apply()
        }
    }

    fun clear(context: Context) {
        runCatching {
            EncryptedCheckInQueueStore(context).preferences.edit()
                .remove(KEY_PLATE).remove(KEY_NOTE).remove(KEY_AT).apply()
        }
    }
}

/** Builds an offline-ready emergency SMS draft (PRD FR-43 + FR-46). */
fun buildOfflineSosSmsBody(
    who: String,
    fix: Pin?,
    placeLabel: String?,
    vehicle: VehicleSafetyCard?,
    batteryPercent: Int? = null,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val cleanWho = who.trim().ifBlank { "I" }
    return buildString {
        append("SOS from $cleanWho — I need help right now. Please call me immediately.")
        if (!placeLabel.isNullOrBlank()) append(" Near: $placeLabel.")
        if (vehicle != null && vehicle.plate.isNotBlank()) {
            append(" Vehicle: ${vehicle.plate}")
            if (vehicle.note.isNotBlank()) append(" (${vehicle.note})")
            append(".")
        }
        val pct = batteryPercent ?: fix?.battery
        if (pct != null && pct in 0..100) append(" Battery: $pct%.")
        if (fix != null) {
            val stamp = DateTimeFormatter.ofPattern("d MMM HH:mm z").withZone(zone).format(fix.time)
            val link = "https://maps.google.com/?q=${String.format(Locale.US, "%.6f,%.6f", fix.lat, fix.lon)}"
            append(" Last known at $stamp: $link")
        } else {
            append(" Location unavailable.")
        }
    }
}

/** Opens the phone's SMS app with the SOS draft pre-filled (never auto-sends secretly). */
fun openOfflineSmsComposer(context: Context, numbers: List<String>, message: String) {
    val clean = numbers.mapNotNull(::profilePhone).distinct()
    val uri = Uri.parse("smsto:${clean.joinToString(";")}")
    val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
        putExtra("sms_body", message)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "Couldn’t open Messages app.", Toast.LENGTH_SHORT).show() }
}

/**
 * Local encrypted store for trips marked as passenger/transit (PRD FR-45)
 * so riders on buses, autos, or someone else's car aren't counted as driving.
 */
object PassengerTripStore {
    private const val PREF_KEY = "wf_passenger_trip_ids"

    fun loadIds(context: Context): Set<String> = runCatching {
        EncryptedCheckInQueueStore(context).preferences.getStringSet(PREF_KEY, emptySet()).orEmpty().toSet()
    }.getOrDefault(emptySet())

    fun setPassenger(context: Context, tripId: String, isPassenger: Boolean): Set<String> {
        val current = loadIds(context).toMutableSet()
        if (isPassenger) current.add(tripId) else current.remove(tripId)
        runCatching {
            EncryptedCheckInQueueStore(context).preferences.edit().putStringSet(PREF_KEY, current).apply()
        }
        return current
    }
}

/** Filters out driving habit events that happened during trips marked as passenger/transit. */
internal fun excludePassengerHabitEvents(
    events: List<HabitEvent>,
    trips: List<AutoTrip>,
    passengerTripIds: Set<String>,
): List<HabitEvent> {
    if (passengerTripIds.isEmpty()) return events
    val ranges = trips.filter { it.id in passengerTripIds }.map { trip ->
        trip.startedAt..(trip.endedAt ?: Long.MAX_VALUE)
    }
    if (ranges.isEmpty()) return events
    return events.filterNot { ev -> ranges.any { ev.atMillis in it } }
}

/** Human acknowledgement record on an active SOS / Ride Check / Overdue alert (PRD FR-41). */
data class AlertAck(
    val eventId: String,
    val uid: String,
    val name: String,
    val status: String = "CHECKING",
    val at: Instant = Instant.now(),
)

fun formatAlertAckSummary(acks: List<AlertAck>): String? {
    if (acks.isEmpty()) return null
    val names = acks.map { it.name.trim().ifBlank { "Someone" } }.distinct()
    return when (names.size) {
        1 -> "Seen by ${names[0]} · Checking on them"
        2 -> "Seen by ${names[0]} & ${names[1]} · Checking on them"
        else -> "Seen by ${names[0]} +${names.size - 1} · Checking on them"
    }
}

/**
 * Local encrypted Medical ID card (PRD FR-52).
 * Never uploaded to Firebase or third-party servers.
 */
data class MedicalIdCard(
    val bloodGroup: String = "",
    val allergies: String = "",
    val medications: String = "",
    val hospital: String = "",
    val note: String = "",
) {
    val isEmpty: Boolean
        get() = bloodGroup.isBlank() && allergies.isBlank() && medications.isBlank() && hospital.isBlank() && note.isBlank()
    val summary: String
        get() = listOfNotNull(
            bloodGroup.takeIf { it.isNotBlank() }?.let { "Blood $it" },
            allergies.takeIf { it.isNotBlank() }?.let { "Allergies: $it" },
        ).joinToString(" · ").ifBlank { if (isEmpty) "ICE health card" else "Saved on this phone" }
}

object MedicalIdStore {
    private const val PREF_KEY = "wf_medical_id_json"

    fun load(context: Context): MedicalIdCard = runCatching {
        val stored = EncryptedCheckInQueueStore(context).preferences.getString(PREF_KEY, null) ?: return@runCatching MedicalIdCard()
        // Decrypt AES-256-GCM Keystore envelope (seamlessly reads legacy JSON until next save).
        val raw = if (WithFamCrypto.isEncrypted(stored)) {
            WithFamCrypto.decryptLocal(stored, aad = "medical_id") ?: return@runCatching MedicalIdCard()
        } else stored
        val o = JSONObject(raw)
        MedicalIdCard(
            bloodGroup = o.optString("b"),
            allergies = o.optString("a"),
            medications = o.optString("m"),
            hospital = o.optString("h"),
            note = o.optString("n"),
        )
    }.getOrDefault(MedicalIdCard())

    fun save(context: Context, card: MedicalIdCard) {
        runCatching {
            val prefs = EncryptedCheckInQueueStore(context).preferences.edit()
            if (card.isEmpty) {
                prefs.remove(PREF_KEY)
            } else {
                val obj = JSONObject()
                    .put("b", card.bloodGroup.trim().take(12))
                    .put("a", card.allergies.trim().take(120))
                    .put("m", card.medications.trim().take(120))
                    .put("h", card.hospital.trim().take(100))
                    .put("n", card.note.trim().take(160))
                val sealed = WithFamCrypto.encryptLocal(obj.toString(), aad = "medical_id")
                prefs.putString(PREF_KEY, sealed)
            }
            prefs.apply()
        }
    }
}

/**
 * Opens Android's native Safety / Medical Info screen so the user can mirror critical
 * details onto the lock screen where first responders can read them while locked.
 */
fun openPhoneMedicalInfoSettings(context: Context) {
    val candidates = listOf(
        Intent("com.google.android.apps.safetyhub.ACTION_MEDICAL_INFO"),
        Intent("android.settings.SAFETY_CENTER"),
        Intent(android.provider.Settings.ACTION_SETTINGS),
    )
    for (intent in candidates) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
    Toast.makeText(context, "Open Settings → Safety & emergency on your phone.", Toast.LENGTH_LONG).show()
}

/**
 * Honest OS shortcut for Google Find My Device ("Play Sound") when a family member's
 * phone is on Silent/DND at Home (PRD FR-53).
 */
fun openFindMyDevice(context: Context) {
    val uri = Uri.parse("https://www.google.com/android/find")
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        .onFailure { Toast.makeText(context, "Open google.com/android/find in your browser.", Toast.LENGTH_LONG).show() }
}

/**
 * Local "Walk With Me" Safety Check-In Timer (PRD FR-47).
 * Counts down strictly on-device; if unconfirmed at 00:00, opens SOS & offers circle alert.
 */
data class SafetyCheckTimer(
    val endAtMs: Long,
    val note: String = "",
    val startedAtMs: Long = System.currentTimeMillis(),
) {
    fun remainingMillis(nowMs: Long = System.currentTimeMillis()): Long = (endAtMs - nowMs).coerceAtLeast(0L)
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs >= endAtMs
}

object SafetyCheckTimerStore {
    private const val PREF_KEY = "wf_safety_check_timer"

    fun load(context: Context): SafetyCheckTimer? = runCatching {
        val raw = EncryptedCheckInQueueStore(context).preferences.getString(PREF_KEY, null) ?: return@runCatching null
        val o = JSONObject(raw)
        val end = o.optLong("end", 0L)
        if (end <= 0L) return@runCatching null
        SafetyCheckTimer(endAtMs = end, note = o.optString("note"), startedAtMs = o.optLong("start", 0L))
    }.getOrNull()

    fun start(context: Context, durationMinutes: Int, note: String = "", nowMs: Long = System.currentTimeMillis()): SafetyCheckTimer {
        val timer = SafetyCheckTimer(
            endAtMs = nowMs + durationMinutes.coerceIn(1, 240) * 60_000L,
            note = note.trim().take(60),
            startedAtMs = nowMs,
        )
        runCatching {
            val obj = JSONObject()
                .put("end", timer.endAtMs)
                .put("note", timer.note)
                .put("start", timer.startedAtMs)
            EncryptedCheckInQueueStore(context).preferences.edit().putString(PREF_KEY, obj.toString()).apply()
        }
        return timer
    }

    fun clear(context: Context) {
        runCatching {
            EncryptedCheckInQueueStore(context).preferences.edit().remove(PREF_KEY).apply()
        }
    }
}

fun formatCountdownMmSs(remainingMillis: Long): String {
    val totalSec = ((remainingMillis + 999L) / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
