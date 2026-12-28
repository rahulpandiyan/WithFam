package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant

class MapClusteringTest {
    private fun pin(id: String, lat: Double, lon: Double) =
        Pin(id, lat, lon, 10.0, Instant.ofEpochSecond(1_700_000_000))

    @Test fun keepsLocalGroupCenteredAndSeparatesInterCityMember() {
        val self = pin("self", 12.9780, 77.6250)     // Bengaluru
        val mom = pin("mom", 13.0098, 77.6275)       // Bengaluru (~3.5 km away)
        val dad = pin("dad", 13.0827, 80.2707)       // Chennai (~290 km away)

        val (local, far) = clusterLocalPins(listOf(self, mom, dad))
        assertEquals(setOf("self", "mom"), local.map { it.subject }.toSet())
        assertEquals(setOf("dad"), far.map { it.subject }.toSet())
    }

    @Test fun keepsBothMembersInOneViewWhenWithinRadius() {
        val self = pin("self", 12.9780, 77.6250)
        val rahul = pin("rahul", 13.0098, 77.6275)

        val (local, far) = clusterLocalPins(listOf(self, rahul))
        assertEquals(2, local.size)
        assertTrue(far.isEmpty())
    }

    @Test fun fansOutTwoMembersAtSameHomeWithoutMutatingInput() {
        val self = pin("self", 13.00985, 77.62754)
        val mom = pin("mom", 13.00985, 77.62754)

        val display = fanOutOverlappingPins(listOf(self, mom))
        val p1 = display.getValue("self")
        val p2 = display.getValue("mom")
        assertNotEquals(p1.second, p2.second)
        // Original pins remain completely untouched.
        assertEquals(self.lon, mom.lon)
    }

    @Test fun groupsSamePlaceMembersTogetherAndLeavesOthersSeparate() {
        val self = pin("self", 12.97800, 77.62500)
        val priya = pin("priya", 12.97800, 77.62500)
        val rahul = pin("rahul", 13.00988, 77.62752)

        val groups = groupPinsAtSamePlace(listOf(self, priya, rahul))
        assertEquals(2, groups.size)
        val officeGroup = groups.first { it.size == 2 }
        assertEquals(setOf("self", "priya"), officeGroup.map { it.subject }.toSet())
        assertEquals("rahul", groups.first { it.size == 1 }.first().subject)
    }
}
