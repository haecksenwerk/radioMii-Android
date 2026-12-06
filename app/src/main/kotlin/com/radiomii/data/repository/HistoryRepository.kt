package com.radiomii.data.repository

import com.radiomii.data.prefs.HistoryDataStore
import com.radiomii.domain.model.HISTORY_LIMIT
import com.radiomii.domain.model.HistoryEntry
import com.radiomii.domain.model.Station
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

// The played songs of all stations. The player service records them; the UI shows and stars them.
@Singleton
class HistoryRepository @Inject constructor(
    private val store: HistoryDataStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Null until the file has been read. Newest first.
    val entries: StateFlow<List<HistoryEntry>?> =
        store.entriesFlow.stateIn(scope, SharingStarted.Eagerly, null)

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
        HISTORY_LIMIT,
    )

    suspend fun setStarred(id: String, starred: Boolean) = store.setStarred(id, starred, HISTORY_LIMIT)

    suspend fun remove(id: String) = store.remove(id)

    suspend fun restore(entry: HistoryEntry) = store.restore(entry, HISTORY_LIMIT)

    suspend fun clear(keepStarred: Boolean) = store.clear(keepStarred)
}
