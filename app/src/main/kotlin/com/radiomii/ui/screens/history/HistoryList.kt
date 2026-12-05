package com.radiomii.ui.screens.history

import android.content.ClipData
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiomii.R
import com.radiomii.domain.model.AppSettings
import com.radiomii.domain.model.HistoryEntry
import com.radiomii.ui.components.FindOnButton
import com.radiomii.ui.components.StationIcon
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.abs

// ─── Grouping ────────────────────────────────────────────────────────────────

/** Splits entries (newest first) into days, newest day first. */
internal fun groupByDay(
    entries: List<HistoryEntry>,
    zone: ZoneId = ZoneId.systemDefault(),
): List<Pair<LocalDate, List<HistoryEntry>>> =
    entries.groupBy { Instant.ofEpochMilli(it.playedAt).atZone(zone).toLocalDate() }
        .toList()
        .sortedByDescending { it.first }

// The current date, updated at midnight and whenever the screen comes back, so that labels like
// "Today" don't go stale while the app stays open. delay() pauses in deep sleep, hence the
// check on resume.
@Composable
internal fun rememberToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        today = LocalDate.now()
        val job = scope.launch {
            while (true) {
                val nextDay = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault())
                delay(Duration.between(ZonedDateTime.now(), nextDay).toMillis() + 1_000)
                today = LocalDate.now()
            }
        }
        onPauseOrDispose { job.cancel() }
    }
    return today
}

// "Today", "Yesterday" or the date, with the year only if it isn't the current one.
@Composable
internal fun dayLabel(date: LocalDate, today: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    return when (date) {
        today -> stringResource(R.string.history_today)
        today.minusDays(1) -> stringResource(R.string.history_yesterday)
        else -> {
            val skeleton = if (date.year == today.year) "EEEEdMMMM" else "EEEEdMMMMy"
            val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
            date.format(DateTimeFormatter.ofPattern(pattern, locale))
        }
    }
}

// ─── Actions ─────────────────────────────────────────────────────────────────

// What a history row can do; the undo snackbar and the clipboard need the composable scope.
class HistoryEntryActions(
    val onToggleStar: (HistoryEntry) -> Unit,
    val onRemove: (HistoryEntry) -> Unit,
    val onCopy: (HistoryEntry) -> Unit,
)

@Composable
fun rememberHistoryEntryActions(
    viewModel: HistoryViewModel,
    snackbarHostState: SnackbarHostState,
): HistoryEntryActions {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val removedMsg = stringResource(R.string.history_entry_removed)
    val undoLabel = stringResource(R.string.common_undo)
    val copiedMsg = stringResource(R.string.history_copied)
    return remember(viewModel, snackbarHostState, removedMsg, undoLabel, copiedMsg) {
        HistoryEntryActions(
            onToggleStar = viewModel::toggleStar,
            onRemove = { entry ->
                viewModel.remove(entry)
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar(
                        message = removedMsg,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.restore(entry)
                }
            },
            onCopy = { entry ->
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("", entry.display)))
                    // From Android 13 on the system confirms the copy itself.
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        snackbarHostState.showSnackbar(copiedMsg)
                    }
                }
            },
        )
    }
}

