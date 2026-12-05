package com.radiomii.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.radiomii.data.prefs.FavoritesData
import com.radiomii.data.prefs.NewerBackupVersionException
import com.radiomii.data.prefs.SanitizedBackup
import com.radiomii.data.prefs.parseBackup
import com.radiomii.data.prefs.SettingsDataStore
import com.radiomii.data.repository.FavoritesRepository
import com.radiomii.data.repository.HistoryRepository
import com.radiomii.data.repository.StationRepository
import com.radiomii.domain.model.AppSettings
import com.radiomii.domain.model.Country
import com.radiomii.domain.model.TagShortcutMode
import com.radiomii.domain.model.MusicProvider
import com.radiomii.domain.model.SearchOptions
import com.radiomii.domain.model.SortOrder
import com.radiomii.domain.model.Station
import com.radiomii.domain.model.ThemeColor
import com.radiomii.domain.model.ThemeMode
import com.radiomii.util.runCatchingCancellable
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import javax.inject.Inject

sealed class ImportExportEvent {
    data object Saved : ImportExportEvent()
    data object Loaded : ImportExportEvent()
    data class Merged(val added: Int, val skipped: Int) : ImportExportEvent()
    data object SaveError : ImportExportEvent()
    data object LoadError : ImportExportEvent()
    data object LoadErrorNewerVersion : ImportExportEvent()
}

