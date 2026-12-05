package com.radiomii.ui.screens.nowplaying

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.radiomii.data.player.PlayerController
import com.radiomii.data.prefs.SettingsDataStore
import com.radiomii.data.remote.FaviconFetcherService
import com.radiomii.data.repository.FavoritesRepository
import com.radiomii.data.repository.HistoryRepository
import com.radiomii.data.repository.StationRepository
import com.radiomii.domain.history.findRecentEntry
import com.radiomii.domain.model.AppSettings
import com.radiomii.domain.model.HistoryEntry
import com.radiomii.domain.model.ScheduledNews
import com.radiomii.domain.model.Station
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

// ── Vote outcome ──────────────────────────────────────────────────────────────

sealed class VoteOutcome {
    object Success : VoteOutcome()
    object AlreadyVoted : VoteOutcome()
    object Error : VoteOutcome()
}

// ── Star outcome ──────────────────────────────────────────────────────────────

enum class StarOutcome { STARRED, UNSTARRED }

// ── Icon search state ─────────────────────────────────────────────────────────

sealed class IconSearchState {
    object Idle : IconSearchState()
    object Loading : IconSearchState()
    data class Results(val urls: List<String>) : IconSearchState()
    object NoResults : IconSearchState()
    data class Error(val message: String) : IconSearchState()
}

// ── ViewModel ─────────────────────────────────────────────────────────────────

@HiltViewModel
class NowPlayingViewModel @Inject constructor(
    private val playerController: PlayerController,
    private val favoritesRepository: FavoritesRepository,
    private val stationRepository: StationRepository,
    private val faviconFetcherService: FaviconFetcherService,
    private val settingsDataStore: SettingsDataStore,
    private val historyRepository: HistoryRepository,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsDataStore.settings

    val activeStation = playerController.activeStation
    val isPlaying = playerController.showsStop
    val isLoading = playerController.isLoading
    val metadata = playerController.metadata
    val sleepTimer = playerController.sleepTimer

    val isPlayingNews = playerController.isPlayingNews

    val favorites: StateFlow<List<Station>> = favoritesRepository.favorites

    // The history entry of the song playing now, if it was recorded or starred already.
    val currentTrackEntry: StateFlow<HistoryEntry?> = combine(
        historyRepository.entries, activeStation, metadata,
    ) { entries, station, meta ->
        if (entries == null || station == null || meta == null || !meta.hasContent) return@combine null
        findRecentEntry(entries, station.stationuuid, meta.artist, meta.title, System.currentTimeMillis())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _starEvent = MutableSharedFlow<StarOutcome>()
    val starEvent: SharedFlow<StarOutcome> = _starEvent.asSharedFlow()

    // Stars the playing song, which puts it into the history right away, before the usual
    // play time. Unstarring keeps the entry.
    fun toggleTrackStar() {
        val station = activeStation.value ?: return
        val meta = metadata.value?.takeIf { it.hasContent } ?: return
        val existing = currentTrackEntry.value
        viewModelScope.launch {
            if (existing?.starred == true) {
                historyRepository.setStarred(existing.id, false)
                _starEvent.emit(StarOutcome.UNSTARRED)
            } else {
                historyRepository.record(station, meta.artist, meta.title, starred = true)
                _starEvent.emit(StarOutcome.STARRED)
            }
        }
    }

    private val _voteEvent = MutableSharedFlow<VoteOutcome>()
    val voteEvent: SharedFlow<VoteOutcome> = _voteEvent.asSharedFlow()

    private val _iconSearchState = MutableStateFlow<IconSearchState>(IconSearchState.Idle)
    val iconSearchState: StateFlow<IconSearchState> = _iconSearchState.asStateFlow()

    fun togglePlayPause() = playerController.togglePlayPause()

    fun skipCurrentNews() = playerController.skipCurrentNews()

    fun startSleepTimer(minutes: Int, cancelOnStop: Boolean) =
        playerController.startSleepTimer(minutes, cancelOnStop)

    fun setScheduledNews(news: ScheduledNews) {
        viewModelScope.launch { settingsDataStore.setScheduledNews(news) }
    }

    fun toggleFavorite() {
        val station = activeStation.value ?: return
        viewModelScope.launch {
            val isFav = favorites.value.any { it.stationuuid == station.stationuuid }
            if (isFav) {
                favoritesRepository.removeFavorite(station.stationuuid)
            } else {
                favoritesRepository.addFavorite(station)
            }
        }
    }

    fun vote() {
        val station = activeStation.value ?: return
        viewModelScope.launch {
            val result = stationRepository.vote(station.stationuuid)
            val outcome = when {
                result.isFailure -> VoteOutcome.Error
                result.getOrNull()?.ok == true -> VoteOutcome.Success
                else -> VoteOutcome.AlreadyVoted
            }
            _voteEvent.emit(outcome)
        }
    }

    fun resetSleepTimer() {
        playerController.resetSleepTimer()
    }

    /** Searches for icon candidates for the given homepage URL. */
    fun searchFavicons(homepageUrl: String) {
        viewModelScope.launch {
            _iconSearchState.value = IconSearchState.Loading
            try {
                val results = faviconFetcherService.fetchTopCandidates(homepageUrl, maxResults = 3)
                _iconSearchState.value = if (results.isEmpty()) IconSearchState.NoResults
                else IconSearchState.Results(results)
            } catch (e: Exception) {
                _iconSearchState.value = IconSearchState.Error(e.message ?: "Unknown error")
            }
        }
    }

    /** Persists the chosen favicon URL; the player service applies it to the active station. */
    fun applyFaviconChoice(faviconUrl: String) {
        val station = activeStation.value ?: return
        viewModelScope.launch {
            favoritesRepository.updateFavicon(station.stationuuid, faviconUrl)
        }
        _iconSearchState.value = IconSearchState.Idle
    }

    /** Resets the icon search state (e.g. when dialog is dismissed). */
    fun resetIconSearch() {
        _iconSearchState.value = IconSearchState.Idle
    }
}
