package com.radiomii.ui.screens.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.radiomii.data.prefs.FavoritesData
import com.radiomii.data.repository.FavoritesRepository
import com.radiomii.domain.model.Station
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val favoritesRepository: FavoritesRepository,
) : ViewModel() {

    // Stations, filters and assignments together, so that they always match.
    // Null until loaded, which the screen must not show as "no favorites".
    val data: StateFlow<FavoritesData?> = favoritesRepository.data

    fun removeFavorite(stationuuid: String) {
        viewModelScope.launch { favoritesRepository.removeFavorite(stationuuid) }
    }

    // Saves the order of the shown stations: all favorites, or those of one filter group, whose
    // order then changes only among their own slots.
    fun saveOrder(reordered: List<Station>) {
        viewModelScope.launch { favoritesRepository.reorderFavorites(reordered.map { it.stationuuid }) }
    }

    fun toggleStationFilter(stationuuid: String, filterName: String) {
        viewModelScope.launch {
            favoritesRepository.toggleStationFilter(stationuuid, filterName)
        }
    }

    // The player service applies the new name to the active station.
    fun updateStationName(stationuuid: String, customName: String?) {
        viewModelScope.launch { favoritesRepository.updateStationName(stationuuid, customName) }
    }

    fun deleteFilter(filterName: String) {
        viewModelScope.launch { favoritesRepository.deleteFilter(filterName) }
    }

    fun reorderFilters(reordered: List<String>) {
        viewModelScope.launch { favoritesRepository.reorderFilters(reordered) }
    }
}

// Pure function extracted for testability. Returns the stations assigned to the active filter,
// or all stations if no filter is active (null).
internal fun filterStationsByGroup(
    all: List<Station>,
    activeFilter: String?,
    filterMap: Map<String, List<String>>,
): List<Station> {
    if (activeFilter == null) return all
    return all.filter { filterMap[it.stationuuid]?.contains(activeFilter) == true }
}
