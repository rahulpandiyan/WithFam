package app.withfam.mobile

import java.time.Instant
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NearbyDistanceTest {
    private val home = CirclePlace("1","Home",0.0,0.0,100.0,"a","A")
    private val pin = Pin("b",0.0,0.01,5.0,Instant.EPOCH)

    @Test fun onlyRecentLocationsAreRanked() {
        assertNull(nearbyDistance(null,0,home))
        assertNull(nearbyDistance(pin,120001,home))
        assertNull(nearbyDistance(pin,-6000,home))
        assertEquals(1112.0,nearbyDistance(pin,120000,home)!!,1.0)
    }

    @Test fun changingPlaceChangesDistance() {
        assertEquals(0.0,nearbyDistance(pin,0,home.copy(lon=0.01))!!)
    }
}
