package com.sdmusic.app.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.MoreExecutors
import com.sdmusic.app.MainActivity
import com.sdmusic.app.R
import com.sdmusic.app.SdMusicApplication
import okhttp3.OkHttpClient
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

interface PlaybackActionDelegate {
    fun hasActiveTrack(): Boolean
    fun hasActiveQueue(): Boolean
    fun skipToNextFromSession()
    fun skipToPreviousFromSession()
    fun resumeOrRetryFromSession()
}

/**
 * Foreground Media3 MediaSessionService enabling continuous background playback,
 * MediaStyle system notification tray controls (play/pause/skip/seek), lock-screen
 * artwork/controls, Bluetooth/headset media button handling, and automatic audio focus.
 */
class SdMusicPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var bitmapExecutor: java.util.concurrent.ExecutorService? = null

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
                val ua = if (host.endsWith("googlevideo.com")) {
                    when (req.url.queryParameter("c")?.uppercase()) {
                        "IOS" -> "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
                        "ANDROID" -> "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
                        "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
                        "ANDROID_MUSIC" -> "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 11) gzip"
                        "MWEB" -> "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        else -> defaultUserAgent
                    }
                } else {
                    defaultUserAgent
                }
                chain.proceed(
                    req.newBuilder()
                        .header("User-Agent", ua)
                        .build()
                )
            }
            .build()

        val dataSourceFactory = OkHttpDataSource.Factory(streamHttpClient)
            .setUserAgent(defaultUserAgent)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 1_200,
                /* bufferForPlaybackAfterRebufferMs = */ 2_500
            )
            .setTargetBufferBytes(C.LENGTH_UNSET)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(/* backBufferDurationMs = */ 10_000, /* retainBackBufferFromKeyframe = */ false)
            .build()

        // Explicitly disable any audio bitrate cap so ExoPlayer streams full 320 kbps source quality
        val trackSelector = DefaultTrackSelector(this).apply {
            setParameters(
                buildUponParameters()
                    .setMaxAudioBitrate(Int.MAX_VALUE)
                    .setMaxAudioChannelCount(Int.MAX_VALUE)
                    .setForceHighestSupportedBitrate(true)
                    .setExceedAudioConstraintsIfNecessary(true)
            )
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(/* minimumLoadableRetryCount = */ 1))

        val exoPlayer = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val forwardingPlayer = SdMusicForwardingPlayer(
            player = exoPlayer,
            delegateProvider = { (applicationContext as? SdMusicApplication)?.playerController }
        )

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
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

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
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
        private val delegateProvider: () -> PlaybackActionDelegate?
    ) : ForwardingPlayer(player) {

        private val listenerWrappers =
            Collections.synchronizedMap(IdentityHashMap<Player.Listener, Player.Listener>())

        override fun addListener(listener: Player.Listener) {
            val wrapper = object : Player.Listener by listener {
                override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                    listener.onAvailableCommandsChanged(this@SdMusicForwardingPlayer.availableCommands)
                }

                override fun onEvents(player: Player, events: Player.Events) {
                    listener.onEvents(this@SdMusicForwardingPlayer, events)
                }
            }
            listenerWrappers[listener] = wrapper
            super.addListener(wrapper)
        }

        override fun removeListener(listener: Player.Listener) {
            val wrapper = listenerWrappers.remove(listener) ?: listener
            super.removeListener(wrapper)
        }

        override fun getAvailableCommands(): Player.Commands {
            val hasQueue = delegateProvider()?.hasActiveQueue() == true
            return super.getAvailableCommands().buildUpon().apply {
                add(COMMAND_PLAY_PAUSE)
                add(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                add(COMMAND_GET_CURRENT_MEDIA_ITEM)
                add(COMMAND_GET_METADATA)
                if (hasQueue) {
                    add(COMMAND_SEEK_TO_NEXT)
                    add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    add(COMMAND_SEEK_TO_PREVIOUS)
                    add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                }
            }.build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            if (command == COMMAND_PLAY_PAUSE ||
                command == COMMAND_GET_CURRENT_MEDIA_ITEM ||
                command == COMMAND_GET_METADATA
            ) {
                return true
            }
            if (command == COMMAND_SEEK_TO_NEXT ||
                command == COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ||
                command == COMMAND_SEEK_TO_PREVIOUS ||
                command == COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            ) {
                if (delegateProvider()?.hasActiveQueue() == true) return true
            }
            return super.isCommandAvailable(command)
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

        override fun play() {
            val delegate = delegateProvider()
            if (playbackState == STATE_IDLE && mediaItemCount == 0 && delegate?.hasActiveTrack() == true) {
                delegate.resumeOrRetryFromSession()
            } else if (playbackState == STATE_ENDED) {
                seekTo(0L)
                super.play()
            } else {
                super.play()
            }
        }
    }

    companion object {
        const val MEDIA_SESSION_ID = "sd_music_media_session"
        const val PLAYBACK_CHANNEL_ID = "sd_music_playback"
        const val PLAYBACK_NOTIFICATION_ID = 1001
    }
}
