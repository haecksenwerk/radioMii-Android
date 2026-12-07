package com.radiomii.data.prefs

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import com.radiomii.domain.model.Station
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.ExperimentalSerializationApi
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

// 500 entries stays well under 250 KB; was 200 before filter groups were added.
private const val MAX_FAVORITES = 500
private const val MAX_FILTERS = 31

// Version of the stored and exported format. Raise it whenever a field is renamed, removed or
// changes its meaning, and handle older versions in parseBackup(). Adding a field doesn't need
// a new version, as unknown keys are ignored.
const val FAVORITES_FORMAT_VERSION = 1

// A backup written by a newer app version, which this version may not read correctly.
class NewerBackupVersionException(version: Int) :
    IllegalArgumentException("Backup format $version is newer than $FAVORITES_FORMAT_VERSION")

// Single container for all favorites data, used for both persistence and backup.
@Serializable
data class FavoritesData(
    // Files without this key predate versioning and have the format of version 1.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault
    val version: Int = FAVORITES_FORMAT_VERSION,
    // Always written, even if empty: the import requires this key to recognize a backup.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault
    val stations: List<Station> = emptyList(),
    val filters: List<String> = emptyList(),
    // stationUuid → filter names
    val filterMap: Map<String, List<String>> = emptyMap(),
)

// A cleaned-up backup; dropped counts the station entries that were rejected.
data class SanitizedBackup(val data: FavoritesData, val dropped: Int)

/** Parses a backup file. Throws if the text is not a favorites backup. */
fun parseBackup(json: Json, text: String): SanitizedBackup {
    val data = when (val root = json.parseToJsonElement(text)) {
        // Legacy format: a bare station list.
        is JsonArray -> FavoritesData(stations = json.decodeFromJsonElement<List<Station>>(root))
        is JsonObject -> {
            require(root["stations"] is JsonArray) { "Not a favorites backup" }
            json.decodeFromJsonElement<FavoritesData>(root).also {
                if (it.version > FAVORITES_FORMAT_VERSION) throw NewerBackupVersionException(it.version)
            }
        }
        else -> throw IllegalArgumentException("Not a favorites backup")
    }
    val result = sanitize(data)
    require(data.stations.isEmpty() || result.data.stations.isNotEmpty()) { "No usable station" }
    return result
}

// Drops unusable and duplicate entries and enforces the limits.
private fun sanitize(data: FavoritesData): SanitizedBackup {
    val stations = data.stations
        .filter { it.stationuuid.isNotBlank() && it.streamUrl.isHttpUrl() }
        .distinctBy { it.stationuuid }
        .take(MAX_FAVORITES)
    val filters = data.filters
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }
        .take(MAX_FILTERS)
    val uuids = stations.mapTo(mutableSetOf()) { it.stationuuid }
    val filterNames = filters.associateBy { it.lowercase() }
    val filterMap = data.filterMap
        .filterKeys { it in uuids }
        .mapValues { (_, names) -> names.mapNotNull { filterNames[it.lowercase()] }.distinct() }
        .filterValues { it.isNotEmpty() }
    return SanitizedBackup(
        data = FavoritesData(stations = stations, filters = filters, filterMap = filterMap),
        dropped = data.stations.size - stations.size,
    )
}

private fun String.isHttpUrl(): Boolean =
    startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)

// Outcome of merging a backup into the current favorites.
data class MergeResult(val added: Int, val skipped: Int)

private val favoritesJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }

@OptIn(ExperimentalSerializationApi::class)
object FavoritesSerializer : Serializer<FavoritesData> {
    override val defaultValue: FavoritesData = FavoritesData()

    override suspend fun readFrom(input: InputStream): FavoritesData =
        try {
            favoritesJson.decodeFromStream<FavoritesData>(input)
        } catch (e: IllegalArgumentException) {
            // Includes SerializationException. I/O errors propagate, so that a temporary
            // read failure never gets the file replaced.
            throw CorruptionException("Cannot parse favorites file", e)
        }

    // DataStore dispatches on IO — the blocking write() is safe here.
    override suspend fun writeTo(t: FavoritesData, output: OutputStream) {
        favoritesJson.encodeToStream(t, output)
    }
}

