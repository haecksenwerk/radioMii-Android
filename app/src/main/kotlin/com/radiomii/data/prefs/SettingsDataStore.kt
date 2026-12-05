package com.radiomii.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.radiomii.domain.model.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mii_settings")

private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val THEME_COLOR = stringPreferencesKey("theme_color")
    val CUSTOM_COLOR_INDEX = intPreferencesKey("custom_color_index")
    val TRUE_BLACK = booleanPreferencesKey("true_black")
    val LANGUAGE = stringPreferencesKey("language")
    val COMPACT_ROW = booleanPreferencesKey("compact_row")
    val BACKGROUND_PLAYBACK = booleanPreferencesKey("background_playback")
    val FIND_ON_PROVIDER = stringPreferencesKey("find_on_provider")
    val SHOW_FIND_ON_BUTTON = booleanPreferencesKey("show_find_on_button")
    val SHOW_FILTER_BAR = booleanPreferencesKey("show_filter_bar")
    val HIGHLIGHT_UNASSIGNED = booleanPreferencesKey("highlight_unassigned")
    val SEARCH_HINT_SHOWN = booleanPreferencesKey("search_hint_shown")
    val FAVORITES_HINT_SHOWN = booleanPreferencesKey("favorites_hint_shown")
    val SEARCH_OPTIONS_JSON = stringPreferencesKey("search_options_json")
    val ACTIVE_STATION_JSON = stringPreferencesKey("active_station_json")
    val SLEEP_TIMER_MINUTES = intPreferencesKey("sleep_timer_minutes")
    val SLEEP_TIMER_CANCEL_ON_STOP = booleanPreferencesKey("sleep_timer_cancel_on_stop")
    val SCHEDULED_NEWS_JSON = stringPreferencesKey("scheduled_news_json")
    val LAST_EXPORT_URI = stringPreferencesKey("last_export_uri")
    val HISTORY_ENABLED = booleanPreferencesKey("history_enabled")
    val HISTORY_LIMIT = intPreferencesKey("history_limit")
    val CONFIRM_HISTORY_CLEAR = booleanPreferencesKey("confirm_history_clear")
}

@Serializable
private data class SerializableSearchOptions(
    val searchMode: String = "TAG",
    val country: String = "",
    val sortOrder: String = "clickcount",
    val bitrateMin: Int = 96,
    val reverse: Boolean = true,
    val hidebroken: Boolean = true,
    val isHttpsOnly: Boolean = false,
    val showTagButtons: Boolean = true,
    val tagOrder: List<String> = emptyList(),
    val tagShortcutMode: String = "CARDS",
)


private fun SerializableSearchOptions.toDomain() = SearchOptions(
    searchMode = enumOrDefault(searchMode, SearchMode.TAG),
    country = country,
    sortOrder = SortOrder.entries.firstOrNull { it.apiValue == sortOrder } ?: SortOrder.CLICK_COUNT,
    bitrateMin = bitrateMin,
    reverse = reverse,
    hidebroken = hidebroken,
    isHttpsOnly = isHttpsOnly,
    showTagButtons = showTagButtons,
    tagOrder = tagOrder,
    tagShortcutMode = enumOrDefault(tagShortcutMode, TagShortcutMode.CARDS),
)

private fun SearchOptions.toSerializable() = SerializableSearchOptions(
    searchMode = searchMode.name,
    country = country,
    sortOrder = sortOrder.apiValue,
    bitrateMin = bitrateMin,
    reverse = reverse,
    hidebroken = hidebroken,
    isHttpsOnly = isHttpsOnly,
    showTagButtons = showTagButtons,
    tagOrder = tagOrder,
    tagShortcutMode = tagShortcutMode.name,
)


