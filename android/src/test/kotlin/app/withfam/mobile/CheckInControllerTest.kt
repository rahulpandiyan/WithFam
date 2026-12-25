package app.withfam.mobile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class CheckInControllerTest {
    @Test
    fun `tap queues a check-in without location data`() {
        val c = CheckInController()
        val e = c.tapImOk(Instant.parse("2026-01-01T10:00:00Z"))
        assertEquals(1, c.pending.size)
        assertEquals(Delivery.QUEUED, c.delivery)
        assertEquals(e, c.pending[0])
    }

    @Test
    fun `pause purges queued events so they can never be sent`() {
        val c = CheckInController()
        c.tapImOk()
        c.pause()
        assertTrue(c.pending.isEmpty())
        assertTrue(c.paused)
    }

    @Test
    fun `accepted check-in clears queue and records confirmation`() {
        val c = CheckInController()
        val e = c.tapImOk()
        c.onAccepted(e.clientEventId)
        assertTrue(c.pending.isEmpty())
        assertEquals(Delivery.ACCEPTED, c.delivery)
        assertEquals(e.clientEventId, c.lastAccepted?.clientEventId)
    }

    @Test
    fun `late response cannot restore a paused check-in`() {
        val c = CheckInController()
        val event = c.tapImOk()
        c.pause()
        c.onAccepted(event.clientEventId)
        assertEquals(null, c.lastAccepted)
        assertEquals(null, c.delivery)
    }

    @Test
    fun `offline confirmation uses original time and preserves newer pending state`() {
        val c = CheckInController()
        val event = c.tapImOk(Instant.EPOCH, setOf(java.util.UUID.randomUUID()))
        c.tapImOk()
        c.onAccepted(event.clientEventId)
        assertEquals(event, c.lastAccepted)
        assertEquals(Delivery.QUEUED, c.delivery)
    }
}
