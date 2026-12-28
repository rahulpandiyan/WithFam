package app.withfam.server

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class FirebasePushRelayTest {
    @Test fun rideCheckIsNotAConfirmedCrash() {
        val p=PushPayload.from("ride","RIDE_CHECK","Test","untrusted")
        assertEquals("Check on Test",p.title)
        assertEquals("sos_alerts_v7",p.channelId)
        assertEquals(true,p.body.contains("unconfirmed"))
        assertFalse(p.body.contains("untrusted"))
        assertEquals("Test responded",PushPayload.from("reply","RIDE_REPLY","Test","").title)
    }

    @Test fun capsLifetimeAndRejectsStaleBacklog() {
        assertEquals(0L,pushLifetime(0L,300001L))
        assertEquals(280000L,pushLifetime(0L,20000L))
        assertEquals(300000L,pushLifetime(1000L,0L))
    }
    @Test
    fun formatsArrivalAndDeparturePayloads() {
        val sampleMs = java.time.ZonedDateTime.of(2026, 12, 27, 17, 55, 0, 0, java.time.ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
        val arrived = PushPayload.from("e1", "ARRIVED", "Rahul", "Home", observedAtMs = sampleMs)
        assertEquals("Rahul arrived at Home", arrived.title)
        assertEquals("Reached Home at 5:55 PM.", arrived.body)
        assertEquals("place_arrived_v7", arrived.channelId)
        assertEquals("wf_arrived", arrived.soundName)

        val left = PushPayload.from("e2", "DEPARTED", "Rahul", "Office", observedAtMs = sampleMs)
        assertEquals("Rahul left Office", left.title)
        assertEquals("Left Office at 5:55 PM.", left.body)
        assertEquals("place_departed_v7", left.channelId)
        assertEquals("wf_departed", left.soundName)

        val tripEnd = PushPayload.from("e4", "TRIP_END", "Rahul", "Home → Office: 4.8 km in 14 min · Avg 21 km/h · Top 42 km/h")
        assertEquals("Rahul finished a trip", tripEnd.title)
        assertEquals("Home → Office: 4.8 km in 14 min · Avg 21 km/h · Top 42 km/h", tripEnd.body)
        assertEquals("trip_summary_v4", tripEnd.channelId)
        assertEquals("wf_drive_complete", tripEnd.soundName)
    }

    @Test
    fun formatsSosPayloadWithHighPriorityChannel() {
        val sos = PushPayload.from("e3", "SOS", "Alice", "College")
        assertEquals("SOS from Alice", sos.title)
        assertEquals("sos_alerts_v7", sos.channelId)
        assertEquals("wf_alert", sos.soundName)
    }

    @Test
    fun relayStaysInactiveWithoutCredentials() {
        val relay = FirebasePushRelay(enabled = true, configuredPath = "")
        relay.start()
        assertFalse(relay.isActive())
        relay.stop()
    }
    @Test fun batteryNotificationRequiresCurrentMatchingState() {
        assertFalse(matchesPower("BATTERY_LOW",18,true))
        assertFalse(matchesPower("BATTERY_LOW",10,false))
        assertFalse(matchesPower("BATTERY_CRITICAL",21,false))
        assertFalse(matchesPower("CHARGING",55,false))
        // Charging status stays in-app only and never pushes a notification.
        assertFalse(matchesPower("CHARGING",8,true))
        assertEquals(true,matchesPower("BATTERY_CRITICAL",10,false))
        assertEquals(true,matchesPower("BATTERY_LOW",20,false))
        val notice=PushPayload.from("test","BATTERY_LOW","Sam","18")
        assertEquals("Sam has a low battery",notice.title)
        assertEquals("battery_updates_v4",notice.channelId)
        assertEquals("wf_low_battery",notice.soundName)
    }
}
