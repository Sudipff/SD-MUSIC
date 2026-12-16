package com.sdmusic.app.ui.viewmodel

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import com.sdmusic.app.core.error.AppException
import com.sdmusic.app.core.error.ErrorMapper
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.personalization.UserTasteAnalyzer
import com.sdmusic.app.data.personalization.UserTasteProfile
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.data.update.AppUpdateUiState
import com.sdmusic.app.data.update.AppVersionManifest
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
sealed interface MusicScreen {
    data object Home : MusicScreen
    data object Mix : MusicScreen
    data object Library : MusicScreen
    data object Search : MusicScreen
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
    val tasteSummary: String? = null,
    val recBatches: List<RecommendationBatch> = emptyList(),
    val recNextPage: Int? = 0,
    val recHasMore: Boolean = true,
    val recLoadingInitial: Boolean = true,
    val loadingNextSectionLabel: String? = null,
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
    // Global interactive sheets (3-dot Track Action Sheet & Add-to-Playlist Picker)
    val activeMenuTrack: QueueTrack? = null,
    val playlistPickerTrack: QueueTrack? = null,
    val showCreatePlaylistDialog: Boolean = false,
    // Snackbar / Notice feedback
    val noticeMessage: String? = null,
    val noticeIsError: Boolean = false
) {
    val currentScreen: MusicScreen
        get() = navStack.lastOrNull() ?: MusicScreen.Home
}

