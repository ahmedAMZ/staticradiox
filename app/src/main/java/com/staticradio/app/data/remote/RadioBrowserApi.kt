package com.staticradio.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Talks to the public Radio Browser API (radio-browser.info), a community-run
 * directory of internet radio streams. No API key required.
 *
 * The project runs several mirrors. Instead of pinning one server, the list is
 * discovered from all.api.radio-browser.info and every request fails over to
 * the next mirror on error. [baseUrl] pins one server (mainly for tests).
 */
class RadioBrowserApi(
    private val client: OkHttpClient = OkHttpClient(),
    private val baseUrl: String? = null
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var mirrors: List<String>? = null

    private suspend fun mirrorList(): List<String> {
        baseUrl?.let { return listOf(it) }
        mirrors?.let { return it }
        val discovered = runCatching {
            val body = rawGet("https://all.api.radio-browser.info/json/servers") ?: return@runCatching emptyList()
            json.parseToJsonElement(body).jsonArray
                .mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.content }
                .filter { it.isNotBlank() }
                .map { "https://$it" }
                .distinct()
                .shuffled()
        }.getOrDefault(emptyList())
        val result = discovered.ifEmpty { FALLBACK_MIRRORS }
        mirrors = result
        return result
    }

    private suspend fun rawGet(url: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            // radio-browser.info's usage guidelines ask for a descriptive User-Agent.
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body?.string()
        }
    }

    /**
     * GET [path] with [params] against each mirror in turn until one answers.
     * Returns null only when every mirror failed (network down / all errors).
     */
    private suspend fun get(path: String, params: List<Pair<String, String>>): String? {
        for (mirror in mirrorList()) {
            val body = runCatching {
                val builder = "$mirror$path".toHttpUrl().newBuilder()
                params.forEach { (k, v) -> builder.addQueryParameter(k, v) }
                rawGet(builder.build().toString())
            }.getOrNull()
            if (body != null) return body
        }
        return null
    }

    private fun parseStations(body: String?): List<RadioBrowserStation> =
        if (body == null) emptyList()
        else runCatching { json.decodeFromString<List<RadioBrowserStation>>(body) }.getOrDefault(emptyList())

    suspend fun searchStations(query: String, limit: Int = 30): List<RadioBrowserStation> =
        parseStations(
            get(
                "/json/stations/search",
                listOf(
                    "name" to query,
                    "limit" to limit.toString(),
                    "hidebroken" to "true",
                    "order" to "clickcount",
                    "reverse" to "true"
                )
            )
        )

    /** Same advanced-search endpoint, filtered by community-provided tag instead of station name. */
    suspend fun searchStationsByTag(tag: String, limit: Int = 30): List<RadioBrowserStation> =
        parseStations(
            get(
                "/json/stations/search",
                listOf(
                    "tag" to tag,
                    "limit" to limit.toString(),
                    "hidebroken" to "true",
                    "order" to "clickcount",
                    "reverse" to "true"
                )
            )
        )

    /**
     * Most-clicked working stations for a country and/or language.
     *
     * [countryCode] is an exact ISO 3166-1 alpha-2 match. [language] is Radio
     * Browser's free-text language name (lowercase English, e.g. "arabic");
     * it is matched as a substring so multi-language stations are included.
     * Returns null if every mirror failed, so callers can tell "no results"
     * apart from "network problem".
     */
    suspend fun searchByCountryAndLanguage(
        countryCode: String?,
        language: String?,
        limit: Int,
        offset: Int = 0,
        minBitrate: Int = 0
    ): List<RadioBrowserStation>? {
        val params = mutableListOf(
            "limit" to limit.toString(),
            "offset" to offset.toString(),
            "hidebroken" to "true",
            "order" to "clickcount",
            "reverse" to "true"
        )
        if (!countryCode.isNullOrBlank()) params += "countrycode" to countryCode.trim().uppercase()
        if (!language.isNullOrBlank()) params += "language" to language.trim().lowercase()
        if (minBitrate > 0) params += "bitrateMin" to minBitrate.toString()
        val body = get("/json/stations/search", params) ?: return null
        return parseStations(body)
    }

    private companion object {
        const val USER_AGENT = "StaticRadioApp/1.6 (Android; personal project)"
        val FALLBACK_MIRRORS = listOf(
            "https://de1.api.radio-browser.info",
            "https://de2.api.radio-browser.info",
            "https://fi1.api.radio-browser.info",
            "https://nl1.api.radio-browser.info"
        )
    }
}
