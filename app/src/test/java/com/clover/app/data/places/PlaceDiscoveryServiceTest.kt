package com.clover.app.data.places

import com.clover.app.domain.DateCategory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import kotlin.concurrent.thread

class PlaceDiscoveryServiceTest {

    @Test
    fun `discovers places via Photon even when Overpass and Nominatim are unreachable`() = runBlocking {
        val server = ServerSocket(0)
        val port = server.localPort
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { client ->
                    val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                    val requestLine = reader.readLine().orEmpty()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }

                    val body = when {
                        requestLine.contains("osm_tag=") -> """
                            {
                              "type": "FeatureCollection",
                              "features": [
                                {
                                  "type": "Feature",
                                  "geometry": {"type": "Point", "coordinates": [-82.9988, 39.9612]},
                                  "properties": {
                                    "osm_id": 1001,
                                    "name": "Lindey's Restaurant",
                                    "osm_value": "restaurant",
                                    "housenumber": "169",
                                    "street": "E Beck St",
                                    "city": "Columbus",
                                    "state": "OH"
                                  }
                                },
                                {
                                  "type": "Feature",
                                  "geometry": {"type": "Point", "coordinates": [-83.0005, 39.9620]},
                                  "properties": {
                                    "osm_id": 1002,
                                    "name": "Fox in the Snow Cafe",
                                    "osm_value": "cafe",
                                    "housenumber": "1031",
                                    "street": "N 4th St",
                                    "city": "Columbus",
                                    "state": "OH"
                                  }
                                }
                              ]
                            }
                        """.trimIndent()
                        requestLine.contains("/reverse") -> """
                            {
                              "type": "FeatureCollection",
                              "features": [
                                {
                                  "type": "Feature",
                                  "geometry": {"type": "Point", "coordinates": [-82.9988, 39.9612]},
                                  "properties": {"city": "Columbus", "state": "OH"}
                                }
                              ]
                            }
                        """.trimIndent()
                        else -> """
                            {
                              "type": "FeatureCollection",
                              "features": [
                                {
                                  "type": "Feature",
                                  "geometry": {"type": "Point", "coordinates": [-82.9988, 39.9612]},
                                  "properties": {"name": "Columbus", "city": "Columbus", "state": "OH"}
                                }
                              ]
                            }
                        """.trimIndent()
                    }
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    client.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                    client.getOutputStream().write(bytes)
                    client.getOutputStream().flush()
                }
            }
        }

        try {
            val service = PlaceDiscoveryService(
                nominatimBaseUrl = "http://127.0.0.1:1",
                overpassBaseUrl = "http://127.0.0.1:1/api/interpreter",
                photonBaseUrl = "http://127.0.0.1:$port",
                wikipediaBaseUrl = "http://127.0.0.1:1"
            )

            val byCity = service.discoverPlaces(
                coupleCode = "CLVR26",
                cityQuery = "Columbus, OH",
                lat = null,
                lon = null,
                category = DateCategory.RESTAURANT,
                googleApiKey = null
            )
            assertEquals(2, byCity.size)
            assertEquals("Lindey's Restaurant", byCity[0].title)
            assertTrue(byCity[0].address.contains("169 E Beck St"))
            assertTrue(byCity[0].imageUrl.startsWith("https://a.basemaps.cartocdn.com/rastertiles/voyager/16/"))
            assertTrue(byCity[0].imageUrl.endsWith("@2x.png"))

            val byGps = service.discoverPlaces(
                coupleCode = "CLVR26",
                cityQuery = null,
                lat = 39.9612,
                lon = -82.9988,
                category = DateCategory.RESTAURANT,
                googleApiKey = null
            )
            assertEquals(2, byGps.size)
            assertEquals("Columbus", byGps[0].city)
        } finally {
            server.close()
            worker.join(2000)
        }
    }

    @Test
    fun `isTrustedImageUrl allows Google Maps and Wikimedia photos and blocks untrusted hosts or keys`() {
        assertTrue(PlaceDiscoveryService.isTrustedImageUrl("https://lh3.googleusercontent.com/places/photo123"))
        assertTrue(PlaceDiscoveryService.isTrustedImageUrl("https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a1/Photo.jpg/960px-Photo.jpg"))
        assertTrue(PlaceDiscoveryService.isTrustedImageUrl("https://a.basemaps.cartocdn.com/rastertiles/voyager/16/17657/24829@2x.png"))
        assertEquals(false, PlaceDiscoveryService.isTrustedImageUrl("https://evil.example.com/tracker.png"))
        assertEquals(false, PlaceDiscoveryService.isTrustedImageUrl("https://lh3.googleusercontent.com/photo?key=secret"))
        assertEquals(false, PlaceDiscoveryService.isTrustedImageUrl("http://lh3.googleusercontent.com/insecure"))
    }
}
