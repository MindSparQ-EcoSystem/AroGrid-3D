package com.example.data.offline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PlacePreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val defaultRadiusKm: Double
) {
    fun toBoundingBox(radiusKm: Double = defaultRadiusKm): GeoBoundingBox =
        GeoBoundingBox.fromCenterRadiusKm(latitude, longitude, radiusKm)
}

data class PlaceSearchResult(
    val name: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val boundingBox: GeoBoundingBox
)

/**
 * Open-source Place Presets (Nepal) & rate-limited Geocoding Search (Photon -> Nominatim fallback).
 * Zero paid API keys; strictly obeys >= 1.1s request spacing and identifies User-Agent.
 */
class PlaceSearchService {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val rateMutex = Mutex()
    private var lastRequestAtMs = 0L

    val nepalPresets: List<PlacePreset> = listOf(
        PlacePreset(
            id = "butwal",
            name = "Butwal City & Chure Hills",
            subtitle = "Traffic Chowk · Tinau River → Palpa Ridge",
            latitude = 27.6998,
            longitude = 83.4652,
            defaultRadiusKm = 3.2
        ),
        PlacePreset(
            id = "lumbini",
            name = "Lumbini Sacred Garden",
            subtitle = "Rupandehi · UNESCO Heritage Zone",
            latitude = 27.4833,
            longitude = 83.2767,
            defaultRadiusKm = 3.5
        ),
        PlacePreset(
            id = "dang",
            name = "Dang Valley (Ghorahi)",
            subtitle = "Lumbini · Inner Valley 645m",
            latitude = 28.0419,
            longitude = 82.4875,
            defaultRadiusKm = 4.5
        ),
        PlacePreset(
            id = "kathmandu",
            name = "Kathmandu Valley Core",
            subtitle = "Bagmati · Basin 1,355m & Hills",
            latitude = 27.7172,
            longitude = 85.3240,
            defaultRadiusKm = 4.5
        ),
        PlacePreset(
            id = "pokhara",
            name = "Pokhara & Sarangkot",
            subtitle = "Gandaki · Phewa 822m → 1,592m",
            latitude = 28.2096,
            longitude = 83.9856,
            defaultRadiusKm = 4.5
        ),
        PlacePreset(
            id = "chitwan",
            name = "Chitwan (Bharatpur / Sauraha)",
            subtitle = "Bagmati · Narayani River Basin",
            latitude = 27.6766,
            longitude = 84.4350,
            defaultRadiusKm = 4.0
        ),
        PlacePreset(
            id = "biratnagar",
            name = "Biratnagar City",
            subtitle = "Koshi · Eastern Terai Hub",
            latitude = 26.4525,
            longitude = 87.2718,
            defaultRadiusKm = 3.8
        ),
        PlacePreset(
            id = "dharan",
            name = "Dharan & Bhedetar Ridge",
            subtitle = "Koshi · Foothills 350m → 1,420m",
            latitude = 26.8065,
            longitude = 87.2846,
            defaultRadiusKm = 3.8
        ),
        PlacePreset(
            id = "nepalgunj",
            name = "Nepalgunj Sector",
            subtitle = "Lumbini · Banke Western Terai",
            latitude = 28.0500,
            longitude = 81.6167,
            defaultRadiusKm = 3.8
        )
    )

    suspend fun searchPlaces(query: String): Result<List<PlaceSearchResult>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext Result.success(emptyList())

        rateMutex.withLock {
            val now = System.currentTimeMillis()
            val wait = 1100L - (now - lastRequestAtMs)
            if (wait > 0L) {
                kotlinx.coroutines.delay(wait)
            }
            lastRequestAtMs = System.currentTimeMillis()
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")

        // 1. Try Photon (Komoot open OSM geocoder)
        val photonAttempt = runCatching { queryPhoton(encoded) }
        if (photonAttempt.isSuccess && photonAttempt.getOrThrow().isNotEmpty()) {
            return@withContext photonAttempt
        }

        // 2. Fallback to Nominatim OSM
        runCatching { queryNominatim(encoded) }
    }

