package com.radiomii.ui.screens.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.radiomii.R
import com.radiomii.ui.components.rememberLinkOpener

// The history of one station, opened from the player.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentlyPlayedSheet(
    stationUuid: String,
    stationName: String,
    onDismiss: () -> Unit,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val loaded by viewModel.entries.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val entries = remember(loaded, stationUuid) { loaded.orEmpty().filter { it.stationUuid == stationUuid } }

    val snackbarHostState = remember { SnackbarHostState() }
    val actions = rememberHistoryEntryActions(viewModel, snackbarHostState)
    val openLink = rememberLinkOpener(snackbarHostState)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Opens at its full height: half expanded, the bottom of the content (and with it the
        // undo snackbar) would be off screen.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f)) {
            Column {
                Text(
                    text = stringResource(R.string.overlay_recently_played),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Text(
                    text = stationName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                )
                when {
                    loaded == null -> Unit
                    entries.isEmpty() -> HistoryEmptyHint(
                        title = null,
                        message = stringResource(R.string.history_station_empty),
                    )
                    else -> HistoryList(
                        entries = entries,
                        settings = settings,
                        actions = actions,
                        onOpenLink = openLink,
                    )
                }
            }
            SnackbarHost(snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}
