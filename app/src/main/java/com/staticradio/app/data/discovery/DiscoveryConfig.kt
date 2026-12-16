package com.staticradio.app.data.discovery

/**
 * What the "Auto-add stations" feature should look for. Persisted in
 * SettingsRepository so the background worker runs with the same choices
 * the user made on screen.
 */
data class DiscoveryConfig(
    /** ISO 3166-1 alpha-2 codes, e.g. "EG", "SA". */
    val countryCodes: List<String> = emptyList(),
    /** Language display names, e.g. "Arabic". Matched case-insensitively. */
    val languages: List<String> = emptyList(),
    /** Max stations fetched per country/language combination. */
    val limitPerCombo: Int = 50,
    /** 0 = any bitrate. */
    val minBitrate: Int = 0,
    val useRadioBrowser: Boolean = true,
    val useRadioGarden: Boolean = false
) {
    val isEmpty: Boolean get() = countryCodes.isEmpty() && languages.isEmpty()
}

data class DiscoveryProgress(
    val step: Int,
    val totalSteps: Int,
    val label: String,
    val addedSoFar: Int
)

data class DiscoveryResult(
    val added: Int,
    val duplicatesSkipped: Int,
    val failedRequests: Int,
    val addedByCountry: Map<String, Int>
)
