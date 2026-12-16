package com.staticradio.app.data.discovery

import com.staticradio.app.data.PopularityTiers
import com.staticradio.app.data.local.StationDao
import com.staticradio.app.data.settings.SettingsRepository

/** Identity keys used to recognise "the same station" across searches. */
object StationKeys {
    /** Scheme-, case- and trailing-slash-insensitive, so http/https twins match. */
    fun url(streamUrl: String): String =
        "url:" + streamUrl.trim().lowercase().removePrefix("https://").removePrefix("http://").trimEnd('/')

    fun uuid(radioBrowserUuid: String): String = "uuid:" + radioBrowserUuid.trim().lowercase()
}

/**
 * Deletes a station and remembers it in a blocklist, so auto-add / discovery
 * never brings a station the user deliberately removed back again.
 */
object StationDeleter {
    suspend fun deleteAndBlock(stationDao: StationDao, settings: SettingsRepository, stationId: String) {
        stationDao.getStationOnce(stationId)?.let { entity ->
            settings.addToDeletedBlocklist(
                listOfNotNull(
                    StationKeys.url(entity.streamUrl),
                    entity.radioBrowserUuid?.takeIf { it.isNotBlank() }?.let { StationKeys.uuid(it) }
                )
            )
        }
        stationDao.deleteStation(stationId)
        PopularityTiers.recompute(stationDao)
    }
}
