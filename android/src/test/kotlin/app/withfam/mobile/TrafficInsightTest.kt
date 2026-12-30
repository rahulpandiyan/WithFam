package app.withfam.mobile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class TrafficInsightTest {
    private fun pin(speedMps: Double?, travel: Travel? = Travel.CAR) = Pin(
        subject = "u1",
        lat = 12.97,
        lon = 77.62,
        accuracy = 10.0,
        time = Instant.now(),
        speed = speedMps,
        heading = 90.0,
        travel = travel,
    )

    @Test
    fun classifiesTrafficSpeedBands() {
        val heavy = assessTraffic(pin(2.2), ageSeconds = 10, atSavedPlace = false)
        assertNotNull(heavy)
        assertEquals(TrafficLevel.HEAVY, heavy!!.level)
        assertEquals(8, heavy.speedKmh)

        val slow = assessTraffic(pin(4.5), ageSeconds = 10, atSavedPlace = false)
        assertEquals(TrafficLevel.SLOW, slow?.level)

        val mod = assessTraffic(pin(8.0), ageSeconds = 10, atSavedPlace = false)
        assertEquals(TrafficLevel.MODERATE, mod?.level)

        val clear = assessTraffic(pin(12.5), ageSeconds = 10, atSavedPlace = false)
        assertEquals(TrafficLevel.CLEAR, clear?.level)
    }

    @Test
    fun suppressesTrafficWhenNotApplicable() {
        assertNull(assessTraffic(pin(2.2), ageSeconds = 10, atSavedPlace = true))
        assertNull(assessTraffic(pin(2.2), ageSeconds = 300, atSavedPlace = false))
        assertNull(assessTraffic(pin(1.4, travel = Travel.WALK), ageSeconds = 10, atSavedPlace = false))
        assertNull(assessTraffic(pin(3.0, travel = Travel.RAIL), ageSeconds = 10, atSavedPlace = false))
        assertNull(assessTraffic(pin(0.0), ageSeconds = 10, atSavedPlace = false))
        assertNull(assessTraffic(pin(null), ageSeconds = 10, atSavedPlace = false))
    }

    @Test
    fun classifiesRouteDelaysAndDecodesPolyline() {
        assertEquals(TrafficLevel.CLEAR to 0, classifyRouteDelay(600.0, 600.0))
        assertEquals(TrafficLevel.MODERATE to 1, classifyRouteDelay(660.0, 600.0))
        assertEquals(TrafficLevel.SLOW to 4, classifyRouteDelay(840.0, 600.0))
        assertEquals(TrafficLevel.HEAVY to 12, classifyRouteDelay(1320.0, 600.0))
        assertEquals(TrafficLevel.CLEAR to 0, classifyRouteDelay(600.0, null))

        // Standard Google polyline5 sample: (38.5,-120.2), (40.7,-120.95), (43.252,-126.453)
        val pts = decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", precision = 1e5)
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].first, 1e-4)
        assertEquals(-120.2, pts[0].second, 1e-4)

        val segs = buildTrafficSegments(
            points = listOf(12.97 to 77.62, 12.98 to 77.62, 12.99 to 77.62, 13.00 to 77.62),
            congestion = listOf("low", "low", "heavy"),
            durations = null,
            baseDurations = null,
            fallbackLevel = TrafficLevel.SLOW,
        )
        assertEquals(2, segs.size)
        assertEquals(TrafficLevel.CLEAR, segs[0].level)
        assertEquals(3, segs[0].points.size)
        assertEquals(TrafficLevel.HEAVY, segs[1].level)
        assertEquals(2, segs[1].points.size)
    }
}
