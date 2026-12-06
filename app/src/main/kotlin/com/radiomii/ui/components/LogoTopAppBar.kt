package com.radiomii.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.radiomii.R

// The header of the main tabs: the app's logo instead of a title, which the bottom bar already
// shows. screenName is read out in its place.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogoTopAppBar(
    screenName: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    // Taken from the colors in use, so that the logo fits any theme without the settings.
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    CenterAlignedTopAppBar(
        windowInsets = WindowInsets(0),
        title = {
            Image(
                painter = painterResource(if (isDark) R.drawable.logo_dm else R.drawable.logo_lm),
                contentDescription = screenName,
                modifier = Modifier
                    .height(28.dp)
                    .semantics { heading() },
            )
        },
        actions = actions,
        modifier = modifier,
    )
}
