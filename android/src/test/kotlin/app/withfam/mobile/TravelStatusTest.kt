package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TravelStatusTest {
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
}
