package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class ArrivalPatternModelTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    private fun at(year: Int, month: Int, day: Int, hour: Int, min: Int): Instant =
        LocalDateTime.of(year, month, day, hour, min).atZone(zone).toInstant()

    @Test
    fun learnsWindowAndTriggersLateAlertOnlyWhenMissed() {
        val samples = listOf(
            ArrivalSample("rahul", "Rahul", "home", "Home", at(2026, 12, 14, 17, 5).toEpochMilli()),
            ArrivalSample("rahul", "Rahul", "home", "Home", at(2026, 12, 15, 17, 20).toEpochMilli()),
            ArrivalSample("rahul", "Rahul", "home", "Home", at(2026, 12, 16, 17, 35).toEpochMilli()),
            ArrivalSample("rahul", "Rahul", "home", "Home", at(2026, 12, 17, 17, 15).toEpochMilli()),
            // One outlier late night should not blow up the routine window.
            ArrivalSample("rahul", "Rahul", "home", "Home", at(2026, 12, 18, 21, 30).toEpochMilli()),
        )

        val mondayAfternoon = at(2026, 12, 21, 18, 30)
        val patterns = ArrivalPatternModel.learnPatterns(samples, now = mondayAfternoon, zone = zone)
        assertEquals(1, patterns.size)
        val home = patterns.first()
        assertEquals("Home", home.placeLabel)
        assertEquals(PatternConfidence.MEDIUM, home.confidence)
        assertTrue(home.windowEndMinute < 18 * 60 + 15) // Outlier did not skew window to 9 PM

        // Late at 6:30 PM with no arrival today -> triggers alert!
        val alerts = ArrivalPatternModel.checkLateArrivals(
            patterns = patterns,
            events = emptyList(),
            presentAtPlace = { _, _ -> false },
            now = mondayAfternoon,
            zone = zone,
        )
        assertEquals(1, alerts.size)
        assertTrue(alerts.first().title.contains("unconfirmed"))
        assertTrue(alerts.first().title.contains("Rahul"))
        assertTrue(alerts.first().title.contains("Home"))

        // If Rahul already arrived today -> NO alert!
        val arrivedEvent = CircleEvent(
            eventId = "ev1",
            circle = "c1",
            type = "ARRIVED",
            subject = "rahul",
            subjectName = "Rahul",
            placeId = "home",
            placeLabel = "Home",
            observedAt = at(2026, 12, 21, 17, 10),
        )
        val afterArrival = ArrivalPatternModel.checkLateArrivals(
            patterns = patterns,
            events = listOf(arrivedEvent),
            presentAtPlace = { _, _ -> false },
            now = mondayAfternoon,
            zone = zone,
        )
        assertTrue(afterArrival.isEmpty())

        // If checked before window+grace (5:30 PM) -> NO alert!
        val earlyCheck = ArrivalPatternModel.checkLateArrivals(
            patterns = patterns,
            events = emptyList(),
            presentAtPlace = { _, _ -> false },
            now = at(2026, 12, 21, 17, 30),
            zone = zone,
        )
        assertTrue(earlyCheck.isEmpty())
    }

    @Test
    fun requiresAtLeastThreeVisitsBeforePredicting() {
        val samples = listOf(
            ArrivalSample("rahul", "Rahul", "home", "Home", at(2026, 12, 15, 17, 0).toEpochMilli()),
            ArrivalSample("rahul", "Rahul", "home", "Home", at(2026, 12, 16, 17, 10).toEpochMilli()),
        )
        val patterns = ArrivalPatternModel.learnPatterns(samples, now = at(2026, 12, 21, 18, 30), zone = zone)
        assertTrue(patterns.isEmpty())
    }
}
