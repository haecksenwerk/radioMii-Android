package com.radiomii.data.prefs

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import com.radiomii.domain.history.applyHistoryLimit
import com.radiomii.domain.history.findRecentEntry
import com.radiomii.domain.history.insertByTime
import com.radiomii.domain.model.HistoryEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

// Raise when a field is renamed, removed or changes its meaning. Not part of the favorites backup.
const val HISTORY_FORMAT_VERSION = 1

@Serializable
data class HistoryData(
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault
    val version: Int = HISTORY_FORMAT_VERSION,
    // Newest first.
    val entries: List<HistoryEntry> = emptyList(),
)

private val historyJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }

@OptIn(ExperimentalSerializationApi::class)
object HistorySerializer : Serializer<HistoryData> {
    override val defaultValue: HistoryData = HistoryData()

    override suspend fun readFrom(input: InputStream): HistoryData =
        try {
            historyJson.decodeFromStream<HistoryData>(input)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Cannot parse history file", e)
        }

    override suspend fun writeTo(t: HistoryData, output: OutputStream) {
        historyJson.encodeToStream(t, output)
    }
}

@Singleton
class HistoryDataStore @Inject constructor(
    private val store: DataStore<HistoryData>,
) {
    // Sorted and without duplicate ids, which the lists use as keys.
    val entriesFlow: Flow<List<HistoryEntry>> = store.data.map { data ->
        data.entries.distinctBy { it.id }.sortedByDescending { it.playedAt }
    }

    /**
     * Adds a song unless it is already the station's latest entry (see findRecentEntry).
     * A starred add stars that entry instead. Returns the entry that holds the song.
     */
    suspend fun add(entry: HistoryEntry, limit: Int): HistoryEntry {
        var result = entry
        store.updateData { current ->
            val existing = findRecentEntry(
                current.entries, entry.stationUuid, entry.artist, entry.title, entry.playedAt,
            )
            val entries = when {
                existing == null -> insertByTime(current.entries, entry)
                entry.starred && !existing.starred -> current.entries.map {
                    if (it.id == existing.id) it.copy(starred = true) else it
                }
                else -> {
                    result = existing
                    return@updateData current
                }
            }
            result = existing?.copy(starred = true) ?: entry
            current.copy(entries = applyHistoryLimit(entries, limit))
        }
        return result
    }

    // Unstarring may push the oldest entries over the limit.
    suspend fun setStarred(id: String, starred: Boolean, limit: Int) {
        store.updateData { current ->
            val entries = current.entries.map { if (it.id == id) it.copy(starred = starred) else it }
            current.copy(entries = applyHistoryLimit(entries, limit))
        }
    }

    suspend fun remove(id: String) {
        store.updateData { current -> current.copy(entries = current.entries.filter { it.id != id }) }
    }

    // Puts a removed entry back (undo).
    suspend fun restore(entry: HistoryEntry, limit: Int) {
        store.updateData { current ->
            if (current.entries.any { it.id == entry.id }) return@updateData current
            current.copy(entries = applyHistoryLimit(insertByTime(current.entries, entry), limit))
        }
    }

    suspend fun clear(keepStarred: Boolean) {
        store.updateData { current ->
            current.copy(entries = if (keepStarred) current.entries.filter { it.starred } else emptyList())
        }
    }

    suspend fun trim(limit: Int) {
        store.updateData { current ->
            val trimmed = applyHistoryLimit(current.entries, limit)
            if (trimmed.size == current.entries.size) current else current.copy(entries = trimmed)
        }
    }
}
