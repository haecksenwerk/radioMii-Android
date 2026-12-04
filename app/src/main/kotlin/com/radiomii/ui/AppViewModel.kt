package com.radiomii.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.radiomii.data.player.PlayerController
import com.radiomii.data.prefs.SettingsDataStore
import com.radiomii.data.repository.FavoritesRepository
import com.radiomii.domain.model.AppSettings
import com.radiomii.domain.model.IcyMetadata
import com.radiomii.domain.model.ScheduledNews
import com.radiomii.domain.model.SearchOptions
import com.radiomii.domain.model.SleepTimerState
import com.radiomii.domain.model.Station
import com.radiomii.domain.error.GlobalErrorManager
import com.radiomii.domain.error.GlobalError
import com.radiomii.data.remote.NetworkMonitor
import com.radiomii.data.repository.StationRepository
import com.radiomii.util.runCatchingCancellable
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// App-level ViewModel — shared playback state across all screens.
@HiltViewModel
class AppViewModel @Inject constructor(
    private val playerController: PlayerController,
    private val settingsDataStore: SettingsDataStore,
    private val favoritesRepository: FavoritesRepository,
    private val stationRepository: StationRepository,
    private val networkMonitor: NetworkMonitor,
    private val globalErrorManager: GlobalErrorManager,
) : ViewModel() {

    val globalErrorEvent = globalErrorManager.errorEvent

    val settings: StateFlow<AppSettings> = settingsDataStore.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings(),
    )

    suspend fun takeLegacyLanguage(): String? = settingsDataStore.takeLegacyLanguage()

    val activeStation: StateFlow<Station?> = playerController.activeStation.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    val isPlaying: StateFlow<Boolean> = playerController.showsStop.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    val isLoading: StateFlow<Boolean> = playerController.isLoading.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    val metadata: StateFlow<IcyMetadata?> = playerController.metadata.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )


    val sleepTimer: StateFlow<SleepTimerState> = playerController.sleepTimer.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SleepTimerState(),
    )

    val isPlayingNews: StateFlow<Boolean> = playerController.isPlayingNews.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    // Null until the favorites are loaded; the splash screen waits for that.
    val hasFavorites: StateFlow<Boolean?> = favoritesRepository.data.map { it?.stations?.isNotEmpty() }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = null,
    )

    // Checks the connection in the background; the app is usable meanwhile, e.g. for favorites.
    // The loaded page is handed to the search screen.
    init {
        viewModelScope.launch {
            if (!networkMonitor.isConnected()) {
                globalErrorManager.emitError(GlobalError.NO_INTERNET)
                return@launch
            }
            val searchOptions = settingsDataStore.settingsFlow.first().searchOptions
            runCatchingCancellable { stationRepository.preloadStartPage(searchOptions).await() }
                .onFailure { globalErrorManager.emitError(GlobalError.SERVER_UNREACHABLE) }
        }
    }

    fun play(station: Station) = playerController.playStation(station)
    fun togglePlayPause() = playerController.togglePlayPause()
    fun skipCurrentNews() = playerController.skipCurrentNews()
    fun startSleepTimer(minutes: Int, cancelOnStop: Boolean = false) = playerController.startSleepTimer(minutes, cancelOnStop)
    fun resetSleepTimer() = playerController.resetSleepTimer()
    fun setScheduledNews(news: ScheduledNews) = viewModelScope.launch { settingsDataStore.setScheduledNews(news) }
    fun setCompactRow(compact: Boolean) = viewModelScope.launch { settingsDataStore.setCompactRow(compact) }
    fun setShowFilterBar(show: Boolean) = viewModelScope.launch { settingsDataStore.setShowFilterBar(show) }
    fun setSearchHintShown(shown: Boolean) = viewModelScope.launch { settingsDataStore.setSearchHintShown(shown) }
    fun setFavoritesHintShown(shown: Boolean) = viewModelScope.launch { settingsDataStore.setFavoritesHintShown(shown) }
    fun setSearchOptions(opts: SearchOptions) = viewModelScope.launch { settingsDataStore.setSearchOptions(opts) }
}
