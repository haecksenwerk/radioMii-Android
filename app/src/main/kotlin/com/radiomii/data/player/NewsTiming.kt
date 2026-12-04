package com.radiomii.data.player

import com.radiomii.domain.model.NewsInterval
import java.util.Calendar

// Interval math kept top-level so unit tests can call it with a fixed Calendar.
internal fun msUntilNextInterval(
    interval: NewsInterval,
    now: Calendar = Calendar.getInstance(),
): Long {
    val minutes = now.get(Calendar.MINUTE)
    val seconds = now.get(Calendar.SECOND)
    val millis = now.get(Calendar.MILLISECOND)
    val currentMs = (seconds * 1000 + millis).toLong()

    val intervalMinutes = when (interval) {
        NewsInterval.HOURLY      -> 60
        NewsInterval.HALF_HOURLY -> 30
    }
    val minutesUntil = intervalMinutes - (minutes % intervalMinutes)
    return minutesUntil * 60_000L - currentMs
}