class MusicViewModel(
    private val authClient: FirebaseAuthClient,
    private val repository: MusicRepository,
    private val preferencesRepository: MusicPreferencesRepository,
    val playerController: MusicPlayerController,
    private val networkMonitor: NetworkMonitor,
    private val appUpdateManager: AppUpdateManager,
    private val userLibraryRepository: UserLibraryRepository,
    private val offlineDownloadManager: OfflineDownloadManager,
    private val firestoreLikedTracksRepository: FirestoreLikedTracksRepository,
    private val firestoreUserDataRepository: FirestoreUserDataRepository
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

    val themeMode: StateFlow<AppThemeMode> = preferences
        .map { it.themeMode }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppThemeMode.SYSTEM)

    val playerState: StateFlow<MusicPlayerUiState> = playerController.state

    val progressState: StateFlow<PlaybackProgressState> = playerController.progressState

    val isPlayingState: StateFlow<Boolean> = playerController.state
        .map { it.isPlaying }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), playerController.state.value.isPlaying)

    val isBufferingState: StateFlow<Boolean> = playerController.state
        .map { it.isBuffering || it.streamLoading }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000L),
            playerController.state.value.isBuffering || playerController.state.value.streamLoading
        )

    val libraryState: StateFlow<UserLibraryState> = userLibraryRepository.state
    val downloadProgress: StateFlow<Map<String, Float>> = offlineDownloadManager.downloadProgress

    private val _authState = MutableStateFlow(AuthUiState())
    val authState: StateFlow<AuthUiState> = _authState.asStateFlow()

    val updateState: StateFlow<AppUpdateUiState> = appUpdateManager.uiState

    private val _uiState = MutableStateFlow(MusicBrowserUiState())
    val uiState: StateFlow<MusicBrowserUiState> = _uiState.asStateFlow()

    private val seenRecVideoIds = HashSet<String>()
    private var pullRefreshPage = 1
    private var discoveryJob: Job? = null
    private var searchJob: Job? = null
    private var suggestionJob: Job? = null
    private var detailJob: Job? = null
    private var spotlightMetadataJob: Job? = null
    private var noticeJob: Job? = null
    private var lastLoadedFeedKey: String = ""
    private var lastLoadedTasteSignature: String = ""
    private var lastLoadedHadPersonalization: Boolean = false
    private var lastSearchSource: MusicSearchSource? = null
    private var lastSpotlightTrack: MusicSearchItem? = null
    private var cloudSyncJob: Job? = null
    private var activeCloudSyncUid: String? = null
    private var authStateUnsubscribe: (() -> Unit)? = null
    private val initialLibraryLoadJob: Job

    init {
        playerController.onTrackStarted = { startedTrack ->
            viewModelScope.launch(vmErrorHandler) {
                val session = authClient.currentSession()
                val entry = userLibraryRepository.recordHistory(startedTrack, session)
                activeUid()?.let { uid ->
                    firestoreUserDataRepository.saveHistoryEntry(uid, entry)
                }
            }
        }
        playerController.isLyricsDeleted = { videoId ->
            videoId in userLibraryRepository.state.value.deletedLyricsVideoIds
        }

        initialLibraryLoadJob = viewModelScope.launch(vmErrorHandler) {
            userLibraryRepository.loadFromDisk()
        }

        viewModelScope.launch(vmErrorHandler) {
            preferences
                .map { it.endlessQueue to it.mainLyricsProvider }
                .distinctUntilChanged()
                .collect { (endless, provider) ->
                    playerController.setEndlessQueue(endless)
                    playerController.setLyricsProvider(provider, reloadNow = false)
                }
        }

        authStateUnsubscribe = authClient.observeAuthState { fbUser ->
            _authState.update { it.copy(user = fbUser, isRestoring = false) }
            if (fbUser != null && fbUser.id.isNotBlank()) {
                startObservingCloudAccount(fbUser.id)
            } else {
                stopObservingCloudAccount()
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            var wasOffline = !withContext(Dispatchers.IO) { networkMonitor.checkCurrentConnectivity() }
            _uiState.update { it.copy(isOffline = wasOffline) }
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
            initialLibraryLoadJob.join()
            preferences
                .map { Triple(it.searchSource, it.selectedLanguages, it.preferredAudioQuality) }
                .distinctUntilChanged()
                .collect { (searchSource, selectedLanguages, _) ->
                    val nextKey = "${searchSource.apiValue}|${_uiState.value.selectedMood}|${selectedLanguages.joinToString(",")}"
                    if (nextKey != lastLoadedFeedKey) {
                        loadInitialDiscovery(bypassCache = false)
                    }
                    val sourceChanged = lastSearchSource != null && lastSearchSource != searchSource
                    lastSearchSource = searchSource
                    if (sourceChanged) {
                        val submitted = _uiState.value.submittedQuery
                        if (submitted.isNotBlank()) {
                            executeSearch(submitted, filterOverride = "")
                        }
                    }
                }
        }

        // Check Cloudflare version.json silently on app startup when online (deferred off first frame)
        viewModelScope.launch(vmErrorHandler) {
            delay(1_200L)
            val isOnline = withContext(Dispatchers.IO) { networkMonitor.checkCurrentConnectivity() }
            if (isOnline) {
                appUpdateManager.checkForUpdate(isManual = false)
            }
        }
    }

    fun checkForAppUpdate(isManual: Boolean = true) {
        if (!networkMonitor.checkCurrentConnectivity()) {
            if (isManual) showErrorNotice("You're offline. Connect to the internet to check for updates.")
            return
        }
        viewModelScope.launch(vmErrorHandler) {
            when (val result = appUpdateManager.checkForUpdate(isManual = isManual)) {
                is AppUpdateStatus.UpToDate -> {
                    if (isManual) showNotice("SD MUSIC v${result.currentVersionName} is up to date.")
                }
                is AppUpdateStatus.Error -> {
                    if (isManual) showErrorNotice(result.message)
                }
                else -> Unit
            }
        }
    }

    fun markAppUpdateApplied(manifest: AppVersionManifest) {
        appUpdateManager.markUpdateApplied(manifest)
    }

    fun showPendingUpdatePrompt() {
        appUpdateManager.showPendingPromptIfAny()
    }

    fun dismissUpdateDialog() {
        appUpdateManager.dismissUpdateDialog()
    }

    fun dismissRestartDialog() {
        appUpdateManager.dismissRestartDialog()
    }

    fun syncPlaybackFromMedia3() {
        playerController.syncPlaybackStateFromController()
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

    fun signInWithGoogle(activityContext: Context) {
        viewModelScope.launch(vmErrorHandler) {
            _authState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val user = authClient.signInWithGoogle(activityContext)
                _authState.update {
                    it.copy(
                        user = user,
                        isLoading = false,
                        errorMessage = null,
                        statusMessage = "Signed in as ${user.displayName}"
                    )
                }
                showNotice("Signed in as ${user.displayName}")
                startObservingCloudAccount(user.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AppException.AuthException) {
                val msg = e.message ?: "Google sign-in failed."
                _authState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = if (e.isCancelled) null else msg,
                        statusMessage = null
                    )
                }
                if (e.isCancelled) showNotice(msg) else showErrorNotice(msg)
            } catch (e: Exception) {
                val msg = ErrorMapper.toUserMessage(
                    e,
                    fallbackMessage = "Google sign-in failed. Please try again.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _authState.update { it.copy(isLoading = false, errorMessage = msg) }
                showErrorNotice(msg)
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
                firestoreUserDataRepository.savePreferences(
                    userId = updated.id,
                    prefs = preferencesRepository.preferencesFlow.first(),
                    displayName = updated.displayName
                )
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
                withContext(NonCancellable) {
                    stopObservingCloudAccount()
                    authClient.signOut()
                    userLibraryRepository.clearAccountDataOnSignOut()
                    preferencesRepository.resetToDefaults()
                }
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

    private fun activeUid(): String? = authClient.currentUser()?.id?.takeIf { it.isNotBlank() }

    private suspend fun persistPreferencesToCloudIfSignedIn() {
        val uid = activeUid() ?: return
        val latest = preferencesRepository.preferencesFlow.first()
        val displayName = authClient.currentUser()?.displayName
        firestoreUserDataRepository.savePreferences(uid, latest, displayName)
    }

    private suspend fun migrateGuestDataIfPresent(uid: String) {
        val guestData = userLibraryRepository.getGuestLibraryForMigration() ?: return
        guestData.likedTracks.forEach { firestoreLikedTracksRepository.saveLikedTrack(uid, it) }
        guestData.dislikedTracks.forEach { firestoreUserDataRepository.saveDislikedTrack(uid, it) }
        guestData.playlists.forEach { firestoreUserDataRepository.savePlaylistFull(uid, it) }
        guestData.history.take(60).forEach { firestoreUserDataRepository.saveHistoryEntry(uid, it) }
        guestData.deletedLyricsVideoIds.forEach { firestoreUserDataRepository.markLyricsDeleted(uid, it) }
    }

    private fun startObservingCloudAccount(uid: String) {
        if (uid.isBlank()) return
        if (activeCloudSyncUid == uid && cloudSyncJob?.isActive == true) return
        stopObservingCloudAccount()
        activeCloudSyncUid = uid
        cloudSyncJob = viewModelScope.launch(vmErrorHandler) {
            initialLibraryLoadJob.join()
            userLibraryRepository.setCloudSyncStatus(
                isSyncing = true,
                statusText = "Syncing library & settings with Firebase..."
            )

            migrateGuestDataIfPresent(uid)

            var isFirstLikedSnapshot = true
            var isFirstPrefsSnapshot = true

            // 1. Liked tracks stream
            launch {
                firestoreLikedTracksRepository.observeLikedTracks(uid)
                    .catch { error -> handleStreamFailure(error, "Failed to sync liked songs.") }
                    .collect { remoteLiked ->
                        val firstSnapshot = isFirstLikedSnapshot
                        isFirstLikedSnapshot = false
                        userLibraryRepository.replaceLikedTracksFromFirebase(remoteLiked, ownerUid = uid)
                        preferencesRepository.setFavoriteTrackIds(remoteLiked.mapTo(HashSet()) { it.videoId })
                        // Only personalize on first cloud restore if initial feed had no personalization yet.
                        if (firstSnapshot && !lastLoadedHadPersonalization && lastLoadedFeedKey.isNotEmpty()) {
                            val nextProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                            if (nextProfile.hasPersonalization) {
                                loadInitialDiscovery(bypassCache = false)
                            }
                        }
                    }
            }

            // 2. Disliked tracks stream
            launch {
                firestoreUserDataRepository.observeDislikedTracks(uid)
                    .catch { error -> handleStreamFailure(error, "Failed to sync disliked songs.") }
                    .collect { remoteDisliked ->
                        userLibraryRepository.replaceDislikedTracksFromFirebase(remoteDisliked, ownerUid = uid)
                    }
            }

            // 3. Custom playlists & playlist tracks stream
            launch {
                firestoreUserDataRepository.observePlaylists(uid)
                    .catch { error -> handleStreamFailure(error, "Failed to sync playlists.") }
                    .collect { remotePlaylists ->
                        userLibraryRepository.replacePlaylistsFromFirebase(remotePlaylists, ownerUid = uid)
                    }
            }

            // 4. Listening history stream
            launch {
                firestoreUserDataRepository.observeHistory(uid)
                    .catch { error -> handleStreamFailure(error, "Failed to sync listening history.") }
                    .collect { remoteHistory ->
                        userLibraryRepository.replaceHistoryFromFirebase(remoteHistory, ownerUid = uid)
                    }
            }

            // 5. Deleted lyrics markers stream
            launch {
                firestoreUserDataRepository.observeDeletedLyricsIds(uid)
                    .catch { error -> handleStreamFailure(error, "Failed to sync lyrics preferences.") }
                    .collect { remoteDeletedLyrics ->
                        userLibraryRepository.replaceDeletedLyricsFromFirebase(remoteDeletedLyrics, ownerUid = uid)
                    }
            }

            // 6. All user Settings & displayName stream (never writes back from collector -> no loop)
            launch {
                firestoreUserDataRepository.observePreferences(uid)
                    .catch { error -> handleStreamFailure(error, "Failed to sync settings.") }
                    .collect { remoteSettings ->
                        val firstSnapshot = isFirstPrefsSnapshot
                        isFirstPrefsSnapshot = false
                        if (remoteSettings == null) {
                            if (firstSnapshot) {
                                val currentPrefs = preferencesRepository.preferencesFlow.first()
                                firestoreUserDataRepository.savePreferences(
                                    userId = uid,
                                    prefs = currentPrefs,
                                    displayName = authClient.currentUser()?.displayName
                                )
                            }
                        } else {
                            val currentPrefs = preferencesRepository.preferencesFlow.first()
                            if (!currentPrefs.sameSettingsAs(remoteSettings.prefs)) {
                                preferencesRepository.applyCloudPreferences(remoteSettings.prefs)
                            }
                            val cloudName = remoteSettings.displayName
                            val currentUser = authClient.currentUser()
                            if (firstSnapshot && !cloudName.isNullOrBlank() && currentUser != null && currentUser.displayName != cloudName) {
                                runCatching { authClient.updateDisplayName(cloudName) }
                                    .onSuccess { updatedUser ->
                                        _authState.update { st -> st.copy(user = updatedUser) }
                                    }
                            }
                        }
                    }
            }
        }
    }

    private fun handleStreamFailure(error: Throwable, fallbackMsg: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        userLibraryRepository.setCloudSyncStatus(
            isSyncing = false,
            statusText = "Saved locally · Firebase sync pending",
            syncError = rootError.localizedMessage ?: fallbackMsg
        )
    }

    private fun stopObservingCloudAccount() {
        cloudSyncJob?.cancel()
        cloudSyncJob = null
        activeCloudSyncUid = null
    }

    override fun onCleared() {
        super.onCleared()
        authStateUnsubscribe?.invoke()
        authStateUnsubscribe = null
        stopObservingCloudAccount()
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
                persistPreferencesToCloudIfSignedIn()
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
                persistPreferencesToCloudIfSignedIn()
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
                persistPreferencesToCloudIfSignedIn()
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
                persistPreferencesToCloudIfSignedIn()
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
                persistPreferencesToCloudIfSignedIn()
                showNotice("Switched to ${getAppModeLabel(mode)}")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Could not switch app mode.")
            }
        }
    }

    fun toggleFavoriteTrack(videoId: String, title: String = "") {
        if (videoId.isBlank()) return
        viewModelScope.launch(vmErrorHandler) {
            try {
                val added = preferencesRepository.toggleFavoriteTrack(videoId)
                val label = title.ifBlank { "Track" }
                showNotice(if (added) "Saved \"$label\" to favorites" else "Removed \"$label\" from favorites")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Could not update favorite status.")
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

    private fun buildCurrentTasteProfile(): UserTasteProfile =
        UserTasteAnalyzer.buildProfile(
            libraryState = userLibraryRepository.state.value,
            selectedLanguages = preferences.value.selectedLanguages,
            activeTrack = playerState.value.activeTrack
        )

    fun loadInitialDiscovery(bypassCache: Boolean = false) {
        val prefs = preferences.value
        val mood = _uiState.value.selectedMood
        val feedKey = "${prefs.searchSource.apiValue}|$mood|${prefs.selectedLanguages.joinToString(",")}"
        lastLoadedFeedKey = feedKey

        discoveryJob?.cancel()
        spotlightMetadataJob?.cancel()
        _uiState.update {
            it.copy(
                recLoadingInitial = true,
                loadingNextSectionLabel = "Personalizing your music feed...",
                recLoadingMore = false,
                recError = null,
                recLoadMoreError = null,
                discoverSpotlight = null,
                featuredArtists = emptyList(),
                songMixes = emptyList(),
                homeSections = emptyList(),
                recBatches = emptyList(),
                spotlightMetadata = null,
                spotlightMetadataLoading = false,
                spotlightMetadataError = null
            )
        }

        discoveryJob = viewModelScope.launch(vmErrorHandler) {
            try {
                initialLibraryLoadJob.join()
                val tasteProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                lastLoadedTasteSignature = tasteProfile.signature
                lastLoadedHadPersonalization = tasteProfile.hasPersonalization
                _uiState.update { it.copy(tasteSummary = tasteProfile.summarySubtitle) }

                val seedId = if (mood == "all") {
                    playerState.value.activeTrack?.videoId ?: tasteProfile.seedVideoIds.firstOrNull()
                } else null

                val seen = HashSet<String>()
                seenRecVideoIds.clear()
                pullRefreshPage = 1

                repository.loadDiscoveryFeedProgressive(
                    source = prefs.searchSource,
                    seedVideoId = seedId,
                    mood = mood,
                    languages = prefs.selectedLanguages,
                    tasteProfile = tasteProfile,
                    bypassCache = bypassCache
                ) { chunk ->
                    when (chunk) {
                        is MusicDiscoverSectionChunk.CachedFull -> {
                            val data = chunk.response
                            val (cleanMixes, cleanSections) = withContext(Dispatchers.Default) {
                                val mixes = data.songMixes.ifEmpty { data.recommendations }.filter { item ->
                                    val vid = item.videoId
                                    vid != null && seen.add(vid)
                                }
                                val sections = data.homeSections.map { shelf ->
                                    shelf.copy(
                                        items = shelf.items.filter { item ->
                                            val vid = item.videoId
                                            if (vid != null) seen.add(vid) else item.title.isNotBlank()
                                        }
                                    )
                                }.filter { it.items.isNotEmpty() }
                                mixes to sections
                            }

                            seenRecVideoIds.clear()
                            seenRecVideoIds.addAll(seen)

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
                                    loadingNextSectionLabel = null,
                                    recError = null,
                                    recLoadMoreError = null
                                )
                            }

                            val spotlightTrack = data.spotlight?.track ?: cleanMixes.firstOrNull()
                            if (spotlightTrack?.videoId != null && playerState.value.activeTrack == null) {
                                loadSpotlightMetadata(spotlightTrack)
                            }
                        }

                        is MusicDiscoverSectionChunk.SongMixesReady -> {
                            val cleanMixes = withContext(Dispatchers.Default) {
                                chunk.songMixes.filter { item ->
                                    val vid = item.videoId
                                    vid != null && seen.add(vid)
                                }
                            }
                            seenRecVideoIds.addAll(seen)
                            _uiState.update {
                                it.copy(
                                    songMixes = cleanMixes,
                                    recNextPage = chunk.nextPage,
                                    recHasMore = chunk.hasMore,
                                    recLoadingInitial = false,
                                    loadingNextSectionLabel = chunk.nextLoadingLabel,
                                    recError = null,
                                    recLoadMoreError = null
                                )
                            }
                        }

                        is MusicDiscoverSectionChunk.FeaturedArtistsReady -> {
                            _uiState.update {
                                it.copy(
                                    featuredArtists = chunk.featuredArtists,
                                    loadingNextSectionLabel = chunk.nextLoadingLabel
                                )
                            }
                        }

                        is MusicDiscoverSectionChunk.HomeShelfReady -> {
                            val cleanItems = withContext(Dispatchers.Default) {
                                chunk.shelf.items.filter { item ->
                                    val vid = item.videoId
                                    if (vid != null) seen.add(vid) else item.title.isNotBlank()
                                }
                            }
                            seenRecVideoIds.addAll(seen)
                            if (cleanItems.isNotEmpty()) {
                                val cleanShelf = chunk.shelf.copy(items = cleanItems)
                                _uiState.update { st ->
                                    val updated = st.homeSections.filterNot { it.id == cleanShelf.id } + cleanShelf
                                    st.copy(
                                        homeSections = updated,
                                        loadingNextSectionLabel = chunk.nextLoadingLabel
                                    )
                                }
                            } else {
                                _uiState.update { st ->
                                    st.copy(loadingNextSectionLabel = chunk.nextLoadingLabel)
                                }
                            }
                        }

                        is MusicDiscoverSectionChunk.SpotlightReady -> {
                            _uiState.update { st ->
                                st.copy(
                                    discoverSpotlight = chunk.spotlight,
                                    loadingNextSectionLabel = null
                                )
                            }
                            val spotlightTrack = chunk.spotlight?.track ?: _uiState.value.songMixes.firstOrNull()
                            if (spotlightTrack?.videoId != null && playerState.value.activeTrack == null) {
                                delay(220L)
                                loadSpotlightMetadata(spotlightTrack)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        recLoadingInitial = false,
                        loadingNextSectionLabel = null,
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

                val tasteProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                while (currentPage != null && attempts < 2 && !appended) {
                    attempts++
                    val data = repository.getDiscoveryFeed(
                        source = prefs.searchSource,
                        page = currentPage,
                        mood = st.selectedMood,
                        languages = prefs.selectedLanguages,
                        tasteProfile = tasteProfile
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
                        val existingIds = withContext(Dispatchers.Default) {
                            currentPlaylist.tracks.map { it.videoId }.toSet()
                        }
                        var newTracks = try {
                            val fetched = repository.getPlaylistDetails(screen.playlistId).tracks
                            withContext(Dispatchers.Default) {
                                fetched.filter { it.videoId !in existingIds }
                            }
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
                            newTracks = withContext(Dispatchers.Default) {
                                fresh.recommendations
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
                        }
                    }

                    is MusicScreen.Home -> {
                        val tasteProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                        val tasteShifted = tasteProfile.signature != lastLoadedTasteSignature
                        if (st.songMixes.isEmpty() || tasteShifted) {
                            loadInitialDiscovery(bypassCache = true)
                            return@launch
                        }
                        val existingIds = withContext(Dispatchers.Default) {
                            st.songMixes.mapNotNull { it.videoId }.toSet()
                        }
                        var pageToFetch = maxOf(pullRefreshPage, st.recNextPage ?: 1)
                        if (pageToFetch > 40) pageToFetch = 1
                        pullRefreshPage = if (pageToFetch >= 40) 1 else pageToFetch + 1

                        val firstResp = repository.getDiscoveryFeed(
                            source = prefs.searchSource,
                            page = pageToFetch,
                            mood = st.selectedMood,
                            languages = prefs.selectedLanguages,
                            tasteProfile = tasteProfile,
                            bypassCache = true
                        )
                        var fresh = withContext(Dispatchers.Default) {
                            firstResp.recommendations.filter { it.videoId != null && it.videoId !in existingIds }
                        }

                        if (fresh.isEmpty()) {
                            val fallbackPage = if (pageToFetch >= 40) 1 else pageToFetch + 1
                            pullRefreshPage = if (fallbackPage >= 40) 1 else fallbackPage + 1
                            val secondResp = repository.getDiscoveryFeed(
                                source = prefs.searchSource,
                                page = fallbackPage,
                                mood = st.selectedMood,
                                languages = prefs.selectedLanguages,
                                tasteProfile = tasteProfile,
                                bypassCache = true
                            )
                            fresh = withContext(Dispatchers.Default) {
                                secondResp.recommendations.filter { it.videoId != null && it.videoId !in existingIds }
                            }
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
                if (contextQueue.size <= 16) {
                    val qTracks = contextQueue.mapNotNull { it.toQueueTrack() }.ifEmpty { listOf(track) }
                    val idx = qTracks.indexOfFirst { it.videoId == track.videoId }.takeIf { it >= 0 } ?: 0
                    playerController.loadAndPlayTrack(track, qTracks, idx)
                    if (openPlayerOnPlay) openNowPlaying()
                } else {
                    viewModelScope.launch(vmErrorHandler) {
                        val (qTracks, idx) = withContext(Dispatchers.Default) {
                            val mapped = contextQueue.mapNotNull { it.toQueueTrack() }.ifEmpty { listOf(track) }
                            val foundIdx = mapped.indexOfFirst { it.videoId == track.videoId }.takeIf { it >= 0 } ?: 0
                            mapped to foundIdx
                        }
                        playerController.loadAndPlayTrack(track, qTracks, idx)
                        if (openPlayerOnPlay) openNowPlaying()
                    }
                }
            }
        }
    }

    fun playAllSongMixes() {
        val mixes = _uiState.value.songMixes
        if (mixes.isEmpty()) {
            showErrorNotice("No playable tracks found in this collection.")
            return
        }
        viewModelScope.launch(vmErrorHandler) {
            val tracks = withContext(Dispatchers.Default) {
                mixes.mapNotNull { it.toQueueTrack() }
            }
            playTracksQueue(tracks, 0, openPlayer = true)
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

    fun openHomeTab() {
        _uiState.update { it.copy(navStack = listOf(MusicScreen.Home)) }
    }

    fun openMixTab() {
        _uiState.update { it.copy(navStack = listOf(MusicScreen.Mix)) }
    }

    fun openLibraryTab() {
        _uiState.update { it.copy(navStack = listOf(MusicScreen.Library)) }
    }

    fun openSearchScreen() {
        _uiState.update { st ->
            if (st.currentScreen is MusicScreen.Search) st
            else st.copy(navStack = st.navStack + MusicScreen.Search, isHeaderSearchOpen = true)
        }
    }

    // -------------------------------------------------------------------------
    // Library, Playlists, Offline Downloads, Cloud Sync & Interface Preferences
    // -------------------------------------------------------------------------
    fun openTrackMenu(track: QueueTrack) {
        _uiState.update { it.copy(activeMenuTrack = track) }
    }

    fun openTrackMenu(item: MusicSearchItem) {
        item.toQueueTrack()?.let(::openTrackMenu)
    }

    fun closeTrackMenu() {
        _uiState.update { it.copy(activeMenuTrack = null) }
    }

    fun openPlaylistPicker(track: QueueTrack) {
        _uiState.update { it.copy(activeMenuTrack = null, playlistPickerTrack = track) }
    }

    fun closePlaylistPicker() {
        _uiState.update { it.copy(playlistPickerTrack = null) }
    }

    fun setCreatePlaylistDialogOpen(open: Boolean) {
        _uiState.update { it.copy(showCreatePlaylistDialog = open) }
    }

    fun toggleLikeTrack(track: QueueTrack) {
        viewModelScope.launch(vmErrorHandler) {
            val wasDisliked = track.videoId in libraryState.value.dislikedIds
            val session = authClient.currentSession()
            val added = userLibraryRepository.toggleLike(track, session)
            // Keep legacy favoriteTrackIds in sync too
            val isCurrentlyFav = track.videoId in preferences.value.favoriteTrackIds
            if (added != isCurrentlyFav) {
                preferencesRepository.toggleFavoriteTrack(track.videoId)
            }
            val uid = activeUid()
            if (uid != null) {
                val cloudResult = if (added) {
                    if (wasDisliked) {
                        firestoreUserDataRepository.removeDislikedTrack(uid, track.videoId)
                    }
                    firestoreLikedTracksRepository.saveLikedTrack(uid, track)
                } else {
                    firestoreLikedTracksRepository.removeLikedTrack(uid, track.videoId)
                }
                cloudResult.onSuccess {
                    showNotice(
                        if (added) "Added \"${track.title}\" to Liked Songs"
                        else "Removed from Liked Songs"
                    )
                }.onFailure { err ->
                    showErrorNotice(
                        "Saved locally, Firebase sync failed: ${err.localizedMessage ?: "Try again"}"
                    )
                }
            } else {
                showNotice(if (added) "Added \"${track.title}\" to Liked Songs" else "Removed from Liked Songs")
            }
        }
    }

    fun toggleDislikeTrack(track: QueueTrack) {
        viewModelScope.launch(vmErrorHandler) {
            val wasLiked = track.videoId in libraryState.value.likedIds
            val session = authClient.currentSession()
            val added = userLibraryRepository.toggleDislike(track, session)
            if (added && track.videoId in preferences.value.favoriteTrackIds) {
                preferencesRepository.toggleFavoriteTrack(track.videoId)
            }
            val uid = activeUid()
            if (uid != null) {
                if (added) {
                    if (wasLiked) {
                        firestoreLikedTracksRepository.removeLikedTrack(uid, track.videoId)
                    }
                    firestoreUserDataRepository.saveDislikedTrack(uid, track)
                } else {
                    firestoreUserDataRepository.removeDislikedTrack(uid, track.videoId)
                }
            }
            if (added) {
                showNotice("Disliked \"${track.title}\" — recommended less often")
                if (playerState.value.activeTrack?.videoId == track.videoId) {
                    playerController.playNextTrack()
                }
            } else {
                showNotice("Removed dislike for \"${track.title}\"")
            }
        }
    }

    fun downloadOrDeleteTrack(track: QueueTrack) {
        viewModelScope.launch(vmErrorHandler) {
            if (track.videoId in libraryState.value.offlineIds) {
                offlineDownloadManager.deleteDownload(track.videoId)
                showNotice("Removed offline download for \"${track.title}\"")
                return@launch
            }
            if (track.videoId in downloadProgress.value) {
                showNotice("Already downloading \"${track.title}\"...")
                return@launch
            }
            showNotice("Downloading \"${track.title}\" for offline playback...")
            val activeStreams = playerState.value.streamData
                ?.takeIf { it.videoId == track.videoId && !playerState.value.isPlayingOffline }
                ?.streams
                .orEmpty()
            val result = offlineDownloadManager.downloadTrack(track, preferredStreams = activeStreams)
            result.onSuccess {
                showNotice("Saved \"${track.title}\" to Library -> Downloads")
            }.onFailure { err ->
                showErrorNotice(err.message ?: "Download failed. Try again.")
            }
        }
    }

    fun createPlaylist(name: String, initialTrack: QueueTrack? = null) {
        viewModelScope.launch(vmErrorHandler) {
            val session = authClient.currentSession()
            val created = userLibraryRepository.createPlaylist(name, initialTrack, session)
            _uiState.update { it.copy(showCreatePlaylistDialog = false, playlistPickerTrack = null) }
            val uid = activeUid()
            if (uid != null) {
                firestoreUserDataRepository.savePlaylistFull(uid, created)
                    .onSuccess { showNotice("Created playlist \"${created.name}\"") }
                    .onFailure { err ->
                        showErrorNotice("Saved locally, Firebase sync failed: ${err.localizedMessage ?: "Try again"}")
                    }
            } else {
                showNotice("Created playlist \"${created.name}\"")
            }
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        viewModelScope.launch(vmErrorHandler) {
            val session = authClient.currentSession()
            userLibraryRepository.renamePlaylist(playlistId, newName, session)
            val uid = activeUid()
            if (uid != null) {
                firestoreUserDataRepository.renamePlaylist(uid, playlistId, newName)
            }
            showNotice("Playlist renamed")
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch(vmErrorHandler) {
            val session = authClient.currentSession()
            userLibraryRepository.deletePlaylist(playlistId, session)
            val uid = activeUid()
            if (uid != null) {
                firestoreUserDataRepository.deletePlaylist(uid, playlistId)
            }
            showNotice("Playlist deleted")
        }
    }

    fun addTrackToPlaylist(playlistId: String, playlistName: String, track: QueueTrack) {
        viewModelScope.launch(vmErrorHandler) {
            val addRes = userLibraryRepository.addTrackToPlaylistWithMeta(playlistId, track)
            _uiState.update { it.copy(playlistPickerTrack = null) }
            if (addRes.added) {
                val uid = activeUid()
                val pl = addRes.playlist
                if (uid != null && pl != null) {
                    firestoreUserDataRepository.addTrackToPlaylist(uid, pl, track, addRes.position)
                        .onFailure { err ->
                            showErrorNotice("Saved locally, Firebase sync failed: ${err.localizedMessage ?: "Try again"}")
                            return@launch
                        }
                }
                showNotice("Added \"${track.title}\" to $playlistName")
            } else {
                showNotice("\"${track.title}\" is already in $playlistName")
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, videoId: String) {
        viewModelScope.launch(vmErrorHandler) {
            val session = authClient.currentSession()
            userLibraryRepository.removeTrackFromPlaylist(playlistId, videoId, session)
            activeUid()?.let { uid ->
                firestoreUserDataRepository.removeTrackFromPlaylist(uid, playlistId, videoId)
            }
            showNotice("Removed track from playlist")
        }
    }

    fun clearHistory() {
        viewModelScope.launch(vmErrorHandler) {
            val session = authClient.currentSession()
            userLibraryRepository.clearHistory(session)
            activeUid()?.let { uid ->
                firestoreUserDataRepository.clearHistory(uid)
            }
            showNotice("Listening history cleared")
        }
    }

    fun syncLibraryWithCloud() {
        viewModelScope.launch(vmErrorHandler) {
            val user = authClient.currentUser()
            if (user == null || user.id.isBlank()) {
                showNotice("Sign in with Google to sync library & settings with Firebase")
                openLogin()
                return@launch
            }
            val uid = user.id
            userLibraryRepository.setCloudSyncStatus(
                isSyncing = true,
                statusText = "Syncing library & settings with Firebase..."
            )
            migrateGuestDataIfPresent(uid)
            val result = firestoreUserDataRepository.fetchAllAccountDataOnce(uid)
            result.onSuccess { snapshot ->
                userLibraryRepository.replaceAllAccountLibraryFromFirebase(
                    likedTracks = snapshot.likedTracks,
                    dislikedTracks = snapshot.dislikedTracks,
                    playlists = snapshot.playlists,
                    history = snapshot.history,
                    deletedLyricsVideoIds = snapshot.deletedLyricsVideoIds,
                    ownerUid = uid
                )
                preferencesRepository.setFavoriteTrackIds(snapshot.likedTracks.mapTo(HashSet()) { it.videoId })
                val remoteSettings = snapshot.settings
                if (remoteSettings == null) {
                    val currentPrefs = preferencesRepository.preferencesFlow.first()
                    firestoreUserDataRepository.savePreferences(uid, currentPrefs, user.displayName)
                } else {
                    val currentPrefs = preferencesRepository.preferencesFlow.first()
                    if (!currentPrefs.sameSettingsAs(remoteSettings.prefs)) {
                        preferencesRepository.applyCloudPreferences(remoteSettings.prefs)
                    }
                }
                startObservingCloudAccount(uid)
                showNotice(
                    "Synced · ${snapshot.likedTracks.size} likes, ${snapshot.playlists.size} playlists & settings"
                )
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Firebase sync failed"
                userLibraryRepository.setCloudSyncStatus(
                    isSyncing = false,
                    statusText = "Saved locally · Firebase sync failed",
                    syncError = msg
                )
                showErrorNotice(msg)
            }
        }
    }

    fun setNowPlayingStyle(style: NowPlayingStyle) {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setNowPlayingStyle(style)
            persistPreferencesToCloudIfSignedIn()
        }
    }

    fun setAppIconStyle(style: AppIconStyle) {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setAppIconStyle(style)
            persistPreferencesToCloudIfSignedIn()
            showNotice("App icon theme set to ${style.label}")
        }
    }

    fun setLyricsStyle(style: LyricsStyle) {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setLyricsStyle(style)
            persistPreferencesToCloudIfSignedIn()
        }
    }

    fun setAnimatedLyricsBackground(enabled: Boolean) {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setAnimatedLyricsBackground(enabled)
            persistPreferencesToCloudIfSignedIn()
        }
    }

    fun setPulseToTheBeat(enabled: Boolean) {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setPulseToTheBeat(enabled)
            persistPreferencesToCloudIfSignedIn()
        }
    }

    fun setEndlessQueue(enabled: Boolean) {
        playerController.setEndlessQueue(enabled)
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setEndlessQueue(enabled)
            persistPreferencesToCloudIfSignedIn()
        }
    }

    fun setKeepPlaybackWhenAppClosed(enabled: Boolean) {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setKeepPlaybackWhenAppClosed(enabled)
            persistPreferencesToCloudIfSignedIn()
            showNotice(
                if (enabled) "Background playback on app close enabled"
                else "Music will stop when app is closed"
            )
        }
    }

    fun setPreferredAudioQuality(kbps: Int) {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setPreferredAudioQuality(kbps)
            persistPreferencesToCloudIfSignedIn()
            showNotice("Audio quality set to $kbps kbps")
        }
    }

    fun setMainLyricsProvider(provider: LyricsProviderPreference) {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setMainLyricsProvider(provider)
            persistPreferencesToCloudIfSignedIn()
            playerState.value.activeTrack?.videoId?.let { vid ->
                userLibraryRepository.unmarkLyricsDeleted(vid)
                activeUid()?.let { uid -> firestoreUserDataRepository.unmarkLyricsDeleted(uid, vid) }
            }
            playerController.setLyricsProvider(provider, reloadNow = true)
            showNotice("Lyrics provider: ${provider.label}")
        }
    }

    fun deleteLyricsForTrack(videoId: String) {
        viewModelScope.launch(vmErrorHandler) {
            userLibraryRepository.markLyricsDeleted(videoId)
            activeUid()?.let { uid -> firestoreUserDataRepository.markLyricsDeleted(uid, videoId) }
            if (playerState.value.activeTrack?.videoId == videoId) {
                playerController.deleteCurrentTrackLyrics()
            }
            showNotice("Lyrics deleted for this song")
        }
    }

    fun retryLyricsForCurrentTrack() {
        viewModelScope.launch(vmErrorHandler) {
            playerState.value.activeTrack?.videoId?.let { vid ->
                userLibraryRepository.unmarkLyricsDeleted(vid)
                activeUid()?.let { uid -> firestoreUserDataRepository.unmarkLyricsDeleted(uid, vid) }
            }
            playerController.retryLyrics()
        }
    }

    fun startRadioFromTrack(track: QueueTrack) {
        playerController.startRadioFromTrack(track)
        openNowPlaying()
        showNotice("Starting radio from \"${track.title}\"")
    }

    fun playNextTrack(track: QueueTrack) {
        playerController.playTrackNext(track)
        showNotice("Playing \"${track.title}\" next")
    }

    fun addTrackToQueueDirect(track: QueueTrack) {
        playerController.addTrackToQueue(track)
        showNotice("Added \"${track.title}\" to queue")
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
        private val authClient: FirebaseAuthClient,
        private val repository: MusicRepository,
        private val preferencesRepository: MusicPreferencesRepository,
        private val playerController: MusicPlayerController,
        private val networkMonitor: NetworkMonitor,
        private val appUpdateManager: AppUpdateManager,
        private val userLibraryRepository: UserLibraryRepository,
        private val offlineDownloadManager: OfflineDownloadManager,
        private val firestoreLikedTracksRepository: FirestoreLikedTracksRepository,
        private val firestoreUserDataRepository: FirestoreUserDataRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MusicViewModel(
                authClient = authClient,
                repository = repository,
                preferencesRepository = preferencesRepository,
                playerController = playerController,
                networkMonitor = networkMonitor,
                appUpdateManager = appUpdateManager,
                userLibraryRepository = userLibraryRepository,
                offlineDownloadManager = offlineDownloadManager,
                firestoreLikedTracksRepository = firestoreLikedTracksRepository,
                firestoreUserDataRepository = firestoreUserDataRepository
            ) as T
        }
    }
}
