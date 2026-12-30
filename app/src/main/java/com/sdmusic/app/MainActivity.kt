package com.sdmusic.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sdmusic.app.data.library.DownloadNotificationHelper
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.motion.AdaptiveRefreshRateHelper
import com.sdmusic.app.ui.screens.SdMusicApp
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.AnalyticsViewModel
import com.sdmusic.app.ui.viewmodel.MusicViewModel

open class MainActivity : ComponentActivity() {

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val st = musicViewModel.playerState.value
            val track = st.activeTrack
            if (track != null && (st.isPlaying || st.isBuffering || st.streamLoading)) {
                SdMusicPlaybackService.ensureNotificationIfPlaying(this, track.title, track.artist)
            }
            musicViewModel.refreshDownloadNotification()
        }
    }

    private val musicViewModel: MusicViewModel by viewModels {
        val app = application as SdMusicApplication
        MusicViewModel.Factory(
            authClient = app.authClient,
            repository = app.musicRepository,
            preferencesRepository = app.preferencesRepository,
            playerController = app.playerController,
            networkMonitor = app.networkMonitor,
            appUpdateManager = app.appUpdateManager,
            userLibraryRepository = app.userLibraryRepository,
            offlineDownloadManager = app.offlineDownloadManager,
            firestoreLikedTracksRepository = app.firestoreLikedTracksRepository,
            firestoreUserDataRepository = app.firestoreUserDataRepository,
            collaborativeTasteRepository = app.collaborativeTasteRepository,
            listenTogetherRepository = app.listenTogetherRepository,
            listenTogetherSessionManager = app.listenTogetherSessionManager,
            appNotificationStore = app.appNotificationStore
        )
    }

    private val analyticsViewModel: AnalyticsViewModel by viewModels {
        val app = application as SdMusicApplication
        AnalyticsViewModel.Factory(
            analyticsRepository = app.analyticsRepository,
            userLibraryRepository = app.userLibraryRepository
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AdaptiveRefreshRateHelper.configureHighRefreshRateWindow(this, window)
        volumeControlStream = AudioManager.STREAM_MUSIC
        musicViewModel.restorePlaybackSessionIfNeeded()
        handleIncomingIntent(intent)

        setContent {
            val themeMode by musicViewModel.themeMode.collectAsStateWithLifecycle()
            val liquidGlassIntensity by musicViewModel.liquidGlassIntensity.collectAsStateWithLifecycle()
            val liquidGlassOpacity by musicViewModel.liquidGlassOpacity.collectAsStateWithLifecycle()
            SdMusicTheme(
                themeMode = themeMode,
                liquidGlassIntensity = liquidGlassIntensity,
                liquidGlassOpacity = liquidGlassOpacity
            ) {
                SdMusicApp(
                    viewModel = musicViewModel,
                    analyticsViewModel = analyticsViewModel
                )
            }
        }
        window.decorView.post {
            if (!isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                requestNotificationsIfNeeded()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        musicViewModel.onAppEnteredForeground()
    }

    override fun onResume() {
        super.onResume()
        AdaptiveRefreshRateHelper.configureHighRefreshRateWindow(this, window)
        musicViewModel.playerController.syncDeviceVolume(force = true)
        musicViewModel.syncPlaybackFromMedia3()
        val st = musicViewModel.playerState.value
        val activeTrack = st.activeTrack
        if (activeTrack != null &&
            (st.isPlaying || st.isBuffering || st.streamLoading || !musicViewModel.playerController.isUserPaused())
        ) {
            SdMusicPlaybackService.promoteServiceStartedIfNeeded(this, activeTrack.title, activeTrack.artist)
            SdMusicPlaybackService.ensureNotificationIfPlaying(this, activeTrack.title, activeTrack.artist)
        }
        musicViewModel.onAppResumedForUpdate(this)
        if (musicViewModel.updateState.value.status is AppUpdateStatus.ReadyToRestart) {
            musicViewModel.showPendingUpdatePrompt()
        }
    }

    override fun onPause() {
        analyticsViewModel.flushPendingDuration()
        musicViewModel.flushPendingPlayDuration(useDetachedScope = true)
        musicViewModel.persistPlaybackSession(commitImmediately = false)
        val st = musicViewModel.playerState.value
        val activeTrack = st.activeTrack
        if (activeTrack != null &&
            (st.isPlaying || st.isBuffering || st.streamLoading || !musicViewModel.playerController.isUserPaused())
        ) {
            SdMusicPlaybackService.promoteServiceStartedIfNeeded(this, activeTrack.title, activeTrack.artist)
        }
        super.onPause()
    }

    override fun onStop() {
        analyticsViewModel.flushPendingDuration()
        musicViewModel.flushPendingPlayDuration(useDetachedScope = true)
        musicViewModel.persistPlaybackSession(commitImmediately = false)
        musicViewModel.onAppEnteredBackground()
        super.onStop()
    }

    override fun onDestroy() {
        analyticsViewModel.flushPendingDuration()
        musicViewModel.flushPendingPlayDuration(useDetachedScope = true)
        musicViewModel.persistPlaybackSession(commitImmediately = false)
        super.onDestroy()
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        ) {
            window.decorView.post {
                musicViewModel.playerController.syncDeviceVolume(force = true)
            }
        }
        return handled
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(SdMusicPlaybackService.EXTRA_OPEN_NOW_PLAYING, false)) {
            intent.removeExtra(SdMusicPlaybackService.EXTRA_OPEN_NOW_PLAYING)
            if (musicViewModel.playerState.value.activeTrack != null) {
                musicViewModel.openNowPlaying()
            }
        }
        if (intent.getBooleanExtra(AppUpdateManager.EXTRA_OPEN_APP_UPDATE_INSTALL, false)) {
            intent.removeExtra(AppUpdateManager.EXTRA_OPEN_APP_UPDATE_INSTALL)
            musicViewModel.onUpdateInstallNotificationOpened()
        }
        if (intent.getBooleanExtra(AppUpdateManager.EXTRA_OPEN_APP_UPDATE_PROMPT, false)) {
            intent.removeExtra(AppUpdateManager.EXTRA_OPEN_APP_UPDATE_PROMPT)
            musicViewModel.onNewReleaseNotificationOpened()
        }
        if (intent.getBooleanExtra(AppUpdateManager.EXTRA_JUST_UPDATED, false)) {
            intent.removeExtra(AppUpdateManager.EXTRA_JUST_UPDATED)
            musicViewModel.onAppResumedForUpdate(this)
            musicViewModel.onAppEnteredForeground()
        }
        if (intent.getBooleanExtra(DownloadNotificationHelper.EXTRA_OPEN_DOWNLOADS, false)) {
            intent.removeExtra(DownloadNotificationHelper.EXTRA_OPEN_DOWNLOADS)
            musicViewModel.openDownloadsSection()
        }
        val deepLinkUri = intent.data
        if (intent.action == Intent.ACTION_VIEW &&
            deepLinkUri != null &&
            deepLinkUri.scheme.equals("sdmusic", ignoreCase = true)
        ) {
            intent.data = null
            musicViewModel.handleDeepLink(deepLinkUri.toString())
        }
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                runCatching {
                    requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }
}

class MainActivityAliasLiquidGlass : MainActivity()
class MainActivityAliasClassicDark : MainActivity()
class MainActivityAliasIndigoGlow : MainActivity()
