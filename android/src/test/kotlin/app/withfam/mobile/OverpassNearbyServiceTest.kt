package app.withfam.mobile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OverpassNearbyServiceTest {

    @Test
    fun `buildOverpassQuery maps WithFam safety categories accurately`() {
        val hosp = OverpassNearbyService.buildOverpassQuery(12.9716, 77.5946, "hospital", 5000)
        assertTrue(hosp.contains("hospital|clinic"))
        assertTrue(hosp.contains("around:5000,12.97160,77.59460"))

        val police = OverpassNearbyService.buildOverpassQuery(12.9716, 77.5946, "police station", 5000)
        assertTrue(police.contains("""amenity"="police"""))

        val fuel = OverpassNearbyService.buildOverpassQuery(12.9716, 77.5946, "petrol pump", 5000)
        assertTrue(fuel.contains("""amenity"="fuel"""))

        val tow = OverpassNearbyService.buildOverpassQuery(12.9716, 77.5946, "towing", 12000)
        assertTrue(tow.contains("roadside_assistance"))
        assertTrue(tow.contains("around:12000"))

        val garage = OverpassNearbyService.buildOverpassQuery(12.9716, 77.5946, "car service", 5000)
        assertTrue(garage.contains("car_repair"))

        val tyre = OverpassNearbyService.buildOverpassQuery(12.9716, 77.5946, "tyre", 5000)
        assertTrue(tyre.contains("""shop"="tyres"""))
    }

    @Test
    fun `parseOverpassResponse handles nodes, way centers, phone cleanup, dedup and sorting`() {
        val payload = """
            {
              "version": 0.6,
              "elements": [
                {
                  "type": "way",
                  "id": 101,
                  "center": { "lat": 12.9850, "lon": 77.6100 },
                  "tags": {
                    "name": "St. Martha's Hospital",
                    "addr:street": "Nrupathunga Rd",
                    "addr:city": "Bengaluru",
                    "contact:phone": "+91 80 2227 5081; +91 80 2227 5082",
                    "opening_hours": "24/7"
                  }
                },
                {
                  "type": "node",
                  "id": 102,
                  "lat": 12.9730,
                  "lon": 77.5960,
                  "tags": {
                    "name": "City Care Clinic",
                    "addr:suburb": "MG Road",
                    "phone": "080-4111-2222"
                  }
                },
                {
                  "type": "node",
                  "id": 103,
                  "lat": 12.9735,
                  "lon": 77.5965,
                  "tags": {
                    "name": "city care clinic"
                  }
                },
                {
                  "type": "node",
                  "id": 104,
                  "lat": 12.9790,
                  "lon": 77.6000,
                  "tags": {
                    "brand": "IndianOil"
                  }
                },
                {
                  "type": "node",
                  "id": 105,
                  "lat": 12.9740,
                  "lon": 77.5970,
                  "tags": {}
                }
              ]
            }
        """.trimIndent()

        val items = OverpassNearbyService.parseOverpassResponse(payload, 12.9716, 77.5946, "Hospital", limit = 5)
        assertEquals(3, items.size)

        // Sorted nearest-first
        assertEquals("City Care Clinic", items[0].name)
        assertEquals("08041112222", items[0].phone)
        assertEquals("MG Road", items[0].address)
        assertNull(items[0].mapplsPin)
        assertTrue((items[0].distanceMeters ?: 0L) < (items[1].distanceMeters ?: 0L))

        // Brand fallback when no explicit name tag
        assertEquals("IndianOil Hospital", items[1].name)

        // Way center parsed properly with first phone number extracted
        assertEquals("St. Martha's Hospital", items[2].name)
        assertEquals("+918022275081", items[2].phone)
        assertEquals("Nrupathunga Rd, Bengaluru", items[2].address)
        assertEquals("24/7", items[2].hours)
    }

    @Test
    fun `parseOverpassResponse excludes false-positive tow substrings like Coxtown Water Tank`() {
        val payload = """
            {
              "elements": [
                { "type": "node", "id": 1, "lat": 12.972, "lon": 77.595, "tags": { "name": "Coxtown Water Tank", "man_made": "water_tower" } },
                { "type": "node", "id": 2, "lat": 12.973, "lon": 77.596, "tags": { "name": "Cox Town Water Tank" } },
                { "type": "node", "id": 3, "lat": 12.975, "lon": 77.598, "tags": { "name": "City Towing Service", "phone": "+919845012345" } },
                { "type": "node", "id": 4, "lat": 12.976, "lon": 77.599, "tags": { "name": "Quick Assist", "emergency": "roadside_assistance" } }
              ]
            }
        """.trimIndent()
        val items = OverpassNearbyService.parseOverpassResponse(payload, 12.9716, 77.5946, "Towing", limit = 5, keyword = "towing")
        assertEquals(listOf("City Towing Service", "Quick Assist"), items.map { it.name })
    }

    @Test
    fun `parseBatchOverpassResponse classifies all safety categories from one query`() {
        val payload = """
            {
              "elements": [
                { "type": "node", "id": 1, "lat": 12.972, "lon": 77.595, "tags": { "name": "Banaswadi Police Station", "amenity": "police" } },
                { "type": "node", "id": 2, "lat": 12.973, "lon": 77.596, "tags": { "name": "Apollo Hospital", "amenity": "hospital" } },
                { "type": "node", "id": 3, "lat": 12.974, "lon": 77.597, "tags": { "name": "MedPlus", "amenity": "pharmacy" } },
                { "type": "node", "id": 4, "lat": 12.975, "lon": 77.598, "tags": { "name": "HP Petrol Bunk", "amenity": "fuel" } },
                { "type": "node", "id": 5, "lat": 12.976, "lon": 77.599, "tags": { "name": "MRF Tyres", "shop": "tyres" } },
                { "type": "node", "id": 6, "lat": 12.977, "lon": 77.600, "tags": { "name": "Sri Motors", "shop": "car_repair" } },
                { "type": "node", "id": 7, "lat": 12.978, "lon": 77.601, "tags": { "name": "Highway Assist", "emergency": "roadside_assistance" } }
              ]
            }
        """.trimIndent()
        val map = OverpassNearbyService.parseBatchOverpassResponse(payload, 12.9716, 77.5946)
        assertEquals(listOf("Banaswadi Police Station"), map["police station"]?.map { it.name })
        assertEquals(listOf("Apollo Hospital"), map["hospital"]?.map { it.name })
        assertEquals(listOf("MedPlus"), map["pharmacy"]?.map { it.name })
        assertEquals(listOf("HP Petrol Bunk"), map["petrol pump"]?.map { it.name })
        assertEquals(listOf("MRF Tyres"), map["tyre"]?.map { it.name })
        assertEquals(listOf("Sri Motors"), map["car service"]?.map { it.name })
        assertEquals(listOf("Highway Assist"), map["towing"]?.map { it.name })
    }

    @Test
    fun `parseOverpassResponse returns empty list on malformed json`() {
        val items = OverpassNearbyService.parseOverpassResponse("not json", 12.97, 77.59, "Fuel")
        assertTrue(items.isEmpty())
    }
}
