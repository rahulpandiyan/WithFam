package app.withfam.mobile

import java.time.Instant
import java.util.UUID

/** Manual status-only check-in. No coordinates are ever attached (PRD FR-06). */
data class CheckIn(val clientEventId: UUID, val observedAt: Instant, val placeLabel: String? = null)

enum class Delivery { QUEUED, ACCEPTED, EXPIRED }

/**
 * Device-side queue state machine for Phase 1.
 * Pause/revoke purges queued events locally, so a queued "I'm OK" can never
 * reach a recipient after the owner stops sharing (mirrors server-side checks).
 */
class CheckInController {
    private val queue = mutableListOf<CheckIn>()
    var paused: Boolean = false
        private set
    var lastAccepted: CheckIn? = null
        private set
    var delivery: Delivery? = null
        private set

    val pending: List<CheckIn> get() = queue.toList()

    fun tapImOk(now: Instant = Instant.now()): CheckIn {
        check(!paused) { "sharing is paused" }
        val event = CheckIn(UUID.randomUUID(), now)
        queue += event
        delivery = Delivery.QUEUED
        return event
    }

    /** Called when the server acknowledges an event. */
    fun onAccepted(clientEventId: UUID) {
        queue.removeAll { it.clientEventId == clientEventId }
        lastAccepted = CheckIn(clientEventId, Instant.now())
        delivery = Delivery.ACCEPTED
    }

    fun pause() {
        paused = true
        queue.clear()
        delivery = null
    }

    fun resume() {
        paused = false
    }
}
