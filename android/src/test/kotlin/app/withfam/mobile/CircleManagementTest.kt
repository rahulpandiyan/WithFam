package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant

class CircleManagementTest {

    @Test
    fun `bubble cell center is deterministic for nearby jitter`() {
        val a = BubblePrivacy.cellCenter(12.9716, 77.5946)
        val b = BubblePrivacy.cellCenter(12.9791, 77.5992)
        assertEquals(a.first, b.first, 1e-9)
        assertEquals(a.second, b.second, 1e-9)
        assertEquals(12.975, a.first, 1e-9)
        assertEquals(77.595, a.second, 1e-9)
    }

    @Test
    fun `maskPin coarsens active bubbled peer and hides speed heading travel`() {
        val now = 1_700_000_000_000L
        val peer = Person(
            id = "peer-1",
            name = "Rahul",
            sharesLocation = true,
            bubbleAllowed = true,
            bubbleUntil = Instant.ofEpochMilli(now + 3_600_000L),
        )
        val raw = Pin(
            subject = "peer-1",
            lat = 12.9716,
            lon = 77.5946,
            accuracy = 8.0,
            time = Instant.ofEpochMilli(now),
            speed = 11.5,
            heading = 142.0,
            battery = 62,
            travel = Travel.MOTO,
            charging = false,
        )

        val masked = BubblePrivacy.maskPin(raw, peer, now)
        assertEquals(12.975, masked.lat, 1e-9)
        assertEquals(77.595, masked.lon, 1e-9)
        assertEquals(BubblePrivacy.BUBBLE_RADIUS_METERS, masked.accuracy, 1e-9)
        assertNull(masked.speed)
        assertNull(masked.heading)
        assertNull(masked.travel)
        assertEquals(62, masked.battery)
    }

    @Test
    fun `maskPin leaves self expired or disallowed bubble unmasked`() {
        val now = 1_700_000_000_000L
        val self = Person("self", "You", bubbleAllowed = true, bubbleUntil = Instant.ofEpochMilli(now + 60_000L))
        val expired = Person("p1", "A", bubbleAllowed = true, bubbleUntil = Instant.ofEpochMilli(now - 1_000L))
        val blocked = Person("p2", "B", bubbleAllowed = false, bubbleUntil = Instant.ofEpochMilli(now + 60_000L))

        val pinSelf = Pin("self", 12.9716, 77.5946, 10.0, Instant.ofEpochMilli(now), speed = 5.0, heading = 90.0)
        assertEquals(pinSelf, BubblePrivacy.maskPin(pinSelf, self, now))

        val pinExp = pinSelf.copy(subject = "p1")
        assertEquals(pinExp, BubblePrivacy.maskPin(pinExp, expired, now))

        val pinBlk = pinSelf.copy(subject = "p2")
        assertEquals(pinBlk, BubblePrivacy.maskPin(pinBlk, blocked, now))
    }

    @Test
    fun `family admin and self bubble permissions behave properly`() {
        val now = 1_700_000_000_000L
        val adminFamily = Family(
            id = "c1",
            name = "Home",
            people = emptyList(),
            grants = emptyList(),
            ownerUid = "u-admin",
            bubbleEnabled = true,
            myBubbleAllowed = true,
            myBubbleUntil = Instant.ofEpochMilli(now + 300_000L),
        )
        assertTrue(adminFamily.isAdmin("u-admin"))
        assertFalse(adminFamily.isAdmin("u-member"))
        assertTrue(adminFamily.canSelfBubble())
        assertTrue(adminFamily.isMyBubbleActive(now))

        val circleOff = adminFamily.copy(bubbleEnabled = false)
        assertFalse(circleOff.canSelfBubble())
        assertFalse(circleOff.isMyBubbleActive(now))

        val memberOff = adminFamily.copy(myBubbleAllowed = false)
        assertFalse(memberOff.canSelfBubble())
        assertFalse(memberOff.isMyBubbleActive(now))
    }
}
