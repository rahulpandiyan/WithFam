package app.withfam.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64

/**
 * FR-56: Optional 4-digit Cancel PIN + Duress PIN for coercion-aware SOS.
 * Stored as salted SHA-256 hashes inside EncryptedCheckInQueueStore (never plaintext).
 *
 * Honest limit: cannot guarantee safety if someone watches closely or controls the phone.
 */
enum class PinVerifyResult { NONE, SAFE_CANCEL, DURESS_SILENT_SOS, INVALID }

object DuressPinStore {
    private const val KEY_SALT = "wf_sos_pin_salt"
    private const val KEY_CANCEL_HASH = "wf_sos_cancel_pin_hash"
    private const val KEY_DURESS_HASH = "wf_sos_duress_pin_hash"
    private val rng = SecureRandom()

    fun isValidPin(pin: String): Boolean = pin.length == 4 && pin.all { it.isDigit() }

    fun hashPin(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifyPinInput(
        input: String,
        salt: String?,
        cancelHash: String?,
        duressHash: String?,
    ): PinVerifyResult {
        if (cancelHash.isNullOrBlank() && duressHash.isNullOrBlank()) return PinVerifyResult.NONE
        if (salt.isNullOrBlank() || !isValidPin(input)) return PinVerifyResult.INVALID
        val candidate = hashPin(input, salt)
        return when {
            !duressHash.isNullOrBlank() && MessageDigest.isEqual(candidate.toByteArray(), duressHash.toByteArray()) ->
                PinVerifyResult.DURESS_SILENT_SOS
            !cancelHash.isNullOrBlank() && MessageDigest.isEqual(candidate.toByteArray(), cancelHash.toByteArray()) ->
                PinVerifyResult.SAFE_CANCEL
            else -> PinVerifyResult.INVALID
        }
    }

    fun isConfigured(context: Context): Boolean {
        val p = EncryptedCheckInQueueStore(context.applicationContext).preferences
        return !p.getString(KEY_CANCEL_HASH, null).isNullOrBlank()
    }

    fun hasDuressPin(context: Context): Boolean {
        val p = EncryptedCheckInQueueStore(context.applicationContext).preferences
        return !p.getString(KEY_DURESS_HASH, null).isNullOrBlank()
    }

    fun savePins(context: Context, cancelPin: String, duressPin: String?): Boolean {
        val cleanCancel = cancelPin.trim()
        val cleanDuress = duressPin?.trim().orEmpty()
        if (!isValidPin(cleanCancel)) return false
        if (cleanDuress.isNotEmpty() && (!isValidPin(cleanDuress) || cleanDuress == cleanCancel)) return false

        val saltBytes = ByteArray(16).also(rng::nextBytes)
        val salt = Base64.getUrlEncoder().withoutPadding().encodeToString(saltBytes)
        val cancelHash = hashPin(cleanCancel, salt)
        val edit = EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .putString(KEY_SALT, salt)
            .putString(KEY_CANCEL_HASH, cancelHash)
        if (cleanDuress.isNotEmpty()) edit.putString(KEY_DURESS_HASH, hashPin(cleanDuress, salt))
        else edit.remove(KEY_DURESS_HASH)
        edit.apply()
        return true
    }

    fun verify(context: Context, input: String): PinVerifyResult {
        val p = EncryptedCheckInQueueStore(context.applicationContext).preferences
        return verifyPinInput(
            input = input.trim(),
            salt = p.getString(KEY_SALT, null),
            cancelHash = p.getString(KEY_CANCEL_HASH, null),
            duressHash = p.getString(KEY_DURESS_HASH, null),
        )
    }

    fun clear(context: Context) {
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .remove(KEY_SALT)
            .remove(KEY_CANCEL_HASH)
            .remove(KEY_DURESS_HASH)
            .apply()
    }
}

/**
 * FR-57: Automatic Privacy Zones (Auto-Bubble).
 * Selected saved places automatically turn on honest ~1 km Bubble mode on entry.
 */
object AutoBubbleStore {
    private const val KEY = "wf_auto_bubble_place_ids"

    fun loadIds(context: Context): Set<String> =
        EncryptedCheckInQueueStore(context.applicationContext).preferences
            .getStringSet(KEY, emptySet()).orEmpty().toSet()

