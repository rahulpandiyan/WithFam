package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TravelStatusTest {
    @Test fun drivingWithMissingSpeedRejectsDriftAndGaps() {
        assertEquals(10.0, fallbackTravelSpeed(100f,10000L,6f,9f))
        assertNull(fallbackTravelSpeed(60f,8000L,19f,19f))
        assertNull(fallbackTravelSpeed(500f,60000L,5f,5f))
        assertNull(fallbackTravelSpeed(500f,5000L,5f,5f))
        assertEquals(Travel.WALK,Travel.estimate(1.4, Travel.RIDE))
        val detector = TripDetector()
        assertFalse(detector.observe(1000L,3.5,6f,Travel.CAR))
        assertTrue(detector.observe(7000L,3.5,6f,Travel.CAR))
    }

    @Test fun hintsAndStops() {
        assertEquals(Travel.CYCLE,Travel.estimate(6.0,Travel.CYCLE))
        assertEquals(Travel.RIDE,Travel.estimate(8.0))
        assertEquals(Travel.WALK,Travel.estimate(1.25))
        assertEquals(Travel.STILL,Travel.estimate(0.0,Travel.RIDE,Travel.CAR))
        assertEquals(Travel.CAR,Travel.estimate(11.0,null,Travel.CAR))
        assertNull(Travel.estimate(Double.NaN))
    }
    @Test fun startsOnSustainedTravelAndEndsAfterStops() {
        val t=TripDetector()
        assertFalse(t.observe(1000,9.0,5f,null))
        assertFalse(t.observe(3000,9.0,5f,null))
        assertTrue(t.observe(16000,9.0,5f,null))
        assertTrue(t.observe(31000,0.0,5f,null))
        assertTrue(t.observe(61000,0.0,5f,null))
        assertFalse(t.observe(212000,0.0,5f,null))
    }
    @Test fun rejectsRunsAndGaps() {
        val t=TripDetector()
        for(i in 1L..3L) assertFalse(t.observe(10000*i,6.0,5f,Travel.RUN))
        assertFalse(t.observe(50000,9.0,5f,null))
        assertFalse(t.observe(125000,9.0,5f,null))
        assertFalse(t.observe(135000,9.0,60f,null))
        assertFalse(t.observe(145000,9.0,5f,null))
    }
    @Test fun personalTrainingAbstainsUntilDistinctConfirmedTypes() {
        val m=PersonalModes()
        val car=DoubleArray(14){0.1}
        val bike=DoubleArray(14){1.1}
        repeat(6) { m.train(Travel.CAR,car) }
        assertNull(m.predict(car))
        repeat(6) { m.train(Travel.MOTO,bike) }
        val restored=PersonalModes(m.encode())
        assertEquals(Travel.CAR,restored.predict(car))
        assertEquals(Travel.MOTO,restored.predict(bike))
        assertNull(restored.predict(DoubleArray(14){.6}))
        assertNull(PersonalModes().predict(car))
    }
    @Test fun newForestWindowsUseExistingPersonalCenters() {
        val m=PersonalModes()
        val car=DoubleArray(14){.1}
        val bike=DoubleArray(23){1.1}
        repeat(6) { m.train(Travel.CAR,car); m.train(Travel.MOTO,bike) }
        val restored=PersonalModes(m.encode())
        assertEquals(Travel.CAR,restored.predict(car + DoubleArray(9){5.0}))
        assertEquals(Travel.MOTO,restored.predict(bike.copyOf(14)))
        assertNull(restored.predict(bike.copyOf(22)))
        assertNull(restored.predict(bike.apply { this[22]=Double.NaN }))
    }
    @Test fun foregroundRecoveryRespectsPowerAndIdle() {
        assertEquals(10000L,LocationPolicy.watchdog(180000,true,false))
        assertEquals(190000L,LocationPolicy.watchdog(180000,false,false))
        assertEquals(190000L,LocationPolicy.watchdog(180000,true,true))
        assertEquals(25000L,LocationPolicy.watchdog(5000,true,false))
    }
    @Test fun abruptModeChangesInvalidateOldSensorHints() {
        assertTrue(Travel.modeTransition(6.2,13.5))
        assertTrue(Travel.modeTransition(13.5,1.5))
        assertFalse(Travel.modeTransition(6.2,6.3))
        assertFalse(Travel.modeTransition(null,13.5))
    }
    @Test fun savedPlaceHidesSheetMovementWithoutChangingMapBadge() {
        val office=CirclePlace("1","Office",0.0,0.0,createdBy="self",createdByName="Test")
        val pin=Pin("self",0.0,0.0,5.0,java.time.Instant.EPOCH,1.45,90.0,travel=Travel.WALK)
        assertNull(pin.sheetMovement(0,office))
        assertNull(pin.sheetMovement(0,office,true))
        assertEquals("Walking",pin.travelLabel(0))
        assertEquals("Walking",pin.copy(speed=1.05).sheetMovement(0,null))
        assertEquals("Walking \u00b7 5 km/h \u00b7 E",pin.sheetMovement(0,null,true))
    }
    @Test fun resetAllowsImmediateNextTripAndNoisyFixesPreserveIdleTimer() {
        val t=TripDetector()
        assertFalse(t.observe(1000,9.0,5f,null))
        assertTrue(t.observe(7000,9.0,5f,null))
        // Start stopping at 10s, experience a noisy indoor fix at 90s, then confirm stop at 195s.
        assertTrue(t.observe(10000,0.0,5f,null))
        assertTrue(t.observe(90000,null,60f,null))
        assertFalse(t.observe(195000,0.0,5f,null))
        // Start another trip, reset manually, and verify it restarts immediately.
        assertFalse(t.observe(200000,9.0,5f,null))
        assertTrue(t.observe(206000,9.0,5f,null))
        t.reset()
        assertFalse(t.travelling)
        assertFalse(t.observe(207000,9.0,5f,null))
        assertTrue(t.observe(213000,9.0,5f,null))
    }
}
