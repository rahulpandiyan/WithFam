package app.withfam.mobile

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID
import java.util.Base64

/** Manual status-only check-in. No coordinates are ever attached (PRD FR-06). */
data class CheckIn(val clientEventId: UUID, val observedAt: Instant, val placeLabel: String? = null, val grantIds: Set<UUID> = emptySet())

enum class Delivery { QUEUED, ACCEPTED, EXPIRED }

interface CheckInQueueStore {
    fun load(): List<CheckIn>
    fun save(events: List<CheckIn>)
    fun clear()
}

class EncryptedCheckInQueueStore(context: Context) : CheckInQueueStore {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()
    val preferences = EncryptedSharedPreferences.create(
        context,
        "withfam_checkin_queue",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    override fun load(): List<CheckIn> = preferences.getString("events", null)
        ?.lineSequence()
        ?.filter { it.isNotBlank() }
        ?.map { line ->
            val fields = line.split('|')
            val placeLabel = decode(fields.getOrNull(2))
            CheckIn(
                UUID.fromString(decode(fields[0])!!),
                Instant.parse(decode(fields[1])!!),
                placeLabel,
                fields.getOrNull(3).orEmpty().split(",").filter(String::isNotEmpty).map(UUID::fromString).toSet(),
            )
        }
        ?.toList()
        ?: emptyList()

    override fun save(events: List<CheckIn>) {
        preferences.edit().putString("events", events.joinToString("\n") {
            "${encode(it.clientEventId.toString())}|${encode(it.observedAt.toString())}|${encode(it.placeLabel)}|${it.grantIds.joinToString(",")}"
        }).apply()
    }

    override fun clear() {
        preferences.edit().remove("events").apply()
    }

    private fun encode(value: String?): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(
            (value ?: "").toByteArray(StandardCharsets.UTF_8),
        )

    private fun decode(value: String?): String? {
        if (value.isNullOrEmpty()) return null
        return String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)
    }
}

/**
 * Device-side queue state machine for Phase 1.
 * Pause/revoke purges queued events locally, so a queued "I'm OK" can never
 * reach a recipient after the owner stops sharing (mirrors server-side checks).
 */
class CheckInController(private val store: CheckInQueueStore? = null) {
    private val queue = store?.load()?.toMutableList() ?: mutableListOf()
    var paused: Boolean = false
        private set
    var lastAccepted: CheckIn? = null
        private set
    var delivery: Delivery? = null
        private set

    val pending: List<CheckIn> get() = queue.toList()

    fun tapImOk(now: Instant = Instant.now(), grantIds: Set<UUID> = emptySet()): CheckIn {
        check(!paused) { "sharing is paused" }
        check(queue.size < 20)
        val event = CheckIn(UUID.randomUUID(), now, grantIds = grantIds)
        queue += event
        store?.save(queue)
        delivery = Delivery.QUEUED
        return event
    }

    /** Called when the server acknowledges an event. */
    fun onAccepted(clientEventId: UUID) {
        val event = queue.find { it.clientEventId == clientEventId } ?: return
        queue.remove(event)
        store?.save(queue)
        lastAccepted = event
        delivery = if (queue.isEmpty()) Delivery.ACCEPTED else Delivery.QUEUED
    }

    fun discard(event: CheckIn) {
        if (queue.remove(event)) {
            store?.save(queue)
            delivery = if (queue.isEmpty()) Delivery.EXPIRED else Delivery.QUEUED
        }
    }

    fun pause() {
        paused = true
        queue.clear()
        store?.clear()
        delivery = null
    }

    fun resume() {
        paused = false
    }
}
