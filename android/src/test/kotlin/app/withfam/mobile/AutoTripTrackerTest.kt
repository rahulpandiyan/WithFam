package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AutoTripTrackerTest {
    @Test fun detectsDriveFromTwoAccurateSegmentsWithoutSpeedSensor() {
        val tracker = AutoTripTracker()
        fun sample(t: Long, lat: Double, distance: Float) {
            val speed = fallbackTravelSpeed(distance, 10000L, 6f, 6f)
            tracker.observe(t, 1700000000000L+t, lat, 77.5, speed, 6f, Travel.estimate(speed), null)
        }
        sample(10000,13.0,8f)
        sample(20000,13.0009,100f)
        assertNull(tracker.activeTrip)
        sample(30000,13.0018,100f)
        assertEquals("Driving", tracker.activeTrip?.mode)
        assertEquals(36, tracker.activeTrip?.peakSpeedKmh)
    }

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

    @Test
    fun finishingTripResetsDetectorSoNextTripStartsImmediately() {
        val tracker = AutoTripTracker()
        val t0 = 1_700_000_000_000L

        // Trip 1: Home -> College.
        tracker.observe(10_000L, t0, 12.9716, 77.5946, 10.0, 8f, Travel.MOTO, "Home")
        val firstStart = tracker.observe(16_000L, t0 + 6_000L, 12.9722, 77.5946, 10.0, 8f, Travel.MOTO, null)
        assertTrue(firstStart is AutoTripEvent.Started)
        tracker.observe(45_000L, t0 + 35_000L, 12.9760, 77.5946, 10.0, 8f, Travel.MOTO, "College")

        // Finish Trip 1 (manually or on ARRIVED at College).
        val firstEnd = tracker.finishNow(t0 + 40_000L, "College")
        assertTrue(firstEnd is AutoTripEvent.Finished)
        assertEquals("College", (firstEnd as AutoTripEvent.Finished).trip.endPlace)
        assertNull(tracker.activeTrip)

        // Immediately leave College -> Trip 2 must start without waiting 3 min at rest.
        assertNull(tracker.observe(60_000L, t0 + 50_000L, 12.9761, 77.5946, 10.0, 8f, Travel.MOTO, "College"))
        val secondStart = tracker.observe(66_000L, t0 + 56_000L, 12.9767, 77.5946, 10.0, 8f, Travel.MOTO, null)
        assertTrue(secondStart is AutoTripEvent.Started)
        assertEquals("College", (secondStart as AutoTripEvent.Started).trip.startPlace)
    }

    @Test
    fun autoFinishesAtSavedPlaceOnNoisyIndoorFixesAndRestartsNextTrip() {
        val tracker = AutoTripTracker()
        val t0 = 1_700_000_000_000L

        tracker.observe(10_000L, t0, 12.9716, 77.5946, 10.0, 8f, Travel.CAR, "Home")
        assertTrue(tracker.observe(16_000L, t0 + 6_000L, 12.9722, 77.5946, 10.0, 8f, Travel.CAR, null) is AutoTripEvent.Started)
        tracker.observe(50_000L, t0 + 40_000L, 12.9760, 77.5946, 10.0, 8f, Travel.CAR, "College")

        // User walks indoors at College: GPS degrades to accuracy 65 m and speed becomes null.
        assertNull(tracker.observe(90_000L, t0 + 80_000L, 12.9760, 77.5946, null, 65f, null, "College"))
        val ended = tracker.observe(235_000L, t0 + 225_000L, 12.9760, 77.5946, null, 65f, null, "College")
        assertTrue(ended is AutoTripEvent.Finished)
        assertEquals("College", (ended as AutoTripEvent.Finished).trip.endPlace)
        assertNull(tracker.activeTrip)

        // Leaving College later starts a brand new trip cleanly.
        assertNull(tracker.observe(300_000L, t0 + 290_000L, 12.9761, 77.5946, 9.0, 8f, Travel.CAR, "College"))
        assertTrue(tracker.observe(306_000L, t0 + 296_000L, 12.9767, 77.5946, 9.0, 8f, Travel.CAR, null) is AutoTripEvent.Started)
    }

    @Test
    fun autoFinishesAtSavedPlaceAfterTwoMinutesStationary() {
        val tracker = AutoTripTracker()
        val t0 = 1_700_000_000_000L

        tracker.observe(10_000L, t0, 12.9716, 77.5946, 10.0, 8f, Travel.CAR, "Home")
        assertTrue(tracker.observe(16_000L, t0 + 6_000L, 12.9722, 77.5946, 10.0, 8f, Travel.CAR, null) is AutoTripEvent.Started)
        tracker.observe(50_000L, t0 + 40_000L, 12.9760, 77.5946, 10.0, 8f, Travel.CAR, "College")

        // Stopped at College with clean GPS for 2+ min -> auto-ends cleanly.
        assertTrue(tracker.observe(60_000L, t0 + 50_000L, 12.9760, 77.5946, 0.0, 8f, Travel.STILL, "College") is AutoTripEvent.Updated)
        val ended = tracker.observe(175_000L, t0 + 165_000L, 12.9760, 77.5946, 0.0, 8f, Travel.STILL, "College")
        assertTrue(ended is AutoTripEvent.Finished)
        assertEquals("College", (ended as AutoTripEvent.Finished).trip.endPlace)
    }

    @Test
    fun parsesSharedTripEndEventsForFamilyMembers() {
        val now = java.time.Instant.ofEpochMilli(1_700_000_000_000L)
        val full = parseCircleTripEvent(
            CircleEvent("e1", "c1", "u2", "Rahul", "TRIP_END", "", "Home → Office: 6.1 km in 28 min · Avg 13 km/h · Top 42 km/h", now),
        )
        assertNotNull(full)
        assertEquals("Home → Office", full!!.title)
        assertEquals("u2", full.subjectUid)
        assertEquals(6100.0, full.distanceMeters, 0.1)
        assertEquals(28, full.durationMinutes)
        assertEquals(13, full.avgSpeedKmh)
        assertEquals(42, full.peakSpeedKmh)

        val meters = parseCircleTripEvent(
            CircleEvent("e2", "c1", "u3", "Priya", "TRIP_END", "", "From College: 850 m in 5 min · Top 24 km/h", now),
        )
        assertNotNull(meters)
        assertEquals("From College", meters!!.title)
        assertEquals(850.0, meters.distanceMeters, 0.1)
        assertEquals(5, meters.durationMinutes)
        assertEquals(0, meters.avgSpeedKmh)
        assertEquals(24, meters.peakSpeedKmh)

        val nonTrip = parseCircleTripEvent(
            CircleEvent("e3", "c1", "u2", "Rahul", "ARRIVED", "p1", "Home", now),
        )
        assertNull(nonTrip)
    }

    @Test
    fun prunesTripsOlderThan30Days() {
        val now = 1_700_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        val recent = AutoTrip(
            id = "recent",
            startedAt = now - 5 * dayMs,
            endedAt = now - 5 * dayMs + 600_000L,
            startLat = 12.97,
            startLon = 77.59,
            endLat = 12.98,
            endLon = 77.60,
            distanceMeters = 1800.0,
        )
        val boundary = AutoTrip(
            id = "day29",
            startedAt = now - 29 * dayMs,
            endedAt = now - 29 * dayMs + 600_000L,
            startLat = 12.97,
            startLon = 77.59,
            endLat = 12.98,
            endLon = 77.60,
            distanceMeters = 1200.0,
        )
        val old = AutoTrip(
            id = "day31",
            startedAt = now - 31 * dayMs,
            endedAt = now - 31 * dayMs + 600_000L,
            startLat = 12.97,
            startLon = 77.59,
            endLat = 12.98,
            endLon = 77.60,
            distanceMeters = 2500.0,
        )
        val kept = pruneTripsOlderThan30Days(listOf(old, boundary, recent), now)
        assertEquals(listOf("recent", "day29"), kept.map { it.id })
    }
}
