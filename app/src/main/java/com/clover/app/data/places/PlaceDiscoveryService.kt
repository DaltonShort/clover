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
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.tan

data class GeoPoint(val lat: Double, val lon: Double, val displayName: String)

class PlaceDiscoveryService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val googlePlacesBaseUrl: String = "https://places.googleapis.com",
    private val nominatimBaseUrl: String = "https://nominatim.openstreetmap.org",
    private val overpassBaseUrl: String = "https://overpass-api.de/api/interpreter",
    private val photonBaseUrl: String = "https://photon.komoot.io",
    private val wikipediaBaseUrl: String = "https://en.wikipedia.org"
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val userAgent = "CloverAndroidApp/1.3 (https://github.com/DaltonShort/clover)"

    /**
     * Discovers well-reviewed local or out-of-town places.
     * Uses Google Places API (New) when [googleApiKey] is provided; otherwise falls back to free OpenStreetMap (Photon + Overpass).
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

        // Zero-key OpenStreetMap fallback (Photon geocoder -> Nominatim fallback)
        val geo = (if (cleanCity.isNotBlank()) {
            geocodeCity(cleanCity)
        } else if (lat != null && lon != null) {
            val reversed = runCatching { reverseGeocodeCity(lat, lon) }.getOrNull()
            GeoPoint(lat, lon, reversed ?: "Near You")
        } else {
            null
        }) ?: return emptyList()

        val resolvedCity = cleanCity.ifBlank { geo.displayName }

        // Prefer Photon POI search (fast, reliable, zero-key), then supplement/fallback with Overpass
        val fromPhoton = runCatching {
            searchPhotonNearby(
                lat = geo.lat,
                lon = geo.lon,
                coupleCode = coupleCode,
                cityLabel = resolvedCity,
                category = category
            )
        }.getOrDefault(emptyList())
        if (fromPhoton.size >= 5) return fromPhoton

        val fromOverpass = runCatching {
            searchOsmNearby(
                lat = geo.lat,
                lon = geo.lon,
                coupleCode = coupleCode,
                cityLabel = resolvedCity,
                category = category
            )
        }.getOrDefault(emptyList())

        return (fromPhoton + fromOverpass)
            .distinctBy { it.title.lowercase() }
            .take(15)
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
                "places.id,places.displayName,places.formattedAddress,places.rating,places.userRatingCount,places.priceLevel,places.primaryTypeDisplayName,places.googleMapsUri,places.editorialSummary,places.photos,places.location"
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
                val summary = obj["editorialSummary"]?.jsonObject?.get("text")?.jsonPrimitive?.content.orEmpty()
                val priceLevel = mapPriceLevel(obj["priceLevel"]?.jsonPrimitive?.content.orEmpty())
                val mapsUrl = obj["googleMapsUri"]?.jsonPrimitive?.content
                    ?: buildMapsSearchUrl("$title $address")
                val photoName = obj["photos"]?.jsonArray?.firstOrNull()?.jsonObject?.get("name")?.jsonPrimitive?.content
                val placeLat = obj["location"]?.jsonObject?.get("latitude")?.jsonPrimitive?.doubleOrNull
                val placeLon = obj["location"]?.jsonObject?.get("longitude")?.jsonPrimitive?.doubleOrNull
                val resolvedPhotoUri = if (!photoName.isNullOrBlank()) {
                    resolveGooglePhotoUri(photoName, apiKey)
                } else {
                    null
                }
                val imageUrl = when {
                    !resolvedPhotoUri.isNullOrBlank() -> resolvedPhotoUri
                    placeLat != null && placeLon != null -> buildMapTilePreviewUrl(placeLat, placeLon)
                    else -> ""
                }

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
                    imageUrl = imageUrl,
                    notes = listOfNotNull(
                        summary.takeIf { it.isNotBlank() },
                        listOfNotNull(typeName.takeIf { it.isNotBlank() }, cityLabel.takeIf { it.isNotBlank() }).joinToString(" • ").takeIf { it.isNotBlank() }
                    ).joinToString("\n")
                )
            }
        }
    }

    suspend fun geocodeCity(cityQuery: String): GeoPoint? = withContext(Dispatchers.IO) {
        val trimmed = cityQuery.trim()
        val normalizedQuery = if (US_ZIP_REGEX.matches(trimmed)) "$trimmed USA" else trimmed
        val encoded = URLEncoder.encode(normalizedQuery, "UTF-8")

        // Try Photon first (fast, reliable, zero-key)
        val fromPhoton = runCatching {
            val req = Request.Builder()
                .url("$photonBaseUrl/api/?q=$encoded&limit=1")
                .header("User-Agent", userAgent)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val first = root["features"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@use null
                val coords = first["geometry"]?.jsonObject?.get("coordinates")?.jsonArray ?: return@use null
                val lon = coords.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@use null
                val lat = coords.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@use null
                val props = first["properties"]?.jsonObject
                val name = props?.get("city")?.jsonPrimitive?.content
                    ?: props?.get("name")?.jsonPrimitive?.content
                    ?: cityQuery
                GeoPoint(lat, lon, name)
            }
        }.getOrNull()
        if (fromPhoton != null) return@withContext fromPhoton

        // Fallback to Nominatim
        runCatching {
            val req = Request.Builder()
                .url("$nominatimBaseUrl/search?q=$encoded&format=json&limit=1")
                .header("User-Agent", userAgent)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                val arr = json.parseToJsonElement(body).jsonArray
                val first = arr.firstOrNull()?.jsonObject ?: return@use null
                val lat = first["lat"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@use null
                val lon = first["lon"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@use null
                val name = first["display_name"]?.jsonPrimitive?.content?.substringBefore(",") ?: cityQuery
                GeoPoint(lat, lon, name)
            }
        }.getOrNull()
    }

    suspend fun reverseGeocodeCity(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$photonBaseUrl/reverse?lat=$lat&lon=$lon")
            .header("User-Agent", userAgent)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            val body = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(body).jsonObject
            val props = root["features"]?.jsonArray?.firstOrNull()?.jsonObject?.get("properties")?.jsonObject
            props?.get("city")?.jsonPrimitive?.content
                ?: props?.get("town")?.jsonPrimitive?.content
                ?: props?.get("county")?.jsonPrimitive?.content
                ?: props?.get("name")?.jsonPrimitive?.content
        }
    }

    suspend fun searchPhotonNearby(
        lat: Double,
        lon: Double,
        coupleCode: String,
        cityLabel: String,
        category: DateCategory
    ): List<DateIdea> = withContext(Dispatchers.IO) {
        val delta = if (category == DateCategory.OUT_OF_TOWN) 0.25 else 0.15
        val bbox = "${lon - delta},${lat - delta},${lon + delta},${lat + delta}"
        val osmTags = when (category) {
            DateCategory.RESTAURANT -> listOf("amenity:restaurant", "amenity:cafe", "amenity:bakery")
            DateCategory.ACTIVITY -> listOf("tourism:museum", "tourism:attraction", "leisure:park", "leisure:garden")
            DateCategory.OUT_OF_TOWN -> listOf("tourism:attraction", "tourism:museum", "tourism:viewpoint", "amenity:restaurant")
            DateCategory.DATE_NIGHT -> listOf("amenity:restaurant", "amenity:bar", "amenity:cinema", "amenity:cafe", "amenity:theatre")
        }
        val tagParams = osmTags.joinToString("&") { "osm_tag=${URLEncoder.encode(it, "UTF-8")}" }

        val cleanCityToken = cityLabel.substringBefore(",").trim()
        val fallbackKeywords = when (category) {
            DateCategory.RESTAURANT -> listOf("bistro", "coffee", "kitchen")
            DateCategory.ACTIVITY -> listOf("park", "museum", "garden")
            DateCategory.OUT_OF_TOWN -> listOf("museum", "view", "park")
            DateCategory.DATE_NIGHT -> listOf("cafe", "theater", "grill")
        }
        val queries = buildList {
            if (cleanCityToken.isNotBlank() && !cleanCityToken.equals("Near You", ignoreCase = true)) {
                add(cleanCityToken)
            }
            addAll(fallbackKeywords)
        }

        val seenTitles = mutableSetOf<String>()
        val collected = mutableListOf<DateIdea>()

        for (q in queries) {
            if (collected.size >= 15) break
            val encodedQ = URLEncoder.encode(q, "UTF-8")
            val url = "$photonBaseUrl/api/?q=$encodedQ&lat=$lat&lon=$lon&bbox=$bbox&limit=15&$tagParams"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .get()
                .build()

            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string().orEmpty()
                    val root = json.parseToJsonElement(body).jsonObject
                    val features = root["features"]?.jsonArray ?: return@use

                    for (el in features) {
                        val obj = el.jsonObject
                        val props = obj["properties"]?.jsonObject ?: continue
                        val name = props["name"]?.jsonPrimitive?.content?.trim() ?: continue
                        if (name.length < 3) continue
                        if (!seenTitles.add(name.lowercase())) continue

                        val house = props["housenumber"]?.jsonPrimitive?.content.orEmpty()
                        val street = props["street"]?.jsonPrimitive?.content.orEmpty()
                        val locality = props["locality"]?.jsonPrimitive?.content
                            ?: props["district"]?.jsonPrimitive?.content.orEmpty()
                        val city = props["city"]?.jsonPrimitive?.content ?: cityLabel
                        val state = props["state"]?.jsonPrimitive?.content.orEmpty()
                        val postcode = props["postcode"]?.jsonPrimitive?.content.orEmpty()
                        val address = listOf(
                            listOf(house, street).filter { it.isNotBlank() }.joinToString(" "),
                            city,
                            listOf(state, postcode).filter { it.isNotBlank() }.joinToString(" ")
                        ).filter { it.isNotBlank() }.joinToString(", ")

                        val coords = obj["geometry"]?.jsonObject?.get("coordinates")?.jsonArray
                        val placeLon = coords?.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: lon
                        val placeLat = coords?.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: lat
                        val wikiPreview = fetchWikipediaVenuePreview(name, city)
                        val imageUrl = wikiPreview?.first?.takeIf { it.isNotBlank() }
                            ?: buildMapTilePreviewUrl(placeLat, placeLon)

                        val kind = props["osm_value"]?.jsonPrimitive?.content
                            ?.replace("_", " ")
                            ?.replaceFirstChar { it.uppercase() }
                            ?: "Place"
                        val osmType = props["osm_type"]?.jsonPrimitive?.content?.lowercase().orEmpty()
                        val osmId = props["osm_id"]?.jsonPrimitive?.content ?: UUID.randomUUID().toString()
                        val cardId = if (osmType.isNotBlank()) "osm_${osmType}_$osmId" else "osm_$osmId"

                        val tagSummary = listOfNotNull(
                            kind,
                            locality.takeIf { it.isNotBlank() && !it.equals(city, ignoreCase = true) },
                            city.takeIf { it.isNotBlank() }
                        ).joinToString(" • ")

                        collected += DateIdea(
                            id = cardId,
                            coupleCode = coupleCode,
                            title = name,
                            category = category,
                            address = address,
                            city = city,
                            mapsUrl = buildMapsSearchUrl("$name $address"),
                            imageUrl = imageUrl,
                            notes = listOfNotNull(
                                wikiPreview?.second?.takeIf { it.isNotBlank() },
                                tagSummary.takeIf { it.isNotBlank() }
                            ).joinToString("\n")
                        )
                        if (collected.size >= 15) break
                    }
                }
            }
        }
        collected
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
            .header("User-Agent", userAgent)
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

                val nodeLat = obj["lat"]?.jsonPrimitive?.doubleOrNull ?: lat
                val nodeLon = obj["lon"]?.jsonPrimitive?.doubleOrNull ?: lon
                val osmId = obj["id"]?.jsonPrimitive?.content ?: UUID.randomUUID().toString()
                DateIdea(
                    id = "osm_$osmId",
                    coupleCode = coupleCode,
                    title = name,
                    category = category,
                    address = address,
                    city = city,
                    mapsUrl = buildMapsSearchUrl("$name $address"),
                    imageUrl = buildMapTilePreviewUrl(nodeLat, nodeLon),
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

    /**
     * Backfills a real business photo (via Google Places when [googleApiKey] is configured, or
     * Wikipedia + street-map preview in zero-key mode) for existing cards that lack an [DateIdea.imageUrl].
     */
    suspend fun enrichVenueVisual(idea: DateIdea, googleApiKey: String?): DateIdea? = withContext(Dispatchers.IO) {
        val query = listOf(idea.title, idea.address.ifBlank { idea.city })
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
        if (query.isBlank()) return@withContext null

        if (!googleApiKey.isNullOrBlank()) {
            val gpMatch = runCatching {
                searchGooglePlaces(
                    coupleCode = idea.coupleCode,
                    query = query,
                    lat = null,
                    lon = null,
                    category = idea.category,
                    cityLabel = idea.city,
                    apiKey = googleApiKey.trim()
                ).firstOrNull { isMatchingVenueTitle(idea.title, it.title) }
            }.getOrNull()
            if (gpMatch != null && gpMatch.imageUrl.isNotBlank()) {
                return@withContext idea.copy(
                    imageUrl = gpMatch.imageUrl,
                    address = idea.address.ifBlank { gpMatch.address },
                    rating = idea.rating ?: gpMatch.rating,
                    reviewCount = idea.reviewCount ?: gpMatch.reviewCount,
                    priceLevel = idea.priceLevel.ifBlank { gpMatch.priceLevel },
                    mapsUrl = idea.mapsUrl.ifBlank { gpMatch.mapsUrl },
                    notes = idea.notes.ifBlank { gpMatch.notes }
                )
            }
        }

        val wiki = fetchWikipediaVenuePreview(idea.title, idea.city)
        if (wiki != null && wiki.first.isNotBlank()) {
            val mergedNotes = if (wiki.second.isNotBlank() && !idea.notes.contains(wiki.second)) {
                listOf(wiki.second, idea.notes).filter { it.isNotBlank() }.joinToString("\n")
            } else {
                idea.notes
            }
            return@withContext idea.copy(imageUrl = wiki.first, notes = mergedNotes)
        }

        val geo = geocodeCity(idea.address.ifBlank { "${idea.title} ${idea.city}".trim() })
        if (geo != null) {
            return@withContext idea.copy(imageUrl = buildMapTilePreviewUrl(geo.lat, geo.lon))
        }
        null
    }

    private fun fetchWikipediaVenuePreview(name: String, city: String): Pair<String, String>? = runCatching {
        val searchQuery = listOf(name, city).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (searchQuery.length < 3) return@runCatching null
        val url = "$wikipediaBaseUrl/w/api.php?action=query&generator=search" +
            "&gsrsearch=${URLEncoder.encode(searchQuery, "UTF-8")}&gsrlimit=1" +
            "&prop=pageimages|extracts&piprop=thumbnail&pithumbsize=900" +
            "&exintro=1&explaintext=1&exsentences=2&format=json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val pages = json.parseToJsonElement(resp.body?.string().orEmpty())
                .jsonObject["query"]?.jsonObject?.get("pages")?.jsonObject
                ?: return@runCatching null
            val page = pages.values.firstOrNull()?.jsonObject ?: return@runCatching null
            val pageTitle = page["title"]?.jsonPrimitive?.content.orEmpty()
            if (!isMatchingVenueTitle(name, pageTitle)) return@runCatching null
            val thumb = page["thumbnail"]?.jsonObject?.get("source")?.jsonPrimitive?.content.orEmpty()
            if (!isTrustedImageUrl(thumb)) return@runCatching null
            val extract = page["extract"]?.jsonPrimitive?.content?.trim().orEmpty()
            thumb to extract
        }
    }.getOrNull()

    private fun isMatchingVenueTitle(venueName: String, pageTitle: String): Boolean {
        val genericWords = setOf(
            "the", "and", "for", "with", "cafe", "coffee", "restaurant", "grill",
            "bar", "pub", "park", "museum", "house", "kitchen", "bakery", "pizza",
            "bistro", "tavern", "club", "center", "centre", "garden", "gardens",
            "hotel", "inn", "market", "shop", "store", "lounge", "brewery"
        )
        val venueTokens = venueName.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 && it !in genericWords }
            .toSet()
        if (venueTokens.isEmpty()) return false
        val titleTokens = pageTitle.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 }
            .toSet()
        val matched = venueTokens.count { it in titleTokens }
        return if (venueTokens.size >= 2) {
            matched == venueTokens.size
        } else {
            matched == 1 && titleTokens.size <= 3
        }
    }

    private fun resolveGooglePhotoUri(photoName: String, apiKey: String): String? = runCatching {
        val req = Request.Builder()
            .url("$googlePlacesBaseUrl/v1/$photoName/media?maxWidthPx=900&skipHttpRedirect=true")
            .header("X-Goog-Api-Key", apiKey)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val body = resp.body?.string().orEmpty()
            val photoUri = json.parseToJsonElement(body).jsonObject["photoUri"]?.jsonPrimitive?.content
            photoUri?.takeIf { isTrustedImageUrl(it) }
        }
    }.getOrNull()

    private fun buildMapsSearchUrl(query: String): String =
        "https://www.google.com/maps/search/?api=1&query=${URLEncoder.encode(query.trim(), "UTF-8")}"

    private fun jsonEscape(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    companion object {
        private val US_ZIP_REGEX = Regex("^\\d{5}$")
        private val TRUSTED_IMAGE_HOSTS = setOf(
            "a.basemaps.cartocdn.com",
            "b.basemaps.cartocdn.com",
            "c.basemaps.cartocdn.com",
            "d.basemaps.cartocdn.com",
            "lh3.googleusercontent.com",
            "lh4.googleusercontent.com",
            "lh5.googleusercontent.com",
            "lh6.googleusercontent.com",
            "streetviewpixels-pa.googleapis.com",
            "geo0.ggpht.com",
            "geo1.ggpht.com",
            "geo2.ggpht.com",
            "geo3.ggpht.com",
            "thumb.wikimedia.org",
            "upload.wikimedia.org"
        )

        /**
         * Ensures card background URLs only load over HTTPS from known map-tile or Google Places
         * CDN hosts (preventing untrusted peer-injected tracking URLs or API-key query leaks).
         */
        fun isTrustedImageUrl(url: String): Boolean {
            if (url.isBlank()) return false
            val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
            val host = uri.host?.lowercase() ?: return false
            val hasApiKeyParam = uri.rawQuery?.contains("key=", ignoreCase = true) == true
            return uri.scheme.equals("https", ignoreCase = true) &&
                host in TRUSTED_IMAGE_HOSTS &&
                !hasApiKeyParam
        }

        /**
         * Builds a crisp retina (@2x) CartoDB Voyager street-map tile preview URL centered on [lat], [lon]
         * at zoom 16 (zero API key required).
         */
        fun buildMapTilePreviewUrl(lat: Double, lon: Double, zoom: Int = 16): String {
            val clampedLat = lat.coerceIn(-85.0511, 85.0511)
            val n = 1 shl zoom
            val x = floor(((lon + 180.0) / 360.0) * n).toInt().coerceIn(0, n - 1)
            val latRad = clampedLat * PI / 180.0
            val y = floor((1.0 - asinh(tan(latRad)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
            return "https://a.basemaps.cartocdn.com/rastertiles/voyager/$zoom/$x/$y@2x.png"
        }
    }
}
