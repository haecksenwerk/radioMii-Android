package com.radiomii.ui.screens.nowplaying

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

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
