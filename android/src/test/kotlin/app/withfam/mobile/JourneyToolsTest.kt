package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class JourneyToolsTest {
    private val current = AutoTrip("now",0,startLat=12.0,startLon=77.0,endLat=12.01,endLon=77.0,
        distanceMeters=1100.0,peakSpeedKmh=28)
    private val first = current.copy(id="a",endedAt=300000L,mode=Travel.AUTO.badge,points=listOf(12.01 to 77.0))
    private val second = first.copy(id="b")

    @Test fun requiresTwoDistinctConsistentCorrections() {
        assertNull(commutePrediction(current,listOf(first,first)))
        assertNull(commutePrediction(current,listOf(first,second.copy(mode=Travel.CAR.badge))))
        for (mode in listOf(Travel.MOTO,Travel.AUTO,Travel.RAIL,Travel.BUS)) {
            assertEquals(mode,commutePrediction(current,listOf(first,second).map { it.copy(mode=mode.badge) }))
        }
    }

    @Test fun abstainsAfterDetourOrSpeedChange() {
        val history = listOf(first,second)
        assertNull(commutePrediction(current.copy(endLat=12.1),history))
        assertNull(commutePrediction(current.copy(startLon=77.1),history))
        assertNull(commutePrediction(current.copy(peakSpeedKmh=70),history))
        assertNull(commutePrediction(current.copy(distanceMeters=300.0),history))
    }
}
