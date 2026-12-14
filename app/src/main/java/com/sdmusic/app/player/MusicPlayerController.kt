package com.sdmusic.app.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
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
    val streamData: MusicStreamResponse? = null,
    val selectedStreamIdx: Int = 0,
    val streamLoading: Boolean = false,
    val playbackError: PlaybackError? = null,
    val lyricsData: MusicLyricsResponse? = null,
    val lyricsLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isPlayableReady: Boolean = false,
    val volume: Float = 0.9f,
    val isMuted: Boolean = false,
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
    private val repository: MusicRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(MusicPlayerUiState())
    val state: StateFlow<MusicPlayerUiState> = _state.asStateFlow()

    private val _progressState = MutableStateFlow(PlaybackProgressState())
    val progressState: StateFlow<PlaybackProgressState> = _progressState.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private var trackLoadJob: Job? = null
    private var prefetchJob: Job? = null
    private var positionTickerJob: Job? = null
    private var pendingPlaybackAction: (() -> Unit)? = null
    private val playbackSessionCounter = AtomicInteger(0)
    private var lastNonZeroVolume: Float = 0.9f
    private var attemptedFallbackStreamIndices = mutableSetOf<Int>()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startPositionTicker() else stopPositionTicker()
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
            val currentStreamData = _state.value.streamData
            val streams = currentStreamData?.streams.orEmpty()
            // Automatically try the next available stream option if one exists
            val nextFallbackIdx = streams.indices.firstOrNull { it !in attemptedFallbackStreamIndices }
            if (nextFallbackIdx != null && currentStreamData != null) {
                attemptedFallbackStreamIndices.add(nextFallbackIdx)
                val resumePosMs = mediaController?.currentPosition?.coerceAtLeast(0L) ?: 0L
                playResolvedStreamOption(
                    track = _state.value.activeTrack ?: return,
                    streamData = currentStreamData,
                    streamIdx = nextFallbackIdx,
                    startPositionMs = resumePosMs
                )
                return
            }

            val mapped = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> PlaybackError(
                    code = PlaybackErrorCode.NETWORK,
                    message = "Network error interrupted the audio stream. Tap Retry to resume.",
                    recoverable = true
                )
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> PlaybackError(
                    code = PlaybackErrorCode.MEDIA_DECODE,
                    message = "This audio stream could not be decoded. Tap Retry or choose another quality.",
                    recoverable = true
                )
                else -> PlaybackError(
                    code = PlaybackErrorCode.UNKNOWN,
                    message = error.localizedMessage ?: "Audio stream failed to play. Tap Retry or skip.",
                    recoverable = true
                )
            }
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
        connectToMediaService()
    }

    private fun connectToMediaService() {
        val token = SessionToken(context, ComponentName(context, SdMusicPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { controller ->
                    mediaController = controller
                    controller.addListener(playerListener)
                    applyVolumeToController()
                    pendingPlaybackAction?.let { action ->
                        pendingPlaybackAction = null
                        action()
                    }
                }
            },
            ContextCompat.getMainExecutor(context)
        )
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
        prefetchJob?.cancel()
        pendingPlaybackAction = null
        attemptedFallbackStreamIndices.clear()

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
                lyricsLoading = true,
                isBuffering = true,
                isPlayableReady = false,
                playbackError = null,
                streamData = null,
                lyricsData = null
            )
        }

        trackLoadJob = scope.launch {
            // 1. Resolve audio stream with retries
            val streamDeferred = async {
                resolveStreamWithRetry(track.videoId, track.title, track.artist)
            }
            // 2. Fetch song details, hydrated metadata, and synced lyrics concurrently
            val songDetailsDeferred = async {
                runCatching { repository.getSongDetails(track.videoId) }.getOrNull()
            }
            val metadataDeferred = async {
                runCatching {
                    repository.getTrackAndArtistMetadata(track.videoId, track.title, track.artist)
                }.getOrNull()
            }
            val lyricsDeferred = async {
                runCatching {
                    repository.getSyncedLyrics(track.title, track.artist, track.videoId)
                }.getOrNull()
            }

            // Start playback as soon as stream resolves (do not block on lyrics/metadata)
            val streamResult = runCatching { streamDeferred.await() }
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
                                message = "No direct full-track audio stream is available for this track right now.",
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
                _state.update {
                    it.copy(
                        streamLoading = false,
                        isBuffering = false,
                        playbackError = PlaybackError(
                            code = PlaybackErrorCode.NETWORK,
                            message = err.localizedMessage ?: "Failed to load audio stream. Tap Retry.",
                            recoverable = true
                        )
                    )
                }
            }

            // Apply song details, metadata, and lyrics as they complete
            val details = songDetailsDeferred.await()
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

            val meta = metadataDeferred.await()
            if (sessionId == playbackSessionCounter.get()) {
                _state.update { it.copy(trackMetadata = meta, metadataLoading = false) }
            }

            val lyrics = lyricsDeferred.await()
            if (sessionId == playbackSessionCounter.get()) {
                _state.update { it.copy(lyricsData = lyrics, lyricsLoading = false) }
            }
        }
    }

    private suspend fun resolveStreamWithRetry(
        videoId: String,
        title: String,
        artist: String,
        maxRetries: Int = 2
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
            delay(320L * (1L shl attempt))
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
            return
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album?.name ?: "SD MUSIC")
            .apply {
                if (track.thumbnail.isNotBlank()) {
                    setArtworkUri(Uri.parse(track.thumbnail))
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
        controller.setMediaItem(mediaItem, startPositionMs)
        controller.prepare()
        controller.play()
        applyVolumeToController()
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
                runCatching {
                    repository.getAudioStreams(candidate.videoId, candidate.title, candidate.artist)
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
        val controller = mediaController ?: return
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

    fun setVolume(nextVolume: Float) {
        val clamped = nextVolume.coerceIn(0f, 1f)
        if (clamped > 0f) lastNonZeroVolume = clamped
        _state.update { it.copy(volume = clamped, isMuted = clamped == 0f) }
        applyVolumeToController()
    }

    fun toggleMute() {
        val st = _state.value
        if (st.isMuted || st.volume == 0f) {
            val restored = if (lastNonZeroVolume > 0f) lastNonZeroVolume else 0.9f
            _state.update { it.copy(isMuted = false, volume = restored) }
        } else {
            lastNonZeroVolume = st.volume
            _state.update { it.copy(isMuted = true) }
        }
        applyVolumeToController()
    }

    private fun applyVolumeToController() {
        val st = _state.value
        mediaController?.volume = if (st.isMuted) 0f else st.volume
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

        if (_progressState.value.currentTimeSec > 3.0) {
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
        loadAndPlayTrack(track, st.queue, st.currentTrackIndex)
    }

    fun stopAndDismissPlayer() {
        trackLoadJob?.cancel()
        prefetchJob?.cancel()
        pendingPlaybackAction = null
        stopPositionTicker()
        mediaController?.stop()
        mediaController?.clearMediaItems()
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
        prefetchJob?.cancel()
        pendingPlaybackAction = null
        stopPositionTicker()
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        mediaController = null
        scope.cancel()
    }
}
