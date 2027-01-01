package app.withfam.mobile

import java.time.Instant
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class LivePinTest {
    private val now = 2000000L
    private fun pin(age: Long) = Pin("subject", 13.0, 77.0, 10.0, Instant.ofEpochMilli(now-age))

    @Test fun freshFirestoreFixesRespectClockTolerance() {
        assertEquals(pin(1), freshLocation(pin(1), now))
        assertEquals(pin(-10000), freshLocation(pin(-10000), now))
        assertNull(freshLocation(pin(-10001), now))
    }

    @Test fun expiredPointsDisappear() {
        assertNull(freshLocation(pin(900000), now))
        assertNull(freshLocation(null, now))
        assertEquals(pin(899999), freshLocation(pin(899999), now))
    }
}
