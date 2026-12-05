package com.radiomii.ui.screens.history

import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.radiomii.R
import com.radiomii.domain.model.HistoryEntry
import com.radiomii.ui.components.StationIcon
import com.radiomii.ui.components.rememberLinkOpener
import java.util.Date

// Filter keys, saved as strings so that they survive configuration changes.
private const val FILTER_ALL = "all"
private const val FILTER_STARRED = "starred"
private const val STATION_PREFIX = "station:"

private data class HistoryStation(val uuid: String, val name: String, val favicon: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val loaded by viewModel.entries.collectAsStateWithLifecycle()
    val entries = loaded.orEmpty()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val snackbarHostState = remember { SnackbarHostState() }
    val actions = rememberHistoryEntryActions(viewModel, snackbarHostState)
    val openLink = rememberLinkOpener(snackbarHostState)

    var menuExpanded by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf<Boolean?>(null) } // true: keep starred
    // Asks first unless the user turned that off in the settings.
    val requestClear: (keepStarred: Boolean) -> Unit = { keepStarred ->
        if (settings.confirmHistoryClear) confirmClear = keepStarred else viewModel.clear(keepStarred)
    }

    // Stations in the order of their latest song, with name and icon of that song.
    val stations = remember(entries) {
        entries.distinctBy { it.stationUuid }.map { HistoryStation(it.stationUuid, it.stationName, it.stationFavicon) }
    }
    var selectedFilter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    // A station whose last song was removed falls back to "All".
    val activeFilter = selectedFilter.takeIf { key ->
        !key.startsWith(STATION_PREFIX) || stations.any { STATION_PREFIX + it.uuid == key }
    } ?: FILTER_ALL
    val displayed = remember(entries, activeFilter) {
        when {
            activeFilter == FILTER_STARRED -> entries.filter { it.starred }
            activeFilter.startsWith(STATION_PREFIX) ->
                entries.filter { it.stationUuid == activeFilter.removePrefix(STATION_PREFIX) }
            else -> entries
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(activeFilter) { listState.scrollToItem(0) }

    val shareText = historyShareText(displayed)

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_history)) },
                windowInsets = WindowInsets(0),
                actions = {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.history_share)) },
                                onClick = {
                                    menuExpanded = false
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, shareText)
                                    }
                                    context.startActivity(Intent.createChooser(intent, null))
                                },
                                leadingIcon = { Icon(Icons.Default.Share, null) },
                                enabled = displayed.isNotEmpty(),
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.history_clear)) },
                                onClick = { menuExpanded = false; requestClear(true) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                enabled = entries.any { !it.starred },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.history_clear_all)) },
                                onClick = { menuExpanded = false; requestClear(false) },
                                leadingIcon = { Icon(Icons.Default.DeleteForever, null) },
                                enabled = entries.isNotEmpty(),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        // Not loaded yet: show nothing rather than the empty hint.
        if (loaded == null) return@Scaffold

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (entries.isEmpty()) {
                HistoryEmptyHint(
                    title = stringResource(R.string.history_empty_title),
                    message = stringResource(R.string.history_empty_message),
                )
                return@Column
            }

            HistoryFilterChips(
                stations = stations,
                activeFilter = activeFilter,
                onSelect = { selectedFilter = it },
                modifier = Modifier.padding(vertical = 4.dp),
            )

            if (displayed.isEmpty()) {
                HistoryEmptyHint(title = null, message = stringResource(R.string.history_empty_filtered))
            } else {
                HistoryList(
                    entries = displayed,
                    settings = settings,
                    actions = actions,
                    onOpenLink = openLink,
                    state = listState,
                )
            }
        }
    }

    confirmClear?.let { keepStarred ->
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            title = {
                Text(stringResource(
                    if (keepStarred) R.string.dialog_clear_history_title else R.string.dialog_clear_history_all_title
                ))
            },
            text = {
                Text(stringResource(
                    if (keepStarred) R.string.dialog_clear_history_message else R.string.dialog_clear_history_all_message
                ))
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clear(keepStarred)
                    confirmClear = null
                }) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun HistoryFilterChips(
    stations: List<HistoryStation>,
    activeFilter: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        item(key = FILTER_ALL) {
            FilterChip(
                selected = activeFilter == FILTER_ALL,
                onClick = { onSelect(FILTER_ALL) },
                label = { Text(stringResource(R.string.history_filter_all)) },
            )
        }
        item(key = FILTER_STARRED) {
            FilterChip(
                selected = activeFilter == FILTER_STARRED,
                onClick = { onSelect(FILTER_STARRED) },
                label = { Text(stringResource(R.string.history_filter_starred)) },
                leadingIcon = {
                    Icon(Icons.Default.Star, null, modifier = Modifier.size(FilterChipDefaults.IconSize))
                },
            )
        }
        items(stations, key = { STATION_PREFIX + it.uuid }) { station ->
            val key = STATION_PREFIX + station.uuid
            FilterChip(
                selected = activeFilter == key,
                onClick = { onSelect(key) },
                label = { Text(station.name, maxLines = 1) },
                leadingIcon = {
                    StationIcon(url = station.favicon, contentDescription = null, size = FilterChipDefaults.IconSize)
                },
            )
        }
    }
}

@Composable
internal fun HistoryEmptyHint(title: String?, message: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.History,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            if (title != null) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
            }
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
    }
}

// Plain text by day: "14:32  Artist – Title (Station)".
@Composable
private fun historyShareText(entries: List<HistoryEntry>): String {
    val context = LocalContext.current
    val days = remember(entries) { groupByDay(entries) }
    val today = rememberToday()
    val labels = days.map { dayLabel(it.first, today) }
    return remember(days, labels) {
        val timeFormat = DateFormat.getTimeFormat(context)
        days.zip(labels).joinToString("\n\n") { (day, label) ->
            label + "\n" + day.second.joinToString("\n") { entry ->
                "${timeFormat.format(Date(entry.playedAt))}  ${entry.display} (${entry.stationName})"
            }
        }
    }
}
