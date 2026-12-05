package com.radiomii.data.repository

import com.radiomii.data.prefs.HistoryDataStore
import com.radiomii.data.prefs.SettingsDataStore
import com.radiomii.domain.model.HistoryEntry
import com.radiomii.domain.model.Station
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

// The played songs of all stations. The player service records them; the UI shows and stars them.
@Singleton
class HistoryRepository @Inject constructor(
    private val store: HistoryDataStore,
    private val settingsDataStore: SettingsDataStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Null until the file has been read. Newest first.
    val entries: StateFlow<List<HistoryEntry>?> =
        store.entriesFlow.stateIn(scope, SharingStarted.Eagerly, null)

    // Read from the file rather than the cached settings, whose defaults could trim too much.
    private suspend fun limit(): Int = settingsDataStore.settingsFlow.first().historyLimit

    init {
        // A lowered limit shortens the history right away.
        scope.launch {
            settingsDataStore.settingsFlow.map { it.historyLimit }.distinctUntilChanged()
                .collect { store.trim(it) }
        }
    }

    /** Adds a song, or returns the existing entry if the station just played it. */
    suspend fun record(
        station: Station,
        artist: String,
        title: String,
        starred: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ): HistoryEntry = store.add(
        HistoryEntry(
            id = UUID.randomUUID().toString(),
            artist = artist.trim(),
            title = title.trim(),
            stationUuid = station.stationuuid,
            stationName = station.displayName,
            stationFavicon = station.favicon,
            playedAt = now,
            starred = starred,
        ),
        limit(),
    )

    suspend fun setStarred(id: String, starred: Boolean) = store.setStarred(id, starred, limit())

    suspend fun remove(id: String) = store.remove(id)

    suspend fun restore(entry: HistoryEntry) = store.restore(entry, limit())

    suspend fun clear(keepStarred: Boolean) = store.clear(keepStarred)
}
