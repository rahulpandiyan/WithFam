package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AutoTripTrackerTest {
    @Test
    fun startsTracksAndFinishesTripAutomatically() {
        val tracker = AutoTripTracker()
        val baseWall = 1_700_000_000_000L

        // Initial sustained movement from Home at ~36 km/h (10 m/s) for 6 seconds.
        val e1 = tracker.observe(
            elapsedMillis = 10_000L,
            wallTimeMillis = baseWall,
            lat = 12.9716,
            lon = 77.5946,
            speedMps = 10.0,
            accuracyMeters = 8f,
            travel = Travel.CAR,
            placeLabel = "Home",
        )
        assertNull(e1)
        assertNull(tracker.activeTrip)

        val e2 = tracker.observe(
            elapsedMillis = 16_000L,
            wallTimeMillis = baseWall + 6_000L,
            lat = 12.9722,
            lon = 77.5946,
            speedMps = 10.0,
            accuracyMeters = 8f,
            travel = Travel.CAR,
            placeLabel = null,
        )
        assertTrue(e2 is AutoTripEvent.Started)
        val started = (e2 as AutoTripEvent.Started).trip
        assertEquals("Home", started.startPlace)
        assertEquals("Car", started.mode)
        assertEquals(36, started.peakSpeedKmh)
        assertTrue(started.distanceMeters > 50.0)

        // Move ~550 m further north at 12 m/s (43 km/h).
        val e3 = tracker.observe(
            elapsedMillis = 60_000L,
            wallTimeMillis = baseWall + 50_000L,
            lat = 12.9772,
            lon = 77.5946,
            speedMps = 12.0,
            accuracyMeters = 8f,
            travel = Travel.CAR,
            placeLabel = null,
        )
        assertTrue(e3 is AutoTripEvent.Updated)
        val updated = (e3 as AutoTripEvent.Updated).trip
        assertEquals(43, updated.peakSpeedKmh)
        assertTrue(updated.distanceMeters > 500.0)

        // Reject absurd 5 km single-sample GPS jump while still updating speed.
        val eJump = tracker.observe(
            elapsedMillis = 65_000L,
            wallTimeMillis = baseWall + 55_000L,
            lat = 13.0272,
            lon = 77.5946,
            speedMps = 12.0,
            accuracyMeters = 8f,
            travel = Travel.CAR,
            placeLabel = null,
        )
        assertTrue(eJump is AutoTripEvent.Updated)
        assertTrue((eJump as AutoTripEvent.Updated).trip.distanceMeters < 1000.0)

        // Come to rest at Office for 3+ minutes -> auto-finishes.
        val stop1 = tracker.observe(
            elapsedMillis = 70_000L,
            wallTimeMillis = baseWall + 60_000L,
            lat = 12.9773,
            lon = 77.5946,
            speedMps = 0.0,
            accuracyMeters = 8f,
            travel = Travel.STILL,
            placeLabel = "Office",
        )
        assertTrue(stop1 is AutoTripEvent.Updated)

        val finished = tracker.observe(
            elapsedMillis = 255_000L,
            wallTimeMillis = baseWall + 245_000L,
            lat = 12.9773,
            lon = 77.5946,
            speedMps = 0.0,
            accuracyMeters = 8f,
            travel = Travel.STILL,
            placeLabel = "Office",
        )
        assertTrue(finished is AutoTripEvent.Finished)
        val done = (finished as AutoTripEvent.Finished).trip
        assertEquals("Home", done.startPlace)
        assertEquals("Office", done.endPlace)
        assertEquals(0, done.currentSpeedKmh)
        assertNotNull(done.endedAt)
        assertNull(tracker.activeTrip)
    }

    @Test
    fun dropsTinyFalsePositiveTripUnderMinDistance() {
        val tracker = AutoTripTracker(minCompletedDistanceMeters = 150.0)
        val t0 = 1_700_000_000_000L

        tracker.observe(1_000L, t0, 12.9716, 77.5946, 8.0, 5f, Travel.RIDE, "Home")
        val started = tracker.observe(7_000L, t0 + 6_000L, 12.9719, 77.5946, 8.0, 5f, Travel.RIDE, null)
        assertTrue(started is AutoTripEvent.Started)

        tracker.observe(12_000L, t0 + 11_000L, 12.9719, 77.5946, 0.0, 5f, Travel.STILL, null)
        val ended = tracker.observe(200_000L, t0 + 199_000L, 12.9719, 77.5946, 0.0, 5f, Travel.STILL, null)
        assertNull(ended)
        assertNull(tracker.activeTrip)
    }

    @Test
    fun suppressesStationaryGpsSpeedNoise() {
        // Stationary GPS drift (~1.8–4.7 km/h) must always clamp to 0 km/h.
        assertEquals(0, cleanSpeedKmh(0.55, 8f))
        assertEquals(0, cleanSpeedKmh(0.9, 10f))
        assertEquals(0, cleanSpeedKmh(1.3, 10f))
        assertEquals(0, cleanSpeedKmh(1.5, 18f)) // looser accuracy needs higher floor
        assertEquals(0, cleanSpeedKmh(12.0, 35f)) // poor accuracy rejected completely
        assertEquals(36, cleanSpeedKmh(10.0, 8f))
    }
}
