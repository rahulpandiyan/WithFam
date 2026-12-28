package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ArrivalEngineTest {
    private val home = SavedPlace(
        id = "home",
        label = "Home",
        lat = 12.9716,
        lon = 77.5946,
        entryRadiusMeters = 100.0,
        exitRadiusMeters = 130.0,
        dwellMillis = 90_000L,
        maxGapMillis = 120_000L,
    )

    @Test fun confirmsArrivalAfterDwellAndDeduplicates() {
        val engine = ArrivalEngine(home)
        // First fix inside: d=0, a=15 -> d+a=15 <= 100 (candidate started)
        assertNull(engine.evaluate(GeoFix(12.9716, 77.5946, 15f, 1_000L, 1_000L)))
        // Second fix inside at 60s: dwell not reached yet
        assertNull(engine.evaluate(GeoFix(12.9716, 77.5946, 15f, 61_000L, 61_000L)))
        // Third fix inside at 95s: confirmed ARRIVED
        val arrived = engine.evaluate(GeoFix(12.9716, 77.5946, 15f, 96_000L, 96_000L))
        assertNotNull(arrived)
        assertEquals(PlaceTransitionType.ARRIVED, arrived!!.type)
        assertEquals(1, arrived.cycle)
        // Duplicate fix inside emits nothing
        assertNull(engine.evaluate(GeoFix(12.9716, 77.5946, 10f, 130_000L, 130_000L)))
    }

    @Test fun uncertainReadingResetsCandidateDwell() {
        val engine = ArrivalEngine(home)
        assertNull(engine.evaluate(GeoFix(12.9716, 77.5946, 15f, 1_000L, 1_000L)))
        // Huge accuracy radius -> d+a > 100 and d-a < 130 -> UNCERTAIN resets dwell
        assertNull(engine.evaluate(GeoFix(12.9716, 77.5946, 120f, 60_000L, 60_000L)))
        // Next good fix starts dwell from scratch at 95s
        assertNull(engine.evaluate(GeoFix(12.9716, 77.5946, 15f, 95_000L, 95_000L)))
        val arrived = engine.evaluate(GeoFix(12.9716, 77.5946, 15f, 186_000L, 186_000L))
        assertNotNull(arrived)
        assertEquals(PlaceTransitionType.ARRIVED, arrived!!.type)
    }

    @Test fun requiresHysteresisForDepartureAndIgnoresInitialOutside() {
        val engine = ArrivalEngine(home)
        val farLat = 12.9750 // ~378m north
        // Initial OUTSIDE baseline does not emit a false departure
        assertNull(engine.evaluate(GeoFix(farLat, 77.5946, 10f, 1_000L, 1_000L)))
        assertNull(engine.evaluate(GeoFix(farLat, 77.5946, 10f, 95_000L, 95_000L)))
        assertEquals(PlacePresence.OUTSIDE, engine.presence)
        // Arrive
        assertNull(engine.evaluate(GeoFix(12.9716, 77.5946, 10f, 150_000L, 150_000L)))
        assertEquals(PlaceTransitionType.ARRIVED, engine.evaluate(GeoFix(12.9716, 77.5946, 10f, 245_000L, 245_000L))?.type)
        // Depart cleanly
        assertNull(engine.evaluate(GeoFix(farLat, 77.5946, 10f, 300_000L, 300_000L)))
        val departed = engine.evaluate(GeoFix(farLat, 77.5946, 10f, 395_000L, 395_000L))
        assertEquals(PlaceTransitionType.DEPARTED, departed?.type)
    }

    private fun sample(t: Long) = GeoFix(home.lat,home.lon,10f,t,t)

    @Test fun stableStopConfirmsOnceInTwentySeconds() {
        val engine = ArrivalEngine(home.copy(fastArrival=true))
        assertNull(engine.evaluate(sample(0)))
        assertTrue(engine.confirmingStop)
        assertNull(engine.evaluate(sample(10000)))
        assertEquals(PlaceTransitionType.ARRIVED,engine.evaluate(sample(20000))?.type)
        assertFalse(engine.confirmingStop)
        assertNull(engine.evaluate(sample(30000)))
    }

    @Test fun fastArrivalRejectsMovementEdgesStaleAndMissingSamples() {
        for (middle in listOf(sample(10000).copy(speedMps=4.0),sample(10000).copy(ageMillis=12000),
            sample(10000).copy(lat=home.lat+.0003),sample(10000).copy(accuracyMeters=35f),
            sample(10000).copy(lat=home.lat+.0007),sample(17000))) {
            val engine = ArrivalEngine(home.copy(fastArrival=true))
            assertNull(engine.evaluate(sample(0)))
            assertNull(engine.evaluate(middle))
            assertNull(engine.evaluate(sample(20000)))
        }
    }
    @Test fun movingExitNeedsConfirmedInsideAndOutwardProgress() {
        val engine=ArrivalEngine(home.copy(fastArrival=true))
        assertNull(engine.evaluate(sample(1000)))
        assertNull(engine.evaluate(sample(11000)))
        assertEquals(PlaceTransitionType.ARRIVED,engine.evaluate(sample(21000))?.type)
        fun outside(t: Long, offset: Double)=sample(t).copy(lat=home.lat+offset,speedMps=5.0)
        assertNull(engine.evaluate(outside(60000,.0015)))
        assertTrue(engine.confirmingExit)
        assertNull(engine.evaluate(outside(70000,.0015)))
        assertEquals(PlaceTransitionType.DEPARTED,engine.evaluate(outside(75000,.002))?.type)
        assertNull(engine.evaluate(outside(85000,.0025)))
        assertFalse(engine.confirmingExit)
    }
    @Test fun neuralPredictionsCannotOverrideStopsOrSpecificForestModes() {
        assertNull(TransportFusion.combine(0.0,Travel.RIDE,Travel.CAR))
        assertNull(TransportFusion.combine(1.5,null,Travel.CAR))
        assertEquals(Travel.CYCLE,TransportFusion.combine(7.0,Travel.CYCLE,Travel.CAR))
        assertEquals(Travel.CAR,TransportFusion.combine(9.0,Travel.RIDE,Travel.CAR))
        assertNull(TransportFusion.classify(FloatArray(9){.1f}))
        assertEquals(Travel.CYCLE,TransportFusion.classify(FloatArray(9){if (it==4) 1f else 0f}))
    }
    @Test fun recentConfirmedVisitDoesNotRepeatAfterServiceRestart() {
        val engine=ArrivalEngine(home.copy(fastArrival=true),recentlyInside=true)
        for (t in 1L..12L) assertNull(engine.evaluate(sample(t*10000)))
        assertEquals(PlacePresence.INSIDE,engine.presence)
    }
    @Test fun rejectFrozenSensorsAndUnvalidatedTransitModes() {
        val samples=Array(3) { DoubleArray(500){ it/500.0 } }
        assertTrue(TransportFusion.usable(samples))
        samples[2].fill(0.0)
        assertFalse(TransportFusion.usable(samples))
        assertNull(TransportFusion.classify(FloatArray(9){ if (it==7) 1f else 0f }))
    }
}
