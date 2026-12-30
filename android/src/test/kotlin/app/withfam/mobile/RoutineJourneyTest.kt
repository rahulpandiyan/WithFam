package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class RoutineJourneyTest {
    val zone = ZoneId.of("Asia/Kolkata")
    val now = Instant.parse("2026-12-30T06:30:00Z").toEpochMilli()
    val home = SavedPlace("home","Home",13.0,77.0)
    val trip = AutoTrip("now",now-300000,startLat=12.95,startLon=77.0,endLat=12.96,endLon=77.0,
        distanceMeters=1100.0,currentSpeedKmh=26,mode=Travel.MOTO.badge)
    val history = (1..2).map { n ->
        val start = trip.startedAt-86400000L*n
        trip.copy(id=n.toString(),startedAt=start,endedAt=start+1500000,endLat=13.0,
            points=listOf(12.96 to 77.0))
    }
    val samples = (1..10).map { ArrivalSample("me","Me","home","Home",now-86400000L*it+1200000) }

    @Test fun usesExistingPatternAndOnlyMySamples() {
        val one = history.take(1)
        val p = predictRoutine("me",trip,listOf(home),one,samples,now,zone)!!
        assertEquals(now+1200000,p.eta)
        assertEquals(now+2400000,p.due)
        assertNull(predictRoutine("someone",trip,listOf(home),one,samples,now,zone))
        assertNull(predictRoutine("me",trip,listOf(home),emptyList(),samples,now,zone))
    }

    @Test fun defaultsToRepeatedRouteAndRejectsAmbiguousOrDivergingTrips() {
        val p = predictRoutine("me",trip,listOf(home),history,emptyList(),now,zone)!!
        assertEquals(now+1500000,p.due)
        assertNull(predictRoutine("me",trip,listOf(home,home.copy(id="other")),history,samples,now,zone))
        assertNull(predictRoutine("me",trip.copy(endLat=12.94),listOf(home),history,samples,now,zone))
        assertNull(predictRoutine("me",trip.copy(currentSpeedKmh=0),listOf(home),history,samples,now,zone))
        assertEquals(5,rideGrace(Travel.CAR.badge,now+36000000L,zone))
        assertEquals(10,rideGrace(Travel.CAR.badge,now,zone))
    }
}
