package com.radiomii.ui.screens.nowplaying

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.radiomii.R
import com.radiomii.domain.model.MusicProvider

// Opens a song in the user's streaming service. onOpen gets the link and reports failures.
@Composable
internal fun FindOnButton(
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
