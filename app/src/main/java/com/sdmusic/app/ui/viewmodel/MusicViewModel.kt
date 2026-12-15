package com.sdmusic.app.ui.viewmodel

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sdmusic.app.core.error.AppException
import com.sdmusic.app.core.error.ErrorMapper
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.auth.SupabaseAuthClient
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.repository.MusicRepository
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

@Immutable
sealed interface MusicScreen {
    data object Home : MusicScreen
    data object NowPlaying : MusicScreen
    data class Album(val browseId: String, val titleHint: String? = null) : MusicScreen
    data class Artist(val browseId: String, val nameHint: String? = null) : MusicScreen
    data class Playlist(val playlistId: String, val titleHint: String? = null) : MusicScreen
    data object Settings : MusicScreen
    data object Login : MusicScreen
}

@Immutable
data class MusicBrowserUiState(
    val navStack: List<MusicScreen> = listOf(MusicScreen.Home),
    val isOffline: Boolean = false,
    val selectedMood: String = "all",
    val isHeaderSearchOpen: Boolean = false,
    val searchQuery: String = "",
    val submittedQuery: String = "",
    val searchFilter: String = "",
    val searchResults: List<MusicSearchItem> = emptyList(),
    val searchLoading: Boolean = false,
    val searchError: UiError? = null,
    val suggestions: List<String> = emptyList(),
    val showSuggestions: Boolean = false,
    // Home Discovery
    val discoverSpotlight: MusicDiscoverSpotlight? = null,
    val featuredArtists: List<MusicSearchItem> = emptyList(),
    val songMixes: List<MusicSearchItem> = emptyList(),
    val homeSections: List<MusicHomeShelf> = emptyList(),
    val recBatches: List<RecommendationBatch> = emptyList(),
    val recNextPage: Int? = 0,
    val recHasMore: Boolean = true,
    val recLoadingInitial: Boolean = true,
    val recLoadingMore: Boolean = false,
    val isPullRefreshing: Boolean = false,
    val recError: UiError? = null,
    val recLoadMoreError: UiError? = null,
    // Spotlight Hydrated Metadata
    val spotlightMetadata: MusicTrackMetadataResponse? = null,
    val spotlightMetadataLoading: Boolean = false,
    val spotlightMetadataError: UiError? = null,
    // Detail Screens
    val albumDetails: MusicAlbumDetails? = null,
    val albumLoading: Boolean = false,
    val albumError: UiError? = null,
    val artistDetails: MusicArtistDetails? = null,
    val artistLoading: Boolean = false,
    val artistError: UiError? = null,
    val playlistDetails: MusicPlaylistDetails? = null,
    val playlistLoading: Boolean = false,
    val playlistError: UiError? = null,
    // Snackbar / Notice feedback
    val noticeMessage: String? = null,
    val noticeIsError: Boolean = false
) {
    val currentScreen: MusicScreen
        get() = navStack.lastOrNull() ?: MusicScreen.Home
}