// DataStore is injected to allow test-scoped replacement without an Android Context.
@Singleton
class FavoritesDataStore @Inject constructor(
    private val store: DataStore<FavoritesData>,
) {
    // full snapshot, used for backup
    // Duplicate UUIDs (possible via earlier imports) would crash the lists, which use them as keys.
    // If the file can't be read and the corrupt copy can't be saved (e.g. storage full), the file
    // stays untouched and the app starts without favorites instead of crashing on every start.
    val dataFlow: Flow<FavoritesData> = store.data
        .map { data -> data.copy(stations = data.stations.distinctBy { it.stationuuid }) }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(FavoritesData())
        }

    val favoritesFlow: Flow<List<Station>> = dataFlow.map { it.stations }
    val filtersFlow: Flow<List<String>> = dataFlow.map { it.filters }
    val filterMapFlow: Flow<Map<String, List<String>>> = dataFlow.map { it.filterMap }

    suspend fun getSnapshot(): FavoritesData = dataFlow.first()

    // Returns false if the limit is reached; no-op (returns true) if station already present.
    suspend fun addFavorite(station: Station): Boolean {
        var added = false
        store.updateData { current ->
            when {
                current.stations.any { it.stationuuid == station.stationuuid } -> {
                    added = true
                    current
                }
                current.stations.size >= MAX_FAVORITES -> current
                else -> {
                    added = true
                    current.copy(stations = current.stations + station)
                }
            }
        }
        return added
    }

    suspend fun removeFavorite(uuid: String) {
        store.updateData { current ->
            current.copy(
                stations = current.stations.filter { it.stationuuid != uuid },
                filterMap = current.filterMap.toMutableMap().also { it.remove(uuid) },
            )
        }
    }

    // Puts the given stations into this order, within the slots they already occupy, so that a
    // reordered filter group leaves the other stations in place. Works on the stored data, so a
    // stale list from the UI can neither drop nor revert anything. Unknown UUIDs are ignored.
    suspend fun reorderFavorites(orderedUuids: List<String>) {
        store.updateData { current ->
            // Same deduplication as dataFlow, so that each moved slot gets exactly one station.
            val stations = current.stations.distinctBy { it.stationuuid }
            val byUuid = stations.associateBy { it.stationuuid }
            val ordered = orderedUuids.distinct().mapNotNull { byUuid[it] }
            val moved = ordered.mapTo(mutableSetOf()) { it.stationuuid }
            val next = ordered.iterator()
            current.copy(
                stations = stations.map { if (it.stationuuid in moved) next.next() else it }
            )
        }
    }

    suspend fun updateFavicon(uuid: String, faviconUrl: String) {
        store.updateData { current ->
            current.copy(
                stations = current.stations.map {
                    if (it.stationuuid == uuid) it.copy(favicon = faviconUrl) else it
                }
            )
        }
    }

    /** Persists a user-defined display name. Pass null or blank to reset to the original name. */
    suspend fun updateStationName(uuid: String, customName: String?) {
        val normalized = customName?.ifBlank { null }
        store.updateData { current ->
            current.copy(
                stations = current.stations.map {
                    if (it.stationuuid == uuid) it.copy(customName = normalized) else it
                }
            )
        }
    }

    // Returns false if the filter limit is reached or name already exists.
    suspend fun createFilter(name: String): Boolean {
        var created = false
        store.updateData { current ->
            if (current.filters.size >= MAX_FILTERS ||
                current.filters.any { it.equals(name, ignoreCase = true) }
            ) {
                current
            } else {
                created = true
                current.copy(filters = current.filters + name)
            }
        }
        return created
    }

    suspend fun deleteFilter(name: String) {
        store.updateData { current ->
            current.copy(
                filters = current.filters.filter { it != name },
                filterMap = current.filterMap
                    .mapValues { (_, filters) -> filters.filter { it != name } }
                    .filterValues { it.isNotEmpty() },
            )
        }
    }

    suspend fun reorderFilters(filters: List<String>) {
        store.updateData { current ->
            current.copy(filters = filters)
        }
    }

    suspend fun toggleStationFilter(stationUuid: String, filterName: String) {
        store.updateData { current ->
            val stationFilters = current.filterMap[stationUuid]?.toMutableList()
                ?: mutableListOf()
            if (filterName in stationFilters) stationFilters.remove(filterName)
            else stationFilters.add(filterName)
            val newMap = current.filterMap.toMutableMap()
            if (stationFilters.isEmpty()) newMap.remove(stationUuid)
            else newMap[stationUuid] = stationFilters
            current.copy(filterMap = newMap)
        }
    }

    suspend fun clearAll(alsoFilters: Boolean) {
        store.updateData { current ->
            if (alsoFilters) FavoritesData()
            else current.copy(stations = emptyList(), filterMap = emptyMap())
        }
    }

    // Replaces the entire dataset (backup restore).
    suspend fun replaceAll(data: FavoritesData) {
        store.updateData { data }
    }

    // Merges a backup into the current dataset: stations whose UUID is already present are
    // skipped, as are stations that would exceed MAX_FAVORITES.
    suspend fun mergeAll(data: FavoritesData): MergeResult {
        var added = 0
        var skipped = 0
        store.updateData { current ->
            added = 0
            skipped = 0
            val knownUuids = current.stations.mapTo(mutableSetOf()) { it.stationuuid }
            val newStations = mutableListOf<Station>()
            for (station in data.stations) {
                if (!knownUuids.add(station.stationuuid) ||
                    current.stations.size + newStations.size >= MAX_FAVORITES
                ) {
                    skipped++
                } else {
                    newStations += station
                }
            }
            added = newStations.size

            val mergedFilters = current.filters.toMutableList()
            for (filter in data.filters) {
                if (mergedFilters.size >= MAX_FILTERS) break
                if (mergedFilters.none { it.equals(filter, ignoreCase = true) }) mergedFilters += filter
            }

            // Filter assignments are only taken over for newly added stations; existing ones keep theirs.
            val mergedMap = current.filterMap.toMutableMap()
            for (station in newStations) {
                // Use the spelling of the merged filter list: filtering is case-sensitive.
                val assigned = data.filterMap[station.stationuuid]
                    ?.mapNotNull { name -> mergedFilters.firstOrNull { it.equals(name, ignoreCase = true) } }
                    ?.distinct()
                    ?.takeIf { it.isNotEmpty() }
                    ?: continue
                mergedMap[station.stationuuid] = assigned
            }

            current.copy(
                stations = current.stations + newStations,
                filters = mergedFilters,
                filterMap = mergedMap,
            )
        }
        return MergeResult(added = added, skipped = skipped)
    }
}
