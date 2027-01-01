package app.withfam.mobile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId

class Wave4ToolsTest {

    @Test
    fun `duress and cancel PIN verify safely with salted hash`() {
        val salt = "test-salt-123"
        val cancelHash = DuressPinStore.hashPin("2580", salt)
        val duressHash = DuressPinStore.hashPin("9911", salt)
        assertNotEquals(cancelHash, duressHash)
        assertEquals(PinVerifyResult.SAFE_CANCEL, DuressPinStore.verifyPinInput("2580", salt, cancelHash, duressHash))
        assertEquals(PinVerifyResult.DURESS_SILENT_SOS, DuressPinStore.verifyPinInput("9911", salt, cancelHash, duressHash))
        assertEquals(PinVerifyResult.INVALID, DuressPinStore.verifyPinInput("0000", salt, cancelHash, duressHash))
        assertEquals(PinVerifyResult.INVALID, DuressPinStore.verifyPinInput("12", salt, cancelHash, duressHash))
        assertEquals(PinVerifyResult.NONE, DuressPinStore.verifyPinInput("2580", salt, null, null))
    }

    @Test
    fun `auto bubble activates only for selected saved places when allowed`() {
        val zones = setOf("gym", "hostel")
        assertTrue(AutoBubbleStore.shouldAutoEnableBubble("gym", zones, circleBubbleEnabled = true, myBubbleAllowed = true))
        assertFalse(AutoBubbleStore.shouldAutoEnableBubble("home", zones, circleBubbleEnabled = true, myBubbleAllowed = true))
        assertFalse(AutoBubbleStore.shouldAutoEnableBubble("gym", zones, circleBubbleEnabled = false, myBubbleAllowed = true))
        assertFalse(AutoBubbleStore.shouldAutoEnableBubble("gym", zones, circleBubbleEnabled = true, myBubbleAllowed = false))
        assertFalse(AutoBubbleStore.shouldAutoEnableBubble(null, zones, circleBubbleEnabled = true, myBubbleAllowed = true))
    }

    @Test
    fun `guest trip link generates high-entropy token and tracks expiry`() {
        val t1 = GuestTripLinkStore.generateToken()
        val t2 = GuestTripLinkStore.generateToken()
        assertTrue(t1.length >= 22)
        assertNotEquals(t1, t2)

        val now = 1_700_000_000_000L
        val active = GuestTripLink(t1, "Cab to airport", now + 3_600_000L, now)
        assertFalse(active.isExpired(now))
        assertTrue(active.isExpired(now + 3_600_000L))
        val msg = GuestTripLinkStore.buildShareMessage("Rahul", active, ZoneId.of("Asia/Kolkata"))
        assertTrue(msg.contains("Cab to airport"))
        assertTrue(msg.contains(active.url))
    }
}
