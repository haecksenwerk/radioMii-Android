package com.radiomii

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.radiomii.ui.AppViewModel
import com.radiomii.ui.RadioMiiApp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val appViewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        // Waits only for local data (favorites and settings), which decides the start screen and
        // its theme. Network checks run later, so that favorites can be played right away even
        // on a slow connection.
        splashScreen.setKeepOnScreenCondition { !appViewModel.isStartupDataLoaded() }
        lifecycleScope.launch {
            appViewModel.hasFavorites.first { it != null }
            reportFullyDrawn()
        }

        enableEdgeToEdge()
        setContent {
            RadioMiiApp()
        }
    }
}
