package com.radiomii.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.radiomii.data.prefs.SettingsDataStore
import com.radiomii.data.repository.HistoryRepository
import com.radiomii.domain.model.AppSettings
import com.radiomii.domain.model.HistoryEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

// Used by the history tab and the player's "recently played" sheet.
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val historyRepository: HistoryRepository,
    settingsDataStore: SettingsDataStore,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsDataStore.settings

    // Null until loaded. Newest first.
    val entries: StateFlow<List<HistoryEntry>?> = historyRepository.entries

    fun toggleStar(entry: HistoryEntry) {
        viewModelScope.launch { historyRepository.setStarred(entry.id, !entry.starred) }
    }

    fun remove(entry: HistoryEntry) {
        viewModelScope.launch { historyRepository.remove(entry.id) }
    }

    fun restore(entry: HistoryEntry) {
        viewModelScope.launch { historyRepository.restore(entry) }
    }

    fun clear(keepStarred: Boolean) {
        viewModelScope.launch { historyRepository.clear(keepStarred) }
    }
}