// ─── List ────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryList(
    entries: List<HistoryEntry>,
    settings: AppSettings,
    actions: HistoryEntryActions,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(bottom = 8.dp),
) {
    val days = remember(entries) { groupByDay(entries) }
    val today = rememberToday()
    LazyColumn(
        state = state,
        contentPadding = contentPadding,
        modifier = modifier.fillMaxSize(),
    ) {
        days.forEach { (date, dayEntries) ->
            stickyHeader(key = "day-$date", contentType = "header") {
                Text(
                    text = dayLabel(date, today),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(dayEntries, key = { it.id }, contentType = { "entry" }) { entry ->
                SwipeActions(
                    starred = entry.starred,
                    onRemove = { actions.onRemove(entry) },
                    onToggleStar = { actions.onToggleStar(entry) },
                    modifier = Modifier.animateItem(),
                ) {
                    HistoryEntryRow(
                        entry = entry,
                        settings = settings,
                        onToggleStar = { actions.onToggleStar(entry) },
                        onLongPress = { actions.onCopy(entry) },
                        onOpenLink = onOpenLink,
                    )
                }
            }
        }
    }
}

// Share of the row width a swipe must cover before it acts.
private const val SWIPE_FRACTION = 0.5f

// Swiping left removes the entry. Swiping right toggles its star when released past the
// threshold; the row never slides out but always springs back.
@Composable
private fun SwipeActions(
    starred: Boolean,
    onRemove: () -> Unit,
    onToggleStar: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    var widthPx by remember { mutableFloatStateOf(0f) }
    // Not rememberSaveable (as rememberSwipeToDismissBoxState is): the list keeps saved state per
    // key, so an entry restored by "Undo" would come back dismissed and be removed again.
    val dismissState = remember {
        lateinit var state: SwipeToDismissBoxState
        // The deprecated constructor is the only one that can veto a swipe. Without the veto, a
        // quick flick of a few millimetres deletes: any fling faster than 125 dp/s counts,
        // whatever the distance.
        @Suppress("DEPRECATION")
        state = SwipeToDismissBoxState(
            initialValue = SwipeToDismissBoxValue.Settled,
            density = density,
            // Also asked during the drag, so it must not act itself.
            confirmValueChange = { value ->
                when (value) {
                    SwipeToDismissBoxValue.EndToStart ->
                        abs(state.requireOffset()) >= widthPx * SWIPE_FRACTION
                    // Starring happens on release (below); the row stays in place.
                    SwipeToDismissBoxValue.StartToEnd -> false
                    SwipeToDismissBoxValue.Settled -> true
                }
            },
            positionalThreshold = { totalDistance -> totalDistance * SWIPE_FRACTION },
        )
        state
    }
    // A stable callback: SwipeToDismissBox calls onDismiss again whenever the lambda changes
    // while the row is dismissed, which would run the action twice.
    val currentOnRemove by rememberUpdatedState(onRemove)
    val currentOnToggleStar by rememberUpdatedState(onToggleStar)
    val onDismiss: (SwipeToDismissBoxValue) -> Unit = remember {
        { value -> if (value == SwipeToDismissBoxValue.EndToStart) currentOnRemove() }
    }
    SwipeToDismissBox(
        state = dismissState,
        onDismiss = onDismiss,
        modifier = modifier
            .onSizeChanged { widthPx = it.width.toFloat() }
            // Watches for the finger lifting, without consuming anything. The Initial pass runs
            // before the swipe handling, so the offset is still where the finger let go.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                    val offset = runCatching { dismissState.requireOffset() }.getOrDefault(0f)
                    if (widthPx > 0f && offset >= widthPx * SWIPE_FRACTION) currentOnToggleStar()
                }
            },
        backgroundContent = {
            when (dismissState.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd -> Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    // Shows what the swipe will do.
                    Icon(
                        if (starred) Icons.Default.StarBorder else Icons.Default.Star,
                        null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                SwipeToDismissBoxValue.EndToStart -> Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.error)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.onError)
                }
                SwipeToDismissBoxValue.Settled -> Unit
            }
        },
    ) {
        content()
    }
}

@Composable
private fun HistoryEntryRow(
    entry: HistoryEntry,
    settings: AppSettings,
    onToggleStar: () -> Unit,
    onLongPress: () -> Unit,
    onOpenLink: (String) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val time = remember(entry.playedAt) { DateFormat.getTimeFormat(context).format(Date(entry.playedAt)) }
    // Opaque, so that the swipe background doesn't show through.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .pointerInput(entry.id) {
                detectTapGestures(onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress()
                })
            }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                StationIcon(url = entry.stationFavicon, contentDescription = null, size = 18.dp)
                Text(
                    text = entry.stationName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = "· $time",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        if (settings.showFindOnButton) {
            FindOnButton(
                provider = settings.findOnProvider,
                artist = entry.artist,
                title = entry.title,
                onOpen = onOpenLink,
            )
        }
        IconButton(onClick = onToggleStar) {
            Icon(
                imageVector = if (entry.starred) Icons.Default.Star else Icons.Default.StarBorder,
                contentDescription = stringResource(
                    if (entry.starred) R.string.a11y_unstar_track else R.string.a11y_star_track
                ),
                tint = if (entry.starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
