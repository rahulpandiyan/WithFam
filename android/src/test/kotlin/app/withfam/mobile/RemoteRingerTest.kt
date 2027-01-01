package app.withfam.mobile

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RemoteRingerTest {

    @Test
    fun `remote ringer honors opt-in, target UID, and freshness`() {
        val now = 1_700_000_000_000L
        // Disabled by owner -> NEVER rings
        assertFalse(RemoteRingerStore.shouldTriggerRing(false, "u1", "u1", now - 1000L, now))
        // Enabled but targeting someone else -> NEVER rings
        assertFalse(RemoteRingerStore.shouldTriggerRing(true, "u2", "u1", now - 1000L, now))
        // Enabled and targeting me, but stale (> 2 min delayed push) -> NEVER rings
        assertFalse(RemoteRingerStore.shouldTriggerRing(true, "u1", "u1", now - 180_000L, now))
        // Enabled, targeting me, and fresh -> RINGS
        assertTrue(RemoteRingerStore.shouldTriggerRing(true, "u1", "u1", now - 5_000L, now))
    }

    @Test
    fun `remote ringer enforces 60 second sender cooldown`() {
        val now = 1_700_000_000_000L
        assertTrue(RemoteRingerStore.canSendRing(0L, now))
        assertFalse(RemoteRingerStore.canSendRing(now - 20_000L, now))
        assertTrue(RemoteRingerStore.canSendRing(now - 65_000L, now))
    }
}
