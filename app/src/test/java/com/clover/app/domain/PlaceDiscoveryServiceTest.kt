package com.clover.app.domain

import com.clover.app.data.places.PlaceDiscoveryService
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlaceDiscoveryServiceTest {

    private lateinit var server: MockWebServer

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    @Test
    fun `google places parser filters well-reviewed places and maps fields`() = runTest {
        val body = """
            {
              "places": [
                {
                  "id": "p1",
                  "displayName": { "text": "The Green Leaf Bistro" },
                  "formattedAddress": "123 Sage St, Asheville, NC",
                  "rating": 4.7,
                  "userRatingCount": 412,
                  "priceLevel": "PRICE_LEVEL_MODERATE",
                  "primaryTypeDisplayName": { "text": "Restaurant" },
                  "googleMapsUri": "https://maps.google.com/?cid=123"
                },
                {
                  "id": "p2",
                  "displayName": { "text": "Meh Diner" },
                  "formattedAddress": "99 Old Rd, Asheville, NC",
                  "rating": 3.1,
                  "userRatingCount": 20,
                  "primaryTypeDisplayName": { "text": "Restaurant" }
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))

        val service = PlaceDiscoveryService(
            googlePlacesBaseUrl = server.url("/").toString().trimEnd('/')
        )
        val results = service.searchGooglePlaces(
            apiKey = "test-key",
            query = "best restaurants in Asheville",
            coupleCode = "CLVR26",
            cityLabel = "Asheville, NC",
            category = DateCategory.RESTAURANT
        )

        assertEquals(1, results.size)
        val place = results[0]
        assertEquals("The Green Leaf Bistro", place.title)
        assertEquals(4.7, place.rating!!, 0.01)
        assertEquals(412, place.reviewCount)
        assertEquals("$$", place.priceLevel)
        assertEquals("https://maps.google.com/?cid=123", place.mapsUrl)
    }

    @Test
    fun `osm overpass parser creates date ideas with google maps links`() = runTest {
        val overpassJson = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 1001,
                  "lat": 35.5951,
                  "lon": -82.5515,
                  "tags": {
                    "name": "Tupelo Honey",
                    "amenity": "restaurant",
                    "cuisine": "southern",
                    "addr:street": "College St",
                    "addr:city": "Asheville"
                  }
                },
                {
                  "type": "node",
                  "id": 1002,
                  "lat": 35.5960,
                  "lon": -82.5520,
                  "tags": {
                    "amenity": "restaurant"
                  }
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(overpassJson))

        val service = PlaceDiscoveryService(
            overpassBaseUrl = server.url("/interpreter").toString()
        )
        val results = service.searchOsmNearby(
            lat = 35.5951,
            lon = -82.5515,
            coupleCode = "CLVR26",
            cityLabel = "Asheville",
            category = DateCategory.RESTAURANT
        )

        assertEquals(1, results.size) // unnamed node skipped
        assertEquals("Tupelo Honey", results[0].title)
        assertTrue(results[0].mapsUrl.contains("google.com/maps"))
        assertTrue(results[0].notes.contains("southern", ignoreCase = true))
    }
}
