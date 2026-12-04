package com.radiomii.data.player

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.radiomii.domain.model.Station
import kotlinx.serialization.json.Json

private const val EXTRA_STATION = "com.radiomii.STATION"
private val stationJson = Json { ignoreUnknownKeys = true }

// Carries the whole station, so that the player service knows what the app asked to play.
fun Station.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(stationuuid)
        .setUri(streamUrl)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(displayName)
                .setArtist("")
                .setArtworkUri(if (favicon.isNotBlank()) favicon.toUri() else null)
                .build()
        )
        .setRequestMetadata(
            MediaItem.RequestMetadata.Builder()
                .setExtras(Bundle().apply {
                    putString(EXTRA_STATION, stationJson.encodeToString(Station.serializer(), this@toMediaItem))
                })
                .build()
        )
        .build()

// Null for items that don't come from this app.
fun MediaItem.toStation(): Station? =
    requestMetadata.extras?.getString(EXTRA_STATION)?.let {
        runCatching { stationJson.decodeFromString(Station.serializer(), it) }.getOrNull()
    }
