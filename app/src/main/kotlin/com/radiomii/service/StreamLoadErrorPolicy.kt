package com.radiomii.service

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

private const val ONLINE_RETRIES = 6
private const val OFFLINE_RETRIES = 10 // about 35 s with the default delays

// Lets the player ride out a short network loss while buffering, instead of failing early.
@OptIn(UnstableApi::class)
class StreamLoadErrorPolicy(
    private val isConnected: () -> Boolean,
) : DefaultLoadErrorHandlingPolicy(OFFLINE_RETRIES) {

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (loadErrorInfo.errorCount > ONLINE_RETRIES && isConnected()) C.TIME_UNSET
        else super.getRetryDelayMsFor(loadErrorInfo)
}
