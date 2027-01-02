package com.sdmusic.app.player

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.sdmusic.app.core.error.AppException
import com.sdmusic.app.core.error.ErrorMapper
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.library.MediaStoreVault
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

enum class ListenTogetherSyncAction(val wireValue: String) {
    TRACK("track"),
    NEXT("next"),
    PREVIOUS("previous"),
    PLAY("play"),
    PAUSE("pause"),
    SEEK("seek")
}

data class HostPlaybackSyncEvent(
    val action: ListenTogetherSyncAction,
    val track: QueueTrack?,
    val playing: Boolean,
    val positionMs: Long,
    val playbackSpeed: Float
)

@Immutable
data class PlaybackProgressState(
    val currentTimeSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val bufferedPercent: Float = 0f
) {
    val progressPercent: Float
        get() = if (durationSec > 0.0) ((currentTimeSec / durationSec).toFloat()).coerceIn(0f, 1f) else 0f
}

@Immutable
data class MusicPlayerUiState(
    val queue: List<QueueTrack> = emptyList(),
    val currentTrackIndex: Int = -1,
    val activeTrack: QueueTrack? = null,
    val songDetails: MusicSongDetails? = null,
    val songLoading: Boolean = false,
    val trackMetadata: MusicTrackMetadataResponse? = null,
    val metadataLoading: Boolean = false,
    val metadataError: UiError? = null,
    val streamData: MusicStreamResponse? = null,
    val selectedStreamIdx: Int = 0,
    val streamLoading: Boolean = false,
    val playbackError: PlaybackError? = null,
    val lyricsData: MusicLyricsResponse? = null,
    val lyricsLoading: Boolean = false,
    val lyricsError: UiError? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isPlayableReady: Boolean = false,
    val volume: Float = 0.9f,
    val isMuted: Boolean = false,
    val volumeControlWarning: String? = null,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val endlessQueue: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val sleepTimerRemainingSec: Int? = null,
    val sleepTimerEndOfTrack: Boolean = false,
    val lyricsOffsetMs: Long = 0L,
    val lyricsProvider: LyricsProviderPreference = LyricsProviderPreference.AUTO,
    val sampleRateHz: Int = 48000,
    val audioSessionId: Int = 0,
    val isPlayingOffline: Boolean = false,
    val isActiveTrackCached: Boolean = false,
    val videoPlaybackError: Boolean = false,
    val trackTransitionDirection: Int = 0,
    val trackChangeSequence: Long = 0L,
    val activeParentId: String? = null,
    val activeParentTitle: String? = null
) {
    val isMediaTypeVideo: Boolean
        get() {
            if (videoPlaybackError) return false
            val stream = streamData?.streams?.getOrNull(selectedStreamIdx) ?: return false
            return stream.mimeType.startsWith("video/", ignoreCase = true)
        }
}

/**
 * Coordinates Media3 MediaController playback, full-track stream resolution,
 * neighbor queue pre-resolution, quality switching, queue/shuffle/repeat logic,
 * synced lyrics loading, and hydrated track/artist metadata.
 */
