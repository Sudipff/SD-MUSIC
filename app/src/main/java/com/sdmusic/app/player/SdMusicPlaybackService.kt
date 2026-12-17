package com.sdmusic.app.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.MoreExecutors
import com.sdmusic.app.MainActivity
import com.sdmusic.app.R
import com.sdmusic.app.SdMusicApplication
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

interface PlaybackActionDelegate {
    fun hasActiveTrack(): Boolean
    fun hasActiveQueue(): Boolean
    fun isTransitioningTrack(): Boolean
    fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean
    fun skipToNextFromSession()
    fun skipToPreviousFromSession()
    fun resumeOrRetryFromSession()
    fun stopPlaybackOnTaskRemoved()
    fun persistPlaybackSession(commitImmediately: Boolean = false) {}
}

/**
 * Foreground Media3 MediaSessionService enabling continuous background playback,
 * MediaStyle system notification tray controls (play/pause/skip/seek), lock-screen
 * artwork/controls, Bluetooth/headset media button handling, and automatic audio focus.
 */
open class SdMusicPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var bitmapExecutor: java.util.concurrent.ExecutorService? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var stoppedForTaskRemoval = false

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        ensurePlaybackNotificationChannel()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(PLAYBACK_NOTIFICATION_ID)
            .setChannelId(PLAYBACK_CHANNEL_ID)
            .setChannelName(R.string.playback_notification_channel_name)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_stat_sd_music)
        setMediaNotificationProvider(notificationProvider)
        setListener(object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                // Gracefully avoid crashing if OS restricts background FGS launch
            }
        })

        val baseClient = (applicationContext as? SdMusicApplication)?.sharedHttpClient
        val defaultUserAgent =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        val streamHttpClient = (baseClient?.newBuilder() ?: OkHttpClient.Builder())
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host.lowercase()
                val reqBuilder = req.newBuilder()
                    .header("Accept", "*/*")
                val ua = if (host.endsWith("googlevideo.com")) {
                    when (req.url.queryParameter("c")?.uppercase()) {
                        "IOS" -> "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
                        "ANDROID" -> "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
                        "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
                        "ANDROID_MUSIC" -> "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 11) gzip"
                        "MWEB" -> {
                            reqBuilder.header("Origin", "https://www.youtube.com")
                            reqBuilder.header("Referer", "https://www.youtube.com/")
                            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        }
                        "WEB_REMIX" -> {
                            reqBuilder.header("Origin", "https://music.youtube.com")
                            reqBuilder.header("Referer", "https://music.youtube.com/")
                            defaultUserAgent
                        }
                        "WEB" -> {
                            reqBuilder.header("Origin", "https://www.youtube.com")
                            reqBuilder.header("Referer", "https://www.youtube.com/")
                            defaultUserAgent
                        }
                        "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> {
                            reqBuilder.header("Origin", "https://www.youtube.com")
                            reqBuilder.header("Referer", "https://www.youtube.com/")
                            "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
                        }
                        else -> defaultUserAgent
                    }
                } else {
                    defaultUserAgent
                }
                val response = chain.proceed(
                    reqBuilder
                        .header("User-Agent", ua)
                        .build()
                )
                if (response.code == 403 || response.code == 410) {
                    Log.w("SdMusicStream", "ExoPlayer HTTP ${response.code} host=$host")
                }
                response
            }
            .build()

        val okHttpDataSourceFactory = OkHttpDataSource.Factory(streamHttpClient)
            .setUserAgent(defaultUserAgent)
        val dataSourceFactory = DefaultDataSource.Factory(this, okHttpDataSourceFactory)

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val loadControl = createFastStartLoadControl()

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val initialSessionId = exoPlayer.audioSessionId.takeIf { it != C.AUDIO_SESSION_ID_UNSET } ?: 0
        _audioSessionIdFlow.value = initialSessionId
        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                _audioSessionIdFlow.value = audioSessionId.takeIf { it != C.AUDIO_SESSION_ID_UNSET } ?: 0
            }
        })

        val forwardingPlayer = SdMusicForwardingPlayer(
            player = exoPlayer,
            delegateProvider = { (applicationContext as? SdMusicApplication)?.playerController },
            onPlaybackResumed = { stoppedForTaskRemoval = false }
        )

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_NOW_PLAYING, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val executor = Executors.newCachedThreadPool()
        bitmapExecutor = executor
        val bitmapLoader = CacheBitmapLoader(
            DataSourceBitmapLoader(
                MoreExecutors.listeningDecorator(executor),
                dataSourceFactory
            )
        )

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setId(MEDIA_SESSION_ID)
            .setSessionActivity(sessionActivityIntent)
            .setBitmapLoader(bitmapLoader)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult {
                    val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                        .buildUpon()
                        .add(Player.COMMAND_PLAY_PAUSE)
                        .add(Player.COMMAND_STOP)
                        .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                        .add(Player.COMMAND_SEEK_TO_NEXT)
                        .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                        .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                        .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                        .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                        .add(Player.COMMAND_GET_METADATA)
                        .add(Player.COMMAND_GET_TIMELINE)
                        .build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailablePlayerCommands(playerCommands)
                        .build()
                }
            })
            .build()

        activeService = this
        _activePlayerFlow.value = forwardingPlayer
    }

    protected open fun playbackDelegate(): PlaybackActionDelegate? {
        return (applicationContext as? SdMusicApplication)?.playerController
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stoppedForTaskRemoval = false
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onRebind(intent: Intent?) {
        stoppedForTaskRemoval = false
        super.onRebind(intent)
    }

    @OptIn(UnstableApi::class)
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (stoppedForTaskRemoval) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            return
        }
        val isTransitioning = playbackDelegate()?.isTransitioningTrack() == true
        super.onUpdateNotification(session, startInForegroundRequired || isTransitioning)
    }

    /**
     * Triggers an immediate MediaNotification UI refresh on the main thread when
     * track metadata, artwork, or playback state changes.
     */
    @OptIn(UnstableApi::class)
    fun triggerNotificationRefresh() {
        if (stoppedForTaskRemoval) return
        mainHandler.post {
            if (stoppedForTaskRemoval) return@post
            val session = mediaSession ?: return@post
            val player = session.player
            val isTransitioning = playbackDelegate()?.isTransitioningTrack() == true
            if (!isTransitioning && player.mediaItemCount == 0 && player.playbackState == Player.STATE_IDLE) {
                return@post
            }
            runCatching {
                onUpdateNotification(session, player.playWhenReady || isTransitioning)
            }
        }
    }

    private fun ensurePlaybackNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(PLAYBACK_CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                PLAYBACK_CHANNEL_ID,
                getString(R.string.playback_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.playback_notification_channel_description)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    protected open fun shouldKeepPlaybackWhenAppClosed(): Boolean {
        return MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(applicationContext)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        playbackDelegate()?.persistPlaybackSession(commitImmediately = true)
        if (!shouldKeepPlaybackWhenAppClosed()) {
            stoppedForTaskRemoval = true
            playbackDelegate()?.stopPlaybackOnTaskRemoved()
            player?.let {
                it.playWhenReady = false
                it.stop()
                it.clearMediaItems()
            }
            runCatching {
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
            runCatching {
                getSystemService(NotificationManager::class.java)?.cancel(PLAYBACK_NOTIFICATION_ID)
            }
            stopSelf()
            return
        }
        val isTransitioning = playbackDelegate()?.isTransitioningTrack() == true
        if (!isTransitioning && (
                player == null ||
                    !player.playWhenReady ||
                    player.mediaItemCount == 0 ||
                    player.playbackState == Player.STATE_ENDED
                )
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        playbackDelegate()?.persistPlaybackSession(commitImmediately = true)
        if (activeService === this) {
            activeService = null
        }
        _activePlayerFlow.value = null
        _audioSessionIdFlow.value = 0
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        bitmapExecutor?.shutdownNow()
        bitmapExecutor = null
        super.onDestroy()
    }

    @UnstableApi
    private class SdMusicForwardingPlayer(
        player: Player,
        private val delegateProvider: () -> PlaybackActionDelegate?,
        private val onPlaybackResumed: () -> Unit = {}
    ) : ForwardingPlayer(player) {

        override fun getAvailableCommands(): Player.Commands {
            return super.getAvailableCommands().buildUpon().apply {
                add(COMMAND_PLAY_PAUSE)
                add(COMMAND_STOP)
                add(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                add(COMMAND_GET_CURRENT_MEDIA_ITEM)
                add(COMMAND_GET_METADATA)
                add(COMMAND_GET_TIMELINE)
                add(COMMAND_SEEK_TO_NEXT)
                add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                add(COMMAND_SEEK_TO_PREVIOUS)
                add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            }.build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            return when (command) {
                COMMAND_PLAY_PAUSE,
                COMMAND_STOP,
                COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                COMMAND_GET_CURRENT_MEDIA_ITEM,
                COMMAND_GET_METADATA,
                COMMAND_GET_TIMELINE,
                COMMAND_SEEK_TO_NEXT,
                COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                COMMAND_SEEK_TO_PREVIOUS,
                COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
                else -> super.isCommandAvailable(command)
            }
        }

        override fun hasNextMediaItem(): Boolean {
            return delegateProvider()?.hasActiveQueue() == true || super.hasNextMediaItem()
        }

        override fun hasPreviousMediaItem(): Boolean {
            return delegateProvider()?.hasActiveQueue() == true || super.hasPreviousMediaItem()
        }

        override fun seekToNext() {
            val delegate = delegateProvider()
            if (delegate != null && delegate.hasActiveQueue()) {
                delegate.skipToNextFromSession()
            } else {
                super.seekToNext()
            }
        }

        override fun seekToNextMediaItem() {
            seekToNext()
        }

        override fun seekToPrevious() {
            val delegate = delegateProvider()
            if (delegate != null && delegate.hasActiveQueue()) {
                delegate.skipToPreviousFromSession()
            } else {
                super.seekToPrevious()
            }
        }

        override fun seekToPreviousMediaItem() {
            seekToPrevious()
        }

        override fun getPlaybackState(): Int {
            if (delegateProvider()?.isTransitioningTrack() == true && super.getMediaItemCount() > 0) {
                return STATE_BUFFERING
            }
            return super.getPlaybackState()
        }

        override fun getPlayWhenReady(): Boolean {
            if (delegateProvider()?.isTransitioningTrack() == true && super.getMediaItemCount() > 0) {
                return true
            }
            return super.getPlayWhenReady()
        }

        override fun play() {
            onPlaybackResumed()
            val delegate = delegateProvider()
            if (delegate != null && delegate.shouldRetryActiveTrackOnPlay(currentMediaItem?.mediaId)) {
                delegate.resumeOrRetryFromSession()
            } else if (playbackState == STATE_IDLE && mediaItemCount == 0 && delegate?.hasActiveTrack() == true) {
                delegate.resumeOrRetryFromSession()
            } else if (playbackState == STATE_ENDED) {
                seekTo(0L)
                super.play()
            } else {
                super.play()
            }
        }

        override fun pause() {
            playWhenReady = false
            super.pause()
        }
    }

    companion object {
        const val MEDIA_SESSION_ID = "sd_music_media_session"
        const val PLAYBACK_CHANNEL_ID = "sd_music_playback"
        const val PLAYBACK_NOTIFICATION_ID = 1001
        const val EXTRA_OPEN_NOW_PLAYING = "com.sdmusic.app.EXTRA_OPEN_NOW_PLAYING"

        internal const val MIN_BUFFER_MS = 15_000
        internal const val MAX_BUFFER_MS = 50_000
        internal const val BUFFER_FOR_PLAYBACK_MS = 1_000
        internal const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 2_500

        @OptIn(UnstableApi::class)
        internal fun createFastStartLoadControl(): DefaultLoadControl =
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    MIN_BUFFER_MS,
                    MAX_BUFFER_MS,
                    BUFFER_FOR_PLAYBACK_MS,
                    BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
                )
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()

        @Volatile
        private var activeService: SdMusicPlaybackService? = null

        private val _activePlayerFlow = MutableStateFlow<Player?>(null)
        val activePlayerFlow: StateFlow<Player?> = _activePlayerFlow.asStateFlow()

        private val _audioSessionIdFlow = MutableStateFlow(0)
        val audioSessionIdFlow: StateFlow<Int> = _audioSessionIdFlow.asStateFlow()

        fun refreshNotification() {
            activeService?.triggerNotificationRefresh()
        }
    }
}
