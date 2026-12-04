package com.radiomii.data.player

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.radiomii.domain.model.Station

fun Station.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setUri(streamUrl)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(displayName)
                .setArtist("")
                .setArtworkUri(if (favicon.isNotBlank()) favicon.toUri() else null)
                .build()
        )
        .build()