class MusicPlayerController(
    private val context: Context,
    private val repository: MusicRepository,
    private val networkMonitor: NetworkMonitor? = null,
    private val offlineDownloadManager: OfflineDownloadManager? = null,
    private val sessionStore: PlaybackSessionStore? = PlaybackSessionStore(context)
) : PlaybackActionDelegate {
    var onTrackStarted: ((QueueTrack) -> Unit)? = null
    var onAnalyticsTrackStarted: ((QueueTrack) -> Unit)? = null
    var onTrackFailed: ((QueueTrack, PlaybackError, String?) -> Unit)? = null
    var onHostPlaybackEvent: ((HostPlaybackSyncEvent) -> Unit)? = null
    var onGuestTrackReadyForSync: ((String) -> Unit)? = null
    var onGuestBlockedAction: ((String, () -> Unit) -> Unit)? = null
    var hasActiveListenTogetherRoomProvider: (() -> Boolean)? = null
    var onTaskRemovedListener: (() -> Unit)? = null
    var onAnalyticsTaskRemoved: (() -> Unit)? = null
    @Volatile
    var isListenTogetherGuest: Boolean = false
    @Volatile
    private var isApplyingRemoteGuestAction: Boolean = false
    @Volatile
    private var suppressingHostSyncEmission: Boolean = false
    @Volatile
    private var pendingTrackSyncAction: ListenTogetherSyncAction? = null
    @Volatile
    private var awaitingInitialPlaySyncTrackId: String? = null
    @Volatile
    private var guestReadySyncNotifiedTrackId: String? = null
    @Volatile
    private var isInternalPlayerPauseInProgress: Boolean = false
    @Volatile
    private var isInternalPlayerPlayInProgress: Boolean = false
    @Volatile
    private var lastTrackLoadRequestElapsedMs: Long = 0L
    var isLyricsDeleted: ((String) -> Boolean)? = null
    var isTrackHidden: ((String) -> Boolean)? = null
    var checkDatabaseTrackPlayable: (suspend (String) -> Boolean)? = null
    var resolveLocalAudioUri: ((String) -> String?)? = null
    private var callbackOwnerToken: Any? = null

    fun markLifecycleCallbackOwner(owner: Any) {
        callbackOwnerToken = owner
    }

    fun clearLifecycleCallbacksIfOwner(owner: Any) {
        if (callbackOwnerToken !== owner) return
        callbackOwnerToken = null
        onTrackStarted = null
        onTrackFailed = null
        onTaskRemovedListener = null
        isLyricsDeleted = null
        isTrackHidden = null
        checkDatabaseTrackPlayable = null
        resolveLocalAudioUri = null
    }

    private var sleepTimerJob: Job? = null
    private var endlessQueueJob: Job? = null
    @Volatile
    private var activePlaylistIntent: PlaylistIntent? = null
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        val isOnline = networkMonitor?.checkCurrentConnectivity() ?: true
        val uiErr = ErrorMapper.toUiError(
            throwable,
            fallbackMessage = "Playback encountered an unexpected issue. Tap Retry.",
            isOnline = isOnline
        )
        _state.update {
            it.copy(
                streamLoading = false,
                isBuffering = false,
                playbackError = PlaybackError(
                    code = PlaybackErrorCode.UNKNOWN,
                    message = uiErr.message,
                    recoverable = uiErr.isRetryable
                )
            )
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + exceptionHandler)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _state = MutableStateFlow(MusicPlayerUiState())
    val state: StateFlow<MusicPlayerUiState> = _state.asStateFlow()

    private val _progressState = MutableStateFlow(PlaybackProgressState())
    val progressState: StateFlow<PlaybackProgressState> = _progressState.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var attachedDirectPlayer: Player? = null
    private val _activePlayerFlow = MutableStateFlow<Player?>(null)
    val activePlayerFlow: StateFlow<Player?> = _activePlayerFlow.asStateFlow()
    private val _mediaControllerFlow = MutableStateFlow<MediaController?>(null)
    val mediaControllerFlow: StateFlow<MediaController?> = _mediaControllerFlow.asStateFlow()

    private fun currentPlayer(): Player? =
        SdMusicPlaybackService.activePlayerFlow.value
            ?: mediaController?.takeIf { it.isConnected }

    private fun rawPlayer(player: Player? = currentPlayer()): Player? =
        SdMusicPlaybackService.unwrapPlayer(player)

    private var trackLoadJob: Job? = null
    private var lyricsRetryJob: Job? = null
    private var metadataRetryJob: Job? = null
    private var prefetchJob: Job? = null
    private var fullTrackCacheJob: Job? = null
    private var networkReconnectJob: Job? = null
    private var offlineReconnectJob: Job? = null
    private var autoPlayRecoveryJob: Job? = null
    private var positionTickerJob: Job? = null
    private var bufferingWatchdogJob: Job? = null
    private var controllerConnectTimeoutJob: Job? = null
    private var controllerReconnectJob: Job? = null
    @Volatile
    private var pausedForNetworkDrop: Boolean = false
    private var pendingPlaybackAction: (() -> Unit)? = null
    private val playbackSessionCounter = AtomicInteger(0)
    private var lastNonZeroVolume: Float = 0.7f
    private val attemptedFallbackStreamIndices = mutableSetOf<Int>()
    private val failedStreamSources = mutableSetOf<StreamSourceType>()
    private val failedStreamUrls = mutableSetOf<String>()
    private var cachedFullTrackKey: String? = null
    @Volatile
    private var autoSaveSongsEnabled: Boolean = false
    @Volatile
    private var autoSaveSongsMode: AutoSaveSongsMode = AutoSaveSongsMode.WHEN_FULLY_CACHED
    @Volatile
    private var activeTrackCachedOption: MusicAudioStreamOption? = null
    @Volatile
    private var activeTrackCachedKey: String? = null
    @Volatile
    private var activeTrackCachedItem: QueueTrack? = null
    @Volatile
    private var activeTrackAutoSaveDispatchedKey: String? = null
    @Volatile
    private var activeTrackListenedVideoId: String? = null
    @Volatile
    private var activeTrackListenedMs: Long = 0L
    private var lastListenTickElapsedMs: Long = 0L
    private var lastSeekCacheTargetMs: Long = -1L
    private var autoSaveJob: Job? = null
    private var hasAttemptedExpiredUrlRefresh = false
    private var lastExpiredUrlRefreshElapsedMs: Long = 0L
    private var expiredUrlRefreshCount: Int = 0
    @Volatile
    private var smartAutoRetryCount: Int = 0
    private var lastSliderWriteMs: Long = 0L
    private var lastSliderTargetStep: Int = -1
    private var lastSeekTargetSec: Double? = null
    private var lastSeekElapsedMs: Long = 0L
    @Volatile
    private var isSeekRecoveryPending: Boolean = false
    @Volatile
    private var seekRecoveryTargetMs: Long? = null
    @Volatile
    private var seekRecoveryStartedElapsedMs: Long = 0L
    @Volatile
    private var midSongBufferingStartedElapsedMs: Long = 0L
    @Volatile
    private var pendingRestoredPositionMs: Long = 0L
    @Volatile
    private var restoredSessionWasPlaying: Boolean = false
    @Volatile
    private var isResolvingEndlessQueue: Boolean = false
    @Volatile
    private var isAdvancingTrackOnEnd: Boolean = false
    @Volatile
    private var hasCurrentTrackReachedPlayable: Boolean = false
    @Volatile
    private var isPreparingResolvedStream: Boolean = false
    @Volatile
    private var isErrorRecoveryInFlight: Boolean = false
    @Volatile
    private var suppressNextExternalSeekCallback: Boolean = false
    @Volatile
    private var consecutiveAutoSkipCount: Int = 0
    @Volatile
    private var userPausedPlayback: Boolean = false
    @Volatile
    private var expectingAutoPlay: Boolean = false
    @Volatile
    private var autoPlayRecoveryAttempts: Int = 0
    @Volatile
    private var prequeuedNextTrack: QueueTrack? = null
    @Volatile
    private var prequeuedNextStreamData: MusicStreamResponse? = null
    @Volatile
    private var prequeuedNextStreamIdx: Int = 0
    @Volatile
    private var prequeuedNextIsOffline: Boolean = false
    @Volatile
    private var prequeuedNextShuffleIdx: Int? = null
    @Volatile
    private var prequeuedNextResolvedElapsedMs: Long = 0L
    @Volatile
    private var lastAutoPrequeueMaintenanceElapsedMs: Long = 0L
    @Volatile
    private var isAppInForeground: Boolean = true
    @Volatile
    private var lastSlowNetworkObservedElapsedMs: Long = 0L
    @Volatile
    private var lastKeepAliveObservedTrackId: String? = null
    @Volatile
    private var lastKeepAliveObservedPositionMs: Long = -1L
    @Volatile
    private var consecutiveKeepAliveStallTicks: Int = 0

    fun setAppForegroundState(inForeground: Boolean) {
        if (isAppInForeground == inForeground) return
        isAppInForeground = inForeground
        if (positionTickerJob?.isActive == true) {
            stopPositionTicker()
            if (inForeground) {
                syncPlaybackStateFromController()
            }
            startPositionTicker()
        }
    }

    internal fun markSlowNetworkObserved(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        lastSlowNetworkObservedElapsedMs = nowElapsedMs
    }

    private fun isConstrainedBandwidthNow(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (networkMonitor?.isSlowOrConstrainedNetwork() == true) return true
        val lastSlow = lastSlowNetworkObservedElapsedMs
        return lastSlow > 0L && (nowElapsedMs - lastSlow) in 0L..SLOW_NETWORK_OBSERVATION_WINDOW_MS
    }

    private fun playerBufferedAheadMs(): Long {
        val inspect = rawPlayer() ?: return 0L
        val posMs = max(0L, inspect.currentPosition)
        val bufMs = max(0L, inspect.bufferedPosition)
        return (bufMs - posMs).coerceAtLeast(0L)
    }

    internal fun canAttemptExpiredUrlRefresh(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (!hasAttemptedExpiredUrlRefresh) return true
        if (expiredUrlRefreshCount >= MAX_EXPIRED_URL_REFRESHES_PER_TRACK) return false
        return nowElapsedMs - lastExpiredUrlRefreshElapsedMs >= EXPIRED_URL_REFRESH_COOLDOWN_MS
    }

    internal fun markExpiredUrlRefreshAttempted(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        hasAttemptedExpiredUrlRefresh = true
        lastExpiredUrlRefreshElapsedMs = nowElapsedMs
        expiredUrlRefreshCount += 1
    }

    private fun resetExpiredUrlRefreshState() {
        hasAttemptedExpiredUrlRefresh = false
        lastExpiredUrlRefreshElapsedMs = 0L
        expiredUrlRefreshCount = 0
        smartAutoRetryCount = 0
    }

    internal fun shouldSmartRetryOrAdvance(isOnline: Boolean, isOfflineTrack: Boolean): SmartRecoveryAction {
        if (!isOnline || isOfflineTrack) return SmartRecoveryAction.SHOW_ERROR
        if (smartAutoRetryCount < MAX_SMART_AUTO_RETRIES) return SmartRecoveryAction.AUTO_RETRY_ONCE
        val st = _state.value
        val hasAnotherTrack = st.queue.size > 1 &&
            (st.repeatMode == RepeatMode.ALL || st.currentTrackIndex < st.queue.lastIndex || st.shuffleEnabled)
        return if (hasAnotherTrack) SmartRecoveryAction.SKIP_TO_NEXT else SmartRecoveryAction.SHOW_ERROR
    }

    internal enum class SmartRecoveryAction {
        AUTO_RETRY_ONCE,
        SKIP_TO_NEXT,
        SHOW_ERROR
    }

    private fun clearSeekRecoveryPending() {
        isSeekRecoveryPending = false
        seekRecoveryTargetMs = null
        seekRecoveryStartedElapsedMs = 0L
        midSongBufferingStartedElapsedMs = 0L
    }

    internal fun shouldCancelWatchdogOnSync(
        actualPlaying: Boolean,
        playbackState: Int,
        playWhenReady: Boolean,
        rawPosMs: Long,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        if (actualPlaying) {
            if (!isSeekRecoveryPending) return true
            val targetMs = seekRecoveryTargetMs
            val nearTarget = targetMs == null || abs(rawPosMs - targetMs) <= 2_500L
            return nearTarget || (nowElapsedMs - seekRecoveryStartedElapsedMs >= 1_500L)
        }
        if (playbackState == Player.STATE_READY) {
            return !playWhenReady || !isSeekRecoveryPending
        }
        return false
    }
    private var lastSessionPersistElapsedMs: Long = 0L
    private var trackChangeSequenceCounter: Long = 0L
    private var volumeReceiverRegistered = false
    private var volumeObserverRegistered = false

    private val volumeBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val streamType = intent?.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_MUSIC)
                ?: AudioManager.STREAM_MUSIC
            if (streamType == AudioManager.STREAM_MUSIC ||
                intent?.action == ACTION_STREAM_MUTE_CHANGED
            ) {
                syncDeviceVolume(force = false)
            }
        }
    }

    private val volumeSettingsObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            val path = uri?.toString()
            if (path != null && !path.contains("volume", ignoreCase = true)) return
            syncDeviceVolume(force = false)
        }
    }

    private val playerListener = object : Player.Listener {
        private fun isEventForCurrentTrack(): Boolean {
            val activeId = _state.value.activeTrack?.videoId ?: return false
            val mediaId = currentPlayer()?.currentMediaItem?.mediaId
            if (mediaId.isNullOrEmpty()) return true
            return mediaId == activeId
        }

        private fun tryRecoverPrequeuedTrackEvent(mediaId: String?): Boolean {
            if (mediaId.isNullOrEmpty() || userPausedPlayback || isListenTogetherGuest || _state.value.streamLoading) return false
            val prequeued = prequeuedNextTrack
            if (prequeued != null && mediaId == prequeued.videoId) {
                val recovered = handleAutoTransitionToPrequeuedTrack(
                    MediaItem.Builder().setMediaId(mediaId).build()
                )
                if (recovered) return true
            }
            val queue = _state.value.queue
            val matchedIdx = queue.indexOfFirst { it.videoId == mediaId }
            if (matchedIdx in queue.indices && mediaId != _state.value.activeTrack?.videoId) {
                loadAndPlayTrack(
                    track = queue[matchedIdx],
                    nextQueue = queue,
                    indexInQueue = matchedIdx,
                    transitionDirection = 1,
                    preserveParentSource = true
                )
                return true
            }
            return false
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem != null &&
                reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
                (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
                    !userPausedPlayback)
            ) {
                if (handleAutoTransitionToPrequeuedTrack(mediaItem)) {
                    return
                }
                val activeId = _state.value.activeTrack?.videoId
                if (!userPausedPlayback &&
                    !isListenTogetherGuest &&
                    !_state.value.streamLoading &&
                    mediaItem.mediaId.isNotEmpty() &&
                    activeId != null &&
                    mediaItem.mediaId != activeId
                ) {
                    val queue = _state.value.queue
                    val matchedIdx = queue.indexOfFirst { it.videoId == mediaItem.mediaId }
                    if (matchedIdx in queue.indices) {
                        loadAndPlayTrack(
                            track = queue[matchedIdx],
                            nextQueue = queue,
                            indexInQueue = matchedIdx,
                            transitionDirection = 1,
                            preserveParentSource = true
                        )
                        return
                    }
                    if (canAutoSkipToNextTrack()) {
                        playNextTrack(fromAutoEnd = true)
                        return
                    }
                }
            }
            if (!isEventForCurrentTrack()) return
            syncPlaybackStateFromController()
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (!isEventForCurrentTrack()) {
                if (!userPausedPlayback &&
                    !isListenTogetherGuest &&
                    !_state.value.streamLoading &&
                    events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_PLAYBACK_STATE_CHANGED
                    )
                ) {
                    val mediaId = currentPlayer()?.currentMediaItem?.mediaId
                    if (!tryRecoverPrequeuedTrackEvent(mediaId)) {
                        syncPlaybackStateFromController()
                    }
                }
                return
            }
            if (events.containsAny(
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_IS_LOADING_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_MEDIA_ITEM_TRANSITION
                )
            ) {
                syncPlaybackStateFromController()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (!isEventForCurrentTrack() || _state.value.streamLoading) return
            val posSec = max(0L, newPosition.positionMs) / 1000.0
            val wasSeek = reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            val player = currentPlayer()
            val inspect = rawPlayer(player) ?: player
            val playbackState = inspect?.playbackState ?: Player.STATE_IDLE
            val isPlaying = inspect?.isPlaying == true
            val playWhenReady = inspect?.playWhenReady == true
            if (wasSeek) {
                if (lastSeekTargetSec == null && playbackState == Player.STATE_BUFFERING) {
                    lastSeekTargetSec = posSec
                    lastSeekElapsedMs = SystemClock.elapsedRealtime()
                }
                if (inspect == null || !playWhenReady || (playbackState == Player.STATE_READY && isPlaying)) {
                    clearSeekRecoveryPending()
                }
            }
            val effectivePosSec = if (playbackState == Player.STATE_BUFFERING) {
                lastSeekTargetSec ?: _progressState.value.currentTimeSec
            } else {
                resolveEffectivePositionSec(
                    rawPosSec = posSec,
                    playbackState = playbackState,
                    isPlaying = isPlaying,
                    playWhenReady = playWhenReady
                )
            }
            _progressState.update { it.copy(currentTimeSec = effectivePosSec) }
            if (wasSeek) {
                persistPlaybackSession(commitImmediately = false)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!isEventForCurrentTrack()) {
                val mediaId = currentPlayer()?.currentMediaItem?.mediaId
                if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                    val recovered = tryRecoverPrequeuedTrackEvent(mediaId)
                    if (!recovered &&
                        playbackState == Player.STATE_ENDED &&
                        !userPausedPlayback &&
                        !isListenTogetherGuest &&
                        !_state.value.streamLoading &&
                        shouldAutoAdvanceOnTrackEnd()
                    ) {
                        handleTrackEnded()
                    }
                }
                return
            }
            val player = currentPlayer()
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    val st = _state.value
                    val activeTrack = st.activeTrack
                    if (activeTrack != null &&
                        !st.streamLoading &&
                        !st.isPlayingOffline &&
                        player?.playWhenReady == true
                    ) {
                        if (hasCurrentTrackReachedPlayable &&
                            !userPausedPlayback &&
                            seekRecoveryTargetMs == null &&
                            midSongBufferingStartedElapsedMs == 0L
                        ) {
                            midSongBufferingStartedElapsedMs = SystemClock.elapsedRealtime()
                        }
                        fullTrackCacheJob?.cancel()
                        cachedFullTrackKey = null
                        MediaCacheProvider.abortActiveCacheWritersForKey(activeTrackCachedKey, activeTrack.videoId)
                        if (bufferingWatchdogJob?.isActive != true) {
                            val targetMs = seekRecoveryTargetMs ?: max(0L, player.currentPosition)
                            startSeekBufferingWatchdog(activeTrack, targetMs, playbackSessionCounter.get())
                        }
                    }
                }
                Player.STATE_READY -> {
                    isAdvancingTrackOnEnd = false
                    val inspectPlayer = rawPlayer(player)
                    if (inspectPlayer != null &&
                        !inspectPlayer.isPlaying &&
                        shouldRecoverAutoPlay(
                            expectingAutoPlay = expectingAutoPlay,
                            userPausedPlayback = userPausedPlayback,
                            playbackState = Player.STATE_READY,
                            isPlaying = inspectPlayer.isPlaying,
                            playWhenReady = inspectPlayer.playWhenReady,
                            playbackSuppressionReason = inspectPlayer.playbackSuppressionReason,
                            recoveryAttempts = autoPlayRecoveryAttempts
                        )
                    ) {
                        attemptAutoPlayRecovery("stateReadyUnstarted")
                    }
                    if (inspectPlayer == null || !inspectPlayer.playWhenReady || inspectPlayer.isPlaying || !isSeekRecoveryPending) {
                        isPreparingResolvedStream = false
                        midSongBufferingStartedElapsedMs = 0L
                        clearSeekRecoveryPending()
                        bufferingWatchdogJob?.cancel()
                    }
                    if (!userPausedPlayback && (inspectPlayer == null || inspectPlayer.playWhenReady)) {
                        ensureNextTrackPrequeuedIfMissing()
                        val stReady = _state.value
                        val readyTrack = activeTrackCachedItem ?: stReady.activeTrack
                        val readyOption = activeTrackCachedOption
                        val readyKey = activeTrackCachedKey
                        if (!stReady.isPlayingOffline &&
                            !stReady.isActiveTrackCached &&
                            readyTrack != null &&
                            readyOption != null &&
                            !readyKey.isNullOrBlank() &&
                            readyTrack.videoId == stReady.activeTrack?.videoId &&
                            fullTrackCacheJob?.isActive != true
                        ) {
                            scheduleActiveTrackFullCache(readyTrack, readyOption, readyKey, playbackSessionCounter.get())
                        }
                    }
                }
                Player.STATE_ENDED -> {
                    if (_state.value.streamLoading || (rawPlayer(player)?.mediaItemCount ?: 0) == 0) return
                    val autoAdvancePending = shouldAutoAdvanceOnTrackEnd()
                    isAdvancingTrackOnEnd = autoAdvancePending
                    isPreparingResolvedStream = false
                    expectingAutoPlay = autoAdvancePending
                    clearSeekRecoveryPending()
                    bufferingWatchdogJob?.cancel()
                    lastSeekTargetSec = null
                    lastListenTickElapsedMs = 0L
                    maybeTriggerAutoSaveForActiveTrack(forceListened = true)
                    _state.update { it.copy(isPlaying = false, isBuffering = autoAdvancePending) }
                    stopPositionTicker()
                    handleTrackEnded()
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!isEventForCurrentTrack()) return
            if (!playWhenReady &&
                (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
            ) {
                // System requested an audio halt (headphone disconnect or permanent focus loss to another app).
                // Sync paused state immediately so keep-alive loops or auto-recovery never blast audio unexpectedly.
                userPausedPlayback = true
                expectingAutoPlay = false
                pausedForNetworkDrop = false
                isAdvancingTrackOnEnd = false
                autoPlayRecoveryJob?.cancel()
                offlineReconnectJob?.cancel()
                bufferingWatchdogJob?.cancel()
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
                stopPositionTicker()
                persistPlaybackSession(commitImmediately = false)
                SdMusicPlaybackService.refreshNotification()
                emitHostSync(
                    action = ListenTogetherSyncAction.PAUSE,
                    playingOverride = false,
                    positionMsOverride = currentPlaybackPositionMs()
                )
                return
            }
            if (!playWhenReady &&
                !userPausedPlayback &&
                !isListenTogetherGuest &&
                reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
            ) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                    shouldAutoAdvanceOnTrackEnd() &&
                    !isResolvingEndlessQueue &&
                    !_state.value.streamLoading &&
                    !isAdvancingTrackOnEnd
                ) {
                    isAdvancingTrackOnEnd = true
                    expectingAutoPlay = true
                    handleTrackEnded()
                } else if (expectingAutoPlay ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE
                ) {
                    expectingAutoPlay = true
                    attemptAutoPlayRecovery("playWhenReadyChanged_$reason")
                }
            }
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            if (!isEventForCurrentTrack()) return
            if (playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                !userPausedPlayback &&
                !isListenTogetherGuest
            ) {
                val player = currentPlayer()
                val inspectPlayer = rawPlayer(player) ?: player ?: return
                val st = _state.value
                when (inspectPlayer.playbackState) {
                    Player.STATE_READY -> {
                        if (!inspectPlayer.isPlaying &&
                            (expectingAutoPlay || hasCurrentTrackReachedPlayable || inspectPlayer.playWhenReady)
                        ) {
                            expectingAutoPlay = true
                            attemptAutoPlayRecovery("suppressionCleared")
                        }
                    }
                    Player.STATE_BUFFERING -> {
                        if (!st.streamLoading && st.activeTrack != null && (expectingAutoPlay || hasCurrentTrackReachedPlayable || inspectPlayer.playWhenReady)) {
                            expectingAutoPlay = true
                            if (!inspectPlayer.playWhenReady) {
                                playPlayerInternally(player, setPlayWhenReady = true)
                            }
                            if (!st.isPlayingOffline && bufferingWatchdogJob?.isActive != true) {
                                startSeekBufferingWatchdog(
                                    st.activeTrack,
                                    max(0L, inspectPlayer.currentPosition),
                                    playbackSessionCounter.get()
                                )
                            }
                        }
                    }
                    Player.STATE_ENDED -> {
                        if (!isResolvingEndlessQueue &&
                            !st.streamLoading &&
                            !isAdvancingTrackOnEnd &&
                            shouldAutoAdvanceOnTrackEnd()
                        ) {
                            isAdvancingTrackOnEnd = true
                            expectingAutoPlay = true
                            handleTrackEnded()
                        }
                    }
                    Player.STATE_IDLE -> {
                        if (!st.streamLoading &&
                            st.activeTrack != null &&
                            (expectingAutoPlay || hasCurrentTrackReachedPlayable)
                        ) {
                            expectingAutoPlay = true
                            retryCurrentTrack()
                        }
                    }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val activeId = _state.value.activeTrack?.videoId
            val currentMediaId = currentPlayer()?.currentMediaItem?.mediaId
            if (!isEventForCurrentTrack()) {
                if (!tryRecoverPrequeuedTrackEvent(currentMediaId)) {
                    return
                }
            }
            if (_state.value.streamLoading) {
                val isPreparingActive = isPreparingResolvedStream &&
                    activeId != null &&
                    currentMediaId == activeId
                if (!isPreparingActive) {
                    isErrorRecoveryInFlight = false
                    return
                }
            }
            isErrorRecoveryInFlight = true
            bufferingWatchdogJob?.cancel()
            val activeTrack = _state.value.activeTrack
            val isOnline = networkMonitor?.checkCurrentConnectivity() ?: true

            val streams = _state.value.streamData?.streams.orEmpty()
            val hasUntriedAudioFallback = isOnline && streams.indices.any { idx ->
                idx !in attemptedFallbackStreamIndices &&
                    !streams[idx].mimeType.startsWith("video/", ignoreCase = true)
            }
            if (_state.value.isMediaTypeVideo && !hasUntriedAudioFallback) {
                Log.w("SdMusicVideo", "Video playback/codec error encountered; continuing recovery/fallback", error)
                _state.update { it.copy(videoPlaybackError = true) }
            }
            val httpCode = ErrorMapper.findHttpStatusCode(error)
            val currentStreamData = _state.value.streamData
            val failedOption = streams.getOrNull(_state.value.selectedStreamIdx)

            if (failedOption != null) {
                failedStreamUrls.add(failedOption.url)
                if (httpCode == 403 || httpCode == 410 || ErrorMapper.isTimeoutCause(error)) {
                    Log.w(
                        "SdMusicStream",
                        "Playback error HTTP ${httpCode ?: "timeout"} videoId=${activeTrack?.videoId} source=${failedOption.source}; attempting smart recovery"
                    )
                    if (!hasUntriedDistinctHostForSource(streams, failedOption.source)) {
                        failedStreamSources.add(failedOption.source)
                    }
                }
            }

            val isCorruptStreamError = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
            if (isCorruptStreamError && activeTrack != null && !_state.value.isPlayingOffline) {
                repository.evictDiskAudioCache(activeTrack.videoId, activeTrackCachedKey)
            }

            // First try any untried stream option immediately (prioritizing a different working source such as Saavn)
            val nextFallbackIdx = if (isOnline) {
                pickNextFallbackStreamIndex(
                    streams = streams,
                    currentIdx = _state.value.selectedStreamIdx
                )
            } else null

            if (nextFallbackIdx != null && currentStreamData != null && activeTrack != null) {
                attemptedFallbackStreamIndices.add(nextFallbackIdx)
                val seekFloorMs = ((lastSeekTargetSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
                val resumePosMs = max(currentPlayer()?.currentPosition?.coerceAtLeast(0L) ?: 0L, seekFloorMs)
                playResolvedStreamOption(
                    track = activeTrack,
                    streamData = currentStreamData,
                    streamIdx = nextFallbackIdx,
                    startPositionMs = resumePosMs
                )
                return
            }

            // Smart retry once (evicting cache and excluding failed URLs/sources), then auto-skip to next song.
            val isRecoverableStreamFailure = httpCode != null ||
                ErrorMapper.isTimeoutCause(error) ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                hasCurrentTrackReachedPlayable ||
                _state.value.isPlayableReady
            if (activeTrack != null && !_state.value.isPlayingOffline && isRecoverableStreamFailure && isOnline) {
                val recoveryAction = shouldSmartRetryOrAdvance(isOnline = isOnline, isOfflineTrack = false)
                if (recoveryAction == SmartRecoveryAction.AUTO_RETRY_ONCE && canAttemptExpiredUrlRefresh()) {
                    smartAutoRetryCount += 1
                    markExpiredUrlRefreshAttempted()
                    repository.evictStreamCache(activeTrack.videoId)
                    repository.evictDiskAudioCache(activeTrack.videoId, activeTrackCachedKey)
                    val excludedUrlsSnapshot = failedStreamUrls.toSet()
                    val excludedSourcesSnapshot = failedStreamSources.toSet()
                    val seekFloorMs = ((lastSeekTargetSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
                    val resumePosMs = max(currentPlayer()?.currentPosition?.coerceAtLeast(0L) ?: 0L, seekFloorMs)
                    val sessionId = playbackSessionCounter.get()
                    _state.update { it.copy(streamLoading = true, isBuffering = true, playbackError = null) }
                    scope.launch {
                        try {
                            val fresh = withTimeoutOrNull(18_000L) {
                                repository.getAudioStreams(
                                    videoId = activeTrack.videoId,
                                    hintTitle = activeTrack.title,
                                    hintArtist = activeTrack.artist,
                                    bypassCache = true,
                                    hintDurationSec = activeTrack.durationSeconds,
                                    excludeUrls = excludedUrlsSnapshot,
                                    excludeSources = excludedSourcesSnapshot,
                                    preferAlternateClientOrder = true
                                )
                            }
                            if (sessionId != playbackSessionCounter.get()) return@launch
                            if (fresh != null && fresh.streams.isNotEmpty()) {
                                attemptedFallbackStreamIndices.clear()
                                val preferredStreams = fresh.streams
                                val chosenIdx = preferredStreams.indices
                                    .firstOrNull {
                                        preferredStreams[it].url !in excludedUrlsSnapshot &&
                                            preferredStreams[it].source !in excludedSourcesSnapshot
                                    }
                                    ?: preferredStreams.indices.firstOrNull { preferredStreams[it].url !in excludedUrlsSnapshot }
                                    ?: 0
                                attemptedFallbackStreamIndices.add(chosenIdx)
                                _state.update {
                                    it.copy(
                                        streamData = fresh,
                                        selectedStreamIdx = chosenIdx,
                                        streamLoading = false
                                    )
                                }
                                playResolvedStreamOption(activeTrack, fresh, chosenIdx, resumePosMs)
                                return@launch
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Fall through to auto-advance or error below
                        }
                        if (sessionId == playbackSessionCounter.get()) {
                            val failedTrackId = activeTrack.videoId
                            val mapped = ErrorMapper.mapPlaybackException(error, isOnline = isOnline)
                            if (shouldHideTrackForPlaybackError(error, isOnline)) {
                                onTrackFailed?.invoke(activeTrack, mapped, failedOption?.url)
                                if (_state.value.activeTrack?.videoId != failedTrackId) {
                                    isErrorRecoveryInFlight = false
                                    return@launch
                                }
                            }
                            if (shouldSmartRetryOrAdvance(isOnline = isOnline, isOfflineTrack = false) == SmartRecoveryAction.SKIP_TO_NEXT &&
                                canAutoSkipToNextTrack()
                            ) {
                                consecutiveAutoSkipCount += 1
                                playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                            } else {
                                isErrorRecoveryInFlight = false
                                isPreparingResolvedStream = false
                                _state.update {
                                    it.copy(
                                        streamLoading = false,
                                        isPlaying = false,
                                        isBuffering = false,
                                        playbackError = mapped
                                    )
                                }
                                if (!userPausedPlayback && !isListenTogetherGuest && (!isOnline || mapped.recoverable)) {
                                    scheduleOfflineReconnectCheck(
                                        activeTrack.videoId,
                                        sessionId,
                                        allowOnlineRetry = isOnline && mapped.recoverable
                                    )
                                }
                                SdMusicPlaybackService.refreshNotification()
                            }
                        }
                    }
                    return
                }
                if (recoveryAction == SmartRecoveryAction.SKIP_TO_NEXT) {
                    val failedTrackId = activeTrack.videoId
                    val mapped = ErrorMapper.mapPlaybackException(error, isOnline = isOnline)
                    if (shouldHideTrackForPlaybackError(error, isOnline)) {
                        onTrackFailed?.invoke(activeTrack, mapped, failedOption?.url)
                        if (_state.value.activeTrack?.videoId != failedTrackId) {
                            isErrorRecoveryInFlight = false
                            return
                        }
                    }
                    if (canAutoSkipToNextTrack()) {
                        consecutiveAutoSkipCount += 1
                        playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                        return
                    }
                }
            }

            val mapped = ErrorMapper.mapPlaybackException(error, isOnline = isOnline)
            if (activeTrack != null && shouldHideTrackForPlaybackError(error, isOnline)) {
                onTrackFailed?.invoke(activeTrack, mapped, failedOption?.url)
                if (_state.value.activeTrack?.videoId != activeTrack.videoId) {
                    isErrorRecoveryInFlight = false
                    return
                }
            }
            isErrorRecoveryInFlight = false
            isPreparingResolvedStream = false
            if (activeTrack != null && !_state.value.isPlayingOffline && !userPausedPlayback && !isListenTogetherGuest &&
                (!isOnline || mapped.recoverable)
            ) {
                val sessionId = playbackSessionCounter.get()
                if (!isOnline) {
                    pausedForNetworkDrop = true
                }
                scheduleOfflineReconnectCheck(
                    activeTrack.videoId,
                    sessionId,
                    allowOnlineRetry = isOnline && mapped.recoverable
                )
            }
            _state.update {
                it.copy(
                    streamLoading = false,
                    isPlaying = false,
                    isBuffering = false,
                    playbackError = mapped
                )
            }
            SdMusicPlaybackService.refreshNotification()
        }
    }

    private fun shouldHideTrackForException(err: Throwable, isOnline: Boolean): Boolean {
        if (!isOnline) return false
        if (ErrorMapper.isNetworkCause(err)) return false
        if (ErrorMapper.isTimeoutCause(err)) return false
        val httpCode = ErrorMapper.findHttpStatusCode(err)
        if (httpCode != null) {
            return httpCode == 404
        }
        return err is AppException.UnavailableContentException
    }

    internal fun shouldHideTrackForPlaybackError(error: PlaybackException, isOnline: Boolean): Boolean {
        if (!isOnline || _state.value.isPlayingOffline) return false
        // Never auto-hide a track that already played cleanly (e.g. failure triggered after user seeks)
        if (_state.value.isPlayableReady || hasCurrentTrackReachedPlayable) return false
        if (ErrorMapper.isNetworkCause(error) || ErrorMapper.isTimeoutCause(error)) return false
        if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        ) {
            return false
        }
        // Only permanent HTTP 404 Not Found should permanently hide a track; 403/410/416/429/5xx are recoverable
        val httpCode = ErrorMapper.findHttpStatusCode(error)
        return httpCode == 404
    }

    private fun isAdaptiveManifestStream(opt: MusicAudioStreamOption): Boolean {
        val lowerMime = opt.mimeType.lowercase()
        val lowerUrl = opt.url.lowercase()
        return lowerMime.contains("mpegurl") ||
            lowerMime.contains("dash+xml") ||
            lowerUrl.contains(".m3u8") ||
            lowerUrl.contains(".mpd") ||
            lowerUrl.contains(".ism")
    }

    private fun streamHostKey(rawUrl: String): String {
        val parsed = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return ""
        val host = parsed.host?.lowercase().orEmpty()
        if (host.isEmpty()) return ""
        val isProxy = parsed.encodedPath?.endsWith("/api/proxy", ignoreCase = true) == true
        return if (isProxy) "$host/proxy" else host
    }

    private fun hasUntriedDistinctHostForSource(
        streams: List<MusicAudioStreamOption>,
        source: StreamSourceType
    ): Boolean {
        val failedHosts = (
            attemptedFallbackStreamIndices.mapNotNull { streams.getOrNull(it)?.url?.let(::streamHostKey) } +
                failedStreamUrls.map(::streamHostKey)
            ).filter { it.isNotEmpty() }.toSet()
        return streams.indices.any { idx ->
            idx !in attemptedFallbackStreamIndices &&
                streams[idx].source == source &&
                streams[idx].url !in failedStreamUrls &&
                streamHostKey(streams[idx].url).let { it.isNotEmpty() && it !in failedHosts }
        }
    }

    internal fun pickNextFallbackStreamIndex(
        streams: List<MusicAudioStreamOption>,
        currentIdx: Int = _state.value.selectedStreamIdx
    ): Int? {
        if (streams.isEmpty()) return null
        val untriedDifferentSource = streams.indices.firstOrNull { idx ->
            idx != currentIdx &&
                idx !in attemptedFallbackStreamIndices &&
                streams[idx].source !in failedStreamSources &&
                streams[idx].url !in failedStreamUrls
        }
        if (untriedDifferentSource != null) return untriedDifferentSource

        val triedHostKeys = (
            attemptedFallbackStreamIndices.mapNotNull { streams.getOrNull(it)?.url?.let(::streamHostKey) } +
                failedStreamUrls.map(::streamHostKey) +
                listOfNotNull(streams.getOrNull(currentIdx)?.url?.let(::streamHostKey))
            ).filter { it.isNotEmpty() }.toSet()

        val untriedDistinctHost = streams.indices.firstOrNull { idx ->
            idx != currentIdx &&
                idx !in attemptedFallbackStreamIndices &&
                streams[idx].url !in failedStreamUrls &&
                streamHostKey(streams[idx].url).let { it.isNotEmpty() && it !in triedHostKeys }
        }
        if (untriedDistinctHost != null) return untriedDistinctHost

        // Always try untried adaptive manifests (HLS/DASH) or distinct containers before smart retry
        val untriedManifest = streams.indices.firstOrNull { idx ->
            idx != currentIdx &&
                idx !in attemptedFallbackStreamIndices &&
                streams[idx].url !in failedStreamUrls &&
                isAdaptiveManifestStream(streams[idx])
        }
        if (untriedManifest != null) return untriedManifest

        val currentMime = streams.getOrNull(currentIdx)?.mimeType?.substringBefore(';')?.lowercase()
        val untriedDifferentContainer = if (!currentMime.isNullOrBlank()) {
            streams.indices.firstOrNull { idx ->
                idx != currentIdx &&
                    idx !in attemptedFallbackStreamIndices &&
                    streams[idx].url !in failedStreamUrls &&
                    !streams[idx].mimeType.substringBefore(';').equals(currentMime, ignoreCase = true)
            }
        } else {
            null
        }
        if (untriedDifferentContainer != null) return untriedDifferentContainer

        // Avoid burning 30-90s retrying 5 nearly identical bitrates from the same blocked/stalled batch
        if (canAttemptExpiredUrlRefresh() && attemptedFallbackStreamIndices.size >= 2) {
            return null
        }

        return streams.indices.firstOrNull {
            it != currentIdx &&
                it !in attemptedFallbackStreamIndices &&
                streams[it].url !in failedStreamUrls
        }
    }

    init {
        syncDeviceVolume(force = true)
        registerDeviceVolumeObservers()
        restorePlaybackOrderPreference()
        restoreLastPlaybackSession()
        observeServicePlayer()
        observeNetworkReconnect()
        connectToMediaService()
    }

    private fun restorePlaybackOrderPreference() {
        val (savedRepeat, savedShuffle) = sessionStore?.loadPlaybackOrder() ?: return
        _state.update { it.copy(repeatMode = savedRepeat, shuffleEnabled = savedShuffle) }
    }

    internal fun shouldAutoResumeOnReconnect(
        wasOnline: Boolean,
        isNowOnline: Boolean,
        isPlayingOffline: Boolean
    ): Boolean {
        return isNowOnline && pausedForNetworkDrop && !isPlayingOffline && (!wasOnline || _state.value.playbackError != null)
    }

    private fun attemptAutoPlayRecovery(reason: String) {
        if (userPausedPlayback || !expectingAutoPlay) return
        if (autoPlayRecoveryAttempts >= MAX_AUTO_PLAY_RECOVERY_ATTEMPTS) {
            val inspect = rawPlayer()
            if (inspect != null &&
                inspect.playbackState == Player.STATE_READY &&
                !inspect.isPlaying &&
                inspect.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
            ) {
                expectingAutoPlay = false
                SdMusicPlaybackService.refreshNotification()
            }
            return
        }
        val sessionId = playbackSessionCounter.get()
        val trackId = _state.value.activeTrack?.videoId ?: return
        autoPlayRecoveryAttempts += 1
        autoPlayRecoveryJob?.cancel()
        autoPlayRecoveryJob = scope.launch {
            delay(350L)
            if (!isActive || sessionId != playbackSessionCounter.get()) return@launch
            if (userPausedPlayback || !expectingAutoPlay || _state.value.activeTrack?.videoId != trackId) return@launch
            val player = currentPlayer() ?: return@launch
            val inspect = rawPlayer(player) ?: player
            if (inspect.isPlaying) {
                expectingAutoPlay = false
                autoPlayRecoveryAttempts = 0
                return@launch
            }
            if (inspect.playbackState == Player.STATE_READY || inspect.playbackState == Player.STATE_BUFFERING) {
                player.volume = 1f
                playPlayerInternally(player, setPlayWhenReady = true)
            } else if (inspect.playbackState == Player.STATE_ENDED && shouldAutoAdvanceOnTrackEnd()) {
                handleTrackEnded()
            }
        }
    }

    override fun onKeepAliveTick() {
        val st = _state.value
        val activeTrack = st.activeTrack
        if (activeTrack == null || userPausedPlayback || isListenTogetherGuest || st.streamLoading) return
        syncPlaybackStateFromController()
        val player = currentPlayer() ?: run {
            connectToMediaService()
            return
        }
        val inspect = rawPlayer(player) ?: player
        if (inspect.isPlaying) {
            val posMs = max(0L, inspect.currentPosition)
            if (lastKeepAliveObservedTrackId == activeTrack.videoId &&
                posMs == lastKeepAliveObservedPositionMs &&
                !st.isPlayingOffline &&
                !isSeekRecoveryPending &&
                !st.isBuffering &&
                playerBufferedAheadMs() <= 512L &&
                (networkMonitor?.checkCurrentConnectivity() ?: true)
            ) {
                consecutiveKeepAliveStallTicks += 1
                if (consecutiveKeepAliveStallTicks >= 2) {
                    consecutiveKeepAliveStallTicks = 0
                    retryCurrentTrack()
                }
            } else {
                lastKeepAliveObservedTrackId = activeTrack.videoId
                lastKeepAliveObservedPositionMs = posMs
                consecutiveKeepAliveStallTicks = 0
            }
            if (SystemClock.elapsedRealtime() - lastSessionPersistElapsedMs >= SESSION_PERSIST_INTERVAL_MS) {
                persistPlaybackSession(commitImmediately = false)
            }
            return
        }
        consecutiveKeepAliveStallTicks = 0
        when (inspect.playbackState) {
            Player.STATE_ENDED -> {
                if (!isResolvingEndlessQueue && !_state.value.streamLoading && shouldAutoAdvanceOnTrackEnd()) {
                    handleTrackEnded()
                }
            }
            Player.STATE_READY -> {
                if (expectingAutoPlay && inspect.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                    player.volume = 1f
                    playPlayerInternally(player, setPlayWhenReady = true)
                }
            }
            Player.STATE_BUFFERING -> {
                if (expectingAutoPlay || inspect.playWhenReady) {
                    if (!inspect.playWhenReady) {
                        playPlayerInternally(player, setPlayWhenReady = true)
                    }
                    if (!st.isPlayingOffline && bufferingWatchdogJob?.isActive != true) {
                        startSeekBufferingWatchdog(activeTrack, max(0L, inspect.currentPosition), playbackSessionCounter.get())
                    }
                }
            }
            Player.STATE_IDLE -> {
                if ((expectingAutoPlay || st.playbackError?.recoverable == true) && !st.streamLoading) {
                    val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                    if (onlineNow || st.isPlayingOffline || !resolveLocalAudioUri?.invoke(activeTrack.videoId).isNullOrBlank()) {
                        retryCurrentTrack()
                    } else {
                        pausedForNetworkDrop = true
                        if (offlineReconnectJob?.isActive != true) {
                            scheduleOfflineReconnectCheck(activeTrack.videoId, playbackSessionCounter.get(), allowOnlineRetry = false)
                        }
                    }
                }
            }
        }
    }

    private suspend fun hasLocallySavedNextTrack(): Boolean {
        val downloader = offlineDownloadManager
        val deviceResolver = resolveLocalAudioUri
        if (downloader == null && deviceResolver == null) return false
        val st = _state.value
        val q = st.queue
        if (q.size <= 1) return false
        val candidate = when {
            st.currentTrackIndex + 1 < q.size -> q[st.currentTrackIndex + 1]
            st.repeatMode == RepeatMode.ALL -> q[0]
            else -> return false
        }
        return withContext(Dispatchers.IO) {
            downloader?.getLocalAudioUri(candidate.videoId) != null ||
                downloader?.getLocalAudioFile(candidate.videoId) != null ||
                !deviceResolver?.invoke(candidate.videoId).isNullOrBlank()
        }
    }

    private fun scheduleOfflineReconnectCheck(
        videoId: String,
        sessionId: Int,
        allowOnlineRetry: Boolean = false
    ) {
        offlineReconnectJob?.cancel()
        offlineReconnectJob = scope.launch {
            for (waitMs in STREAM_RECOVERY_RETRY_DELAYS_MS) {
                delay(waitMs)
                if (!isActive || sessionId != playbackSessionCounter.get()) return@launch
                val st = _state.value
                if (st.activeTrack?.videoId != videoId ||
                    st.isPlayingOffline ||
                    st.streamLoading ||
                    userPausedPlayback ||
                    isListenTogetherGuest
                ) {
                    return@launch
                }
                if (rawPlayer()?.isPlaying == true) return@launch
                val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                if (onlineNow && (pausedForNetworkDrop || allowOnlineRetry)) {
                    pausedForNetworkDrop = false
                    retryCurrentTrack()
                    return@launch
                }
            }
            if (sessionId == playbackSessionCounter.get() &&
                !userPausedPlayback &&
                !isListenTogetherGuest &&
                _state.value.activeTrack?.videoId == videoId &&
                rawPlayer()?.isPlaying != true
            ) {
                val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                if (canAutoSkipToNextTrack() && (onlineNow || hasLocallySavedNextTrack())) {
                    pausedForNetworkDrop = false
                    consecutiveAutoSkipCount += 1
                    playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                } else if (!onlineNow && !_state.value.isPlayingOffline) {
                    // Keep reconnect armed indefinitely until ConnectivityManager notifies network return
                    pausedForNetworkDrop = true
                    if (_state.value.playbackError == null) {
                        _state.update {
                            it.copy(
                                isPlaying = false,
                                isBuffering = false,
                                playbackError = PlaybackError(
                                    code = PlaybackErrorCode.NETWORK,
                                    message = "No internet connection. Reconnect and tap Retry.",
                                    recoverable = true
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private fun observeNetworkReconnect() {
        val monitor = networkMonitor ?: return
        networkReconnectJob?.cancel()
        networkReconnectJob = scope.launch {
            launch {
                var wasOnline = monitor.isOnline.value
                monitor.isOnline.collect { nowOnline ->
                    val st = _state.value
                    if (shouldAutoResumeOnReconnect(wasOnline, nowOnline, st.isPlayingOffline) &&
                        st.activeTrack != null &&
                        !st.isPlaying &&
                        !st.streamLoading
                    ) {
                        pausedForNetworkDrop = false
                        retryCurrentTrack()
                    }
                    wasOnline = nowOnline
                }
            }
            launch {
                var lastEpoch = monitor.networkEpoch.value
                monitor.networkEpoch.collect { epoch ->
                    if (epoch <= lastEpoch) return@collect
                    lastEpoch = epoch
                    val st = _state.value
                    val inspect = rawPlayer()
                    val stalledBuffering = inspect != null &&
                        inspect.playbackState == Player.STATE_BUFFERING &&
                        inspect.playWhenReady &&
                        !inspect.isPlaying
                    if (!userPausedPlayback &&
                        !isListenTogetherGuest &&
                        st.activeTrack != null &&
                        !st.isPlayingOffline &&
                        !st.streamLoading &&
                        (pausedForNetworkDrop || stalledBuffering)
                    ) {
                        pausedForNetworkDrop = false
                        retryCurrentTrack()
                    }
                }
            }
        }
    }

    fun restoreLastPlaybackSessionIfNeeded() {
        val st = _state.value
        if (st.activeTrack == null && !st.streamLoading) {
            val livePlayer = currentPlayer()
            if (livePlayer == null || livePlayer.mediaItemCount == 0) {
                restoreLastPlaybackSession()
            }
        }
        if (_state.value.activeTrack != null && currentPlayer() == null) {
            connectToMediaService()
        }
    }

    private fun restoreLastPlaybackSession() {
        if (_state.value.activeTrack != null) return
        val livePlayer = currentPlayer()
        if (livePlayer != null && livePlayer.mediaItemCount > 0) return
        val saved = sessionStore?.load() ?: return
        if (isTrackHidden?.invoke(saved.activeTrack.videoId) == true) return

        val trackDurMs = max(
            (saved.activeTrack.durationSeconds ?: 0).toLong().coerceAtLeast(0L) * 1000L,
            parseDurationTextToMs(saved.activeTrack.duration)
        )
        val durMs = max(saved.durationMs, trackDurMs)
        val clampedPosMs = if (durMs > 0L) {
            saved.positionMs.coerceIn(0L, durMs)
        } else {
            saved.positionMs.coerceAtLeast(0L)
        }
        pendingRestoredPositionMs = clampedPosMs
        restoredSessionWasPlaying = saved.wasPlaying
        _progressState.value = PlaybackProgressState(
            currentTimeSec = clampedPosMs / 1000.0,
            durationSec = durMs / 1000.0,
            bufferedPercent = 0f
        )
        val (orderRepeat, orderShuffle) = sessionStore?.loadPlaybackOrder()
            ?: (saved.repeatMode to saved.shuffleEnabled)
        _state.update {
            it.copy(
                queue = saved.queue,
                currentTrackIndex = saved.currentTrackIndex,
                activeTrack = saved.activeTrack,
                shuffleEnabled = orderShuffle,
                repeatMode = orderRepeat,
                isPlaying = false,
                isBuffering = false,
                isPlayableReady = false,
                streamLoading = false,
                songLoading = false,
                metadataLoading = false,
                lyricsLoading = false,
                playbackError = null,
                trackTransitionDirection = 0,
                trackChangeSequence = ++trackChangeSequenceCounter,
                activeParentId = saved.activeParentId,
                activeParentTitle = saved.activeParentTitle
            )
        }
    }

    override fun persistPlaybackSession(commitImmediately: Boolean) {
        val store = sessionStore ?: return
        val st = _state.value
        val active = st.activeTrack ?: return
        if (!MusicApiClient.isValidVideoId(active.videoId)) return

        val player = currentPlayer()
        val playerMatchesActive = player != null &&
            player.currentMediaItem?.mediaId == active.videoId &&
            (player.playbackState != Player.STATE_IDLE || player.mediaItemCount > 0)

        val rawPosMs = when {
            player != null && playerMatchesActive -> max(0L, player.currentPosition)
            pendingRestoredPositionMs > 0L -> pendingRestoredPositionMs
            else -> (_progressState.value.currentTimeSec * 1000.0).toLong().coerceAtLeast(0L)
        }
        val playerDurMs = player?.takeIf { playerMatchesActive }?.duration
            ?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        val progressDurMs = (_progressState.value.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        val trackDurMs = (active.durationSeconds ?: 0).toLong().coerceAtLeast(0L) * 1000L
        val durMs = max(max(playerDurMs, progressDurMs), trackDurMs)
        val clampedPosMs = if (durMs > 0L) rawPosMs.coerceIn(0L, durMs) else rawPosMs

        lastSessionPersistElapsedMs = SystemClock.elapsedRealtime()
        store.save(
            session = PersistedPlaybackSession(
                queue = st.queue,
                currentTrackIndex = st.currentTrackIndex,
                activeTrack = active,
                positionMs = clampedPosMs,
                durationMs = durMs,
                shuffleEnabled = st.shuffleEnabled,
                repeatMode = st.repeatMode,
                savedAtMs = System.currentTimeMillis(),
                activeParentId = st.activeParentId,
                activeParentTitle = st.activeParentTitle,
                wasPlaying = !userPausedPlayback &&
                    !isListenTogetherGuest &&
                    (player?.playWhenReady == true || st.isPlaying || expectingAutoPlay)
            ),
            commitImmediately = commitImmediately
        )
    }

    private fun observeServicePlayer() {
        scope.launch {
            SdMusicPlaybackService.activePlayerFlow.collect { servicePlayer ->
                attachedDirectPlayer?.removeListener(playerListener)
                attachedDirectPlayer = servicePlayer
                if (servicePlayer != null) {
                    // Detach from IPC MediaController so listener events are never processed twice
                    mediaController?.removeListener(playerListener)
                    servicePlayer.addListener(playerListener)
                    _activePlayerFlow.value = servicePlayer
                    pendingPlaybackAction?.let { action ->
                        pendingPlaybackAction = null
                        action()
                    } ?: syncPlaybackStateFromController()
                } else {
                    val connectedController = mediaController?.takeIf { it.isConnected }
                    if (connectedController != null) {
                        connectedController.removeListener(playerListener)
                        connectedController.addListener(playerListener)
                    } else if (!userPausedPlayback && _state.value.activeTrack != null) {
                        controllerReconnectJob?.cancel()
                        controllerReconnectJob = scope.launch {
                            delay(1_200L)
                            if (isActive &&
                                !userPausedPlayback &&
                                _state.value.activeTrack != null &&
                                attachedDirectPlayer == null &&
                                mediaController?.isConnected != true
                            ) {
                                connectToMediaService()
                            }
                        }
                    }
                    _activePlayerFlow.value = connectedController
                }
            }
        }
        scope.launch {
            SdMusicPlaybackService.audioSessionIdFlow.collect { sessionId ->
                if (_state.value.audioSessionId != sessionId) {
                    _state.update { it.copy(audioSessionId = sessionId) }
                }
            }
        }
    }

    private fun registerDeviceVolumeObservers() {
        if (!volumeReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(ACTION_VOLUME_CHANGED)
                addAction(ACTION_STREAM_MUTE_CHANGED)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    context,
                    volumeBroadcastReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                volumeReceiverRegistered = true
            }
        }
        if (!volumeObserverRegistered) {
            runCatching {
                val volumeUri = Settings.System.getUriFor("volume_music_speaker") ?: Settings.System.CONTENT_URI
                context.contentResolver.registerContentObserver(
                    volumeUri,
                    false,
                    volumeSettingsObserver
                )
                volumeObserverRegistered = true
            }
        }
    }

    private fun connectToMediaService() {
        val currentController = mediaController
        if (currentController != null) {
            if (currentController.isConnected) return
            currentController.removeListener(playerListener)
            mediaController = null
            _mediaControllerFlow.value = null
            controllerFuture = null
        }
        controllerFuture?.let { existing ->
            if (!existing.isDone) return
        }
        val token = SessionToken(context, ComponentName(context, SdMusicPlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    controller.removeListener(playerListener)
                    if (mediaController === controller) {
                        mediaController = null
                        _mediaControllerFlow.value = null
                        controllerFuture = null
                    }
                    bufferingWatchdogJob?.cancel()
                    stopPositionTicker()
                    if (_state.value.activeTrack != null && _state.value.isBuffering) {
                        _state.update {
                            it.copy(
                                streamLoading = false,
                                isBuffering = false,
                                isPlaying = false,
                                playbackError = PlaybackError(
                                    code = PlaybackErrorCode.UNKNOWN,
                                    message = "Audio service disconnected. Tap Retry to resume.",
                                    recoverable = true
                                )
                            )
                        }
                    }
                    if (!userPausedPlayback && _state.value.activeTrack != null && attachedDirectPlayer == null) {
                        controllerReconnectJob?.cancel()
                        controllerReconnectJob = scope.launch {
                            delay(1_200L)
                            if (isActive && !userPausedPlayback && _state.value.activeTrack != null && attachedDirectPlayer == null) {
                                connectToMediaService()
                            }
                        }
                    }
                }
            })
            .buildAsync()
        controllerFuture = future
        future.addListener(
            {
                controllerConnectTimeoutJob?.cancel()
                runCatching { future.get() }
                    .onSuccess { controller ->
                        if (!controller.isConnected) {
                            controllerFuture = null
                            mediaController = null
                            _mediaControllerFlow.value = null
                            return@onSuccess
                        }
                        mediaController = controller
                        _mediaControllerFlow.value = controller
                        controllerReconnectJob?.cancel()
                        if (attachedDirectPlayer == null) {
                            _activePlayerFlow.value = controller
                            controller.removeListener(playerListener)
                            controller.addListener(playerListener)
                        }
                        controller.volume = 1f
                        pendingPlaybackAction?.let { action ->
                            pendingPlaybackAction = null
                            action()
                        } ?: syncPlaybackStateFromController()
                    }
                    .onFailure {
                        controllerFuture = null
                        mediaController = null
                        _mediaControllerFlow.value = null
                        if (attachedDirectPlayer == null) {
                            _activePlayerFlow.value = null
                        }
                        if (_state.value.activeTrack != null) {
                            _state.update {
                                it.copy(
                                    streamLoading = false,
                                    isBuffering = false,
                                    isPlaying = false,
                                    playbackError = PlaybackError(
                                        code = PlaybackErrorCode.UNKNOWN,
                                        message = "Could not connect to the audio playback service. Tap Retry.",
                                        recoverable = true
                                    )
                                )
                            }
                        }
                    }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    override fun hasActiveTrack(): Boolean = _state.value.activeTrack != null

    override fun hasActiveQueue(): Boolean = _state.value.queue.isNotEmpty() || _state.value.activeTrack != null

    override fun isTransitioningTrack(): Boolean {
        val st = _state.value
        return (st.activeTrack != null && (st.streamLoading || isPreparingResolvedStream)) ||
            isResolvingEndlessQueue ||
            isAdvancingTrackOnEnd ||
            pendingPlaybackAction != null
    }

    private fun shouldAutoAdvanceOnTrackEnd(): Boolean {
        if (userPausedPlayback || isListenTogetherGuest) return false
        val st = _state.value
        if (st.activeTrack == null || st.sleepTimerEndOfTrack) return false
        if (st.repeatMode == RepeatMode.ONE || st.repeatMode == RepeatMode.ALL) return true
        if (st.shuffleEnabled && st.queue.size > 1) return true
        if (st.currentTrackIndex + 1 in st.queue.indices) return true
        return st.endlessQueue
    }

    override fun isAutoAdvancingOnEnd(): Boolean = isAdvancingTrackOnEnd || shouldAutoAdvanceOnTrackEnd()

    override fun isSeekRecovering(): Boolean {
        return isSeekRecoveryPending &&
            (SystemClock.elapsedRealtime() - seekRecoveryStartedElapsedMs) <= SEEK_RECOVERY_NOTIFICATION_GUARD_MS
    }

    override fun shouldMaskSeekBufferingAsPlaying(): Boolean {
        val inspect = rawPlayer()
        return isSeekRecoveryPending &&
            !userPausedPlayback &&
            (SystemClock.elapsedRealtime() - seekRecoveryStartedElapsedMs) <= SEEK_SMOOTH_LOCKSCREEN_MS &&
            inspect?.playWhenReady == true &&
            inspect.playerError == null
    }

    override fun isMidSongBufferingRecovering(): Boolean {
        val startedAt = midSongBufferingStartedElapsedMs
        return startedAt > 0L &&
            !userPausedPlayback &&
            (SystemClock.elapsedRealtime() - startedAt) <= SEEK_RECOVERY_NOTIFICATION_GUARD_MS
    }

    override fun shouldMaskMidSongBufferingAsPlaying(): Boolean {
        val startedAt = midSongBufferingStartedElapsedMs
        val inspect = rawPlayer()
        return startedAt > 0L &&
            !userPausedPlayback &&
            (SystemClock.elapsedRealtime() - startedAt) <= SEEK_SMOOTH_LOCKSCREEN_MS &&
            inspect?.playWhenReady == true &&
            inspect.playerError == null
    }

    override fun onExternalPlayFromSession() {
        if (isListenTogetherGuestLocked()) {
            val callback = onGuestBlockedAction ?: return
            scope.launch {
                callback("play music") { togglePlayPause() }
            }
            return
        }
        userPausedPlayback = false
        pausedForNetworkDrop = false
        expectingAutoPlay = true
        autoPlayRecoveryAttempts = 0
        emitHostSync(
            action = ListenTogetherSyncAction.PLAY,
            playingOverride = true,
            positionMsOverride = currentPlaybackPositionMs()
        )
    }

    override fun isInternalPauseInProgress(): Boolean = isInternalPlayerPauseInProgress

    override fun isInternalPlayInProgress(): Boolean = isInternalPlayerPlayInProgress

    override fun isUserPaused(): Boolean = userPausedPlayback

    override fun isRecoveryPending(): Boolean =
        offlineReconnectJob?.isActive == true && !userPausedPlayback && !isListenTogetherGuest

    override fun isErrorRecoveryPending(): Boolean {
        val st = _state.value
        if (st.activeTrack == null || userPausedPlayback || isListenTogetherGuest || st.playbackError != null) {
            return false
        }
        return isErrorRecoveryInFlight || rawPlayer()?.playerError != null
    }

    override fun isAwaitingPlaybackStart(): Boolean {
        val st = _state.value
        if (st.activeTrack == null || userPausedPlayback || isListenTogetherGuest || st.playbackError != null || !expectingAutoPlay) {
            return false
        }
        val inspect = rawPlayer() ?: return false
        return inspect.playWhenReady &&
            inspect.playbackState == Player.STATE_READY &&
            inspect.playerError == null &&
            inspect.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
    }

    override fun isExpectingBackgroundKeepAlive(): Boolean {
        val st = _state.value
        if (st.activeTrack == null || userPausedPlayback || isListenTogetherGuest) return false
        if (expectingAutoPlay || pausedForNetworkDrop) return true
        return st.playbackError?.recoverable == true && offlineReconnectJob?.isActive == true
    }

    override fun hasActiveListenTogetherRoom(): Boolean =
        hasActiveListenTogetherRoomProvider?.invoke() == true

    override fun isListenTogetherGuestLocked(): Boolean =
        isListenTogetherGuest && !isApplyingRemoteGuestAction

    private fun pausePlayerInternally(player: Player?, clearPlayWhenReady: Boolean = true) {
        if (player == null) return
        isInternalPlayerPauseInProgress = true
        try {
            if (clearPlayWhenReady) {
                player.playWhenReady = false
            }
            player.pause()
        } finally {
            isInternalPlayerPauseInProgress = false
        }
    }

    private fun playPlayerInternally(player: Player?, setPlayWhenReady: Boolean = true) {
        if (player == null) return
        isInternalPlayerPlayInProgress = true
        try {
            if (setPlayWhenReady) {
                player.playWhenReady = true
            }
            player.play()
        } finally {
            isInternalPlayerPlayInProgress = false
        }
    }

    override fun onExternalPauseFromSession() {
        if (isListenTogetherGuestLocked()) {
            val callback = onGuestBlockedAction ?: return
            scope.launch {
                callback("pause playback") { togglePlayPause() }
            }
            return
        }
        userPausedPlayback = true
        isErrorRecoveryInFlight = false
        isAdvancingTrackOnEnd = false
        expectingAutoPlay = false
        autoPlayRecoveryJob?.cancel()
        offlineReconnectJob?.cancel()
        emitHostSync(
            action = ListenTogetherSyncAction.PAUSE,
            playingOverride = false,
            positionMsOverride = currentPlaybackPositionMs()
        )
    }

    override fun onExternalSeekRequested(positionMs: Long) {
        if (suppressNextExternalSeekCallback) return
        if (isListenTogetherGuestLocked()) {
            val targetSec = positionMs.coerceAtLeast(0L) / 1000.0
            val callback = onGuestBlockedAction ?: return
            scope.launch {
                callback("seek the song") { seekTo(targetSec) }
            }
            return
        }
        val st = _state.value
        val activeTrack = st.activeTrack ?: return
        val player = currentPlayer() ?: return
        val inspect = rawPlayer(player) ?: player
        if (!inspect.playWhenReady) return
        val playerDurMs = inspect.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        val trackDurMs = max(
            playerDurMs,
            max(
                (_progressState.value.durationSec * 1000.0).toLong(),
                (activeTrack.durationSeconds ?: 0).toLong() * 1000L
            )
        )
        val bufferedPosMs = max(0L, inspect.bufferedPosition)
        val isBufferedFrontierEnforced = bufferedPosMs > 2_000L && positionMs > bufferedPosMs + 2_000L
        val effectiveTargetMs = if (isBufferedFrontierEnforced) {
            bufferedPosMs
        } else {
            positionMs
        }
        val clampedMs = if (trackDurMs > 0L) effectiveTargetMs.coerceIn(0L, trackDurMs) else effectiveTargetMs.coerceAtLeast(0L)
        lastSeekTargetSec = clampedMs / 1000.0
        lastSeekElapsedMs = SystemClock.elapsedRealtime()
        isSeekRecoveryPending = true
        expectingAutoPlay = true
        seekRecoveryTargetMs = clampedMs
        seekRecoveryStartedElapsedMs = SystemClock.elapsedRealtime()
        midSongBufferingStartedElapsedMs = 0L
        fullTrackCacheJob?.cancel()
        startSeekBufferingWatchdog(activeTrack, clampedMs, playbackSessionCounter.get())
        reprioritizeCacheForSeek(clampedMs, trackDurMs)
        _progressState.update {
            it.copy(
                currentTimeSec = clampedMs / 1000.0,
                durationSec = max(it.durationSec, trackDurMs / 1000.0)
            )
        }
        persistPlaybackSession(commitImmediately = false)
        emitHostSync(
            action = ListenTogetherSyncAction.SEEK,
            playingOverride = isPlayingOrStartingPlayback(),
            positionMsOverride = clampedMs
        )
    }

    internal fun canAutoSkipToNextTrack(): Boolean {
        if (consecutiveAutoSkipCount >= MAX_CONSECUTIVE_AUTO_SKIPS) return false
        val st = _state.value
        return st.queue.size > 1 &&
            (st.repeatMode == RepeatMode.ALL || st.currentTrackIndex < st.queue.lastIndex || st.shuffleEnabled || st.endlessQueue)
    }

    override fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean {
        val st = _state.value
        val activeId = st.activeTrack?.videoId ?: return false
        if (st.streamLoading) return false
        val player = rawPlayer()
        if (player?.playerError == null && (isPreparingResolvedStream || isSeekRecoveryPending)) {
            return false
        }
        val stuckInBuffering = player?.playbackState == Player.STATE_BUFFERING &&
            player.playWhenReady &&
            !st.isPlaying &&
            !st.isPlayingOffline &&
            bufferingWatchdogJob?.isActive != true
        return currentMediaId.isNullOrEmpty() ||
            currentMediaId != activeId ||
            st.playbackError != null ||
            pausedForNetworkDrop ||
            player?.playerError != null ||
            player?.playbackState == Player.STATE_IDLE ||
            stuckInBuffering
    }

    override fun skipToNextFromSession() {
        scope.launch { playNextTrack() }
    }

    override fun skipToPreviousFromSession() {
        scope.launch { playPreviousTrack() }
    }

    override fun resumeOrRetryFromSession() {
        scope.launch { retryCurrentTrack() }
    }

    override fun wasPlayingBeforeProcessDeath(): Boolean {
        return restoredSessionWasPlaying &&
            !userPausedPlayback &&
            !isListenTogetherGuest &&
            _state.value.activeTrack != null
    }

    override fun resumeRestoredPlaybackFromProcessRestart() {
        if (!wasPlayingBeforeProcessDeath()) return
        restoredSessionWasPlaying = false
        expectingAutoPlay = true
        pausedForNetworkDrop = false
        connectToMediaService()
        scope.launch { retryCurrentTrack() }
    }

    override fun resumeRestoredPlaybackFromResumption() {
        if (_state.value.activeTrack == null || isListenTogetherGuest) return
        userPausedPlayback = false
        restoredSessionWasPlaying = false
        expectingAutoPlay = true
        pausedForNetworkDrop = false
        connectToMediaService()
        scope.launch { retryCurrentTrack() }
    }

    override fun isLocalOrFullyCachedPlayback(): Boolean {
        val st = _state.value
        if (st.activeTrack == null || st.streamLoading) return false
        val hasPrequeuedOnlineNext = prequeuedNextTrack != null && !prequeuedNextIsOffline
        if (hasPrequeuedOnlineNext) return false
        if (st.isPlayingOffline) return true
        val hasUnresolvedUpcomingOnlineTrack = canPrequeueNextTrack() &&
            prequeuedNextTrack == null &&
            (st.queue.size > 1 || (st.endlessQueue && !isListenTogetherGuest && st.queue.isNotEmpty()))
        if (hasUnresolvedUpcomingOnlineTrack) return false
        return st.isActiveTrackCached &&
            fullTrackCacheJob?.isActive != true &&
            prefetchJob?.isActive != true
    }

    private fun disconnectMediaControllerForTaskRemoval() {
        attachedDirectPlayer?.removeListener(playerListener)
        attachedDirectPlayer = null
        mediaController?.let { controller ->
            runCatching { controller.removeListener(playerListener) }
        }
        mediaController = null
        _mediaControllerFlow.value = null
        _activePlayerFlow.value = null
        controllerFuture?.let { future ->
            runCatching { MediaController.releaseFuture(future) }
        }
        controllerFuture = null
    }

    override fun stopPlaybackOnTaskRemoved() {
        onTaskRemovedListener?.invoke()
        onAnalyticsTaskRemoved?.invoke()
        persistPlaybackSession(commitImmediately = true)
        stopAndDismissPlayer(clearPersistedSession = false, markPausedForTaskRemoval = true)
        controllerReconnectJob?.cancel()
        controllerReconnectJob = null
        disconnectMediaControllerForTaskRemoval()
    }

    fun syncPlaybackStateFromController() {
        val player = rawPlayer() ?: return
        val st = _state.value
        val activeId = st.activeTrack?.videoId ?: return
        if (st.streamLoading) return
        val mediaId = player.currentMediaItem?.mediaId
        if (!mediaId.isNullOrEmpty() && mediaId != activeId) {
            if (!userPausedPlayback && !isListenTogetherGuest) {
                val prequeued = prequeuedNextTrack
                if (prequeued != null && mediaId == prequeued.videoId) {
                    handleAutoTransitionToPrequeuedTrack(
                        MediaItem.Builder().setMediaId(mediaId).build()
                    )
                    return
                }
                val queue = st.queue
                val matchedIdx = queue.indexOfFirst { it.videoId == mediaId }
                if (matchedIdx in queue.indices &&
                    (player.playWhenReady || expectingAutoPlay || player.playbackState == Player.STATE_ENDED)
                ) {
                    loadAndPlayTrack(
                        track = queue[matchedIdx],
                        nextQueue = queue,
                        indexInQueue = matchedIdx,
                        transitionDirection = 1,
                        preserveParentSource = true
                    )
                } else if (player.playbackState == Player.STATE_ENDED &&
                    shouldAutoAdvanceOnTrackEnd() &&
                    !isResolvingEndlessQueue &&
                    !isAdvancingTrackOnEnd
                ) {
                    isAdvancingTrackOnEnd = true
                    expectingAutoPlay = true
                    handleTrackEnded()
                }
            }
            return
        }

        val playbackState = player.playbackState
        val actualPlaying = player.isPlaying
        val playWhenReady = player.playWhenReady

        val rawPosMs = max(0L, player.currentPosition)
        if (actualPlaying || playbackState == Player.STATE_READY) {
            hasCurrentTrackReachedPlayable = true
            if (isListenTogetherGuest &&
                !suppressingHostSyncEmission &&
                guestReadySyncNotifiedTrackId != activeId
            ) {
                guestReadySyncNotifiedTrackId = activeId
                onGuestTrackReadyForSync?.invoke(activeId)
            }
            if (actualPlaying) {
                midSongBufferingStartedElapsedMs = 0L
                expectingAutoPlay = false
                autoPlayRecoveryAttempts = 0
                autoPlayRecoveryJob?.cancel()
            } else if (shouldRecoverAutoPlay(
                    expectingAutoPlay = expectingAutoPlay,
                    userPausedPlayback = userPausedPlayback,
                    playbackState = playbackState,
                    isPlaying = actualPlaying,
                    playWhenReady = playWhenReady,
                    playbackSuppressionReason = player.playbackSuppressionReason,
                    recoveryAttempts = autoPlayRecoveryAttempts
                )
            ) {
                attemptAutoPlayRecovery("syncReadyNotPlaying")
            }
            if (actualPlaying || !playWhenReady || !isSeekRecoveryPending) {
                isPreparingResolvedStream = false
            }
            if (shouldCancelWatchdogOnSync(actualPlaying, playbackState, playWhenReady, rawPosMs)) {
                clearSeekRecoveryPending()
                bufferingWatchdogJob?.cancel()
            }
        } else if (playbackState == Player.STATE_ENDED || !playWhenReady) {
            isPreparingResolvedStream = false
            midSongBufferingStartedElapsedMs = 0L
        } else if (playbackState == Player.STATE_BUFFERING &&
            playWhenReady &&
            !st.streamLoading &&
            !st.isPlayingOffline
        ) {
            if (hasCurrentTrackReachedPlayable &&
                !userPausedPlayback &&
                seekRecoveryTargetMs == null &&
                midSongBufferingStartedElapsedMs == 0L
            ) {
                midSongBufferingStartedElapsedMs = SystemClock.elapsedRealtime()
            }
            fullTrackCacheJob?.cancel()
            cachedFullTrackKey = null
            MediaCacheProvider.abortActiveCacheWritersForKey(activeTrackCachedKey, st.activeTrack?.videoId)
            if (hasCurrentTrackReachedPlayable && !userPausedPlayback) {
                markSlowNetworkObserved()
            }
            if (bufferingWatchdogJob?.isActive != true) {
                st.activeTrack?.let { activeTrack ->
                    val targetMs = seekRecoveryTargetMs ?: rawPosMs
                    startSeekBufferingWatchdog(activeTrack, targetMs, playbackSessionCounter.get())
                }
            }
        }

        val resolvedBuffering = when {
            st.streamLoading -> true
            actualPlaying -> false
            playbackState == Player.STATE_BUFFERING -> playWhenReady
            else -> false
        }
        val resolvedStreamLoading = if (actualPlaying || playbackState == Player.STATE_READY) {
            false
        } else {
            st.streamLoading
        }
        val resolvedPlayableReady = actualPlaying ||
            playbackState == Player.STATE_READY ||
            (st.isPlayableReady && playbackState == Player.STATE_BUFFERING)

        if (actualPlaying) {
            isAdvancingTrackOnEnd = false
            pausedForNetworkDrop = false
            consecutiveAutoSkipCount = 0
            if (!st.streamLoading) {
                currentPlayer()?.let { active ->
                    if (active.volume < 0.99f) {
                        active.volume = 1f
                    }
                }
            }
            if (isAppInForeground && !SdMusicPlaybackService.isServiceExplicitlyStarted()) {
                SdMusicPlaybackService.promoteServiceStartedIfNeeded(
                    context = context,
                    title = st.activeTrack?.title.orEmpty(),
                    artist = st.activeTrack?.artist.orEmpty()
                )
            }
            if (!st.isPlaying) {
                SdMusicPlaybackService.ensureNotificationIfPlaying(
                    context = context,
                    title = st.activeTrack?.title.orEmpty(),
                    artist = st.activeTrack?.artist.orEmpty()
                )
            }
            if (awaitingInitialPlaySyncTrackId == activeId) {
                awaitingInitialPlaySyncTrackId = null
                emitHostSync(
                    action = ListenTogetherSyncAction.PLAY,
                    trackOverride = st.activeTrack,
                    playingOverride = true,
                    positionMsOverride = rawPosMs
                )
            }
        }
        val resolvedError = if (actualPlaying || playbackState == Player.STATE_READY) null else st.playbackError

        if (st.isPlaying != actualPlaying ||
            st.isBuffering != resolvedBuffering ||
            st.streamLoading != resolvedStreamLoading ||
            st.isPlayableReady != resolvedPlayableReady ||
            st.playbackError != resolvedError
        ) {
            _state.update {
                it.copy(
                    isPlaying = actualPlaying,
                    isBuffering = resolvedBuffering,
                    streamLoading = resolvedStreamLoading,
                    isPlayableReady = resolvedPlayableReady,
                    playbackError = resolvedError
                )
            }
        }

        if (!resolvedStreamLoading && (playbackState != Player.STATE_IDLE || player.mediaItemCount > 0)) {
            val prev = _progressState.value
            val posSec = if (playbackState == Player.STATE_BUFFERING) {
                lastSeekTargetSec ?: prev.currentTimeSec
            } else {
                val rawPosSec = max(0L, player.currentPosition) / 1000.0
                resolveEffectivePositionSec(
                    rawPosSec = rawPosSec,
                    playbackState = playbackState,
                    isPlaying = actualPlaying,
                    playWhenReady = playWhenReady
                )
            }
            val durMs = player.duration
            val durSec = if (durMs > 0L && durMs != C.TIME_UNSET) {
                durMs / 1000.0
            } else {
                prev.durationSec
            }
            val bufferedPosMs = max(0L, player.bufferedPosition)
            val rawBufPct = when {
                durMs > 0L && durMs != C.TIME_UNSET ->
                    (bufferedPosMs.toDouble() / durMs.toDouble()).toFloat().coerceIn(0f, 1f)
                else -> (player.bufferedPercentage / 100f).coerceIn(0f, 1f)
            }
            val effectiveDurSec = max(durSec, 0.0)
            val bufPct = if (playbackState == Player.STATE_BUFFERING && lastSeekTargetSec != null && effectiveDurSec > 0.0) {
                val lockedPct = (posSec / effectiveDurSec).toFloat().coerceIn(0f, 1f)
                maxOf(rawBufPct, lockedPct)
            } else {
                rawBufPct
            }
            if (
                abs(posSec - prev.currentTimeSec) >= 0.04 ||
                abs(durSec - prev.durationSec) >= 0.25 ||
                abs(bufPct - prev.bufferedPercent) >= 0.005f
            ) {
                _progressState.value = PlaybackProgressState(
                    currentTimeSec = posSec,
                    durationSec = effectiveDurSec,
                    bufferedPercent = bufPct
                )
            }
        }

        if (actualPlaying) {
            val nowElapsed = SystemClock.elapsedRealtime()
            if (!st.isPlayingOffline) {
                if (activeTrackListenedVideoId != activeId) {
                    activeTrackListenedVideoId = activeId
                    activeTrackListenedMs = 0L
                    lastListenTickElapsedMs = nowElapsed
                } else {
                    val deltaMs = (nowElapsed - lastListenTickElapsedMs).coerceIn(0L, 1_500L)
                    lastListenTickElapsedMs = nowElapsed
                    activeTrackListenedMs += deltaMs
                    if (activeTrackListenedMs >= AUTO_SAVE_MIN_LISTEN_MS &&
                        autoSaveSongsEnabled &&
                        autoSaveSongsMode == AutoSaveSongsMode.AFTER_30_SECONDS
                    ) {
                        maybeTriggerAutoSaveForActiveTrack()
                    }
                }
            } else {
                lastListenTickElapsedMs = 0L
            }
            if (nowElapsed - lastSessionPersistElapsedMs >= SESSION_PERSIST_INTERVAL_MS) {
                persistPlaybackSession(commitImmediately = false)
            }
            maybeMaintainBackgroundPrequeue(rawPosMs = rawPosMs, durationMs = player.duration, nowElapsedMs = nowElapsed)
        } else {
            lastListenTickElapsedMs = 0L
        }

        val stillBuffering = (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) &&
            player.isLoading &&
            player.bufferedPercentage < 100
        val keepTickerForAutoTransition = !userPausedPlayback &&
            !isListenTogetherGuest &&
            st.playbackError == null &&
            (isAdvancingTrackOnEnd || expectingAutoPlay)
        if (actualPlaying || (playWhenReady && playbackState == Player.STATE_BUFFERING) || stillBuffering || keepTickerForAutoTransition) {
            startPositionTicker()
        } else if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED || !playWhenReady) {
            stopPositionTicker()
        }
    }

    fun resolveEffectivePositionSec(
        rawPosSec: Double,
        playbackState: Int = Player.STATE_READY,
        isPlaying: Boolean = true,
        playWhenReady: Boolean = true
    ): Double {
        val pendingSeek = lastSeekTargetSec ?: return rawPosSec
        if (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE) {
            return pendingSeek
        }
        val settledInReady = playbackState == Player.STATE_READY && (isPlaying || !playWhenReady)
        if (!settledInReady) {
            return pendingSeek
        }
        val elapsed = SystemClock.elapsedRealtime() - lastSeekElapsedMs
        if (elapsed < SEEK_SETTLE_MIN_MS) {
            return pendingSeek
        }
        return if (abs(rawPosSec - pendingSeek) <= 1.5 || (!isSeekRecoveryPending && elapsed >= 2_500L)) {
            lastSeekTargetSec = null
            rawPosSec
        } else {
            pendingSeek
        }
    }

    fun clearPendingSeekTarget() {
        lastSeekTargetSec = null
    }

    private fun emitHostSync(
        action: ListenTogetherSyncAction,
        trackOverride: QueueTrack? = _state.value.activeTrack,
        playingOverride: Boolean? = null,
        positionMsOverride: Long? = null
    ) {
        if (suppressingHostSyncEmission || isListenTogetherGuest) return
        val callback = onHostPlaybackEvent ?: return
        val playing = playingOverride ?: isPlayingOrStartingPlayback()
        val posMs = (positionMsOverride ?: currentPlaybackPositionMs()).coerceAtLeast(0L)
        callback(
            HostPlaybackSyncEvent(
                action = action,
                track = trackOverride,
                playing = playing,
                positionMs = posMs,
                playbackSpeed = _state.value.playbackSpeed
            )
        )
    }

    fun currentPlaybackPositionMs(): Long {
        val st = _state.value
        val activeId = st.activeTrack?.videoId
        val inspect = rawPlayer() ?: currentPlayer()
        val playerMatches = inspect != null &&
            activeId != null &&
            inspect.currentMediaItem?.mediaId == activeId &&
            (inspect.playbackState != Player.STATE_IDLE || inspect.mediaItemCount > 0)
        return when {
            inspect != null && playerMatches -> max(0L, inspect.currentPosition)
            pendingRestoredPositionMs > 0L -> pendingRestoredPositionMs
            else -> (_progressState.value.currentTimeSec * 1000.0).toLong().coerceAtLeast(0L)
        }
    }

    fun isPlayingOrStartingPlayback(): Boolean {
        val st = _state.value
        val activeId = st.activeTrack?.videoId
        val inspect = rawPlayer() ?: currentPlayer()
        val playerMatches = inspect != null &&
            activeId != null &&
            inspect.currentMediaItem?.mediaId == activeId
        if (inspect != null && playerMatches) {
            if (inspect.isPlaying) return true
            if (inspect.playWhenReady && inspect.playbackState == Player.STATE_BUFFERING) return true
        }
        return st.isPlaying || (expectingAutoPlay && !userPausedPlayback && (st.streamLoading || st.isBuffering))
    }

    fun setPlayingFromRemoteSync(shouldPlay: Boolean, targetPosMs: Long? = null) {
        val st = _state.value
        if (st.activeTrack == null) return
        suppressingHostSyncEmission = true
        isApplyingRemoteGuestAction = true
        try {
            if (st.streamLoading || isPreparingResolvedStream) {
                userPausedPlayback = !shouldPlay
                expectingAutoPlay = shouldPlay
                if (!shouldPlay) {
                    autoPlayRecoveryJob?.cancel()
                }
                return
            }
            if (targetPosMs != null &&
                shouldPlay &&
                !st.isBuffering &&
                !isSeekRecoveryPending &&
                abs(currentPlaybackPositionMs() - targetPosMs) > 250L
            ) {
                seekTo(targetPosMs.coerceAtLeast(0L) / 1000.0)
            }
            val currentlyPlaying = isPlayingOrStartingPlayback()
            if (currentlyPlaying != shouldPlay) {
                togglePlayPause()
            } else {
                val player = currentPlayer()
                val inspect = rawPlayer(player) ?: player
                if (shouldPlay && inspect != null && inspect.playbackState == Player.STATE_READY && !inspect.isPlaying) {
                    player?.volume = 1f
                    playPlayerInternally(player, setPlayWhenReady = true)
                } else if (!shouldPlay && player != null) {
                    userPausedPlayback = true
                    expectingAutoPlay = false
                    pausePlayerInternally(player, clearPlayWhenReady = true)
                }
            }
        } finally {
            isApplyingRemoteGuestAction = false
            suppressingHostSyncEmission = false
        }
    }

    fun seekFromRemoteSync(positionMs: Long) {
        val safeSec = positionMs.coerceAtLeast(0L) / 1000.0
        suppressingHostSyncEmission = true
        isApplyingRemoteGuestAction = true
        try {
            seekTo(safeSec)
        } finally {
            isApplyingRemoteGuestAction = false
            suppressingHostSyncEmission = false
        }
    }

    internal fun resetGuestReadySyncTracking() {
        guestReadySyncNotifiedTrackId = null
    }

    fun setPlaybackSpeedFromRemoteSync(speed: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        if (abs(_state.value.playbackSpeed - safeSpeed) < 0.01f) return
        suppressingHostSyncEmission = true
        isApplyingRemoteGuestAction = true
        try {
            setPlaybackSpeedAndPitch(safeSpeed, _state.value.playbackPitch)
        } finally {
            isApplyingRemoteGuestAction = false
            suppressingHostSyncEmission = false
        }
    }

    fun loadAndPlayTrack(
        track: QueueTrack,
        nextQueue: List<QueueTrack>? = null,
        indexInQueue: Int? = null,
        forceBypassCache: Boolean = false,
        initialPositionMs: Long = 0L,
        transitionDirection: Int = 0,
        autoPlay: Boolean = true,
        suppressHostSync: Boolean = false,
        isAutoSkip: Boolean = false,
        parentId: String? = null,
        parentTitle: String? = null,
        preserveParentSource: Boolean = false
    ) {
        if (!suppressHostSync && isListenTogetherGuestLocked()) {
            onGuestBlockedAction?.invoke("play a different song") {
                loadAndPlayTrack(
                    track = track,
                    nextQueue = nextQueue,
                    indexInQueue = indexInQueue,
                    forceBypassCache = forceBypassCache,
                    initialPositionMs = initialPositionMs,
                    transitionDirection = transitionDirection,
                    autoPlay = autoPlay,
                    suppressHostSync = false,
                    isAutoSkip = isAutoSkip,
                    parentId = parentId,
                    parentTitle = parentTitle,
                    preserveParentSource = preserveParentSource
                )
            }
            return
        }
        val effectiveSyncAction = pendingTrackSyncAction ?: ListenTogetherSyncAction.TRACK
        pendingTrackSyncAction = null
        if (!isAutoSkip) {
            consecutiveAutoSkipCount = 0
        }
        if (!MusicApiClient.isValidVideoId(track.videoId)) {
            val err = PlaybackError(
                code = PlaybackErrorCode.INVALID_TRACK,
                message = "Invalid track identifier. Choose another track.",
                recoverable = false
            )
            _state.update { it.copy(playbackError = err) }
            onTrackFailed?.invoke(track, err, null)
            return
        }

        val resolvedQueue = when {
            !nextQueue.isNullOrEmpty() -> nextQueue
            _state.value.queue.any { it.videoId == track.videoId } -> _state.value.queue
            else -> listOf(track)
        }
        val resolvedIndex = indexInQueue?.takeIf { it in resolvedQueue.indices }
            ?: resolvedQueue.indexOfFirst { it.videoId == track.videoId }.takeIf { it >= 0 }
            ?: 0

        val sessionId = playbackSessionCounter.incrementAndGet()
        trackLoadJob?.cancel()
        lyricsRetryJob?.cancel()
        metadataRetryJob?.cancel()
        prefetchJob?.cancel()
        fullTrackCacheJob?.cancel()
        MediaCacheProvider.abortAllActiveCacheWriters()
        cachedFullTrackKey = null
        activeTrackCachedKey = null
        activeTrackCachedOption = null
        activeTrackCachedItem = null
        activeTrackAutoSaveDispatchedKey = null
        activeTrackListenedVideoId = null
        activeTrackListenedMs = 0L
        lastListenTickElapsedMs = 0L
        lastSeekCacheTargetMs = -1L
        pausedForNetworkDrop = false
        userPausedPlayback = !autoPlay
        expectingAutoPlay = autoPlay
        autoPlayRecoveryAttempts = 0
        awaitingInitialPlaySyncTrackId = if (autoPlay && !suppressHostSync && !isListenTogetherGuest) track.videoId else null
        guestReadySyncNotifiedTrackId = null
        autoPlayRecoveryJob?.cancel()
        offlineReconnectJob?.cancel()
        bufferingWatchdogJob?.cancel()
        controllerConnectTimeoutJob?.cancel()
        pendingPlaybackAction = null
        attemptedFallbackStreamIndices.clear()
        failedStreamSources.clear()
        failedStreamUrls.clear()
        resetExpiredUrlRefreshState()
        clearSeekRecoveryPending()
        val clampedStartPosMs = initialPositionMs.coerceAtLeast(0L)
        if (clampedStartPosMs > 0L) {
            lastSeekTargetSec = clampedStartPosMs / 1000.0
            lastSeekElapsedMs = SystemClock.elapsedRealtime()
        } else {
            lastSeekTargetSec = null
        }
        pendingRestoredPositionMs = 0L
        hasCurrentTrackReachedPlayable = false
        isPreparingResolvedStream = false
        isErrorRecoveryInFlight = false
        isAdvancingTrackOnEnd = false
        lastKeepAliveObservedTrackId = track.videoId
        lastKeepAliveObservedPositionMs = -1L
        consecutiveKeepAliveStallTicks = 0
        clearPrequeuedNextTrackFields()

        stopPositionTicker()

        val initialDurSec = max(
            (track.durationSeconds ?: 0).toDouble(),
            if (clampedStartPosMs > 0L) _progressState.value.durationSec else 0.0
        )
        _progressState.value = PlaybackProgressState(
            currentTimeSec = clampedStartPosMs / 1000.0,
            durationSec = initialDurSec,
            bufferedPercent = 0f
        )

        onTrackStarted?.invoke(track)
        onAnalyticsTrackStarted?.invoke(track)

        val skipLyricsFetch = isLyricsDeleted?.invoke(track.videoId) == true
        val nextSequence = ++trackChangeSequenceCounter

        // Update UI state FIRST atomically so track change, transition direction, and loading flags
        // land in one emission before pausing old audio, keeping MediaSession & UI transitions single-pass.
        _state.update {
            it.copy(
                queue = resolvedQueue,
                currentTrackIndex = resolvedIndex,
                activeTrack = track,
                trackTransitionDirection = transitionDirection,
                trackChangeSequence = nextSequence,
                songDetails = null,
                trackMetadata = null,
                isPlaying = false,
                streamLoading = true,
                songLoading = true,
                metadataLoading = true,
                metadataError = null,
                lyricsLoading = !skipLyricsFetch,
                lyricsError = null,
                lyricsOffsetMs = 0L,
                isBuffering = true,
                isPlayableReady = false,
                isPlayingOffline = false,
                isActiveTrackCached = false,
                videoPlaybackError = false,
                playbackError = null,
                streamData = null,
                lyricsData = null,
                activeParentId = if (preserveParentSource) it.activeParentId else parentId,
                activeParentTitle = if (preserveParentSource) it.activeParentTitle else parentTitle
            )
        }
        persistPlaybackSession(commitImmediately = false)
        if (!suppressHostSync) {
            emitHostSync(
                action = effectiveSyncAction,
                trackOverride = track,
                playingOverride = autoPlay,
                positionMsOverride = clampedStartPosMs
            )
        }

        val nowElapsedMs = SystemClock.elapsedRealtime()
        val prevRequestMs = lastTrackLoadRequestElapsedMs
        lastTrackLoadRequestElapsedMs = nowElapsedMs
        val shouldDebounceRapidSkip = shouldDebounceRapidSkip(
            previousRequestElapsedMs = prevRequestMs,
            nowElapsedMs = nowElapsedMs
        )

        // Mute previous audio WITHOUT calling pause(), stop(), or clearMediaItems(), so ExoPlayer
        // keeps audio focus, active MediaItem, WakeLock/WifiLock, and foreground notification pinned
        // across the entire track transition gap with zero silent-pause drop on Android 12+.
        val activePlayer = currentPlayer()
        if (activePlayer != null) {
            activePlayer.volume = 0f
            if (!shouldDebounceRapidSkip) {
                updateTransitioningMediaSessionMetadata(track)
            }
        } else {
            connectToMediaService()
        }
        if (autoPlay && isAppInForeground && !SdMusicPlaybackService.isServiceExplicitlyStarted()) {
            SdMusicPlaybackService.promoteServiceStartedIfNeeded(context, track.title, track.artist)
        }
        SdMusicPlaybackService.onTrackTransitionStarted(context, track.title, track.artist)

        trackLoadJob = scope.launch {
            if (shouldDebounceRapidSkip) {
                delay(RAPID_SKIP_NETWORK_DEBOUNCE_MS)
                if (sessionId != playbackSessionCounter.get()) return@launch
            }
            val isOnline = networkMonitor?.checkCurrentConnectivity() ?: true
            val localOfflineFile = withContext(Dispatchers.IO) {
                offlineDownloadManager?.getLocalAudioFile(track.videoId)
            }
            val localOfflineUri = withContext(Dispatchers.IO) {
                if (localOfflineFile != null) {
                    Uri.fromFile(localOfflineFile).toString()
                } else {
                    offlineDownloadManager?.getLocalAudioUri(track.videoId)
                }
            }
            val localDeviceUri = if (localOfflineUri == null) {
                resolveLocalAudioUri?.invoke(track.videoId)?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val hasLocalAudio = localOfflineUri != null || localDeviceUri != null
            if (!hasLocalAudio && isTrackHidden?.invoke(track.videoId) == true) {
                val err = PlaybackError(
                    code = PlaybackErrorCode.UNAVAILABLE,
                    message = "This track is marked as unplayable.",
                    recoverable = false
                )
                onTrackFailed?.invoke(track, err, null)
                if (_state.value.activeTrack?.videoId != track.videoId || sessionId != playbackSessionCounter.get()) {
                    return@launch
                }
                if (autoPlay && !userPausedPlayback && !isListenTogetherGuest && canAutoSkipToNextTrack()) {
                    consecutiveAutoSkipCount += 1
                    playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                    return@launch
                }
                isErrorRecoveryInFlight = false
                pausePlayerInternally(currentPlayer(), clearPlayWhenReady = true)
                _state.update {
                    it.copy(
                        streamLoading = false,
                        songLoading = false,
                        metadataLoading = false,
                        lyricsLoading = false,
                        isBuffering = false,
                        playbackError = err
                    )
                }
                SdMusicPlaybackService.refreshNotification()
                return@launch
            }

            // 1. Resolve audio stream immediately (offline local file or device audio takes instant priority!)
            val streamDeferred = async {
                if (localOfflineUri != null) {
                    val offlineMime = if (localOfflineFile != null) {
                        sniffAudioMimeType(localOfflineFile)
                    } else {
                        MediaStoreVault.sniffMimeType(context, localOfflineUri)
                    }
                    MusicStreamResponse(
                        videoId = track.videoId,
                        title = track.title,
                        artist = track.artist,
                        durationSeconds = track.durationSeconds,
                        thumbnail = track.thumbnail,
                        bestAudioUrl = localOfflineUri,
                        source = StreamSourceType.YOUTUBE,
                        isFullTrack = true,
                        streams = listOf(
                            MusicAudioStreamOption(
                                url = localOfflineUri,
                                mimeType = offlineMime,
                                bitrate = 160_000,
                                audioQuality = "Offline",
                                source = StreamSourceType.YOUTUBE,
                                isFullTrack = true
                            )
                        )
                    )
                } else if (localDeviceUri != null) {
                    val mimeType = runCatching {
                        context.contentResolver.getType(Uri.parse(localDeviceUri))
                    }.getOrNull()?.takeIf { it.startsWith("audio/") }
                        ?: inferAudioMimeTypeFromPath(localDeviceUri)
                    MusicStreamResponse(
                        videoId = track.videoId,
                        title = track.title,
                        artist = track.artist,
                        durationSeconds = track.durationSeconds,
                        thumbnail = track.thumbnail,
                        bestAudioUrl = localDeviceUri,
                        source = StreamSourceType.YOUTUBE,
                        isFullTrack = true,
                        streams = listOf(
                            MusicAudioStreamOption(
                                url = localDeviceUri,
                                mimeType = mimeType,
                                bitrate = 160_000,
                                audioQuality = "Device audio",
                                source = StreamSourceType.YOUTUBE,
                                isFullTrack = true
                            )
                        )
                    )
                } else {
                    withTimeoutOrNull(32_000L) {
                        resolveStreamWithRetry(
                            videoId = track.videoId,
                            title = track.title,
                            artist = track.artist,
                            forceBypassCache = forceBypassCache,
                            hintDurationSec = track.durationSeconds
                        )
                    } ?: throw AppException.TimeoutException("Audio stream lookup timed out. Tap Retry.")
                }
            }
            val skipRemoteMetadata = localDeviceUri != null || (localOfflineUri != null && !isOnline)

            // 2. Defer non-critical details/metadata/lyrics until audio stream resolution finishes
            // so rapid track skips and startup requests never contend on the shared HTTP pool.
            val songDetailsDeferred = async(start = CoroutineStart.LAZY) {
                if (skipRemoteMetadata) {
                    Result.success(null)
                } else {
                    try {
                        Result.success(repository.getSongDetails(track.videoId))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                }
            }
            val metadataDeferred = async(start = CoroutineStart.LAZY) {
                if (skipRemoteMetadata) {
                    Result.success(null)
                } else {
                    try {
                        Result.success(
                            repository.getTrackAndArtistMetadata(track.videoId, track.title, track.artist)
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                }
            }
            val lyricsDeferred = async(start = CoroutineStart.LAZY) {
                if (skipLyricsFetch || skipRemoteMetadata) {
                    Result.success(
                        MusicLyricsResponse(
                            title = track.title,
                            artist = track.artist,
                            synced = false,
                            source = LyricsSource.NONE
                        )
                    )
                } else {
                    try {
                        Result.success(
                            repository.getSyncedLyrics(
                                title = track.title,
                                artist = track.artist,
                                videoId = track.videoId,
                                preferredProvider = _state.value.lyricsProvider
                            )
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                }
            }
            val dbPlayableDeferred = if (!hasLocalAudio && checkDatabaseTrackPlayable != null) {
                async {
                    try {
                        checkDatabaseTrackPlayable?.invoke(track.videoId) ?: true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        true
                    }
                }
            } else {
                null
            }
            dbPlayableDeferred?.let { deferred ->
                launch {
                    val playable = deferred.await()
                    if (!playable && sessionId == playbackSessionCounter.get()) {
                        streamDeferred.cancel()
                        songDetailsDeferred.cancel()
                        metadataDeferred.cancel()
                        lyricsDeferred.cancel()
                        bufferingWatchdogJob?.cancel()
                        val err = PlaybackError(
                            code = PlaybackErrorCode.UNAVAILABLE,
                            message = "This track is marked as unplayable.",
                            recoverable = false
                        )
                        onTrackFailed?.invoke(track, err, null)
                        if (_state.value.activeTrack?.videoId != track.videoId || sessionId != playbackSessionCounter.get()) {
                            return@launch
                        }
                        if (autoPlay && !userPausedPlayback && !isListenTogetherGuest && canAutoSkipToNextTrack()) {
                            consecutiveAutoSkipCount += 1
                            playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                            return@launch
                        }
                        isErrorRecoveryInFlight = false
                        pausePlayerInternally(currentPlayer(), clearPlayWhenReady = true)
                        _state.update {
                            it.copy(
                                isPlaying = false,
                                streamLoading = false,
                                songLoading = false,
                                metadataLoading = false,
                                lyricsLoading = false,
                                isBuffering = false,
                                playbackError = err
                            )
                        }
                        SdMusicPlaybackService.refreshNotification()
                    }
                }
            }

            // Start playback as soon as stream resolves (do not block on DB check, lyrics, or metadata)
            val streamResult = try {
                Result.success(streamDeferred.await())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
            if (sessionId != playbackSessionCounter.get()) return@launch
            if (dbPlayableDeferred?.isCompleted == true && !dbPlayableDeferred.await()) {
                return@launch
            }
            val isOfflineSource = hasLocalAudio

            streamResult.onSuccess { streamRes ->
                val streams = streamRes.streams
                if (streams.isEmpty()) {
                    val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: isOnline
                    val err = PlaybackError(
                        code = PlaybackErrorCode.UNAVAILABLE,
                        message = "No playable audio stream was found for this track.",
                        recoverable = !onlineNow
                    )
                    if (onlineNow && !isOfflineSource) {
                        onTrackFailed?.invoke(track, err, streamRes.bestAudioUrl.ifBlank { null })
                        if (_state.value.activeTrack?.videoId != track.videoId) {
                            return@launch
                        }
                        if (canAutoSkipToNextTrack()) {
                            consecutiveAutoSkipCount += 1
                            playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                            return@launch
                        }
                    }
                    pausePlayerInternally(currentPlayer(), clearPlayWhenReady = true)
                    _state.update {
                        it.copy(
                            isPlayingOffline = isOfflineSource,
                            streamLoading = false,
                            isBuffering = false,
                            streamData = streamRes,
                            playbackError = err
                        )
                    }
                    if (!isOfflineSource && !userPausedPlayback && !isListenTogetherGuest) {
                        if (!onlineNow) {
                            pausedForNetworkDrop = true
                        }
                        scheduleOfflineReconnectCheck(track.videoId, sessionId, allowOnlineRetry = onlineNow)
                    }
                    SdMusicPlaybackService.refreshNotification()
                } else {
                    val chosenIdx = if (!isOfflineSource) {
                        pickFastStartStreamIndex(
                            streams = streams,
                            preferLowerBitrate = isConstrainedBandwidthNow()
                        )
                    } else {
                        0
                    }
                    attemptedFallbackStreamIndices.add(chosenIdx)
                    _progressState.update {
                        it.copy(durationSec = max(it.durationSec, (streamRes.durationSeconds ?: 0).toDouble()))
                    }
                    isPreparingResolvedStream = true
                    _state.update {
                        it.copy(
                            isPlayingOffline = isOfflineSource,
                            streamData = streamRes,
                            selectedStreamIdx = chosenIdx,
                            streamLoading = false,
                            isBuffering = true,
                            isPlayableReady = false,
                            playbackError = null
                        )
                    }
                    val shouldAutoStart = (autoPlay || expectingAutoPlay) && !userPausedPlayback
                    playResolvedStreamOption(
                        track = track,
                        streamData = streamRes,
                        streamIdx = chosenIdx,
                        startPositionMs = clampedStartPosMs,
                        autoPlay = shouldAutoStart
                    )
                    if (!skipRemoteMetadata) {
                        preResolveQueueNeighbors(resolvedQueue, resolvedIndex)
                    }
                }
            }.onFailure { err ->
                val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: isOnline
                val uiErr = ErrorMapper.toUiError(
                    err,
                    fallbackMessage = "Failed to load audio stream. Tap Retry.",
                    isOnline = onlineNow
                )
                val code = when {
                    !onlineNow || ErrorMapper.isNetworkCause(err) -> PlaybackErrorCode.NETWORK
                    ErrorMapper.isTimeoutCause(err) -> PlaybackErrorCode.TIMEOUT
                    err is AppException.UnavailableContentException -> PlaybackErrorCode.UNAVAILABLE
                    else -> PlaybackErrorCode.UNKNOWN
                }
                val playbackErr = PlaybackError(
                    code = code,
                    message = uiErr.message,
                    recoverable = uiErr.isRetryable
                )
                if (!isOfflineSource && shouldHideTrackForException(err, onlineNow)) {
                    onTrackFailed?.invoke(track, playbackErr, null)
                    if (_state.value.activeTrack?.videoId != track.videoId || sessionId != playbackSessionCounter.get()) {
                        return@launch
                    }
                }
                if (!isOfflineSource &&
                    !userPausedPlayback &&
                    (!onlineNow || code == PlaybackErrorCode.NETWORK || code == PlaybackErrorCode.TIMEOUT)
                ) {
                    isPreparingResolvedStream = true
                    if (!onlineNow) {
                        pausedForNetworkDrop = true
                    }
                    SdMusicPlaybackService.onTrackTransitionStarted(context, track.title, track.artist)
                    var recoveredStream: MusicStreamResponse? = null
                    for (waitMs in STREAM_RECOVERY_RETRY_DELAYS_MS) {
                        delay(waitMs)
                        if (!isActive ||
                            sessionId != playbackSessionCounter.get() ||
                            userPausedPlayback ||
                            _state.value.activeTrack?.videoId != track.videoId
                        ) {
                            return@launch
                        }
                        val stepOnline = networkMonitor?.checkCurrentConnectivity() ?: true
                        if (!stepOnline) {
                            pausedForNetworkDrop = true
                            continue
                        }
                        val attemptRes = runCatching {
                            withTimeoutOrNull(25_000L) {
                                resolveStreamWithRetry(
                                    videoId = track.videoId,
                                    title = track.title,
                                    artist = track.artist,
                                    maxRetries = 1,
                                    forceBypassCache = true,
                                    hintDurationSec = track.durationSeconds
                                )
                            }
                        }.getOrNull()
                        if (sessionId != playbackSessionCounter.get() || userPausedPlayback) return@launch
                        if (attemptRes != null && attemptRes.streams.isNotEmpty()) {
                            recoveredStream = attemptRes
                            break
                        }
                    }
                    if (recoveredStream != null) {
                        pausedForNetworkDrop = false
                        val chosenIdx = 0
                        attemptedFallbackStreamIndices.add(chosenIdx)
                        _progressState.update {
                            it.copy(durationSec = max(it.durationSec, (recoveredStream.durationSeconds ?: 0).toDouble()))
                        }
                        _state.update {
                            it.copy(
                                isPlayingOffline = false,
                                streamData = recoveredStream,
                                selectedStreamIdx = chosenIdx,
                                streamLoading = false,
                                isBuffering = true,
                                isPlayableReady = false,
                                playbackError = null
                            )
                        }
                        val shouldAutoStart = (autoPlay || expectingAutoPlay) && !userPausedPlayback
                        playResolvedStreamOption(
                            track = track,
                            streamData = recoveredStream,
                            streamIdx = chosenIdx,
                            startPositionMs = clampedStartPosMs,
                            autoPlay = shouldAutoStart
                        )
                        if (!skipRemoteMetadata) {
                            preResolveQueueNeighbors(resolvedQueue, resolvedIndex)
                        }
                    } else {
                        val finalOnline = networkMonitor?.checkCurrentConnectivity() ?: true
                        if (canAutoSkipToNextTrack() && (finalOnline || hasLocallySavedNextTrack())) {
                            pausedForNetworkDrop = false
                            consecutiveAutoSkipCount += 1
                            playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                            return@launch
                        }
                        isPreparingResolvedStream = false
                        expectingAutoPlay = false
                        if (!finalOnline) {
                            pausedForNetworkDrop = true
                        }
                        if (!userPausedPlayback && !isListenTogetherGuest) {
                            scheduleOfflineReconnectCheck(track.videoId, sessionId, allowOnlineRetry = finalOnline)
                        }
                        pausePlayerInternally(currentPlayer(), clearPlayWhenReady = true)
                        _state.update {
                            it.copy(
                                isPlayingOffline = false,
                                streamLoading = false,
                                isBuffering = false,
                                playbackError = playbackErr
                            )
                        }
                        SdMusicPlaybackService.refreshNotification()
                    }
                } else {
                    if (!isOfflineSource && onlineNow && canAutoSkipToNextTrack()) {
                        consecutiveAutoSkipCount += 1
                        playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                        return@launch
                    }
                    isPreparingResolvedStream = false
                    expectingAutoPlay = false
                    pausePlayerInternally(currentPlayer(), clearPlayWhenReady = true)
                    _state.update {
                        it.copy(
                            isPlayingOffline = isOfflineSource,
                            streamLoading = false,
                            isBuffering = false,
                            playbackError = playbackErr
                        )
                    }
                    if (!isOfflineSource && !userPausedPlayback && !isListenTogetherGuest && !onlineNow) {
                        pausedForNetworkDrop = true
                        scheduleOfflineReconnectCheck(track.videoId, sessionId, allowOnlineRetry = false)
                    }
                    SdMusicPlaybackService.refreshNotification()
                }
            }

            // Now that audio stream resolution settled, kick off song details immediately.
            // On slow/constrained networks, wait briefly for ExoPlayer to buffer the initial playable
            // audio chunk (max 2s) before firing secondary metadata & lyrics calls.
            songDetailsDeferred.start()
            if (!isOfflineSource && isConstrainedBandwidthNow() && !hasCurrentTrackReachedPlayable) {
                var metaWaitMs = 0L
                while (isActive &&
                    sessionId == playbackSessionCounter.get() &&
                    !hasCurrentTrackReachedPlayable &&
                    metaWaitMs < 2_000L
                ) {
                    delay(150L)
                    metaWaitMs += 150L
                }
            }
            metadataDeferred.start()
            lyricsDeferred.start()
            val details = songDetailsDeferred.await().getOrNull()
            if (sessionId == playbackSessionCounter.get()) {
                _progressState.update {
                    it.copy(durationSec = max(it.durationSec, (details?.durationSeconds ?: 0).toDouble()))
                }
                val currentQueueSize = _state.value.queue.size
                val related = details?.related
                val relatedTracks = if (currentQueueSize <= 1 && !related.isNullOrEmpty()) {
                    withContext(Dispatchers.Default) {
                        related.mapNotNull { it.toQueueTrack() }
                            .filter { isTrackHidden?.invoke(it.videoId) != true }
                    }
                } else {
                    emptyList()
                }
                val readyMetaRes = if (metadataDeferred.isCompleted) metadataDeferred.await() else null
                val readyLyricsRes = if (lyricsDeferred.isCompleted) lyricsDeferred.await() else null
                val onlineForReady = if (readyMetaRes != null || readyLyricsRes != null) {
                    networkMonitor?.checkCurrentConnectivity() ?: true
                } else {
                    true
                }
                _state.update { state ->
                    val mergedQueue = if (relatedTracks.isNotEmpty() && state.queue.size <= 1) {
                        (state.queue + relatedTracks).distinctBy { it.videoId }
                    } else {
                        state.queue
                    }
                    val resolvedIdx = mergedQueue.indexOfFirst { it.videoId == track.videoId }
                        .takeIf { it >= 0 } ?: state.currentTrackIndex
                    state.copy(
                        songDetails = details,
                        songLoading = false,
                        queue = mergedQueue,
                        currentTrackIndex = resolvedIdx,
                        trackMetadata = if (readyMetaRes != null) readyMetaRes.getOrNull() else state.trackMetadata,
                        metadataLoading = if (readyMetaRes != null) false else state.metadataLoading,
                        metadataError = if (readyMetaRes != null) {
                            readyMetaRes.exceptionOrNull()?.let { err ->
                                ErrorMapper.toUiError(err, "Unable to load track & artist details.", onlineForReady)
                            }
                        } else {
                            state.metadataError
                        },
                        lyricsData = if (readyLyricsRes != null) readyLyricsRes.getOrNull() else state.lyricsData,
                        lyricsLoading = if (readyLyricsRes != null) false else state.lyricsLoading,
                        lyricsError = if (readyLyricsRes != null) {
                            readyLyricsRes.exceptionOrNull()?.let { err ->
                                ErrorMapper.toUiError(err, "Unable to load lyrics right now.", onlineForReady)
                            }
                        } else {
                            state.lyricsError
                        }
                    )
                }
                if (details != null) {
                    updateActiveMediaSessionMetadata(track, details)
                    persistPlaybackSession(commitImmediately = false)
                }
                if (relatedTracks.isNotEmpty() && !userPausedPlayback && !isListenTogetherGuest) {
                    val curState = _state.value
                    preResolveQueueNeighbors(curState.queue, curState.currentTrackIndex)
                }
            }

            if (_state.value.metadataLoading && sessionId == playbackSessionCounter.get()) {
                val metaRes = metadataDeferred.await()
                if (sessionId == playbackSessionCounter.get()) {
                    val readyLyricsRes = if (_state.value.lyricsLoading && lyricsDeferred.isCompleted) {
                        lyricsDeferred.await()
                    } else null
                    val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                    _state.update { state ->
                        state.copy(
                            trackMetadata = metaRes.getOrNull(),
                            metadataLoading = false,
                            metadataError = metaRes.exceptionOrNull()?.let { err ->
                                ErrorMapper.toUiError(err, "Unable to load track & artist details.", onlineNow)
                            },
                            lyricsData = if (readyLyricsRes != null) readyLyricsRes.getOrNull() else state.lyricsData,
                            lyricsLoading = if (readyLyricsRes != null) false else state.lyricsLoading,
                            lyricsError = if (readyLyricsRes != null) {
                                readyLyricsRes.exceptionOrNull()?.let { err ->
                                    ErrorMapper.toUiError(err, "Unable to load lyrics right now.", onlineNow)
                                }
                            } else {
                                state.lyricsError
                            }
                        )
                    }
                }
            }

            if (_state.value.lyricsLoading && sessionId == playbackSessionCounter.get()) {
                val lyricsRes = lyricsDeferred.await()
                if (sessionId == playbackSessionCounter.get()) {
                    val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                    _state.update {
                        it.copy(
                            lyricsData = lyricsRes.getOrNull(),
                            lyricsLoading = false,
                            lyricsError = lyricsRes.exceptionOrNull()?.let { err ->
                                ErrorMapper.toUiError(err, "Unable to load lyrics right now.", onlineNow)
                            }
                        )
                    }
                }
            }
        }
    }

    fun retryLyrics() {
        val track = _state.value.activeTrack ?: return
        val sessionId = playbackSessionCounter.get()
        lyricsRetryJob?.cancel()
        _state.update { it.copy(lyricsLoading = true, lyricsError = null) }
        lyricsRetryJob = scope.launch {
            try {
                val lyrics = repository.getSyncedLyrics(
                    title = track.title,
                    artist = track.artist,
                    videoId = track.videoId,
                    preferredProvider = _state.value.lyricsProvider
                )
                if (sessionId == playbackSessionCounter.get()) {
                    _state.update { it.copy(lyricsData = lyrics, lyricsLoading = false, lyricsError = null) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (sessionId == playbackSessionCounter.get()) {
                    val online = networkMonitor?.checkCurrentConnectivity() ?: true
                    _state.update {
                        it.copy(
                            lyricsLoading = false,
                            lyricsError = ErrorMapper.toUiError(e, "Unable to load lyrics right now.", online)
                        )
                    }
                }
            }
        }
    }

    fun retryMetadata() {
        val track = _state.value.activeTrack ?: return
        val sessionId = playbackSessionCounter.get()
        metadataRetryJob?.cancel()
        _state.update { it.copy(metadataLoading = true, metadataError = null) }
        metadataRetryJob = scope.launch {
            try {
                val meta = repository.getTrackAndArtistMetadata(track.videoId, track.title, track.artist)
                if (sessionId == playbackSessionCounter.get()) {
                    _state.update { it.copy(trackMetadata = meta, metadataLoading = false, metadataError = null) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (sessionId == playbackSessionCounter.get()) {
                    val online = networkMonitor?.checkCurrentConnectivity() ?: true
                    _state.update {
                        it.copy(
                            metadataLoading = false,
                            metadataError = ErrorMapper.toUiError(e, "Unable to load track & artist details.", online)
                        )
                    }
                }
            }
        }
    }

    fun clearPlaybackError() {
        _state.update { it.copy(playbackError = null) }
    }

    fun clearVolumeControlWarning() {
        _state.update { it.copy(volumeControlWarning = null) }
    }

    private suspend fun resolveStreamWithRetry(
        videoId: String,
        title: String,
        artist: String,
        maxRetries: Int = 1,
        forceBypassCache: Boolean = false,
        hintDurationSec: Int? = null
    ): MusicStreamResponse {
        var lastError: Throwable? = null
        val resolveStartMs = SystemClock.elapsedRealtime()
        for (attempt in 0..maxRetries) {
            try {
                val res = repository.getAudioStreams(
                    videoId = videoId,
                    hintTitle = title,
                    hintArtist = artist,
                    bypassCache = forceBypassCache || attempt > 0,
                    hintDurationSec = hintDurationSec
                )
                val elapsedMs = SystemClock.elapsedRealtime() - resolveStartMs
                if (elapsedMs >= SLOW_STREAM_RESOLVE_THRESHOLD_MS) {
                    markSlowNetworkObserved()
                }
                // Return immediately once streams resolve OR if all 4 tiers already ran empty
                return res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                val retryableTransient = ErrorMapper.isTimeoutCause(e) || ErrorMapper.isNetworkCause(e)
                if (!retryableTransient || attempt == maxRetries) throw e
            }
            delay(250L)
        }
        throw lastError ?: IllegalStateException("Stream lookup failed.")
    }

    private fun playResolvedStreamOption(
        track: QueueTrack,
        streamData: MusicStreamResponse,
        streamIdx: Int,
        startPositionMs: Long,
        autoPlay: Boolean = true
    ) {
        val option = streamData.streams.getOrNull(streamIdx) ?: return
        val sessionId = playbackSessionCounter.get()
        val player = currentPlayer()
        if (player == null) {
            isPreparingResolvedStream = false
            pendingPlaybackAction = {
                if (_state.value.activeTrack?.videoId == track.videoId && sessionId == playbackSessionCounter.get()) {
                    playResolvedStreamOption(track, streamData, streamIdx, startPositionMs, autoPlay)
                }
            }
            connectToMediaService()
            controllerConnectTimeoutJob?.cancel()
            controllerConnectTimeoutJob = scope.launch {
                delay(7_000L)
                if (sessionId == playbackSessionCounter.get() && currentPlayer() == null) {
                    pendingPlaybackAction = null
                    _state.update {
                        it.copy(
                            streamLoading = false,
                            isBuffering = false,
                            isPlaying = false,
                            playbackError = PlaybackError(
                                code = PlaybackErrorCode.TIMEOUT,
                                message = "Audio playback service took too long to respond. Tap Retry.",
                                recoverable = true
                            )
                        )
                    }
                    SdMusicPlaybackService.refreshNotification()
                }
            }
            return
        }
        controllerConnectTimeoutJob?.cancel()

        val isOfflineSource = _state.value.isPlayingOffline ||
            option.url.startsWith("file:", ignoreCase = true) ||
            option.url.startsWith("content:", ignoreCase = true)
        val builtMedia = buildPlayableMediaItem(
            track = track,
            option = option,
            details = _state.value.songDetails,
            isOfflineSource = isOfflineSource
        )
        val mediaItem = builtMedia.mediaItem
        val isOnlineProgressive = builtMedia.isOnlineProgressive
        val stableCacheKey = builtMedia.stableCacheKey

        val stBeforePrepare = _state.value
        if (stBeforePrepare.selectedStreamIdx != streamIdx ||
            !stBeforePrepare.isBuffering ||
            stBeforePrepare.isPlayableReady ||
            stBeforePrepare.videoPlaybackError ||
            stBeforePrepare.playbackError != null
        ) {
            _state.update {
                it.copy(
                    selectedStreamIdx = streamIdx,
                    isBuffering = true,
                    isPlayableReady = false,
                    videoPlaybackError = false,
                    playbackError = null
                )
            }
        }
        if (startPositionMs > 0L) {
            lastSeekTargetSec = startPositionMs / 1000.0
            lastSeekElapsedMs = SystemClock.elapsedRealtime()
            isSeekRecoveryPending = true
            seekRecoveryTargetMs = startPositionMs
            seekRecoveryStartedElapsedMs = SystemClock.elapsedRealtime()
        } else {
            clearSeekRecoveryPending()
        }
        val effectiveAutoPlay = autoPlay && !userPausedPlayback
        isPreparingResolvedStream = true
        isErrorRecoveryInFlight = false
        expectingAutoPlay = effectiveAutoPlay
        userPausedPlayback = !effectiveAutoPlay
        MediaCacheProvider.abortActiveCacheWritersForKey(stableCacheKey, track.videoId)
        if (effectiveAutoPlay) {
            // Start the buffering watchdog BEFORE prepare()/play() so any immediate buffering event
            // or session play callback sees an active watchdog and never triggers a self-retry loop.
            // Pass startPositionMs explicitly so the outgoing track's bufferedPosition never poisons progress checks.
            startBufferingWatchdog(
                track = track,
                streamData = streamData,
                streamIdx = streamIdx,
                startPositionMs = startPositionMs,
                sessionId = sessionId,
                initialBufferedPositionMs = startPositionMs
            )
        } else {
            bufferingWatchdogJob?.cancel()
            _state.update { it.copy(isBuffering = false, isPlaying = false) }
        }
        try {
            // Renew foreground and WakeLock/WifiLock strictly in-process when the service is alive
            // so Android 12+ never blocks background startForegroundService() calls during track prepare/fallback.
            if (effectiveAutoPlay && isAppInForeground && !SdMusicPlaybackService.isServiceExplicitlyStarted()) {
                SdMusicPlaybackService.promoteServiceStartedIfNeeded(context, track.title, track.artist)
            }
            SdMusicPlaybackService.onTrackTransitionStarted(context, track.title, track.artist)
            player.volume = 1f
            player.setPlaybackParameters(PlaybackParameters(_state.value.playbackSpeed, _state.value.playbackPitch))
            clearPrequeuedNextTrackFields()
            player.setMediaItem(mediaItem, startPositionMs)
            player.playWhenReady = effectiveAutoPlay
            player.prepare()
            if (effectiveAutoPlay) {
                playPlayerInternally(player, setPlayWhenReady = false)
            } else {
                pausePlayerInternally(player, clearPlayWhenReady = false)
            }
        } catch (t: Throwable) {
            isPreparingResolvedStream = false
            bufferingWatchdogJob?.cancel()
            throw t
        }
        startPositionTicker()
        if (isOnlineProgressive && stableCacheKey != null) {
            scheduleActiveTrackFullCache(track, option, stableCacheKey, sessionId)
        }
    }

    fun currentActiveCacheKey(): String? = cachedFullTrackKey

    fun setAutoSaveSongsConfig(enabled: Boolean, mode: AutoSaveSongsMode) {
        val changed = autoSaveSongsEnabled != enabled || autoSaveSongsMode != mode
        autoSaveSongsEnabled = enabled
        autoSaveSongsMode = mode
        if (enabled && changed) {
            maybeTriggerAutoSaveForActiveTrack()
        }
    }

    private fun maybeTriggerAutoSaveForActiveTrack(forceListened: Boolean = false) {
        if (!autoSaveSongsEnabled) return
        val downloader = offlineDownloadManager ?: return
        val st = _state.value
        if (st.isPlayingOffline) return
        val track = activeTrackCachedItem ?: st.activeTrack ?: return
        val cacheKey = activeTrackCachedKey
        val trackKey = cacheKey ?: "direct:${track.videoId}"
        if (track.videoId != st.activeTrack?.videoId) return
        if (activeTrackAutoSaveDispatchedKey == trackKey) return
        val isFullyCached = st.isActiveTrackCached && !cacheKey.isNullOrBlank()
        if (autoSaveSongsMode == AutoSaveSongsMode.AFTER_30_SECONDS && !forceListened) {
            val listened = if (activeTrackListenedVideoId == track.videoId) activeTrackListenedMs else 0L
            if (listened < AUTO_SAVE_MIN_LISTEN_MS) return
        } else if (!isFullyCached) {
            return
        }
        val optionSnapshot = activeTrackCachedOption
        activeTrackAutoSaveDispatchedKey = trackKey
        autoSaveJob = scope.launch(Dispatchers.IO) {
            if (isFullyCached) {
                val exported = runCatching {
                    downloader.saveCachedTrackToAutoSave(
                        track = track,
                        cacheKey = cacheKey,
                        option = optionSnapshot
                    )
                }.getOrNull()
                if (exported?.isSuccess == true) return@launch
            }
            // Fallback: if a cleaner cleared cacheDir or the stream is not cached,
            // download straight into app-private internal storage (filesDir/sd_auto_saved_audio).
            val preferred = optionSnapshot?.let(::listOf).orEmpty()
            val direct = runCatching {
                downloader.downloadTrackToAutoSave(
                    track = track,
                    preferredStreams = preferred
                )
            }.getOrNull()
            if (direct?.isSuccess != true && activeTrackAutoSaveDispatchedKey == trackKey) {
                activeTrackAutoSaveDispatchedKey = null
            }
        }
    }

    /**
     * After the active online track plays steadily (or immediately in Option 1),
     * quietly caches the full progressive audio file into the shared 500 MB LRU SimpleCache using
     * the stable videoId-based cache key so link expiry and mid-song server stalls cannot interrupt playback.
     */
    private fun scheduleActiveTrackFullCache(
        track: QueueTrack,
        option: MusicAudioStreamOption,
        stableCacheKey: String,
        sessionId: Int
    ) {
        val durationSec = maxOf(track.durationSeconds ?: 0, _progressState.value.durationSec.toInt())
        if (durationSec >= 1200 && !autoSaveSongsEnabled) {
            fullTrackCacheJob?.cancel()
            return
        }
        if (cachedFullTrackKey == stableCacheKey &&
            (fullTrackCacheJob?.isActive == true || _state.value.isActiveTrackCached)
        ) {
            if (_state.value.isActiveTrackCached) {
                activeTrackCachedKey = stableCacheKey
                activeTrackCachedOption = option
                activeTrackCachedItem = track
                maybeTriggerAutoSaveForActiveTrack()
            }
            return
        }
        fullTrackCacheJob?.cancel()
        cachedFullTrackKey = stableCacheKey
        activeTrackCachedKey = stableCacheKey
        activeTrackCachedOption = option
        activeTrackCachedItem = track
        fullTrackCacheJob = scope.launch(Dispatchers.IO) {
            if (repository.isTrackFullyCached(stableCacheKey)) {
                if (sessionId == playbackSessionCounter.get() && _state.value.activeTrack?.videoId == track.videoId) {
                    _state.update { it.copy(isActiveTrackCached = true) }
                    maybeTriggerAutoSaveForActiveTrack()
                }
                return@launch
            }
            delay(FULL_TRACK_CACHE_START_DELAY_MS)
            // Yield bandwidth and SimpleCache span locks to ExoPlayer until 0:00 startup or
            // seek recovery settles cleanly into playable audio (and on slow networks, wait until
            // ExoPlayer builds a comfortable playback cushion ahead).
            var slowYieldWaitedMs = 0L
            while (isActive && sessionId == playbackSessionCounter.get()) {
                val stNow = _state.value
                if (stNow.activeTrack?.videoId != track.videoId || stNow.isPlayingOffline) return@launch
                val basicReady = shouldStartBackgroundCache(
                    hasReachedPlayable = hasCurrentTrackReachedPlayable,
                    streamLoading = stNow.streamLoading,
                    isPreparingResolvedStream = isPreparingResolvedStream,
                    isSeekRecoveryPending = isSeekRecoveryPending,
                    isBuffering = stNow.isBuffering
                )
                if (basicReady) {
                    val isLongAudio = (track.durationSeconds ?: 0) >= 900 ||
                        _progressState.value.durationSec >= 900.0
                    val slowYield = shouldYieldBackgroundCacheForSlowNetwork(
                        isConstrainedNetwork = isConstrainedBandwidthNow() || isLongAudio,
                        bufferedAheadMs = playerBufferedAheadMs(),
                        bufferedPercent = _progressState.value.bufferedPercent
                    )
                    if (!slowYield || slowYieldWaitedMs >= SLOW_NETWORK_MAX_CACHE_YIELD_WAIT_MS) {
                        break
                    }
                    slowYieldWaitedMs += CACHE_YIELD_POLL_INTERVAL_MS
                }
                delay(CACHE_YIELD_POLL_INTERVAL_MS)
            }
            var attempt = 0
            while (isActive && sessionId == playbackSessionCounter.get() && attempt <= FULL_TRACK_CACHE_MAX_RETRIES) {
                if (_state.value.activeTrack?.videoId != track.videoId || _state.value.isPlayingOffline) return@launch
                if (attempt > 0) {
                    var retrySlowWaitMs = 0L
                    while (isActive && sessionId == playbackSessionCounter.get()) {
                        val stNow = _state.value
                        if (stNow.activeTrack?.videoId != track.videoId || stNow.isPlayingOffline) return@launch
                        val basicReady = shouldStartBackgroundCache(
                            hasReachedPlayable = hasCurrentTrackReachedPlayable,
                            streamLoading = stNow.streamLoading,
                            isPreparingResolvedStream = isPreparingResolvedStream,
                            isSeekRecoveryPending = isSeekRecoveryPending,
                            isBuffering = stNow.isBuffering
                        )
                        if (basicReady) {
                            val slowYield = shouldYieldBackgroundCacheForSlowNetwork(
                                isConstrainedNetwork = isConstrainedBandwidthNow(),
                                bufferedAheadMs = playerBufferedAheadMs(),
                                bufferedPercent = _progressState.value.bufferedPercent
                            )
                            if (!slowYield || retrySlowWaitMs >= SLOW_NETWORK_MAX_CACHE_YIELD_WAIT_MS) {
                                break
                            }
                            retrySlowWaitMs += CACHE_YIELD_POLL_INTERVAL_MS
                        }
                        delay(CACHE_YIELD_POLL_INTERVAL_MS)
                    }
                }
                if (repository.isTrackFullyCached(stableCacheKey)) {
                    _state.update { it.copy(isActiveTrackCached = true) }
                    maybeTriggerAutoSaveForActiveTrack()
                    return@launch
                }
                val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                if (!onlineNow) {
                    if (attempt >= FULL_TRACK_CACHE_MAX_RETRIES) return@launch
                    attempt += 1
                    delay(FULL_TRACK_CACHE_RETRY_DELAY_MS * attempt)
                    continue
                }
                val completed = try {
                    repository.cacheFullTrackStream(videoId = track.videoId, option = option)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (completed) {
                    if (sessionId == playbackSessionCounter.get() && _state.value.activeTrack?.videoId == track.videoId) {
                        _state.update { it.copy(isActiveTrackCached = true) }
                        maybeTriggerAutoSaveForActiveTrack()
                    }
                    return@launch
                }
                attempt += 1
                if (attempt <= FULL_TRACK_CACHE_MAX_RETRIES) {
                    delay(FULL_TRACK_CACHE_RETRY_DELAY_MS * attempt)
                }
            }
        }
    }

    private fun reprioritizeCacheForSeek(targetMs: Long, durationMs: Long) {
        val st = _state.value
        if (st.isPlayingOffline || st.isActiveTrackCached || targetMs <= 0L || durationMs <= 0L) return
        val durationSec = maxOf(st.activeTrack?.durationSeconds ?: 0, (durationMs / 1000L).toInt())
        if (durationSec >= 1200 && !autoSaveSongsEnabled) return
        val cacheKey = activeTrackCachedKey ?: return
        val option = activeTrackCachedOption ?: return
        val track = activeTrackCachedItem ?: return
        if (track.videoId != st.activeTrack?.videoId) return
        if (lastSeekCacheTargetMs >= 0L &&
            abs(targetMs - lastSeekCacheTargetMs) < 1_500L &&
            fullTrackCacheJob?.isActive == true
        ) {
            return
        }
        val sessionId = playbackSessionCounter.get()
        lastSeekCacheTargetMs = targetMs
        fullTrackCacheJob?.cancel()
        fullTrackCacheJob = scope.launch(Dispatchers.IO) {
            if (repository.isTrackFullyCached(cacheKey)) {
                if (sessionId == playbackSessionCounter.get() && _state.value.activeTrack?.videoId == track.videoId) {
                    _state.update { it.copy(isActiveTrackCached = true) }
                    maybeTriggerAutoSaveForActiveTrack()
                }
                return@launch
            }
            // Let ExoPlayer exclusively fetch and decode the seek target first without any
            // background CacheWriter competing on SimpleCache spans or HTTP bandwidth.
            var seekSlowWaitMs = 0L
            while (isActive && sessionId == playbackSessionCounter.get()) {
                val stNow = _state.value
                if (stNow.activeTrack?.videoId != track.videoId || stNow.isPlayingOffline) return@launch
                val basicReady = shouldStartBackgroundCache(
                    hasReachedPlayable = hasCurrentTrackReachedPlayable,
                    streamLoading = stNow.streamLoading,
                    isPreparingResolvedStream = isPreparingResolvedStream,
                    isSeekRecoveryPending = isSeekRecoveryPending,
                    isBuffering = stNow.isBuffering
                )
                if (basicReady) {
                    val slowYield = shouldYieldBackgroundCacheForSlowNetwork(
                        isConstrainedNetwork = isConstrainedBandwidthNow(),
                        bufferedAheadMs = playerBufferedAheadMs(),
                        bufferedPercent = _progressState.value.bufferedPercent
                    )
                    if (!slowYield || seekSlowWaitMs >= SLOW_NETWORK_MAX_CACHE_YIELD_WAIT_MS) {
                        break
                    }
                    seekSlowWaitMs += CACHE_YIELD_POLL_INTERVAL_MS
                }
                delay(CACHE_YIELD_POLL_INTERVAL_MS)
            }
            val frontierMs = (_progressState.value.bufferedPercent.toDouble() * durationMs.toDouble())
                .toLong()
                .coerceIn(0L, durationMs)
            val cacheAheadMs = (maxOf(targetMs, frontierMs.coerceAtMost(targetMs + 30_000L)) + 2_000L)
                .coerceAtMost((durationMs - 500L).coerceAtLeast(targetMs))
            var attempt = 0
            while (isActive && sessionId == playbackSessionCounter.get() && attempt <= FULL_TRACK_CACHE_MAX_RETRIES) {
                if (_state.value.activeTrack?.videoId != track.videoId || _state.value.isPlayingOffline) return@launch
                if (attempt > 0) {
                    var retrySeekSlowWaitMs = 0L
                    while (isActive && sessionId == playbackSessionCounter.get()) {
                        val stNow = _state.value
                        if (stNow.activeTrack?.videoId != track.videoId || stNow.isPlayingOffline) return@launch
                        val basicReady = shouldStartBackgroundCache(
                            hasReachedPlayable = hasCurrentTrackReachedPlayable,
                            streamLoading = stNow.streamLoading,
                            isPreparingResolvedStream = isPreparingResolvedStream,
                            isSeekRecoveryPending = isSeekRecoveryPending,
                            isBuffering = stNow.isBuffering
                        )
                        if (basicReady) {
                            val slowYield = shouldYieldBackgroundCacheForSlowNetwork(
                                isConstrainedNetwork = isConstrainedBandwidthNow(),
                                bufferedAheadMs = playerBufferedAheadMs(),
                                bufferedPercent = _progressState.value.bufferedPercent
                            )
                            if (!slowYield || retrySeekSlowWaitMs >= SLOW_NETWORK_MAX_CACHE_YIELD_WAIT_MS) {
                                break
                            }
                            retrySeekSlowWaitMs += CACHE_YIELD_POLL_INTERVAL_MS
                        }
                        delay(CACHE_YIELD_POLL_INTERVAL_MS)
                    }
                }
                if (repository.isTrackFullyCached(cacheKey)) {
                    _state.update { it.copy(isActiveTrackCached = true) }
                    maybeTriggerAutoSaveForActiveTrack()
                    return@launch
                }
                val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                if (!onlineNow) {
                    if (attempt >= FULL_TRACK_CACHE_MAX_RETRIES) return@launch
                    attempt += 1
                    delay(FULL_TRACK_CACHE_RETRY_DELAY_MS * attempt)
                    continue
                }
                val completed = try {
                    repository.cacheFullTrackStream(
                        videoId = track.videoId,
                        option = option,
                        priorityStartPositionMs = cacheAheadMs,
                        trackDurationMs = durationMs
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (completed) {
                    if (sessionId == playbackSessionCounter.get() && _state.value.activeTrack?.videoId == track.videoId) {
                        _state.update { it.copy(isActiveTrackCached = true) }
                        maybeTriggerAutoSaveForActiveTrack()
                    }
                    return@launch
                }
                attempt += 1
                if (attempt <= FULL_TRACK_CACHE_MAX_RETRIES) {
                    delay(FULL_TRACK_CACHE_RETRY_DELAY_MS * attempt)
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun buildTrackMediaMetadata(
        track: QueueTrack,
        details: MusicSongDetails?
    ): MediaMetadata {
        val resolvedTitle = details?.title?.takeIf { it.isNotBlank() } ?: track.title
        val resolvedArtist = details?.artists?.takeIf { it.isNotEmpty() }?.displayNames(track.artist)
            ?: track.artist
        val resolvedAlbum = details?.album?.name?.takeIf { it.isNotBlank() }
            ?: track.album?.name?.takeIf { it.isNotBlank() }
            ?: "SD MUSIC"
        val resolvedArtwork = details?.thumbnail?.takeIf { it.isNotBlank() }
            ?: track.thumbnail
        val resolvedDurationSec = details?.durationSeconds
            ?: _state.value.streamData?.durationSeconds
            ?: _progressState.value.durationSec.toInt().takeIf { it > 0 }

        return MediaMetadata.Builder()
            .setTitle(resolvedTitle)
            .setDisplayTitle(resolvedTitle)
            .setArtist(resolvedArtist)
            .setAlbumArtist(resolvedArtist)
            .setSubtitle(resolvedArtist)
            .setAlbumTitle(resolvedAlbum)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .apply {
                if (resolvedDurationSec != null && resolvedDurationSec > 0) {
                    setDurationMs(resolvedDurationSec * 1000L)
                }
                if (resolvedArtwork.isNotBlank()) {
                    runCatching { Uri.parse(resolvedArtwork) }.getOrNull()?.let { setArtworkUri(it) }
                }
            }
            .build()
    }

    /**
     * Immediately updates the MediaSession notification's metadata to the incoming track while its
     * stream URL is resolving, preserving the existing ExoPlayer localConfiguration/mediaId so the
     * MediaSession stays active without flickering or triggering stale track events.
     */
    private fun updateTransitioningMediaSessionMetadata(nextTrack: QueueTrack) {
        val player = SdMusicPlaybackService.activePlayerFlow.value ?: return
        val currentItem = player.currentMediaItem ?: return
        if (currentItem.localConfiguration == null) return
        val currentIdx = player.currentMediaItemIndex
        if (currentIdx < 0 || currentIdx >= player.mediaItemCount) return
        val nextMetadata = buildTrackMediaMetadata(nextTrack, details = null)
        val currentMeta = currentItem.mediaMetadata
        val metaChanged = currentMeta.title != nextMetadata.title ||
            currentMeta.artist != nextMetadata.artist ||
            currentMeta.artworkUri != nextMetadata.artworkUri
        if (metaChanged) {
            val updatedItem = currentItem.buildUpon()
                .setMediaMetadata(nextMetadata)
                .build()
            runCatching { player.replaceMediaItem(currentIdx, updatedItem) }
        }
    }

    private fun updateActiveMediaSessionMetadata(
        track: QueueTrack,
        details: MusicSongDetails
    ) {
        if (isPreparingResolvedStream) return
        // Only update via the in-process Player so MediaItem.localConfiguration (stream URI) is preserved
        val player = SdMusicPlaybackService.activePlayerFlow.value ?: return
        val currentItem = player.currentMediaItem ?: return
        if (currentItem.mediaId != track.videoId) return
        if (currentItem.localConfiguration == null) return
        val currentIdx = player.currentMediaItemIndex
        if (currentIdx < 0 || currentIdx >= player.mediaItemCount) return
        val enrichedMetadata = buildTrackMediaMetadata(track, details)
        if (currentItem.mediaMetadata == enrichedMetadata) return
        val updatedItem = currentItem.buildUpon()
            .setMediaMetadata(enrichedMetadata)
            .build()
        runCatching { player.replaceMediaItem(currentIdx, updatedItem) }
        SdMusicPlaybackService.refreshNotification()
    }

    private fun startBufferingWatchdog(
        track: QueueTrack,
        streamData: MusicStreamResponse,
        streamIdx: Int,
        startPositionMs: Long,
        sessionId: Int,
        initialBufferedPositionMs: Long? = null
    ) {
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogJob = scope.launch {
            var lastBufferedPositionMs = initialWatchdogBufferedPositionMs(
                targetPositionMs = startPositionMs,
                rawBufferedPositionMs = initialBufferedPositionMs ?: rawPlayer()?.bufferedPosition
            )
            var waitCyclesUsed = 0
            var progressExtensionsUsed = 0
            delay(NEW_TRACK_BUFFERING_WATCHDOG_TIMEOUT_MS)
            var st = _state.value
            var isOnline = networkMonitor?.checkCurrentConnectivity() ?: true
            while (true) {
                if (sessionId != playbackSessionCounter.get()) return@launch
                st = _state.value
                if (st.activeTrack?.videoId != track.videoId) return@launch
                val livePlayer = currentPlayer()
                val inspectPlayer = rawPlayer(livePlayer)
                if (inspectPlayer != null && (inspectPlayer.isPlaying || inspectPlayer.playbackState == Player.STATE_READY)) {
                    isPreparingResolvedStream = false
                    if (!inspectPlayer.isPlaying &&
                        livePlayer != null &&
                        expectingAutoPlay &&
                        !userPausedPlayback
                    ) {
                        livePlayer.volume = 1f
                        playPlayerInternally(livePlayer, setPlayWhenReady = true)
                    }
                    syncPlaybackStateFromController()
                    return@launch
                }
                if (st.isPlayableReady || st.isPlaying || !st.isBuffering) {
                    isPreparingResolvedStream = false
                    return@launch
                }
                isOnline = networkMonitor?.checkCurrentConnectivity() ?: true
                val bufferedPositionMs = max(0L, inspectPlayer?.bufferedPosition ?: 0L)
                val madeProgress = bufferedPositionMs > lastBufferedPositionMs + 512L
                val isLongOrManifest = (track.durationSeconds ?: 0) >= 900 ||
                    _progressState.value.durationSec >= 900.0 ||
                    streamData.streams.getOrNull(streamIdx)?.let(::isAdaptiveManifestStream) == true
                val maxWaitCycles = if (isLongOrManifest) 4 else MAX_SEEK_BUFFERING_WAIT_CYCLES
                val maxProgressExt = if (isLongOrManifest) 12 else MAX_SEEK_BUFFER_PROGRESS_EXTENSIONS
                if (shouldDeferBufferingTimeout(
                        isOnline = isOnline,
                        isPlayWhenReady = inspectPlayer?.playWhenReady == true,
                        bufferedPositionMs = bufferedPositionMs,
                        lastBufferedPositionMs = lastBufferedPositionMs,
                        waitCyclesUsed = waitCyclesUsed,
                        progressExtensionsUsed = progressExtensionsUsed,
                        maxWaitCycles = maxWaitCycles,
                        maxProgressExtensions = maxProgressExt
                    )
                ) {
                    if (madeProgress && progressExtensionsUsed < maxProgressExt) {
                        lastBufferedPositionMs = bufferedPositionMs
                        progressExtensionsUsed += 1
                    } else {
                        waitCyclesUsed += 1
                    }
                    delay(SEEK_SLOW_NETWORK_EXTRA_WAIT_MS)
                    continue
                }
                break
            }

            val livePlayer = currentPlayer()
            val inspectPlayer = rawPlayer(livePlayer)
            val failedOption = streamData.streams.getOrNull(streamIdx)
            if (failedOption != null) {
                failedStreamUrls.add(failedOption.url)
                if (!hasUntriedDistinctHostForSource(streamData.streams, failedOption.source)) {
                    failedStreamSources.add(failedOption.source)
                }
            }
            if (!isOnline && !st.isPlayingOffline) {
                delay(OFFLINE_RECHECK_DELAY_MS)
                if (sessionId != playbackSessionCounter.get()) return@launch
                isOnline = networkMonitor?.checkCurrentConnectivity() ?: true
            }
            val resumeMs = inspectPlayer?.currentPosition?.coerceAtLeast(startPositionMs) ?: startPositionMs
            val nextIdx = if (isOnline) pickNextFallbackStreamIndex(streamData.streams, streamIdx) else null
            if (nextIdx != null) {
                attemptedFallbackStreamIndices.add(nextIdx)
                playResolvedStreamOption(track, streamData, nextIdx, resumeMs)
                return@launch
            }

            val recoveryAction = shouldSmartRetryOrAdvance(isOnline = isOnline, isOfflineTrack = st.isPlayingOffline)
            if (isOnline && !st.isPlayingOffline && recoveryAction == SmartRecoveryAction.AUTO_RETRY_ONCE && canAttemptExpiredUrlRefresh()) {
                smartAutoRetryCount += 1
                markExpiredUrlRefreshAttempted()
                repository.evictStreamCache(track.videoId)
                val excludedUrlsSnapshot = failedStreamUrls.toSet()
                val excludedSourcesSnapshot = failedStreamSources.toSet()
                _state.update { it.copy(streamLoading = true, isBuffering = true, playbackError = null) }
                val fresh = runCatching {
                    withTimeoutOrNull(15_000L) {
                        repository.getAudioStreams(
                            videoId = track.videoId,
                            hintTitle = track.title,
                            hintArtist = track.artist,
                            bypassCache = true,
                            hintDurationSec = track.durationSeconds,
                            excludeUrls = excludedUrlsSnapshot,
                            excludeSources = excludedSourcesSnapshot,
                            preferAlternateClientOrder = true
                        )
                    }
                }.getOrNull()
                if (sessionId != playbackSessionCounter.get()) return@launch
                if (fresh != null && fresh.streams.isNotEmpty()) {
                    attemptedFallbackStreamIndices.clear()
                    val chosenIdx = fresh.streams.indices
                        .firstOrNull {
                            fresh.streams[it].url !in excludedUrlsSnapshot &&
                                fresh.streams[it].source !in excludedSourcesSnapshot
                        }
                        ?: fresh.streams.indices.firstOrNull { fresh.streams[it].url !in excludedUrlsSnapshot }
                        ?: 0
                    attemptedFallbackStreamIndices.add(chosenIdx)
                    _state.update {
                        it.copy(
                            streamData = fresh,
                            selectedStreamIdx = chosenIdx,
                            streamLoading = false
                        )
                    }
                    playResolvedStreamOption(track, fresh, chosenIdx, resumeMs)
                    return@launch
                }
            }

            if (isOnline && !st.isPlayingOffline && canAutoSkipToNextTrack()) {
                consecutiveAutoSkipCount += 1
                playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                return@launch
            }

            if (!st.isPlayingOffline && !userPausedPlayback && !isListenTogetherGuest) {
                if (!isOnline) {
                    pausedForNetworkDrop = true
                }
                scheduleOfflineReconnectCheck(track.videoId, playbackSessionCounter.get(), allowOnlineRetry = isOnline)
            }
            isPreparingResolvedStream = false
            // Pause (not stop) so ExoPlayer preserves the active MediaItem & pinned notification on timeout.
            pausePlayerInternally(livePlayer, clearPlayWhenReady = true)
            _state.update {
                it.copy(
                    streamLoading = false,
                    isBuffering = false,
                    isPlaying = false,
                    playbackError = PlaybackError(
                        code = PlaybackErrorCode.TIMEOUT,
                        message = if (isOnline) {
                            "Audio stream stalled while buffering. Tap Retry or skip to the next track."
                        } else {
                            "No internet connection. Reconnect and tap Retry."
                        },
                        recoverable = true
                    )
                )
            }
            SdMusicPlaybackService.refreshNotification()
        }
    }

    private fun startSeekBufferingWatchdog(
        track: QueueTrack,
        targetPositionMs: Long,
        sessionId: Int
    ) {
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogJob = scope.launch {
            var lastBufferedPositionMs = initialWatchdogBufferedPositionMs(
                targetPositionMs = targetPositionMs,
                rawBufferedPositionMs = rawPlayer()?.bufferedPosition
            )
            var waitCyclesUsed = 0
            var progressExtensionsUsed = 0
            // After the 6s smooth lock-screen seek window, refresh notification if still buffering.
            delay(SEEK_SMOOTH_LOCKSCREEN_MS)
            if (sessionId != playbackSessionCounter.get()) return@launch
            val postMaskPlayer = rawPlayer()
            if (postMaskPlayer != null && postMaskPlayer.playbackState == Player.STATE_BUFFERING && postMaskPlayer.playWhenReady) {
                SdMusicPlaybackService.refreshNotification()
            }
            // Wait slightly longer; if 0 bytes arrived at the target seek offset, issue a gentle
            // Range re-kick before waiting the remaining initial watchdog window.
            delay(SEEK_STALL_REKICK_DELAY_MS)
            if (sessionId != playbackSessionCounter.get()) return@launch
            val midPlayer = currentPlayer()
            val midInspect = rawPlayer(midPlayer) ?: midPlayer
            val onlineMid = networkMonitor?.checkCurrentConnectivity() ?: true
            if (midPlayer != null &&
                midInspect != null &&
                onlineMid &&
                isSeekRecoveryPending &&
                seekRecoveryTargetMs != null &&
                midInspect.playbackState == Player.STATE_BUFFERING &&
                midInspect.playWhenReady &&
                max(0L, midInspect.bufferedPosition) <= targetPositionMs + 512L &&
                _state.value.activeTrack?.videoId == track.videoId
            ) {
                suppressNextExternalSeekCallback = true
                try {
                    midPlayer.seekTo(targetPositionMs)
                } finally {
                    suppressNextExternalSeekCallback = false
                }
            }
            val remainingInitialWaitMs = (
                SEEK_BUFFERING_WATCHDOG_TIMEOUT_MS - SEEK_SMOOTH_LOCKSCREEN_MS - SEEK_STALL_REKICK_DELAY_MS
                ).coerceAtLeast(0L)
            if (remainingInitialWaitMs > 0L) {
                delay(remainingInitialWaitMs)
            }
            var isOnline = networkMonitor?.checkCurrentConnectivity() ?: true
            var st = _state.value
            while (true) {
                if (sessionId != playbackSessionCounter.get()) return@launch
                st = _state.value
                if (st.activeTrack?.videoId != track.videoId) return@launch
                val livePlayer = currentPlayer() ?: return@launch
                val inspectPlayer = rawPlayer(livePlayer) ?: livePlayer
                if (inspectPlayer.isPlaying ||
                    !inspectPlayer.playWhenReady ||
                    (inspectPlayer.playbackState == Player.STATE_READY && !isSeekRecoveryPending)
                ) {
                    midSongBufferingStartedElapsedMs = 0L
                    clearSeekRecoveryPending()
                    syncPlaybackStateFromController()
                    return@launch
                }
                if (inspectPlayer.playbackState == Player.STATE_READY &&
                    inspectPlayer.playWhenReady &&
                    !inspectPlayer.isPlaying &&
                    inspectPlayer.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
                ) {
                    livePlayer.volume = 1f
                    runCatching { playPlayerInternally(livePlayer, setPlayWhenReady = true) }
                }
                isOnline = networkMonitor?.checkCurrentConnectivity() ?: true
                val bufferedPositionMs = max(0L, inspectPlayer.bufferedPosition)
                val madeProgress = bufferedPositionMs > lastBufferedPositionMs + 512L
                val isLongOrManifest = (track.durationSeconds ?: 0) >= 900 ||
                    _progressState.value.durationSec >= 900.0 ||
                    st.streamData?.streams?.getOrNull(st.selectedStreamIdx)?.let(::isAdaptiveManifestStream) == true
                val maxWaitCycles = if (isLongOrManifest) 4 else MAX_SEEK_BUFFERING_WAIT_CYCLES
                val maxProgressExt = if (isLongOrManifest) 12 else MAX_SEEK_BUFFER_PROGRESS_EXTENSIONS
                if (shouldDeferBufferingTimeout(
                        isOnline = isOnline,
                        isPlayWhenReady = livePlayer.playWhenReady,
                        bufferedPositionMs = bufferedPositionMs,
                        lastBufferedPositionMs = lastBufferedPositionMs,
                        waitCyclesUsed = waitCyclesUsed,
                        progressExtensionsUsed = progressExtensionsUsed,
                        maxWaitCycles = maxWaitCycles,
                        maxProgressExtensions = maxProgressExt
                    )
                ) {
                    if (madeProgress && progressExtensionsUsed < maxProgressExt) {
                        lastBufferedPositionMs = bufferedPositionMs
                        progressExtensionsUsed += 1
                    } else {
                        waitCyclesUsed += 1
                    }
                    delay(SEEK_SLOW_NETWORK_EXTRA_WAIT_MS)
                    continue
                }
                break
            }
            val livePlayer = currentPlayer() ?: return@launch
            val streamData = st.streamData
            if (isOnline && streamData != null) {
                val failedOption = streamData.streams.getOrNull(st.selectedStreamIdx)
                if (failedOption != null) {
                    failedStreamUrls.add(failedOption.url)
                    if (!hasUntriedDistinctHostForSource(streamData.streams, failedOption.source)) {
                        failedStreamSources.add(failedOption.source)
                    }
                }
                val nextIdx = pickNextFallbackStreamIndex(streamData.streams, st.selectedStreamIdx)
                if (nextIdx != null) {
                    attemptedFallbackStreamIndices.add(nextIdx)
                    playResolvedStreamOption(track, streamData, nextIdx, targetPositionMs)
                    return@launch
                }
                val recoveryAction = shouldSmartRetryOrAdvance(isOnline = isOnline, isOfflineTrack = st.isPlayingOffline)
                if (!st.isPlayingOffline && recoveryAction == SmartRecoveryAction.AUTO_RETRY_ONCE && canAttemptExpiredUrlRefresh()) {
                    smartAutoRetryCount += 1
                    markExpiredUrlRefreshAttempted()
                    repository.evictStreamCache(track.videoId)
                    val excludedUrlsSnapshot = failedStreamUrls.toSet()
                    val excludedSourcesSnapshot = failedStreamSources.toSet()
                    _state.update { it.copy(streamLoading = true, isBuffering = true, playbackError = null) }
                    val fresh = runCatching {
                        withTimeoutOrNull(15_000L) {
                            repository.getAudioStreams(
                                videoId = track.videoId,
                                hintTitle = track.title,
                                hintArtist = track.artist,
                                bypassCache = true,
                                hintDurationSec = track.durationSeconds,
                                excludeUrls = excludedUrlsSnapshot,
                                excludeSources = excludedSourcesSnapshot,
                                preferAlternateClientOrder = true
                            )
                        }
                    }.getOrNull()
                    if (sessionId != playbackSessionCounter.get()) return@launch
                    if (fresh != null && fresh.streams.isNotEmpty()) {
                        attemptedFallbackStreamIndices.clear()
                        val chosenIdx = fresh.streams.indices
                            .firstOrNull {
                                fresh.streams[it].url !in excludedUrlsSnapshot &&
                                    fresh.streams[it].source !in excludedSourcesSnapshot
                            }
                            ?: fresh.streams.indices.firstOrNull { fresh.streams[it].url !in excludedUrlsSnapshot }
                            ?: 0
                        attemptedFallbackStreamIndices.add(chosenIdx)
                        _state.update {
                            it.copy(
                                streamData = fresh,
                                selectedStreamIdx = chosenIdx,
                                streamLoading = false
                            )
                        }
                        playResolvedStreamOption(track, fresh, chosenIdx, targetPositionMs)
                        return@launch
                    }
                }
                if (shouldSmartRetryOrAdvance(isOnline = isOnline, isOfflineTrack = st.isPlayingOffline) == SmartRecoveryAction.SKIP_TO_NEXT &&
                    canAutoSkipToNextTrack()
                ) {
                    clearSeekRecoveryPending()
                    consecutiveAutoSkipCount += 1
                    playNextTrack(fromAutoEnd = false, isAutoSkip = true)
                    return@launch
                }
            }
            if (!st.isPlayingOffline && !userPausedPlayback && !isListenTogetherGuest) {
                if (!isOnline) {
                    pausedForNetworkDrop = true
                }
                scheduleOfflineReconnectCheck(track.videoId, playbackSessionCounter.get(), allowOnlineRetry = isOnline)
            }
            isPreparingResolvedStream = false
            clearSeekRecoveryPending()
            pausePlayerInternally(livePlayer, clearPlayWhenReady = true)
            _state.update {
                it.copy(
                    streamLoading = false,
                    isBuffering = false,
                    isPlaying = false,
                    playbackError = PlaybackError(
                        code = PlaybackErrorCode.TIMEOUT,
                        message = if (isOnline) {
                            "Seeking stalled on this stream. Tap Retry or skip to continue."
                        } else {
                            "No internet connection. Reconnect and tap Retry."
                        },
                        recoverable = true
                    )
                )
            }
            SdMusicPlaybackService.refreshNotification()
        }
    }

    private data class BuiltPlayableMedia(
        val mediaItem: MediaItem,
        val isOnlineProgressive: Boolean,
        val stableCacheKey: String?
    )

    @OptIn(UnstableApi::class)
    private fun buildPlayableMediaItem(
        track: QueueTrack,
        option: MusicAudioStreamOption,
        details: MusicSongDetails? = null,
        isOfflineSource: Boolean
    ): BuiltPlayableMedia {
        val metadata = buildTrackMediaMetadata(track, details)
        val mediaItemBuilder = MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(option.url)
            .setMediaMetadata(metadata)

        val manifestMime = resolveAdaptiveManifestMimeType(option.mimeType, option.url)
        manifestMime?.let { mediaItemBuilder.setMimeType(it) }
        val isOnlineProgressive = !isOfflineSource &&
            !option.url.startsWith("file:", ignoreCase = true) &&
            !option.url.startsWith("content:", ignoreCase = true) &&
            manifestMime == null
        val stableCacheKey = if (isOnlineProgressive) {
            MediaCacheProvider.buildStableCacheKey(
                videoId = track.videoId,
                itag = option.itag,
                mimeType = option.mimeType
            )
        } else {
            null
        }
        if (stableCacheKey != null) {
            mediaItemBuilder.setCustomCacheKey(stableCacheKey)
        }
        return BuiltPlayableMedia(
            mediaItem = mediaItemBuilder.build(),
            isOnlineProgressive = isOnlineProgressive,
            stableCacheKey = stableCacheKey
        )
    }

    private fun canPrequeueNextTrack(): Boolean {
        val st = _state.value
        return !userPausedPlayback &&
            !isListenTogetherGuest &&
            !st.sleepTimerEndOfTrack &&
            st.repeatMode != RepeatMode.ONE
    }

    private fun clearPrequeuedNextTrackFields() {
        prequeuedNextTrack = null
        prequeuedNextStreamData = null
        prequeuedNextStreamIdx = 0
        prequeuedNextIsOffline = false
        prequeuedNextShuffleIdx = null
        prequeuedNextResolvedElapsedMs = 0L
    }

    internal fun isPrequeuedNextUrlStale(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        return prequeuedNextTrack != null &&
            !prequeuedNextIsOffline &&
            prequeuedNextResolvedElapsedMs > 0L &&
            nowElapsedMs - prequeuedNextResolvedElapsedMs > PREQUEUED_URL_STALE_MS
    }

    internal fun shouldRefreshStalePrequeueInPlace(
        rawPosMs: Long,
        durationMs: Long,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        if (!isPrequeuedNextUrlStale(nowElapsedMs)) return false
        if (durationMs > 0L && durationMs != C.TIME_UNSET && (durationMs - rawPosMs) <= PREQUEUE_IN_PLACE_REFRESH_MIN_REMAINING_MS) {
            return false
        }
        return true
    }

    private fun maybeMaintainBackgroundPrequeue(
        rawPosMs: Long,
        durationMs: Long,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ) {
        val st = _state.value
        if (st.activeTrack == null || st.streamLoading || isPreparingResolvedStream || !canPrequeueNextTrack()) return
        if (prefetchJob?.isActive == true) return
        if (nowElapsedMs - lastAutoPrequeueMaintenanceElapsedMs < PREQUEUE_MAINTENANCE_COOLDOWN_MS) return
        val hasUpcoming = st.queue.size > 1 || (st.endlessQueue && !isListenTogetherGuest && st.queue.isNotEmpty())
        if (!hasUpcoming) return
        val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
        if (!onlineNow) return
        when {
            prequeuedNextTrack == null -> {
                lastAutoPrequeueMaintenanceElapsedMs = nowElapsedMs
                preResolveQueueNeighbors(st.queue, st.currentTrackIndex)
            }
            shouldRefreshStalePrequeueInPlace(rawPosMs, durationMs, nowElapsedMs) -> {
                lastAutoPrequeueMaintenanceElapsedMs = nowElapsedMs
                preResolveQueueNeighbors(st.queue, st.currentTrackIndex, forceBypassCache = true)
            }
        }
    }

    internal fun ensureNextTrackPrequeuedIfMissing(forceRefreshIfStale: Boolean = false) {
        val st = _state.value
        if (st.activeTrack == null || st.streamLoading || isPreparingResolvedStream || !canPrequeueNextTrack()) return
        val staleOnline = forceRefreshIfStale && isPrequeuedNextUrlStale()
        if (staleOnline) {
            clearPrequeuedNextTrack(removeFromPlayer = true)
        }
        if (prequeuedNextTrack == null && prefetchJob?.isActive != true) {
            preResolveQueueNeighbors(st.queue, st.currentTrackIndex, forceBypassCache = staleOnline)
        }
    }

    internal fun clearPrequeuedNextTrack(removeFromPlayer: Boolean = true) {
        clearPrequeuedNextTrackFields()
        if (!removeFromPlayer) return
        val action = Runnable {
            val player = SdMusicPlaybackService.activePlayerFlow.value ?: currentPlayer() ?: return@Runnable
            val inspect = rawPlayer(player) ?: player
            if (inspect.currentMediaItemIndex == 0 && inspect.mediaItemCount > 1) {
                runCatching { player.removeMediaItems(1, inspect.mediaItemCount) }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }

    private suspend fun syncPrequeuedNextMediaItemInPlayer(
        expectedActiveTrackId: String,
        nextTrack: QueueTrack,
        nextStreamData: MusicStreamResponse,
        nextStreamIdx: Int,
        isOfflineSource: Boolean,
        nextQueueIdx: Int?,
        sessionId: Int
    ) {
        val option = nextStreamData.streams.getOrNull(nextStreamIdx) ?: return
        val builtMedia = buildPlayableMediaItem(
            track = nextTrack,
            option = option,
            details = null,
            isOfflineSource = isOfflineSource
        )
        withContext(Dispatchers.Main.immediate) {
            if (sessionId != playbackSessionCounter.get()) return@withContext
            if (!canPrequeueNextTrack()) return@withContext
            val activeNow = _state.value.activeTrack?.videoId ?: return@withContext
            if (activeNow != expectedActiveTrackId) return@withContext
            val player = SdMusicPlaybackService.activePlayerFlow.value ?: currentPlayer() ?: return@withContext
            val inspect = rawPlayer(player) ?: player
            if (inspect.currentMediaItemIndex > 0 && inspect.currentMediaItem?.mediaId == expectedActiveTrackId) {
                runCatching { player.removeMediaItems(0, inspect.currentMediaItemIndex) }
            }
            if (inspect.mediaItemCount == 0 ||
                inspect.currentMediaItem?.mediaId != expectedActiveTrackId ||
                inspect.currentMediaItemIndex != 0 ||
                inspect.playbackState == Player.STATE_ENDED ||
                inspect.playbackState == Player.STATE_IDLE
            ) {
                return@withContext
            }
            prequeuedNextTrack = nextTrack
            prequeuedNextStreamData = nextStreamData
            prequeuedNextStreamIdx = nextStreamIdx
            prequeuedNextIsOffline = isOfflineSource
            prequeuedNextShuffleIdx = nextQueueIdx
            prequeuedNextResolvedElapsedMs = SystemClock.elapsedRealtime()
            runCatching {
                when {
                    player.mediaItemCount == 1 -> player.addMediaItem(1, builtMedia.mediaItem)
                    player.mediaItemCount > 1 && (
                        player.getMediaItemAt(1).mediaId != nextTrack.videoId ||
                            player.getMediaItemAt(1).localConfiguration?.uri?.toString() != option.url
                        ) -> {
                        player.replaceMediaItem(1, builtMedia.mediaItem)
                        if (player.mediaItemCount > 2) {
                            player.removeMediaItems(2, player.mediaItemCount)
                        }
                    }
                }
            }.onFailure {
                clearPrequeuedNextTrackFields()
            }
        }
    }

    internal fun handleAutoTransitionToPrequeuedTrack(mediaItem: MediaItem): Boolean {
        val nextTrack = prequeuedNextTrack ?: return false
        if (mediaItem.mediaId != nextTrack.videoId) return false
        val nextStreamData = prequeuedNextStreamData ?: return false
        val nextStreamIdx = prequeuedNextStreamIdx
        val nextIsOffline = prequeuedNextIsOffline
        val preferredIdx = prequeuedNextShuffleIdx
        val isStaleOnlinePrequeue = !nextIsOffline && isPrequeuedNextUrlStale()
        val nextOption = nextStreamData.streams.getOrNull(nextStreamIdx) ?: return false

        val preInspectPlayer = rawPlayer(SdMusicPlaybackService.activePlayerFlow.value ?: currentPlayer())
        if (isStaleOnlinePrequeue && preInspectPlayer?.isPlaying != true) {
            // URL expired while waiting in prequeue; immediately re-resolve a fresh URL instead of stalling.
            val curQueue = _state.value.queue
            val resolvedIdx = when {
                preferredIdx != null && preferredIdx in curQueue.indices && curQueue[preferredIdx].videoId == nextTrack.videoId -> preferredIdx
                else -> curQueue.indexOfFirst { it.videoId == nextTrack.videoId }.takeIf { it >= 0 } ?: _state.value.currentTrackIndex
            }
            maybeTriggerAutoSaveForActiveTrack(forceListened = true)
            clearPrequeuedNextTrackFields()
            consecutiveAutoSkipCount = 0
            loadAndPlayTrack(
                track = nextTrack,
                nextQueue = curQueue.ifEmpty { listOf(nextTrack) },
                indexInQueue = resolvedIdx.coerceAtLeast(0),
                transitionDirection = 1,
                forceBypassCache = true,
                preserveParentSource = true
            )
            return true
        }

        // Finalize outgoing track stats/auto-save before switching active track metadata.
        maybeTriggerAutoSaveForActiveTrack(forceListened = true)
        clearPrequeuedNextTrackFields()

        val newSessionId = playbackSessionCounter.incrementAndGet()
        trackLoadJob?.cancel()
        lyricsRetryJob?.cancel()
        metadataRetryJob?.cancel()
        prefetchJob?.cancel()
        fullTrackCacheJob?.cancel()
        bufferingWatchdogJob?.cancel()
        autoPlayRecoveryJob?.cancel()
        offlineReconnectJob?.cancel()

        attemptedFallbackStreamIndices.clear()
        attemptedFallbackStreamIndices.add(nextStreamIdx)
        failedStreamSources.clear()
        failedStreamUrls.clear()
        resetExpiredUrlRefreshState()
        clearSeekRecoveryPending()
        lastSeekTargetSec = null
        consecutiveAutoSkipCount = 0
        cachedFullTrackKey = null
        activeTrackCachedKey = null
        activeTrackCachedOption = null
        activeTrackCachedItem = null
        activeTrackAutoSaveDispatchedKey = null
        activeTrackListenedVideoId = null
        activeTrackListenedMs = 0L
        lastListenTickElapsedMs = 0L
        lastSeekCacheTargetMs = -1L
        pausedForNetworkDrop = false
        userPausedPlayback = false
        expectingAutoPlay = true
        autoPlayRecoveryAttempts = 0
        isPreparingResolvedStream = false
        isAdvancingTrackOnEnd = false
        pendingRestoredPositionMs = 0L

        val player = SdMusicPlaybackService.activePlayerFlow.value ?: currentPlayer()
        val inspect = rawPlayer(player)
        val nowPlaying = inspect?.isPlaying == true
        val nowState = inspect?.playbackState ?: Player.STATE_IDLE
        hasCurrentTrackReachedPlayable = inspect != null && (nowPlaying || nowState == Player.STATE_READY)

        val skipLyricsFetch = isLyricsDeleted?.invoke(nextTrack.videoId) == true
        val nextSeq = ++trackChangeSequenceCounter
        val curQueue = _state.value.queue
        val resolvedNextIdx = when {
            preferredIdx != null && preferredIdx in curQueue.indices && curQueue[preferredIdx].videoId == nextTrack.videoId -> preferredIdx
            _state.value.currentTrackIndex + 1 in curQueue.indices && curQueue[_state.value.currentTrackIndex + 1].videoId == nextTrack.videoId ->
                _state.value.currentTrackIndex + 1
            curQueue.isNotEmpty() && curQueue[0].videoId == nextTrack.videoId -> 0
            else -> curQueue.indexOfFirst { it.videoId == nextTrack.videoId }.takeIf { it >= 0 } ?: _state.value.currentTrackIndex
        }
        val effectiveDurSec = max(
            (nextTrack.durationSeconds ?: 0).toDouble(),
            (nextStreamData.durationSeconds ?: 0).toDouble()
        )
        _progressState.value = PlaybackProgressState(
            currentTimeSec = 0.0,
            durationSec = effectiveDurSec,
            bufferedPercent = 0f
        )
        _state.update { cur ->
            cur.copy(
                currentTrackIndex = resolvedNextIdx,
                activeTrack = nextTrack,
                trackTransitionDirection = 1,
                trackChangeSequence = nextSeq,
                songDetails = null,
                trackMetadata = null,
                isPlaying = nowPlaying,
                streamLoading = false,
                songLoading = true,
                metadataLoading = true,
                metadataError = null,
                lyricsLoading = !skipLyricsFetch,
                lyricsError = null,
                lyricsOffsetMs = 0L,
                isBuffering = !nowPlaying && nowState == Player.STATE_BUFFERING,
                isPlayableReady = hasCurrentTrackReachedPlayable,
                isPlayingOffline = nextIsOffline,
                isActiveTrackCached = false,
                playbackError = null,
                streamData = nextStreamData,
                selectedStreamIdx = nextStreamIdx,
                lyricsData = null
            )
        }
        // Drop finished previous window so ExoPlayer stays at index 0 ready for the next pre-queued track.
        if (player != null) {
            if (player.volume < 0.99f) {
                player.volume = 1f
            }
            if (inspect != null && inspect.currentMediaItemIndex > 0) {
                runCatching { player.removeMediaItems(0, inspect.currentMediaItemIndex) }
            }
        }
        onTrackStarted?.invoke(nextTrack)
        onAnalyticsTrackStarted?.invoke(nextTrack)
        persistPlaybackSession(commitImmediately = false)
        if (isAppInForeground && !SdMusicPlaybackService.isServiceExplicitlyStarted()) {
            SdMusicPlaybackService.promoteServiceStartedIfNeeded(context, nextTrack.title, nextTrack.artist)
        }
        SdMusicPlaybackService.ensureNotificationIfPlaying(context, nextTrack.title, nextTrack.artist)
        emitHostSync(
            action = ListenTogetherSyncAction.NEXT,
            trackOverride = nextTrack,
            playingOverride = true,
            positionMsOverride = 0L
        )
        startPositionTicker()
        if (nowState == Player.STATE_ENDED && !userPausedPlayback && !isListenTogetherGuest) {
            if (canAutoSkipToNextTrack()) {
                consecutiveAutoSkipCount += 1
                playNextTrack(fromAutoEnd = true, isAutoSkip = true)
            } else {
                scheduleOfflineReconnectCheck(nextTrack.videoId, newSessionId, allowOnlineRetry = true)
            }
        } else if (nowState == Player.STATE_IDLE && !userPausedPlayback && !isListenTogetherGuest) {
            if (inspect != null) {
                loadAndPlayTrack(
                    track = nextTrack,
                    nextQueue = curQueue.ifEmpty { listOf(nextTrack) },
                    indexInQueue = resolvedNextIdx.coerceAtLeast(0),
                    transitionDirection = 1,
                    preserveParentSource = true
                )
                return true
            }
            startBufferingWatchdog(
                track = nextTrack,
                streamData = nextStreamData,
                streamIdx = nextStreamIdx,
                startPositionMs = 0L,
                sessionId = newSessionId,
                initialBufferedPositionMs = 0L
            )
        } else if (!hasCurrentTrackReachedPlayable) {
            startBufferingWatchdog(
                track = nextTrack,
                streamData = nextStreamData,
                streamIdx = nextStreamIdx,
                startPositionMs = 0L,
                sessionId = newSessionId,
                initialBufferedPositionMs = 0L
            )
        } else if (!nowPlaying && !userPausedPlayback && !isListenTogetherGuest) {
            if (player != null) {
                player.volume = 1f
                if (nowState == Player.STATE_READY) {
                    playPlayerInternally(player, setPlayWhenReady = true)
                } else if (inspect?.playWhenReady == false) {
                    player.playWhenReady = true
                }
            }
            startBufferingWatchdog(
                track = nextTrack,
                streamData = nextStreamData,
                streamIdx = nextStreamIdx,
                startPositionMs = 0L,
                sessionId = newSessionId,
                initialBufferedPositionMs = 0L
            )
            attemptAutoPlayRecovery("autoTransitionReady")
        }
        val manifestMime = resolveAdaptiveManifestMimeType(nextOption.mimeType, nextOption.url)
        val isOnlineProgressive = !nextIsOffline &&
            !nextOption.url.startsWith("file:", ignoreCase = true) &&
            !nextOption.url.startsWith("content:", ignoreCase = true) &&
            manifestMime == null
        val stableCacheKey = if (isOnlineProgressive) {
            MediaCacheProvider.buildStableCacheKey(
                videoId = nextTrack.videoId,
                itag = nextOption.itag,
                mimeType = nextOption.mimeType
            )
        } else {
            null
        }
        if (isOnlineProgressive && stableCacheKey != null) {
            scheduleActiveTrackFullCache(nextTrack, nextOption, stableCacheKey, newSessionId)
        }
        preResolveQueueNeighbors(_state.value.queue, resolvedNextIdx)
        launchAutoTransitionMetadataLoads(nextTrack, newSessionId, skipLyricsFetch)
        return true
    }

    private fun launchAutoTransitionMetadataLoads(
        track: QueueTrack,
        sessionId: Int,
        skipLyricsFetch: Boolean
    ) {
        scope.launch {
            val skipRemoteMetadata = _state.value.isPlayingOffline && (networkMonitor?.checkCurrentConnectivity() == false)
            if (skipRemoteMetadata) {
                if (sessionId == playbackSessionCounter.get()) {
                    _state.update { it.copy(songLoading = false, metadataLoading = false, lyricsLoading = false) }
                }
                return@launch
            }
            val detailsDeferred = async {
                runCatching { repository.getSongDetails(track.videoId) }.getOrNull()
            }
            val metadataDeferred = async {
                runCatching { repository.getTrackAndArtistMetadata(track.videoId, track.title, track.artist) }
            }
            val lyricsDeferred = async {
                if (skipLyricsFetch) {
                    Result.success(
                        MusicLyricsResponse(
                            title = track.title,
                            artist = track.artist,
                            synced = false,
                            source = LyricsSource.NONE
                        )
                    )
                } else {
                    runCatching {
                        repository.getSyncedLyrics(
                            title = track.title,
                            artist = track.artist,
                            videoId = track.videoId,
                            preferredProvider = _state.value.lyricsProvider
                        )
                    }
                }
            }
            val details = detailsDeferred.await()
            if (sessionId != playbackSessionCounter.get()) return@launch
            if (details != null) {
                _progressState.update {
                    it.copy(durationSec = max(it.durationSec, (details.durationSeconds ?: 0).toDouble()))
                }
                _state.update { it.copy(songDetails = details, songLoading = false) }
                updateActiveMediaSessionMetadata(track, details)
                persistPlaybackSession(commitImmediately = false)
            } else {
                _state.update { it.copy(songLoading = false) }
            }
            val metaRes = metadataDeferred.await()
            if (sessionId == playbackSessionCounter.get()) {
                val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                _state.update {
                    it.copy(
                        trackMetadata = metaRes.getOrNull(),
                        metadataLoading = false,
                        metadataError = metaRes.exceptionOrNull()?.let { err ->
                            ErrorMapper.toUiError(err, "Unable to load track & artist details.", onlineNow)
                        }
                    )
                }
            }
            val lyricsRes = lyricsDeferred.await()
            if (sessionId == playbackSessionCounter.get()) {
                val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                _state.update {
                    it.copy(
                        lyricsData = lyricsRes.getOrNull(),
                        lyricsLoading = false,
                        lyricsError = lyricsRes.exceptionOrNull()?.let { err ->
                            ErrorMapper.toUiError(err, "Unable to load lyrics right now.", onlineNow)
                        }
                    )
                }
            }
        }
    }

    private fun preResolveQueueNeighbors(
        targetQueue: List<QueueTrack>,
        targetIndex: Int,
        forceBypassCache: Boolean = false
    ) {
        prefetchJob?.cancel()
        val activeTrackSnapshot = _state.value.activeTrack
        if (targetQueue.isEmpty() || targetIndex !in targetQueue.indices) return
        if (targetQueue.size <= 1 && !_state.value.endlessQueue) return
        val sessionId = playbackSessionCounter.get()
        val activeTrackId = activeTrackSnapshot?.videoId ?: targetQueue[targetIndex].videoId
        prefetchJob = scope.launch(Dispatchers.IO) {
            delay(600L)
            var prefetchWaitedMs = 0L
            while (isActive && sessionId == playbackSessionCounter.get() && prefetchWaitedMs < 5_000L) {
                val stNow = _state.value
                if (userPausedPlayback) return@launch
                val basicReady = shouldStartBackgroundCache(
                    hasReachedPlayable = hasCurrentTrackReachedPlayable,
                    streamLoading = stNow.streamLoading,
                    isPreparingResolvedStream = isPreparingResolvedStream,
                    isSeekRecoveryPending = isSeekRecoveryPending,
                    isBuffering = stNow.isBuffering
                )
                val slowYield = if (basicReady) {
                    shouldYieldBackgroundCacheForSlowNetwork(
                        isConstrainedNetwork = isConstrainedBandwidthNow(),
                        bufferedAheadMs = playerBufferedAheadMs(),
                        bufferedPercent = _progressState.value.bufferedPercent
                    )
                } else {
                    false
                }
                if (basicReady && !slowYield) {
                    break
                }
                delay(CACHE_YIELD_POLL_INTERVAL_MS)
                prefetchWaitedMs += CACHE_YIELD_POLL_INTERVAL_MS
            }
            if (!isActive || sessionId != playbackSessionCounter.get() || userPausedPlayback) return@launch

            // Proactively top up endlessQueue while the current track plays so background playback
            // never hits STATE_ENDED and stalls waiting for a cold network lookup at track end.
            var workingQueue = _state.value.queue.ifEmpty { targetQueue }
            var workingIndex = workingQueue.indexOfFirst { it.videoId == activeTrackId }
                .takeIf { it >= 0 } ?: targetIndex.coerceIn(0, workingQueue.lastIndex)
            if (_state.value.endlessQueue &&
                !isListenTogetherGuest &&
                workingIndex >= workingQueue.lastIndex - 1 &&
                (networkMonitor?.checkCurrentConnectivity() ?: true)
            ) {
                val fetchedRelated = runCatching {
                    withTimeoutOrNull(12_000L) {
                        val details = repository.getSongDetails(activeTrackId)
                        val existingIds = _state.value.queue.mapTo(HashSet()) { it.videoId }
                        details.related.mapNotNull { it.toQueueTrack() }
                            .filter { it.videoId !in existingIds && isTrackHidden?.invoke(it.videoId) != true }
                            .take(12)
                    }
                }.getOrNull().orEmpty()
                if (fetchedRelated.isNotEmpty() && isActive && sessionId == playbackSessionCounter.get()) {
                    _state.update { cur ->
                        val existing = cur.queue
                        val existingSet = existing.mapTo(HashSet()) { it.videoId }
                        val uniqueNew = fetchedRelated.filter { it.videoId !in existingSet }
                        if (uniqueNew.isEmpty()) cur else cur.copy(queue = existing + uniqueNew)
                    }
                    workingQueue = _state.value.queue
                    workingIndex = workingQueue.indexOfFirst { it.videoId == activeTrackId }
                        .takeIf { it >= 0 } ?: workingIndex.coerceIn(0, workingQueue.lastIndex)
                }
            }

            if (workingQueue.size <= 1) return@launch
            val stateSnap = _state.value
            val repeatAll = stateSnap.repeatMode == RepeatMode.ALL
            val nextPrequeueIdx = resolveNextTrackIndexForPrequeue(
                queueSize = workingQueue.size,
                currentTrackIndex = workingIndex,
                repeatMode = stateSnap.repeatMode,
                shuffleEnabled = stateSnap.shuffleEnabled,
                sleepTimerEndOfTrack = stateSnap.sleepTimerEndOfTrack,
                isListenTogetherGuest = isListenTogetherGuest,
                preferredShuffleNextIndex = prequeuedNextShuffleIdx
            )
            val constrainedNow = isConstrainedBandwidthNow()
            val candidatePlan = buildList<Pair<Int, Boolean>> {
                if (nextPrequeueIdx != null && nextPrequeueIdx in workingQueue.indices && nextPrequeueIdx != workingIndex) {
                    add(nextPrequeueIdx to true)
                } else if (workingIndex + 1 < workingQueue.size) {
                    add((workingIndex + 1) to false)
                } else if (repeatAll) {
                    add(0 to false)
                }
                if (!constrainedNow) {
                    val prevIdx = when {
                        workingIndex - 1 >= 0 -> workingIndex - 1
                        repeatAll -> workingQueue.lastIndex
                        else -> -1
                    }
                    if (prevIdx in workingQueue.indices && prevIdx != workingIndex && none { it.first == prevIdx }) {
                        add(prevIdx to false)
                    }
                }
            }

            for ((idx, shouldPrequeueInPlayer) in candidatePlan) {
                if (!isActive || sessionId != playbackSessionCounter.get() || userPausedPlayback) break
                val candidate = workingQueue.getOrNull(idx) ?: continue
                val localOfflineFile = runCatching {
                    offlineDownloadManager?.getLocalAudioFile(candidate.videoId)
                }.getOrNull()
                val localOfflineUri = if (localOfflineFile != null) {
                    Uri.fromFile(localOfflineFile).toString()
                } else {
                    runCatching { offlineDownloadManager?.getLocalAudioUri(candidate.videoId) }.getOrNull()
                }
                val localDeviceUri = if (localOfflineUri == null) {
                    resolveLocalAudioUri?.invoke(candidate.videoId)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                val localUri = localOfflineUri ?: localDeviceUri
                if (localUri != null) {
                    if (shouldPrequeueInPlayer && canPrequeueNextTrack()) {
                        val localMime = when {
                            localOfflineFile != null -> sniffAudioMimeType(localOfflineFile)
                            localOfflineUri != null -> MediaStoreVault.sniffMimeType(context, localOfflineUri)
                            else -> runCatching {
                                context.contentResolver.getType(Uri.parse(localUri))
                            }.getOrNull()?.takeIf { it.startsWith("audio/") }
                                ?: inferAudioMimeTypeFromPath(localUri)
                        }
                        val localStreamRes = MusicStreamResponse(
                            videoId = candidate.videoId,
                            title = candidate.title,
                            artist = candidate.artist,
                            durationSeconds = candidate.durationSeconds,
                            thumbnail = candidate.thumbnail,
                            bestAudioUrl = localUri,
                            source = StreamSourceType.YOUTUBE,
                            isFullTrack = true,
                            streams = listOf(
                                MusicAudioStreamOption(
                                    url = localUri,
                                    mimeType = localMime,
                                    bitrate = 160_000,
                                    audioQuality = if (localOfflineUri != null) "Offline" else "Device audio",
                                    source = StreamSourceType.YOUTUBE,
                                    isFullTrack = true
                                )
                            )
                        )
                        syncPrequeuedNextMediaItemInPlayer(
                            expectedActiveTrackId = activeTrackId,
                            nextTrack = candidate,
                            nextStreamData = localStreamRes,
                            nextStreamIdx = 0,
                            isOfflineSource = true,
                            nextQueueIdx = idx,
                            sessionId = sessionId
                        )
                    }
                    continue
                }
                val onlineNow = networkMonitor?.checkCurrentConnectivity() ?: true
                if (!onlineNow) continue
                try {
                    val maxAttempts = if (shouldPrequeueInPlayer) 2 else 1
                    var resolvedRes: MusicStreamResponse? = null
                    for (attempt in 0 until maxAttempts) {
                        if (!isActive || sessionId != playbackSessionCounter.get() || userPausedPlayback) break
                        if (attempt > 0) delay(3_000L)
                        val attemptRes = try {
                            repository.getAudioStreams(
                                videoId = candidate.videoId,
                                hintTitle = candidate.title,
                                hintArtist = candidate.artist,
                                hintDurationSec = candidate.durationSeconds,
                                bypassCache = forceBypassCache || attempt > 0
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        if (attemptRes != null && attemptRes.streams.isNotEmpty()) {
                            resolvedRes = attemptRes
                            break
                        }
                    }
                    val res = resolvedRes ?: continue
                    if (shouldPrequeueInPlayer && canPrequeueNextTrack()) {
                        val chosenNextIdx = pickFastStartStreamIndex(
                            streams = res.streams,
                            preferLowerBitrate = isConstrainedBandwidthNow()
                        )
                        syncPrequeuedNextMediaItemInPlayer(
                            expectedActiveTrackId = activeTrackId,
                            nextTrack = candidate,
                            nextStreamData = res,
                            nextStreamIdx = chosenNextIdx,
                            isOfflineSource = false,
                            nextQueueIdx = idx,
                            sessionId = sessionId
                        )
                    }
                    val stNow = _state.value
                    val conservingBandwidth = isConstrainedBandwidthNow()
                    val allowAudioPrebuffer = !userPausedPlayback &&
                        shouldStartBackgroundCache(
                            hasReachedPlayable = hasCurrentTrackReachedPlayable,
                            streamLoading = stNow.streamLoading,
                            isPreparingResolvedStream = isPreparingResolvedStream,
                            isSeekRecoveryPending = isSeekRecoveryPending,
                            isBuffering = stNow.isBuffering
                        ) &&
                        !shouldYieldBackgroundCacheForSlowNetwork(
                            isConstrainedNetwork = conservingBandwidth,
                            bufferedAheadMs = playerBufferedAheadMs(),
                            bufferedPercent = _progressState.value.bufferedPercent
                        )
                    if (allowAudioPrebuffer && res.streams.isNotEmpty()) {
                        val preloadBytes = if (conservingBandwidth) {
                            MusicRepository.SLOW_NETWORK_PRELOAD_BYTES_PER_TRACK
                        } else {
                            MusicRepository.PRELOAD_BYTES_PER_TRACK
                        }
                        repository.prebufferStreamResponse(
                            streamRes = res,
                            preloadBytesPerTrack = preloadBytes,
                            useStableCacheKey = true
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Prefetch is strictly best-effort; never auto-hide tracks before the user plays them.
                }
            }
        }
    }

    fun togglePlayPause() {
        if (isListenTogetherGuestLocked()) {
            val actionLabel = if (isPlayingOrStartingPlayback()) "pause playback" else "play music"
            onGuestBlockedAction?.invoke(actionLabel) { togglePlayPause() }
            return
        }
        val st = _state.value
        if (st.streamLoading) {
            val shouldPause = !userPausedPlayback
            if (shouldPause) {
                userPausedPlayback = true
                expectingAutoPlay = false
                pausedForNetworkDrop = false
                isPreparingResolvedStream = false
                isErrorRecoveryInFlight = false
                autoPlayRecoveryJob?.cancel()
                offlineReconnectJob?.cancel()
                bufferingWatchdogJob?.cancel()
                pendingPlaybackAction = null
                clearSeekRecoveryPending()
                pausePlayerInternally(currentPlayer(), clearPlayWhenReady = true)
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
                stopPositionTicker()
                persistPlaybackSession(commitImmediately = false)
                SdMusicPlaybackService.refreshNotification()
                emitHostSync(
                    action = ListenTogetherSyncAction.PAUSE,
                    playingOverride = false,
                    positionMsOverride = currentPlaybackPositionMs()
                )
            } else {
                userPausedPlayback = false
                expectingAutoPlay = true
                autoPlayRecoveryAttempts = 0
                pausedForNetworkDrop = false
                _state.update { it.copy(isBuffering = true, playbackError = null) }
                SdMusicPlaybackService.refreshNotification()
                emitHostSync(
                    action = ListenTogetherSyncAction.PLAY,
                    playingOverride = true,
                    positionMsOverride = currentPlaybackPositionMs()
                )
            }
            return
        }
        val player = currentPlayer()
        if (player == null) {
            connectToMediaService()
            if (st.activeTrack != null) {
                retryCurrentTrack()
            }
            return
        }

        val activeId = st.activeTrack?.videoId
        if (activeId != null && player.currentMediaItem?.mediaId != activeId) {
            userPausedPlayback = false
            retryCurrentTrack()
            return
        }

        val inspectPlayer = rawPlayer(player) ?: player
        val playbackState = inspectPlayer.playbackState
        val isActivelyPlayingOrStarting = inspectPlayer.isPlaying ||
            (inspectPlayer.playWhenReady && playbackState == Player.STATE_BUFFERING)

        if (isActivelyPlayingOrStarting) {
            userPausedPlayback = true
            expectingAutoPlay = false
            autoPlayRecoveryJob?.cancel()
            offlineReconnectJob?.cancel()
            pausedForNetworkDrop = false
            isPreparingResolvedStream = false
            isErrorRecoveryInFlight = false
            clearSeekRecoveryPending()
            bufferingWatchdogJob?.cancel()
            pausePlayerInternally(player, clearPlayWhenReady = true)
            _state.update { it.copy(isPlaying = false, isBuffering = false) }
            stopPositionTicker()
            syncPlaybackStateFromController()
            persistPlaybackSession(commitImmediately = false)
            SdMusicPlaybackService.refreshNotification()
            emitHostSync(
                action = ListenTogetherSyncAction.PAUSE,
                playingOverride = false,
                positionMsOverride = max(0L, inspectPlayer.currentPosition)
            )
            return
        }
        pausedForNetworkDrop = false
        userPausedPlayback = false
        expectingAutoPlay = true
        autoPlayRecoveryAttempts = 0

        when {
            playbackState == Player.STATE_READY -> {
                SdMusicPlaybackService.onTrackTransitionStarted(
                    context,
                    st.activeTrack?.title.orEmpty(),
                    st.activeTrack?.artist.orEmpty()
                )
                player.volume = 1f
                playPlayerInternally(player, setPlayWhenReady = true)
                _state.update {
                    it.copy(
                        isPlaying = true,
                        isBuffering = false,
                        isPlayableReady = true,
                        playbackError = null
                    )
                }
                startPositionTicker()
                syncPlaybackStateFromController()
                SdMusicPlaybackService.refreshNotification()
                ensureNextTrackPrequeuedIfMissing(forceRefreshIfStale = true)
                emitHostSync(
                    action = ListenTogetherSyncAction.PLAY,
                    playingOverride = true,
                    positionMsOverride = max(0L, inspectPlayer.currentPosition)
                )
            }
            playbackState == Player.STATE_BUFFERING -> {
                SdMusicPlaybackService.onTrackTransitionStarted(
                    context,
                    st.activeTrack?.title.orEmpty(),
                    st.activeTrack?.artist.orEmpty()
                )
                st.activeTrack?.let { active ->
                    val targetMs = max(0L, inspectPlayer.currentPosition)
                    startSeekBufferingWatchdog(active, targetMs, playbackSessionCounter.get())
                }
                player.volume = 1f
                playPlayerInternally(player, setPlayWhenReady = true)
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = true,
                        playbackError = null
                    )
                }
                startPositionTicker()
                syncPlaybackStateFromController()
                SdMusicPlaybackService.refreshNotification()
                emitHostSync(
                    action = ListenTogetherSyncAction.PLAY,
                    playingOverride = true,
                    positionMsOverride = max(0L, inspectPlayer.currentPosition)
                )
            }
            playbackState == Player.STATE_ENDED -> {
                SdMusicPlaybackService.onTrackTransitionStarted(
                    context,
                    st.activeTrack?.title.orEmpty(),
                    st.activeTrack?.artist.orEmpty()
                )
                lastSeekTargetSec = 0.0
                lastSeekElapsedMs = SystemClock.elapsedRealtime()
                _progressState.update { it.copy(currentTimeSec = 0.0) }
                player.volume = 1f
                player.seekTo(0L)
                playPlayerInternally(player, setPlayWhenReady = true)
                _state.update {
                    it.copy(
                        isPlaying = true,
                        isBuffering = false,
                        isPlayableReady = true,
                        playbackError = null
                    )
                }
                startPositionTicker()
                syncPlaybackStateFromController()
                SdMusicPlaybackService.refreshNotification()
                emitHostSync(
                    action = ListenTogetherSyncAction.PLAY,
                    playingOverride = true,
                    positionMsOverride = 0L
                )
            }
            else -> {
                retryCurrentTrack()
            }
        }
    }

    fun seekTo(seconds: Double) {
        if (isListenTogetherGuestLocked()) {
            onGuestBlockedAction?.invoke("seek the song") { seekTo(seconds) }
            return
        }
        val st = _state.value
        val activeId = st.activeTrack?.videoId
        val player = currentPlayer()
        val inspectPlayer = rawPlayer(player)
        val playerMatchesActive = player != null &&
            inspectPlayer != null &&
            activeId != null &&
            inspectPlayer.currentMediaItem?.mediaId == activeId &&
            (inspectPlayer.playbackState != Player.STATE_IDLE || inspectPlayer.mediaItemCount > 0)
        val playerDurSec = inspectPlayer?.takeIf { playerMatchesActive }?.duration
            ?.takeIf { it > 0L && it != C.TIME_UNSET }
            ?.let { it / 1000.0 } ?: 0.0
        val trackDurSec = (st.activeTrack?.durationSeconds ?: 0).toDouble()
        val displayDur = max(max(_progressState.value.durationSec, playerDurSec), trackDurSec)
        val clamped = clampSeekSeconds(
            requestedSeconds = seconds,
            playerDurationSec = playerDurSec,
            fallbackDurationSec = displayDur
        )
        val clampedMs = (clamped * 1000.0).toLong().coerceAtLeast(0L)
        lastSeekTargetSec = clamped
        lastSeekElapsedMs = SystemClock.elapsedRealtime()
        val activeTrack = st.activeTrack
        if (playerMatchesActive && activeTrack != null && player != null && inspectPlayer != null) {
            fullTrackCacheJob?.cancel()
            if (inspectPlayer.playWhenReady) {
                isSeekRecoveryPending = true
                expectingAutoPlay = true
                seekRecoveryTargetMs = clampedMs
                seekRecoveryStartedElapsedMs = SystemClock.elapsedRealtime()
                startSeekBufferingWatchdog(activeTrack, clampedMs, playbackSessionCounter.get())
            } else {
                clearSeekRecoveryPending()
            }
            if (!st.streamLoading) {
                player.volume = 1f
            }
            suppressNextExternalSeekCallback = true
            try {
                player.seekTo(clampedMs)
            } finally {
                suppressNextExternalSeekCallback = false
            }
            reprioritizeCacheForSeek(clampedMs, (displayDur * 1000.0).toLong())
        } else if (activeId != null) {
            clearSeekRecoveryPending()
            pendingRestoredPositionMs = clampedMs
        }
        _progressState.update {
            val nextDur = max(displayDur, it.durationSec)
            val seekPct = if (nextDur > 0.0) (clamped / nextDur).toFloat().coerceIn(0f, 1f) else 0f
            it.copy(
                currentTimeSec = clamped,
                durationSec = nextDur,
                bufferedPercent = maxOf(it.bufferedPercent, seekPct)
            )
        }
        persistPlaybackSession(commitImmediately = false)
        emitHostSync(
            action = ListenTogetherSyncAction.SEEK,
            playingOverride = isPlayingOrStartingPlayback(),
            positionMsOverride = clampedMs
        )
    }

    private fun getStreamMinVolume(): Int {
        val am = audioManager ?: return 0
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { am.getStreamMinVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol - 1) }
                .getOrDefault(0)
        } else {
            0
        }
    }

    fun syncDeviceVolume(force: Boolean = false) {
        val am = audioManager ?: return
        runCatching {
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val minVol = getStreamMinVolume()
            val range = (maxVol - minVol).coerceAtLeast(1)
            val currentStep = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(minVol, maxVol)
            val streamMuted = am.isStreamMute(AudioManager.STREAM_MUSIC) || currentStep <= minVol

            if (!force &&
                lastSliderTargetStep >= 0 &&
                currentStep == lastSliderTargetStep &&
                SystemClock.elapsedRealtime() - lastSliderWriteMs < 350L
            ) {
                return
            }

            val normalized = if (streamMuted) {
                0f
            } else {
                ((currentStep - minVol).toFloat() / range.toFloat()).coerceIn(0f, 1f)
            }
            if (!streamMuted && normalized > 0f) {
                lastNonZeroVolume = normalized
            }

            _state.update { st ->
                if (abs(st.volume - normalized) < 0.001f && st.isMuted == streamMuted) {
                    st
                } else {
                    st.copy(volume = normalized, isMuted = streamMuted)
                }
            }
        }
    }

    fun setVolume(nextVolume: Float) {
        val am = audioManager ?: return
        val clamped = nextVolume.coerceIn(0f, 1f)
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val minVol = getStreamMinVolume()
        val range = (maxVol - minVol).coerceAtLeast(1)
        val targetStep = (minVol + (clamped * range).roundToInt()).coerceIn(minVol, maxVol)
        val currentStep = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(minVol, maxVol)

        if (clamped > 0f) {
            lastNonZeroVolume = clamped
        }
        lastSliderWriteMs = SystemClock.elapsedRealtime()
        lastSliderTargetStep = targetStep

        _state.update { it.copy(volume = clamped, isMuted = targetStep <= minVol, volumeControlWarning = null) }
        mediaController?.volume = 1f

        try {
            if (targetStep > minVol && am.isStreamMute(AudioManager.STREAM_MUSIC)) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            }
            if (targetStep != currentStep) {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
            }
        } catch (_: SecurityException) {
            _state.update {
                it.copy(volumeControlWarning = "Do Not Disturb prevents changing system volume.")
            }
            syncDeviceVolume(force = true)
        }
    }

    fun onVolumeChangeFinished() {
        lastSliderTargetStep = -1
        syncDeviceVolume(force = true)
    }

    fun toggleMute() {
        val am = audioManager ?: return
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val minVol = getStreamMinVolume()
        val range = (maxVol - minVol).coerceAtLeast(1)
        val currentStep = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(minVol, maxVol)
        val currentlyMuted = _state.value.isMuted ||
            am.isStreamMute(AudioManager.STREAM_MUSIC) ||
            currentStep <= minVol

        mediaController?.volume = 1f
        lastSliderTargetStep = -1

        try {
            if (currentlyMuted) {
                val restoreNorm = if (lastNonZeroVolume > 0f) lastNonZeroVolume else 0.6f
                val restoreStep = (minVol + (restoreNorm * range).roundToInt()).coerceIn(minVol + 1, maxVol)
                if (am.isStreamMute(AudioManager.STREAM_MUSIC)) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                }
                if (am.getStreamVolume(AudioManager.STREAM_MUSIC) <= minVol) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, restoreStep, 0)
                }
            } else {
                val currentNorm = ((currentStep - minVol).toFloat() / range.toFloat()).coerceIn(0f, 1f)
                if (currentNorm > 0f) {
                    lastNonZeroVolume = currentNorm
                }
                am.setStreamVolume(AudioManager.STREAM_MUSIC, minVol, 0)
            }
            _state.update { it.copy(volumeControlWarning = null) }
        } catch (_: SecurityException) {
            _state.update {
                it.copy(volumeControlWarning = "Do Not Disturb prevents muting system volume.")
            }
        }
        syncDeviceVolume(force = true)
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
        clearPrequeuedNextTrack()
        val st = _state.value
        sessionStore?.savePlaybackOrder(st.repeatMode, st.shuffleEnabled, commitImmediately = true)
        if (st.activeTrack != null && !st.streamLoading && !userPausedPlayback && !isListenTogetherGuest) {
            preResolveQueueNeighbors(st.queue, st.currentTrackIndex)
        }
        persistPlaybackSession(commitImmediately = true)
    }

    fun cycleRepeatMode() {
        _state.update { st ->
            val next = when (st.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            st.copy(repeatMode = next)
        }
        clearPrequeuedNextTrack()
        val st = _state.value
        sessionStore?.savePlaybackOrder(st.repeatMode, st.shuffleEnabled, commitImmediately = true)
        if (st.activeTrack != null && !st.streamLoading && !userPausedPlayback && !isListenTogetherGuest && st.repeatMode != RepeatMode.ONE) {
            preResolveQueueNeighbors(st.queue, st.currentTrackIndex)
        }
        persistPlaybackSession(commitImmediately = true)
    }

    fun cyclePlaybackOrderMode(): PlaybackOrderMode {
        val current = PlaybackOrderMode.resolve(_state.value.repeatMode, _state.value.shuffleEnabled)
        val next = current.next()
        val (nextRepeat, nextShuffle) = next.toRepeatAndShuffle()
        _state.update { it.copy(repeatMode = nextRepeat, shuffleEnabled = nextShuffle) }
        clearPrequeuedNextTrack()
        val st = _state.value
        sessionStore?.savePlaybackOrder(nextRepeat, nextShuffle, commitImmediately = true)
        if (st.activeTrack != null && !st.streamLoading && !userPausedPlayback && !isListenTogetherGuest && next != PlaybackOrderMode.REPEAT_ONE) {
            preResolveQueueNeighbors(st.queue, st.currentTrackIndex)
        }
        persistPlaybackSession(commitImmediately = true)
        return next
    }

    fun setEndlessQueue(enabled: Boolean) {
        _state.update { it.copy(endlessQueue = enabled) }
        if (enabled) {
            val st = _state.value
            if (st.activeTrack != null && !st.streamLoading && !userPausedPlayback && !isListenTogetherGuest) {
                preResolveQueueNeighbors(st.queue, st.currentTrackIndex)
            }
        }
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        SdMusicPlaybackService.applySkipSilence(enabled)
    }

    fun setActivePlaylistContext(intent: PlaylistIntent?) {
        activePlaylistIntent = intent?.takeIf { it.hasConstraints }
    }

    fun clearActivePlaylistContext() {
        activePlaylistIntent = null
    }

    fun setPlaybackSpeedAndPitch(speed: Float, pitch: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val safePitch = pitch.coerceIn(0.5f, 2.0f)
        val prevSpeed = _state.value.playbackSpeed
        _state.update { it.copy(playbackSpeed = safeSpeed, playbackPitch = safePitch) }
        currentPlayer()?.setPlaybackParameters(PlaybackParameters(safeSpeed, safePitch))
        if (abs(prevSpeed - safeSpeed) >= 0.01f && _state.value.activeTrack != null) {
            emitHostSync(
                action = if (isPlayingOrStartingPlayback()) ListenTogetherSyncAction.PLAY else ListenTogetherSyncAction.PAUSE,
                playingOverride = isPlayingOrStartingPlayback(),
                positionMsOverride = currentPlaybackPositionMs()
            )
        }
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            cancelSleepTimer()
            return
        }
        val totalSec = minutes * 60
        _state.update { it.copy(sleepTimerRemainingSec = totalSec, sleepTimerEndOfTrack = false) }
        sleepTimerJob = scope.launch {
            var remaining = totalSec
            while (remaining > 0) {
                delay(1_000L)
                remaining -= 1
                _state.update { it.copy(sleepTimerRemainingSec = remaining) }
            }
            userPausedPlayback = true
            expectingAutoPlay = false
            pausePlayerInternally(currentPlayer(), clearPlayWhenReady = false)
            _state.update { it.copy(isPlaying = false, sleepTimerRemainingSec = null, sleepTimerEndOfTrack = false) }
            SdMusicPlaybackService.refreshNotification()
        }
    }

    fun startSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        _state.update { it.copy(sleepTimerRemainingSec = null, sleepTimerEndOfTrack = true) }
        clearPrequeuedNextTrack()
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _state.update { it.copy(sleepTimerRemainingSec = null, sleepTimerEndOfTrack = false) }
        val st = _state.value
        if (st.activeTrack != null && !st.streamLoading && !userPausedPlayback && !isListenTogetherGuest) {
            preResolveQueueNeighbors(st.queue, st.currentTrackIndex)
        }
    }

    fun setLyricsProvider(provider: LyricsProviderPreference, reloadNow: Boolean = true) {
        _state.update { it.copy(lyricsProvider = provider) }
        if (reloadNow && _state.value.activeTrack != null) {
            retryLyrics()
        }
    }

    fun deleteCurrentTrackLyrics() {
        lyricsRetryJob?.cancel()
        _state.update { it.copy(lyricsData = null, lyricsLoading = false, lyricsError = null, lyricsOffsetMs = 0L) }
    }

    fun adjustLyricsOffsetMs(deltaMs: Long) {
        _state.update {
            it.copy(lyricsOffsetMs = (it.lyricsOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L))
        }
    }

    fun resetLyricsOffset() {
        _state.update { it.copy(lyricsOffsetMs = 0L) }
    }

    fun startRadioFromTrack(track: QueueTrack) {
        loadAndPlayTrack(track = track, nextQueue = listOf(track), indexInQueue = 0)
    }

    private fun handleTrackEnded() {
        val st = _state.value
        if (isListenTogetherGuest) {
            return
        }
        if (st.sleepTimerEndOfTrack) {
            userPausedPlayback = true
            expectingAutoPlay = false
            _state.update { it.copy(sleepTimerEndOfTrack = false, isPlaying = false) }
            pausePlayerInternally(currentPlayer(), clearPlayWhenReady = false)
            SdMusicPlaybackService.refreshNotification()
            emitHostSync(
                action = ListenTogetherSyncAction.PAUSE,
                playingOverride = false,
                positionMsOverride = currentPlaybackPositionMs()
            )
            return
        }
        if (st.repeatMode == RepeatMode.ONE || (st.repeatMode == RepeatMode.ALL && st.queue.size == 1)) {
            expectingAutoPlay = true
            userPausedPlayback = false
            seekTo(0.0)
            currentPlayer()?.let { active ->
                active.volume = 1f
                playPlayerInternally(active, setPlayWhenReady = true)
            }
            st.activeTrack?.let { onAnalyticsTrackStarted?.invoke(it) }
            SdMusicPlaybackService.refreshNotification()
            emitHostSync(
                action = ListenTogetherSyncAction.PLAY,
                playingOverride = true,
                positionMsOverride = 0L
            )
            return
        }
        playNextTrack(fromAutoEnd = true)
    }

    fun playNextTrack(fromAutoEnd: Boolean = false, isAutoSkip: Boolean = false) {
        if (!fromAutoEnd && !isAutoSkip && isListenTogetherGuestLocked()) {
            onGuestBlockedAction?.invoke("change the song") { playNextTrack(fromAutoEnd = false) }
            return
        }
        val st = _state.value
        val q = st.queue
        if (q.isEmpty()) return

        val computedNextIdx = resolveNextTrackIndex(
            queueSize = q.size,
            currentTrackIndex = st.currentTrackIndex,
            repeatMode = st.repeatMode,
            shuffleEnabled = st.shuffleEnabled,
            fromAutoEnd = fromAutoEnd,
            preferredShuffleNextIndex = prequeuedNextShuffleIdx
        )
        val nextIdx = when {
            computedNextIdx != null -> computedNextIdx
            st.endlessQueue -> {
                val active = st.activeTrack ?: q.last()
                endlessQueueJob?.cancel()
                isResolvingEndlessQueue = true
                SdMusicPlaybackService.onTrackTransitionStarted(context, active.title, active.artist)
                endlessQueueJob = scope.launch {
                    try {
                        val candidateSeedIds = buildList {
                            add(active.videoId)
                            if (q.size > 1) {
                                val safeIdx = st.currentTrackIndex.coerceIn(0, q.lastIndex)
                                add(q[(safeIdx - 1 + q.size) % q.size].videoId)
                            }
                        }.distinct()
                        val playlistIntent = activePlaylistIntent?.takeIf { it.hasConstraints }
                        var related: List<QueueTrack> = emptyList()
                        for ((attemptIdx, seedId) in candidateSeedIds.withIndex()) {
                            if (!isActive || userPausedPlayback) break
                            if (attemptIdx > 0) delay(900L)
                            val fetchedRaw = try {
                                withTimeoutOrNull(12_000L) {
                                    withContext(Dispatchers.IO) {
                                        val details = repository.getSongDetails(seedId)
                                        val existingIds = _state.value.queue.mapTo(HashSet()) { it.videoId }
                                        details.related.mapNotNull { it.toQueueTrack() }
                                            .filter { it.videoId !in existingIds && isTrackHidden?.invoke(it.videoId) != true }
                                    }
                                }.orEmpty()
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                emptyList()
                            }
                            if (fetchedRaw.isNotEmpty()) {
                                if (playlistIntent == null) {
                                    related = fetchedRaw.take(12)
                                    break
                                } else {
                                    val filtered = fetchedRaw
                                        .filter { PlaylistRelevanceFilter.matchesIntent(playlistIntent, it.title, it.artist) }
                                        .take(12)
                                    if (filtered.size >= 3) {
                                        related = filtered
                                        break
                                    } else if (filtered.size > related.size) {
                                        related = filtered
                                    }
                                }
                            }
                        }
                        if (isActive && !userPausedPlayback && playlistIntent != null && related.size < 3) {
                            val fallbackQuery = PlaylistRelevanceFilter.buildFallbackSearchQuery(playlistIntent)
                            if (!fallbackQuery.isNullOrBlank()) {
                                val searchCandidates = try {
                                    withTimeoutOrNull(10_000L) {
                                        withContext(Dispatchers.IO) {
                                            val resp = repository.search(fallbackQuery, MusicSearchSource.YTMUSIC, "songs")
                                            val existingIds = _state.value.queue.mapTo(HashSet()) { it.videoId }
                                            resp.results.mapNotNull { it.toQueueTrack() }
                                                .filter { it.videoId !in existingIds && isTrackHidden?.invoke(it.videoId) != true }
                                                .filter { PlaylistRelevanceFilter.matchesIntent(playlistIntent, it.title, it.artist) }
                                                .take(12)
                                        }
                                    }.orEmpty()
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: Throwable) {
                                    emptyList()
                                }
                                if (searchCandidates.isNotEmpty()) {
                                    val seen = related.mapTo(HashSet()) { it.videoId }
                                    related = (related + searchCandidates.filter { it.videoId !in seen }).take(12)
                                }
                            }
                        }
                        if (!isActive || userPausedPlayback || _state.value.sleepTimerEndOfTrack) return@launch
                        if (related.isNotEmpty()) {
                            val previousSize = _state.value.queue.size
                            var updatedQueue: List<QueueTrack> = emptyList()
                            var playIdx = -1
                            _state.update { cur ->
                                val existing = cur.queue
                                val existingSet = existing.mapTo(HashSet()) { it.videoId }
                                val uniqueNew = related.filter { it.videoId !in existingSet }
                                if (uniqueNew.isEmpty()) {
                                    updatedQueue = existing
                                    cur
                                } else {
                                    playIdx = existing.size
                                    updatedQueue = existing + uniqueNew
                                    cur.copy(queue = updatedQueue)
                                }
                            }
                            if (playIdx in updatedQueue.indices && updatedQueue.size > previousSize) {
                                pendingTrackSyncAction = ListenTogetherSyncAction.NEXT
                                loadAndPlayTrack(updatedQueue[playIdx], updatedQueue, playIdx, transitionDirection = 1, isAutoSkip = isAutoSkip, preserveParentSource = true)
                            } else {
                                val fallbackQueue = _state.value.queue.ifEmpty { updatedQueue }
                                val fallbackIdx = resolveEndlessQueueFallbackIndex(
                                    queueSize = fallbackQueue.size,
                                    currentTrackIndex = _state.value.currentTrackIndex,
                                    shuffleEnabled = _state.value.shuffleEnabled
                                )
                                if (fallbackIdx != null) {
                                    pendingTrackSyncAction = ListenTogetherSyncAction.NEXT
                                    loadAndPlayTrack(fallbackQueue[fallbackIdx], fallbackQueue, fallbackIdx, transitionDirection = 1, isAutoSkip = isAutoSkip, preserveParentSource = true)
                                }
                            }
                        } else {
                            val fallbackQueue = _state.value.queue.ifEmpty { q }
                            val fallbackIdx = resolveEndlessQueueFallbackIndex(
                                queueSize = fallbackQueue.size,
                                currentTrackIndex = _state.value.currentTrackIndex,
                                shuffleEnabled = _state.value.shuffleEnabled
                            )
                            if (fallbackIdx != null) {
                                pendingTrackSyncAction = ListenTogetherSyncAction.NEXT
                                loadAndPlayTrack(fallbackQueue[fallbackIdx], fallbackQueue, fallbackIdx, transitionDirection = 1, isAutoSkip = isAutoSkip, preserveParentSource = true)
                            } else if (!userPausedPlayback && !isListenTogetherGuest) {
                                // Last-resort search fallback so endless radio never stalls on a single-track queue
                                val querySeed = "${active.artist} ${active.title}".trim().ifBlank { active.title.trim() }
                                val emergencyTracks = if (querySeed.isNotBlank() && (networkMonitor?.checkCurrentConnectivity() ?: true)) {
                                    runCatching {
                                        withTimeoutOrNull(8_000L) {
                                            withContext(Dispatchers.IO) {
                                                val resp = repository.search(querySeed, MusicSearchSource.YTMUSIC, "songs")
                                                val existingIds = _state.value.queue.mapTo(HashSet()) { it.videoId }
                                                resp.results.mapNotNull { it.toQueueTrack() }
                                                    .filter { it.videoId !in existingIds && isTrackHidden?.invoke(it.videoId) != true }
                                                    .take(10)
                                            }
                                        }.orEmpty()
                                    }.getOrDefault(emptyList())
                                } else {
                                    emptyList()
                                }
                                if (emergencyTracks.isNotEmpty() && isActive && !userPausedPlayback && !_state.value.sleepTimerEndOfTrack) {
                                    var merged: List<QueueTrack> = emptyList()
                                    var playIdx = -1
                                    _state.update { cur ->
                                        val existingIds = cur.queue.mapTo(HashSet()) { it.videoId }
                                        val fresh = emergencyTracks.filter { it.videoId !in existingIds }
                                        if (fresh.isEmpty()) {
                                            merged = cur.queue
                                            cur
                                        } else {
                                            playIdx = cur.queue.size
                                            merged = cur.queue + fresh
                                            cur.copy(queue = merged)
                                        }
                                    }
                                    if (playIdx in merged.indices) {
                                        pendingTrackSyncAction = ListenTogetherSyncAction.NEXT
                                        loadAndPlayTrack(merged[playIdx], merged, playIdx, transitionDirection = 1, isAutoSkip = isAutoSkip, preserveParentSource = true)
                                    } else {
                                        scheduleOfflineReconnectCheck(active.videoId, playbackSessionCounter.get(), allowOnlineRetry = true)
                                    }
                                } else {
                                    scheduleOfflineReconnectCheck(active.videoId, playbackSessionCounter.get(), allowOnlineRetry = true)
                                }
                            }
                        }
                    } finally {
                        isResolvingEndlessQueue = false
                        if (!_state.value.streamLoading) {
                            isAdvancingTrackOnEnd = false
                            syncPlaybackStateFromController()
                            SdMusicPlaybackService.refreshNotification()
                        }
                    }
                }
                return
            }
            else -> {
                isAdvancingTrackOnEnd = false
                return
            }
        }
        pendingTrackSyncAction = ListenTogetherSyncAction.NEXT
        loadAndPlayTrack(
            q[nextIdx],
            q,
            nextIdx,
            transitionDirection = 1,
            isAutoSkip = isAutoSkip,
            preserveParentSource = true
        )
    }

    fun playPreviousTrack() {
        if (isListenTogetherGuestLocked()) {
            onGuestBlockedAction?.invoke("change the song") { playPreviousTrack() }
            return
        }
        val st = _state.value
        val q = st.queue
        if (q.isEmpty()) return

        val currentPosMs = currentPlayer()?.currentPosition ?: 0L
        if (currentPosMs > 3000L || _progressState.value.currentTimeSec > 3.0) {
            seekTo(0.0)
            return
        }

        val prevIdx = when {
            st.currentTrackIndex - 1 >= 0 -> st.currentTrackIndex - 1
            st.repeatMode == RepeatMode.ALL -> q.lastIndex
            else -> 0
        }
        pendingTrackSyncAction = ListenTogetherSyncAction.PREVIOUS
        loadAndPlayTrack(
            q[prevIdx],
            q,
            prevIdx,
            transitionDirection = -1,
            preserveParentSource = true
        )
    }

    fun playTrackNext(track: QueueTrack) {
        _state.update { st ->
            if (st.queue.isEmpty() || st.currentTrackIndex < 0) {
                return@update st.copy(queue = listOf(track))
            }
            val mutable = st.queue.toMutableList()
            val insertAt = min(st.currentTrackIndex + 1, mutable.size)
            mutable.add(insertAt, track)
            st.copy(queue = mutable)
        }
        if (_state.value.activeTrack == null) {
            loadAndPlayTrack(track, listOf(track), 0)
        } else {
            clearPrequeuedNextTrack()
            val st = _state.value
            if (!st.streamLoading && !userPausedPlayback && !isListenTogetherGuest) {
                preResolveQueueNeighbors(st.queue, st.currentTrackIndex)
            }
            persistPlaybackSession(commitImmediately = false)
        }
    }

    fun addTrackToQueue(track: QueueTrack) {
        val hadActive = _state.value.activeTrack != null
        _state.update { st ->
            st.copy(queue = st.queue + track)
        }
        if (!hadActive) {
            loadAndPlayTrack(track, listOf(track), 0)
        } else {
            if (prequeuedNextTrack == null) {
                val st = _state.value
                if (!st.streamLoading && !userPausedPlayback && !isListenTogetherGuest) {
                    preResolveQueueNeighbors(st.queue, st.currentTrackIndex)
                }
            }
            persistPlaybackSession(commitImmediately = false)
        }
    }

    fun playQueueIndex(idx: Int) {
        if (isListenTogetherGuestLocked()) {
            onGuestBlockedAction?.invoke("change the song") { playQueueIndex(idx) }
            return
        }
        val st = _state.value
        val q = st.queue
        if (idx !in q.indices) return
        val dir = if (idx < st.currentTrackIndex) -1 else 1
        loadAndPlayTrack(q[idx], q, idx, transitionDirection = dir, preserveParentSource = true)
    }

    fun retryCurrentTrack() {
        if (isListenTogetherGuestLocked()) {
            onGuestBlockedAction?.invoke("restart playback") { retryCurrentTrack() }
            return
        }
        val st = _state.value
        val track = st.activeTrack ?: return
        connectToMediaService()
        val player = currentPlayer()
        val playerMatchesTrack = player != null &&
            player.currentMediaItem?.mediaId == track.videoId &&
            (player.playbackState != Player.STATE_IDLE || player.mediaItemCount > 0)
        val playerDurMs = if (player != null && playerMatchesTrack) {
            player.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        } else 0L
        val playerPosMs = if (player != null && playerMatchesTrack) max(0L, player.currentPosition) else 0L
        val isAtOrNearEnd = player != null && playerMatchesTrack && (
            player.playbackState == Player.STATE_ENDED ||
                (playerDurMs > 0L && playerPosMs >= playerDurMs - 1_500L)
            )
        val resumePositionMs = when {
            isAtOrNearEnd -> 0L
            playerMatchesTrack -> playerPosMs
            pendingRestoredPositionMs > 0L -> pendingRestoredPositionMs
            else -> (_progressState.value.currentTimeSec * 1000.0).toLong().coerceAtLeast(0L)
        }
        loadAndPlayTrack(
            track = track,
            nextQueue = st.queue,
            indexInQueue = st.currentTrackIndex,
            forceBypassCache = st.playbackError != null,
            initialPositionMs = resumePositionMs,
            transitionDirection = 0,
            preserveParentSource = true
        )
    }

    fun removeFailedTracks(failedIds: Set<String>, advanceIfActiveFailed: Boolean = true) {
        if (failedIds.isEmpty()) return
        val st = _state.value
        val oldQueue = st.queue
        val filteredQueue = oldQueue.filter { it.videoId !in failedIds }
        val active = st.activeTrack
        val activeFailed = active != null && active.videoId in failedIds

        if (active != null && activeFailed) {
            val isActivelyHealthy = (st.isPlaying || st.isPlayableReady) && st.playbackError == null
            if (isActivelyHealthy) {
                val activeId = active.videoId
                val keptQueue = oldQueue.filter { it.videoId == activeId || it.videoId !in failedIds }
                if (keptQueue.size != oldQueue.size) {
                    val newIndex = keptQueue.indexOfFirst { it.videoId == activeId }.coerceAtLeast(0)
                    _state.update { current ->
                        current.copy(queue = keptQueue, currentTrackIndex = newIndex)
                    }
                    if (prequeuedNextTrack?.videoId in failedIds) {
                        clearPrequeuedNextTrack()
                        ensureNextTrackPrequeuedIfMissing()
                    }
                    persistPlaybackSession(commitImmediately = false)
                }
                return
            }
            val oldIdx = st.currentTrackIndex.coerceAtLeast(0)
            val nextCandidate = (oldQueue.drop((oldIdx + 1).coerceAtMost(oldQueue.size)) +
                oldQueue.take(oldIdx.coerceAtMost(oldQueue.size)))
                .firstOrNull { it.videoId !in failedIds }
            if (nextCandidate != null) {
                val nextIdx = filteredQueue.indexOfFirst { it.videoId == nextCandidate.videoId }
                    .coerceAtLeast(0)
                if (advanceIfActiveFailed && canAutoSkipToNextTrack()) {
                    consecutiveAutoSkipCount += 1
                    loadAndPlayTrack(
                        nextCandidate,
                        filteredQueue,
                        nextIdx,
                        transitionDirection = 1,
                        isAutoSkip = true,
                        preserveParentSource = true
                    )
                } else {
                    trackLoadJob?.cancel()
                    isPreparingResolvedStream = false
                    isErrorRecoveryInFlight = false
                    expectingAutoPlay = false
                    userPausedPlayback = true
                    pausePlayerInternally(currentPlayer(), clearPlayWhenReady = true)
                    _state.update { cur ->
                        cur.copy(
                            queue = filteredQueue,
                            currentTrackIndex = nextIdx,
                            activeTrack = nextCandidate,
                            streamLoading = false,
                            isPlaying = false,
                            isBuffering = false,
                            streamData = null,
                            playbackError = if (advanceIfActiveFailed) {
                                PlaybackError(
                                    code = PlaybackErrorCode.UNAVAILABLE,
                                    message = "Skipped multiple unavailable tracks. Tap Play or Retry to continue.",
                                    recoverable = true
                                )
                            } else {
                                null
                            }
                        )
                    }
                    SdMusicPlaybackService.refreshNotification()
                }
            } else {
                stopAndDismissPlayer(clearPersistedSession = true)
            }
            return
        }

        if (filteredQueue.size != oldQueue.size) {
            val prequeuedRemoved = prequeuedNextTrack?.videoId in failedIds
            val newIndex = if (active != null) {
                filteredQueue.indexOfFirst { it.videoId == active.videoId }
                    .takeIf { it >= 0 } ?: 0
            } else {
                -1
            }
            _state.update { current ->
                current.copy(
                    queue = filteredQueue,
                    currentTrackIndex = newIndex
                )
            }
            if (prequeuedRemoved) {
                clearPrequeuedNextTrack()
                val stNow = _state.value
                if (stNow.activeTrack != null && !stNow.streamLoading && !userPausedPlayback && !isListenTogetherGuest) {
                    preResolveQueueNeighbors(stNow.queue, stNow.currentTrackIndex)
                }
            }
            persistPlaybackSession(commitImmediately = false)
        }
    }

    fun stopAndDismissPlayer(
        clearPersistedSession: Boolean = true,
        markPausedForTaskRemoval: Boolean = false
    ) {
        playbackSessionCounter.incrementAndGet()
        trackLoadJob?.cancel()
        lyricsRetryJob?.cancel()
        metadataRetryJob?.cancel()
        prefetchJob?.cancel()
        endlessQueueJob?.cancel()
        isResolvingEndlessQueue = false
        activePlaylistIntent = null
        sleepTimerJob?.cancel()
        bufferingWatchdogJob?.cancel()
        controllerConnectTimeoutJob?.cancel()
        controllerReconnectJob?.cancel()
        pendingPlaybackAction = null
        pendingRestoredPositionMs = 0L
        restoredSessionWasPlaying = false
        hasCurrentTrackReachedPlayable = false
        isPreparingResolvedStream = false
        isErrorRecoveryInFlight = false
        isAdvancingTrackOnEnd = false
        clearPrequeuedNextTrackFields()
        userPausedPlayback = markPausedForTaskRemoval
        expectingAutoPlay = false
        autoPlayRecoveryAttempts = 0
        consecutiveAutoSkipCount = 0
        autoPlayRecoveryJob?.cancel()
        networkReconnectJob?.cancel()
        offlineReconnectJob?.cancel()
        clearSeekRecoveryPending()
        stopPositionTicker()
        if (clearPersistedSession) {
            sessionStore?.clear(commitImmediately = false)
        }
        _progressState.value = PlaybackProgressState()
        _state.update {
            MusicPlayerUiState(
                volume = it.volume,
                isMuted = it.isMuted,
                shuffleEnabled = it.shuffleEnabled,
                repeatMode = it.repeatMode,
                endlessQueue = it.endlessQueue,
                lyricsProvider = it.lyricsProvider
            )
        }
        prefetchJob?.cancel()
        fullTrackCacheJob?.cancel()
        MediaCacheProvider.abortAllActiveCacheWriters()
        cachedFullTrackKey = null
        activeTrackCachedKey = null
        activeTrackCachedOption = null
        activeTrackCachedItem = null
        activeTrackAutoSaveDispatchedKey = null
        activeTrackListenedVideoId = null
        activeTrackListenedMs = 0L
        lastListenTickElapsedMs = 0L
        lastSeekCacheTargetMs = -1L
        pausedForNetworkDrop = false
        lastKeepAliveObservedTrackId = null
        lastKeepAliveObservedPositionMs = -1L
        consecutiveKeepAliveStallTicks = 0
        currentPlayer()?.let {
            it.playWhenReady = false
            it.stop()
            it.clearMediaItems()
        }
        mediaController?.takeIf { it.isConnected && it !== currentPlayer() }?.let {
            it.playWhenReady = false
            it.stop()
            it.clearMediaItems()
        }
        SdMusicPlaybackService.dismissNotification(context)
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                syncPlaybackStateFromController()
                delay(positionTickerIntervalMs(isAppInForeground))
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    fun release() {
        trackLoadJob?.cancel()
        lyricsRetryJob?.cancel()
        metadataRetryJob?.cancel()
        networkReconnectJob?.cancel()
        offlineReconnectJob?.cancel()
        autoPlayRecoveryJob?.cancel()
        prefetchJob?.cancel()
        fullTrackCacheJob?.cancel()
        MediaCacheProvider.abortAllActiveCacheWriters()
        autoSaveJob?.cancel()
        bufferingWatchdogJob?.cancel()
        controllerConnectTimeoutJob?.cancel()
        pendingPlaybackAction = null
        stopPositionTicker()
        if (volumeReceiverRegistered) {
            runCatching { context.unregisterReceiver(volumeBroadcastReceiver) }
            volumeReceiverRegistered = false
        }
        if (volumeObserverRegistered) {
            runCatching { context.contentResolver.unregisterContentObserver(volumeSettingsObserver) }
            volumeObserverRegistered = false
        }
        attachedDirectPlayer?.removeListener(playerListener)
        attachedDirectPlayer = null
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        mediaController = null
        _mediaControllerFlow.value = null
        _activePlayerFlow.value = null
        scope.cancel()
    }

    internal companion object {
        const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        const val ACTION_STREAM_MUTE_CHANGED = "android.media.STREAM_MUTE_CHANGED_ACTION"
        const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        private const val SESSION_PERSIST_INTERVAL_MS = 10_000L
        internal const val NEW_TRACK_BUFFERING_WATCHDOG_TIMEOUT_MS = 15_000L
        internal const val SEEK_BUFFERING_WATCHDOG_TIMEOUT_MS = 15_000L
        internal const val SEEK_SLOW_NETWORK_EXTRA_WAIT_MS = 10_000L
        internal const val SEEK_SMOOTH_LOCKSCREEN_MS = 6_000L
        internal const val SEEK_STALL_REKICK_DELAY_MS = 2_500L
        internal const val SEEK_RECOVERY_NOTIFICATION_GUARD_MS = 12_000L
        internal const val SEEK_SETTLE_MIN_MS = 400L
        internal const val MAX_CONSECUTIVE_AUTO_SKIPS = 3
        internal const val MAX_AUTO_PLAY_RECOVERY_ATTEMPTS = 3
        internal const val MAX_SEEK_BUFFERING_WAIT_CYCLES = 2
        internal const val MAX_SEEK_BUFFER_PROGRESS_EXTENSIONS = 6
        internal const val EXPIRED_URL_REFRESH_COOLDOWN_MS = 15_000L
        internal const val PREQUEUED_URL_STALE_MS = 3L * 60L * 1000L
        internal const val PREQUEUE_IN_PLACE_REFRESH_MIN_REMAINING_MS = 20_000L
        internal const val PREQUEUE_MAINTENANCE_COOLDOWN_MS = 15_000L
        internal const val MAX_EXPIRED_URL_REFRESHES_PER_TRACK = 3
        internal const val MAX_SMART_AUTO_RETRIES = 1
        internal const val FULL_TRACK_CACHE_START_DELAY_MS = 500L
        internal const val CACHE_YIELD_POLL_INTERVAL_MS = 350L
        internal const val CACHE_STARTUP_YIELD_MAX_WAIT_MS = 8_000L
        internal const val FOREGROUND_POSITION_TICKER_INTERVAL_MS = 200L
        internal const val BACKGROUND_POSITION_TICKER_INTERVAL_MS = 1_000L
        internal const val SLOW_NETWORK_OBSERVATION_WINDOW_MS = 120_000L
        internal const val SLOW_STREAM_RESOLVE_THRESHOLD_MS = 2_500L
        internal const val SLOW_NETWORK_MIN_BUFFERED_AHEAD_MS = 6_000L
        internal const val SLOW_NETWORK_MAX_CACHE_YIELD_WAIT_MS = 12_000L
        internal const val RAPID_SKIP_WINDOW_MS = 600L
        internal const val RAPID_SKIP_NETWORK_DEBOUNCE_MS = 220L
        internal const val FULL_TRACK_CACHE_MAX_RETRIES = 2
        internal const val FULL_TRACK_CACHE_RETRY_DELAY_MS = 2_500L
        internal const val OFFLINE_RECHECK_DELAY_MS = 2_000L
        internal val STREAM_RECOVERY_RETRY_DELAYS_MS = longArrayOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L)
        internal const val AUTO_SAVE_MIN_LISTEN_MS = 30_000L

        internal fun positionTickerIntervalMs(inForeground: Boolean): Long =
            if (inForeground) FOREGROUND_POSITION_TICKER_INTERVAL_MS else BACKGROUND_POSITION_TICKER_INTERVAL_MS

        internal fun shouldYieldBackgroundCacheForSlowNetwork(
            isConstrainedNetwork: Boolean,
            bufferedAheadMs: Long,
            bufferedPercent: Float,
            minBufferedAheadMs: Long = SLOW_NETWORK_MIN_BUFFERED_AHEAD_MS
        ): Boolean {
            if (!isConstrainedNetwork) return false
            if (bufferedPercent >= 0.85f) return false
            return bufferedAheadMs < minBufferedAheadMs
        }

        internal fun shouldDebounceRapidSkip(
            previousRequestElapsedMs: Long,
            nowElapsedMs: Long,
            windowMs: Long = RAPID_SKIP_WINDOW_MS
        ): Boolean = previousRequestElapsedMs > 0L && (nowElapsedMs - previousRequestElapsedMs) in 0L until windowMs

        internal fun shouldStartBackgroundCache(
            hasReachedPlayable: Boolean,
            streamLoading: Boolean,
            isPreparingResolvedStream: Boolean,
            isSeekRecoveryPending: Boolean,
            isBuffering: Boolean
        ): Boolean = hasReachedPlayable &&
            !streamLoading &&
            !isPreparingResolvedStream &&
            !isSeekRecoveryPending &&
            !isBuffering

        internal fun initialWatchdogBufferedPositionMs(
            targetPositionMs: Long,
            rawBufferedPositionMs: Long?
        ): Long = maxOf(targetPositionMs.coerceAtLeast(0L), (rawBufferedPositionMs ?: 0L).coerceAtLeast(0L))

        internal fun shouldRecoverAutoPlay(
            expectingAutoPlay: Boolean,
            userPausedPlayback: Boolean,
            playbackState: Int,
            isPlaying: Boolean,
            playWhenReady: Boolean,
            playbackSuppressionReason: Int,
            recoveryAttempts: Int,
            maxAttempts: Int = MAX_AUTO_PLAY_RECOVERY_ATTEMPTS
        ): Boolean {
            if (!expectingAutoPlay || userPausedPlayback || isPlaying) return false
            if (recoveryAttempts >= maxAttempts) return false
            if (playbackState != Player.STATE_READY) return false
            return true
        }

        internal fun pickFastStartStreamIndex(
            streams: List<MusicAudioStreamOption>,
            preferLowerBitrate: Boolean
        ): Int {
            if (!preferLowerBitrate || streams.size <= 1) return 0
            val candidate = streams.withIndex()
                .filter { (_, opt) ->
                    !opt.mimeType.startsWith("video/", ignoreCase = true) &&
                        opt.bitrate in 96_000..160_000
                }
                .maxByOrNull { it.value.bitrate }
            return candidate?.index ?: 0
        }

        internal fun shouldDeferBufferingTimeout(
            isOnline: Boolean,
            isPlayWhenReady: Boolean,
            bufferedPositionMs: Long,
            lastBufferedPositionMs: Long,
            waitCyclesUsed: Int,
            progressExtensionsUsed: Int,
            maxWaitCycles: Int = MAX_SEEK_BUFFERING_WAIT_CYCLES,
            maxProgressExtensions: Int = MAX_SEEK_BUFFER_PROGRESS_EXTENSIONS
        ): Boolean {
            if (!isPlayWhenReady) return false
            if (bufferedPositionMs > lastBufferedPositionMs + 512L &&
                progressExtensionsUsed < maxProgressExtensions
            ) {
                return true
            }
            return isOnline && waitCyclesUsed < maxWaitCycles
        }

        internal fun resolveEndlessQueueFallbackIndex(
            queueSize: Int,
            currentTrackIndex: Int,
            shuffleEnabled: Boolean
        ): Int? {
            if (queueSize <= 0) return null
            if (queueSize == 1) return 0
            val safeIdx = currentTrackIndex.coerceIn(0, queueSize - 1)
            return if (shuffleEnabled) {
                var candidate = Random.nextInt(queueSize)
                if (candidate == safeIdx) candidate = (candidate + 1) % queueSize
                candidate
            } else {
                (safeIdx + 1) % queueSize
            }
        }

        internal fun resolveNextTrackIndex(
            queueSize: Int,
            currentTrackIndex: Int,
            repeatMode: RepeatMode,
            shuffleEnabled: Boolean,
            fromAutoEnd: Boolean,
            preferredShuffleNextIndex: Int? = null,
            randomInt: (Int) -> Int = { bound -> Random.nextInt(bound) }
        ): Int? {
            if (queueSize <= 0) return null
            val safeIdx = currentTrackIndex.coerceIn(0, queueSize - 1)
            val mode = PlaybackOrderMode.resolve(repeatMode, shuffleEnabled)
            return when (mode) {
                PlaybackOrderMode.REPEAT_ONE -> {
                    if (fromAutoEnd) safeIdx
                    else if (safeIdx + 1 < queueSize) safeIdx + 1
                    else 0
                }
                PlaybackOrderMode.REPEAT_ALL -> {
                    if (safeIdx + 1 < queueSize) safeIdx + 1 else 0
                }
                PlaybackOrderMode.SHUFFLE -> {
                    if (queueSize > 1) {
                        if (preferredShuffleNextIndex != null &&
                            preferredShuffleNextIndex in 0 until queueSize &&
                            preferredShuffleNextIndex != safeIdx
                        ) {
                            preferredShuffleNextIndex
                        } else {
                            var candidate = randomInt(queueSize).coerceIn(0, queueSize - 1)
                            if (candidate == safeIdx) candidate = (candidate + 1) % queueSize
                            candidate
                        }
                    } else if (!fromAutoEnd) {
                        0
                    } else {
                        null
                    }
                }
                PlaybackOrderMode.NONE -> {
                    if (safeIdx + 1 < queueSize) safeIdx + 1
                    else if (!fromAutoEnd) 0
                    else null
                }
            }
        }

        internal fun resolveNextTrackIndexForPrequeue(
            queueSize: Int,
            currentTrackIndex: Int,
            repeatMode: RepeatMode,
            shuffleEnabled: Boolean,
            sleepTimerEndOfTrack: Boolean,
            isListenTogetherGuest: Boolean,
            preferredShuffleNextIndex: Int? = null
        ): Int? {
            if (queueSize <= 1) return null
            if (repeatMode == RepeatMode.ONE) return null
            if (sleepTimerEndOfTrack || isListenTogetherGuest) return null
            val safeIdx = currentTrackIndex.coerceIn(0, queueSize - 1)
            if (shuffleEnabled) {
                if (preferredShuffleNextIndex != null &&
                    preferredShuffleNextIndex in 0 until queueSize &&
                    preferredShuffleNextIndex != safeIdx
                ) {
                    return preferredShuffleNextIndex
                }
                var candidate = Random.nextInt(queueSize)
                if (candidate == safeIdx) candidate = (candidate + 1) % queueSize
                return candidate
            }
            return when {
                safeIdx + 1 < queueSize -> safeIdx + 1
                repeatMode == RepeatMode.ALL -> 0
                else -> null
            }
        }

        internal fun clampSeekSeconds(
            requestedSeconds: Double,
            playerDurationSec: Double,
            fallbackDurationSec: Double
        ): Double {
            val effectiveDur = if (playerDurationSec > 0.0) playerDurationSec else fallbackDurationSec
            if (effectiveDur <= 0.0) return max(0.0, requestedSeconds)
            val safeMax = if (effectiveDur > 1.0) effectiveDur - 0.5 else effectiveDur
            return requestedSeconds.coerceIn(0.0, safeMax)
        }

        internal fun resolveAdaptiveManifestMimeType(mimeType: String, url: String): String? {
            val cleanMime = mimeType.substringBefore(';').trim().lowercase()
            val cleanPath = url.substringBefore('#').substringBefore('?').trim().lowercase()
            val proxiedTargetPath = runCatching {
                Uri.parse(url).getQueryParameter("url")
                    ?.substringBefore('#')
                    ?.substringBefore('?')
                    ?.trim()
                    ?.lowercase()
            }.getOrNull().orEmpty()
            return when {
                cleanMime == "application/x-mpegurl" ||
                    cleanMime == "application/vnd.apple.mpegurl" ||
                    cleanMime == "audio/mpegurl" ||
                    cleanMime == "audio/x-mpegurl" ||
                    cleanPath.endsWith(".m3u8") ||
                    proxiedTargetPath.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
                cleanMime == "application/dash+xml" ||
                    cleanPath.endsWith(".mpd") ||
                    proxiedTargetPath.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
                cleanMime == "application/vnd.ms-sstr+xml" ||
                    cleanPath.endsWith(".ism") ||
                    cleanPath.endsWith(".ism/manifest") ||
                    cleanPath.endsWith(".isml") ||
                    cleanPath.endsWith(".isml/manifest") ||
                    proxiedTargetPath.endsWith(".ism") ||
                    proxiedTargetPath.endsWith(".ism/manifest") ||
                    proxiedTargetPath.endsWith(".isml") ||
                    proxiedTargetPath.endsWith(".isml/manifest") -> MimeTypes.APPLICATION_SS
                else -> null
            }
        }

        @OptIn(UnstableApi::class)
        internal fun inferAudioMimeTypeFromPath(path: String): String {
            val ext = path.substringBefore('#').substringBefore('?').substringAfterLast('.', "").lowercase()
            return when (ext) {
                "mp3", "mp2", "mp1" -> MimeTypes.AUDIO_MPEG
                "m4a", "mp4", "fmp4", "m4b" -> MimeTypes.AUDIO_MP4
                "webm" -> MimeTypes.AUDIO_WEBM
                "opus" -> MimeTypes.AUDIO_OPUS
                "ogg", "oga" -> MimeTypes.AUDIO_OGG
                "flac" -> MimeTypes.AUDIO_FLAC
                "wav" -> MimeTypes.AUDIO_WAV
                "aac", "adts" -> "audio/aac"
                "amr" -> MimeTypes.AUDIO_AMR
                "mka", "mkv" -> MimeTypes.AUDIO_MATROSKA
                else -> MimeTypes.AUDIO_MP4
            }
        }

        /**
         * Detects the real container/codec MIME type from header magic bytes so private
         * extensionless/custom-extension (`.sdmedia`) offline files always play cleanly.
         */
        @OptIn(UnstableApi::class)
        internal fun sniffAudioMimeType(file: File): String {
            val header = runCatching {
                file.inputStream().use { input ->
                    val buf = ByteArray(16)
                    val read = input.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            }.getOrDefault(ByteArray(0))
            return sniffAudioMimeTypeFromBytes(header, fallbackPath = file.name)
        }

        @OptIn(UnstableApi::class)
        internal fun sniffAudioMimeTypeFromBytes(header: ByteArray, fallbackPath: String): String {
            if (header.size >= 8 &&
                header[4] == 'f'.code.toByte() &&
                header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() &&
                header[7] == 'p'.code.toByte()
            ) {
                return MimeTypes.AUDIO_MP4
            }
            if (header.size >= 4 &&
                header[0] == 0x1A.toByte() &&
                header[1] == 0x45.toByte() &&
                header[2] == 0xDF.toByte() &&
                header[3] == 0xA3.toByte()
            ) {
                return MimeTypes.AUDIO_WEBM
            }
            if (header.size >= 4 &&
                header[0] == 'O'.code.toByte() &&
                header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() &&
                header[3] == 'S'.code.toByte()
            ) {
                return MimeTypes.AUDIO_OGG
            }
            if (header.size >= 4 &&
                header[0] == 'f'.code.toByte() &&
                header[1] == 'L'.code.toByte() &&
                header[2] == 'a'.code.toByte() &&
                header[3] == 'C'.code.toByte()
            ) {
                return MimeTypes.AUDIO_FLAC
            }
            if (header.size >= 12 &&
                header[0] == 'R'.code.toByte() &&
                header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() &&
                header[3] == 'F'.code.toByte() &&
                header[8] == 'W'.code.toByte() &&
                header[9] == 'A'.code.toByte() &&
                header[10] == 'V'.code.toByte() &&
                header[11] == 'E'.code.toByte()
            ) {
                return MimeTypes.AUDIO_WAV
            }
            if (header.size >= 3 &&
                header[0] == 'I'.code.toByte() &&
                header[1] == 'D'.code.toByte() &&
                header[2] == '3'.code.toByte()
            ) {
                return MimeTypes.AUDIO_MPEG
            }
            if (header.size >= 2 && header[0] == 0xFF.toByte()) {
                val b1 = header[1].toInt() and 0xFF
                if (b1 == 0xF1 || b1 == 0xF9) return "audio/aac"
                if (b1 == 0xFB || b1 == 0xF3 || b1 == 0xF2 || b1 == 0xFA) return MimeTypes.AUDIO_MPEG
            }
            return inferAudioMimeTypeFromPath(fallbackPath)
        }

        internal fun parseDurationTextToMs(durationText: String?): Long {
            val raw = durationText?.trim().orEmpty()
            if (raw.isEmpty()) return 0L
            val parts = raw.split(':').mapNotNull { it.trim().toLongOrNull() }
            if (parts.isEmpty()) return 0L
            val totalSeconds = when (parts.size) {
                1 -> parts[0]
                2 -> parts[0] * 60L + parts[1]
                3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
                else -> 0L
            }
            return totalSeconds.coerceAtLeast(0L) * 1000L
        }
    }
}
