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
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.sdmusic.app.core.error.AppException
import com.sdmusic.app.core.error.ErrorMapper
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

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
    val preferredAudioQualityKbps: Int = 64
) {
    val activeStreamQualityLabel: String?
        get() = streamData?.streams?.getOrNull(selectedStreamIdx)?.let { opt ->
            if (opt.bitrate > 0) formatBitrateLabel(opt.bitrate) else opt.audioQuality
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
    private val networkMonitor: NetworkMonitor? = null
) : PlaybackActionDelegate {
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

    private var trackLoadJob: Job? = null
    private var lyricsRetryJob: Job? = null
    private var metadataRetryJob: Job? = null
    private var prefetchJob: Job? = null
    private var positionTickerJob: Job? = null
    private var pendingPlaybackAction: (() -> Unit)? = null
    private val playbackSessionCounter = AtomicInteger(0)
    private var lastNonZeroVolume: Float = 0.7f
    private var attemptedFallbackStreamIndices = mutableSetOf<Int>()
    private var hasAttemptedExpiredUrlRefresh = false
    private var lastSliderWriteMs: Long = 0L
    private var lastSliderTargetStep: Int = -1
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
            syncDeviceVolume(force = false)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startPositionTicker() else stopPositionTicker()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            val posSec = max(0L, newPosition.positionMs) / 1000.0
            _progressState.update { it.copy(currentTimeSec = posSec) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _state.update { it.copy(isBuffering = true) }
                }
                Player.STATE_READY -> {
                    val durSec = mediaController?.duration
                        ?.takeIf { it > 0L }
                        ?.let { it / 1000.0 }
                        ?: _progressState.value.durationSec
                    _progressState.update { it.copy(durationSec = max(durSec, it.durationSec)) }
                    _state.update {
                        it.copy(
                            isBuffering = false,
                            isPlayableReady = true,
                            playbackError = null
                        )
                    }
                    startPositionTicker()
                }
                Player.STATE_ENDED -> {
                    _state.update { it.copy(isPlaying = false, isBuffering = false) }
                    handleTrackEnded()
                }
                Player.STATE_IDLE -> {
                    _state.update { it.copy(isBuffering = false) }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val activeTrack = _state.value.activeTrack
            val isOnline = networkMonitor?.checkCurrentConnectivity() ?: true
            val httpCode = ErrorMapper.findHttpStatusCode(error)

            // If a signed stream URL expired (HTTP 403/410) and we haven't re-resolved fresh URLs yet,
            // bypass cache and refresh the stream once automatically before failing.
            if (activeTrack != null && (httpCode == 403 || httpCode == 410) && !hasAttemptedExpiredUrlRefresh && isOnline) {
                hasAttemptedExpiredUrlRefresh = true
                val resumePosMs = mediaController?.currentPosition?.coerceAtLeast(0L) ?: 0L
                val sessionId = playbackSessionCounter.get()
                scope.launch {
                    _state.update { it.copy(streamLoading = true, isBuffering = true, playbackError = null) }
                    try {
                        val fresh = repository.getAudioStreams(
                            videoId = activeTrack.videoId,
                            hintTitle = activeTrack.title,
                            hintArtist = activeTrack.artist,
                            bypassCache = true
                        )
                        if (sessionId != playbackSessionCounter.get()) return@launch
                        if (fresh.streams.isNotEmpty()) {
                            attemptedFallbackStreamIndices.clear()
                            val chosenIdx = findClosestBitrateIndex(fresh.streams, _state.value.preferredAudioQualityKbps)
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
                        // Fall through to mapped playback error below
                    }
                    if (sessionId == playbackSessionCounter.get()) {
                        val mapped = ErrorMapper.mapPlaybackException(error, isOnline = isOnline)
                        _state.update {
                            it.copy(
                                streamLoading = false,
                                isPlaying = false,
                                isBuffering = false,
                                playbackError = mapped
                            )
                        }
                    }
                }
                return
            }

            val currentStreamData = _state.value.streamData
            val streams = currentStreamData?.streams.orEmpty()
            // Automatically try the next available stream option if one exists (and device is online)
            val nextFallbackIdx = if (isOnline) {
                streams.indices.firstOrNull { it !in attemptedFallbackStreamIndices }
            } else null

            if (nextFallbackIdx != null && currentStreamData != null && activeTrack != null) {
                attemptedFallbackStreamIndices.add(nextFallbackIdx)
                val resumePosMs = mediaController?.currentPosition?.coerceAtLeast(0L) ?: 0L
                playResolvedStreamOption(
                    track = activeTrack,
                    streamData = currentStreamData,
                    streamIdx = nextFallbackIdx,
                    startPositionMs = resumePosMs
                )
                return
            }

            val mapped = ErrorMapper.mapPlaybackException(error, isOnline = isOnline)
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    playbackError = mapped
                )
            }
        }
    }

    init {
        syncDeviceVolume(force = true)
        registerDeviceVolumeObservers()
        connectToMediaService()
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
                    ContextCompat.RECEIVER_EXPORTED
                )
                volumeReceiverRegistered = true
            }
        }
        if (!volumeObserverRegistered) {
            runCatching {
                context.contentResolver.registerContentObserver(
                    Settings.System.CONTENT_URI,
                    true,
                    volumeSettingsObserver
                )
                volumeObserverRegistered = true
            }
        }
    }

    private fun connectToMediaService() {
        controllerFuture?.let { existing ->
            if (!existing.isDone) return
            if (mediaController != null) return
        }
        val token = SessionToken(context, ComponentName(context, SdMusicPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { controller ->
                        mediaController = controller
                        controller.addListener(playerListener)
                        controller.volume = 1f
                        pendingPlaybackAction?.let { action ->
                            pendingPlaybackAction = null
                            action()
                        }
                    }
                    .onFailure {
                        controllerFuture = null
                        mediaController = null
                        if (_state.value.activeTrack != null) {
                            _state.update {
                                it.copy(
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

    override fun skipToNextFromSession() {
        scope.launch { playNextTrack() }
    }

    override fun skipToPreviousFromSession() {
        scope.launch { playPreviousTrack() }
    }

    override fun resumeOrRetryFromSession() {
        scope.launch { retryCurrentTrack() }
    }

    fun updatePreferredAudioQuality(kbps: Int) {
        _state.update { it.copy(preferredAudioQualityKbps = kbps) }
        val currentStreams = _state.value.streamData?.streams.orEmpty()
        if (currentStreams.isNotEmpty()) {
            val bestIdx = findClosestBitrateIndex(currentStreams, kbps)
            if (bestIdx != _state.value.selectedStreamIdx) {
                selectStreamIndex(bestIdx)
            }
        }
    }

    private fun findClosestBitrateIndex(streams: List<MusicAudioStreamOption>, targetKbps: Int): Int {
        if (streams.isEmpty()) return 0
        val targetBps = (if (targetKbps > 0) targetKbps else 64) * 1000
        var bestIdx = 0
        var minDiff = Int.MAX_VALUE
        streams.forEachIndexed { idx, opt ->
            val diff = abs((if (opt.bitrate > 0) opt.bitrate else targetBps) - targetBps)
            if (diff < minDiff) {
                minDiff = diff
                bestIdx = idx
            }
        }
        return bestIdx
    }

    fun loadAndPlayTrack(
        track: QueueTrack,
        nextQueue: List<QueueTrack>? = null,
        indexInQueue: Int? = null
    ) {
        if (!MusicApiClient.isValidVideoId(track.videoId)) {
            _state.update {
                it.copy(
                    playbackError = PlaybackError(
                        code = PlaybackErrorCode.INVALID_TRACK,
                        message = "Invalid track identifier. Choose another track.",
                        recoverable = false
                    )
                )
            }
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
        pendingPlaybackAction = null
        attemptedFallbackStreamIndices.clear()
        hasAttemptedExpiredUrlRefresh = false

        _progressState.value = PlaybackProgressState(
            currentTimeSec = 0.0,
            durationSec = (track.durationSeconds ?: 0).toDouble(),
            bufferedPercent = 0f
        )

        _state.update {
            it.copy(
                queue = resolvedQueue,
                currentTrackIndex = resolvedIndex,
                activeTrack = track,
                streamLoading = true,
                songLoading = true,
                metadataLoading = true,
                metadataError = null,
                lyricsLoading = true,
                lyricsError = null,
                isBuffering = true,
                isPlayableReady = false,
                playbackError = null,
                streamData = null,
                lyricsData = null
            )
        }

        trackLoadJob = scope.launch {
            val isOnline = networkMonitor?.checkCurrentConnectivity() ?: true

            // 1. Resolve audio stream with retries
            val streamDeferred = async {
                resolveStreamWithRetry(track.videoId, track.title, track.artist)
            }
            // 2. Fetch song details, hydrated metadata, and synced lyrics concurrently
            val songDetailsDeferred = async {
                try {
                    Result.success(repository.getSongDetails(track.videoId))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
            }
            val metadataDeferred = async {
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
            val lyricsDeferred = async {
                try {
                    Result.success(
                        repository.getSyncedLyrics(track.title, track.artist, track.videoId)
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
            }

            // Start playback as soon as stream resolves (do not block on lyrics/metadata)
            val streamResult = try {
                Result.success(streamDeferred.await())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
            if (sessionId != playbackSessionCounter.get()) return@launch

            streamResult.onSuccess { streamRes ->
                val streams = streamRes.streams
                if (streams.isEmpty()) {
                    _state.update {
                        it.copy(
                            streamLoading = false,
                            isBuffering = false,
                            streamData = streamRes,
                            playbackError = PlaybackError(
                                code = PlaybackErrorCode.UNAVAILABLE,
                                message = "No playable audio stream was found for this track.",
                                recoverable = true
                            )
                        )
                    }
                } else {
                    val chosenIdx = findClosestBitrateIndex(streams, _state.value.preferredAudioQualityKbps)
                    attemptedFallbackStreamIndices.add(chosenIdx)
                    _progressState.update {
                        it.copy(durationSec = max(it.durationSec, (streamRes.durationSeconds ?: 0).toDouble()))
                    }
                    _state.update {
                        it.copy(
                            streamData = streamRes,
                            selectedStreamIdx = chosenIdx,
                            streamLoading = false
                        )
                    }
                    playResolvedStreamOption(track, streamRes, chosenIdx, startPositionMs = 0L)
                    preResolveQueueNeighbors(resolvedQueue, resolvedIndex)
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
                _state.update {
                    it.copy(
                        streamLoading = false,
                        isBuffering = false,
                        playbackError = PlaybackError(
                            code = code,
                            message = uiErr.message,
                            recoverable = uiErr.isRetryable
                        )
                    )
                }
            }

            // Apply song details, metadata, and lyrics as they complete
            val details = songDetailsDeferred.await().getOrNull()
            if (sessionId == playbackSessionCounter.get()) {
                _progressState.update {
                    it.copy(durationSec = max(it.durationSec, (details?.durationSeconds ?: 0).toDouble()))
                }
                _state.update { state ->
                    val updatedQueue = if (state.queue.size <= 1 && !details?.related.isNullOrEmpty()) {
                        val relatedTracks = details!!.related.mapNotNull { it.toQueueTrack() }
                        (state.queue + relatedTracks).distinctBy { it.videoId }
                    } else {
                        state.queue
                    }
                    state.copy(
                        songDetails = details,
                        songLoading = false,
                        queue = updatedQueue
                    )
                }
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

    fun retryLyrics() {
        val track = _state.value.activeTrack ?: return
        val sessionId = playbackSessionCounter.get()
        lyricsRetryJob?.cancel()
        _state.update { it.copy(lyricsLoading = true, lyricsError = null) }
        lyricsRetryJob = scope.launch {
            try {
                val lyrics = repository.getSyncedLyrics(track.title, track.artist, track.videoId)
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
        maxRetries: Int = 1
    ): MusicStreamResponse {
        var lastError: Throwable? = null
        for (attempt in 0..maxRetries) {
            try {
                val res = repository.getAudioStreams(
                    videoId = videoId,
                    hintTitle = title,
                    hintArtist = artist,
                    bypassCache = attempt > 0
                )
                if (res.streams.isNotEmpty() || attempt == maxRetries) {
                    return res
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                if (attempt == maxRetries) throw e
            }
            delay(250L)
        }
        throw lastError ?: IllegalStateException("Stream lookup failed.")
    }

    private fun playResolvedStreamOption(
        track: QueueTrack,
        streamData: MusicStreamResponse,
        streamIdx: Int,
        startPositionMs: Long
    ) {
        val option = streamData.streams.getOrNull(streamIdx) ?: return
        val controller = mediaController
        if (controller == null) {
            pendingPlaybackAction = {
                if (_state.value.activeTrack?.videoId == track.videoId) {
                    playResolvedStreamOption(track, streamData, streamIdx, startPositionMs)
                }
            }
            connectToMediaService()
            return
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album?.name ?: "SD MUSIC")
            .apply {
                if (track.thumbnail.isNotBlank()) {
                    runCatching { Uri.parse(track.thumbnail) }.getOrNull()?.let { setArtworkUri(it) }
                }
            }
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(option.url)
            .setMimeType(option.mimeType)
            .setMediaMetadata(metadata)
            .build()

        _state.update { it.copy(selectedStreamIdx = streamIdx, isBuffering = true, playbackError = null) }
        controller.volume = 1f
        controller.setMediaItem(mediaItem, startPositionMs)
        controller.prepare()
        controller.play()
    }

    private fun preResolveQueueNeighbors(targetQueue: List<QueueTrack>, targetIndex: Int) {
        prefetchJob?.cancel()
        if (targetQueue.size <= 1 || targetIndex !in targetQueue.indices) return
        val repeatAll = _state.value.repeatMode == RepeatMode.ALL
        val offsets = listOf(1, -1)
        prefetchJob = scope.launch(Dispatchers.IO) {
            delay(450L)
            for (offset in offsets) {
                if (!isActive) break
                var idx = targetIndex + offset
                if (idx >= targetQueue.size) {
                    if (repeatAll) idx %= targetQueue.size else continue
                } else if (idx < 0) {
                    if (repeatAll) idx = ((idx % targetQueue.size) + targetQueue.size) % targetQueue.size else continue
                }
                val candidate = targetQueue.getOrNull(idx) ?: continue
                try {
                    repository.getAudioStreams(candidate.videoId, candidate.title, candidate.artist)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Best-effort neighbor prefetch
                }
            }
        }
    }

    fun selectStreamIndex(idx: Int) {
        val st = _state.value
        val track = st.activeTrack ?: return
        val streamData = st.streamData ?: return
        if (idx !in streamData.streams.indices || idx == st.selectedStreamIdx) return
        val currentPosMs = mediaController?.currentPosition?.coerceAtLeast(0L)
            ?: (_progressState.value.currentTimeSec * 1000).toLong()
        attemptedFallbackStreamIndices.add(idx)
        playResolvedStreamOption(track, streamData, idx, currentPosMs)
    }

    fun togglePlayPause() {
        val controller = mediaController
        if (controller == null) {
            connectToMediaService()
            retryCurrentTrack()
            return
        }
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (controller.playbackState == Player.STATE_IDLE || controller.mediaItemCount == 0) {
                retryCurrentTrack()
            } else {
                controller.play()
            }
        }
    }

    fun seekTo(seconds: Double) {
        val controller = mediaController ?: return
        val dur = _progressState.value.durationSec
        val clamped = if (dur > 0.0) seconds.coerceIn(0.0, dur) else max(0.0, seconds)
        controller.seekTo((clamped * 1000.0).toLong())
        _progressState.update { it.copy(currentTimeSec = clamped) }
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
    }

    private fun handleTrackEnded() {
        val st = _state.value
        if (st.repeatMode == RepeatMode.ONE) {
            seekTo(0.0)
            mediaController?.play()
            return
        }
        playNextTrack(fromAutoEnd = true)
    }

    fun playNextTrack(fromAutoEnd: Boolean = false) {
        val st = _state.value
        val q = st.queue
        if (q.isEmpty()) return

        val nextIdx = when {
            st.shuffleEnabled && q.size > 1 -> {
                var candidate = Random.nextInt(q.size)
                if (candidate == st.currentTrackIndex) candidate = (candidate + 1) % q.size
                candidate
            }
            st.currentTrackIndex + 1 < q.size -> st.currentTrackIndex + 1
            st.repeatMode == RepeatMode.ALL || !fromAutoEnd -> 0
            else -> return
        }
        loadAndPlayTrack(q[nextIdx], q, nextIdx)
    }

    fun playPreviousTrack() {
        val st = _state.value
        val q = st.queue
        if (q.isEmpty()) return

        val currentPosMs = mediaController?.currentPosition ?: 0L
        if (currentPosMs > 3000L || _progressState.value.currentTimeSec > 3.0) {
            seekTo(0.0)
            return
        }

        val prevIdx = when {
            st.currentTrackIndex - 1 >= 0 -> st.currentTrackIndex - 1
            st.repeatMode == RepeatMode.ALL -> q.lastIndex
            else -> 0
        }
        loadAndPlayTrack(q[prevIdx], q, prevIdx)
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
        }
    }

    fun addTrackToQueue(track: QueueTrack) {
        val hadActive = _state.value.activeTrack != null
        _state.update { st ->
            st.copy(queue = st.queue + track)
        }
        if (!hadActive) {
            loadAndPlayTrack(track, listOf(track), 0)
        }
    }

    fun playQueueIndex(idx: Int) {
        val q = _state.value.queue
        if (idx !in q.indices) return
        loadAndPlayTrack(q[idx], q, idx)
    }

    fun retryCurrentTrack() {
        val st = _state.value
        val track = st.activeTrack ?: return
        connectToMediaService()
        loadAndPlayTrack(track, st.queue, st.currentTrackIndex)
    }

    fun stopAndDismissPlayer() {
        trackLoadJob?.cancel()
        lyricsRetryJob?.cancel()
        metadataRetryJob?.cancel()
        prefetchJob?.cancel()
        pendingPlaybackAction = null
        stopPositionTicker()
        _progressState.value = PlaybackProgressState()
        _state.update {
            MusicPlayerUiState(
                volume = it.volume,
                isMuted = it.isMuted,
                shuffleEnabled = it.shuffleEnabled,
                repeatMode = it.repeatMode,
                preferredAudioQualityKbps = it.preferredAudioQualityKbps
            )
        }
        mediaController?.stop()
        mediaController?.clearMediaItems()
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null) {
                    val posSec = max(0L, controller.currentPosition) / 1000.0
                    val durMs = controller.duration
                    val prev = _progressState.value
                    val durSec = if (durMs > 0L) durMs / 1000.0 else prev.durationSec
                    val bufPct = (controller.bufferedPercentage / 100f).coerceIn(0f, 1f)
                    if (
                        abs(posSec - prev.currentTimeSec) >= 0.15 ||
                        abs(durSec - prev.durationSec) >= 0.5 ||
                        abs(bufPct - prev.bufferedPercent) >= 0.02f
                    ) {
                        _progressState.value = PlaybackProgressState(
                            currentTimeSec = posSec,
                            durationSec = max(durSec, 0.0),
                            bufferedPercent = bufPct
                        )
                    }
                }
                delay(250L)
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
        prefetchJob?.cancel()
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
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        mediaController = null
        scope.cancel()
    }

    private companion object {
        const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        const val ACTION_STREAM_MUTE_CHANGED = "android.media.STREAM_MUTE_CHANGED_ACTION"
        const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    }
}
