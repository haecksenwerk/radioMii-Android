package com.radiomii.domain.model

enum class ThemeMode { LIGHT, DARK, SYSTEM }
enum class ThemeColor { MII, DYNAMIC, CUSTOM }
enum class MusicProvider { SPOTIFY, YOUTUBE }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themeColor: ThemeColor = ThemeColor.MII,
    val customSourceColorIndex: Int = 4,   // default: Teal
    val trueBlack: Boolean = false,
    val compactRow: Boolean = false,
    val backgroundPlayback: Boolean = false,
    val findOnProvider: MusicProvider = MusicProvider.SPOTIFY,
    val showFindOnButton: Boolean = false,
    val showFilterBar: Boolean = true,
    val highlightUnassigned: Boolean = false,
    val searchHintShown: Boolean = false,
    val favoritesHintShown: Boolean = false,
    val searchOptions: SearchOptions = SearchOptions(),
    val scheduledNews: ScheduledNews = ScheduledNews(),
    // Off: nothing is recorded, and the tab and player entries are hidden.
    val historyEnabled: Boolean = true,
    // Most unstarred songs kept in the history, one of HISTORY_LIMITS.
    val historyLimit: Int = DEFAULT_HISTORY_LIMIT,
    // Ask before clearing the history.
    val confirmHistoryClear: Boolean = true,
)
