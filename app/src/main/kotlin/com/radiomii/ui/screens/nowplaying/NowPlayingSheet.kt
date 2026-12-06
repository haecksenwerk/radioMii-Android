package com.radiomii.ui.screens.nowplaying

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.radiomii.R
import com.radiomii.ui.components.MusicProviderIcon
import com.radiomii.ui.components.findOnDescription
import com.radiomii.ui.components.musicProviderName
import com.radiomii.ui.components.SleepTimerButton
import com.radiomii.ui.components.rememberLinkOpener
import com.radiomii.ui.screens.history.RecentlyPlayedSheet
import com.radiomii.ui.components.StationIcon
import com.radiomii.util.musicSearchUrl
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: NowPlayingViewModel = hiltViewModel(),
) {
    val station by viewModel.activeStation.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val metadata by viewModel.metadata.collectAsStateWithLifecycle()
    val sleepTimer by viewModel.sleepTimer.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val currentTrackEntry by viewModel.currentTrackEntry.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val density = LocalDensity.current

    val isFavorite = favorites.any { it.stationuuid == station?.stationuuid }
    val isNewsStation = settings.scheduledNews.enabled &&
        settings.scheduledNews.stationId == station?.stationuuid
    val isPlayingNews by viewModel.isPlayingNews.collectAsStateWithLifecycle()
    val showSkipButton = isPlayingNews && settings.scheduledNews.showSkipButton

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val openLink = rememberLinkOpener(snackbarHostState)
    val voteSuccessMsg = stringResource(R.string.overlay_vote_success)
    val voteAlreadyMsg = stringResource(R.string.overlay_vote_already)
    val voteErrorMsg = stringResource(R.string.overlay_vote_error)
    val starredMsg = stringResource(R.string.snackbar_track_starred)
    val unstarredMsg = stringResource(R.string.snackbar_track_unstarred)

    val showSleepTimerDialog = remember { mutableStateOf(false) }
    val showNewsDialog = remember { mutableStateOf(false) }
    val showIconSearchDialog = remember { mutableStateOf(false) }
    var showStationInfo by remember { mutableStateOf(false) }
    var showRecentlyPlayed by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    // Intercept back gesture to dismiss the sheet (Support for Predictive Back)
    BackHandler(onBack = onDismiss)

    // Swipe-to-dismiss state
    val offsetAnim = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 100.dp.toPx() }

    val dragModifier = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = {
                if (offsetAnim.value > dismissThresholdPx) {
                    onDismiss()
                } else {
                    scope.launch {
                        offsetAnim.animateTo(0f, animationSpec = spring())
                    }
                }
            },
            onDragCancel = {
                scope.launch {
                    offsetAnim.animateTo(0f, animationSpec = spring())
                }
            },
            onVerticalDrag = { change, dragAmount ->
                if (dragAmount > 0 || offsetAnim.value > 0) {
                    change.consume()
                    scope.launch {
                        offsetAnim.snapTo(
                            (offsetAnim.value + dragAmount).coerceAtLeast(0f)
                        )
                    }
                }
            },
        )
    }

    LaunchedEffect(Unit) {
        // showSnackbar is already a suspend function — no nested launch needed
        viewModel.voteEvent.collect { outcome ->
            val msg = when (outcome) {
                is VoteOutcome.Success -> voteSuccessMsg
                is VoteOutcome.AlreadyVoted -> voteAlreadyMsg
                is VoteOutcome.Error -> voteErrorMsg
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.starEvent.collect { outcome ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                if (outcome == StarOutcome.STARRED) starredMsg else unstarredMsg
            )
        }
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .offset { IntOffset(0, offsetAnim.value.roundToInt().coerceAtLeast(0)) }
            .then(dragModifier),
    ) {
        Scaffold(
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .background(Color.Transparent)
                ) {
                    // ── Top app bar ───────────────────────────────────────
                    TopAppBar(
                        windowInsets = WindowInsets(0),
                        navigationIcon = {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.size(56.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        },
                        title = {},
                        actions = {
                            // News button — only shown when station is in favorites
                            if (isFavorite) {
                                IconButton(onClick = { showNewsDialog.value = true }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Newspaper,
                                        contentDescription = null,
                                        tint = if (isNewsStation) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }

                            // Favorite button
                            IconButton(onClick = { viewModel.toggleFavorite() }) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = stringResource(if (isFavorite) R.string.a11y_remove_favorite else R.string.a11y_add_favorite),
                                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }

                            // 3-dot overflow menu
                            Box {
                                IconButton(onClick = { menuExpanded = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = null)
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false },
                                ) {
                                    if (station != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.overlay_station_info)) },
                                            onClick = { showStationInfo = true; menuExpanded = false },
                                            leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.overlay_vote)) },
                                        onClick = { viewModel.vote(); menuExpanded = false },
                                        leadingIcon = { Icon(Icons.Outlined.ThumbUp, null) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.overlay_share_station)) },
                                        onClick = {
                                            station?.homepage?.takeIf { it.isNotBlank() }?.let { url ->
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, url)
                                                }
                                                context.startActivity(Intent.createChooser(intent, null))
                                            }
                                            menuExpanded = false
                                        },
                                        leadingIcon = { Icon(Icons.Default.Share, null) },
                                    )
                                    val metaDisplay = metadata?.display
                                    if (!metaDisplay.isNullOrBlank()) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.overlay_copy_song_info)) },
                                            onClick = {
                                                scope.launch {
                                                    clipboard.setClipEntry(
                                                        ClipEntry(ClipData.newPlainText("", metaDisplay))
                                                    )
                                                }
                                                menuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                                        )
                                    }
                                    if (!station?.homepage.isNullOrBlank()) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.overlay_open_homepage)) },
                                            onClick = {
                                                openLink(station?.homepage.orEmpty())
                                                menuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Default.OpenInBrowser, null) },
                                        )
                                    }
                                    if (isFavorite && !station?.homepage.isNullOrBlank()) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.overlay_find_station_icon)) },
                                            onClick = {
                                                showIconSearchDialog.value = true
                                                menuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Default.ImageSearch, null) },
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Top part
                    Column(
                        modifier = Modifier
                            .weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                    Spacer(Modifier.height(8.dp))

                    // Station image
                    var containerWidthPx by remember { mutableIntStateOf(0) }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { containerWidthPx = it.width },
                    ) {
                        val imageSize = if (containerWidthPx > 0)
                            with(density) { containerWidthPx.toDp() - 48.dp }.coerceAtLeast(120.dp)
                        else 200.dp
                        StationIcon(
                            url = station?.favicon ?: "",
                            contentDescription = station?.displayName,
                            size = imageSize,
                        )
                    }

                    Spacer(Modifier.height(40.dp))

                    Text(
                        text = station?.displayName ?: stringResource(R.string.common_live_radio),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Start,
                        maxLines = 1,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    Box(modifier = Modifier.fillMaxWidth().height(28.dp), contentAlignment = Alignment.TopStart) {
                        val metaDisplay = metadata?.display
                        if (!metaDisplay.isNullOrBlank()) {
                            Text(
                                text = metaDisplay,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Start,
                                maxLines = 1,
                                modifier = Modifier.fillMaxWidth().basicMarquee(),
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Actions for the song above. The height is fixed, so that nothing moves
                    // when a song starts or ends.
                    Box(modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterStart) {
                        val song = metadata?.takeIf { it.hasContent }
                        if (song != null) {
                            Row(
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (settings.historyEnabled) {
                                    val isStarred = currentTrackEntry?.starred == true
                                    FilledTonalButton(
                                        onClick = { viewModel.toggleTrackStar() },
                                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                                    ) {
                                        Icon(
                                            imageVector = if (isStarred) Icons.Default.Star else Icons.Outlined.StarOutline,
                                            contentDescription = null,
                                            tint = if (isStarred) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                            modifier = Modifier.size(ButtonDefaults.IconSize),
                                        )
                                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                        Text(stringResource(
                                            if (isStarred) R.string.overlay_track_starred else R.string.overlay_star_track
                                        ))
                                    }
                                }
                                if (settings.showFindOnButton) {
                                    val provider = settings.findOnProvider
                                    val description = findOnDescription(provider)
                                    FilledTonalButton(
                                        onClick = { openLink(musicSearchUrl(provider, song.artist, song.title)) },
                                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                                        modifier = Modifier.semantics { contentDescription = description },
                                    ) {
                                        MusicProviderIcon(
                                            provider = provider,
                                            contentDescription = null,
                                            modifier = Modifier.size(ButtonDefaults.IconSize),
                                        )
                                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                        Text(musicProviderName(provider))
                                    }
                                }
                            }
                        }
                    }
                    
                    Spacer(Modifier.height(24.dp))
                    } // End of top part

                    // Play/Pause/Skip button area
                    // Fixed height footer to prevent jumping when metadata changes and to center
                    // between chips and the sleep button
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        FilledIconButton(
                            onClick = {
                                if (showSkipButton && !isLoading) viewModel.skipCurrentNews()
                                else viewModel.togglePlayPause()
                            },
                            modifier = Modifier.size(72.dp),
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(32.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else if (showSkipButton) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = stringResource(R.string.a11y_skip_news),
                                    modifier = Modifier.size(48.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                                    contentDescription = stringResource(if (isPlaying) R.string.a11y_stop else R.string.a11y_play),
                                    modifier = Modifier.size(48.dp),
                                )
                            }
                        }
                    }
                }

                // The station's recently played songs, across from the sleep timer
                if (settings.historyEnabled && station != null) {
                    IconButton(
                        onClick = { showRecentlyPlayed = true },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(24.dp)
                            .size(56.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = stringResource(R.string.overlay_recently_played),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                // Sleep timer button
                SleepTimerButton(
                    state = sleepTimer,
                    onShortPress = { showSleepTimerDialog.value = true },
                    onLongPress = { viewModel.resetSleepTimer() },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(24.dp),
                    size = 56.dp,
                )
            }
        }
    }

    if (showStationInfo) {
        station?.let { s ->
            StationInfoDialog(station = s, onDismiss = { showStationInfo = false })
        }
    }

    if (showRecentlyPlayed && settings.historyEnabled) {
        station?.let { s ->
            RecentlyPlayedSheet(
                stationUuid = s.stationuuid,
                stationName = s.displayName,
                onDismiss = { showRecentlyPlayed = false },
            )
        }
    }

    if (showSleepTimerDialog.value) {
        SleepTimerDialog(
            timerState = sleepTimer,
            onStart = { minutes, cancelOnStop -> viewModel.startSleepTimer(minutes, cancelOnStop) },
            onReset = { viewModel.resetSleepTimer() },
            onDismiss = {
                showSleepTimerDialog.value = false
            },
        )
    }

    if (showNewsDialog.value && station != null) {
        val s = station
        if (s != null) {
            val newsForStation = settings.scheduledNews.copy(
                enabled = settings.scheduledNews.enabled &&
                    settings.scheduledNews.stationId == s.stationuuid,
                stationId = s.stationuuid,
                stationName = s.displayName,
            )
            NewsScheduleDialog(
                scheduledNews = newsForStation,
                onSave = { news ->
                    // There is only one schedule: "off" for this station must not overwrite another's.
                    if (news.enabled || settings.scheduledNews.stationId == news.stationId) {
                        viewModel.setScheduledNews(news)
                    }
                    showNewsDialog.value = false
                },
                onDismiss = {
                    showNewsDialog.value = false
                },
            )
        }
    }

    if (showIconSearchDialog.value && station != null) {
        val s = station
        if (s != null) {
        StationIconSearchDialog(
            homepageUrl = s.homepage,
            onConfirm = { chosenUrl ->
                viewModel.applyFaviconChoice(chosenUrl)
                showIconSearchDialog.value = false
            },
            onDismiss = {
                showIconSearchDialog.value = false
            },
            viewModel = viewModel,
        )
        }
    }
}
