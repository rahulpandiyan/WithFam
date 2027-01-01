package app.withfam.mobile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class Wave3ToolsTest {

    @Test
    fun `route deviation stays quiet on corridor and triggers after two off-route fixes`() {
        // Bengaluru: MG Road (12.9756, 77.6066) -> Indiranagar (12.9784, 77.6408)
        val sLat = 12.9756; val sLon = 77.6066
        val dLat = 12.9784; val dLon = 77.6408

        // On corridor (Ulsoor mid-way)
        val onRoute = RouteDeviationDetector.evaluate(sLat, sLon, dLat, dLon, 12.9772, 77.6240, 12.0, 0)
        assertFalse(onRoute.offRoute)
        assertEquals(0, onRoute.nextConsecutiveCount)

        // Poor GPS fix should not trigger or increment
        val noisy = RouteDeviationDetector.evaluate(sLat, sLon, dLat, dLon, 12.9400, 77.6240, 120.0, 1)
        assertFalse(noisy.offRoute)
        assertEquals(1, noisy.nextConsecutiveCount)

        // First far fix (~4 km south): increments count, does NOT alert yet
        val firstFar = RouteDeviationDetector.evaluate(sLat, sLon, dLat, dLon, 12.9400, 77.6240, 15.0, 0)
        assertFalse(firstFar.offRoute)
        assertEquals(1, firstFar.nextConsecutiveCount)
        assertTrue(firstFar.distanceMeters > 3000.0)

        // Second consecutive far fix: triggers quiet nudge
        val secondFar = RouteDeviationDetector.evaluate(sLat, sLon, dLat, dLon, 12.9380, 77.6240, 15.0, firstFar.nextConsecutiveCount)
        assertTrue(secondFar.offRoute)
        assertEquals(2, secondFar.nextConsecutiveCount)
    }

    @Test
    fun `daily check-in compares local calendar days accurately`() {
        val ist = ZoneId.of("Asia/Kolkata")
        val morning = ZonedDateTime.of(2027, 1, 1, 8, 15, 0, 0, ist).toInstant().toEpochMilli()
        val evening = ZonedDateTime.of(2027, 1, 1, 21, 0, 0, 0, ist).toInstant().toEpochMilli()
        val nextDay = ZonedDateTime.of(2027, 1, 2, 7, 0, 0, 0, ist).toInstant().toEpochMilli()
        assertTrue(isSameLocalDay(morning, evening, ist))
        assertFalse(isSameLocalDay(morning, nextDay, ist))

        val state = DailyCheckInState(seniorMode = true, lastDateIso = "2027-01-01", lastAtMs = morning)
        assertTrue(state.isCheckedInToday(evening, ist))
        assertFalse(state.isCheckedInToday(nextDay, ist))
    }

    @Test
    fun `invite preview detects expiry honestly`() {
        val now = 1_700_000_000_000L
        val valid = InvitePreview("ABC123", "Home", "Rahul", now - 1000L, now + 60_000L, paused = false)
        val expired = InvitePreview("OLD123", "Home", "Rahul", now - 10_000L, now - 1L, paused = false)
        assertFalse(valid.isExpired(now))
        assertTrue(expired.isExpired(now))
    }
}
