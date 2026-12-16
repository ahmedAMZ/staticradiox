package com.staticradio.app.ui.discover

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.staticradio.app.data.discovery.AutoDiscoveryScheduler
import com.staticradio.app.data.discovery.DiscoveryConfig
import com.staticradio.app.data.discovery.DiscoveryProgress
import com.staticradio.app.data.discovery.DiscoveryResult
import com.staticradio.app.data.discovery.StationDiscovery
import com.staticradio.app.data.local.StationDao
import com.staticradio.app.data.settings.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DiscoverViewModel(
    private val appContext: Context,
    private val settings: SettingsRepository,
    private val stationDao: StationDao
) : ViewModel() {

    val config: StateFlow<DiscoveryConfig> = settings.discoveryConfig
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DiscoveryConfig())
    val autoEnabled: StateFlow<Boolean> = settings.discoveryAutoEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val lastRun: StateFlow<Pair<Long, Int>> = settings.discoveryLastRun
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L to 0)

    val blockedCount: StateFlow<Int> = settings.deletedBlocklist
        .map { set -> set.count { it.startsWith("url:") } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun clearBlocklist() { viewModelScope.launch { settings.clearDeletedBlocklist() } }

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running
    private val _progress = MutableStateFlow<DiscoveryProgress?>(null)
    val progress: StateFlow<DiscoveryProgress?> = _progress
    private val _result = MutableStateFlow<DiscoveryResult?>(null)
    val result: StateFlow<DiscoveryResult?> = _result
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private var job: Job? = null

    private fun update(transform: (DiscoveryConfig) -> DiscoveryConfig) {
        val next = transform(config.value)
        viewModelScope.launch { settings.setDiscoveryConfig(next) }
    }

    fun setCountries(codes: List<String>) = update { it.copy(countryCodes = codes) }
    fun setLanguages(languages: List<String>) = update { it.copy(languages = languages) }
    fun setLimit(value: Int) = update { it.copy(limitPerCombo = value) }
    fun setMinBitrate(value: Int) = update { it.copy(minBitrate = value) }
    fun setUseRadioBrowser(value: Boolean) = update { it.copy(useRadioBrowser = value) }
    fun setUseRadioGarden(value: Boolean) = update { it.copy(useRadioGarden = value) }

    fun setAutoEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settings.setDiscoveryAutoEnabled(enabled)
            AutoDiscoveryScheduler.setEnabled(appContext, enabled)
        }
    }

    fun runNow() {
        val cfg = config.value
        if (_running.value) return
        if (cfg.isEmpty) { _error.value = "Pick at least one country or language first."; return }
        if (!cfg.useRadioBrowser && !cfg.useRadioGarden) { _error.value = "Turn on at least one source."; return }
        _error.value = null
        _result.value = null
        _progress.value = null
        _running.value = true
        job = viewModelScope.launch {
            try {
                val res = StationDiscovery(stationDao).run(cfg, settings.deletedBlocklist.first()) { _progress.value = it }
                _result.value = res
                settings.setDiscoveryLastRun(System.currentTimeMillis(), res.added)
                if (res.added == 0 && res.failedRequests > 0) {
                    _error.value = "Couldn't reach the station directories — check your connection."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "Something went wrong: ${e.message ?: "unknown error"}"
            } finally {
                _running.value = false
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _running.value = false
    }

    fun dismissMessages() { _result.value = null; _error.value = null }

    class Factory(
        private val appContext: Context,
        private val settings: SettingsRepository,
        private val stationDao: StationDao
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            DiscoverViewModel(appContext, settings, stationDao) as T
    }
}
