package com.radiomii.domain.model

import kotlinx.serialization.Serializable

// Most unstarred songs kept in the history; starred entries don't count. About 13 hours of music
// radio, while the file stays small.
const val HISTORY_LIMIT = 200

// A song that was played. The station's name and icon are copied, so that the entry stays
// readable after the station was renamed or removed from the favorites.
@Serializable
data class HistoryEntry(
    val id: String,
    val artist: String,
    val title: String,
    val stationUuid: String,
    val stationName: String,
    val stationFavicon: String = "",
    // Epoch milliseconds.
    val playedAt: Long,
    val starred: Boolean = false,
) {
    // Text for the clipboard and for sharing.
    val display: String get() = if (artist.isBlank()) title else "$artist – $title"
}
