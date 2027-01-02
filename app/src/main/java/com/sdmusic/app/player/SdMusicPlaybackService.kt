package com.sdmusic.app.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicLong
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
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
    fun isAutoAdvancingOnEnd(): Boolean = false
    fun isSeekRecovering(): Boolean = false
    fun shouldMaskSeekBufferingAsPlaying(): Boolean = false
    fun isMidSongBufferingRecovering(): Boolean = false
    fun shouldMaskMidSongBufferingAsPlaying(): Boolean = false
    fun onExternalSeekRequested(positionMs: Long) {}
    fun onExternalPlayFromSession() {}
    fun onExternalPauseFromSession() {}
    fun isInternalPauseInProgress(): Boolean = false
    fun isInternalPlayInProgress(): Boolean = false
    fun isUserPaused(): Boolean = false
    fun isRecoveryPending(): Boolean = false
    fun isErrorRecoveryPending(): Boolean = false
    fun isAwaitingPlaybackStart(): Boolean = false
    fun isExpectingBackgroundKeepAlive(): Boolean = false
    fun hasActiveListenTogetherRoom(): Boolean = false
    fun isListenTogetherGuestLocked(): Boolean = false
    fun isLocalOrFullyCachedPlayback(): Boolean = false
    fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean
    fun skipToNextFromSession()
    fun skipToPreviousFromSession()
    fun resumeOrRetryFromSession()
    fun stopPlaybackOnTaskRemoved()
    fun persistPlaybackSession(commitImmediately: Boolean = false) {}
    fun onKeepAliveTick() {}
    fun wasPlayingBeforeProcessDeath(): Boolean = false
    fun resumeRestoredPlaybackFromProcessRestart() {}
    fun resumeRestoredPlaybackFromResumption() {}
}

/**
 * Foreground Media3 MediaSessionService enabling continuous background playback,
 * MediaStyle system notification tray controls (play/pause/skip/seek), lock-screen
 * artwork/controls, Bluetooth/headset media button handling, and automatic audio focus.
 */
