package com.radiomii.ui.screens.nowplaying

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.radiomii.domain.model.MusicProvider
import java.net.URLEncoder

// Adds a missing scheme (e.g. "www.example.com"). Returns null for anything but web links,
// as station data comes from a public server or imported files.
internal fun toWebUrl(raw: String): String? {
    val url = raw.trim()
    return when {
        url.isEmpty() -> null
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) -> url
        "://" in url -> null
        else -> "https://${url.removePrefix("//")}"
    }
}

// Returns false if the link is unusable or no app can open it.
internal fun openInBrowser(context: Context, raw: String): Boolean {
    val url = toWebUrl(raw) ?: return false
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

// Search link for a song in the chosen streaming service.
internal fun musicSearchUrl(provider: MusicProvider, artist: String, title: String): String {
    // %20 rather than "+": in the Spotify link the query is part of the path, where "+" is no space.
    val query = URLEncoder.encode("$artist $title".trim(), "UTF-8").replace("+", "%20")
    return when (provider) {
        MusicProvider.SPOTIFY -> "https://open.spotify.com/search/$query"
        MusicProvider.YOUTUBE -> "https://music.youtube.com/search?q=$query"
    }
}
