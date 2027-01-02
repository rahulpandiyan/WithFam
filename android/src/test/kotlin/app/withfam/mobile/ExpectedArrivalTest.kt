package app.withfam.mobile

import java.time.ZonedDateTime
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ExpectedArrivalTest {
    private val now = ZonedDateTime.parse("2026-12-31T18:34:45+05:30[Asia/Kolkata]")

    @Test fun laterToday() {
        assertEquals(now.withHour(19).withMinute(5).withSecond(0), nextArrivalTime(now, 19 * 60 + 5))
    }
    @Test fun pastMinuteRollsToTomorrow() {
        assertEquals("2027-01-01", nextArrivalTime(now, 18 * 60 + 34).toLocalDate().toString())
        assertEquals(0, nextArrivalTime(now, 0).hour)
    }
    @Test fun invalidTimeRejected() {
        assertThrows(IllegalArgumentException::class.java) { nextArrivalTime(now, 1440) }
    }
    @Test fun remindersAreScopedToAdminCircleAndMember() {
        val key = expectedArrivalKey("a","c","m")
        assertNotEquals(key,expectedArrivalKey("b","c","m"))
        assertNotEquals(key,expectedArrivalKey("a","d","m"))
        assertNotEquals(key,expectedArrivalKey("a","c","n"))
    }
}
