package com.radiomii.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.radiomii.R
import com.radiomii.domain.model.MusicProvider
import com.radiomii.util.musicSearchUrl
import com.radiomii.util.openInBrowser
import kotlinx.coroutines.launch

// Opens a song in the user's streaming service. onOpen gets the link and reports failures.
// Used by the player and the history.
@Composable
fun FindOnButton(
    provider: MusicProvider,
    artist: String,
    title: String,
    onOpen: (url: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = { onOpen(musicSearchUrl(provider, artist, title)) },
        modifier = modifier,
    ) {
        Icon(
            imageVector = when (provider) {
                MusicProvider.SPOTIFY -> Icons.Default.MusicNote
                MusicProvider.YOUTUBE -> Icons.Default.PlayCircle
            },
            contentDescription = stringResource(
                when (provider) {
                    MusicProvider.SPOTIFY -> R.string.a11y_open_in_spotify
                    MusicProvider.YOUTUBE -> R.string.a11y_open_in_youtube_music
                }
            ),
        )
    }
}

// Opens a web link and reports an unusable link or a missing browser in the given snackbar.
@Composable
fun rememberLinkOpener(snackbarHostState: SnackbarHostState): (String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val linkError = stringResource(R.string.link_open_error)
    return { url ->
        if (!openInBrowser(context, url)) {
            scope.launch { snackbarHostState.showSnackbar(linkError) }
        }
    }
}