// A parsed backup waiting for the user to confirm that it replaces the current favorites.
data class PendingImport(val backup: SanitizedBackup, val currentCount: Int)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: SettingsDataStore,
    private val stationRepository: StationRepository,
    private val favoritesRepository: FavoritesRepository,
    private val historyRepository: HistoryRepository,
    private val json: Json,
) : ViewModel() {

    val settings = store.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private val _countries = MutableStateFlow<List<Country>>(emptyList())
    val countries = _countries.asStateFlow()

    private val _countriesLoading = MutableStateFlow(false)
    val countriesLoading = _countriesLoading.asStateFlow()

    private val _importExportMessage = MutableStateFlow<ImportExportEvent?>(null)
    val importExportMessage = _importExportMessage.asStateFlow()

    fun loadCountries() {
        if (_countries.value.isNotEmpty() || _countriesLoading.value) return
        viewModelScope.launch {
            _countriesLoading.value = true
            runCatchingCancellable { stationRepository.getCountries() }
                .onSuccess { _countries.value = it }
            _countriesLoading.value = false
        }
    }

    // Appearance
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { store.setThemeMode(mode) }
    fun setThemeColor(color: ThemeColor) = viewModelScope.launch { store.setThemeColor(color) }
    fun setCustomColorIndex(index: Int) = viewModelScope.launch { store.setCustomColorIndex(index) }
    fun setTrueBlack(enabled: Boolean) = viewModelScope.launch { store.setTrueBlack(enabled) }

    // Playback
    fun setBackgroundPlayback(enabled: Boolean) = viewModelScope.launch { store.setBackgroundPlayback(enabled) }
    fun setShowFindOnButton(enabled: Boolean) = viewModelScope.launch { store.setShowFindOnButton(enabled) }
    fun setFindOnProvider(provider: MusicProvider) = viewModelScope.launch { store.setFindOnProvider(provider) }

    // History
    fun setHistoryLimit(limit: Int) = viewModelScope.launch { store.setHistoryLimit(limit) }
    // Turning the history off deletes it completely, saved songs included.
    fun setHistoryEnabled(enabled: Boolean) = viewModelScope.launch {
        store.setHistoryEnabled(enabled)
        if (!enabled) historyRepository.clear(keepStarred = false)
    }
    val hasHistory: StateFlow<Boolean> = historyRepository.entries
        .map { !it.isNullOrEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setConfirmHistoryClear(confirm: Boolean) = viewModelScope.launch { store.setConfirmHistoryClear(confirm) }

    // Favorites
    fun setHighlightUnassigned(enabled: Boolean) = viewModelScope.launch { store.setHighlightUnassigned(enabled) }
    fun clearAllFavorites() = viewModelScope.launch { favoritesRepository.clearAll(alsoFilters = true) }

    val filterNames: StateFlow<List<String>> = favoritesRepository.filtersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun createFilter(name: String) {
        viewModelScope.launch { favoritesRepository.createFilter(name) }
    }

    fun reorderFilters(reordered: List<String>) {
        viewModelScope.launch { favoritesRepository.reorderFilters(reordered) }
    }

    fun deleteFilter(filterName: String) {
        viewModelScope.launch { favoritesRepository.deleteFilter(filterName) }
    }

    fun addFavorite(station: Station) {
        viewModelScope.launch { favoritesRepository.addFavorite(station) }
    }

    // Last backup URI, null if none.
    val lastExportUri: StateFlow<String?> = store.lastExportUriFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Delegates to SettingsDataStore.updateSearchOptions() to prevent concurrent-write races.
    fun updateSearchOptions(updater: SearchOptions.() -> SearchOptions) {
        viewModelScope.launch { store.updateSearchOptions(updater) }
    }

    fun setSearchHideBroken(enabled: Boolean) = updateSearchOptions { copy(hidebroken = enabled) }
    fun setSearchHttpsOnly(enabled: Boolean) = updateSearchOptions { copy(isHttpsOnly = enabled) }
    fun setSearchShowTagButtons(enabled: Boolean) = updateSearchOptions { copy(showTagButtons = enabled) }
    fun setSearchTagOrder(order: List<String>) = updateSearchOptions { copy(tagOrder = order) }
    fun setSearchGenreSuggestionMode(mode: TagShortcutMode) = updateSearchOptions { copy(tagShortcutMode = mode) }
    fun setSearchCountry(country: String) = updateSearchOptions { copy(country = country) }
    fun setSearchBitrateMin(bitrate: Int) = updateSearchOptions { copy(bitrateMin = bitrate) }
    fun setSearchSortOrder(order: SortOrder) = updateSearchOptions {
        val defaultReverse = order != SortOrder.COUNTRY && order != SortOrder.NAME
        copy(sortOrder = order, reverse = defaultReverse)
    }
    fun setSearchReverse(reverse: Boolean) = updateSearchOptions { copy(reverse = reverse) }

    private val _pendingImport = MutableStateFlow<PendingImport?>(null)
    val pendingImport = _pendingImport.asStateFlow()

    // Writes favorites JSON to the given SAF URI.
    fun saveFavoritesToUri(uri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val data = favoritesRepository.getSnapshot()
                    val jsonStr = json.encodeToString(FavoritesData.serializer(), data)
                    context.contentResolver.openOutputStream(uri, "wt")
                        ?.use { it.write(jsonStr.toByteArray()) }
                        ?: error("Cannot open output stream for URI: $uri")
                    runCatching {
                        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        context.contentResolver.takePersistableUriPermission(uri, flags)
                    }
                }
            }.onSuccess {
                store.setLastExportUri(uri.toString())
                _importExportMessage.value = ImportExportEvent.Saved
            }.onFailure {
                _importExportMessage.value = ImportExportEvent.SaveError
            }
        }
    }

    // Re-saves to the last backup URI; clears it on failure (e.g. revoked permission).
    fun overwriteLastBackup() {
        viewModelScope.launch {
            val uriString = store.lastExportUriFlow.first() ?: run {
                _importExportMessage.value = ImportExportEvent.SaveError
                return@launch
            }
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val uri = uriString.toUri()
                    val data = favoritesRepository.getSnapshot()
                    val jsonStr = json.encodeToString(FavoritesData.serializer(), data)
                    context.contentResolver.openOutputStream(uri, "wt")
                        ?.use { it.write(jsonStr.toByteArray()) }
                        ?: error("Cannot open output stream for URI: $uri")
                }
            }.onSuccess {
                _importExportMessage.value = ImportExportEvent.Saved
            }.onFailure {
                store.setLastExportUri(null)
                _importExportMessage.value = ImportExportEvent.SaveError
            }
        }
    }

    // Reads the backup and asks for confirmation if there is anything that would be replaced.
    fun loadFavoritesFromUri(uri: Uri) {
        viewModelScope.launch {
            readFavoritesFile(uri).onSuccess { backup ->
                val current = favoritesRepository.getSnapshot()
                if (current.stations.isEmpty() && current.filters.isEmpty()) {
                    importBackup(backup)
                } else {
                    _pendingImport.value = PendingImport(backup, currentCount = current.stations.size)
                }
            }.onFailure {
                _importExportMessage.value = loadErrorFor(it)
            }
        }
    }

    fun confirmImport() {
        val pending = _pendingImport.value ?: return
        _pendingImport.value = null
        viewModelScope.launch { importBackup(pending.backup) }
    }

    private suspend fun importBackup(backup: SanitizedBackup) {
        favoritesRepository.replaceAll(backup.data)
        _importExportMessage.value = ImportExportEvent.Loaded
    }

    fun cancelImport() {
        _pendingImport.value = null
    }

    // Reads favorites from the given SAF URI and adds them to the current ones,
    // skipping stations that are already favorited.
    fun mergeFavoritesFromUri(uri: Uri) {
        viewModelScope.launch {
            readFavoritesFile(uri).onSuccess { backup ->
                val result = favoritesRepository.mergeAll(backup.data)
                _importExportMessage.value = ImportExportEvent.Merged(
                    added = result.added,
                    skipped = result.skipped + backup.dropped,
                )
            }.onFailure {
                _importExportMessage.value = loadErrorFor(it)
            }
        }
    }

    private fun loadErrorFor(error: Throwable): ImportExportEvent =
        if (error is NewerBackupVersionException) ImportExportEvent.LoadErrorNewerVersion
        else ImportExportEvent.LoadError

    private suspend fun readFavoritesFile(uri: Uri): Result<SanitizedBackup> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonStr = context.contentResolver.openInputStream(uri)
                    ?.use { it.readBytes().decodeToString() }
                    ?: error("Cannot read file")
                parseBackup(json, jsonStr)
            }
        }

    fun clearImportExportMessage() {
        _importExportMessage.value = null
    }
}
