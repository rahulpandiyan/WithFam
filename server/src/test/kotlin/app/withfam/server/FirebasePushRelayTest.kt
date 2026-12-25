package app.withfam.server

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class FirebasePushRelayTest {
    @Test fun rideCheckIsNotAConfirmedCrash() {
        val p=PushPayload.from("ride","RIDE_CHECK","Test","untrusted")
        assertEquals("Check on Test",p.title)
        assertEquals("sos_alerts_v4",p.channelId)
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
        val arrived = PushPayload.from("e1", "ARRIVED", "Rahul", "Home")
        assertEquals("Rahul arrived at Home", arrived.title)
        assertEquals("Checked in at Home.", arrived.body)
        assertEquals("place_arrived_v4", arrived.channelId)
        assertEquals("wf_arrived", arrived.soundName)

        val left = PushPayload.from("e2", "DEPARTED", "Rahul", "Office")
        assertEquals("Rahul left Office", left.title)
        assertEquals("Checked out of Office.", left.body)
        assertEquals("place_departed_v4", left.channelId)
        assertEquals("wf_departed", left.soundName)
    }

    @Test
    fun formatsSosPayloadWithHighPriorityChannel() {
        val sos = PushPayload.from("e3", "SOS", "Alice", "College")
        assertEquals("SOS from Alice", sos.title)
        assertEquals("sos_alerts_v4", sos.channelId)
        assertEquals("wf_alert", sos.soundName)
    }

    @Test
    fun relayStaysInactiveWithoutCredentials() {
        val relay = FirebasePushRelay(enabled = true, configuredPath = "")
        relay.start()
        assertFalse(relay.isActive())
        relay.stop()
    }
}
