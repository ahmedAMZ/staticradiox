package com.staticradio.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class RadioGardenStation(
    val channelId: String,
    val name: String,
    val placeTitle: String,
    val countryName: String,
    val latitude: Double?,
    val longitude: Double?,
    val websiteUrl: String?
) {
    /** Stable redirecting stream endpoint — resolves to the station's real stream. */
    val streamUrl: String
        get() = "https://radio.garden/api/ara/content/listen/$channelId/channel.mp3"
}

/**
 * Secondary source: Radio Garden (radio.garden). It has no official public
 * API — these are the endpoints its own web app uses, so this is best-effort
 * and every failure is swallowed (the caller just gets fewer/no stations).
 *
 * Radio Garden is organised by city, not language, so it can only be queried
 * by country; its stations carry no language information.
 */
class RadioGardenApi(private val client: OkHttpClient = OkHttpClient()) {

    private val json = Json { ignoreUnknownKeys = true }
    private val base = "https://radio.garden/api/ara/content"

    private fun fetch(url: String): JsonObject? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "StaticRadioApp/1.6 (Android; personal project)")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body?.string() ?: return@use null
            json.parseToJsonElement(body) as? JsonObject
        }
    }.getOrNull()

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun norm(name: String): String =
        name.lowercase().replace("the ", "").replace(Regex("[^a-z ]"), "").trim()

    suspend fun stationsForCountry(
        countryName: String,
        maxPlaces: Int = 25,
        limit: Int = 100
    ): List<RadioGardenStation> = withContext(Dispatchers.IO) {
        val root = fetch("$base/places") ?: return@withContext emptyList()
        val places = root["data"].obj()?.get("list").arr() ?: return@withContext emptyList()

        val wanted = norm(countryName)
        val matching = places.mapNotNull { it.obj() }
            .filter { norm(it["country"].str() ?: "") == wanted }
            .sortedByDescending { (it["size"] as? JsonPrimitive)?.intOrNull ?: 0 }
            .take(maxPlaces)

        val out = LinkedHashMap<String, RadioGardenStation>()
        for (place in matching) {
            if (out.size >= limit) break
            val placeId = place["id"].str() ?: continue
            val placeTitle = place["title"].str() ?: ""
            val geo = place["geo"].arr()
            val lon = (geo?.getOrNull(0) as? JsonPrimitive)?.doubleOrNull
            val lat = (geo?.getOrNull(1) as? JsonPrimitive)?.doubleOrNull

            val page = fetch("$base/page/$placeId/channels") ?: continue
            val sections = page["data"].obj()?.get("content").arr() ?: continue
            for (section in sections) {
                val items = section.obj()?.get("items").arr() ?: continue
                for (item in items) {
                    val channel = item.obj()?.get("page").obj() ?: continue
                    val url = channel["url"].str() ?: continue
                    if (!url.contains("/listen/")) continue
                    val channelId = url.trimEnd('/').substringAfterLast('/')
                    val name = channel["title"].str() ?: continue
                    if (channelId.isBlank() || out.containsKey(channelId)) continue
                    out[channelId] = RadioGardenStation(
                        channelId = channelId,
                        name = name,
                        placeTitle = placeTitle,
                        countryName = countryName,
                        latitude = lat,
                        longitude = lon,
                        websiteUrl = null
                    )
                    if (out.size >= limit) break
                }
                if (out.size >= limit) break
            }
            delay(150) // be polite to an unofficial API
        }
        out.values.toList()
    }
}
