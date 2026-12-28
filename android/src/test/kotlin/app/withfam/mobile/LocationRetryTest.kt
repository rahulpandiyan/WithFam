package app.withfam.mobile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LocationRetryTest {
    @Test fun expiredPointDoesNotTriggerRapidReconnects() {
        assertEquals(listOf(60L,120L,240L,480L,480L),
            (0L..4L).map { locationRetryDelay(it,true) / 1000 })
        assertEquals(480000L,locationRetryDelay(Long.MAX_VALUE,true))
    }

    @Test fun networkRecoveryRemainsResponsive() {
        assertEquals(5000L,locationRetryDelay(0,false))
        assertEquals(60000L,locationRetryDelay(12,false))
    }
}
