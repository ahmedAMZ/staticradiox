package com.staticradio.app.data.discovery

import com.staticradio.app.data.PopularityTiers
import com.staticradio.app.data.local.StationDao
import com.staticradio.app.data.local.StationEntity
import com.staticradio.app.data.remote.RadioBrowserApi
import com.staticradio.app.data.remote.RadioGardenApi
import com.staticradio.app.ui.common.KnownCountries
import java.util.UUID

/**
 * Finds stations for the chosen countries/languages on the public directories
 * (Radio Browser, optionally Radio Garden) and saves the new ones straight
 * into the collection. Country and language are stored on each station, so the
 * existing Country filter (and the new Language filter) group them.
 *
 * Existing stations are never touched: anything whose stream URL (or Radio
 * Browser id) is already saved is skipped, so running this repeatedly only
 * adds what's new.
 */
class StationDiscovery(
    private val stationDao: StationDao,
    private val radioBrowser: RadioBrowserApi = RadioBrowserApi(),
    private val radioGarden: RadioGardenApi = RadioGardenApi()
) {

    suspend fun run(
        config: DiscoveryConfig,
        blocked: Set<String> = emptySet(),
        onProgress: (DiscoveryProgress) -> Unit = {}
    ): DiscoveryResult {
        if (config.isEmpty) return DiscoveryResult(0, 0, 0, emptyMap())

        val knownUrls = stationDao.getAllStreamUrls().map { StationKeys.url(it) }.toMutableSet()
        val knownUuids = stationDao.getAllRadioBrowserUuids().toMutableSet()

        // Country x language combinations. An empty side means "any".
        val countries: List<String?> = config.countryCodes.ifEmpty { listOf(null) }
        val languages: List<String?> = config.languages.ifEmpty { listOf(null) }
        val combos = countries.flatMap { c -> languages.map { l -> c to l } }.take(MAX_COMBOS)

        val steps = combos.size + if (config.useRadioGarden) config.countryCodes.size else 0
        var step = 0
        var added = 0
        var duplicates = 0
        var failed = 0
        val byCountry = LinkedHashMap<String, Int>()

        fun report(label: String) = onProgress(DiscoveryProgress(step, steps, label, added))

        suspend fun save(
            streamUrl: String, name: String, country: String?, language: String?,
            image: String?, bitrate: Int?, uuid: String?, clicks: Long?,
            lat: Double?, lon: Double?, website: String?
        ): Boolean {
            val key = StationKeys.url(streamUrl)
            // Deleted by the user earlier -> never bring it back.
            if (key in blocked || (uuid != null && StationKeys.uuid(uuid) in blocked)) {
                duplicates++
                return false
            }
            if (key in knownUrls || (uuid != null && uuid in knownUuids)) {
                duplicates++
                return false
            }
            knownUrls += key
            uuid?.let { knownUuids += it }
            stationDao.insertStation(
                StationEntity(
                    id = UUID.randomUUID().toString(),
                    streamUrl = streamUrl,
                    radioBrowserUuid = uuid,
                    nameSource = name,
                    nameOverride = null,
                    imageSource = image,
                    imageOverride = null,
                    countryCodeSource = country,
                    countryCodeOverride = null,
                    latitudeSource = lat,
                    latitudeOverride = null,
                    longitudeSource = lon,
                    longitudeOverride = null,
                    genreSource = null,
                    genreOverride = null,
                    bitrateSource = bitrate,
                    bitrateOverride = null,
                    descriptionSource = null,
                    descriptionOverride = null,
                    languageSource = language,
                    languageOverride = null,
                    websiteUrl = website,
                    isFavorite = false,
                    clickCountSnapshot = clicks,
                    popularityTier = null,
                    nowPlayingCache = null,
                    dateAddedEpochMillis = System.currentTimeMillis()
                )
            )
            added++
            return true
        }

        // ---- Radio Browser ----
        if (config.useRadioBrowser) {
            for ((country, language) in combos) {
                report(comboLabel(country, language))
                var offset = 0
                var taken = 0
                while (taken < config.limitPerCombo) {
                    val pageSize = minOf(PAGE_SIZE, config.limitPerCombo - taken)
                    val page = radioBrowser.searchByCountryAndLanguage(
                        countryCode = country,
                        language = language,
                        limit = pageSize,
                        offset = offset,
                        minBitrate = config.minBitrate
                    )
                    if (page == null) { failed++; break }
                    if (page.isEmpty()) break
                    for (station in page) {
                        val url = station.streamUrl
                        if (station.name.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) continue
                        val countryCode = station.countryCode.ifBlank { country ?: "" }.uppercase().ifBlank { null }
                        val saved = save(
                            streamUrl = url,
                            name = station.name.trim(),
                            country = countryCode,
                            language = station.language.ifBlank { language ?: "" }.lowercase().ifBlank { null },
                            image = station.favicon.ifBlank { null },
                            bitrate = station.bitrate.takeIf { it > 0 },
                            uuid = station.stationUuid,
                            clicks = station.clickCount,
                            lat = station.geoLat,
                            lon = station.geoLong,
                            website = station.homepage.ifBlank { null }
                        )
                        if (saved) {
                            byCountry[countryCode ?: "—"] = (byCountry[countryCode ?: "—"] ?: 0) + 1
                        }
                    }
                    taken += page.size
                    offset += page.size
                    if (page.size < pageSize) break
                }
                step++
                report(comboLabel(country, language))
            }
        }

        // ---- Radio Garden (country only — it has no language data) ----
        if (config.useRadioGarden) {
            for (code in config.countryCodes) {
                val countryName = KnownCountries.nameForCode(code)
                report("Radio Garden · ${countryName ?: code}")
                if (countryName != null) {
                    val found = runCatching {
                        radioGarden.stationsForCountry(countryName, limit = config.limitPerCombo)
                    }.getOrNull()
                    if (found == null) failed++
                    else for (s in found) {
                        val saved = save(
                            streamUrl = s.streamUrl,
                            name = s.name.trim(),
                            country = code.uppercase(),
                            language = null,
                            image = null,
                            bitrate = null,
                            uuid = null,
                            clicks = null,
                            lat = s.latitude,
                            lon = s.longitude,
                            website = s.websiteUrl
                        )
                        if (saved) byCountry[code.uppercase()] = (byCountry[code.uppercase()] ?: 0) + 1
                    }
                }
                step++
                report("Radio Garden · ${countryName ?: code}")
            }
        }

        if (added > 0) PopularityTiers.recompute(stationDao)
        return DiscoveryResult(added, duplicates, failed, byCountry)
    }

    private fun comboLabel(country: String?, language: String?): String {
        val c = country?.let { KnownCountries.nameForCode(it) ?: it }
        return listOfNotNull(c, language).joinToString(" · ").ifBlank { "All" }
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val MAX_COMBOS = 60
    }
}
