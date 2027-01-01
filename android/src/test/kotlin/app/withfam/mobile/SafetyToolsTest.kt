package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class SafetyToolsTest {

    @Test
    fun `formatLastSeenContext gives honest battery and bubble context`() {
        assertEquals("Bubble · ~1 km · 10 min ago", formatLastSeenContext(600, 50, false, bubbled = true))
        val reserve = formatLastSeenContext(900, 12, false, bubbled = false, matchedPlaceLabel = "Home")
        assertTrue(reserve.contains("Last seen at Home"))
        assertTrue(reserve.contains("Battery 12% (updates paused)"))
        assertFalse(reserve.contains("safe", ignoreCase = true))

        val low = formatLastSeenContext(300, 18, false, bubbled = false)
        assertTrue(low.contains("Low battery 18%"))
        assertFalse(low.contains("paused"))
    }

    @Test
    fun `buildOfflineSosSmsBody includes plate battery and maps link`() {
        val fix = Pin("self", 12.9716, 77.5946, 12.0, Instant.ofEpochMilli(1_700_000_000_000L), battery = 42)
        val vehicle = VehicleSafetyCard("KA 01 AB 1234", "Auto near metro")
        val sms = buildOfflineSosSmsBody("Rahul", fix, "Indiranagar", vehicle, zone = ZoneId.of("Asia/Kolkata"))
        assertTrue(sms.contains("SOS from Rahul"))
        assertTrue(sms.contains("Near: Indiranagar"))
        assertTrue(sms.contains("Vehicle: KA 01 AB 1234 (Auto near metro)"))
        assertTrue(sms.contains("Battery: 42%"))
        assertTrue(sms.contains("https://maps.google.com/?q=12.971600,77.594600"))
    }

    @Test
    fun `excludePassengerHabitEvents drops events during passenger trips`() {
        val t1 = AutoTrip("trip-1", 1000L, 5000L, startLat = 0.0, startLon = 0.0, endLat = 0.0, endLon = 0.0)
        val t2 = AutoTrip("trip-2", 10_000L, 20_000L, startLat = 0.0, startLon = 0.0, endLat = 0.0, endLon = 0.0)
        val events = listOf(
            HabitEvent(DrivingHabit.OVERSPEEDING, 2500L),
            HabitEvent(DrivingHabit.SUDDEN_BRAKE, 12_000L),
            HabitEvent(DrivingHabit.QUICK_PICKUP, 25_000L),
        )
        val filtered = excludePassengerHabitEvents(events, listOf(t1, t2), setOf("trip-1"))
        assertEquals(2, filtered.size)
        assertTrue(filtered.none { it.atMillis == 2500L })
    }

    @Test
    fun `formatAlertAckSummary summarizes owners clearly`() {
        assertNull(formatAlertAckSummary(emptyList()))
        assertEquals(
            "Seen by Amma · Checking on them",
            formatAlertAckSummary(listOf(AlertAck("e1", "u1", "Amma"))),
        )
        assertEquals(
            "Seen by Amma & Rahul · Checking on them",
            formatAlertAckSummary(listOf(AlertAck("e1", "u1", "Amma"), AlertAck("e1", "u2", "Rahul"))),
        )
        assertEquals(
            "Seen by Amma +2 · Checking on them",
            formatAlertAckSummary(
                listOf(AlertAck("e1", "u1", "Amma"), AlertAck("e1", "u2", "Rahul"), AlertAck("e1", "u3", "Dad"))
            ),
        )
    }

    @Test
    fun `safety check timer formats countdown and expiry accurately`() {
        val timer = SafetyCheckTimer(endAtMs = 1_000_000L, note = "Walk home", startedAtMs = 100_000L)
        assertFalse(timer.isExpired(900_000L))
        assertEquals("01:40", formatCountdownMmSs(timer.remainingMillis(900_000L)))
        assertTrue(timer.isExpired(1_000_000L))
        assertEquals("00:00", formatCountdownMmSs(timer.remainingMillis(1_050_000L)))
    }

    @Test
    fun `medical id card summarizes cleanly`() {
        assertTrue(MedicalIdCard().isEmpty)
        assertEquals("ICE health card", MedicalIdCard().summary)
        val populated = MedicalIdCard(bloodGroup = "O+", allergies = "Penicillin")
        assertFalse(populated.isEmpty)
        assertEquals("Blood O+ · Allergies: Penicillin", populated.summary)
    }
}
