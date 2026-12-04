package com.radiomii.data.repository

import com.radiomii.data.prefs.FavoritesData
import com.radiomii.data.prefs.FavoritesDataStore
import com.radiomii.data.prefs.MergeResult
import com.radiomii.domain.error.GlobalError
import com.radiomii.domain.error.GlobalErrorManager
import com.radiomii.domain.model.Station
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FavoritesRepository internal constructor(
    private val store: FavoritesDataStore,
    private val globalErrorManager: GlobalErrorManager,
    scope: CoroutineScope,
) {
    @Inject constructor(store: FavoritesDataStore, globalErrorManager: GlobalErrorManager) :
        this(store, globalErrorManager, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    // Held for the app's lifetime, so that a screen gets the current data on its first frame
    // instead of an empty placeholder (which would flash the "no favorites" page).
    // Null until the file has been read, which happens during the splash screen.
    val data: StateFlow<FavoritesData?> = store.dataFlow.stateIn(scope, SharingStarted.Eagerly, null)

    // The stations alone, for screens that only mark favorites.
    val favorites: StateFlow<List<Station>> =
        data.map { it?.stations.orEmpty() }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val favoritesFlow: Flow<List<Station>> = store.favoritesFlow
    val filtersFlow: Flow<List<String>> = store.filtersFlow
    val filterMapFlow: Flow<Map<String, List<String>>> = store.filterMapFlow

    /** Returns a single snapshot of all favorites data (for backup export). */
    suspend fun getSnapshot(): FavoritesData = store.getSnapshot()

    // Tells the user if the favorites limit is reached.
    suspend fun addFavorite(station: Station) {
        if (!store.addFavorite(station)) globalErrorManager.emitError(GlobalError.FAVORITES_LIMIT)
    }

    suspend fun removeFavorite(uuid: String) = store.removeFavorite(uuid)

    suspend fun reorderFavorites(orderedUuids: List<String>) = store.reorderFavorites(orderedUuids)

    suspend fun updateFavicon(uuid: String, faviconUrl: String) =
        store.updateFavicon(uuid, faviconUrl)

    /** Persists a user-defined display name. Null or blank resets to the original name. */
    suspend fun updateStationName(uuid: String, customName: String?) =
        store.updateStationName(uuid, customName)

    // Returns false if the filter limit is reached or name already exists.
    suspend fun createFilter(name: String): Boolean = store.createFilter(name)

    suspend fun deleteFilter(name: String) = store.deleteFilter(name)

    suspend fun reorderFilters(filters: List<String>) = store.reorderFilters(filters)

    suspend fun toggleStationFilter(stationUuid: String, filterName: String) =
        store.toggleStationFilter(stationUuid, filterName)

    suspend fun clearAll(alsoFilters: Boolean) = store.clearAll(alsoFilters)

    // Replaces the entire dataset (backup restore).
    suspend fun replaceAll(data: FavoritesData) = store.replaceAll(data)

    // Adds the stations of a backup, skipping UUIDs that are already favorited.
    suspend fun mergeAll(data: FavoritesData): MergeResult = store.mergeAll(data)
}
