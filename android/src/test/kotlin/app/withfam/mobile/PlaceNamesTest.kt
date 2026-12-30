package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PlaceNamesTest {
    @Test fun buildingNumberResolvesToInstitute() {
        val name = "Vijaya Vittala Institute of Technology"
        val resolved = "$name, $name, 35/1, Phase 3"
        assertEquals(name, placeResultTitle(name.lowercase(), "35/1", "35/1, Hennur Bagalur Main Rd", resolved))
        assertEquals("$name, 35/1, Phase 3", cleanPlaceAddress(resolved))
    }

    @Test fun unrelatedNearbyBusinessDoesNotReplaceStreet() {
        assertEquals("35/1, Main Rd", placeResultTitle("college", "35/1", "35/1, Main Rd", "Cafe, Main Rd"))
        assertTrue(isStreetNumber("12-A"))
        assertFalse(isStreetNumber("7 Eleven"))
    }

    @Test fun landmarkBeforeLocalityAndMatchingCampusFirst() {
        val park = PlaceCandidate("Cubbon Park", "Bengaluru", 12.9, 77.5)
        val city = PlaceCandidate("Bengaluru", "Karnataka", 12.8, 77.6)
        assertEquals(park, rankPlaces("cubbon park bengaluru", listOf(city, park)).first())
        val campus = PlaceCandidate("Christ University", "Hosur Rd, Bengaluru", 12.9, 77.6)
        val other = campus.copy(subtitle = "Kengeri", lon = 77.4)
        assertEquals(listOf(campus, other), rankPlaces("christ university hosur road", listOf(other, campus, campus)))
    }

    @Test fun retryWithoutLocalityOnlyForWeakMatches() {
        val shop = PlaceCandidate("Noodle Bar, Phoenix Marketcity", "Whitefield", 12.9, 77.5)
        assertEquals("phoenix marketcity", landmarkRetry("phoenix marketcity whitefield", listOf(shop)))
        assertNull(landmarkRetry("manipal hospital old airport road", listOf(shop.copy(title="Manipal Hospitals, Old Airport Road"))))
        assertNull(landmarkRetry("35/1 Hennur Road", emptyList()))
    }
}