@Singleton
class SettingsDataStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val json: Json,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val searchOptsJson = prefs[Keys.SEARCH_OPTIONS_JSON]
        val searchOpts = if (searchOptsJson != null) {
            runCatching { json.decodeFromString<SerializableSearchOptions>(searchOptsJson) }
                .getOrDefault(SerializableSearchOptions())
        } else SerializableSearchOptions()

        AppSettings(
            themeMode = enumOrDefault(prefs[Keys.THEME_MODE], ThemeMode.SYSTEM),
            themeColor = enumOrDefault(prefs[Keys.THEME_COLOR], ThemeColor.MII),
            customSourceColorIndex = prefs[Keys.CUSTOM_COLOR_INDEX] ?: 4,
            trueBlack = prefs[Keys.TRUE_BLACK] ?: false,
            compactRow = prefs[Keys.COMPACT_ROW] ?: false,
            backgroundPlayback = prefs[Keys.BACKGROUND_PLAYBACK] ?: false,
            findOnProvider = enumOrDefault(prefs[Keys.FIND_ON_PROVIDER], MusicProvider.SPOTIFY),
            showFindOnButton = prefs[Keys.SHOW_FIND_ON_BUTTON] ?: AppSettings().showFindOnButton,
            showFilterBar = prefs[Keys.SHOW_FILTER_BAR] ?: true,
            highlightUnassigned = prefs[Keys.HIGHLIGHT_UNASSIGNED] ?: false,
            searchHintShown = prefs[Keys.SEARCH_HINT_SHOWN] ?: false,
            favoritesHintShown = prefs[Keys.FAVORITES_HINT_SHOWN] ?: false,
            searchOptions = searchOpts.toDomain(),
            scheduledNews = prefs[Keys.SCHEDULED_NEWS_JSON]?.let {
                runCatching { json.decodeFromString<ScheduledNews>(it) }.getOrDefault(ScheduledNews())
            } ?: ScheduledNews(),
            historyEnabled = prefs[Keys.HISTORY_ENABLED] ?: true,
            historyLimit = prefs[Keys.HISTORY_LIMIT]?.takeIf { it in HISTORY_LIMITS } ?: DEFAULT_HISTORY_LIMIT,
            confirmHistoryClear = prefs[Keys.CONFIRM_HISTORY_CLEAR] ?: true,
        )
    }

    // Held for the app's lifetime, so that a screen opened later gets the current settings on
    // its first frame instead of the defaults. They are read during the splash screen.
    val settings: StateFlow<AppSettings> =
        settingsFlow.stateIn(scope, SharingStarted.Eagerly, AppSettings())

    val activeStationFlow: Flow<Station?> = context.dataStore.data.map { prefs ->
        val stationJson = prefs[Keys.ACTIVE_STATION_JSON] ?: return@map null
        runCatching { json.decodeFromString<Station>(stationJson) }.getOrNull()
    }

    val sleepTimerMinutesFlow: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[Keys.SLEEP_TIMER_MINUTES] ?: 30
    }

    val sleepTimerCancelOnStopFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.SLEEP_TIMER_CANCEL_ON_STOP] ?: false
    }

    // Last exported favorites file URI, null if none.
    val lastExportUriFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[Keys.LAST_EXPORT_URI]
    }


    suspend fun setThemeMode(mode: ThemeMode) = context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    suspend fun setThemeColor(color: ThemeColor) = context.dataStore.edit { it[Keys.THEME_COLOR] = color.name }
    suspend fun setCustomColorIndex(index: Int) = context.dataStore.edit { it[Keys.CUSTOM_COLOR_INDEX] = index }
    suspend fun setTrueBlack(enabled: Boolean) = context.dataStore.edit { it[Keys.TRUE_BLACK] = enabled }
    // Older versions stored the app language here; AppCompatDelegate owns it now.
    // Returns the stored tag once and removes it, or null if there is nothing to migrate.
    suspend fun takeLegacyLanguage(): String? {
        var language: String? = null
        context.dataStore.edit { language = it.remove(Keys.LANGUAGE) }
        return language?.takeIf { it != "system" }
    }
    suspend fun setCompactRow(compact: Boolean) = context.dataStore.edit { it[Keys.COMPACT_ROW] = compact }
    suspend fun setBackgroundPlayback(enabled: Boolean) = context.dataStore.edit { it[Keys.BACKGROUND_PLAYBACK] = enabled }
    suspend fun setFindOnProvider(provider: MusicProvider) = context.dataStore.edit { it[Keys.FIND_ON_PROVIDER] = provider.name }
    suspend fun setShowFindOnButton(show: Boolean) = context.dataStore.edit { it[Keys.SHOW_FIND_ON_BUTTON] = show }
    suspend fun setShowFilterBar(show: Boolean) = context.dataStore.edit { it[Keys.SHOW_FILTER_BAR] = show }
    suspend fun setHighlightUnassigned(enabled: Boolean) = context.dataStore.edit { it[Keys.HIGHLIGHT_UNASSIGNED] = enabled }
    suspend fun setSearchHintShown(shown: Boolean) = context.dataStore.edit { it[Keys.SEARCH_HINT_SHOWN] = shown }
    suspend fun setFavoritesHintShown(shown: Boolean) = context.dataStore.edit { it[Keys.FAVORITES_HINT_SHOWN] = shown }
    suspend fun setSleepTimerMinutes(minutes: Int) = context.dataStore.edit { it[Keys.SLEEP_TIMER_MINUTES] = minutes }
    suspend fun setHistoryEnabled(enabled: Boolean) = context.dataStore.edit { it[Keys.HISTORY_ENABLED] = enabled }
    suspend fun setHistoryLimit(limit: Int) = context.dataStore.edit { it[Keys.HISTORY_LIMIT] = limit }
    suspend fun setConfirmHistoryClear(confirm: Boolean) = context.dataStore.edit { it[Keys.CONFIRM_HISTORY_CLEAR] = confirm }
    suspend fun setSleepTimerCancelOnStop(enabled: Boolean) = context.dataStore.edit { it[Keys.SLEEP_TIMER_CANCEL_ON_STOP] = enabled }

    // Reads, updates, and writes SearchOptions atomically to avoid concurrent-write races.
    suspend fun updateSearchOptions(updater: SearchOptions.() -> SearchOptions) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SEARCH_OPTIONS_JSON]
                ?.let { runCatching { json.decodeFromString<SerializableSearchOptions>(it) }.getOrDefault(SerializableSearchOptions()) }
                ?: SerializableSearchOptions()
            prefs[Keys.SEARCH_OPTIONS_JSON] = json.encodeToString(
                SerializableSearchOptions.serializer(),
                current.toDomain().updater().toSerializable(),
            )
        }
    }

    suspend fun setSearchOptions(opts: SearchOptions) {
        context.dataStore.edit {
            it[Keys.SEARCH_OPTIONS_JSON] = json.encodeToString(
                SerializableSearchOptions.serializer(),
                opts.toSerializable(),
            )
        }
    }

    suspend fun setActiveStation(station: Station?) {
        context.dataStore.edit {
            if (station != null) it[Keys.ACTIVE_STATION_JSON] = json.encodeToString(Station.serializer(), station)
            else it.remove(Keys.ACTIVE_STATION_JSON)
        }
    }

    suspend fun setScheduledNews(news: ScheduledNews) {
        context.dataStore.edit { it[Keys.SCHEDULED_NEWS_JSON] = json.encodeToString(ScheduledNews.serializer(), news) }
    }

    suspend fun setLastExportUri(uriString: String?) {
        context.dataStore.edit {
            if (uriString != null) it[Keys.LAST_EXPORT_URI] = uriString
            else it.remove(Keys.LAST_EXPORT_URI)
        }
    }
}
