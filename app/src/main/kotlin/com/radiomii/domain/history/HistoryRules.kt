package com.radiomii.domain.history

import com.radiomii.domain.model.HistoryEntry

// The same song on the same station within this time counts as one entry: stations often send
// a title again after a jingle, and a song starred in the player is recorded later on.
const val DUPLICATE_WINDOW_MS = 60 * 60_000L

// Compares songs regardless of case and surrounding spaces.
fun isSameTrack(entry: HistoryEntry, stationUuid: String, artist: String, title: String): Boolean =
    entry.stationUuid == stationUuid &&
        entry.artist.trim().equals(artist.trim(), ignoreCase = true) &&
        entry.title.trim().equals(title.trim(), ignoreCase = true)

/**
 * The entry of this song if it is the station's latest one and recent enough to be the same
 * playback, or null. [entries] are sorted newest first.
 */
fun findRecentEntry(
    entries: List<HistoryEntry>,
    stationUuid: String,
    artist: String,
    title: String,
    now: Long,
): HistoryEntry? {
    val latest = entries.firstOrNull { it.stationUuid == stationUuid } ?: return null
    return latest.takeIf {
        isSameTrack(it, stationUuid, artist, title) && now - it.playedAt in 0..DUPLICATE_WINDOW_MS
    }
}

/**
 * Keeps all starred entries and the newest [limit] others, in their order.
 * [entries] are sorted newest first.
 */
fun applyHistoryLimit(entries: List<HistoryEntry>, limit: Int): List<HistoryEntry> {
    var unstarred = 0
    return entries.filter { it.starred || ++unstarred <= limit }
}

/** Inserts an entry at its place by time, newest first. */
fun insertByTime(entries: List<HistoryEntry>, entry: HistoryEntry): List<HistoryEntry> {
    val index = entries.indexOfFirst { it.playedAt < entry.playedAt }.let { if (it < 0) entries.size else it }
    return entries.toMutableList().apply { add(index, entry) }
}
