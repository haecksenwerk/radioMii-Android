package com.radiomii.ui.screens.nowplaying

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.radiomii.R
import com.radiomii.domain.model.Station

// The station's details from radio-browser.info: location, stream format and tags.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StationInfoDialog(
    station: Station,
    onDismiss: () -> Unit,
) {
    val format = when {
        station.codec.isNotBlank() && station.bitrate > 0 -> "${station.codec} · ${station.bitrate} kbit/s"
        station.bitrate > 0 -> "${station.bitrate} kbit/s"
        else -> station.codec
    }
    val connection = stringResource(
        if (station.streamUrl.startsWith("https")) R.string.station_info_encrypted
        else R.string.station_info_unencrypted
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(station.displayName) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                InfoRow(stringResource(R.string.station_info_country), station.country)
                InfoRow(stringResource(R.string.station_info_region), station.state)
                InfoRow(stringResource(R.string.station_info_language), station.language)
                InfoRow(stringResource(R.string.station_info_format), format)
                InfoRow(stringResource(R.string.station_info_connection), connection)
                if (station.tagList.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Label(stringResource(R.string.station_info_tags))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            station.tagList.forEach { tag ->
                                SuggestionChip(onClick = {}, label = { Text(tag) })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_done)) }
        },
    )
}

// A labeled value; left out when the station doesn't provide it.
@Composable
private fun InfoRow(label: String, value: String) {
    if (value.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Label(label)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