    fun toggle(context: Context, placeId: String): Set<String> {
        val next = loadIds(context).toMutableSet()
        if (!next.add(placeId)) next.remove(placeId)
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .putStringSet(KEY, next)
            .apply()
        return next
    }

    fun shouldAutoEnableBubble(
        matchedPlaceId: String?,
        zonePlaceIds: Set<String>,
        circleBubbleEnabled: Boolean,
        myBubbleAllowed: Boolean,
    ): Boolean = circleBubbleEnabled && myBubbleAllowed && matchedPlaceId != null && matchedPlaceId in zonePlaceIds
}

/**
 * FR-34: Expiring read-only guest trip link for non-WithFam contacts.
 */
data class GuestTripLink(
    val token: String,
    val label: String,
    val expiresAtMs: Long,
    val createdAtMs: Long,
) {
    val url: String get() = "https://withfam-ec54d.web.app/trip/$token"
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs >= expiresAtMs
}

object GuestTripLinkStore {
    private const val KEY_TOKEN = "wf_guest_token"
    private const val KEY_LABEL = "wf_guest_label"
    private const val KEY_EXP = "wf_guest_exp_ms"
    private const val KEY_AT = "wf_guest_at_ms"
    private val rng = SecureRandom()

    /** High-entropy 128-bit URL-safe token (22 chars, unguessable). */
    fun generateToken(): String {
        val bytes = ByteArray(16).also(rng::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun load(context: Context): GuestTripLink? {
        val p = EncryptedCheckInQueueStore(context.applicationContext).preferences
        val token = p.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
        val exp = p.getLong(KEY_EXP, 0L)
        if (exp <= System.currentTimeMillis()) {
            clear(context)
            return null
        }
        return GuestTripLink(
            token = token,
            label = p.getString(KEY_LABEL, null).orEmpty().ifBlank { "Live trip" },
            expiresAtMs = exp,
            createdAtMs = p.getLong(KEY_AT, 0L),
        )
    }

    fun save(context: Context, link: GuestTripLink) {
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .putString(KEY_TOKEN, link.token)
            .putString(KEY_LABEL, link.label)
            .putLong(KEY_EXP, link.expiresAtMs)
            .putLong(KEY_AT, link.createdAtMs)
            .apply()
    }

    fun clear(context: Context) {
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .remove(KEY_TOKEN).remove(KEY_LABEL).remove(KEY_EXP).remove(KEY_AT)
            .apply()
    }

    fun buildShareMessage(who: String, link: GuestTripLink, zone: ZoneId = ZoneId.systemDefault()): String {
        val expLabel = DateTimeFormatter.ofPattern("h:mm a").withZone(zone).format(Instant.ofEpochMilli(link.expiresAtMs))
        return "$who shared a temporary WithFam trip link (${link.label}).\nExpires at $expLabel (revocable anytime):\n${link.url}"
    }
}

/**
 * FR-36: Multiple Circles directory foundation (keeps existing single-circle Firestore security intact).
 */
data class SavedCircleRecord(
    val id: String,
    val name: String,
    val isAdmin: Boolean,
    val lastActiveAtMs: Long,
)

object MultiCircleStore {
    private const val KEY = "wf_saved_circles_json"

    fun load(context: Context): List<SavedCircleRecord> {
        val raw = EncryptedCheckInQueueStore(context.applicationContext).preferences.getString(KEY, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                SavedCircleRecord(
                    id = id,
                    name = o.optString("name").ifBlank { "Family circle" },
                    isAdmin = o.optBoolean("isAdmin", false),
                    lastActiveAtMs = o.optLong("lastActiveAtMs", 0L),
                )
            }.sortedByDescending { it.lastActiveAtMs }
        }.getOrDefault(emptyList())
    }

    fun upsert(context: Context, id: String, name: String, isAdmin: Boolean, nowMs: Long = System.currentTimeMillis()): List<SavedCircleRecord> {
        val next = load(context).filterNot { it.id == id }.toMutableList()
        next.add(0, SavedCircleRecord(id, name.ifBlank { "Family circle" }, isAdmin, nowMs))
        val trimmed = next.take(10)
        val arr = JSONArray()
        trimmed.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("name", r.name)
                put("isAdmin", r.isAdmin)
                put("lastActiveAtMs", r.lastActiveAtMs)
            })
        }
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .putString(KEY, arr.toString())
            .apply()
        return trimmed
    }
}
