package com.sdmusic.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.sdmusic.app.ui.screens.SdMusicApp
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicViewModel

class MainActivity : ComponentActivity() {

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Media playback works regardless; notification shows if granted */ }

    private val musicViewModel: MusicViewModel by viewModels {
        val app = application as SdMusicApplication
        MusicViewModel.Factory(
            authClient = app.authClient,
            repository = app.musicRepository,
            preferencesRepository = app.preferencesRepository,
            playerController = app.playerController
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationsIfNeeded()
        handleIncomingAuthIntent(intent)

        setContent {
            val prefs by musicViewModel.preferences.collectAsState()
            SdMusicTheme(themeMode = prefs.themeMode) {
                SdMusicApp(viewModel = musicViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingAuthIntent(intent)
    }

    private fun handleIncomingAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "sdmusic" && data.host == "auth") {
            musicViewModel.handleAuthCallbackUri(data)
        }
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