    private fun queryPhoton(encodedQuery: String): List<PlaceSearchResult> {
        val req = Request.Builder()
            .url("https://photon.komoot.io/api/?q=$encodedQuery&limit=8")
            .header("User-Agent", USER_AGENT)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Photon HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val root = JSONObject(body)
            val features = root.optJSONArray("features") ?: return emptyList()
            val list = mutableListOf<PlaceSearchResult>()
            for (i in 0 until features.length()) {
                val f = features.getJSONObject(i)
                val coords = f.getJSONObject("geometry").getJSONArray("coordinates")
                val lng = coords.getDouble(0)
                val lat = coords.getDouble(1)
                val props = f.optJSONObject("properties") ?: JSONObject()
                val name = props.optString("name").ifBlank { props.optString("city") }.ifBlank { "Location" }
                val parts = listOfNotNull(
                    props.optString("city").takeIf { it.isNotBlank() && it != name },
                    props.optString("state").takeIf { it.isNotBlank() },
                    props.optString("country").takeIf { it.isNotBlank() }
                )
                val extent = props.optJSONArray("extent")
                val box = if (extent != null && extent.length() == 4) {
                    // Photon extent is [minLon, maxLat, maxLon, minLat]
                    val minLng = extent.getDouble(0)
                    val maxLat = extent.getDouble(1)
                    val maxLng = extent.getDouble(2)
                    val minLat = extent.getDouble(3)
                    if (maxLat > minLat && maxLng > minLng && (maxLat - minLat) < 0.25 && (maxLng - minLng) < 0.25) {
                        GeoBoundingBox(minLat, maxLat, minLng, maxLng)
                    } else {
                        GeoBoundingBox.fromCenterRadiusKm(lat, lng, 4.0)
                    }
                } else {
                    GeoBoundingBox.fromCenterRadiusKm(lat, lng, 4.0)
                }
                list.add(
                    PlaceSearchResult(
                        name = name,
                        subtitle = parts.joinToString(" · ").ifBlank { "%.4f, %.4f".format(lat, lng) },
                        latitude = lat,
                        longitude = lng,
                        boundingBox = box
                    )
                )
            }
            return list
        }
    }

    private fun queryNominatim(encodedQuery: String): List<PlaceSearchResult> {
        val req = Request.Builder()
            .url("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=6&q=$encodedQuery")
            .header("User-Agent", USER_AGENT)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Nominatim HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val arr = JSONArray(body)
            val list = mutableListOf<PlaceSearchResult>()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val lat = item.getString("lat").toDouble()
                val lng = item.getString("lon").toDouble()
                val displayName = item.optString("display_name", "Location")
                val shortName = displayName.substringBefore(",").trim().ifBlank { "Location" }
                val subtitle = displayName.substringAfter(",", "").trim().ifBlank { "%.4f, %.4f".format(lat, lng) }
                val bb = item.optJSONArray("boundingbox")
                val box = if (bb != null && bb.length() == 4) {
                    val minLat = bb.getString(0).toDouble()
                    val maxLat = bb.getString(1).toDouble()
                    val minLng = bb.getString(2).toDouble()
                    val maxLng = bb.getString(3).toDouble()
                    if (maxLat > minLat && maxLng > minLng && (maxLat - minLat) < 0.25 && (maxLng - minLng) < 0.25) {
                        GeoBoundingBox(minLat, maxLat, minLng, maxLng)
                    } else {
                        GeoBoundingBox.fromCenterRadiusKm(lat, lng, 4.0)
                    }
                } else {
                    GeoBoundingBox.fromCenterRadiusKm(lat, lng, 4.0)
                }
                list.add(
                    PlaceSearchResult(
                        name = shortName,
                        subtitle = subtitle,
                        latitude = lat,
                        longitude = lng,
                        boundingBox = box
                    )
                )
            }
            return list
        }
    }

    companion object {
        private const val USER_AGENT = "AeroGrid3D-MindSparQ/1.0 (https://www.mindsparqeducation.com.np; merokhoj@gmail.com)"
    }
}
