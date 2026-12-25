package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RideEvidenceTest {
    private fun sequence(moving: Boolean=true, interrupted: Boolean=false): RideEvidence {
        val ride=RideEvidence()
        if(moving) ride.fix(1000,11.0,5f)
        ride.fix(16000,11.0,5f)
        ride.sample(17000,36.0,5.0)
        for(i in 1..110) if(!interrupted || i>15) ride.sample(17000+i*20L,9.8,.04)
        return ride
    }
    @Test fun requiresTwoFreshStopsAndDeduplicates() {
        val e=sequence()
        assertFalse(e.fix(25000,.1,5f))
        assertFalse(e.fix(25000,.1,5f))
        assertTrue(e.fix(35000,.1,5f))
        assertFalse(e.fix(45000,.1,5f))
    }
    @Test fun rejectsDropsSensorGapsAndContinuedTravel() {
        for(e in listOf(sequence(false),sequence(interrupted=true))) {
            assertFalse(e.fix(25000,.1,5f))
            assertFalse(e.fix(35000,.1,5f))
        }
        val e=sequence()
        assertFalse(e.fix(25000,8.0,5f))
        assertFalse(e.fix(35000,.1,5f))
        assertFalse(e.fix(45000,.1,5f))
    }
    @Test fun staleOrUnreliableFixesCannotConfirm() {
        val e=sequence()
        assertFalse(e.fix(25000,.1,60f))
        assertFalse(e.fix(35000,.1,5f))
        assertFalse(e.fix(45000,.1,5f))
        val delayed=sequence()
        assertFalse(delayed.fix(57000,.1,5f))
        assertFalse(delayed.fix(67000,.1,5f))
    }
    @Test fun checkNeedsConsentAndExpiredForegroundCountdown() {
        assertEquals(RideAction.WAIT,rideAction(1,true,true,false))
        assertEquals(RideAction.CANCEL,rideAction(0,false,true,false))
        assertEquals(RideAction.CANCEL,rideAction(-6000,true,true,false))
        assertEquals(RideAction.PROMPT_ONLY,rideAction(0,true,false,false))
        assertEquals(RideAction.PROMPT_ONLY,rideAction(0,true,true,true))
        assertEquals(RideAction.ASK_CIRCLE,rideAction(0,true,true,false))
    }
    @Test fun summaryIncludesSignalGapsAndSkipsBadSpeed() {
        val r=RideSummary(1000)
        assertTrue(r.finish(11000).contains("No reliable"))
        r.record(4000,10.0,5f)
        r.record(12000,50.0,60f)
        r.record(31000,9.0,4f)
        assertEquals("0 min 33 s · Peak 36 km/h · 2 reliable speed readings · Longest gap 27 s",r.finish(34000))
        assertTrue(r.finish(101000).endsWith("gap 70 s"))
    }
    @Test fun overlappingVehiclesUseOneLabel() {
        assertEquals("Motorized travel", TravelMode.grouped(listOf(-4.0,-4.0,1.0,1.0,1.0)))
        assertEquals("Cycling",TravelMode.grouped(listOf(0.0,8.0,0.0,0.0,0.0)))
        assertNull(TravelMode.grouped(listOf(0.0,0.0,0.0,0.0,0.0)))
    }
    @Test fun modeRejectsInvalidOrStillWindows() {
        assertNull(TravelMode.estimate(DoubleArray(80){9.81}))
        assertNull(TravelMode.estimate(DoubleArray(80){Double.NaN}))
        assertNull(TravelMode.estimate(DoubleArray(79)))
    }
}
