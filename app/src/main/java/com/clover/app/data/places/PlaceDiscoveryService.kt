package com.clover.app.data.places

import com.clover.app.domain.DateCategory
import com.clover.app.domain.DateIdea
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

data class GeoPoint(val lat: Double, val lon: Double, val displayName: String)

class PlaceDiscoveryService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val googlePlacesBaseUrl: String = "https://places.googleapis.com",
    private val nominatimBaseUrl: String = "https://nominatim.openstreetmap.org",
    private val overpassBaseUrl: String = "https://overpass-api.de/api/interpreter"
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /**
     * Discovers well-reviewed local or out-of-town places.
     * Uses Google Places API (New) when [googleApiKey] is provided; otherwise falls back to free OpenStreetMap.
     */
    suspend fun discoverPlaces(
        coupleCode: String,
        cityQuery: String?,
        lat: Double?,
        lon: Double?,
        category: DateCategory,
        googleApiKey: String?
    ): List<DateIdea> {
        val cleanKey = googleApiKey?.trim().orEmpty()
        val cleanCity = cityQuery?.trim().orEmpty()

        if (cleanKey.isNotEmpty()) {
            val query = buildGoogleQuery(category, cleanCity)
            val fromGoogle = runCatching {
                searchGooglePlaces(
                    apiKey = cleanKey,
                    query = query,
                    coupleCode = coupleCode,
                    cityLabel = cleanCity.ifBlank { "Nearby" },
                    category = category,
                    lat = if (cleanCity.isBlank()) lat else null,
                    lon = if (cleanCity.isBlank()) lon else null
                )
            }.getOrDefault(emptyList())
            if (fromGoogle.isNotEmpty()) return fromGoogle
        }

        // Zero-key OpenStreetMap fallback
        val geo = (if (cleanCity.isNotBlank()) {
            geocodeCity(cleanCity)
        } else if (lat != null && lon != null) {
            GeoPoint(lat, lon, "Near You")
        } else {
            null
        }) ?: return emptyList()

        return searchOsmNearby(
            lat = geo.lat,
            lon = geo.lon,
            coupleCode = coupleCode,
            cityLabel = cleanCity.ifBlank { geo.displayName },
            category = category
        )
    }

    suspend fun searchGooglePlaces(
        apiKey: String,
        query: String,
        coupleCode: String,
        cityLabel: String,
        category: DateCategory,
        lat: Double? = null,
        lon: Double? = null
    ): List<DateIdea> = withContext(Dispatchers.IO) {
        val locationBias = if (lat != null && lon != null) {
            ""","locationBias":{"circle":{"center":{"latitude":$lat,"longitude":$lon},"radius":15000.0}}"""
        } else ""

        val payload = """{"textQuery":${jsonEscape(query)},"minRating":4.0,"maxResultCount":15$locationBias}"""
        val req = Request.Builder()
            .url("$googlePlacesBaseUrl/v1/places:searchText")
            .header("X-Goog-Api-Key", apiKey)
            .header(
                "X-Goog-FieldMask",
                "places.id,places.displayName,places.formattedAddress,places.rating,places.userRatingCount,places.priceLevel,places.primaryTypeDisplayName,places.googleMapsUri"
            )
            .post(payload.toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext emptyList()
            val body = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(body).jsonObject
            val places = root["places"]?.jsonArray ?: return@withContext emptyList()

            places.mapNotNull { el ->
                val obj = el.jsonObject
                val title = obj["displayName"]?.jsonObject?.get("text")?.jsonPrimitive?.content ?: return@mapNotNull null
                val rating = obj["rating"]?.jsonPrimitive?.doubleOrNull
                if (rating != null && rating < 4.0) return@mapNotNull null
                val reviewCount = obj["userRatingCount"]?.jsonPrimitive?.intOrNull
                val address = obj["formattedAddress"]?.jsonPrimitive?.content.orEmpty()
                val typeName = obj["primaryTypeDisplayName"]?.jsonObject?.get("text")?.jsonPrimitive?.content.orEmpty()
                val priceLevel = mapPriceLevel(obj["priceLevel"]?.jsonPrimitive?.content.orEmpty())
                val mapsUrl = obj["googleMapsUri"]?.jsonPrimitive?.content
                    ?: buildMapsSearchUrl("$title $address")

                DateIdea(
                    id = "gp_${obj["id"]?.jsonPrimitive?.content ?: UUID.randomUUID()}",
                    coupleCode = coupleCode,
                    title = title,
                    category = category,
                    address = address,
                    city = cityLabel,
                    rating = rating,
                    reviewCount = reviewCount,
                    priceLevel = priceLevel,
                    mapsUrl = mapsUrl,
                    notes = listOfNotNull(typeName.takeIf { it.isNotBlank() }, cityLabel.takeIf { it.isNotBlank() }).joinToString(" • ")
                )
            }
        }
    }

    suspend fun geocodeCity(cityQuery: String): GeoPoint? = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(cityQuery, "UTF-8")
        val req = Request.Builder()
            .url("$nominatimBaseUrl/search?q=$encoded&format=json&limit=1")
            .header("User-Agent", "CloverAndroidApp/1.0")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            val body = resp.body?.string().orEmpty()
            val arr = json.parseToJsonElement(body).jsonArray
            val first = arr.firstOrNull()?.jsonObject ?: return@withContext null
            val lat = first["lat"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@withContext null
            val lon = first["lon"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@withContext null
            val name = first["display_name"]?.jsonPrimitive?.content?.substringBefore(",") ?: cityQuery
            GeoPoint(lat, lon, name)
        }
    }

    suspend fun searchOsmNearby(
        lat: Double,
        lon: Double,
        coupleCode: String,
        cityLabel: String,
        category: DateCategory
    ): List<DateIdea> = withContext(Dispatchers.IO) {
        val radius = if (category == DateCategory.OUT_OF_TOWN) 20000 else 10000
        val filters = when (category) {
            DateCategory.RESTAURANT -> """
                node["amenity"~"restaurant|cafe|bistro|bakery"](around:$radius,$lat,$lon);
            """.trimIndent()
            DateCategory.ACTIVITY -> """
                node["tourism"~"museum|attraction|gallery|viewpoint"](around:$radius,$lat,$lon);
                node["leisure"~"park|garden|bowling_alley|miniature_golf"](around:$radius,$lat,$lon);
            """.trimIndent()
            DateCategory.OUT_OF_TOWN -> """
                node["tourism"~"attraction|viewpoint|museum|winery"](around:$radius,$lat,$lon);
                node["amenity"~"restaurant|cafe"](around:$radius,$lat,$lon);
            """.trimIndent()
            DateCategory.DATE_NIGHT -> """
                node["amenity"~"restaurant|cafe|cinema|theatre|bar|ice_cream"](around:$radius,$lat,$lon);
            """.trimIndent()
        }

        val overpassQuery = "[out:json][timeout:15];($filters);out body 25;"
        val req = Request.Builder()
            .url(overpassBaseUrl)
            .header("User-Agent", "CloverAndroidApp/1.0")
            .post("data=${URLEncoder.encode(overpassQuery, "UTF-8")}".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext emptyList()
            val body = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(body).jsonObject
            val elements = root["elements"]?.jsonArray ?: return@withContext emptyList()

            val seenTitles = mutableSetOf<String>()
            elements.mapNotNull { el ->
                val obj = el.jsonObject
                val tags: JsonObject = obj["tags"]?.jsonObject ?: return@mapNotNull null
                val name = tags["name"]?.jsonPrimitive?.content?.trim() ?: return@mapNotNull null
                if (!seenTitles.add(name.lowercase())) return@mapNotNull null

                val street = tags["addr:street"]?.jsonPrimitive?.content.orEmpty()
                val house = tags["addr:housenumber"]?.jsonPrimitive?.content.orEmpty()
                val city = tags["addr:city"]?.jsonPrimitive?.content ?: cityLabel
                val address = listOf(listOf(house, street).filter { it.isNotBlank() }.joinToString(" "), city)
                    .filter { it.isNotBlank() }
                    .joinToString(", ")

                val cuisine = tags["cuisine"]?.jsonPrimitive?.content?.replace(";", ", ")?.replace("_", " ")
                val kind = tags["amenity"]?.jsonPrimitive?.content
                    ?: tags["tourism"]?.jsonPrimitive?.content
                    ?: tags["leisure"]?.jsonPrimitive?.content
                    ?: "Place"

                val osmId = obj["id"]?.jsonPrimitive?.content ?: UUID.randomUUID().toString()
                DateIdea(
                    id = "osm_$osmId",
                    coupleCode = coupleCode,
                    title = name,
                    category = category,
                    address = address,
                    city = city,
                    mapsUrl = buildMapsSearchUrl("$name $address"),
                    notes = listOfNotNull(
                        kind.replace("_", " ").replaceFirstChar { it.uppercase() },
                        cuisine?.replaceFirstChar { it.uppercase() }
                    ).joinToString(" • ")
                )
            }.take(15)
        }
    }

    private fun buildGoogleQuery(category: DateCategory, city: String): String {
        val base = when (category) {
            DateCategory.RESTAURANT -> "best cozy romantic restaurants"
            DateCategory.ACTIVITY -> "best fun date activities parks museums"
            DateCategory.OUT_OF_TOWN -> "best weekend getaway attractions and restaurants"
            DateCategory.DATE_NIGHT -> "best date night spots dessert cafes"
        }
        return if (city.isNotBlank()) "$base in $city" else base
    }

    private fun mapPriceLevel(raw: String): String = when (raw) {
        "PRICE_LEVEL_FREE" -> "Free"
        "PRICE_LEVEL_INEXPENSIVE" -> "$"
        "PRICE_LEVEL_MODERATE" -> "$$"
        "PRICE_LEVEL_EXPENSIVE" -> "$$$"
        "PRICE_LEVEL_VERY_EXPENSIVE" -> "$$$$"
        else -> ""
    }

    private fun buildMapsSearchUrl(query: String): String =
        "https://www.google.com/maps/search/?api=1&query=${URLEncoder.encode(query.trim(), "UTF-8")}"

    private fun jsonEscape(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