open class SdMusicPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var bitmapExecutor: java.util.concurrent.ExecutorService? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var audioFocusManager: PlaybackAudioFocusManager? = null
    @Volatile
    private var volumeBeforeDuck: Float = 1f
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var stoppedForTaskRemoval = false
    @Volatile
    private var isServiceExplicitlyStarted = false
    @Volatile
    private var isForegroundPromoted = false
    @Volatile
    internal var awaitingSystemStartForeground: Boolean = false
    @Volatile
    private var lastLoadingTitle = ""
    @Volatile
    private var lastLoadingArtist = ""
    @Volatile
    private var keepAliveScheduled = false
    private var powerStateReceiverRegistered = false
    private var outputDeviceCallback: AudioDeviceCallback? = null
    @Volatile
    private var lastPostedMediaNotification: Notification? = null
    @Volatile
    internal var directRepostCount: Int = 0
    @Volatile
    internal var lastDirectRepostUsedNotifyFallback: Boolean = false
    internal var notificationRefreshDebounceMs: Long = NOTIFICATION_REFRESH_DEBOUNCE_MS
    internal var notificationVerifyDelayMs: Long = NOTIFICATION_VERIFY_DELAY_MS
    internal var notificationMinUpdateIntervalMs: Long = NOTIFICATION_MIN_UPDATE_INTERVAL_MS
    internal var keepAliveIntervalMs: Long = KEEP_ALIVE_INTERVAL_MS
    @Volatile
    internal var wakeLockAcquireCount: Int = 0
    @Volatile
    internal var transitionNotificationCoalescedCount: Int = 0
    @Volatile
    private var lastNotificationDispatchElapsedMs: Long = 0L
    @Volatile
    private var pendingCoalescedRefreshScheduled: Boolean = false
    @Volatile
    private var pendingCoalescedForeground: Boolean = false
    private val notificationBuildGeneration = AtomicLong(0L)
    private val debouncedRefreshRunnable = Runnable {
        dispatchNotificationRefreshNow(forceForeground = false)
    }
    private val immediateForegroundRefreshRunnable = Runnable {
        dispatchNotificationRefreshNow(forceForeground = true)
    }
    private val pendingCoalescedRefreshRunnable = Runnable {
        val fg = pendingCoalescedForeground
        pendingCoalescedRefreshScheduled = false
        pendingCoalescedForeground = false
        dispatchNotificationRefreshNow(forceForeground = fg)
    }
    private val notificationVerifyRunnable = Runnable {
        verifyAndHealNotificationIfMissing()
    }
    private val seekSettleRefreshRunnable = Runnable {
        seekSettleRefreshScheduled = false
        dispatchNotificationRefreshNow(forceForeground = false)
    }
    @Volatile
    private var seekSettleRefreshScheduled = false
    internal var seekNotificationSettleMs: Long = SEEK_NOTIFICATION_SETTLE_MS
    @Volatile
    internal var seekNotificationDeferredCount: Int = 0
    private val powerStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_OFF ||
                action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && action == PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
            ) {
                handlePowerStateTransition()
            }
        }
    }
    private val keepAliveRunnable: Runnable = object : Runnable {
        override fun run() {
            keepAliveScheduled = false
            if (stoppedForTaskRemoval) {
                releaseBackgroundLocksSafe()
                return
            }
            val session = mediaSession ?: return
            val player = session.player
            val rawPlayer = unwrapPlayer(player) ?: player
            val delegate = playbackDelegate()
            val isTransitioning = delegate?.isTransitioningTrack() == true
            val isBufferingRecovering = delegate?.isSeekRecovering() == true ||
                delegate?.isMidSongBufferingRecovering() == true ||
                delegate?.isRecoveryPending() == true ||
                delegate?.isErrorRecoveryPending() == true
            val isAwaitingStart = delegate?.isAwaitingPlaybackStart() == true
            val hasLoadedActiveTrack = delegate?.hasActiveTrack() == true && rawPlayer.mediaItemCount > 0
            val awaitingNextOnEnd = rawPlayer.playbackState == Player.STATE_ENDED &&
                delegate?.hasActiveTrack() == true &&
                (delegate.isAutoAdvancingOnEnd() || (
                    delegate.hasActiveQueue() &&
                        (rawPlayer.playWhenReady || delegate.isUserPaused() != true)
                    ))
            val expectingKeepAlive = delegate?.isExpectingBackgroundKeepAlive() == true
            val shouldStayActive = isTransitioning || isBufferingRecovering || isAwaitingStart || awaitingNextOnEnd ||
                expectingKeepAlive || (
                    hasLoadedActiveTrack &&
                        rawPlayer.playWhenReady &&
                        rawPlayer.playbackState != Player.STATE_ENDED
                    )
            if (!shouldStayActive) {
                releaseBackgroundLocksSafe()
                return
            }
            acquireBackgroundLocksSafe()
            delegate?.onKeepAliveTick()
            val hasNotification = hasActivePlaybackNotification(applicationContext)
            if (pendingForegroundRecovery || !hasNotification) {
                dispatchNotificationRefreshNow(forceForeground = true)
                if (!hasActivePlaybackNotification(applicationContext)) {
                    repostPinnedNotificationIfMissing(session = session)
                }
                clearPendingRecoveryIfNotificationActive(applicationContext)
            }
            scheduleKeepAliveTick()
        }
    }

    internal fun handlePowerStateTransition() {
        if (stoppedForTaskRemoval) return
        val session = mediaSession ?: return
        val player = session.player
        val rawPlayer = unwrapPlayer(player) ?: player
        val delegate = playbackDelegate()
        val isActivelyPlayingOrRecovering = delegate?.isTransitioningTrack() == true ||
            delegate?.isSeekRecovering() == true ||
            delegate?.isMidSongBufferingRecovering() == true ||
            delegate?.isRecoveryPending() == true ||
            delegate?.isErrorRecoveryPending() == true ||
            delegate?.isAwaitingPlaybackStart() == true ||
            delegate?.isExpectingBackgroundKeepAlive() == true ||
            (rawPlayer.playWhenReady && rawPlayer.mediaItemCount > 0 && rawPlayer.playbackState != Player.STATE_ENDED)
        if (!isActivelyPlayingOrRecovering) return
        acquireBackgroundLocksSafe()
        cancelKeepAliveTick()
        scheduleKeepAliveTick()
        if (pendingForegroundRecovery || !hasActivePlaybackNotification(applicationContext)) {
            dispatchNotificationRefreshNow(forceForeground = true)
            if (!hasActivePlaybackNotification(applicationContext)) {
                repostPinnedNotificationIfMissing(session = session)
            }
            clearPendingRecoveryIfNotificationActive(applicationContext)
        }
    }

    private fun scheduleNotificationVerify() {
        if (stoppedForTaskRemoval) return
        mainHandler.removeCallbacks(notificationVerifyRunnable)
        val delayMs = notificationVerifyDelayMs
        if (delayMs <= 0L) {
            mainHandler.post(notificationVerifyRunnable)
        } else {
            mainHandler.postDelayed(notificationVerifyRunnable, delayMs)
        }
    }

    private fun verifyAndHealNotificationIfMissing() {
        if (stoppedForTaskRemoval) return
        val session = mediaSession ?: return
        if (!hasActiveOrPendingPlayback()) return
        if (!hasActivePlaybackNotification(applicationContext)) {
            repostPinnedNotificationIfMissing(session = session)
        } else {
            clearPendingRecoveryIfNotificationActive(applicationContext)
        }
    }

    private fun applyPinnedFlags(notification: Notification): Notification {
        if (!stoppedForTaskRemoval && playbackDelegate()?.hasActiveTrack() == true) {
            notification.flags = notification.flags or
                Notification.FLAG_ONGOING_EVENT or
                Notification.FLAG_NO_CLEAR
        }
        return notification
    }

    private fun buildPlaceholderNotification(player: Player?): Notification {
        val title = lastLoadingTitle.ifBlank {
            player?.currentMediaItem?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
                ?: getString(R.string.app_name)
        }
        val artist = lastLoadingArtist.ifBlank {
            player?.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty()
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_NOW_PLAYING, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, PLAYBACK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle(title)
            .setContentText(artist.ifBlank { "Playing in background" })
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
            .also { applyPinnedFlags(it) }
    }

    internal fun repostPinnedNotificationIfMissing(
        session: MediaSession? = mediaSession,
        useNotifyFallbackOnly: Boolean = false
    ) {
        if (stoppedForTaskRemoval) return
        val notification = (lastPostedMediaNotification?.let { applyPinnedFlags(it) })
            ?: buildPlaceholderNotification(session?.player)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        if (!useNotifyFallbackOnly) {
            val fgResult = runCatching {
                ServiceCompat.startForeground(this, PLAYBACK_NOTIFICATION_ID, notification, fgsType)
            }
            if (fgResult.isSuccess) {
                isForegroundPromoted = true
                awaitingSystemStartForeground = false
                directRepostCount += 1
                lastDirectRepostUsedNotifyFallback = false
                clearPendingRecoveryIfNotificationActive(applicationContext)
                return
            }
        }
        pendingForegroundRecovery = true
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(PLAYBACK_NOTIFICATION_ID, notification)
        }.onSuccess {
            directRepostCount += 1
            lastDirectRepostUsedNotifyFallback = true
        }
    }

    private fun scheduleKeepAliveTick() {
        if (keepAliveScheduled || stoppedForTaskRemoval) return
        keepAliveScheduled = true
        mainHandler.postDelayed(keepAliveRunnable, keepAliveIntervalMs)
    }

    private fun cancelKeepAliveTick() {
        keepAliveScheduled = false
        mainHandler.removeCallbacks(keepAliveRunnable)
    }

    private fun acquireBackgroundLocksSafe() {
        runCatching {
            val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                val wake = cpuWakeLock ?: pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "SDMusic:PlaybackCpuWakeLock"
                ).apply {
                    setReferenceCounted(false)
                }.also { cpuWakeLock = it }
                // Always renew the non-reference-counted lease so playback never expires after 10 minutes.
                wake.acquire(WAKE_LOCK_TIMEOUT_MS)
                wakeLockAcquireCount += 1
            }
        }
        val localOrCachedOnly = playbackDelegate()?.isLocalOrFullyCachedPlayback() == true
        if (localOrCachedOnly) {
            runCatching {
                wifiLock?.let { lock ->
                    if (lock.isHeld) {
                        lock.release()
                    }
                }
            }
            return
        }
        runCatching {
            val lock = wifiLock ?: run {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    ?: return
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wm.createWifiLock(mode, "SDMusic:PlaybackWifiLock").apply {
                    setReferenceCounted(false)
                }.also { wifiLock = it }
            }
            if (!lock.isHeld) {
                lock.acquire()
            }
        }
    }

    internal fun isWifiLockHeldForTest(): Boolean = wifiLock?.isHeld == true

    internal fun isCpuWakeLockHeldForTest(): Boolean = cpuWakeLock?.isHeld == true

    internal fun audioFocusManagerForTest(): PlaybackAudioFocusManager? = audioFocusManager

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun releaseBackgroundLocksSafe() {
        runCatching {
            cpuWakeLock?.let { wake ->
                if (wake.isHeld) {
                    wake.release()
                }
            }
        }
        runCatching {
            wifiLock?.let { lock ->
                if (lock.isHeld) {
                    lock.release()
                }
            }
        }
    }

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
        val pinnedNotificationProvider = object : androidx.media3.session.MediaNotification.Provider {
            override fun createNotification(
                mediaSession: MediaSession,
                customLayout: com.google.common.collect.ImmutableList<androidx.media3.session.CommandButton>,
                actionFactory: androidx.media3.session.MediaNotification.ActionFactory,
                onNotificationChangedCallback: androidx.media3.session.MediaNotification.Provider.Callback
            ): androidx.media3.session.MediaNotification {
                val buildGen = notificationBuildGeneration.incrementAndGet()
                val pinnedCallback = androidx.media3.session.MediaNotification.Provider.Callback { updated ->
                    // Drop stale async artwork callbacks from earlier skipped tracks so they never
                    // overwrite a newer track's notification/lock-screen card or trigger extra notifies.
                    if (stoppedForTaskRemoval || buildGen != notificationBuildGeneration.get()) {
                        return@Callback
                    }
                    applyPinnedFlags(updated.notification)
                    if (playbackDelegate()?.hasActiveTrack() == true) {
                        lastPostedMediaNotification = updated.notification
                    }
                    lastNotificationDispatchElapsedMs = SystemClock.elapsedRealtime()
                    onNotificationChangedCallback.onNotificationChanged(updated)
                }
                val base = notificationProvider.createNotification(
                    mediaSession,
                    customLayout,
                    actionFactory,
                    pinnedCallback
                )
                applyPinnedFlags(base.notification)
                if (!stoppedForTaskRemoval && playbackDelegate()?.hasActiveTrack() == true) {
                    lastPostedMediaNotification = base.notification
                }
                return base
            }

            override fun handleCustomCommand(
                session: MediaSession,
                action: String,
                extras: android.os.Bundle
            ): Boolean = notificationProvider.handleCustomCommand(session, action, extras)
        }
        setMediaNotificationProvider(pinnedNotificationProvider)
        setListener(object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                // Record that OS blocked background FGS launch and still keep a MediaStyle
                // notification visible via NotificationManager.notify() until re-promotion.
                pendingForegroundRecovery = true
                if (!stoppedForTaskRemoval && hasActiveOrPendingPlayback()) {
                    mainHandler.post {
                        if (!stoppedForTaskRemoval && hasActiveOrPendingPlayback()) {
                            repostPinnedNotificationIfMissing(useNotifyFallbackOnly = true)
                        }
                    }
                }
            }
        })

        val app = applicationContext as? SdMusicApplication
        if (app != null && app.listenTogetherSessionStore.load() != null) {
            runCatching {
                app.listenTogetherSessionManager.ensureAttachedAndRestoreIfSignedIn()
            }
        }
        val baseClient = app?.sharedHttpClient
        val defaultUserAgent = MediaCacheProvider.DEFAULT_USER_AGENT
        val streamHttpClient = MediaCacheProvider.getOrCreateStreamOkHttpClient(baseClient)

        val okHttpDataSourceFactory = OkHttpDataSource.Factory(streamHttpClient)
            .setUserAgent(defaultUserAgent)
        val cacheDataSourceFactory = MediaCacheProvider.createSafePlaybackDataSourceFactory(
            context = this,
            upstreamHttpFactory = okHttpDataSourceFactory
        )
        val directFileFactory = DefaultDataSource.Factory(this, okHttpDataSourceFactory)
        val dataSourceFactory = DataSource.Factory {
            val cacheDs = cacheDataSourceFactory.createDataSource()
            val fileDs = directFileFactory.createDataSource()
            object : DataSource {
                private var active: DataSource = cacheDs
                override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
                    cacheDs.addTransferListener(transferListener)
                    fileDs.addTransferListener(transferListener)
                }
                override fun open(dataSpec: DataSpec): Long {
                    active = if (dataSpec.uri.scheme.equals("file", ignoreCase = true) ||
                        dataSpec.uri.scheme.equals("content", ignoreCase = true)
                    ) fileDs else cacheDs
                    return active.open(dataSpec)
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    active.read(buffer, offset, length)
                override fun getUri(): android.net.Uri? = active.uri
                override fun getResponseHeaders(): MutableMap<String, MutableList<String>> = active.responseHeaders
                override fun close() = active.close()
            }
        }

        val extractorsFactory = createExtractorsFactory()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                // Disable float PCM output and OEM AudioTrack playbackParams engines to prevent
                // silent-output bugs on affected DACs and ensure Media3's software
                // SilenceSkippingAudioProcessor handles automatic silence skipping consistently.
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(false)
                    .build()
            }
        }.setEnableDecoderFallback(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val loadControl = createFastStartLoadControl()
        val loadErrorHandlingPolicy = createPlaybackLoadErrorHandlingPolicy()

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                    .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
            )
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exoPlayer.setSeekParameters(SeekParameters.EXACT)
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(
                TrackSelectionParameters.AudioOffloadPreferences.Builder()
                    .setAudioOffloadMode(TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                    .build()
            )
            .build()
        exoPlayer.skipSilenceEnabled = pendingSkipSilenceEnabled
        applyPendingPreferredAudioDevice(exoPlayer)
        registerOutputDeviceMonitor(exoPlayer)

        val initialSessionId = exoPlayer.audioSessionId.takeIf { it != C.AUDIO_SESSION_ID_UNSET } ?: 0
        _audioSessionIdFlow.value = initialSessionId
        val focusManager = PlaybackAudioFocusManager(
            context = this,
            shouldPauseOnTransientLoss = {
                !stoppedForTaskRemoval &&
                    exoPlayer.playWhenReady &&
                    exoPlayer.playbackState != Player.STATE_ENDED
            },
            onFocusLost = { permanent ->
                runOnMainThread {
                    if (permanent) {
                        cancelKeepAliveTick()
                        releaseBackgroundLocksSafe()
                        playbackDelegate()?.onExternalPauseFromSession()
                    }
                    exoPlayer.playWhenReady = false
                    exoPlayer.pause()
                    if (!stoppedForTaskRemoval) {
                        triggerNotificationRefresh(forceForeground = false)
                    }
                }
            },
            onDuckChanged = { ducked ->
                runOnMainThread {
                    if (playbackDelegate()?.isTransitioningTrack() == true) return@runOnMainThread
                    if (ducked) {
                        val current = exoPlayer.volume
                        if (current > 0f) {
                            volumeBeforeDuck = current
                        }
                        exoPlayer.volume = audioFocusManager?.effectiveVolume(volumeBeforeDuck)
                            ?: (volumeBeforeDuck * PlaybackAudioFocusManager.DUCK_VOLUME_FACTOR)
                    } else {
                        exoPlayer.volume = volumeBeforeDuck.coerceIn(0f, 1f)
                    }
                }
            },
            onFocusGained = { shouldResume ->
                runOnMainThread {
                    if (playbackDelegate()?.isTransitioningTrack() != true) {
                        exoPlayer.volume = volumeBeforeDuck.coerceIn(0f, 1f)
                    }
                    if (shouldResume &&
                        !stoppedForTaskRemoval &&
                        playbackDelegate()?.isUserPaused() != true &&
                        exoPlayer.mediaItemCount > 0 &&
                        exoPlayer.playbackState != Player.STATE_ENDED
                    ) {
                        acquireBackgroundLocksSafe()
                        scheduleKeepAliveTick()
                        exoPlayer.playWhenReady = true
                        exoPlayer.play()
                        val needsFg = pendingForegroundRecovery || !hasActivePlaybackNotification(applicationContext)
                        triggerNotificationRefresh(forceForeground = needsFg)
                    }
                }
            }
        )
        audioFocusManager = focusManager

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                _audioSessionIdFlow.value = audioSessionId.takeIf { it != C.AUDIO_SESSION_ID_UNSET } ?: 0
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && !stoppedForTaskRemoval) {
                    val focusResult = focusManager.requestFocus()
                    if (focusResult == AudioManager.AUDIOFOCUS_REQUEST_FAILED ||
                        focusResult == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
                    ) {
                        exoPlayer.playWhenReady = false
                        exoPlayer.pause()
                        return
                    }
                    acquireBackgroundLocksSafe()
                    scheduleKeepAliveTick()
                    if (pendingForegroundRecovery || !hasActivePlaybackNotification(applicationContext)) {
                        triggerNotificationRefresh(forceForeground = true)
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (stoppedForTaskRemoval) return
                val delegate = playbackDelegate()
                val awaitingNext = playbackState == Player.STATE_ENDED &&
                    delegate?.hasActiveTrack() == true &&
                    (delegate.isAutoAdvancingOnEnd() || delegate.isTransitioningTrack() || (
                        delegate.hasActiveQueue() &&
                            (exoPlayer.playWhenReady || delegate.isUserPaused() != true)
                        ))
                if (((playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) &&
                        exoPlayer.playWhenReady) ||
                    delegate?.isAwaitingPlaybackStart() == true ||
                    awaitingNext
                ) {
                    acquireBackgroundLocksSafe()
                    scheduleKeepAliveTick()
                    if (pendingForegroundRecovery || !hasActivePlaybackNotification(applicationContext)) {
                        triggerNotificationRefresh(forceForeground = true)
                    }
                }
            }
        })

        val forwardingPlayer = SdMusicForwardingPlayer(
            player = exoPlayer,
            delegateProvider = { playbackDelegate() },
            onRequestAudioFocus = { focusManager.requestFocus() },
            effectiveVolume = { target -> focusManager.effectiveVolume(target) },
            onPlaybackResumed = {
                val wasPendingRecovery = pendingForegroundRecovery
                stoppedForTaskRemoval = false
                pendingForegroundRecovery = false
                acquireBackgroundLocksSafe()
                scheduleKeepAliveTick()
                val needsForegroundRecovery = wasPendingRecovery || !hasActivePlaybackNotification(applicationContext)
                if (needsForegroundRecovery || playbackDelegate()?.isInternalPlayInProgress() != true) {
                    triggerNotificationRefresh(forceForeground = needsForegroundRecovery)
                }
            },
            onPlaybackPaused = {
                val delegate = playbackDelegate()
                val awaitingNextOnEnd = exoPlayer.playbackState == Player.STATE_ENDED &&
                    delegate?.hasActiveTrack() == true &&
                    (delegate.isAutoAdvancingOnEnd() || (delegate.hasActiveQueue() && delegate.isUserPaused() != true))
                if (delegate?.isTransitioningTrack() != true &&
                    delegate?.isSeekRecovering() != true &&
                    delegate?.isMidSongBufferingRecovering() != true &&
                    delegate?.isRecoveryPending() != true &&
                    delegate?.isErrorRecoveryPending() != true &&
                    delegate?.isAwaitingPlaybackStart() != true &&
                    !awaitingNextOnEnd
                ) {
                    focusManager.abandonFocus(clearTransientState = true)
                    cancelKeepAliveTick()
                    releaseBackgroundLocksSafe()
                }
            }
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

        val bitmapHttpClient = (baseClient?.newBuilder() ?: OkHttpClient.Builder())
            .connectTimeout(BITMAP_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(BITMAP_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(BITMAP_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
        val bitmapDataSourceFactory = DefaultDataSource.Factory(
            this,
            OkHttpDataSource.Factory(bitmapHttpClient).setUserAgent(defaultUserAgent)
        )
        val executor = Executors.newFixedThreadPool(3)
        bitmapExecutor = executor
        val bitmapLoader = CacheBitmapLoader(
            DataSourceBitmapLoader(
                MoreExecutors.listeningDecorator(executor),
                bitmapDataSourceFactory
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

                @OptIn(UnstableApi::class)
                override fun onPlaybackResumption(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                    return handlePlaybackResumption(mediaSession.player)
                }
            })
            .build()

        activeService = this
        _activePlayerFlow.value = forwardingPlayer
        registerPowerStateReceiverSafe()
    }

    private fun registerPowerStateReceiverSafe() {
        if (powerStateReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                powerStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            powerStateReceiverRegistered = true
        }
    }

    private fun unregisterPowerStateReceiverSafe() {
        if (!powerStateReceiverRegistered) return
        powerStateReceiverRegistered = false
        runCatching { unregisterReceiver(powerStateReceiver) }
    }

    protected open fun playbackDelegate(): PlaybackActionDelegate? {
        return (applicationContext as? SdMusicApplication)?.playerController
    }

    @OptIn(UnstableApi::class)
    internal fun handlePlaybackResumption(player: Player): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val currentItem = player.currentMediaItem
        if (currentItem != null && player.mediaItemCount > 0) {
            stoppedForTaskRemoval = false
            acquireBackgroundLocksSafe()
            scheduleKeepAliveTick()
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    listOf(currentItem),
                    0,
                    player.currentPosition.coerceAtLeast(0L)
                )
            )
        }
        val delegate = playbackDelegate()
        if (delegate?.hasActiveTrack() == true) {
            stoppedForTaskRemoval = false
            awaitingSystemStartForeground = true
            acquireBackgroundLocksSafe()
            scheduleKeepAliveTick()
            ensureForegroundNotificationNow()
            delegate.resumeRestoredPlaybackFromResumption()
            return Futures.immediateFailedFuture(
                IllegalStateException("Resuming saved track asynchronously")
            )
        }
        return Futures.immediateFailedFuture(
            UnsupportedOperationException("No saved track available for resumption")
        )
    }

    private fun hasActiveOrPendingPlayback(): Boolean {
        val player = mediaSession?.player
        val rawPlayer = unwrapPlayer(player) ?: player
        val delegate = playbackDelegate()
        val isTransitioning = delegate?.isTransitioningTrack() == true
        val isBufferingRecovering = delegate?.isSeekRecovering() == true ||
            delegate?.isMidSongBufferingRecovering() == true ||
            delegate?.isRecoveryPending() == true ||
            delegate?.isErrorRecoveryPending() == true
        val isAwaitingStart = delegate?.isAwaitingPlaybackStart() == true
        val hasLoadedActiveTrack = delegate?.hasActiveTrack() == true && (rawPlayer?.mediaItemCount ?: 0) > 0
        val awaitingNextOnEnd = rawPlayer?.playbackState == Player.STATE_ENDED &&
            delegate?.hasActiveTrack() == true &&
            (delegate.isAutoAdvancingOnEnd() || (
                delegate.hasActiveQueue() &&
                    (rawPlayer.playWhenReady || delegate.isUserPaused() != true)
                ))
        return isTransitioning || isBufferingRecovering || isAwaitingStart || hasLoadedActiveTrack || awaitingNextOnEnd ||
            (rawPlayer?.playWhenReady == true && rawPlayer.mediaItemCount > 0 && rawPlayer.playbackState != Player.STATE_ENDED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val keepAlive = shouldKeepPlaybackWhenAppClosed()
        val hasActiveRoom = playbackDelegate()?.hasActiveListenTogetherRoom() == true
        val shouldStick = keepAlive || hasActiveRoom
        val hasPlayback = hasActiveOrPendingPlayback()
        if (stoppedForTaskRemoval && !hasPlayback) {
            isServiceExplicitlyStarted = false
            clearPendingNotificationWork()
            cancelKeepAliveTick()
            releaseBackgroundLocksSafe()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            runCatching {
                getSystemService(NotificationManager::class.java)?.cancel(PLAYBACK_NOTIFICATION_ID)
            }
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent == null && !shouldStick) {
            stoppedForTaskRemoval = true
            isServiceExplicitlyStarted = false
            clearPendingNotificationWork()
            cancelKeepAliveTick()
            releaseBackgroundLocksSafe()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            runCatching {
                getSystemService(NotificationManager::class.java)?.cancel(PLAYBACK_NOTIFICATION_ID)
            }
            stopSelf()
            return START_NOT_STICKY
        }
        val delegate = playbackDelegate()
        val shouldRestoreFromKill = intent == null &&
            shouldStick &&
            !hasPlayback &&
            delegate?.wasPlayingBeforeProcessDeath() == true
        stoppedForTaskRemoval = false
        isServiceExplicitlyStarted = true
        if (intent?.action == ACTION_START_FOREGROUND_PLAYBACK) {
            awaitingSystemStartForeground = true
            intent.getStringExtra(EXTRA_LOADING_TITLE)?.takeIf { it.isNotBlank() }?.let { lastLoadingTitle = it }
            intent.getStringExtra(EXTRA_LOADING_ARTIST)?.let { lastLoadingArtist = it }
            if (hasPlayback) {
                acquireBackgroundLocksSafe()
                scheduleKeepAliveTick()
            }
            ensureForegroundNotificationNow()
        } else if (intent?.action == ACTION_REFRESH_BACKGROUND_POLICY) {
            if (shouldStick && hasPlayback) {
                acquireBackgroundLocksSafe()
                scheduleKeepAliveTick()
                if (pendingForegroundRecovery || !hasActivePlaybackNotification(applicationContext)) {
                    ensureForegroundNotificationNow()
                }
            }
        } else if (intent == null && shouldStick && (hasPlayback || shouldRestoreFromKill)) {
            awaitingSystemStartForeground = true
            acquireBackgroundLocksSafe()
            scheduleKeepAliveTick()
            ensureForegroundNotificationNow()
            if (shouldRestoreFromKill) {
                delegate?.resumeRestoredPlaybackFromProcessRestart()
            }
        }
        super.onStartCommand(intent, flags, startId)
        return if (!stoppedForTaskRemoval && shouldStick && (hasPlayback || shouldRestoreFromKill)) {
            START_STICKY
        } else {
            START_NOT_STICKY
        }
    }

    override fun onRebind(intent: Intent?) {
        stoppedForTaskRemoval = false
        pendingForegroundRecovery = false
        super.onRebind(intent)
    }

    @OptIn(UnstableApi::class)
    private fun ensureForegroundNotificationNow() {
        val session = mediaSession ?: return
        val player = session.player
        val rawPlayer = unwrapPlayer(player) ?: player

        // Only rely solely on Media3's MediaStyle pipeline when items are loaded and not idle;
        // otherwise promote foreground synchronously via ServiceCompat.startForeground below so
        // Android 12+ never throws ForegroundServiceDidNotStartInTimeException.
        if (player.mediaItemCount > 0 && rawPlayer.playbackState != Player.STATE_IDLE) {
            val updated = runCatching { onUpdateNotification(session, true) }.isSuccess
            if (updated && hasActivePlaybackNotification(applicationContext)) {
                isForegroundPromoted = true
                awaitingSystemStartForeground = false
                clearPendingRecoveryIfNotificationActive(applicationContext)
                return
            }
            if (updated && isForegroundPromoted) {
                awaitingSystemStartForeground = false
                scheduleNotificationVerify()
                return
            }
        } else if (player.mediaItemCount > 0) {
            // Best-effort MediaStyle build before synchronous fallback
            runCatching { onUpdateNotification(session, true) }
        }

        val notification = (lastPostedMediaNotification?.let { applyPinnedFlags(it) })
            ?: buildPlaceholderNotification(player)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, PLAYBACK_NOTIFICATION_ID, notification, fgsType)
        }.onSuccess {
            isForegroundPromoted = true
            awaitingSystemStartForeground = false
            clearPendingRecoveryIfNotificationActive(applicationContext)
        }.onFailure {
            pendingForegroundRecovery = true
            runCatching {
                getSystemService(NotificationManager::class.java)?.notify(PLAYBACK_NOTIFICATION_ID, notification)
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (stoppedForTaskRemoval) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            return
        }
        val player = session.player
        val rawPlayer = (player as? SdMusicForwardingPlayer)?.rawPlayer ?: player
        val delegate = playbackDelegate()
        val isTransitioning = delegate?.isTransitioningTrack() == true
        val isBufferingRecovering = delegate?.isSeekRecovering() == true ||
            delegate?.isMidSongBufferingRecovering() == true ||
            delegate?.isRecoveryPending() == true ||
            delegate?.isErrorRecoveryPending() == true
        val isAwaitingStart = delegate?.isAwaitingPlaybackStart() == true
        val hasActiveTrack = delegate?.hasActiveTrack() == true
        val hasLoadedActiveTrack = hasActiveTrack && rawPlayer.mediaItemCount > 0
        val awaitingNextOnEnd = rawPlayer.playbackState == Player.STATE_ENDED &&
            hasActiveTrack &&
            (delegate?.isAutoAdvancingOnEnd() == true || (
                delegate?.hasActiveQueue() == true &&
                    (rawPlayer.playWhenReady || delegate.isUserPaused() != true)
                ))
        val keepForeground = startInForegroundRequired ||
            awaitingSystemStartForeground ||
            isTransitioning ||
            isBufferingRecovering ||
            isAwaitingStart ||
            hasLoadedActiveTrack ||
            awaitingNextOnEnd ||
            (hasActiveTrack && rawPlayer.playbackState != Player.STATE_ENDED) ||
            (rawPlayer.playWhenReady && rawPlayer.mediaItemCount > 0 && rawPlayer.playbackState != Player.STATE_ENDED)
        val keepLocksActive = rawPlayer.playWhenReady ||
            isTransitioning ||
            isBufferingRecovering ||
            isAwaitingStart ||
            awaitingNextOnEnd ||
            (hasLoadedActiveTrack && delegate?.isUserPaused() != true && rawPlayer.playbackState != Player.STATE_ENDED)
        if (keepForeground && keepLocksActive) {
            acquireBackgroundLocksSafe()
            scheduleKeepAliveTick()
        } else if (!rawPlayer.isPlaying && !isTransitioning && !isBufferingRecovering && !isAwaitingStart && !awaitingNextOnEnd) {
            cancelKeepAliveTick()
            releaseBackgroundLocksSafe()
        }
        val mustDispatchNow = awaitingSystemStartForeground || pendingForegroundRecovery
        // Keep the existing active foreground notification steady during brief seek or mid-song
        // buffering so Media3/SystemUI does not rebuild and flicker the notification card away.
        if (!mustDispatchNow &&
            isBufferingRecovering &&
            !isTransitioning &&
            rawPlayer.playWhenReady &&
            rawPlayer.playbackState == Player.STATE_BUFFERING &&
            hasActivePlaybackNotification(applicationContext)
        ) {
            seekNotificationDeferredCount += 1
            if (!seekSettleRefreshScheduled) {
                seekSettleRefreshScheduled = true
                mainHandler.postDelayed(seekSettleRefreshRunnable, seekNotificationSettleMs)
            }
            return
        }
        if (seekSettleRefreshScheduled) {
            seekSettleRefreshScheduled = false
            mainHandler.removeCallbacks(seekSettleRefreshRunnable)
        }
        val notificationAlreadyActive = hasActivePlaybackNotification(applicationContext)
        // Avoid building a blank/broken MediaStyle notification if player items briefly empty
        // or transiently hit STATE_IDLE mid-transition (which makes lock-screen SystemUI tear down
        // and recreate the media card).
        if (!mustDispatchNow &&
            isTransitioning &&
            (rawPlayer.mediaItemCount == 0 || rawPlayer.playbackState == Player.STATE_IDLE) &&
            lastPostedMediaNotification != null &&
            notificationAlreadyActive
        ) {
            return
        }
        // Coalesce rapid back-to-back updates (e.g., skipping 2-3 songs quickly) while the foreground
        // notification is already active so we stay strictly below Android's per-package notify rate
        // limit and prevent SystemUI from tearing down / recreating the shade and lock-screen card.
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val elapsedSinceLastMs = if (lastNotificationDispatchElapsedMs > 0L) {
            nowElapsedMs - lastNotificationDispatchElapsedMs
        } else {
            Long.MAX_VALUE
        }
        if (!mustDispatchNow &&
            notificationAlreadyActive &&
            notificationMinUpdateIntervalMs > 0L &&
            elapsedSinceLastMs in 0L until notificationMinUpdateIntervalMs
        ) {
            transitionNotificationCoalescedCount += 1
            pendingCoalescedForeground = pendingCoalescedForeground || keepForeground
            if (!pendingCoalescedRefreshScheduled) {
                pendingCoalescedRefreshScheduled = true
                val remainingMs = (notificationMinUpdateIntervalMs - elapsedSinceLastMs).coerceAtLeast(16L)
                mainHandler.postDelayed(pendingCoalescedRefreshRunnable, remainingMs)
            }
            return
        }
        if (pendingCoalescedRefreshScheduled) {
            pendingCoalescedRefreshScheduled = false
            pendingCoalescedForeground = false
            mainHandler.removeCallbacks(pendingCoalescedRefreshRunnable)
        }
        lastNotificationDispatchElapsedMs = nowElapsedMs
        super.onUpdateNotification(session, keepForeground)
        if (keepForeground && (hasActivePlaybackNotification(applicationContext) || isForegroundPromoted)) {
            isForegroundPromoted = true
            awaitingSystemStartForeground = false
        }
        clearPendingRecoveryIfNotificationActive(applicationContext)
        if (keepForeground && !stoppedForTaskRemoval && (rawPlayer.playWhenReady || isTransitioning || isBufferingRecovering || isAwaitingStart || hasLoadedActiveTrack || awaitingNextOnEnd)) {
            scheduleNotificationVerify()
        }
    }

    /**
     * Triggers an immediate MediaNotification UI refresh on the main thread when
     * track metadata, artwork, or playback state changes.
     */
    @OptIn(UnstableApi::class)
    fun triggerNotificationRefresh(forceForeground: Boolean = false) {
        if (stoppedForTaskRemoval) return
        if (forceForeground) {
            mainHandler.removeCallbacks(debouncedRefreshRunnable)
            mainHandler.removeCallbacks(immediateForegroundRefreshRunnable)
            mainHandler.post(immediateForegroundRefreshRunnable)
            return
        }
        mainHandler.removeCallbacks(debouncedRefreshRunnable)
        val delayMs = notificationRefreshDebounceMs
        if (delayMs <= 0L) {
            mainHandler.post(debouncedRefreshRunnable)
        } else {
            mainHandler.postDelayed(debouncedRefreshRunnable, delayMs)
        }
    }

    @OptIn(UnstableApi::class)
    private fun dispatchNotificationRefreshNow(forceForeground: Boolean) {
        if (stoppedForTaskRemoval) return
        val session = mediaSession ?: return
        val player = session.player
        val delegate = playbackDelegate()
        val isTransitioning = delegate?.isTransitioningTrack() == true ||
            delegate?.isAutoAdvancingOnEnd() == true ||
            delegate?.isErrorRecoveryPending() == true
        val hasLoadedActiveTrack = delegate?.hasActiveTrack() == true && player.mediaItemCount > 0
        if (!isTransitioning && !hasLoadedActiveTrack && player.mediaItemCount == 0 && player.playbackState == Player.STATE_IDLE) {
            return
        }
        runCatching {
            onUpdateNotification(
                session,
                forceForeground || player.playWhenReady || isTransitioning || hasLoadedActiveTrack
            )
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
        val delegate = playbackDelegate()
        val hasActiveRoom = delegate?.hasActiveListenTogetherRoom() == true
        if (!shouldKeepPlaybackWhenAppClosed() && !hasActiveRoom) {
            stoppedForTaskRemoval = true
            isServiceExplicitlyStarted = false
            isForegroundPromoted = false
            clearPendingNotificationWork()
            cancelKeepAliveTick()
            audioFocusManager?.abandonFocus(clearTransientState = true)
            releaseBackgroundLocksSafe()
            delegate?.stopPlaybackOnTaskRemoved()
            player?.let { p ->
                p.playWhenReady = false
                p.stop()
                p.clearMediaItems()
            }
            unwrapPlayer(player)?.takeIf { it !== player }?.let { raw ->
                raw.playWhenReady = false
                raw.stop()
                raw.clearMediaItems()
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
        val isTransitioning = delegate?.isTransitioningTrack() == true
        val isRecoveryPending = delegate?.isRecoveryPending() == true || delegate?.isErrorRecoveryPending() == true
        val isAwaitingStart = delegate?.isAwaitingPlaybackStart() == true
        val hasLoadedActiveTrack = delegate?.hasActiveTrack() == true && player != null && player.mediaItemCount > 0
        val awaitingNextOnEnd = player?.playbackState == Player.STATE_ENDED &&
            delegate?.hasActiveTrack() == true &&
            delegate.hasActiveQueue() &&
            (player.playWhenReady || delegate.isUserPaused() != true)
        if (!hasActiveRoom && !isTransitioning && !isRecoveryPending && !isAwaitingStart && !hasLoadedActiveTrack && !awaitingNextOnEnd && (
                player == null ||
                    !player.playWhenReady ||
                    player.mediaItemCount == 0 ||
                    player.playbackState == Player.STATE_ENDED
                )
        ) {
            stopSelf()
        } else {
            if (hasActiveRoom || awaitingNextOnEnd || isRecoveryPending || isAwaitingStart || player?.playWhenReady == true || isTransitioning ||
                delegate?.isSeekRecovering() == true ||
                delegate?.isMidSongBufferingRecovering() == true ||
                hasLoadedActiveTrack
            ) {
                acquireBackgroundLocksSafe()
                scheduleKeepAliveTick()
            }
            if (!isServiceExplicitlyStarted || pendingForegroundRecovery) {
                val startIntent = Intent(applicationContext, SdMusicPlaybackService::class.java).apply {
                    action = ACTION_START_FOREGROUND_PLAYBACK
                    if (lastLoadingTitle.isNotBlank()) putExtra(EXTRA_LOADING_TITLE, lastLoadingTitle)
                    if (lastLoadingArtist.isNotBlank()) putExtra(EXTRA_LOADING_ARTIST, lastLoadingArtist)
                }
                val promoted = runCatching {
                    ContextCompat.startForegroundService(applicationContext, startIntent)
                }.isSuccess
                if (!promoted) {
                    runCatching { applicationContext.startService(startIntent) }
                }
            }
            val updated = mediaSession?.let { session ->
                runCatching { onUpdateNotification(session, true) }.isSuccess
            } ?: false
            if (!updated || !isServiceExplicitlyStarted || !hasActivePlaybackNotification(applicationContext)) {
                repostPinnedNotificationIfMissing(session = mediaSession)
            }
            scheduleNotificationVerify()
        }
    }

    private fun clearPendingNotificationWork() {
        notificationBuildGeneration.incrementAndGet()
        pendingForegroundRecovery = false
        awaitingSystemStartForeground = false
        lastPostedMediaNotification = null
        lastNotificationDispatchElapsedMs = 0L
        mainHandler.removeCallbacks(debouncedRefreshRunnable)
        mainHandler.removeCallbacks(immediateForegroundRefreshRunnable)
        pendingCoalescedRefreshScheduled = false
        pendingCoalescedForeground = false
        mainHandler.removeCallbacks(pendingCoalescedRefreshRunnable)
        mainHandler.removeCallbacks(notificationVerifyRunnable)
        seekSettleRefreshScheduled = false
        mainHandler.removeCallbacks(seekSettleRefreshRunnable)
    }

    private fun dismissNotificationNow() {
        mainHandler.post {
            if (hasActiveOrPendingPlayback()) return@post
            clearPendingNotificationWork()
            cancelKeepAliveTick()
            releaseBackgroundLocksSafe()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            runCatching {
                getSystemService(NotificationManager::class.java)?.cancel(PLAYBACK_NOTIFICATION_ID)
            }
        }
    }

    override fun onDestroy() {
        unregisterOutputDeviceMonitorSafe()
        unregisterPowerStateReceiverSafe()
        clearPendingNotificationWork()
        playbackDelegate()?.persistPlaybackSession(commitImmediately = true)
        if (activeService === this) {
            activeService = null
        }
        isServiceExplicitlyStarted = false
        isForegroundPromoted = false
        _activePlayerFlow.value = null
        _audioSessionIdFlow.value = 0
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        cancelKeepAliveTick()
        audioFocusManager?.abandonFocus(clearTransientState = true)
        audioFocusManager = null
        releaseBackgroundLocksSafe()
        cpuWakeLock = null
        wifiLock = null
        bitmapExecutor?.shutdownNow()
        bitmapExecutor = null
        super.onDestroy()
    }

    @UnstableApi
    private class SdMusicForwardingPlayer(
        player: Player,
        private val delegateProvider: () -> PlaybackActionDelegate?,
        private val onRequestAudioFocus: () -> Int = { AudioManager.AUDIOFOCUS_REQUEST_GRANTED },
        private val effectiveVolume: (Float) -> Float = { it },
        private val onPlaybackResumed: () -> Unit = {},
        private val onPlaybackPaused: () -> Unit = {}
    ) : ForwardingPlayer(player) {

        internal val rawPlayer: Player = player

        private fun isSmoothBufferingMaskActive(): Boolean {
            val delegate = delegateProvider() ?: return false
            val shouldMask = delegate.shouldMaskSeekBufferingAsPlaying() ||
                delegate.shouldMaskMidSongBufferingAsPlaying()
            return shouldMask &&
                super.getMediaItemCount() > 0 &&
                super.getPlayWhenReady() &&
                super.getPlayerError() == null &&
                super.getPlaybackState() != STATE_ENDED &&
                super.getPlaybackState() != STATE_IDLE
        }

        private fun isSmoothTransitionMaskActive(): Boolean {
            val delegate = delegateProvider() ?: return false
            if (!delegate.hasActiveTrack() || delegate.isUserPaused()) return false
            if (delegate.isTransitioningTrack() || delegate.isErrorRecoveryPending()) {
                return true
            }
            if (delegate.isAwaitingPlaybackStart() && super.getPlayerError() == null) {
                return true
            }
            return super.getPlaybackState() == STATE_ENDED &&
                delegate.isAutoAdvancingOnEnd() &&
                super.getPlayerError() == null
        }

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

        override fun seekTo(positionMs: Long) {
            val delegate = delegateProvider()
            if (delegate?.isListenTogetherGuestLocked() == true) {
                delegate.onExternalSeekRequested(positionMs.coerceAtLeast(0L))
                return
            }
            delegate?.onExternalSeekRequested(positionMs.coerceAtLeast(0L))
            super.seekTo(positionMs)
        }

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            val delegate = delegateProvider()
            if (delegate?.isListenTogetherGuestLocked() == true) {
                delegate.onExternalSeekRequested(positionMs.coerceAtLeast(0L))
                return
            }
            delegate?.onExternalSeekRequested(positionMs.coerceAtLeast(0L))
            super.seekTo(mediaItemIndex, positionMs)
        }

        override fun getPlaybackState(): Int {
            val delegate = delegateProvider()
            if (isSmoothTransitionMaskActive() || (isSmoothBufferingMaskActive() && super.getPlaybackState() == STATE_BUFFERING)) {
                return STATE_READY
            }
            if (super.getPlaybackState() == STATE_ENDED &&
                delegate?.isAutoAdvancingOnEnd() == true &&
                delegate.hasActiveTrack() &&
                !delegate.isUserPaused()
            ) {
                return STATE_READY
            }
            if (delegate?.isTransitioningTrack() == true && super.getMediaItemCount() > 0) {
                return STATE_BUFFERING
            }
            return super.getPlaybackState()
        }

        override fun isPlaying(): Boolean {
            if (isSmoothBufferingMaskActive() || isSmoothTransitionMaskActive()) {
                return true
            }
            return super.isPlaying()
        }

        override fun getPlayWhenReady(): Boolean {
            if (isSmoothTransitionMaskActive() || (isSmoothBufferingMaskActive() && super.getMediaItemCount() > 0)) {
                return true
            }
            return super.getPlayWhenReady()
        }

        override fun play() {
            val delegate = delegateProvider()
            val isInternalPlay = delegate?.isInternalPlayInProgress() == true
            if (!isInternalPlay && delegate?.isListenTogetherGuestLocked() == true) {
                delegate.onExternalPlayFromSession()
                return
            }
            val focusResult = onRequestAudioFocus()
            if (focusResult == AudioManager.AUDIOFOCUS_REQUEST_FAILED ||
                focusResult == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
            ) {
                rawPlayer.playWhenReady = false
                return
            }
            onPlaybackResumed()
            if (!isInternalPlay) {
                delegate?.onExternalPlayFromSession()
            }
            if (!isInternalPlay && delegate?.isTransitioningTrack() == true) {
                // Keep outgoing track muted while next track stream resolves; onExternalPlayFromSession
                // already armed expectingAutoPlay = true so the incoming stream starts cleanly.
                return
            }
            if (delegate?.isTransitioningTrack() != true) {
                rawPlayer.volume = effectiveVolume(1f)
            }
            val realState = rawPlayer.playbackState
            val realError = rawPlayer.playerError
            if (!isInternalPlay && delegate != null && delegate.shouldRetryActiveTrackOnPlay(currentMediaItem?.mediaId)) {
                delegate.resumeOrRetryFromSession()
            } else if (!isInternalPlay && (realState == STATE_IDLE || realError != null) && delegate?.hasActiveTrack() == true) {
                delegate.resumeOrRetryFromSession()
            } else if (realState == STATE_ENDED) {
                super.seekTo(0L)
                super.play()
            } else {
                super.play()
            }
        }

        override fun pause() {
            val delegate = delegateProvider()
            if (delegate?.isInternalPauseInProgress() != true) {
                if (delegate?.isListenTogetherGuestLocked() == true) {
                    delegate.onExternalPauseFromSession()
                    return
                }
                delegate?.onExternalPauseFromSession()
            }
            onPlaybackPaused()
            playWhenReady = false
            super.pause()
        }
    }

    @OptIn(UnstableApi::class)
    private fun applyPendingPreferredAudioDevice(exoPlayer: ExoPlayer) {
        val preferredId = pendingPreferredAudioDeviceId
        val preferredKey = pendingPreferredAudioOutputKey
        if (preferredId == null && preferredKey == null) return
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val devices = runCatching {
            am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        }.getOrDefault(emptyArray())
        val matched = when {
            preferredKey == "phone_speaker" ->
                devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            preferredId != null ->
                devices.firstOrNull { it.id == preferredId }
            else -> null
        }
        if (matched != null) {
            exoPlayer.setPreferredAudioDevice(matched)
        } else if (preferredKey == "phone_speaker") {
            exoPlayer.setPreferredAudioDevice(null)
        } else {
            pendingPreferredAudioDeviceId = null
            pendingPreferredAudioOutputKey = null
            _preferredAudioDeviceIdFlow.value = null
            _preferredAudioOutputKeyFlow.value = null
            exoPlayer.setPreferredAudioDevice(null)
        }
    }

    @OptIn(UnstableApi::class)
    private fun registerOutputDeviceMonitor(exoPlayer: ExoPlayer) {
        unregisterOutputDeviceMonitorSafe()
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                val pinnedId = pendingPreferredAudioDeviceId
                val pinnedKey = pendingPreferredAudioOutputKey
                if (pinnedId == null && pinnedKey == null) return
                val removedBt = removedDevices.any { isBluetoothOutputType(it.type) }
                val remaining = runCatching {
                    am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                }.getOrDefault(emptyArray())
                val pinnedMissing = pinnedId != null && remaining.none { it.id == pinnedId }
                val noBluetoothLeft = remaining.none { isBluetoothOutputType(it.type) }
                if ((pinnedKey != "phone_speaker" && (pinnedMissing || (removedDevices.any { it.id == pinnedId }))) ||
                    (pinnedKey == "phone_speaker" && removedBt && noBluetoothLeft)
                ) {
                    pendingPreferredAudioDeviceId = null
                    pendingPreferredAudioOutputKey = null
                    _preferredAudioDeviceIdFlow.value = null
                    _preferredAudioOutputKeyFlow.value = null
                    runOnMainThread {
                        exoPlayer.setPreferredAudioDevice(null)
                    }
                }
            }
        }
        outputDeviceCallback = cb
        runCatching { am.registerAudioDeviceCallback(cb, mainHandler) }
    }

    private fun unregisterOutputDeviceMonitorSafe() {
        val cb = outputDeviceCallback ?: return
        outputDeviceCallback = null
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching { am.unregisterAudioDeviceCallback(cb) }
    }

    companion object {
        const val MEDIA_SESSION_ID = "sd_music_media_session"
        const val PLAYBACK_CHANNEL_ID = "sd_music_playback"
        const val PLAYBACK_NOTIFICATION_ID = 1001
        const val EXTRA_OPEN_NOW_PLAYING = "com.sdmusic.app.EXTRA_OPEN_NOW_PLAYING"
        const val ACTION_START_FOREGROUND_PLAYBACK = "com.sdmusic.app.ACTION_START_FOREGROUND_PLAYBACK"
        const val ACTION_REFRESH_BACKGROUND_POLICY = "com.sdmusic.app.ACTION_REFRESH_BACKGROUND_POLICY"
        internal const val NOTIFICATION_REFRESH_DEBOUNCE_MS = 280L
        internal const val NOTIFICATION_MIN_UPDATE_INTERVAL_MS = 600L
        internal const val NOTIFICATION_VERIFY_DELAY_MS = 350L
        internal const val SEEK_NOTIFICATION_SETTLE_MS = 2_200L
        internal const val KEEP_ALIVE_INTERVAL_MS = 20_000L
        private const val WAKE_LOCK_TIMEOUT_MS = 10L * 60L * 1000L
        private const val BITMAP_CONNECT_TIMEOUT_SECONDS = 8L
        private const val BITMAP_READ_TIMEOUT_SECONDS = 10L
        private const val BITMAP_WRITE_TIMEOUT_SECONDS = 10L
        private const val EXTRA_LOADING_TITLE = "com.sdmusic.app.EXTRA_LOADING_TITLE"
        private const val EXTRA_LOADING_ARTIST = "com.sdmusic.app.EXTRA_LOADING_ARTIST"

        internal const val MIN_BUFFER_MS = 20_000
        internal const val MAX_BUFFER_MS = 60_000
        internal const val BUFFER_FOR_PLAYBACK_MS = 1_500
        internal const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_000
        internal const val MAX_LOAD_ERROR_RETRIES = 5
        internal const val MAX_LOAD_ERROR_RETRY_DELAY_MS = 2_000L

        @OptIn(UnstableApi::class)
        internal fun unwrapPlayer(player: Player?): Player? {
            return (player as? SdMusicForwardingPlayer)?.rawPlayer ?: player
        }

        @OptIn(UnstableApi::class)
        internal fun createPlaybackLoadErrorHandlingPolicy(): DefaultLoadErrorHandlingPolicy =
            object : DefaultLoadErrorHandlingPolicy(MAX_LOAD_ERROR_RETRIES) {
                override fun getRetryDelayMsFor(
                    loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
                ): Long {
                    val invalidCode = loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException
                    if (invalidCode != null && (invalidCode.responseCode == 403 || invalidCode.responseCode == 404 || invalidCode.responseCode == 410)) {
                        return C.TIME_UNSET
                    }
                    val defaultDelay = super.getRetryDelayMsFor(loadErrorInfo)
                    return if (defaultDelay == C.TIME_UNSET) {
                        C.TIME_UNSET
                    } else {
                        defaultDelay.coerceAtMost(MAX_LOAD_ERROR_RETRY_DELAY_MS)
                    }
                }
            }

        @OptIn(UnstableApi::class)
        internal fun createExtractorsFactory(): DefaultExtractorsFactory =
            DefaultExtractorsFactory()
                .setConstantBitrateSeekingEnabled(true)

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

        @Volatile
        private var pendingForegroundRecovery: Boolean = false

        @Volatile
        private var pendingSkipSilenceEnabled: Boolean = false

        @Volatile
        private var pendingPreferredAudioDeviceId: Int? = null

        @Volatile
        private var pendingPreferredAudioOutputKey: String? = null

        private val _preferredAudioDeviceIdFlow = MutableStateFlow<Int?>(null)
        val preferredAudioDeviceIdFlow: StateFlow<Int?> = _preferredAudioDeviceIdFlow.asStateFlow()

        private val _preferredAudioOutputKeyFlow = MutableStateFlow<String?>(null)
        val preferredAudioOutputKeyFlow: StateFlow<String?> = _preferredAudioOutputKeyFlow.asStateFlow()

        internal fun isBluetoothOutputType(type: Int): Boolean =
            type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && type == AudioDeviceInfo.TYPE_BLE_BROADCAST)

        @OptIn(UnstableApi::class)
        internal fun applySkipSilence(enabled: Boolean) {
            pendingSkipSilenceEnabled = enabled
            val applyAction = Runnable {
                val exo = unwrapPlayer(_activePlayerFlow.value) as? ExoPlayer ?: return@Runnable
                if (exo.skipSilenceEnabled != enabled) {
                    exo.skipSilenceEnabled = enabled
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                applyAction.run()
            } else {
                Handler(Looper.getMainLooper()).post(applyAction)
            }
        }

        @OptIn(UnstableApi::class)
        internal fun setPreferredAudioOutputDevice(
            deviceInfo: AudioDeviceInfo?,
            optionKey: String? = null
        ) {
            val targetId = deviceInfo?.id
            pendingPreferredAudioDeviceId = targetId
            pendingPreferredAudioOutputKey = optionKey
            _preferredAudioDeviceIdFlow.value = targetId
            _preferredAudioOutputKeyFlow.value = optionKey
            val applyAction = Runnable {
                val exo = unwrapPlayer(_activePlayerFlow.value) as? ExoPlayer ?: return@Runnable
                exo.setPreferredAudioDevice(deviceInfo)
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                applyAction.run()
            } else {
                Handler(Looper.getMainLooper()).post(applyAction)
            }
        }

        private val _activePlayerFlow = MutableStateFlow<Player?>(null)
        val activePlayerFlow: StateFlow<Player?> = _activePlayerFlow.asStateFlow()

        private val _audioSessionIdFlow = MutableStateFlow(0)
        val audioSessionIdFlow: StateFlow<Int> = _audioSessionIdFlow.asStateFlow()

        private fun hasActivePlaybackNotification(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            return runCatching {
                nm.activeNotifications.any { it.id == PLAYBACK_NOTIFICATION_ID }
            }.getOrDefault(false)
        }

        internal fun clearPendingRecoveryIfNotificationActive(context: Context) {
            if (hasActivePlaybackNotification(context)) {
                pendingForegroundRecovery = false
            }
        }

        internal fun isPendingForegroundRecovery(): Boolean = pendingForegroundRecovery

        internal fun setPendingForegroundRecoveryForTest(value: Boolean) {
            pendingForegroundRecovery = value
        }

        internal fun isServiceExplicitlyStarted(): Boolean =
            activeService?.let { !it.stoppedForTaskRemoval && it.isServiceExplicitlyStarted } == true

        fun promoteServiceStartedIfNeeded(
            context: Context,
            title: String = "",
            artist: String = ""
        ) {
            val appCtx = context.applicationContext
            val existingService = activeService
            if (existingService != null &&
                existingService.stoppedForTaskRemoval &&
                !existingService.hasActiveOrPendingPlayback()
            ) {
                return
            }
            if (existingService != null &&
                !existingService.stoppedForTaskRemoval &&
                existingService.isServiceExplicitlyStarted &&
                !pendingForegroundRecovery &&
                hasActivePlaybackNotification(appCtx)
            ) {
                return
            }
            val intent = Intent(appCtx, SdMusicPlaybackService::class.java).apply {
                action = ACTION_START_FOREGROUND_PLAYBACK
                if (title.isNotBlank()) putExtra(EXTRA_LOADING_TITLE, title)
                if (artist.isNotBlank()) putExtra(EXTRA_LOADING_ARTIST, artist)
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }.onFailure {
                pendingForegroundRecovery = true
                runCatching { appCtx.startService(intent) }
            }
        }

        fun onTrackTransitionStarted(
            context: Context,
            title: String = "",
            artist: String = ""
        ) {
            val appCtx = context.applicationContext
            val existingService = activeService
            if (existingService != null && !existingService.stoppedForTaskRemoval) {
                if (title.isNotBlank()) existingService.lastLoadingTitle = title
                if (artist.isNotBlank()) existingService.lastLoadingArtist = artist
                // Immediately invalidate any in-flight async artwork callback from earlier skipped songs.
                existingService.notificationBuildGeneration.incrementAndGet()
                existingService.acquireBackgroundLocksSafe()
                existingService.scheduleKeepAliveTick()
                val notificationActive = hasActivePlaybackNotification(appCtx)
                existingService.triggerNotificationRefresh(
                    forceForeground = !notificationActive || pendingForegroundRecovery || !existingService.isServiceExplicitlyStarted
                )
                return
            }
            startForegroundPlaybackIfPossible(appCtx, title, artist)
        }

        fun startForegroundPlaybackIfPossible(
            context: Context,
            title: String = "",
            artist: String = ""
        ) {
            val appCtx = context.applicationContext
            val existingService = activeService
            if (existingService != null &&
                !existingService.stoppedForTaskRemoval &&
                !pendingForegroundRecovery &&
                hasActivePlaybackNotification(appCtx)
            ) {
                if (title.isNotBlank()) existingService.lastLoadingTitle = title
                if (artist.isNotBlank()) existingService.lastLoadingArtist = artist
                existingService.triggerNotificationRefresh(forceForeground = false)
                return
            }
            val intent = Intent(appCtx, SdMusicPlaybackService::class.java).apply {
                action = ACTION_START_FOREGROUND_PLAYBACK
                if (title.isNotBlank()) putExtra(EXTRA_LOADING_TITLE, title)
                if (artist.isNotBlank()) putExtra(EXTRA_LOADING_ARTIST, artist)
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }.onFailure {
                pendingForegroundRecovery = true
                runCatching { appCtx.startService(intent) }
            }
        }

        fun ensureNotificationIfPlaying(
            context: Context,
            title: String = "",
            artist: String = ""
        ) {
            val appCtx = context.applicationContext
            val service = activeService
            if (service != null && service.stoppedForTaskRemoval && !service.hasActiveOrPendingPlayback()) {
                return
            }
            val notificationActive = hasActivePlaybackNotification(appCtx)
            if (service != null && !service.stoppedForTaskRemoval) {
                if (title.isNotBlank()) service.lastLoadingTitle = title
                if (artist.isNotBlank()) service.lastLoadingArtist = artist
                service.acquireBackgroundLocksSafe()
                service.scheduleKeepAliveTick()
                if (pendingForegroundRecovery || !notificationActive) {
                    service.triggerNotificationRefresh(forceForeground = true)
                    clearPendingRecoveryIfNotificationActive(appCtx)
                } else {
                    service.triggerNotificationRefresh(forceForeground = false)
                }
            } else if (pendingForegroundRecovery || service == null || !notificationActive) {
                startForegroundPlaybackIfPossible(appCtx, title, artist)
                clearPendingRecoveryIfNotificationActive(appCtx)
            }
        }

        fun refreshNotification() {
            activeService?.triggerNotificationRefresh()
        }

        fun onBackgroundPlaybackSettingChanged(context: Context, enabled: Boolean) {
            val appCtx = context.applicationContext
            val service = activeService ?: return
            if (service.stoppedForTaskRemoval && !service.hasActiveOrPendingPlayback()) return
            if (!service.hasActiveOrPendingPlayback()) return
            if (enabled) {
                service.stoppedForTaskRemoval = false
                service.acquireBackgroundLocksSafe()
                service.scheduleKeepAliveTick()
            }
            val intent = Intent(appCtx, SdMusicPlaybackService::class.java).apply {
                action = ACTION_REFRESH_BACKGROUND_POLICY
            }
            runCatching { appCtx.startService(intent) }
        }

        fun dismissNotification(context: Context) {
            val service = activeService
            if (service != null) {
                service.dismissNotificationNow()
            } else {
                runCatching {
                    context.applicationContext
                        .getSystemService(NotificationManager::class.java)
                        ?.cancel(PLAYBACK_NOTIFICATION_ID)
                }
            }
        }
    }
}
