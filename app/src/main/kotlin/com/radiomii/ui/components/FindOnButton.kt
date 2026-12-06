package com.radiomii.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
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
        MusicProviderIcon(provider, contentDescription = findOnDescription(provider))
    }
}

// The service's name, which is not translated.
fun musicProviderName(provider: MusicProvider): String = when (provider) {
    MusicProvider.SPOTIFY -> "Spotify"
    MusicProvider.YOUTUBE -> "YouTube Music"
}

@Composable
fun findOnDescription(provider: MusicProvider): String = stringResource(
    when (provider) {
        MusicProvider.SPOTIFY -> R.string.a11y_open_in_spotify
        MusicProvider.YOUTUBE -> R.string.a11y_open_in_youtube_music
    }
)

// The same icon as in the settings, where the service is chosen.
@Composable
fun MusicProviderIcon(
    provider: MusicProvider,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    when (provider) {
        MusicProvider.SPOTIFY -> Icon(
            painter = painterResource(R.drawable.ic_spotify),
            contentDescription = contentDescription,
            modifier = modifier,
        )
        MusicProvider.YOUTUBE -> Icon(
            imageVector = Icons.Default.PlayCircle,
            contentDescription = contentDescription,
            modifier = modifier,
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