class MusicViewModel(
    private val authClient: SupabaseAuthClient,
    private val repository: MusicRepository,
    private val preferencesRepository: MusicPreferencesRepository,
    val playerController: MusicPlayerController,
    private val networkMonitor: NetworkMonitor
) : ViewModel() {

    private val vmErrorHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        val msg = ErrorMapper.toUserMessage(
            throwable = throwable,
            fallbackMessage = "An unexpected error occurred.",
            isOnline = networkMonitor.checkCurrentConnectivity()
        )
        showErrorNotice(msg)
    }

    val preferences: StateFlow<MusicUserPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, MusicUserPreferences())

    private val _playerState = MutableStateFlow(playerController.state.value)
    val playerState: StateFlow<MusicPlayerUiState> = _playerState.asStateFlow()

    private val _progressState = MutableStateFlow(playerController.progressState.value)
    val progressState: StateFlow<PlaybackProgressState> = _progressState.asStateFlow()

    private val _isPlayingState = MutableStateFlow(playerController.state.value.isPlaying)
    val isPlayingState: StateFlow<Boolean> = _isPlayingState.asStateFlow()

    private val _isBufferingState = MutableStateFlow(
        playerController.state.value.isBuffering || playerController.state.value.streamLoading
    )
    val isBufferingState: StateFlow<Boolean> = _isBufferingState.asStateFlow()

    private val _authState = MutableStateFlow(AuthUiState())
    val authState: StateFlow<AuthUiState> = _authState.asStateFlow()

    private val _uiState = MutableStateFlow(
        MusicBrowserUiState(isOffline = !networkMonitor.checkCurrentConnectivity())
    )
    val uiState: StateFlow<MusicBrowserUiState> = _uiState.asStateFlow()

    private val seenRecVideoIds = HashSet<String>()
    private var pullRefreshPage = 1
    private var discoveryJob: Job? = null
    private var searchJob: Job? = null
    private var suggestionJob: Job? = null
    private var detailJob: Job? = null
    private var spotlightMetadataJob: Job? = null
    private var noticeJob: Job? = null
    private var vmProgressJob: Job? = null
    private var attachedPlayer: Player? = null
    private var lastLoadedFeedKey: String = ""
    private var lastSearchSource: MusicSearchSource? = null
    private var lastSpotlightTrack: MusicSearchItem? = null

    private fun activeAttachedPlayer(): Player? {
        val player = attachedPlayer ?: return null
        return if (player is MediaController && !player.isConnected) null else player
    }

    private val media3PlayerListener = object : Player.Listener {
        private fun isForActiveTrack(player: Player): Boolean {
            val activeId = _playerState.value.activeTrack?.videoId ?: return false
            val mediaId = player.currentMediaItem?.mediaId
            if (mediaId.isNullOrEmpty()) return true
            return mediaId == activeId
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (!isForActiveTrack(player)) return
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
                syncFromMedia3Player(player)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            activeAttachedPlayer()?.let { player ->
                if (!isForActiveTrack(player)) return
                if (_playerState.value.streamLoading && !isPlaying) return
                syncFromMedia3Player(player)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            activeAttachedPlayer()?.let { player ->
                if (!isForActiveTrack(player)) return
                if (playbackState == Player.STATE_ENDED) {
                    if (_playerState.value.streamLoading || player.mediaItemCount == 0) return
                    playerController.clearPendingSeekTarget()
                    _playerState.update { it.copy(isPlaying = false, isBuffering = false) }
                    _isPlayingState.value = false
                    _isBufferingState.value = false
                    stopVmProgressPolling()
                    return
                }
                syncFromMedia3Player(player)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            activeAttachedPlayer()?.let { player ->
                if (!isForActiveTrack(player)) return
                syncFromMedia3Player(player)
            }
        }

        override fun onIsLoadingChanged(isLoading: Boolean) {
            activeAttachedPlayer()?.let { player ->
                if (!isForActiveTrack(player)) return
                syncFromMedia3Player(player)
            }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            activeAttachedPlayer()?.let { player ->
                if (!isForActiveTrack(player)) return
                syncFromMedia3Player(player)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            activeAttachedPlayer()?.let { player ->
                if (!isForActiveTrack(player)) return
                syncFromMedia3Player(player)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            activeAttachedPlayer()?.let { player ->
                if (!isForActiveTrack(player) || _playerState.value.streamLoading) return
                stopVmProgressPolling()
                _playerState.update { it.copy(isPlaying = false, isBuffering = false) }
                _isPlayingState.value = false
                _isBufferingState.value = false
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            activeAttachedPlayer()?.let { player ->
                if (!isForActiveTrack(player) || _playerState.value.streamLoading) return
                if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                    reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
                ) {
                    playerController.clearPendingSeekTarget()
                }
                val posSec = max(0L, newPosition.positionMs) / 1000.0
                _progressState.update { it.copy(currentTimeSec = posSec) }
                syncFromMedia3Player(player)
            }
        }
    }

    init {
        viewModelScope.launch(vmErrorHandler) {
            playerController.state.collect { controllerState ->
                val player = activeAttachedPlayer()
                val mergedState = if (player != null && controllerState.activeTrack != null) {
                    mergeLiveMedia3State(controllerState, player)
                } else {
                    controllerState
                }
                _playerState.value = mergedState
                _isPlayingState.value = mergedState.isPlaying
                _isBufferingState.value = mergedState.isBuffering || mergedState.streamLoading
                if (player != null && mergedState.activeTrack != null) {
                    syncProgressAndPollingFromMedia3(player, mergedState)
                } else if (mergedState.activeTrack == null) {
                    stopVmProgressPolling()
                }
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            playerController.progressState.collect { controllerProgress ->
                _progressState.value = controllerProgress
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            playerController.activePlayerFlow.collect { player ->
                attachedPlayer?.removeListener(media3PlayerListener)
                attachedPlayer = player
                val live = activeAttachedPlayer()
                if (live != null) {
                    live.addListener(media3PlayerListener)
                    syncFromMedia3Player(live)
                } else {
                    stopVmProgressPolling()
                }
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            try {
                val saved = authClient.loadSavedSession()
                _authState.update { it.copy(user = saved?.user, isRestoring = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _authState.update { it.copy(user = null, isRestoring = false) }
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            var wasOffline = !networkMonitor.checkCurrentConnectivity()
            networkMonitor.isOnline.collect { online ->
                _uiState.update { it.copy(isOffline = !online) }
                if (wasOffline && online) {
                    val st = _uiState.value
                    if (st.recError != null && st.songMixes.isEmpty() && !st.recLoadingInitial) {
                        loadInitialDiscovery(bypassCache = true)
                    }
                    if (st.submittedQuery.isNotBlank() && st.searchError != null && st.searchResults.isEmpty()) {
                        executeSearch(st.submittedQuery, bypassCache = true)
                    }
                }
                wasOffline = !online
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            playerController.state
                .map { it.volumeControlWarning }
                .distinctUntilChanged()
                .collect { warning ->
                    if (!warning.isNullOrBlank()) {
                        showErrorNotice(warning)
                        playerController.clearVolumeControlWarning()
                    }
                }
        }

        viewModelScope.launch(vmErrorHandler) {
            preferences.collect { prefs ->
                val nextKey = "${prefs.searchSource.apiValue}|${_uiState.value.selectedMood}|${prefs.selectedLanguages.joinToString(",")}"
                if (nextKey != lastLoadedFeedKey) {
                    loadInitialDiscovery(bypassCache = false)
                }
                val sourceChanged = lastSearchSource != null && lastSearchSource != prefs.searchSource
                lastSearchSource = prefs.searchSource
                if (sourceChanged) {
                    val submitted = _uiState.value.submittedQuery
                    if (submitted.isNotBlank()) {
                        executeSearch(submitted, filterOverride = "")
                    }
                }
            }
        }
    }

    fun syncPlaybackFromMedia3() {
        playerController.syncPlaybackStateFromController()
        activeAttachedPlayer()?.let { syncFromMedia3Player(it) }
    }

    private fun mergeLiveMedia3State(
        base: MusicPlayerUiState,
        player: Player
    ): MusicPlayerUiState {
        val activeId = base.activeTrack?.videoId ?: return base
        val mediaId = player.currentMediaItem?.mediaId
        if (!mediaId.isNullOrEmpty() && mediaId != activeId) return base

        val playbackState = player.playbackState
        val actualPlaying = player.isPlaying
        val playWhenReady = player.playWhenReady

        val resolvedBuffering = when {
            base.streamLoading -> true
            actualPlaying -> false
            playbackState == Player.STATE_BUFFERING -> playWhenReady
            else -> false
        }
        val resolvedStreamLoading = if (actualPlaying || playbackState == Player.STATE_READY) {
            false
        } else {
            base.streamLoading
        }
        val resolvedPlayableReady = actualPlaying ||
            playbackState == Player.STATE_READY ||
            (base.isPlayableReady && playbackState == Player.STATE_BUFFERING)
        val resolvedError = if (actualPlaying || playbackState == Player.STATE_READY) null else base.playbackError

        return if (
            base.isPlaying == actualPlaying &&
            base.isBuffering == resolvedBuffering &&
            base.streamLoading == resolvedStreamLoading &&
            base.isPlayableReady == resolvedPlayableReady &&
            base.playbackError == resolvedError
        ) {
            base
        } else {
            base.copy(
                isPlaying = actualPlaying,
                isBuffering = resolvedBuffering,
                streamLoading = resolvedStreamLoading,
                isPlayableReady = resolvedPlayableReady,
                playbackError = resolvedError
            )
        }
    }

    private fun syncFromMedia3Player(player: Player) {
        val current = _playerState.value
        val activeId = current.activeTrack?.videoId ?: return
        val mediaId = player.currentMediaItem?.mediaId
        if (!mediaId.isNullOrEmpty() && mediaId != activeId) return

        val updated = mergeLiveMedia3State(current, player)
        if (updated != current) {
            _playerState.value = updated
        }
        _isPlayingState.value = updated.isPlaying
        _isBufferingState.value = updated.isBuffering || updated.streamLoading
        syncProgressAndPollingFromMedia3(player, updated)
    }

    private fun syncProgressAndPollingFromMedia3(
        player: Player,
        resolvedState: MusicPlayerUiState
    ) {
        val playbackState = player.playbackState
        val actualPlaying = player.isPlaying
        val playWhenReady = player.playWhenReady

        if (!resolvedState.streamLoading && (playbackState != Player.STATE_IDLE || player.mediaItemCount > 0)) {
            val rawPosSec = max(0L, player.currentPosition) / 1000.0
            val posSec = playerController.resolveEffectivePositionSec(rawPosSec)
            val durMs = player.duration
            val prev = _progressState.value
            val durSec = if (durMs > 0L && durMs != C.TIME_UNSET) {
                durMs / 1000.0
            } else {
                prev.durationSec
            }
            val bufferedPosMs = max(0L, player.bufferedPosition)
            val bufPct = when {
                durMs > 0L && durMs != C.TIME_UNSET ->
                    (bufferedPosMs.toDouble() / durMs.toDouble()).toFloat().coerceIn(0f, 1f)
                else -> (player.bufferedPercentage / 100f).coerceIn(0f, 1f)
            }
            if (
                abs(posSec - prev.currentTimeSec) >= 0.04 ||
                abs(durSec - prev.durationSec) >= 0.25 ||
                abs(bufPct - prev.bufferedPercent) >= 0.005f
            ) {
                _progressState.value = PlaybackProgressState(
                    currentTimeSec = posSec,
                    durationSec = max(durSec, 0.0),
                    bufferedPercent = bufPct
                )
            }
        }

        val stillBuffering = (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) &&
            player.isLoading &&
            player.bufferedPercentage < 100
        if (actualPlaying || (playWhenReady && playbackState == Player.STATE_BUFFERING) || stillBuffering) {
            startVmProgressPolling()
        } else if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED || !playWhenReady) {
            stopVmProgressPolling()
        }
    }

    private fun startVmProgressPolling() {
        if (vmProgressJob?.isActive == true) return
        vmProgressJob = viewModelScope.launch(vmErrorHandler) {
            while (isActive) {
                val player = activeAttachedPlayer()
                if (player != null) {
                    syncFromMedia3Player(player)
                } else {
                    break
                }
                delay(150L)
            }
        }
    }

    private fun stopVmProgressPolling() {
        vmProgressJob?.cancel()
        vmProgressJob = null
    }

    override fun onCleared() {
        stopVmProgressPolling()
        attachedPlayer?.removeListener(media3PlayerListener)
        attachedPlayer = null
        super.onCleared()
    }

    // -------------------------------------------------------------------------
    // Authentication
    // -------------------------------------------------------------------------
    fun openLogin() {
        _authState.update { it.copy(errorMessage = null, statusMessage = null) }
        pushScreen(MusicScreen.Login)
    }

    fun clearAuthMessages() {
        _authState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun getGoogleOAuthUri(): Uri = authClient.buildGoogleOAuthUri()

    fun reportAuthLaunchFailure(throwable: Throwable) {
        val msg = ErrorMapper.toUserMessage(
            throwable = throwable,
            fallbackMessage = "No browser app found to open Google sign-in.",
            isOnline = networkMonitor.checkCurrentConnectivity()
        )
        _authState.update { it.copy(isLoading = false, errorMessage = msg) }
        showErrorNotice(msg)
    }

    fun handleAuthCallbackUri(uri: Uri) {
        viewModelScope.launch(vmErrorHandler) {
            _authState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val session = authClient.handleAuthCallbackUri(uri)
                if (session != null) {
                    _authState.update {
                        it.copy(
                            user = session.user,
                            isLoading = false,
                            statusMessage = "Signed in as ${session.user.displayName}"
                        )
                    }
                    showNotice("Signed in as ${session.user.displayName}")
                } else {
                    val msg = "Google sign-in could not be completed. Please try again."
                    _authState.update { it.copy(isLoading = false, errorMessage = msg) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AppException.AuthException) {
                val msg = e.message ?: "Google sign-in failed."
                _authState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = if (e.isCancelled) null else msg,
                        statusMessage = if (e.isCancelled) msg else null
                    )
                }
                if (e.isCancelled) showNotice(msg) else showErrorNotice(msg)
            } catch (e: Exception) {
                val msg = ErrorMapper.toUserMessage(
                    e,
                    fallbackMessage = "Sign-in callback failed. Please try again.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _authState.update { it.copy(isLoading = false, errorMessage = msg) }
                showErrorNotice(msg)
            }
        }
    }

    fun signInWithEmail(email: String, password: String) {
        viewModelScope.launch(vmErrorHandler) {
            _authState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val session = authClient.signInWithEmail(email, password)
                _authState.update {
                    it.copy(
                        user = session.user,
                        isLoading = false,
                        statusMessage = "Welcome back, ${session.user.displayName}"
                    )
                }
                showNotice("Signed in as ${session.user.displayName}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = ErrorMapper.toUserMessage(
                    e,
                    fallbackMessage = "Invalid email or password.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _authState.update { it.copy(isLoading = false, errorMessage = msg) }
            }
        }
    }

    fun signUpWithEmail(email: String, password: String, fullName: String) {
        viewModelScope.launch(vmErrorHandler) {
            _authState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val (session, message) = authClient.signUpWithEmail(email, password, fullName)
                _authState.update {
                    it.copy(
                        user = session?.user ?: it.user,
                        isLoading = false,
                        statusMessage = message
                    )
                }
                showNotice(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = ErrorMapper.toUserMessage(
                    e,
                    fallbackMessage = "Could not create account.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _authState.update { it.copy(isLoading = false, errorMessage = msg) }
            }
        }
    }

    fun sendPasswordResetEmail(email: String) {
        viewModelScope.launch(vmErrorHandler) {
            _authState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                authClient.sendPasswordResetEmail(email)
                _authState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Password reset link sent to $email"
                    )
                }
                showNotice("Password reset email sent")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = ErrorMapper.toUserMessage(
                    e,
                    fallbackMessage = "Failed to send reset link.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _authState.update { it.copy(isLoading = false, errorMessage = msg) }
            }
        }
    }

    fun updatePassword(newPassword: String) {
        viewModelScope.launch(vmErrorHandler) {
            _authState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val updated = authClient.updatePassword(newPassword)
                _authState.update {
                    it.copy(
                        user = updated,
                        isLoading = false,
                        statusMessage = "Password updated successfully"
                    )
                }
                showNotice("Password updated")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = ErrorMapper.toUserMessage(
                    e,
                    fallbackMessage = "Failed to update password.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _authState.update { it.copy(isLoading = false, errorMessage = msg) }
            }
        }
    }

    fun updateDisplayName(newName: String) {
        val trimmed = newName.trim().take(60)
        if (trimmed.isBlank()) {
            showErrorNotice("Display name cannot be empty.")
            return
        }
        viewModelScope.launch(vmErrorHandler) {
            _authState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val updated = authClient.updateDisplayName(trimmed)
                _authState.update {
                    it.copy(
                        user = updated,
                        isLoading = false,
                        statusMessage = "Profile name updated"
                    )
                }
                showNotice("Profile name updated")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = ErrorMapper.toUserMessage(
                    e,
                    fallbackMessage = "Could not update display name.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _authState.update { it.copy(isLoading = false, errorMessage = msg) }
                showErrorNotice(msg)
            }
        }
    }

    fun signOut() {
        viewModelScope.launch(vmErrorHandler) {
            _authState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                authClient.signOut()
                _authState.update {
                    it.copy(
                        user = null,
                        isLoading = false,
                        statusMessage = "Signed out on this device"
                    )
                }
                showNotice("Signed out")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = ErrorMapper.toUserMessage(
                    e,
                    fallbackMessage = "Could not complete sign out cleanly.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _authState.update { it.copy(user = null, isLoading = false) }
                showErrorNotice(msg)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Navigation
    // -------------------------------------------------------------------------
    fun openNowPlaying() {
        if (playerState.value.activeTrack == null) return
        pushScreen(MusicScreen.NowPlaying)
    }

    fun openSettings() {
        pushScreen(MusicScreen.Settings)
    }

    fun openAlbum(browseId: String, titleHint: String? = null) {
        val cleanId = browseId.trim()
        if (!MusicApiClient.isValidBrowseId(cleanId)) {
            showErrorNotice("Album details are not available for this item.")
            return
        }
        pushScreen(MusicScreen.Album(cleanId, titleHint))
        detailJob?.cancel()
        _uiState.update { it.copy(albumLoading = true, albumError = null, albumDetails = null) }
        detailJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val details = repository.getAlbumDetails(cleanId)
                _uiState.update { it.copy(albumDetails = details, albumLoading = false, albumError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        albumLoading = false,
                        albumError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Failed to load album tracks.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
            }
        }
    }

    fun openArtist(browseId: String, nameHint: String? = null) {
        val cleanId = browseId.trim()
        if (!MusicApiClient.isValidBrowseId(cleanId)) {
            showErrorNotice("Artist profile is not available for this item.")
            return
        }
        pushScreen(MusicScreen.Artist(cleanId, nameHint))
        detailJob?.cancel()
        _uiState.update { it.copy(artistLoading = true, artistError = null, artistDetails = null) }
        detailJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val details = repository.getArtistDetails(cleanId)
                _uiState.update { it.copy(artistDetails = details, artistLoading = false, artistError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        artistLoading = false,
                        artistError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Failed to load artist discography.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
            }
        }
    }

    fun openPlaylist(playlistId: String, titleHint: String? = null) {
        val cleanId = playlistId.removePrefix("VL").trim()
        if (!MusicApiClient.isValidPlaylistId(cleanId)) {
            showErrorNotice("Playlist details are not available for this item.")
            return
        }
        pushScreen(MusicScreen.Playlist(cleanId, titleHint))
        detailJob?.cancel()
        _uiState.update { it.copy(playlistLoading = true, playlistError = null, playlistDetails = null) }
        detailJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val details = repository.getPlaylistDetails(cleanId)
                _uiState.update { it.copy(playlistDetails = details, playlistLoading = false, playlistError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        playlistLoading = false,
                        playlistError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Failed to load playlist.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
            }
        }
    }

    private fun pushScreen(screen: MusicScreen) {
        _uiState.update { st ->
            if (st.navStack.lastOrNull() == screen) st
            else st.copy(navStack = st.navStack + screen, showSuggestions = false)
        }
    }

    fun navigateBack(): Boolean {
        val stack = _uiState.value.navStack
        if (stack.size > 1) {
            _uiState.update { it.copy(navStack = stack.dropLast(1)) }
            return true
        }
        if (_uiState.value.submittedQuery.isNotBlank() || _uiState.value.isHeaderSearchOpen) {
            closeSearch()
            return true
        }
        return false
    }

    // -------------------------------------------------------------------------
    // Preferences
    // -------------------------------------------------------------------------
    fun setSearchSource(source: MusicSearchSource) {
        viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setSearchSource(source)
                showNotice("Music source switched to ${source.displayName}")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Could not save music source preference.")
            }
        }
    }

    fun toggleLanguage(langId: String) {
        viewModelScope.launch(vmErrorHandler) {
            try {
                val current = preferences.value.selectedLanguages
                val next = if (langId in current) current - langId else (current + langId).take(8)
                preferencesRepository.setSelectedLanguages(next)
                val labels = next.map { id ->
                    MUSIC_LANGUAGE_OPTIONS.firstOrNull { it.id == id }?.label ?: id
                }
                showNotice(
                    if (labels.isNotEmpty()) "Prioritizing ${labels.joinToString(", ")} songs"
                    else "Music languages reset to All Languages"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Could not update language preference.")
            }
        }
    }

    fun resetLanguages() {
        viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setSelectedLanguages(emptyList())
                showNotice("Music languages reset to All Languages")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Could not reset language preferences.")
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setThemeMode(mode)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Could not save theme preference.")
            }
        }
    }

    fun setAppMode(mode: AppMode) {
        viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setAppMode(mode)
                showNotice("Switched to ${getAppModeLabel(mode)}")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Could not switch app mode.")
            }
        }
    }

    // -------------------------------------------------------------------------
    // Discovery, Mood Chips, Pagination & Pull-to-Refresh Prepend
    // -------------------------------------------------------------------------
    fun selectMood(moodId: String) {
        if (_uiState.value.selectedMood == moodId) return
        _uiState.update { it.copy(selectedMood = moodId) }
        loadInitialDiscovery(bypassCache = false)
    }

    fun loadInitialDiscovery(bypassCache: Boolean = false) {
        val prefs = preferences.value
        val mood = _uiState.value.selectedMood
        val feedKey = "${prefs.searchSource.apiValue}|$mood|${prefs.selectedLanguages.joinToString(",")}"
        lastLoadedFeedKey = feedKey

        discoveryJob?.cancel()
        _uiState.update {
            it.copy(
                recLoadingInitial = true,
                recLoadingMore = false,
                recError = null,
                recLoadMoreError = null
            )
        }

        discoveryJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val seedId = if (mood == "all" && prefs.selectedLanguages.isEmpty()) {
                    playerState.value.activeTrack?.videoId
                } else null

                val data = repository.getDiscoveryFeed(
                    source = prefs.searchSource,
                    page = 0,
                    seedVideoId = seedId,
                    mood = mood,
                    languages = prefs.selectedLanguages,
                    bypassCache = bypassCache
                )

                val seen = HashSet<String>()
                val cleanMixes = data.songMixes.ifEmpty { data.recommendations }.filter { item ->
                    val vid = item.videoId
                    vid != null && seen.add(vid)
                }
                val cleanSections = data.homeSections.map { shelf ->
                    shelf.copy(
                        items = shelf.items.filter { item ->
                            val vid = item.videoId
                            if (vid != null) seen.add(vid) else item.title.isNotBlank()
                        }
                    )
                }.filter { it.items.isNotEmpty() }

                seenRecVideoIds.clear()
                seenRecVideoIds.addAll(seen)
                pullRefreshPage = 1

                _uiState.update {
                    it.copy(
                        discoverSpotlight = data.spotlight,
                        featuredArtists = data.featuredArtists,
                        songMixes = cleanMixes,
                        homeSections = cleanSections,
                        recBatches = emptyList(),
                        recNextPage = data.nextPage,
                        recHasMore = data.hasMore,
                        recLoadingInitial = false,
                        recError = null,
                        recLoadMoreError = null
                    )
                }

                val spotlightTrack = data.spotlight?.track ?: cleanMixes.firstOrNull()
                if (spotlightTrack?.videoId != null && playerState.value.activeTrack == null) {
                    loadSpotlightMetadata(spotlightTrack)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        recLoadingInitial = false,
                        recError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Unable to load music discovery feed.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
            }
        }
    }

    private fun loadSpotlightMetadata(track: MusicSearchItem) {
        val vid = track.videoId ?: return
        lastSpotlightTrack = track
        spotlightMetadataJob?.cancel()
        _uiState.update { it.copy(spotlightMetadataLoading = true, spotlightMetadataError = null) }
        spotlightMetadataJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val meta = repository.getTrackAndArtistMetadata(
                    videoId = vid,
                    hintTitle = track.title,
                    hintArtist = track.artists.displayNames(track.subtitle)
                )
                _uiState.update {
                    it.copy(
                        spotlightMetadata = meta,
                        spotlightMetadataLoading = false,
                        spotlightMetadataError = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        spotlightMetadataLoading = false,
                        spotlightMetadataError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Unable to load track & artist details.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
            }
        }
    }

    fun retrySpotlightMetadata() {
        val target = lastSpotlightTrack ?: _uiState.value.discoverSpotlight?.track
        if (target != null) {
            loadSpotlightMetadata(target)
        }
    }

    fun loadMoreRecommendations() {
        val st = _uiState.value
        if (st.recLoadingMore || !st.recHasMore || st.recNextPage == null) return
        val prefs = preferences.value

        _uiState.update { it.copy(recLoadingMore = true, recLoadMoreError = null) }
        viewModelScope.launch(vmErrorHandler) {
            try {
                var currentPage: Int? = st.recNextPage
                var attempts = 0
                var appended = false
                var latestNextPage: Int? = st.recNextPage
                var latestHasMore = st.recHasMore

                while (currentPage != null && attempts < 2 && !appended) {
                    attempts++
                    val data = repository.getDiscoveryFeed(
                        source = prefs.searchSource,
                        page = currentPage,
                        mood = st.selectedMood,
                        languages = prefs.selectedLanguages
                    )
                    val fresh = data.recommendations.filter { item ->
                        val vid = item.videoId
                        vid != null && seenRecVideoIds.add(vid)
                    }
                    latestNextPage = data.nextPage
                    latestHasMore = data.hasMore
                    if (fresh.isNotEmpty()) {
                        val loadedPage = currentPage
                        _uiState.update { s ->
                            s.copy(
                                recBatches = s.recBatches + RecommendationBatch(
                                    page = loadedPage,
                                    label = data.categoryLabel,
                                    items = fresh
                                )
                            )
                        }
                        appended = true
                    } else if (data.hasMore && data.nextPage != null && data.nextPage != currentPage) {
                        currentPage = data.nextPage
                    } else {
                        break
                    }
                }
                _uiState.update {
                    it.copy(
                        recNextPage = latestNextPage,
                        recHasMore = latestHasMore,
                        recLoadingMore = false,
                        recLoadMoreError = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        recLoadingMore = false,
                        recLoadMoreError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Unable to load more mixes.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
            }
        }
    }

    /**
     * Pull-to-refresh: fetches fresh music items and prepends them to the top of Song Mixes
     * (or the open Playlist), preserving all previously loaded items below.
     */
    fun pullToRefreshPrepend() {
        val st = _uiState.value
        if (st.isPullRefreshing) return
        val prefs = preferences.value

        _uiState.update { it.copy(isPullRefreshing = true, recLoadMoreError = null) }
        viewModelScope.launch(vmErrorHandler) {
            try {
                when (val screen = st.currentScreen) {
                    is MusicScreen.Playlist -> {
                        val currentPlaylist = st.playlistDetails
                        if (currentPlaylist == null) {
                            openPlaylist(screen.playlistId, screen.titleHint)
                            return@launch
                        }
                        val existingIds = currentPlaylist.tracks.map { it.videoId }.toSet()
                        var newTracks = try {
                            repository.getPlaylistDetails(screen.playlistId).tracks.filter { it.videoId !in existingIds }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }

                        if (newTracks.isEmpty()) {
                            val pageToFetch = pullRefreshPage
                            pullRefreshPage = if (pageToFetch >= 40) 1 else pageToFetch + 1
                            val fresh = repository.getDiscoveryFeed(
                                source = prefs.searchSource,
                                page = pageToFetch,
                                seedQuery = currentPlaylist.title,
                                mood = st.selectedMood,
                                languages = prefs.selectedLanguages,
                                bypassCache = true
                            )
                            newTracks = fresh.recommendations
                                .filter { it.videoId != null && it.videoId !in existingIds }
                                .take(8)
                                .map { item ->
                                    MusicAlbumTrack(
                                        videoId = item.videoId!!,
                                        title = item.title,
                                        artists = item.artists,
                                        duration = item.duration,
                                        durationSeconds = item.durationSeconds,
                                        thumbnail = item.thumbnail,
                                        isExplicit = item.isExplicit
                                    )
                                }
                        }

                        if (newTracks.isNotEmpty()) {
                            _uiState.update { s ->
                                val prev = s.playlistDetails ?: return@update s
                                val prevIds = prev.tracks.map { it.videoId }.toSet()
                                val deduped = newTracks.filter { it.videoId !in prevIds }
                                val combined = deduped + prev.tracks
                                s.copy(
                                    playlistDetails = prev.copy(
                                        tracks = combined,
                                        trackCount = "${combined.size} tracks"
                                    )
                                )
                            }
                            showNotice("Added ${newTracks.size} new track${if (newTracks.size == 1) "" else "s"} to top")
                        } else {
                            showNotice("Playlist is up to date")
                        }
                    }

                    is MusicScreen.Home -> {
                        if (st.songMixes.isEmpty()) {
                            loadInitialDiscovery(bypassCache = true)
                            return@launch
                        }
                        val existingIds = st.songMixes.mapNotNull { it.videoId }.toSet()
                        var pageToFetch = maxOf(pullRefreshPage, st.recNextPage ?: 1)
                        if (pageToFetch > 40) pageToFetch = 1
                        pullRefreshPage = if (pageToFetch >= 40) 1 else pageToFetch + 1

                        var fresh = repository.getDiscoveryFeed(
                            source = prefs.searchSource,
                            page = pageToFetch,
                            mood = st.selectedMood,
                            languages = prefs.selectedLanguages,
                            bypassCache = true
                        ).recommendations.filter { it.videoId != null && it.videoId !in existingIds }

                        if (fresh.isEmpty()) {
                            val fallbackPage = if (pageToFetch >= 40) 1 else pageToFetch + 1
                            pullRefreshPage = if (fallbackPage >= 40) 1 else fallbackPage + 1
                            fresh = repository.getDiscoveryFeed(
                                source = prefs.searchSource,
                                page = fallbackPage,
                                mood = st.selectedMood,
                                languages = prefs.selectedLanguages,
                                bypassCache = true
                            ).recommendations.filter { it.videoId != null && it.videoId !in existingIds }
                            pageToFetch = fallbackPage
                        }

                        val toPrepend = fresh.take(8)
                        if (toPrepend.isNotEmpty()) {
                            toPrepend.mapNotNullTo(seenRecVideoIds) { it.videoId }
                            _uiState.update { s ->
                                val currIds = s.songMixes.mapNotNull { it.videoId }.toSet()
                                val deduped = toPrepend.filter { it.videoId != null && it.videoId !in currIds }
                                val nextCand = pageToFetch + 1
                                s.copy(
                                    songMixes = deduped + s.songMixes,
                                    recNextPage = if (nextCand > 40) null else maxOf(s.recNextPage ?: 1, nextCand)
                                )
                            }
                            showNotice("Added ${toPrepend.size} new track${if (toPrepend.size == 1) "" else "s"} to top")
                        } else {
                            showNotice("Music feed is up to date")
                        }
                    }

                    else -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = ErrorMapper.toUserMessage(
                    e,
                    fallbackMessage = "Unable to refresh right now.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                showErrorNotice(msg)
            } finally {
                _uiState.update { it.copy(isPullRefreshing = false) }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Search & Autocomplete Suggestions
    // -------------------------------------------------------------------------
    fun openHeaderSearch() {
        _uiState.update { it.copy(isHeaderSearchOpen = true) }
    }

    fun closeSearch() {
        searchJob?.cancel()
        suggestionJob?.cancel()
        _uiState.update {
            it.copy(
                isHeaderSearchOpen = false,
                searchQuery = "",
                submittedQuery = "",
                searchFilter = "",
                searchResults = emptyList(),
                searchLoading = false,
                searchError = null,
                suggestions = emptyList(),
                showSuggestions = false
            )
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query, showSuggestions = query.trim().length >= 2) }
        val trimmed = query.trim()

        suggestionJob?.cancel()
        if (trimmed.length < 2) {
            _uiState.update { it.copy(suggestions = emptyList(), showSuggestions = false) }
            if (trimmed.isEmpty()) {
                _uiState.update { it.copy(submittedQuery = "", searchResults = emptyList(), searchError = null) }
            }
            return
        }

        suggestionJob = viewModelScope.launch(vmErrorHandler) {
            delay(280L)
            val list = try {
                repository.getSuggestions(trimmed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            _uiState.update { it.copy(suggestions = list) }
        }

        // Live debounced search
        searchJob?.cancel()
        searchJob = viewModelScope.launch(vmErrorHandler) {
            delay(450L)
            executeSearch(trimmed, keepSuggestionsOpen = true)
        }
    }

    fun onSearchFilterSelected(filterId: String) {
        _uiState.update { it.copy(searchFilter = filterId) }
        val q = _uiState.value.submittedQuery.ifBlank { _uiState.value.searchQuery.trim() }
        if (q.isNotEmpty()) {
            executeSearch(q, filterOverride = filterId)
        }
    }

    fun submitSearch(queryOverride: String? = null) {
        val q = (queryOverride ?: _uiState.value.searchQuery).trim()
        if (q.isEmpty()) return
        _uiState.update {
            it.copy(
                searchQuery = q,
                showSuggestions = false,
                navStack = listOf(MusicScreen.Home)
            )
        }
        executeSearch(q, keepSuggestionsOpen = false)
    }

    fun executeSearch(
        query: String,
        filterOverride: String? = null,
        bypassCache: Boolean = false,
        keepSuggestionsOpen: Boolean = false
    ) {
        val cleanQ = query.trim()
        if (cleanQ.isEmpty()) return
        val filter = filterOverride ?: _uiState.value.searchFilter
        val source = preferences.value.searchSource

        searchJob?.cancel()
        _uiState.update {
            it.copy(
                submittedQuery = cleanQ,
                searchFilter = filter,
                searchLoading = true,
                searchError = null,
                showSuggestions = if (keepSuggestionsOpen) it.showSuggestions else false
            )
        }

        searchJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val res = repository.search(cleanQ, source, filter, bypassCache)
                _uiState.update { it.copy(searchResults = res.results, searchLoading = false, searchError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        searchLoading = false,
                        searchError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Search failed. Please try again.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Playback Actions & Queue Helpers
    // -------------------------------------------------------------------------
    fun handleItemClick(
        item: MusicSearchItem,
        contextQueue: List<MusicSearchItem> = emptyList(),
        openPlayerOnPlay: Boolean = true
    ) {
        when (item.type) {
            MusicItemType.ALBUM -> {
                val bid = item.browseId
                if (bid.isNullOrBlank()) showErrorNotice("Album details are unavailable.")
                else openAlbum(bid, item.title)
            }
            MusicItemType.ARTIST -> {
                val bid = item.browseId
                if (bid.isNullOrBlank()) showErrorNotice("Artist profile is unavailable.")
                else openArtist(bid, item.title)
            }
            MusicItemType.PLAYLIST -> {
                val pid = item.playlistId ?: item.browseId?.removePrefix("VL")
                if (pid.isNullOrBlank()) showErrorNotice("Playlist details are unavailable.")
                else openPlaylist(pid, item.title)
            }
            MusicItemType.SONG, MusicItemType.VIDEO -> {
                val track = item.toQueueTrack()
                if (track == null) {
                    showErrorNotice("This track cannot be played.")
                    return
                }
                if (playerState.value.activeTrack?.videoId == track.videoId) {
                    playerController.togglePlayPause()
                    if (openPlayerOnPlay) openNowPlaying()
                    return
                }
                val qTracks = contextQueue.mapNotNull { it.toQueueTrack() }.ifEmpty { listOf(track) }
                val idx = qTracks.indexOfFirst { it.videoId == track.videoId }.takeIf { it >= 0 } ?: 0
                playerController.loadAndPlayTrack(track, qTracks, idx)
                if (openPlayerOnPlay) openNowPlaying()
            }
        }
    }

    fun playTracksQueue(tracks: List<QueueTrack>, startIndex: Int = 0, openPlayer: Boolean = true) {
        if (tracks.isEmpty()) {
            showErrorNotice("No playable tracks found in this collection.")
            return
        }
        val safeIdx = startIndex.coerceIn(0, tracks.lastIndex)
        playerController.loadAndPlayTrack(tracks[safeIdx], tracks, safeIdx)
        if (openPlayer) openNowPlaying()
    }

    fun playNext(item: MusicSearchItem) {
        val track = item.toQueueTrack()
        if (track == null) {
            showErrorNotice("This item cannot be queued.")
            return
        }
        playerController.playTrackNext(track)
        showNotice("Playing \"${item.title}\" next")
    }

    fun addToQueue(item: MusicSearchItem) {
        val track = item.toQueueTrack()
        if (track == null) {
            showErrorNotice("This item cannot be added to the queue.")
            return
        }
        playerController.addTrackToQueue(track)
        showNotice("Added \"${item.title}\" to queue")
    }

    fun showNotice(message: String) {
        showNoticeInternal(message = message, isError = false, durationMs = 2400L)
    }

    fun showErrorNotice(message: String) {
        showNoticeInternal(message = message, isError = true, durationMs = 4200L)
    }

    fun dismissNotice() {
        noticeJob?.cancel()
        _uiState.update { it.copy(noticeMessage = null, noticeIsError = false) }
    }

    private fun showNoticeInternal(message: String, isError: Boolean, durationMs: Long) {
        noticeJob?.cancel()
        _uiState.update { it.copy(noticeMessage = message, noticeIsError = isError) }
        noticeJob = viewModelScope.launch {
            delay(durationMs)
            _uiState.update { it.copy(noticeMessage = null, noticeIsError = false) }
        }
    }

    class Factory(
        private val authClient: SupabaseAuthClient,
        private val repository: MusicRepository,
        private val preferencesRepository: MusicPreferencesRepository,
        private val playerController: MusicPlayerController,
        private val networkMonitor: NetworkMonitor
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MusicViewModel(authClient, repository, preferencesRepository, playerController, networkMonitor) as T
        }
    }
}
