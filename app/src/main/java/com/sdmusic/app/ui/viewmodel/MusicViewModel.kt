package com.sdmusic.app.ui.viewmodel

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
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
import com.sdmusic.app.data.auth.AuthUser
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.cache.CachedHomeFeedSnapshot
import com.sdmusic.app.data.cache.StorageCacheManager
import com.sdmusic.app.data.cache.StorageCacheSnapshot
import com.sdmusic.app.data.firestore.CloudUserSettings
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.firestore.ListenTogetherParticipant
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.firestore.ListenTogetherRole
import com.sdmusic.app.data.firestore.ListenTogetherRoomDoc
import com.sdmusic.app.data.firestore.CollaborativeTasteRepository
import com.sdmusic.app.data.firestore.GlobalTrackHealthDoc
import com.sdmusic.app.data.firestore.TrackAudioStatusDoc
import com.sdmusic.app.data.library.DeviceAudioScanner
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.library.resolveOfflineDisplayArtwork
import com.sdmusic.app.data.library.toHomeSearchItem
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.personalization.CollaborativeFilteringEngine
import com.sdmusic.app.data.personalization.CollaborativeRecommendationResult
import com.sdmusic.app.data.personalization.CrossPlaylistRecommendationEngine
import com.sdmusic.app.data.personalization.CuratedMoodPlaylist
import com.sdmusic.app.data.personalization.MoodActivityPlaylists
import com.sdmusic.app.data.personalization.UserTasteAnalyzer
import com.sdmusic.app.data.personalization.UserTasteProfile
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppNotificationCategory
import com.sdmusic.app.data.update.AppNotificationItem
import com.sdmusic.app.data.update.AppNotificationStore
import com.sdmusic.app.data.update.AppNotificationUiState
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.data.update.AppUpdateUiState
import com.sdmusic.app.data.update.AppVersionManifest
import com.sdmusic.app.data.youtube.YouTubeApiException
import com.sdmusic.app.data.youtube.YouTubeAuthOutcome
import com.sdmusic.app.data.youtube.YouTubeLibraryRepository
import com.sdmusic.app.data.youtube.YouTubeLibraryUiState
import com.sdmusic.app.data.youtube.YouTubePlaylistSummary
import com.sdmusic.app.player.ListenTogetherSessionManager
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PendingGuestControlAction
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.screens.LibraryFilter
import com.sdmusic.app.ui.screens.LibraryFocusTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.max
import java.util.concurrent.ConcurrentHashMap

@Immutable
sealed interface MusicScreen {
    data object Home : MusicScreen
    data object Mix : MusicScreen
    data object Analytics : MusicScreen
    data object Library : MusicScreen
    data object Search : MusicScreen
    data class SearchResults(val query: String) : MusicScreen
    data object NowPlaying : MusicScreen
    data class Album(val browseId: String, val titleHint: String? = null) : MusicScreen
    data class Artist(val browseId: String, val nameHint: String? = null) : MusicScreen
    data class Playlist(val playlistId: String, val titleHint: String? = null) : MusicScreen
    data object Settings : MusicScreen
    data object ListenTogether : MusicScreen
    data object Gaana : MusicScreen
    data object Notifications : MusicScreen
}

@Immutable
data class GaanaBrowserUiState(
    val apiBaseUrl: String = MusicApiClient.GAANA_API_BASE_URL,
    val healthOk: Boolean? = null,
    val healthMessage: String = "Tap Refresh to check API health",
    val selectedLanguage: String = "hindi",
    val searchQuery: String = "",
    val submittedQuery: String = "",
    val isLoading: Boolean = false,
    val isResolvingStream: Boolean = false,
    val isFallbackSearching: Boolean = false,
    val tracks: List<MusicApiClient.GaanaSongMatch> = emptyList(),
    val sourceLabel: String = "",
    val statusMessage: String? = null,
    val lastTrackTitle: String? = null,
    val lastResolvedTrackId: String? = null,
    val lastResolvedSeokey: String? = null,
    val lastStreamUrl: String? = null,
    val lastStreamMime: String? = null,
    val lastError: String? = null,
    val lastFailedMatch: MusicApiClient.GaanaSongMatch? = null,
    val hasLoadedOnce: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = true,
    val usingFallbackFeed: Boolean = false,
    val nextGaanaPage: Int = 1,
    val nextFallbackPage: Int = 2,
    val fallbackQueryIndex: Int = 0
)

@Immutable
data class ListenTogetherUiState(
    val displayName: String = "",
    val joinCodeInput: String = "",
    val roomCode: String? = null,
    val role: ListenTogetherRole = ListenTogetherRole.NONE,
    val roomDoc: ListenTogetherRoomDoc? = null,
    val isConnectingAuth: Boolean = false,
    val isBusy: Boolean = false,
    val isQrScannerOpen: Boolean = false,
    val isGuestSyncPaused: Boolean = false,
    val errorMessage: String? = null,
    val statusNote: String? = null
) {
    val isInRoom: Boolean
        get() = !roomCode.isNullOrBlank() && roomDoc != null && roomDoc.status == "active"

    val isHost: Boolean
        get() = role == ListenTogetherRole.ADMIN && isInRoom

    val isGuest: Boolean
        get() = role == ListenTogetherRole.GUEST && isInRoom

    val participants: List<ListenTogetherParticipant>
        get() = roomDoc?.parsedParticipants().orEmpty()
}

enum class ConnectivityPromptMode {
    CONTINUE_OFFLINE,
    CONTINUE_ONLINE
}

internal fun resolveConnectivityPrompt(
    isOfflineMode: Boolean,
    isNetworkOnline: Boolean
): ConnectivityPromptMode? = when {
    !isOfflineMode && !isNetworkOnline -> ConnectivityPromptMode.CONTINUE_OFFLINE
    isOfflineMode && isNetworkOnline -> ConnectivityPromptMode.CONTINUE_ONLINE
    else -> null
}

@Immutable
data class MusicBrowserUiState(
    val navStack: List<MusicScreen> = listOf(MusicScreen.Home),
    val isOffline: Boolean = false,
    val pendingConnectivityPrompt: ConnectivityPromptMode? = null,
    val selectedMood: String = "all",
    val isHeaderSearchOpen: Boolean = false,
    val searchQuery: String = "",
    val submittedQuery: String = "",
    val searchFilter: String = "",
    val searchResults: List<MusicSearchItem> = emptyList(),
    val searchLoading: Boolean = false,
    val searchLoadingMore: Boolean = false,
    val searchHasMore: Boolean = false,
    val searchContinuationToken: String? = null,
    val searchError: UiError? = null,
    val searchLoadMoreError: UiError? = null,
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
    // Spotlight Curated Tracks
    val spotlightTracks: List<MusicSearchItem> = emptyList(),
    val spotlightNextPage: Int? = 1,
    val spotlightHasMore: Boolean = true,
    val spotlightLoadingMore: Boolean = false,
    val spotlightLoadMoreError: UiError? = null,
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
    // Failed/unplayable tracks hidden from feeds and search
    val failedVideoIds: Set<String> = emptySet(),
    // Snackbar / Notice feedback
    val noticeMessage: String? = null,
    val noticeIsError: Boolean = false,
    // Offline device storage audio files
    val deviceAudioTracks: List<OfflineTrack> = emptyList(),
    val deviceAudioLoading: Boolean = false,
    val deviceAudioPermissionGranted: Boolean = false,
    val deviceAudioPermissionDenied: Boolean = false,
    // Home feed scroll position preservation
    val homeScrollIndex: Int = 0,
    val homeScrollOffset: Int = 0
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
    private val firestoreUserDataRepository: FirestoreUserDataRepository,
    private val listenTogetherRepository: ListenTogetherRepository,
    private val listenTogetherSessionManager: ListenTogetherSessionManager = ListenTogetherSessionManager(
        listenTogetherRepository = listenTogetherRepository,
        playerController = playerController,
        networkMonitor = networkMonitor,
        authClient = authClient,
        sessionStore = null
    ),
    private val collaborativeTasteRepository: CollaborativeTasteRepository? = null,
    private val appNotificationStore: AppNotificationStore = AppNotificationStore()
) : ViewModel() {

    fun updateHomeScroll(index: Int, offset: Int) {
        _uiState.update { it.copy(homeScrollIndex = index, homeScrollOffset = offset) }
    }

    fun onAudioPermissionResult(granted: Boolean) {
        _uiState.update {
            it.copy(
                deviceAudioPermissionGranted = granted,
                deviceAudioPermissionDenied = !granted
            )
        }
        if (granted) {
            refreshDeviceAudioTracks(force = true)
        }
    }

    fun refreshDeviceAudioTracks(force: Boolean = false) {
        val context = offlineDownloadManager.appContext
        val hasPerm = DeviceAudioScanner.hasAudioPermission(context)
        if (!hasPerm) {
            deviceAudioUriById.clear()
            _uiState.update {
                it.copy(
                    deviceAudioPermissionGranted = false,
                    deviceAudioLoading = false,
                    deviceAudioTracks = emptyList()
                )
            }
            return
        }
        if (!force && deviceAudioScanJob?.isActive == true) return
        deviceAudioScanJob?.cancel()
        _uiState.update {
            it.copy(
                deviceAudioPermissionGranted = true,
                deviceAudioPermissionDenied = false,
                deviceAudioLoading = true
            )
        }
        deviceAudioScanJob = viewModelScope.launch(vmErrorHandler) {
            val offlineSnapshot = userLibraryRepository.state.value.offlineTracks
            val scanned = withContext(Dispatchers.IO) {
                DeviceAudioScanner.scanDeviceAudioTracks(
                    context = context,
                    existingOfflineTracks = offlineSnapshot
                )
            }
            deviceAudioUriById.clear()
            scanned.forEach { track ->
                deviceAudioUriById[track.track.videoId] = track.localPath
            }
            _uiState.update {
                it.copy(
                    deviceAudioTracks = scanned,
                    deviceAudioLoading = false
                )
            }
        }
    }

    fun localArtworkUri(videoId: String): String? {
        return offlineDownloadManager.getLocalArtworkFile(videoId)
            ?.takeIf { it.exists() && it.length() > 1_024L }
            ?.let { android.net.Uri.fromFile(it).toString() }
    }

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
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppThemeMode.DARK)

    val liquidGlassIntensity: StateFlow<Float> = preferences
        .map { it.liquidGlassIntensity }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY
        )

    val liquidGlassOpacity: StateFlow<Float> = preferences
        .map { it.liquidGlassOpacity }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY
        )

    val vibrationEnabled: StateFlow<Boolean> = preferences
        .map { it.vibrationEnabled }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val vibrationIntensity: StateFlow<Float> = preferences
        .map { it.vibrationIntensity }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            MusicPreferencesRepository.DEFAULT_VIBRATION_INTENSITY
        )

    private val _storageCacheState = MutableStateFlow(StorageCacheSnapshot())
    val storageCacheState: StateFlow<StorageCacheSnapshot> = _storageCacheState.asStateFlow()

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
    val downloadTasks: StateFlow<Map<String, DownloadTask>> = offlineDownloadManager.downloadTasks
    private val _knownStreamSizesById = MutableStateFlow<Map<String, Long>>(emptyMap())
    val knownStreamSizesById: StateFlow<Map<String, Long>> = _knownStreamSizesById.asStateFlow()

    private val _authState = MutableStateFlow(AuthUiState())
    val authState: StateFlow<AuthUiState> = _authState.asStateFlow()

    val updateState: StateFlow<AppUpdateUiState> = appUpdateManager.uiState
    val notificationState: StateFlow<AppNotificationUiState> = appNotificationStore.state

    private val _uiState = MutableStateFlow(MusicBrowserUiState())
    val uiState: StateFlow<MusicBrowserUiState> = _uiState.asStateFlow()

    val listenTogetherState: StateFlow<ListenTogetherUiState> = listenTogetherSessionManager.state
    private val _gaanaState = MutableStateFlow(GaanaBrowserUiState())
    val gaanaState: StateFlow<GaanaBrowserUiState> = _gaanaState.asStateFlow()
    private val youTubeLibraryRepository = YouTubeLibraryRepository()
    private val _youTubeLibraryState = MutableStateFlow(YouTubeLibraryUiState())
    val youTubeLibraryState: StateFlow<YouTubeLibraryUiState> = _youTubeLibraryState.asStateFlow()
    @Volatile
    private var ytAccessToken: String? = null
    val pendingGuestControl: StateFlow<PendingGuestControlAction?> =
        listenTogetherSessionManager.pendingGuestControl

    private val seenRecVideoIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val seenSpotlightVideoIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val recentHomeShownVideoIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val recentHomeShownArtistIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val failedVideoIdSet: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val globalBlockedVideoIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val sessionReportedGlobalIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val sessionPrecheckPlayabilityCache = ConcurrentHashMap<String, Boolean>()
    private val sessionInvalidPrecheckIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val deviceAudioUriById = ConcurrentHashMap<String, String>()
    private var spotlightHasUserLoadedMore = false
    private var pullRefreshPage = 1
    private var homeRefreshCycle = 0
    private var homeCatalogPage = 1
    private var homeCatalogQueryIdx = 0
    private var homeFeedResetEpoch = 0L
    private var discoveryJob: Job? = null
    private var loadMoreRecommendationsJob: Job? = null
    private var loadMoreSpotlightJob: Job? = null
    private var homePrecheckJob: Job? = null
    private var deviceAudioScanJob: Job? = null
    private var searchJob: Job? = null
    private var searchPrecheckJob: Job? = null
    private var searchMoreJob: Job? = null
    private var searchOverflowBuffer: List<MusicSearchItem> = emptyList()
    private var searchFallbackStep: Int = 0
    private var searchUsedContinuation: Boolean = false
    private var searchCatalogPage: Int = 1
    private var searchCatalogExhausted: Boolean = false
    private var searchRanOfflineOnly: Boolean = false
    private var suggestionJob: Job? = null
    private var detailJob: Job? = null
    private var spotlightMetadataJob: Job? = null
    private var noticeJob: Job? = null
    private var gaanaLoadJob: Job? = null
    private var gaanaLoadMoreJob: Job? = null
    private var gaanaSearchDebounceJob: Job? = null
    private var gaanaStreamJob: Job? = null
    private var lastLoadedFeedKey: String = ""
    private var lastLoadedTasteSignature: String = ""
    private var lastLoadedHadPersonalization: Boolean = false
    private var lastLoadedFromCache: Boolean = false
    private var lastSearchSource: MusicSearchSource? = null
    private var lastSpotlightTrack: MusicSearchItem? = null
    private var cloudSyncJob: Job? = null
    private var collaborativeRefreshJob: Job? = null
    private var crossPlaylistRefreshJob: Job? = null
    private var crossPlaylistCycle: Int = 0
    private var latestCollaborativeResult: CollaborativeRecommendationResult? = null
    private var lastCollaborativePublishedSignature: String = ""
    private var durationTrackerVideoId: String? = null
    private var durationTrackerLastPosMs: Long = 0L
    private var durationTrackerPendingMs: Long = 0L
    private var activeCloudSyncUid: String? = null
    private var authStateUnsubscribe: (() -> Unit)? = null
    private val initialLibraryLoadJob: Job
    @Volatile
    private var initialConnectivitySynced: Boolean = false

    init {
        playerController.onTrackStarted = { startedTrack ->
            viewModelScope.launch(vmErrorHandler) {
                val session = authClient.currentSession()
                val entry = userLibraryRepository.recordHistory(startedTrack, session)
                activeUid()?.let { uid ->
                    firestoreUserDataRepository.saveHistoryEntry(uid, entry)
                        .onFailure { err ->
                            userLibraryRepository.setCloudSyncStatus(
                                isSyncing = false,
                                statusText = "Saved locally · Cloud sync pending",
                                syncError = err.localizedMessage ?: "Failed to save listening history."
                            )
                        }
                    if (startedTrack.videoId in sessionReportedGlobalIds || startedTrack.videoId in globalBlockedVideoIds) {
                        sessionReportedGlobalIds.remove(startedTrack.videoId)
                        firestoreUserDataRepository.retractOwnGlobalUnplayableVote(uid, startedTrack.videoId)
                    }
                }
            }
        }
        playerController.onTrackFailed = { failedTrack, playbackErr, failedAudioUrl ->
            markAndHideFailedTrack(failedTrack, playbackErr, failedAudioUrl)
        }
        playerController.isTrackHidden = { videoId ->
            isTrackHidden(videoId)
        }
        playerController.checkDatabaseTrackPlayable = { videoId ->
            verifyTrackPlayableInDatabase(videoId)
        }
        playerController.isLyricsDeleted = { videoId ->
            videoId in userLibraryRepository.state.value.deletedLyricsVideoIds
        }
        playerController.resolveLocalAudioUri = { videoId ->
            deviceAudioUriById[videoId]
        }
        playerController.markLifecycleCallbackOwner(this)
        listenTogetherSessionManager.onNotice = { msg -> showNotice(msg) }
        listenTogetherSessionManager.onErrorNotice = { msg -> showErrorNotice(msg) }
        offlineDownloadManager.onNotice = { msg, isError ->
            if (isError) showErrorNotice(msg) else showNotice(msg)
        }
        listenTogetherSessionManager.onAuthLoading = { loading ->
            _authState.update { it.copy(isLoading = loading, errorMessage = null, statusMessage = null) }
        }
        listenTogetherSessionManager.onAuthError = { msg ->
            _authState.update { it.copy(isLoading = false, errorMessage = msg, statusMessage = null) }
        }
        listenTogetherSessionManager.onSignedIn = { signedIn ->
            _authState.update {
                it.copy(
                    user = signedIn,
                    isLoading = false,
                    errorMessage = null,
                    statusMessage = "Signed in as ${signedIn.displayName}"
                )
            }
            startObservingCloudAccount(signedIn.id)
        }

        initialLibraryLoadJob = viewModelScope.launch(vmErrorHandler) {
            userLibraryRepository.loadFromDisk()
            val persistedUnplayable = userLibraryRepository.state.value.unplayableVideoIds
            if (persistedUnplayable.isNotEmpty()) {
                failedVideoIdSet.addAll(persistedUnplayable)
                purgeHiddenTracksFromUiAndQueue()
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            playerController.state
                .map { it.streamData }
                .distinctUntilChanged()
                .collect { data ->
                    if (data != null && data.videoId.isNotBlank()) {
                        val bytes = data.resolveBestContentLengthBytes(preferences.value.preferredAudioQuality)
                        if (bytes != null && bytes > 0L) {
                            _knownStreamSizesById.update { cur ->
                                if (cur[data.videoId] == bytes) cur else cur + (data.videoId to bytes)
                            }
                        }
                    }
                }
        }

        viewModelScope.launch(vmErrorHandler) {
            preferences
                .map {
                    listOf(
                        it.endlessQueue,
                        it.mainLyricsProvider,
                        it.autoSaveSongsEnabled,
                        it.autoSaveSongsMode,
                        it.skipSilenceEnabled
                    )
                }
                .distinctUntilChanged()
                .collect {
                    val prefs = preferences.value
                    playerController.setEndlessQueue(prefs.endlessQueue)
                    playerController.setLyricsProvider(prefs.mainLyricsProvider, reloadNow = false)
                    playerController.setAutoSaveSongsConfig(prefs.autoSaveSongsEnabled, prefs.autoSaveSongsMode)
                    playerController.setSkipSilenceEnabled(prefs.skipSilenceEnabled)
                }
        }

        authStateUnsubscribe = authClient.observeAuthState { fbUser ->
            _authState.update { it.copy(user = fbUser, isRestoring = false) }
            if (fbUser != null && fbUser.id.isNotBlank()) {
                startObservingCloudAccount(fbUser.id)
                listenTogetherSessionManager.onAuthDisplayNameAvailable(fbUser.displayName)
                listenTogetherSessionManager.restorePersistedSessionIfNeeded(fbUser)
            } else {
                stopObservingCloudAccount()
                listenTogetherSessionManager.onAuthUnavailable()
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            val initialOnline = withContext(Dispatchers.IO) { networkMonitor.refreshCurrentConnectivity() }
            val hasPerm = DeviceAudioScanner.hasAudioPermission(offlineDownloadManager.appContext)
            _uiState.update {
                it.copy(
                    isOffline = !initialOnline,
                    pendingConnectivityPrompt = null,
                    deviceAudioPermissionGranted = hasPerm
                )
            }
            if (!initialOnline) {
                refreshDeviceAudioTracks()
            }
            initialConnectivitySynced = true
            var isFirstEmission = true
            networkMonitor.isOnline
                .collect { online ->
                    if (isFirstEmission) {
                        isFirstEmission = false
                        if (online == initialOnline) {
                            return@collect
                        }
                    }
                    onConnectivityChanged(online)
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

        // Track genuine playback duration per song (excluding pauses and seeks) so
        // listening history & recommendations reward songs the user listens through.
        viewModelScope.launch(vmErrorHandler) {
            combine(
                playerController.state.map { it.activeTrack?.videoId to it.isPlaying }.distinctUntilChanged(),
                playerController.progressState.map { (it.currentTimeSec * 1000.0).toLong().coerceAtLeast(0L) }
                    .distinctUntilChanged()
            ) { (videoId, isPlaying), posMs ->
                Triple(videoId, isPlaying, posMs)
            }.collect { (videoId, isPlaying, posMs) ->
                val prevId = durationTrackerVideoId
                if (videoId != prevId) {
                    if (!prevId.isNullOrBlank() && durationTrackerPendingMs >= 1_000L) {
                        val flushId = prevId
                        val flushMs = durationTrackerPendingMs
                        durationTrackerPendingMs = 0L
                        flushPlayDuration(flushId, flushMs)
                    } else {
                        durationTrackerPendingMs = 0L
                    }
                    durationTrackerVideoId = videoId
                    durationTrackerLastPosMs = posMs
                    return@collect
                }
                if (videoId.isNullOrBlank()) return@collect
                val delta = posMs - durationTrackerLastPosMs
                durationTrackerLastPosMs = posMs
                if (isPlaying && delta in 1L..6_000L) {
                    durationTrackerPendingMs += delta
                    if (durationTrackerPendingMs >= 15_000L) {
                        val flushMs = durationTrackerPendingMs
                        durationTrackerPendingMs = 0L
                        flushPlayDuration(videoId, flushMs)
                    }
                } else if (!isPlaying && durationTrackerPendingMs >= 2_000L) {
                    val flushMs = durationTrackerPendingMs
                    durationTrackerPendingMs = 0L
                    flushPlayDuration(videoId, flushMs)
                }
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            initialLibraryLoadJob.join()
            preferences
                .distinctUntilChangedBy { Triple(it.searchSource, it.selectedLanguages, it.preferredAudioQuality) }
                .collect { collectedPrefs ->
                    val nextKey = "${collectedPrefs.searchSource.apiValue}|${_uiState.value.selectedMood}|${collectedPrefs.selectedLanguages.joinToString(",")}"
                    if (nextKey != lastLoadedFeedKey) {
                        loadInitialDiscovery(bypassCache = false, prefsOverride = collectedPrefs)
                    }
                    val sourceChanged = lastSearchSource != null && lastSearchSource != collectedPrefs.searchSource
                    lastSearchSource = collectedPrefs.searchSource
                    if (sourceChanged) {
                        val submitted = _uiState.value.submittedQuery
                        if (submitted.isNotBlank()) {
                            executeSearch(submitted, filterOverride = "")
                        }
                    }
                }
        }

        // Configure in-app update completion & error callbacks and check GitHub releases cleanly.
        appUpdateManager.onInAppDownloadCompleteNotice = { manifest ->
            appNotificationStore.recordUpdateReadyToInstall(manifest)
            showNotice("Update v${manifest.versionName} ready")
        }
        appUpdateManager.onDownloadFailedNotice = { message ->
            appNotificationStore.recordAlert(
                id = "update_dl_failed_${message.hashCode()}",
                title = "Update download failed",
                message = message
            )
            showErrorNotice(message)
        }
        viewModelScope.launch(vmErrorHandler) {
            delay(1_200L)
            val isOnline = withContext(Dispatchers.IO) { networkMonitor.checkCurrentConnectivity() }
            if (isOnline) {
                val result = appUpdateManager.checkForUpdate(isManual = false)
                if (result is AppUpdateStatus.Available) {
                    appNotificationStore.recordReleaseAvailable(result.manifest)
                }
                refreshNotifications(silent = true)
            }
        }
    }

    fun checkForAppUpdateOnHome() {
        val snapshot = appUpdateManager.uiState.value
        val now = System.currentTimeMillis()
        val lastChecked = snapshot.lastCheckedAtMs
        val lastFailed = snapshot.lastCheckFailedAtMs
        if (snapshot.status is AppUpdateStatus.Checking ||
            snapshot.status is AppUpdateStatus.Downloading ||
            snapshot.status is AppUpdateStatus.ReadyToInstall
        ) {
            return
        }
        if (lastChecked != null && (now - lastChecked) < 15L * 60L * 1000L) {
            return
        }
        if (lastFailed != null && (now - lastFailed) < 60L * 1000L) {
            return
        }
        if (!networkMonitor.checkCurrentConnectivity()) return
        viewModelScope.launch(vmErrorHandler) {
            val result = appUpdateManager.checkForUpdate(isManual = false)
            if (result is AppUpdateStatus.Available) {
                appNotificationStore.recordReleaseAvailable(result.manifest)
            }
        }
    }

    private var updateCheckJob: Job? = null
    @Volatile
    private var lastManualUpdateTapMs: Long = 0L

    fun checkForAppUpdate(isManual: Boolean = true) {
        if (updateCheckJob?.isActive == true) return
        val nowMs = System.currentTimeMillis()
        if (isManual && lastManualUpdateTapMs > 0L && (nowMs - lastManualUpdateTapMs) < 1_500L) {
            return
        }
        if (isManual) {
            lastManualUpdateTapMs = nowMs
        }
        updateCheckJob = viewModelScope.launch(vmErrorHandler) {
            val isOnline = withContext(Dispatchers.IO) { networkMonitor.checkCurrentConnectivity() }
            if (!isOnline) {
                if (isManual) showErrorNotice("You're offline")
                return@launch
            }
            when (val result = appUpdateManager.checkForUpdate(isManual = isManual)) {
                is AppUpdateStatus.Available -> {
                    val alreadyRecorded = appNotificationStore.state.value.items.any {
                        it.id == "release_${result.manifest.versionName.trim().removePrefix("v").removePrefix("V")}"
                    }
                    if (!alreadyRecorded) {
                        appNotificationStore.recordReleaseAvailable(result.manifest)
                    }
                }
                is AppUpdateStatus.UpToDate -> {
                    if (isManual) showNotice("Up to date (v${result.currentVersionName})")
                }
                is AppUpdateStatus.Error -> {
                    if (isManual) showErrorNotice(result.message)
                }
                else -> Unit
            }
        }
    }

    fun openNotifications() {
        appNotificationStore.pruneExpired()
        pushScreen(MusicScreen.Notifications)
        refreshNotifications(silent = true)
    }

    fun refreshNotifications(silent: Boolean = false) {
        appNotificationStore.pruneExpired()
        if (!networkMonitor.checkCurrentConnectivity()) {
            if (!silent) showErrorNotice("You're offline")
            return
        }
        viewModelScope.launch(vmErrorHandler) {
            appNotificationStore.setRefreshing(true)
            try {
                val releases = appUpdateManager.fetchRecentReleases(limit = 10, forceRefresh = !silent)
                if (releases.isNotEmpty()) {
                    appNotificationStore.mergeReleases(releases)
                }
                val currentStatus = appUpdateManager.uiState.value.status
                when (currentStatus) {
                    is AppUpdateStatus.Available -> appNotificationStore.recordReleaseAvailable(currentStatus.manifest)
                    is AppUpdateStatus.ReadyToInstall -> appNotificationStore.recordUpdateReadyToInstall(currentStatus.manifest)
                    else -> Unit
                }
                appNotificationStore.pruneExpired()
            } finally {
                appNotificationStore.setRefreshing(false)
            }
        }
    }

    fun markNotificationRead(id: String) {
        appNotificationStore.markRead(id)
    }

    fun markAllNotificationsRead() {
        appNotificationStore.markAllRead()
    }

    fun handleNotificationAction(item: AppNotificationItem, onOpenExternalUrl: (String) -> Unit) {
        if (item.category == AppNotificationCategory.APP_RELEASE) {
            onOpenExternalUrl("https://github.com/Sudipff/SD-MUSIC")
            return
        }
        val status = appUpdateManager.uiState.value.status
        val matchingVersion = item.versionName?.trim()
        val activeManifestVersion = when (status) {
            is AppUpdateStatus.Available -> status.manifest.versionName
            is AppUpdateStatus.ReadyToInstall -> status.manifest.versionName
            is AppUpdateStatus.Downloading -> status.manifest.versionName
            is AppUpdateStatus.ReadyToRestart -> status.manifest.versionName
            else -> null
        }
        if (!matchingVersion.isNullOrBlank() && matchingVersion == activeManifestVersion) {
            showPendingUpdatePrompt()
            return
        }
        val safeUrl = item.actionUrl?.let { AppUpdateManager.validateSafeHttpsUrl(it) }
        if (safeUrl != null) {
            onOpenExternalUrl(safeUrl)
        }
    }

    fun startAppUpdateDownload(manifest: AppVersionManifest): Boolean {
        return appUpdateManager.startApkDownload(manifest)
    }

    fun moveAppUpdateDownloadToBackground() {
        appUpdateManager.moveDownloadToBackground()
        showNotice("Downloading update...")
    }

    fun cancelAppUpdateDownload() {
        appUpdateManager.cancelDownload()
        showNotice("Download cancelled")
    }

    fun openAppUpdateDownloadProgress() {
        appUpdateManager.openDownloadProgressDialog()
    }

    fun installReadyAppUpdate(context: Context): AppUpdateManager.InstallLaunchOutcome {
        val outcome = appUpdateManager.installDownloadedApk(context)
        when (outcome) {
            AppUpdateManager.InstallLaunchOutcome.NEEDS_INSTALL_PERMISSION -> {
                showNotice("Allow install permission")
            }
            AppUpdateManager.InstallLaunchOutcome.APK_MISSING -> {
                showErrorNotice("Installer missing — retry")
            }
            AppUpdateManager.InstallLaunchOutcome.FAILED -> {
                showErrorNotice("Can't open installer")
            }
            else -> Unit
        }
        return outcome
    }

    fun onAppResumedForUpdate(activity: Activity) {
        val updatedVersion = appUpdateManager.onAppResumed(activity)
        if (!updatedVersion.isNullOrBlank()) {
            appNotificationStore.recordAppUpdated(updatedVersion)
            showNotice("Updated to v$updatedVersion")
        }
        appNotificationStore.pruneExpired()
        listenTogetherSessionManager.ensureAttachedAndRestoreIfSignedIn()
    }

    fun onUpdateInstallNotificationOpened() {
        appUpdateManager.onExternalInstallNotificationOpened()
    }

    fun onNewReleaseNotificationOpened() {
        val status = appUpdateManager.uiState.value.status
        if (status is AppUpdateStatus.Available ||
            status is AppUpdateStatus.Downloading ||
            status is AppUpdateStatus.ReadyToInstall ||
            status is AppUpdateStatus.ReadyToRestart
        ) {
            showPendingUpdatePrompt()
        } else {
            checkForAppUpdate(isManual = true)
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

    fun dismissReadyToInstallDialog() {
        appUpdateManager.dismissReadyToInstallDialog()
    }

    fun dismissHomeInstallBanner() {
        appUpdateManager.dismissHomeInstallBanner()
    }

    fun dismissRestartDialog() {
        appUpdateManager.dismissRestartDialog()
    }

    fun syncPlaybackFromMedia3() {
        playerController.syncPlaybackStateFromController()
    }

    fun persistPlaybackSession(commitImmediately: Boolean = false) {
        playerController.persistPlaybackSession(commitImmediately = commitImmediately)
    }

    fun restorePlaybackSessionIfNeeded() {
        playerController.restoreLastPlaybackSessionIfNeeded()
    }

    // -------------------------------------------------------------------------
    // Authentication
    // -------------------------------------------------------------------------
    fun openLogin() {
        _authState.update { it.copy(errorMessage = null, statusMessage = null) }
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
            showErrorNotice("Enter a display name")
            return
        }
        viewModelScope.launch(vmErrorHandler) {
            _authState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val updated = authClient.updateDisplayName(trimmed)
                val editMs = beginLocalPreferencesEdit()
                firestoreUserDataRepository.savePreferences(
                    userId = updated.id,
                    prefs = preferencesRepository.preferencesFlow.first(),
                    displayName = updated.displayName,
                    updatedAtMs = editMs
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
                    listenTogetherSessionManager.onAuthSignedOut()
                    authClient.signOut()
                    userLibraryRepository.clearAccountDataOnSignOut()
                    lastLocalPreferencesEditMs = 0L
                    preferencesRepository.resetToDefaults()
                }
                searchJob?.cancel()
                searchMoreJob?.cancel()
                suggestionJob?.cancel()
                detailJob?.cancel()
                spotlightMetadataJob?.cancel()
                seenRecVideoIds.clear()
                seenSpotlightVideoIds.clear()
                homeCatalogPage = 1
                homeCatalogQueryIdx = 0
                lastLoadedTasteSignature = ""
                failedVideoIdSet.clear()
                globalBlockedVideoIds.clear()
                sessionReportedGlobalIds.clear()
                ytAccessToken = null
                _youTubeLibraryState.value = YouTubeLibraryUiState()
                _uiState.update { it.copy(failedVideoIds = emptySet()) }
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

    @Volatile
    private var lastLocalPreferencesEditMs: Long = 0L

    private fun beginLocalPreferencesEdit(): Long {
        val editMs = maxOf(System.currentTimeMillis(), lastLocalPreferencesEditMs + 1L)
        lastLocalPreferencesEditMs = editMs
        return editMs
    }

    private suspend fun persistPreferencesToCloudIfSignedIn(updatedAtMs: Long = System.currentTimeMillis()) {
        lastLocalPreferencesEditMs = maxOf(lastLocalPreferencesEditMs, updatedAtMs)
        val uid = activeUid() ?: return
        val latest = preferencesRepository.preferencesFlow.first()
        val displayName = authClient.currentUser()?.displayName
        firestoreUserDataRepository.savePreferences(uid, latest, displayName, updatedAtMs = updatedAtMs)
    }

    private suspend fun migrateGuestDataIfPresent(uid: String) {
        val guestData = userLibraryRepository.getGuestLibraryForMigration() ?: return
        guestData.likedTracks.forEach { firestoreLikedTracksRepository.saveLikedTrack(uid, it) }
        guestData.dislikedTracks.forEach { firestoreUserDataRepository.saveDislikedTrack(uid, it) }
        guestData.playlists.forEach { firestoreUserDataRepository.savePlaylistFull(uid, it) }
        guestData.history.take(UserLibraryRepository.MAX_HISTORY_ENTRIES).forEach { firestoreUserDataRepository.saveHistoryEntry(uid, it) }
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
                statusText = "Syncing library & settings with Cloud..."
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
                        // Only personalize on first cloud restore if initial feed was fetched unpersonalized without cache.
                        if (firstSnapshot && !lastLoadedHadPersonalization && !lastLoadedFromCache && lastLoadedFeedKey.isNotEmpty()) {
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
                                val localEditMs = maxOf(
                                    lastLocalPreferencesEditMs,
                                    preferencesRepository.getLocalPreferencesUpdatedAtMs()
                                )
                                firestoreUserDataRepository.savePreferences(
                                    userId = uid,
                                    prefs = currentPrefs,
                                    displayName = authClient.currentUser()?.displayName,
                                    updatedAtMs = if (localEditMs > 0L) localEditMs else System.currentTimeMillis()
                                )
                            }
                        } else {
                            val currentPrefs = preferencesRepository.preferencesFlow.first()
                            val localEditMs = maxOf(
                                lastLocalPreferencesEditMs,
                                preferencesRepository.getLocalPreferencesUpdatedAtMs()
                            )
                            lastLocalPreferencesEditMs = localEditMs
                            val hasLocalSaved = preferencesRepository.hasSavedLocalPreferences()
                            val unTimestampedRemoteOverLocal =
                                localEditMs == 0L && remoteSettings.updatedAtMs == 0L && hasLocalSaved
                            val isStaleSnapshot = unTimestampedRemoteOverLocal ||
                                isCloudPreferencesSnapshotStale(
                                    localUpdatedAtMs = localEditMs,
                                    remoteUpdatedAtMs = remoteSettings.updatedAtMs
                                )
                            val mergedCloudPrefs = mergeRemotePreferences(currentPrefs, remoteSettings)
                            if (!isStaleSnapshot && !currentPrefs.sameSettingsAs(mergedCloudPrefs)) {
                                preferencesRepository.applyCloudPreferences(
                                    cloud = mergedCloudPrefs,
                                    cloudUpdatedAtMs = remoteSettings.updatedAtMs
                                )
                            } else if (firstSnapshot && (localEditMs > remoteSettings.updatedAtMs || unTimestampedRemoteOverLocal)) {
                                firestoreUserDataRepository.savePreferences(
                                    userId = uid,
                                    prefs = currentPrefs,
                                    displayName = authClient.currentUser()?.displayName,
                                    updatedAtMs = if (localEditMs > 0L) localEditMs else System.currentTimeMillis()
                                )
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

            // 7. Track audio URL status stream (auto-filter unplayable tracks in Firestore)
            launch {
                firestoreUserDataRepository.observeTrackAudioStatuses(uid)
                    .catch { error -> handleStreamFailure(error, "Failed to sync track availability.") }
                    .collect { statusMap ->
                        val mergedUnplayable = userLibraryRepository.applyTrackAudioStatusesFromFirebase(
                            statusMap = statusMap,
                            ownerUid = uid
                        )
                        val flippedPlayable = statusMap.entries
                            .filter { it.value.equals(TrackAudioStatusDoc.STATUS_PLAYABLE, ignoreCase = true) }
                            .mapTo(HashSet()) { it.key }
                        failedVideoIdSet.removeAll(flippedPlayable)
                        failedVideoIdSet.addAll(mergedUnplayable)
                        purgeHiddenTracksFromUiAndQueue()
                    }
            }

            // 8. Global crowdsourced unplayable track health (blocked when >= 3 distinct users report real failures)
            launch {
                firestoreUserDataRepository.observeGlobalBlockedTrackIds(uid)
                    .catch { error -> handleStreamFailure(error, "Failed to sync global track availability.") }
                    .collect { blockedIds ->
                        globalBlockedVideoIds.clear()
                        globalBlockedVideoIds.addAll(blockedIds)
                        purgeHiddenTracksFromUiAndQueue()
                    }
            }
            // 9. Collaborative filtering sync (zero-PII taste vectors)
            launch {
                refreshCollaborativeRecommendations(uid, forcePublish = true)
            }
        }
    }

    private suspend fun flushPlayDuration(videoId: String, deltaMs: Long) {
        if (videoId.isBlank() || deltaMs <= 0L) return
        val updatedEntry = userLibraryRepository.recordPlayDuration(videoId, deltaMs) ?: return
        activeUid()?.let { uid ->
            firestoreUserDataRepository.saveHistoryEntry(uid, updatedEntry)
        }
    }

    private fun refreshCollaborativeRecommendations(uid: String, forcePublish: Boolean = false) {
        val repo = collaborativeTasteRepository ?: return
        if (uid.isBlank()) return
        collaborativeRefreshJob?.cancel()
        collaborativeRefreshJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val baseProfile = withContext(Dispatchers.Default) {
                    UserTasteAnalyzer.buildProfile(
                        libraryState = userLibraryRepository.state.value,
                        selectedLanguages = preferences.value.selectedLanguages,
                        activeTrack = playerState.value.activeTrack
                    )
                }
                val ownVector = CollaborativeFilteringEngine.toVector(uid, baseProfile)
                val shouldPublish = forcePublish || baseProfile.signature != lastCollaborativePublishedSignature
                if (shouldPublish && (ownVector.topArtists.isNotEmpty() || ownVector.topVideoIds.isNotEmpty() || ownVector.likedVideoIds.isNotEmpty())) {
                    repo.publishOwnProfile(ownVector).onSuccess {
                        lastCollaborativePublishedSignature = baseProfile.signature
                    }
                }
                val peers = repo.fetchPeerProfiles(currentUserId = uid, limit = 40L).getOrDefault(emptyList())
                if (peers.isEmpty()) return@launch
                val heardIds = userLibraryRepository.state.value.history.mapTo(HashSet()) { it.track.videoId }
                val collab = withContext(Dispatchers.Default) {
                    CollaborativeFilteringEngine.recommend(
                        target = ownVector,
                        peers = peers,
                        alreadyHeardVideoIds = heardIds,
                        dislikedVideoIds = baseProfile.dislikedVideoIds,
                        dislikedArtists = baseProfile.dislikedArtists
                    )
                }
                if (collab.isNotEmpty) {
                    latestCollaborativeResult = collab
                    val enriched = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                    _uiState.update { it.copy(tasteSummary = enriched.summarySubtitle) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Non-critical recommendation enhancement; ignore transient failures.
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
            statusText = "Saved locally · Cloud sync pending",
            syncError = rootError.localizedMessage ?: fallbackMsg
        )
    }

    private fun stopObservingCloudAccount() {
        cloudSyncJob?.cancel()
        cloudSyncJob = null
        collaborativeRefreshJob?.cancel()
        collaborativeRefreshJob = null
        latestCollaborativeResult = null
        lastCollaborativePublishedSignature = ""
        activeCloudSyncUid = null
    }

    override fun onCleared() {
        flushPendingPlayDuration(useDetachedScope = true)
        playerController.persistPlaybackSession(commitImmediately = true)
        playerController.clearLifecycleCallbacksIfOwner(this)
        listenTogetherSessionManager.onNotice = null
        listenTogetherSessionManager.onErrorNotice = null
        listenTogetherSessionManager.onSignedIn = null
        listenTogetherSessionManager.onAuthError = null
        listenTogetherSessionManager.onAuthLoading = null
        super.onCleared()
        authStateUnsubscribe?.invoke()
        authStateUnsubscribe = null
        stopObservingCloudAccount()
    }

    // -------------------------------------------------------------------------
    // Navigation
    // -------------------------------------------------------------------------
    /**
     * Controls whether starting a track automatically expands the full player.
     * In landscape mode SdMusicApp sets this to false so tracks start in the MiniPlayer
     * and the right-docked player opens only when the user taps the MiniPlayer (or notification).
     */
    @Volatile
    var autoOpenPlayerOnPlay: Boolean = true

    /**
     * When true (landscape docked side-pane mode), switching tabs or opening destinations
     * keeps NowPlaying in the nav stack so the right-docked player stays open until closed.
     */
    @Volatile
    var preserveNowPlayingInStack: Boolean = false

    fun openNowPlaying() {
        if (playerState.value.activeTrack == null) return
        _uiState.update { st ->
            if (st.navStack.lastOrNull() == MusicScreen.NowPlaying) return@update st
            val withoutPlayer = st.navStack.filterNot { it is MusicScreen.NowPlaying }
            st.copy(
                navStack = withoutPlayer + MusicScreen.NowPlaying,
                showSuggestions = false
            )
        }
    }

    fun openSettings() {
        pushScreen(MusicScreen.Settings)
    }

    fun openListenTogether() {
        listenTogetherSessionManager.clearError()
        pushScreen(MusicScreen.ListenTogether)
    }

    fun closeNowPlaying() {
        _uiState.update { st ->
            if (st.navStack.none { it is MusicScreen.NowPlaying }) return@update st
            val remaining = st.navStack.filterNot { it is MusicScreen.NowPlaying }
                .ifEmpty { listOf(MusicScreen.Home) }
            st.copy(navStack = remaining)
        }
    }

    // -------------------------------------------------------------------------
    // YouTube / YouTube Music Library (Official OAuth youtube.readonly)
    // -------------------------------------------------------------------------
    fun connectYouTubeLibrary(
        context: Context,
        onResolutionRequired: (IntentSender) -> Unit
    ) {
        viewModelScope.launch(vmErrorHandler) {
            _youTubeLibraryState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val outcome = youTubeLibraryRepository.authorizeYouTubeReadOnly(context)) {
                is YouTubeAuthOutcome.Authorized -> {
                    ytAccessToken = outcome.accessToken
                    loadYouTubeLibraryWithToken(outcome.accessToken)
                }
                is YouTubeAuthOutcome.NeedsResolution -> {
                    _youTubeLibraryState.update { it.copy(isLoading = false) }
                    onResolutionRequired(outcome.intentSender)
                }
                is YouTubeAuthOutcome.Failed -> {
                    _youTubeLibraryState.update {
                        it.copy(isLoading = false, errorMessage = outcome.message)
                    }
                }
            }
        }
    }

    fun handleYouTubeAuthResult(context: Context, intent: Intent?) {
        val token = youTubeLibraryRepository.extractAccessTokenFromIntent(context, intent)
        if (token.isNullOrBlank()) {
            _youTubeLibraryState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = "YouTube access was not granted."
                )
            }
            return
        }
        ytAccessToken = token
        viewModelScope.launch(vmErrorHandler) {
            loadYouTubeLibraryWithToken(token)
        }
    }

    fun refreshYouTubeLibrary() {
        val token = ytAccessToken
        if (token.isNullOrBlank()) {
            _youTubeLibraryState.update {
                it.copy(
                    isConnected = false,
                    isLoading = false,
                    errorMessage = "Please connect your Google account to refresh YouTube Music."
                )
            }
            return
        }
        viewModelScope.launch(vmErrorHandler) {
            loadYouTubeLibraryWithToken(token)
        }
    }

    private suspend fun loadYouTubeLibraryWithToken(token: String) {
        _youTubeLibraryState.update { it.copy(isLoading = true, errorMessage = null) }
        try {
            val playlists = youTubeLibraryRepository.fetchMyPlaylists(token)
            val liked = youTubeLibraryRepository.fetchLikedTracks(token)
            _youTubeLibraryState.update {
                it.copy(
                    isConnected = true,
                    isLoading = false,
                    playlists = playlists,
                    likedTracks = liked,
                    errorMessage = null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: YouTubeApiException) {
            if (e.statusCode == 401) {
                ytAccessToken = null
                _youTubeLibraryState.update {
                    YouTubeLibraryUiState(errorMessage = e.message)
                }
            } else {
                _youTubeLibraryState.update {
                    it.copy(isConnected = true, isLoading = false, errorMessage = e.message)
                }
            }
        } catch (e: Exception) {
            _youTubeLibraryState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = e.localizedMessage ?: "Failed to load YouTube library."
                )
            }
        }
    }

    fun openYouTubePlaylist(playlist: YouTubePlaylistSummary) {
        val token = ytAccessToken
        if (token.isNullOrBlank()) {
            _youTubeLibraryState.update {
                it.copy(isConnected = false, errorMessage = "Please reconnect YouTube to open this playlist.")
            }
            return
        }
        _youTubeLibraryState.update {
            it.copy(
                selectedPlaylist = playlist,
                selectedPlaylistTracks = emptyList(),
                isLoadingTracks = true,
                errorMessage = null
            )
        }
        viewModelScope.launch(vmErrorHandler) {
            try {
                val tracks = youTubeLibraryRepository.fetchPlaylistTracks(token, playlist.id)
                _youTubeLibraryState.update { cur ->
                    if (cur.selectedPlaylist?.id != playlist.id) cur
                    else cur.copy(
                        selectedPlaylistTracks = tracks,
                        isLoadingTracks = false,
                        errorMessage = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: YouTubeApiException) {
                if (e.statusCode == 401) {
                    ytAccessToken = null
                    _youTubeLibraryState.value = YouTubeLibraryUiState(errorMessage = e.message)
                } else {
                    _youTubeLibraryState.update {
                        it.copy(isLoadingTracks = false, errorMessage = e.message)
                    }
                }
            } catch (e: Exception) {
                _youTubeLibraryState.update {
                    it.copy(
                        isLoadingTracks = false,
                        errorMessage = e.localizedMessage ?: "Failed to load playlist tracks."
                    )
                }
            }
        }
    }

    fun closeYouTubePlaylist() {
        _youTubeLibraryState.update {
            it.copy(selectedPlaylist = null, selectedPlaylistTracks = emptyList(), isLoadingTracks = false)
        }
    }

    fun disconnectYouTubeLibrary() {
        ytAccessToken = null
        _youTubeLibraryState.value = YouTubeLibraryUiState()
    }

    // -------------------------------------------------------------------------
    // Gaana Browser & Stream Diagnostics (Settings -> Gaana)
    // -------------------------------------------------------------------------
    fun openGaana() {
        pushScreen(MusicScreen.Gaana)
        if (!_gaanaState.value.hasLoadedOnce) {
            refreshGaanaHealthAndTracks(_gaanaState.value.selectedLanguage)
        }
    }

    fun updateGaanaSearchQuery(query: String) {
        val previousSubmitted = _gaanaState.value.submittedQuery
        _gaanaState.update { it.copy(searchQuery = query) }
        gaanaSearchDebounceJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            if (previousSubmitted.isNotEmpty()) {
                gaanaSearchDebounceJob = viewModelScope.launch(vmErrorHandler) {
                    delay(250L)
                    refreshGaanaHealthAndTracks(_gaanaState.value.selectedLanguage)
                }
            }
            return
        }
        if (trimmed == previousSubmitted) return
        gaanaSearchDebounceJob = viewModelScope.launch(vmErrorHandler) {
            delay(400L)
            submitGaanaSearch(query)
        }
    }

    fun selectGaanaLanguage(language: String) {
        gaanaSearchDebounceJob?.cancel()
        val safeLang = language.trim().lowercase().ifBlank { "hindi" }
        _gaanaState.update { it.copy(selectedLanguage = safeLang, searchQuery = "", submittedQuery = "") }
        refreshGaanaHealthAndTracks(safeLang)
    }

    private fun gaanaFallbackBrowseQuery(language: String, queryIndex: Int): String {
        val lang = language.trim().lowercase().ifBlank { "hindi" }
        val templates = listOf(
            "latest $lang songs",
            "trending $lang songs",
            "hit $lang songs",
            "best $lang songs",
            "romantic $lang songs",
            "$lang superhits",
            "new $lang hits"
        )
        return templates[queryIndex.mod(templates.size)]
    }

    private fun gaanaTrackDedupKey(track: MusicApiClient.GaanaSongMatch): String {
        val id = track.trackId.trim()
        if (id.isNotEmpty()) return "id:$id"
        val key = track.seokey.trim()
        if (key.isNotEmpty()) return "key:$key"
        return "t:${track.title.trim().lowercase()}|${track.artists.trim().lowercase()}"
    }

    fun refreshGaanaHealthAndTracks(language: String = _gaanaState.value.selectedLanguage) {
        val safeLang = language.trim().lowercase().ifBlank { "hindi" }
        gaanaLoadJob?.cancel()
        gaanaLoadMoreJob?.cancel()
        gaanaLoadJob = viewModelScope.launch(vmErrorHandler) {
            _gaanaState.update {
                it.copy(
                    isLoading = true,
                    isLoadingMore = false,
                    hasMore = true,
                    usingFallbackFeed = false,
                    nextGaanaPage = 1,
                    nextFallbackPage = 2,
                    fallbackQueryIndex = 0,
                    selectedLanguage = safeLang,
                    submittedQuery = "",
                    statusMessage = "Connecting to ${it.apiBaseUrl}…"
                )
            }
            val healthDeferred = async(Dispatchers.IO) { repository.checkGaanaHealth() }
            val tracksDeferred = async(Dispatchers.IO) { repository.getGaanaNewReleaseTracks(safeLang, page = 0) }
            val health = healthDeferred.await()
            val gaanaTracks = tracksDeferred.await().distinctBy(::gaanaTrackDedupKey)
            if (gaanaTracks.isNotEmpty()) {
                _gaanaState.update {
                    it.copy(
                        isLoading = false,
                        hasLoadedOnce = true,
                        healthOk = health.ok,
                        healthMessage = health.message,
                        tracks = gaanaTracks,
                        usingFallbackFeed = false,
                        nextGaanaPage = 1,
                        nextFallbackPage = 1,
                        fallbackQueryIndex = 0,
                        hasMore = true,
                        sourceLabel = "/api/new-releases?language=$safeLang&page=0",
                        statusMessage = "Loaded ${gaanaTracks.size} live ${safeLang.replaceFirstChar(Char::uppercase)} tracks from Gaana API"
                    )
                }
            } else {
                val query = gaanaFallbackBrowseQuery(safeLang, 0)
                val fallbackTracks = withContext(Dispatchers.IO) {
                    repository.searchPlayableFallbackTracks(query, limit = 20, page = 1)
                }.distinctBy(::gaanaTrackDedupKey)
                _gaanaState.update {
                    it.copy(
                        isLoading = false,
                        hasLoadedOnce = true,
                        healthOk = health.ok,
                        healthMessage = health.message,
                        tracks = fallbackTracks,
                        usingFallbackFeed = true,
                        nextGaanaPage = 1,
                        nextFallbackPage = 2,
                        fallbackQueryIndex = 0,
                        hasMore = fallbackTracks.isNotEmpty(),
                        sourceLabel = if (fallbackTracks.isNotEmpty()) {
                            "Fallback: JioSaavn (aac.saavncdn.com)"
                        } else {
                            "/api/new-releases?language=$safeLang&page=0"
                        },
                        statusMessage = if (fallbackTracks.isNotEmpty()) {
                            "Gaana /api/new-releases blocked by WAF — showing ${fallbackTracks.size} playable ${safeLang.replaceFirstChar(Char::uppercase)} songs via JioSaavn fallback"
                        } else {
                            "Gaana /api/new-releases returned no tracks and fallback is unavailable"
                        }
                    )
                }
            }
        }
    }

    fun submitGaanaSearch(rawQuery: String = _gaanaState.value.searchQuery) {
        gaanaSearchDebounceJob?.cancel()
        val clean = rawQuery.trim()
        if (clean.isEmpty()) {
            refreshGaanaHealthAndTracks(_gaanaState.value.selectedLanguage)
            return
        }
        gaanaLoadJob?.cancel()
        gaanaLoadMoreJob?.cancel()
        gaanaLoadJob = viewModelScope.launch(vmErrorHandler) {
            _gaanaState.update {
                it.copy(
                    isLoading = true,
                    isLoadingMore = false,
                    hasMore = true,
                    usingFallbackFeed = false,
                    nextGaanaPage = 1,
                    nextFallbackPage = 2,
                    fallbackQueryIndex = 0,
                    searchQuery = rawQuery,
                    submittedQuery = clean,
                    statusMessage = "Searching '$clean' via /api/search…"
                )
            }
            val result = withContext(Dispatchers.IO) {
                repository.searchGaanaSongsDetailed(clean, limit = 20)
            }
            val gaanaTracks = result.tracks.distinctBy(::gaanaTrackDedupKey)
            if (gaanaTracks.isNotEmpty()) {
                _gaanaState.update {
                    it.copy(
                        isLoading = false,
                        hasLoadedOnce = true,
                        tracks = gaanaTracks,
                        usingFallbackFeed = false,
                        nextFallbackPage = 1,
                        hasMore = true,
                        sourceLabel = "/api/search?q=$clean",
                        statusMessage = "Found ${gaanaTracks.size} song(s) for '$clean'"
                    )
                }
            } else {
                val fallbackTracks = withContext(Dispatchers.IO) {
                    repository.searchPlayableFallbackTracks(clean, limit = 20, page = 1)
                }.distinctBy(::gaanaTrackDedupKey)
                val gaanaErr = result.errorMessage ?: "No matching songs returned by Gaana API"
                _gaanaState.update {
                    it.copy(
                        isLoading = false,
                        hasLoadedOnce = true,
                        tracks = fallbackTracks,
                        usingFallbackFeed = true,
                        nextFallbackPage = 2,
                        hasMore = fallbackTracks.isNotEmpty(),
                        sourceLabel = if (fallbackTracks.isNotEmpty()) {
                            "Fallback: JioSaavn (aac.saavncdn.com)"
                        } else {
                            "/api/search?q=$clean"
                        },
                        statusMessage = if (fallbackTracks.isNotEmpty()) {
                            "$gaanaErr — showing ${fallbackTracks.size} playable song(s) via JioSaavn fallback"
                        } else {
                            gaanaErr
                        }
                    )
                }
            }
        }
    }

    fun loadMoreGaanaTracks() {
        val snap = _gaanaState.value
        if (snap.isLoading || snap.isLoadingMore || !snap.hasMore || snap.tracks.isEmpty()) return
        gaanaLoadMoreJob = viewModelScope.launch(vmErrorHandler) {
            _gaanaState.update { it.copy(isLoadingMore = true) }
            val existingKeys = snap.tracks.mapTo(HashSet(), ::gaanaTrackDedupKey)

            // 1) Browse mode on Gaana API first: request next page of /api/new-releases
            if (!snap.usingFallbackFeed && snap.submittedQuery.isBlank()) {
                val nextPage = snap.nextGaanaPage
                val fetched = withContext(Dispatchers.IO) {
                    repository.getGaanaNewReleaseTracks(snap.selectedLanguage, page = nextPage)
                }
                val newTracks = fetched.filter { existingKeys.add(gaanaTrackDedupKey(it)) }
                if (newTracks.isNotEmpty()) {
                    _gaanaState.update {
                        it.copy(
                            isLoadingMore = false,
                            tracks = it.tracks + newTracks,
                            nextGaanaPage = nextPage + 1,
                            hasMore = true,
                            sourceLabel = "/api/new-releases?language=${snap.selectedLanguage}&page=$nextPage"
                        )
                    }
                    return@launch
                }
            }

            // 2) Seamless unlimited pagination via JioSaavn fallback
            val isSearchMode = snap.submittedQuery.isNotBlank()
            var qIdx = snap.fallbackQueryIndex
            var fbPage = snap.nextFallbackPage.coerceAtLeast(1)
            val appended = mutableListOf<MusicApiClient.GaanaSongMatch>()
            var attempts = 0
            while (appended.isEmpty() && attempts < (if (isSearchMode) 2 else 3)) {
                val query = if (isSearchMode) {
                    snap.submittedQuery
                } else {
                    gaanaFallbackBrowseQuery(snap.selectedLanguage, qIdx)
                }
                val batch = withContext(Dispatchers.IO) {
                    repository.searchPlayableFallbackTracks(query, limit = 20, page = fbPage)
                }
                val unique = batch.filter { existingKeys.add(gaanaTrackDedupKey(it)) }
                if (unique.isNotEmpty()) {
                    appended.addAll(unique)
                    fbPage += 1
                    break
                } else if (isSearchMode) {
                    if (batch.isEmpty()) break
                    fbPage += 1
                } else {
                    qIdx += 1
                    fbPage = 1
                }
                attempts += 1
            }

            _gaanaState.update {
                val updatedTracks = if (appended.isNotEmpty()) it.tracks + appended else it.tracks
                val moreAvailable = appended.isNotEmpty() || (!isSearchMode && qIdx < 14)
                it.copy(
                    isLoadingMore = false,
                    usingFallbackFeed = true,
                    tracks = updatedTracks,
                    nextFallbackPage = fbPage,
                    fallbackQueryIndex = qIdx,
                    hasMore = moreAvailable,
                    sourceLabel = if (appended.isNotEmpty()) {
                        "Fallback: JioSaavn (aac.saavncdn.com)"
                    } else {
                        it.sourceLabel
                    }
                )
            }
        }
    }

    private fun startDirectStreamPlayback(
        match: MusicApiClient.GaanaSongMatch,
        rawIdForQueue: String,
        streamResponse: MusicStreamResponse,
        gaanaErrorNote: String? = null
    ) {
        val cleanId = rawIdForQueue.trim()
        val queueVideoId = when {
            MusicApiClient.isValidVideoId(cleanId) -> cleanId
            cleanId.isNotEmpty() && ("gn_$cleanId").let(MusicApiClient::isValidVideoId) -> "gn_$cleanId"
            else -> "gn_${cleanId.padStart(5, '0')}".take(16)
        }
        val finalResponse = streamResponse.copy(
            videoId = queueVideoId,
            title = match.title,
            artist = match.artists.ifBlank { streamResponse.artist.ifBlank { "Music" } },
            durationSeconds = match.durationSeconds ?: streamResponse.durationSeconds,
            thumbnail = match.artworkUrl.ifBlank { streamResponse.thumbnail }
        )
        repository.cacheResolvedStream(queueVideoId, finalResponse)
        val queueTrack = QueueTrack(
            videoId = queueVideoId,
            title = finalResponse.title,
            artist = finalResponse.artist,
            durationSeconds = finalResponse.durationSeconds,
            thumbnail = finalResponse.thumbnail
        )
        val firstOpt = finalResponse.streams.firstOrNull() ?: run {
            _gaanaState.update {
                it.copy(
                    isResolvingStream = false,
                    lastError = gaanaErrorNote ?: "No playable stream available"
                )
            }
            return
        }
        _gaanaState.update {
            it.copy(
                isResolvingStream = false,
                lastResolvedTrackId = match.trackId.ifBlank { null },
                lastResolvedSeokey = match.seokey.ifBlank { null },
                lastStreamUrl = firstOpt.url,
                lastStreamMime = firstOpt.mimeType,
                lastError = gaanaErrorNote,
                lastFailedMatch = null
            )
        }
        playTracksQueue(listOf(queueTrack), 0, openPlayer = true)
    }

    fun playGaanaTrack(match: MusicApiClient.GaanaSongMatch) {
        gaanaStreamJob?.cancel()
        gaanaStreamJob = viewModelScope.launch(vmErrorHandler) {
            _gaanaState.update {
                it.copy(
                    isResolvingStream = true,
                    lastTrackTitle = match.title,
                    lastResolvedTrackId = match.trackId.ifBlank { null },
                    lastResolvedSeokey = match.seokey.ifBlank { null },
                    lastStreamUrl = null,
                    lastStreamMime = null,
                    lastError = null,
                    lastFailedMatch = null
                )
            }
            // Fallback catalog tracks (sv_*) already come from JioSaavn: resolve directly via aac.saavncdn.com / Audius
            if (match.trackId.startsWith("sv_")) {
                val direct = withContext(Dispatchers.IO) {
                    repository.resolveDirectPlayableFallback(
                        title = match.title,
                        artist = match.artists,
                        durationSeconds = match.durationSeconds,
                        thumbnail = match.artworkUrl
                    )
                }
                if (direct != null) {
                    startDirectStreamPlayback(
                        match = match,
                        rawIdForQueue = match.trackId,
                        streamResponse = direct,
                        gaanaErrorNote = null
                    )
                    showNotice("Playing via ${direct.source.name}")
                } else {
                    playGaanaTrackViaFallback(match)
                }
                return@launch
            }

            val check = withContext(Dispatchers.IO) {
                repository.resolveGaanaTrackForPlayback(match, preferredQuality = "high")
            }
            val firstOption = check.options.firstOrNull()
            if (firstOption != null) {
                val cleanTrackId = check.trackId
                val queueVideoId = when {
                    cleanTrackId.isNotEmpty() && ("gn_$cleanTrackId").let(MusicApiClient::isValidVideoId) -> "gn_$cleanTrackId"
                    MusicApiClient.isValidVideoId(cleanTrackId) -> cleanTrackId
                    else -> "gn_${cleanTrackId.padStart(5, '0')}".take(16)
                }
                val streamResponse = MusicStreamResponse(
                    videoId = queueVideoId,
                    title = match.title,
                    artist = match.artists.ifBlank { "Gaana" },
                    durationSeconds = match.durationSeconds,
                    thumbnail = match.artworkUrl,
                    bestAudioUrl = firstOption.url,
                    source = StreamSourceType.GAANA,
                    isFullTrack = true,
                    streams = check.options
                )
                startDirectStreamPlayback(
                    match = match.copy(trackId = check.trackId.ifBlank { match.trackId }),
                    rawIdForQueue = queueVideoId,
                    streamResponse = streamResponse,
                    gaanaErrorNote = null
                )
            } else {
                val gaanaErr = check.errorMessage ?: "Failed to get stream URL"
                val directFallback = withContext(Dispatchers.IO) {
                    repository.resolveDirectPlayableFallback(
                        title = match.title,
                        artist = match.artists,
                        durationSeconds = match.durationSeconds,
                        thumbnail = match.artworkUrl
                    )
                }
                if (directFallback != null) {
                    val queueId = check.trackId.takeIf { it.isNotBlank() }?.let { "gn_$it" } ?: "sv_${match.seokey}"
                    startDirectStreamPlayback(
                        match = match.copy(trackId = check.trackId.ifBlank { match.trackId }),
                        rawIdForQueue = queueId,
                        streamResponse = directFallback,
                        gaanaErrorNote = "Gaana failed ($gaanaErr) — playing via ${directFallback.source.name} fallback"
                    )
                    showNotice("Playing via ${directFallback.source.name}")
                } else {
                    _gaanaState.update {
                        it.copy(
                            isResolvingStream = false,
                            lastResolvedTrackId = check.trackId.ifBlank { null },
                            lastResolvedSeokey = check.seokey.ifBlank { null },
                            lastStreamUrl = null,
                            lastStreamMime = null,
                            lastError = gaanaErr,
                            lastFailedMatch = match
                        )
                    }
                }
            }
        }
    }

    fun playGaanaTrackViaFallback(match: MusicApiClient.GaanaSongMatch) {
        gaanaStreamJob?.cancel()
        gaanaStreamJob = viewModelScope.launch(vmErrorHandler) {
            _gaanaState.update { it.copy(isFallbackSearching = true, isResolvingStream = false) }
            val directFallback = withContext(Dispatchers.IO) {
                repository.resolveDirectPlayableFallback(
                    title = match.title,
                    artist = match.artists,
                    durationSeconds = match.durationSeconds,
                    thumbnail = match.artworkUrl
                )
            }
            if (directFallback != null) {
                _gaanaState.update { it.copy(isFallbackSearching = false) }
                startDirectStreamPlayback(
                    match = match,
                    rawIdForQueue = match.trackId.ifBlank { "sv_fallback" },
                    streamResponse = directFallback,
                    gaanaErrorNote = "Playing via ${directFallback.source.name} fallback"
                )
                showNotice("Playing alternative")
                return@launch
            }
            val query = listOf(match.title, match.artists).filter { it.isNotBlank() }.joinToString(" ")
            val found: MusicSearchItem? = withContext(Dispatchers.IO) {
                runCatching {
                    repository.search(
                        query = query,
                        source = preferences.value.searchSource,
                        filter = "songs"
                    ).results.firstOrNull { !it.videoId.isNullOrBlank() }
                }.getOrNull() ?: runCatching {
                    repository.search(
                        query = query,
                        source = MusicSearchSource.YOUTUBE,
                        filter = ""
                    ).results.firstOrNull { !it.videoId.isNullOrBlank() }
                }.getOrNull()
            }
            _gaanaState.update { it.copy(isFallbackSearching = false) }
            val track = found?.toQueueTrack()
            if (track != null) {
                playTracksQueue(listOf(track), 0, openPlayer = true)
                showNotice("Playing alternative")
            } else {
                _gaanaState.update {
                    it.copy(
                        lastError = "All sources (Gaana, JioSaavn, Audius, YouTube) failed for \"${match.title}\".",
                        lastFailedMatch = match
                    )
                }
                showErrorNotice("Track unavailable")
            }
        }
    }

    // -------------------------------------------------------------------------
    // Listen Together (App-Scoped Service-Backed Real-Time Room Sync)
    // -------------------------------------------------------------------------
    fun updateListenTogetherDisplayName(raw: String) {
        listenTogetherSessionManager.updateDisplayName(raw)
    }

    fun updateListenTogetherJoinCode(raw: String) {
        listenTogetherSessionManager.updateJoinCode(raw)
    }

    fun clearListenTogetherMessages() {
        listenTogetherSessionManager.clearMessages()
    }

    fun setQrScannerOpen(open: Boolean) {
        listenTogetherSessionManager.setQrScannerOpen(open)
    }

    fun onQrCodeScanned(rawPayload: String) {
        listenTogetherSessionManager.onQrCodeScanned(rawPayload)
    }

    fun connectListenTogetherAccount(activityContext: Context) {
        listenTogetherSessionManager.connectAccount(activityContext)
    }

    fun createListenTogetherRoom(activityContext: Context) {
        listenTogetherSessionManager.createRoom(activityContext)
    }

    fun joinListenTogetherRoom(activityContext: Context) {
        listenTogetherSessionManager.joinRoom(activityContext)
    }

    fun leaveListenTogetherRoom(showToast: Boolean = true) {
        listenTogetherSessionManager.leaveRoom(showToast = showToast)
    }

    fun resyncListenTogetherGuest() {
        listenTogetherSessionManager.resyncGuest()
    }

    fun pauseListenTogetherGuestSync() {
        listenTogetherSessionManager.pauseGuestSync()
    }

    fun resumeListenTogetherGuestSync() {
        listenTogetherSessionManager.resumeGuestSync()
    }

    fun removeListenTogetherParticipant(uid: String, displayName: String) {
        listenTogetherSessionManager.removeParticipant(uid, displayName)
    }

    fun transferListenTogetherHost(uid: String, displayName: String) {
        listenTogetherSessionManager.transferHost(uid, displayName)
    }

    fun handleDeepLink(rawUri: String?) {
        val link = com.sdmusic.app.data.deeplink.DeepLinkParser.parse(rawUri) ?: return
        when (link) {
            is com.sdmusic.app.data.deeplink.SdMusicDeepLink.Track -> {
                val track = QueueTrack(
                    videoId = link.videoId,
                    title = link.titleHint?.takeIf { it.isNotBlank() } ?: "Shared Track",
                    artist = link.artistHint?.takeIf { it.isNotBlank() } ?: "SD Music"
                )
                playTracksQueue(
                    tracks = listOf(track),
                    startIndex = 0,
                    openPlayer = true,
                    parentTitle = "Shared Link"
                )
            }
            is com.sdmusic.app.data.deeplink.SdMusicDeepLink.ListenTogether -> {
                listenTogetherSessionManager.onQrCodeScanned(link.roomCode)
                openListenTogether()
            }
            is com.sdmusic.app.data.deeplink.SdMusicDeepLink.Album -> {
                openAlbum(link.browseId, link.titleHint)
            }
            is com.sdmusic.app.data.deeplink.SdMusicDeepLink.Artist -> {
                openArtist(link.browseId, link.nameHint)
            }
            is com.sdmusic.app.data.deeplink.SdMusicDeepLink.Playlist -> {
                val localPlaylist = libraryState.value.playlists.firstOrNull { it.id == link.playlistId }
                if (localPlaylist != null && localPlaylist.tracks.isNotEmpty()) {
                    playTracksQueue(
                        tracks = localPlaylist.tracks,
                        startIndex = 0,
                        openPlayer = true,
                        parentId = ActiveSourceKeys.userPlaylist(localPlaylist.id),
                        parentTitle = localPlaylist.name
                    )
                } else {
                    pushScreen(MusicScreen.Library)
                    if (!link.titleHint.isNullOrBlank()) {
                        showNotice("Playlist opened")
                    }
                }
            }
        }
    }

    fun runPlaybackControlOrWarn(actionLabel: String, action: () -> Unit): Boolean {
        return listenTogetherSessionManager.requestGuestControlledAction(actionLabel, action)
    }

    fun confirmPendingGuestControlAndLeave() {
        listenTogetherSessionManager.confirmPendingGuestControlAndLeave()
    }

    fun dismissPendingGuestControl() {
        listenTogetherSessionManager.dismissPendingGuestControl()
    }

    internal fun onConnectivityChanged(online: Boolean) {
        _uiState.update { state ->
            val nextPrompt = resolveConnectivityPrompt(
                isOfflineMode = state.isOffline,
                isNetworkOnline = online
            )
            if (nextPrompt == state.pendingConnectivityPrompt) {
                state
            } else {
                state.copy(pendingConnectivityPrompt = nextPrompt)
            }
        }
        if (online) {
            listenTogetherSessionManager.ensureAttachedAndRestoreIfSignedIn()
            checkForAppUpdateOnHome()
        }
    }

    fun dismissConnectivityPrompt() {
        _uiState.update { state ->
            if (state.pendingConnectivityPrompt == null) {
                state
            } else {
                state.copy(pendingConnectivityPrompt = null)
            }
        }
    }

    fun confirmConnectivityPrompt() {
        val mode = _uiState.value.pendingConnectivityPrompt ?: return
        when (mode) {
            ConnectivityPromptMode.CONTINUE_OFFLINE -> {
                _uiState.update {
                    it.copy(
                        isOffline = true,
                        pendingConnectivityPrompt = null
                    )
                }
                refreshDeviceAudioTracks()
            }
            ConnectivityPromptMode.CONTINUE_ONLINE -> {
                _uiState.update {
                    it.copy(
                        isOffline = false,
                        pendingConnectivityPrompt = null
                    )
                }
                listenTogetherSessionManager.ensureAttachedAndRestoreIfSignedIn()
                val st = _uiState.value
                if ((st.recError != null || st.songMixes.isEmpty()) && !st.recLoadingInitial) {
                    loadInitialDiscovery(bypassCache = true)
                }
                if (st.submittedQuery.isNotBlank() && st.searchError != null && st.searchResults.isEmpty()) {
                    executeSearch(st.submittedQuery, bypassCache = true)
                }
            }
        }
    }

    fun onAppEnteredBackground() {
        playerController.setAppForegroundState(false)
        appUpdateManager.setAppForegroundState(false)
        // Keep Listen Together connected continuously until the user taps Leave or End room.
    }

    fun onAppEnteredForeground() {
        playerController.setAppForegroundState(true)
        appUpdateManager.setAppForegroundState(true)
        listenTogetherSessionManager.ensureAttachedAndRestoreIfSignedIn()
        if (initialConnectivitySynced) {
            viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
                networkMonitor.refreshCurrentConnectivity()
            }
        }
    }

    private fun effectiveHiddenIds(): Set<String> {
        if (failedVideoIdSet.isEmpty() && sessionInvalidPrecheckIds.isEmpty() && globalBlockedVideoIds.isEmpty()) {
            return emptySet()
        }
        val combined = HashSet<String>(
            failedVideoIdSet.size + sessionInvalidPrecheckIds.size + globalBlockedVideoIds.size
        ).apply {
            addAll(failedVideoIdSet)
            addAll(sessionInvalidPrecheckIds)
            addAll(globalBlockedVideoIds)
        }
        val offlineIds = userLibraryRepository.state.value.offlineIds
        return if (offlineIds.isEmpty()) {
            combined
        } else {
            combined.filterTo(HashSet()) { it !in offlineIds }
        }
    }

    private fun combinedPersistentHiddenIds(): Set<String> =
        if (globalBlockedVideoIds.isEmpty()) failedVideoIdSet.toSet()
        else HashSet<String>(failedVideoIdSet.size + globalBlockedVideoIds.size).apply {
            addAll(failedVideoIdSet)
            addAll(globalBlockedVideoIds)
        }

    /**
     * Silently verifies top Home / Search tracks across all configured audio sources
     * (Worker, Direct YouTube, JioSaavn, Audius, Gaana) using bounded concurrency.
     * - VALID: keeps track visible & leaves resolved streams warm in cache for instant play.
     * - INVALID: hides track for the current session without permanently poisoning disk/cloud.
     * - NETWORK_ERROR / timeout: leaves track visible so transient errors never empty feeds.
     */
    private fun schedulePlayabilityPrecheck(
        isHome: Boolean,
        candidates: List<MusicSearchItem>
    ) {
        if (!networkMonitor.checkCurrentConnectivity()) return
        val offlineIds = userLibraryRepository.state.value.offlineIds
        val maxItems = if (isHome) 12 else 10
        val toCheck = candidates
            .asSequence()
            .filter { item ->
                val vid = item.videoId
                !vid.isNullOrBlank() &&
                    (item.type == MusicItemType.SONG || item.type == MusicItemType.VIDEO) &&
                    vid !in failedVideoIdSet &&
                    vid !in offlineIds &&
                    !sessionPrecheckPlayabilityCache.containsKey(vid)
            }
            .distinctBy { it.videoId }
            .take(maxItems)
            .toList()
        if (toCheck.isEmpty()) return

        if (isHome) {
            homePrecheckJob?.cancel()
        } else {
            searchPrecheckJob?.cancel()
        }
        val semaphore = Semaphore(3)
        val job = viewModelScope.launch(Dispatchers.IO) {
            try {
                var removedAny = false
                coroutineScope {
                    toCheck.map { item ->
                        async {
                            val vid = item.videoId ?: return@async
                            semaphore.withPermit {
                                if (!networkMonitor.checkCurrentConnectivity()) return@withPermit
                                val artistHint = item.artists.displayNames(item.subtitle)
                                val result = try {
                                    withTimeoutOrNull(4_500L) {
                                        repository.verifyTrackUrl(
                                            videoId = vid,
                                            hintTitle = item.title,
                                            hintArtist = artistHint
                                        )
                                    } ?: TrackUrlVerificationResult.NETWORK_ERROR
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    TrackUrlVerificationResult.NETWORK_ERROR
                                }
                                when (result) {
                                    TrackUrlVerificationResult.VALID -> {
                                        sessionPrecheckPlayabilityCache[vid] = true
                                    }
                                    TrackUrlVerificationResult.INVALID -> {
                                        sessionPrecheckPlayabilityCache[vid] = false
                                        if (sessionInvalidPrecheckIds.add(vid)) {
                                            removedAny = true
                                        }
                                        val uid = activeUid()
                                        if (uid != null && networkMonitor.checkCurrentConnectivity() && sessionReportedGlobalIds.add(vid)) {
                                            firestoreUserDataRepository.recordGlobalUnplayableVote(
                                                userId = uid,
                                                videoId = vid,
                                                title = item.title,
                                                artist = artistHint,
                                                errorCode = GlobalTrackHealthDoc.ERROR_UNAVAILABLE,
                                                reason = "All audio sources returned not found (404)."
                                            )
                                        }
                                    }
                                    TrackUrlVerificationResult.NETWORK_ERROR -> Unit
                                }
                            }
                        }
                    }.forEach { it.await() }
                }
                if (removedAny) {
                    withContext(Dispatchers.Main.immediate) {
                        purgeHiddenTracksFromUiAndQueue()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Background pre-check must never disrupt visible feeds
            }
        }
        if (isHome) {
            homePrecheckJob = job
        } else {
            searchPrecheckJob = job
        }
    }

    private fun isTrackHidden(videoId: String?): Boolean {
        if (videoId.isNullOrBlank()) return false
        return (videoId in failedVideoIdSet || videoId in globalBlockedVideoIds) &&
            videoId !in userLibraryRepository.state.value.offlineIds
    }

    private suspend fun verifyTrackPlayableInDatabase(videoId: String): Boolean {
        if (videoId.isBlank()) return false
        if (isTrackHidden(videoId)) return false
        val uid = activeUid() ?: return true
        if (!networkMonitor.checkCurrentConnectivity()) return true
        val status = withTimeoutOrNull(1_500L) {
            firestoreUserDataRepository.checkTrackAudioStatus(uid, videoId).getOrNull()
        }
        if (status == TrackAudioStatusDoc.STATUS_UNPLAYABLE) {
            failedVideoIdSet.add(videoId)
            userLibraryRepository.markTrackUnplayableLocal(videoId)
            purgeHiddenTracksFromUiAndQueue()
            return false
        }
        if (status == TrackAudioStatusDoc.STATUS_PLAYABLE && videoId in failedVideoIdSet) {
            failedVideoIdSet.remove(videoId)
            userLibraryRepository.markTrackPlayableLocal(videoId)
            _uiState.update { it.copy(failedVideoIds = combinedPersistentHiddenIds()) }
        }
        return true
    }

    private fun purgeHiddenTracksFromUiAndQueue() {
        val hiddenIds = effectiveHiddenIds()
        if (searchOverflowBuffer.isNotEmpty() && hiddenIds.isNotEmpty()) {
            searchOverflowBuffer = searchOverflowBuffer.filter { it.videoId == null || it.videoId !in hiddenIds }
        }

        _uiState.update { st ->
            if (hiddenIds.isEmpty()) {
                return@update st.copy(failedVideoIds = combinedPersistentHiddenIds())
            }
            val nextMixes = st.songMixes.filter { it.videoId == null || it.videoId !in hiddenIds }
            val nextSections = st.homeSections.map { shelf ->
                shelf.copy(items = shelf.items.filter { it.videoId == null || it.videoId !in hiddenIds })
            }.filter { it.items.isNotEmpty() }
            val nextBatches = st.recBatches.map { batch ->
                batch.copy(items = batch.items.filter { it.videoId == null || it.videoId !in hiddenIds })
            }.filter { it.items.isNotEmpty() }
            val nextSpotlightList = st.spotlightTracks.filter { it.videoId == null || it.videoId !in hiddenIds }
            val nextSearchResults = st.searchResults.filter { it.videoId == null || it.videoId !in hiddenIds }
            val nextSpotlightCard = st.discoverSpotlight?.takeIf { it.track.videoId !in hiddenIds }
            val clearSpotlightMeta = st.spotlightMetadata?.track?.videoId in hiddenIds
            val nextAlbum = st.albumDetails?.let { alb ->
                val kept = alb.tracks.filter { it.videoId !in hiddenIds }
                if (kept.size == alb.tracks.size) alb
                else alb.copy(tracks = kept, trackCount = "${kept.size} tracks")
            }
            val nextArtist = st.artistDetails?.let { art ->
                val kept = art.topSongs.filter { it.videoId == null || it.videoId !in hiddenIds }
                if (kept.size == art.topSongs.size) art else art.copy(topSongs = kept)
            }
            val nextPlaylist = st.playlistDetails?.let { pl ->
                val kept = pl.tracks.filter { it.videoId !in hiddenIds }
                if (kept.size == pl.tracks.size) pl
                else pl.copy(tracks = kept, trackCount = "${kept.size} tracks")
            }

            st.copy(
                failedVideoIds = combinedPersistentHiddenIds(),
                songMixes = nextMixes,
                homeSections = nextSections,
                recBatches = nextBatches,
                spotlightTracks = nextSpotlightList,
                searchResults = nextSearchResults,
                discoverSpotlight = nextSpotlightCard,
                spotlightMetadata = if (clearSpotlightMeta) null else st.spotlightMetadata,
                spotlightMetadataLoading = if (clearSpotlightMeta) false else st.spotlightMetadataLoading,
                spotlightMetadataError = if (clearSpotlightMeta) null else st.spotlightMetadataError,
                albumDetails = nextAlbum,
                artistDetails = nextArtist,
                playlistDetails = nextPlaylist
            )
        }

        if (hiddenIds.isNotEmpty()) {
            val shouldAdvance = playerController.state.value.let {
                it.isPlaying || it.isBuffering || it.streamLoading || it.playbackError != null
            }
            playerController.removeFailedTracks(hiddenIds, advanceIfActiveFailed = shouldAdvance)
            if (playerController.state.value.activeTrack == null && _uiState.value.currentScreen is MusicScreen.NowPlaying) {
                navigateBack()
            }
        }
    }

    private fun markAndHideFailedTrack(
        track: QueueTrack,
        error: PlaybackError? = null,
        audioUrl: String? = null,
        showNotice: Boolean = true
    ) {
        val vid = track.videoId
        if (vid.isBlank()) return
        if (vid in userLibraryRepository.state.value.offlineIds) return
        if (!networkMonitor.checkCurrentConnectivity()) return

        val newlyAdded = failedVideoIdSet.add(vid)
        purgeHiddenTracksFromUiAndQueue()

        viewModelScope.launch(vmErrorHandler) {
            userLibraryRepository.markTrackUnplayableLocal(vid)
            val uid = activeUid()
            if (uid != null) {
                firestoreUserDataRepository.markTrackAudioStatus(
                    userId = uid,
                    track = track,
                    status = TrackAudioStatusDoc.STATUS_UNPLAYABLE,
                    audioUrl = audioUrl,
                    reason = error?.message,
                    errorCode = error?.code?.name
                )
                if (error != null &&
                    GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(error, isOnline = true) &&
                    sessionReportedGlobalIds.add(vid)
                ) {
                    firestoreUserDataRepository.recordGlobalUnplayableVote(
                        userId = uid,
                        videoId = vid,
                        title = track.title,
                        artist = track.artist,
                        errorCode = error.code.name,
                        reason = error.message
                    )
                }
            }
        }

        if (newlyAdded && showNotice) {
            showErrorNotice("Track hidden")
        }
    }

    fun openAlbum(browseId: String, titleHint: String? = null, forceRefresh: Boolean = false) {
        val cleanId = browseId.trim()
        if (!MusicApiClient.isValidBrowseId(cleanId)) {
            showErrorNotice("Album unavailable")
            return
        }
        pushScreen(MusicScreen.Album(cleanId, titleHint))
        detailJob?.cancel()
        _uiState.update { it.copy(albumLoading = true, albumError = null, albumDetails = null) }
        detailJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val details = repository.getAlbumDetails(cleanId, bypassCache = forceRefresh)
                val hiddenIds = effectiveHiddenIds()
                val sanitized = if (hiddenIds.isEmpty()) details else {
                    val kept = details.tracks.filter { it.videoId !in hiddenIds }
                    if (kept.size == details.tracks.size) details
                    else details.copy(tracks = kept, trackCount = "${kept.size} tracks")
                }
                _uiState.update { it.copy(albumDetails = sanitized, albumLoading = false, albumError = null) }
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

    fun openArtist(browseId: String, nameHint: String? = null, forceRefresh: Boolean = false) {
        val cleanId = browseId.trim()
        if (!MusicApiClient.isValidBrowseId(cleanId)) {
            showErrorNotice("Artist unavailable")
            return
        }
        pushScreen(MusicScreen.Artist(cleanId, nameHint))
        detailJob?.cancel()
        _uiState.update { it.copy(artistLoading = true, artistError = null, artistDetails = null) }
        detailJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val details = repository.getArtistDetails(cleanId, bypassCache = forceRefresh)
                val hiddenIds = effectiveHiddenIds()
                val sanitized = if (hiddenIds.isEmpty()) details else {
                    val kept = details.topSongs.filter { it.videoId == null || it.videoId !in hiddenIds }
                    if (kept.size == details.topSongs.size) details else details.copy(topSongs = kept)
                }
                _uiState.update { it.copy(artistDetails = sanitized, artistLoading = false, artistError = null) }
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

    fun openMoodActivityPlaylist(playlist: CuratedMoodPlaylist, forceRefresh: Boolean = false) {
        pushScreen(MusicScreen.Playlist(playlist.id, playlist.title))
        detailJob?.cancel()
        _uiState.update { it.copy(playlistLoading = true, playlistError = null, playlistDetails = null) }
        detailJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val prefs = preferences.value
                val cycle = if (forceRefresh) homeRefreshCycle + 1 else homeRefreshCycle
                val query = playlist.buildQuery(prefs.selectedLanguages, refreshCycle = cycle)
                val searchResp = repository.search(
                    source = prefs.searchSource,
                    query = query,
                    filter = if (prefs.searchSource == MusicSearchSource.YTMUSIC) "songs" else "videos",
                    bypassCache = forceRefresh
                )
                val hiddenIds = effectiveHiddenIds()
                val rawItems = searchResp.results
                    .filter { it.videoId != null && it.videoId !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(it) }
                val tasteProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                val ranked = withContext(Dispatchers.Default) {
                    UserTasteAnalyzer.rankAndDiversify(rawItems, tasteProfile)
                }
                val tracks = ranked.mapNotNull { item ->
                    val vid = item.videoId ?: return@mapNotNull null
                    MusicAlbumTrack(
                        videoId = vid,
                        title = item.title,
                        artists = item.artists,
                        duration = item.duration,
                        durationSeconds = item.durationSeconds,
                        thumbnail = item.thumbnail,
                        isExplicit = item.isExplicit
                    )
                }.distinctBy { it.videoId }
                val details = MusicPlaylistDetails(
                    playlistId = playlist.id,
                    browseId = playlist.id,
                    title = playlist.title,
                    author = "Curated · ${playlist.subtitle}",
                    thumbnail = tracks.firstOrNull()?.thumbnail.orEmpty(),
                    trackCount = "${tracks.size} tracks",
                    tracks = tracks
                )
                _uiState.update { it.copy(playlistDetails = details, playlistLoading = false, playlistError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        playlistLoading = false,
                        playlistError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Unable to load ${playlist.title}.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
            }
        }
    }

    fun openPlaylist(playlistId: String, titleHint: String? = null, forceRefresh: Boolean = false) {
        MoodActivityPlaylists.ALL.firstOrNull { it.id == playlistId }?.let { curated ->
            openMoodActivityPlaylist(curated, forceRefresh = forceRefresh)
            return
        }
        val cleanId = playlistId.removePrefix("VL").trim()
        if (!MusicApiClient.isValidPlaylistId(cleanId)) {
            showErrorNotice("Playlist unavailable")
            return
        }
        pushScreen(MusicScreen.Playlist(cleanId, titleHint))
        detailJob?.cancel()
        _uiState.update { it.copy(playlistLoading = true, playlistError = null, playlistDetails = null) }
        detailJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val details = repository.getPlaylistDetails(cleanId, bypassCache = forceRefresh)
                val hiddenIds = effectiveHiddenIds()
                val sanitized = if (hiddenIds.isEmpty()) details else {
                    val kept = details.tracks.filter { it.videoId !in hiddenIds }
                    if (kept.size == details.tracks.size) details
                    else details.copy(tracks = kept, trackCount = "${kept.size} tracks")
                }
                _uiState.update { it.copy(playlistDetails = sanitized, playlistLoading = false, playlistError = null) }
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
        val current = _uiState.value
        val stack = current.navStack
        if (stack.size > 1) {
            val popped = stack.last()
            val rawRemaining = stack.dropLast(1)
            val leavingSearch = (popped is MusicScreen.Search || popped is MusicScreen.SearchResults) &&
                rawRemaining.none { it is MusicScreen.Search || it is MusicScreen.SearchResults }
            if (leavingSearch) {
                closeSearch()
            }
            val remaining = if (
                preserveNowPlayingInStack &&
                popped !is MusicScreen.NowPlaying &&
                rawRemaining.all { it is MusicScreen.NowPlaying }
            ) {
                if (popped is MusicScreen.Home) {
                    // Pressing Back on Home closes the docked player instead of leaving an empty center pane.
                    listOf(MusicScreen.Home)
                } else {
                    rawRemaining + MusicScreen.Home
                }
            } else {
                rawRemaining
            }
            _uiState.update { it.copy(navStack = remaining) }
            return true
        }
        if (current.submittedQuery.isNotBlank() || current.isHeaderSearchOpen) {
            closeSearch()
            return true
        }
        return false
    }

    // -------------------------------------------------------------------------
    // Preferences
    // -------------------------------------------------------------------------
    fun setSearchSource(source: MusicSearchSource) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setSearchSource(source, editedAtMs = editMs)
                showNotice("Source: ${source.displayName}")
                persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't save setting")
            }
        }
    }

    fun toggleLanguage(langId: String) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            try {
                val next = preferencesRepository.toggleLanguage(langId, editedAtMs = editMs)
                val labels = next.map { id ->
                    MUSIC_LANGUAGE_OPTIONS.firstOrNull { it.id == id }?.label ?: id
                }
                showNotice(
                    if (labels.isNotEmpty()) "Languages: ${labels.joinToString(", ")}"
                    else "All languages"
                )
                persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't save setting")
            }
        }
    }

    fun resetLanguages() {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setSelectedLanguages(emptyList(), editedAtMs = editMs)
                showNotice("All languages")
                persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't save setting")
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setThemeMode(mode, editedAtMs = editMs)
                persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't save setting")
            }
        }
    }

    private var liquidGlassIntensityPersistJob: Job? = null
    private var liquidGlassOpacityPersistJob: Job? = null
    private var vibrationIntensityPersistJob: Job? = null

    fun setLiquidGlassIntensity(intensity: Float) {
        liquidGlassIntensityPersistJob?.cancel()
        liquidGlassIntensityPersistJob = viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setLiquidGlassIntensity(intensity)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't save setting")
            }
        }
    }

    fun setLiquidGlassOpacity(opacity: Float) {
        liquidGlassOpacityPersistJob?.cancel()
        liquidGlassOpacityPersistJob = viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setLiquidGlassOpacity(opacity)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't save setting")
            }
        }
    }

    fun setVibrationEnabled(enabled: Boolean) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setVibrationEnabled(enabled, editedAtMs = editMs)
                persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't save setting")
            }
        }
    }

    fun setVibrationIntensity(intensity: Float) {
        val editMs = beginLocalPreferencesEdit()
        vibrationIntensityPersistJob?.cancel()
        vibrationIntensityPersistJob = viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setVibrationIntensity(intensity, editedAtMs = editMs)
                persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't save setting")
            }
        }
    }

    fun refreshStorageCacheStats(context: Context) {
        viewModelScope.launch(vmErrorHandler) {
            _storageCacheState.update { it.copy(isLoading = true) }
            try {
                val protectedKey = playerController.currentActiveCacheKey()
                StorageCacheManager.enforceTotalCacheLimit(
                    context = context,
                    repository = repository,
                    protectedAudioCacheKey = protectedKey
                )
                val offlineCount = userLibraryRepository.state.value.offlineTracks.size
                val snapshot = StorageCacheManager.computeSnapshot(
                    context = context,
                    repository = repository,
                    offlineTrackCount = offlineCount
                )
                _storageCacheState.value = snapshot
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _storageCacheState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun clearAudioCache(context: Context) {
        viewModelScope.launch(vmErrorHandler) {
            try {
                val protectedKey = playerController.currentActiveCacheKey()
                StorageCacheManager.clearAudioCache(context, protectedCacheKey = protectedKey)
                refreshStorageCacheStats(context)
                showNotice("Audio cache cleared")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't clear cache")
            }
        }
    }

    fun clearImageCache(context: Context) {
        viewModelScope.launch(vmErrorHandler) {
            try {
                StorageCacheManager.clearImageCache(context)
                refreshStorageCacheStats(context)
                showNotice("Image cache cleared")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't clear cache")
            }
        }
    }

    fun clearDiscoveryCache(context: Context) {
        viewModelScope.launch(vmErrorHandler) {
            try {
                StorageCacheManager.clearDiscoveryCache(repository)
                refreshStorageCacheStats(context)
                showNotice("Feed cache cleared")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't clear cache")
            }
        }
    }

    fun clearNetworkCache(context: Context) {
        viewModelScope.launch(vmErrorHandler) {
            try {
                StorageCacheManager.clearNetworkCache(context, repository)
                refreshStorageCacheStats(context)
                showNotice("Network cache cleared")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't clear cache")
            }
        }
    }

    fun clearAllCaches(context: Context) {
        viewModelScope.launch(vmErrorHandler) {
            try {
                val protectedKey = playerController.currentActiveCacheKey()
                StorageCacheManager.clearAllCaches(
                    context = context,
                    repository = repository,
                    protectedAudioCacheKey = protectedKey
                )
                refreshStorageCacheStats(context)
                showNotice("Cache cleared")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't clear cache")
            }
        }
    }

    fun setAppMode(mode: AppMode) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            try {
                preferencesRepository.setAppMode(mode, editedAtMs = editMs)
                showNotice("Mode: ${getAppModeLabel(mode)}")
                persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't switch mode")
            }
        }
    }

    fun toggleFavoriteTrack(videoId: String, title: String = "") {
        if (videoId.isBlank()) return
        viewModelScope.launch(vmErrorHandler) {
            try {
                val added = preferencesRepository.toggleFavoriteTrack(videoId)
                showNotice(if (added) "Added to favorites" else "Removed from favorites")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showErrorNotice("Couldn't update favorite")
            }
        }
    }

    // -------------------------------------------------------------------------
    // Discovery, Mood Chips, Pagination & Pull-to-Refresh Prepend
    // -------------------------------------------------------------------------
    fun selectMood(moodId: String) {
        if (_uiState.value.selectedMood == moodId) return
        homeRefreshCycle = 0
        recentHomeShownVideoIds.clear()
        recentHomeShownArtistIds.clear()
        _uiState.update { it.copy(selectedMood = moodId) }
        loadInitialDiscovery(bypassCache = false)
    }

    private fun buildCurrentTasteProfile(): UserTasteProfile =
        UserTasteAnalyzer.buildProfile(
            libraryState = userLibraryRepository.state.value,
            selectedLanguages = preferences.value.selectedLanguages,
            activeTrack = playerState.value.activeTrack,
            collaborative = latestCollaborativeResult
        )

    private fun scheduleCrossPlaylistRecommendations(
        mood: String,
        prefs: MusicUserPreferences,
        bypassCache: Boolean,
        iteration: Int
    ) {
        crossPlaylistRefreshJob?.cancel()
        crossPlaylistRefreshJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val librarySnapshot = userLibraryRepository.state.value
                val tasteProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                if (!tasteProfile.hasPersonalization &&
                    librarySnapshot.history.isEmpty() &&
                    librarySnapshot.listeningEvents.isEmpty() &&
                    librarySnapshot.playlists.isEmpty()
                ) {
                    return@launch
                }

                val hiddenIds = effectiveHiddenIds()
                val excludeIds = HashSet<String>(hiddenIds).apply {
                    addAll(seenRecVideoIds)
                    addAll(tasteProfile.dislikedVideoIds)
                }

                val discovered = CrossPlaylistRecommendationEngine.discoverFromPlaylists(
                    libraryState = librarySnapshot,
                    tasteProfile = tasteProfile,
                    mood = mood,
                    iteration = iteration,
                    excludeVideoIds = excludeIds,
                    searchPlaylists = { query ->
                        repository.search(
                            source = prefs.searchSource,
                            query = query,
                            filter = "playlists",
                            bypassCache = bypassCache
                        ).results
                    },
                    fetchPlaylistDetails = { pid ->
                        repository.getPlaylistDetails(pid, bypassCache = bypassCache)
                    },
                    maxResults = 16
                )
                if (!discovered.isNotEmpty) return@launch

                val freshItems = discovered.items.filter { item ->
                    val vid = item.videoId
                    vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seenRecVideoIds.add(vid)
                }
                if (freshItems.isEmpty()) return@launch

                val markerPage = 99_200 + iteration
                _uiState.update { cur ->
                    val withoutOld = cur.recBatches.filterNot { it.page >= 99_200 }
                    val newBatch = RecommendationBatch(
                        page = markerPage,
                        label = discovered.shelfLabel,
                        items = freshItems
                    )
                    cur.copy(recBatches = listOf(newBatch) + withoutOld)
                }
                if (lastLoadedFeedKey.isNotBlank()) {
                    repository.updateCachedHomeFeed(lastLoadedFeedKey) { existing ->
                        val updatedBatches = _uiState.value.recBatches
                        existing.copy(recBatches = updatedBatches)
                    }
                }
                schedulePlayabilityPrecheck(
                    isHome = true,
                    candidates = freshItems
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Non-fatal enhancement shelf; keep primary Home recommendations untouched.
            }
        }
    }

    fun loadInitialDiscovery(
        bypassCache: Boolean = false,
        prefsOverride: MusicUserPreferences? = null
    ) {
        val prefs = prefsOverride ?: preferences.value
        val mood = _uiState.value.selectedMood
        val feedKey = "${prefs.searchSource.apiValue}|$mood|${prefs.selectedLanguages.joinToString(",")}"
        lastLoadedFeedKey = feedKey

        homeFeedResetEpoch += 1L
        discoveryJob?.cancel()
        loadMoreRecommendationsJob?.cancel()
        loadMoreRecommendationsJob = null
        loadMoreSpotlightJob?.cancel()
        loadMoreSpotlightJob = null
        crossPlaylistRefreshJob?.cancel()
        crossPlaylistRefreshJob = null
        spotlightMetadataJob?.cancel()
        spotlightHasUserLoadedMore = false
        if (bypassCache) {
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
                    spotlightTracks = emptyList(),
                    spotlightNextPage = 1,
                    spotlightHasMore = true,
                    spotlightLoadingMore = false,
                    spotlightLoadMoreError = null,
                    spotlightMetadata = null,
                    spotlightMetadataLoading = false,
                    spotlightMetadataError = null
                )
            }
        }

        discoveryJob = viewModelScope.launch(vmErrorHandler) {
            try {
                initialLibraryLoadJob.join()
                val tasteProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                lastLoadedTasteSignature = tasteProfile.signature
                lastLoadedHadPersonalization = tasteProfile.hasPersonalization

                if (!bypassCache) {
                    val cachedSnapshot = repository.loadCachedHomeFeed(feedKey)
                    if (cachedSnapshot != null &&
                        (cachedSnapshot.discover.songMixes.isNotEmpty() || cachedSnapshot.discover.homeSections.isNotEmpty())
                    ) {
                        val hiddenIds = effectiveHiddenIds()
                        val data = cachedSnapshot.discover
                        val seen = HashSet<String>()
                        val cleanMixes = withContext(Dispatchers.Default) {
                            data.songMixes.ifEmpty { data.recommendations }.filter { item ->
                                val vid = item.videoId
                                vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seen.add(vid)
                            }
                        }
                        val cleanSections = withContext(Dispatchers.Default) {
                            data.homeSections.map { shelf ->
                                shelf.copy(
                                    items = shelf.items.filter { item ->
                                        val vid = item.videoId
                                        if (vid != null) {
                                            vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seen.add(vid)
                                        } else {
                                            item.title.isNotBlank() && MusicApiClient.isAllowedOnHomeFeed(item)
                                        }
                                    }
                                )
                            }.filter { it.items.isNotEmpty() }
                        }
                        val cachedSpotlight = cachedSnapshot.spotlightTracks.filter { item ->
                            val vid = item.videoId
                            vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item)
                        }.ifEmpty {
                            cleanSections.firstOrNull()?.items?.filter { it.videoId != null }?.take(8)
                                ?.takeIf { it.isNotEmpty() }
                                ?: cleanMixes.drop(8).take(8).ifEmpty { cleanMixes.take(8) }
                        }
                        val cleanBatches = cachedSnapshot.recBatches.map { batch ->
                            batch.copy(
                                items = batch.items.filter { item ->
                                    val vid = item.videoId
                                    vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seen.add(vid)
                                }
                            )
                        }.filter { it.items.isNotEmpty() }

                        seenRecVideoIds.clear()
                        seenRecVideoIds.addAll(seen)
                        seenSpotlightVideoIds.clear()
                        cachedSpotlight.mapNotNullTo(seenSpotlightVideoIds) { it.videoId }
                        spotlightHasUserLoadedMore = cachedSpotlight.size > 8
                        pullRefreshPage = maxOf(1, cachedSnapshot.recNextPage ?: 1)
                        lastLoadedFromCache = true

                        val safeSpotlight = data.spotlight?.takeIf {
                            it.track.videoId !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(it.track)
                        }
                        val spotlightTrack = safeSpotlight?.track ?: cleanMixes.firstOrNull()
                        lastSpotlightTrack = spotlightTrack

                        val restoredMeta = if (playerState.value.activeTrack == null) {
                            cachedSnapshot.spotlightMetadata ?: spotlightTrack?.videoId?.let { vid ->
                                repository.loadCachedTrackMetadata(vid)
                            }
                        } else {
                            null
                        }

                        _uiState.update {
                            it.copy(
                                tasteSummary = cachedSnapshot.tasteSummary ?: tasteProfile.summarySubtitle,
                                discoverSpotlight = safeSpotlight,
                                featuredArtists = data.featuredArtists,
                                songMixes = cleanMixes,
                                homeSections = cleanSections,
                                recBatches = cleanBatches,
                                recNextPage = cachedSnapshot.recNextPage,
                                recHasMore = cachedSnapshot.recHasMore,
                                spotlightTracks = cachedSpotlight,
                                spotlightNextPage = cachedSnapshot.spotlightNextPage,
                                spotlightHasMore = cachedSnapshot.spotlightHasMore,
                                spotlightLoadingMore = false,
                                spotlightLoadMoreError = null,
                                spotlightMetadata = restoredMeta,
                                spotlightMetadataLoading = false,
                                spotlightMetadataError = null,
                                recLoadingInitial = false,
                                loadingNextSectionLabel = null,
                                recLoadingMore = false,
                                recError = null,
                                recLoadMoreError = null
                            )
                        }
                        return@launch
                    }
                }

                lastLoadedFromCache = false
                if (!bypassCache) {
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
                            spotlightTracks = emptyList(),
                            spotlightNextPage = 1,
                            spotlightHasMore = true,
                            spotlightLoadingMore = false,
                            spotlightLoadMoreError = null,
                            spotlightMetadata = null,
                            spotlightMetadataLoading = false,
                            spotlightMetadataError = null
                        )
                    }
                }
                _uiState.update { it.copy(tasteSummary = tasteProfile.summarySubtitle) }

                val seedId = if (mood == "all") {
                    playerState.value.activeTrack?.videoId ?: tasteProfile.seedVideoIds.firstOrNull()
                } else null

                val seen = HashSet<String>()
                seenRecVideoIds.clear()
                seenSpotlightVideoIds.clear()
                spotlightHasUserLoadedMore = false
                pullRefreshPage = 1
                homeCatalogPage = 1
                homeCatalogQueryIdx = 0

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
                            val hiddenIds = effectiveHiddenIds()
                            val (cleanMixes, cleanSections) = withContext(Dispatchers.Default) {
                                val mixes = data.songMixes.ifEmpty { data.recommendations }.filter { item ->
                                    val vid = item.videoId
                                    vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seen.add(vid)
                                }
                                val sections = data.homeSections.map { shelf ->
                                    shelf.copy(
                                        items = shelf.items.filter { item ->
                                            val vid = item.videoId
                                            if (vid != null) {
                                                vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seen.add(vid)
                                            } else {
                                                item.title.isNotBlank() && MusicApiClient.isAllowedOnHomeFeed(item)
                                            }
                                        }
                                    )
                                }.filter { it.items.isNotEmpty() }
                                mixes to sections
                            }

                            seenRecVideoIds.clear()
                            seenRecVideoIds.addAll(seen)

                            val initialSpotlight = (
                                cleanSections.firstOrNull()?.items?.filter { it.videoId != null }?.take(8)
                                    ?.takeIf { it.isNotEmpty() }
                                    ?: cleanMixes.drop(8).take(8).ifEmpty { cleanMixes.take(8) }
                                )
                            seenSpotlightVideoIds.clear()
                            initialSpotlight.mapNotNullTo(seenSpotlightVideoIds) { it.videoId }
                            val safeSpotlight = data.spotlight?.takeIf {
                                it.track.videoId !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(it.track)
                            }

                            _uiState.update {
                                it.copy(
                                    discoverSpotlight = safeSpotlight,
                                    featuredArtists = data.featuredArtists,
                                    songMixes = cleanMixes,
                                    homeSections = cleanSections,
                                    recBatches = emptyList(),
                                    recNextPage = data.nextPage,
                                    recHasMore = true,
                                    spotlightTracks = initialSpotlight,
                                    spotlightNextPage = data.nextPage ?: 1,
                                    spotlightHasMore = true,
                                    spotlightLoadingMore = false,
                                    spotlightLoadMoreError = null,
                                    recLoadingInitial = false,
                                    loadingNextSectionLabel = null,
                                    recError = null,
                                    recLoadMoreError = null
                                )
                            }

                            repository.saveCachedHomeFeed(
                                CachedHomeFeedSnapshot(
                                    feedKey = feedKey,
                                    discover = data.copy(
                                        songMixes = cleanMixes,
                                        homeSections = cleanSections,
                                        spotlight = safeSpotlight
                                    ),
                                    spotlightTracks = initialSpotlight,
                                    spotlightNextPage = data.nextPage ?: 1,
                                    spotlightHasMore = data.hasMore,
                                    recBatches = emptyList(),
                                    recNextPage = data.nextPage,
                                    recHasMore = data.hasMore,
                                    tasteSummary = tasteProfile.summarySubtitle
                                )
                            )

                            val spotlightTrack = safeSpotlight?.track ?: cleanMixes.firstOrNull()
                            if (spotlightTrack?.videoId != null && playerState.value.activeTrack == null) {
                                loadSpotlightMetadata(spotlightTrack, bypassCache = bypassCache, feedKeyForCache = feedKey)
                            }
                        }

                        is MusicDiscoverSectionChunk.SongMixesReady -> {
                            val hiddenIds = effectiveHiddenIds()
                            val cleanMixes = withContext(Dispatchers.Default) {
                                chunk.songMixes.filter { item ->
                                    val vid = item.videoId
                                    vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seen.add(vid)
                                }
                            }
                            seenRecVideoIds.addAll(seen)
                            val fallbackSpotlight = cleanMixes.drop(8).take(8).ifEmpty { cleanMixes.take(8) }
                            _uiState.update { st ->
                                val nextSpotlight = if (!spotlightHasUserLoadedMore && st.spotlightTracks.isEmpty()) {
                                    seenSpotlightVideoIds.clear()
                                    fallbackSpotlight.mapNotNullTo(seenSpotlightVideoIds) { it.videoId }
                                    fallbackSpotlight
                                } else {
                                    st.spotlightTracks
                                }
                                st.copy(
                                    songMixes = cleanMixes,
                                    recNextPage = chunk.nextPage,
                                    recHasMore = true,
                                    spotlightTracks = nextSpotlight,
                                    spotlightNextPage = chunk.nextPage ?: 1,
                                    spotlightHasMore = true,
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
                            val hiddenIds = effectiveHiddenIds()
                            val cleanItems = withContext(Dispatchers.Default) {
                                chunk.shelf.items.filter { item ->
                                    val vid = item.videoId
                                    if (vid != null) {
                                        vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seen.add(vid)
                                    } else {
                                        item.title.isNotBlank() && MusicApiClient.isAllowedOnHomeFeed(item)
                                    }
                                }
                            }
                            seenRecVideoIds.addAll(seen)
                            if (cleanItems.isNotEmpty()) {
                                val cleanShelf = chunk.shelf.copy(items = cleanItems)
                                _uiState.update { st ->
                                    val updated = st.homeSections.filterNot { it.id == cleanShelf.id } + cleanShelf
                                    val playable = cleanItems.filter { it.videoId != null }.take(8)
                                    val shouldSeedFromFirstShelf =
                                        !spotlightHasUserLoadedMore && st.homeSections.isEmpty() && playable.isNotEmpty()
                                    val nextSpotlight = if (shouldSeedFromFirstShelf) {
                                        seenSpotlightVideoIds.clear()
                                        playable.mapNotNullTo(seenSpotlightVideoIds) { it.videoId }
                                        playable
                                    } else {
                                        st.spotlightTracks
                                    }
                                    st.copy(
                                        homeSections = updated,
                                        spotlightTracks = nextSpotlight,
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
                            val hiddenIds = effectiveHiddenIds()
                            val safeSpotlight = chunk.spotlight?.takeIf {
                                it.track.videoId !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(it.track)
                            }
                            _uiState.update { st ->
                                val nextSpotlight = if (!spotlightHasUserLoadedMore && st.spotlightTracks.isEmpty()) {
                                    val fb = st.songMixes.drop(8).take(8).ifEmpty { st.songMixes.take(8) }
                                    seenSpotlightVideoIds.clear()
                                    fb.mapNotNullTo(seenSpotlightVideoIds) { it.videoId }
                                    fb
                                } else {
                                    st.spotlightTracks
                                }
                                st.copy(
                                    discoverSpotlight = safeSpotlight,
                                    spotlightTracks = nextSpotlight,
                                    loadingNextSectionLabel = null
                                )
                            }
                            val currentUi = _uiState.value
                            repository.saveCachedHomeFeed(
                                CachedHomeFeedSnapshot(
                                    feedKey = feedKey,
                                    discover = chunk.completedResponse.copy(
                                        songMixes = currentUi.songMixes,
                                        homeSections = currentUi.homeSections,
                                        featuredArtists = currentUi.featuredArtists,
                                        spotlight = safeSpotlight
                                    ),
                                    spotlightTracks = currentUi.spotlightTracks,
                                    spotlightNextPage = currentUi.spotlightNextPage,
                                    spotlightHasMore = currentUi.spotlightHasMore,
                                    recBatches = currentUi.recBatches,
                                    recNextPage = currentUi.recNextPage,
                                    recHasMore = currentUi.recHasMore,
                                    tasteSummary = currentUi.tasteSummary
                                )
                            )
                            val spotlightTrack = safeSpotlight?.track ?: _uiState.value.songMixes.firstOrNull()
                            if (spotlightTrack?.videoId != null && playerState.value.activeTrack == null) {
                                delay(220L)
                                loadSpotlightMetadata(spotlightTrack, bypassCache = bypassCache, feedKeyForCache = feedKey)
                            }
                            schedulePlayabilityPrecheck(
                                isHome = true,
                                candidates = listOfNotNull(safeSpotlight?.track) + currentUi.spotlightTracks + currentUi.songMixes
                            )
                            scheduleCrossPlaylistRecommendations(
                                mood = mood,
                                prefs = prefs,
                                bypassCache = bypassCache,
                                iteration = crossPlaylistCycle
                            )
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

    private fun loadSpotlightMetadata(
        track: MusicSearchItem,
        bypassCache: Boolean = false,
        feedKeyForCache: String = lastLoadedFeedKey
    ) {
        val vid = track.videoId ?: return
        lastSpotlightTrack = track
        spotlightMetadataJob?.cancel()
        _uiState.update { it.copy(spotlightMetadataLoading = true, spotlightMetadataError = null) }
        spotlightMetadataJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val meta = repository.getTrackAndArtistMetadata(
                    videoId = vid,
                    hintTitle = track.title,
                    hintArtist = track.artists.displayNames(track.subtitle),
                    bypassCache = bypassCache
                )
                _uiState.update {
                    it.copy(
                        spotlightMetadata = meta,
                        spotlightMetadataLoading = false,
                        spotlightMetadataError = null
                    )
                }
                if (feedKeyForCache.isNotBlank()) {
                    repository.updateCachedHomeFeed(feedKeyForCache) { existing ->
                        existing.copy(spotlightMetadata = meta)
                    }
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
            loadSpotlightMetadata(target, bypassCache = true)
        }
    }

    private fun homeCatalogQuery(mood: String, languages: List<String>, queryIndex: Int): String {
        val tasteProfile = buildCurrentTasteProfile()
        val personalized = tasteProfile.personalizedQueries
        val collabArtists = latestCollaborativeResult?.recommendedArtists.orEmpty()
        if (mood == "all" && queryIndex % 3 == 1) {
            if (collabArtists.isNotEmpty() && (queryIndex / 3) % 2 == 1) {
                val artist = collabArtists[(queryIndex / 6).mod(collabArtists.size)]
                return "$artist top songs"
            }
            if (personalized.isNotEmpty()) {
                return personalized[(queryIndex / 3).mod(personalized.size)]
            }
        }
        val normalizedLangs = languages
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && it != "all" }
            .ifEmpty { listOf("hindi", "bengali", "english") }
        val lang = normalizedLangs[queryIndex.mod(normalizedLangs.size)]
        val cleanMood = mood.trim().lowercase()
        val moodWord = when {
            cleanMood.isEmpty() || cleanMood == "all" -> ""
            cleanMood == "feel-good" -> "happy "
            cleanMood == "work-out" -> "workout "
            else -> "$cleanMood "
        }
        return if (moodWord.isNotEmpty()) {
            val templates = listOf(
                "$moodWord$lang songs",
                "$moodWord$lang hits",
                "best $moodWord$lang songs",
                "latest $moodWord$lang songs"
            )
            templates[(queryIndex / normalizedLangs.size).mod(templates.size)]
        } else {
            gaanaFallbackBrowseQuery(lang, queryIndex / normalizedLangs.size)
        }
    }

    private suspend fun fetchNextHomeCatalogTracks(
        mood: String,
        languages: List<String>,
        hiddenIds: Set<String>,
        seenVideoIds: MutableSet<String>,
        existingTitleArtistKeys: Set<String>,
        limit: Int = 20
    ): List<MusicSearchItem> {
        var attempts = 0
        while (attempts < 2) {
            attempts++
            val query = homeCatalogQuery(mood, languages, homeCatalogQueryIdx)
            val page = homeCatalogPage
            val raw = withTimeoutOrNull(4_500L) {
                runCatching { repository.searchPlayableFallbackTracks(query, limit = limit, page = page) }.getOrNull()
            }.orEmpty()
            if (raw.isEmpty() || page >= 5) {
                homeCatalogPage = 1
                homeCatalogQueryIdx++
            } else {
                homeCatalogPage = page + 1
            }
            if (raw.isNotEmpty()) {
                val filtered = raw.mapNotNull { match ->
                    val item = match.toCatalogSearchItem()
                    val vid = item.videoId ?: return@mapNotNull null
                    if (vid in hiddenIds) return@mapNotNull null
                    if (!MusicApiClient.isAllowedOnHomeFeed(item)) return@mapNotNull null
                    if (catalogTitleArtistKey(item) in existingTitleArtistKeys) return@mapNotNull null
                    if (!seenVideoIds.add(vid)) return@mapNotNull null
                    item
                }
                if (filtered.isNotEmpty()) return filtered
            }
        }
        return emptyList()
    }

    fun loadMoreRecommendations() {
        val st = _uiState.value
        if (st.recLoadingMore || !st.recHasMore) return
        val prefs = preferences.value
        val requestEpoch = homeFeedResetEpoch

        _uiState.update { it.copy(recLoadingMore = true, recLoadMoreError = null) }
        loadMoreRecommendationsJob?.cancel()
        loadMoreRecommendationsJob = viewModelScope.launch(vmErrorHandler) {
            try {
                var currentPage: Int? = st.recNextPage
                var attempts = 0
                var appended = false
                var latestNextPage: Int? = st.recNextPage
                var latestHasMore = st.recHasMore
                val hiddenIds = effectiveHiddenIds()
                val existingTitleArtists = buildSet {
                    st.songMixes.forEach { add(catalogTitleArtistKey(it)) }
                    st.recBatches.forEach { batch -> batch.items.forEach { add(catalogTitleArtistKey(it)) } }
                }

                val catalogDeferred = async {
                    fetchNextHomeCatalogTracks(
                        mood = st.selectedMood,
                        languages = prefs.selectedLanguages,
                        hiddenIds = hiddenIds,
                        seenVideoIds = seenRecVideoIds,
                        existingTitleArtistKeys = existingTitleArtists,
                        limit = 20
                    )
                }

                val tasteProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                var ytError: Exception? = null
                val bypassRecCache = homeRefreshCycle > 0
                while (currentPage != null && attempts < 2 && !appended) {
                    attempts++
                    val data = try {
                        repository.getDiscoveryFeed(
                            source = prefs.searchSource,
                            page = currentPage,
                            mood = st.selectedMood,
                            languages = prefs.selectedLanguages,
                            tasteProfile = tasteProfile,
                            bypassCache = bypassRecCache
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ytError = e
                        break
                    }
                    val fresh = data.recommendations.filter { item ->
                        val vid = item.videoId
                        vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seenRecVideoIds.add(vid)
                    }
                    latestNextPage = data.nextPage
                    latestHasMore = data.hasMore
                    if (fresh.isNotEmpty()) {
                        if (homeFeedResetEpoch != requestEpoch) return@launch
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

                // Append a real collaborative recommendation shelf from listeners with similar habits.
                val collabArtist = latestCollaborativeResult?.recommendedArtists?.firstOrNull()
                if (!collabArtist.isNullOrBlank() && st.recBatches.none { it.page == 99_001 }) {
                    val collabItems = runCatching {
                        repository.search(
                            source = prefs.searchSource,
                            query = "$collabArtist popular songs",
                            filter = if (prefs.searchSource == MusicSearchSource.YTMUSIC) "songs" else "videos",
                            bypassCache = bypassRecCache
                        ).results
                    }.getOrDefault(emptyList()).filter { item ->
                        val vid = item.videoId
                        vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seenRecVideoIds.add(vid)
                    }.take(12)
                    if (collabItems.isNotEmpty()) {
                        if (homeFeedResetEpoch != requestEpoch) return@launch
                        val listenerCount = latestCollaborativeResult?.matchedListenerCount ?: 0
                        val label = if (listenerCount > 0) {
                            "Listeners like you ($listenerCount)"
                        } else {
                            "Listeners like you"
                        }
                        _uiState.update { s ->
                            s.copy(
                                recBatches = s.recBatches + RecommendationBatch(
                                    page = 99_001,
                                    label = label,
                                    items = collabItems
                                )
                            )
                        }
                        appended = true
                    }
                }

                // Discover similar songs from inside remote and user playlists based on listening history
                val crossPlaylistMarker = 99_200 + crossPlaylistCycle
                if (st.recBatches.none { it.page >= 99_200 }) {
                    val discovered = runCatching {
                        val excludeIds = HashSet<String>(hiddenIds).apply {
                            addAll(seenRecVideoIds)
                            addAll(tasteProfile.dislikedVideoIds)
                        }
                        CrossPlaylistRecommendationEngine.discoverFromPlaylists(
                            libraryState = userLibraryRepository.state.value,
                            tasteProfile = tasteProfile,
                            mood = st.selectedMood,
                            iteration = crossPlaylistCycle,
                            excludeVideoIds = excludeIds,
                            searchPlaylists = { query ->
                                repository.search(
                                    source = prefs.searchSource,
                                    query = query,
                                    filter = "playlists",
                                    bypassCache = bypassRecCache
                                ).results
                            },
                            fetchPlaylistDetails = { pid ->
                                repository.getPlaylistDetails(pid, bypassCache = bypassRecCache)
                            },
                            maxResults = 16
                        )
                    }.getOrNull()
                    if (discovered != null && discovered.isNotEmpty) {
                        val freshPlaylistTracks = discovered.items.filter { item ->
                            val vid = item.videoId
                            vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seenRecVideoIds.add(vid)
                        }
                        if (freshPlaylistTracks.isNotEmpty()) {
                            if (homeFeedResetEpoch != requestEpoch) return@launch
                            crossPlaylistCycle += 1
                            _uiState.update { s ->
                                s.copy(
                                    recBatches = s.recBatches + RecommendationBatch(
                                        page = crossPlaylistMarker,
                                        label = discovered.shelfLabel,
                                        items = freshPlaylistTracks
                                    )
                                )
                            }
                            appended = true
                        }
                    }
                }

                val catalogFresh = catalogDeferred.await()
                if (homeFeedResetEpoch != requestEpoch) return@launch
                if (catalogFresh.isNotEmpty()) {
                    val catalogPageMarker = 10_000 + homeCatalogQueryIdx * 100 + homeCatalogPage
                    _uiState.update { s ->
                        val existingIds = s.recBatches.flatMapTo(HashSet()) { b -> b.items.mapNotNull { it.videoId } }
                        val dedupedCatalog = catalogFresh.filter { it.videoId != null && it.videoId !in existingIds }
                        if (dedupedCatalog.isEmpty()) {
                            s
                        } else {
                            s.copy(
                                recBatches = s.recBatches + RecommendationBatch(
                                    page = catalogPageMarker,
                                    label = if (homeCatalogQueryIdx % 3 == 1 && latestCollaborativeResult?.isNotEmpty == true) {
                                        "Picked for your taste"
                                    } else {
                                        "More picks for you"
                                    },
                                    items = dedupedCatalog
                                )
                            )
                        }
                    }
                    appended = true
                }

                if (!appended && ytError != null) {
                    throw ytError
                }

                if (homeFeedResetEpoch != requestEpoch) return@launch
                // Keep infinite scroll alive seamlessly by wrapping catalog rotation if needed.
                if (homeCatalogQueryIdx > 24) {
                    homeCatalogQueryIdx = 0
                    homeCatalogPage = 1
                }

                _uiState.update {
                    it.copy(
                        recNextPage = latestNextPage ?: 1,
                        recHasMore = true,
                        recLoadingMore = false,
                        recLoadMoreError = null
                    )
                }
                val currentUi = _uiState.value
                val feedKey = "${prefs.searchSource.apiValue}|${currentUi.selectedMood}|${prefs.selectedLanguages.joinToString(",")}"
                repository.updateCachedHomeFeed(feedKey) { existing ->
                    existing.copy(
                        recBatches = currentUi.recBatches,
                        recNextPage = currentUi.recNextPage,
                        recHasMore = currentUi.recHasMore,
                        cachedAtMs = System.currentTimeMillis()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (homeFeedResetEpoch != requestEpoch) return@launch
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

    fun loadMoreSpotlightTracks() {
        val st = _uiState.value
        if (st.spotlightLoadingMore || !st.spotlightHasMore) return
        val prefs = preferences.value
        val requestEpoch = homeFeedResetEpoch
        spotlightHasUserLoadedMore = true

        if (seenSpotlightVideoIds.isEmpty()) {
            st.spotlightTracks.mapNotNullTo(seenSpotlightVideoIds) { it.videoId }
        }

        _uiState.update { it.copy(spotlightLoadingMore = true, spotlightLoadMoreError = null) }
        loadMoreSpotlightJob?.cancel()
        loadMoreSpotlightJob = viewModelScope.launch(vmErrorHandler) {
            try {
                var currentPage: Int? = st.spotlightNextPage ?: 1
                var attempts = 0
                var latestNextPage: Int? = currentPage
                var latestHasMore = st.spotlightHasMore
                val collected = mutableListOf<MusicSearchItem>()
                val excludedIds = libraryState.value.dislikedIds + effectiveHiddenIds()
                val existingTitleArtists = st.spotlightTracks.mapTo(HashSet()) { catalogTitleArtistKey(it) }
                val tasteProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                var ytError: Exception? = null

                while (currentPage != null && attempts < 3 && collected.size < 8) {
                    attempts++
                    val data = try {
                        repository.getDiscoveryFeed(
                            source = prefs.searchSource,
                            page = currentPage,
                            seedVideoId = st.discoverSpotlight?.track?.videoId,
                            seedQuery = st.discoverSpotlight?.track?.title,
                            mood = st.selectedMood,
                            languages = prefs.selectedLanguages,
                            tasteProfile = tasteProfile
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ytError = e
                        break
                    }
                    val pool = (
                        data.recommendations +
                            data.songMixes +
                            data.homeSections.flatMap { it.items } +
                            data.trending
                        )
                    for (item in pool) {
                        val vid = item.videoId ?: continue
                        if (item.type != MusicItemType.SONG && item.type != MusicItemType.VIDEO) continue
                        if (vid in excludedIds) continue
                        if (!MusicApiClient.isAllowedOnHomeFeed(item)) continue
                        if (seenSpotlightVideoIds.add(vid)) {
                            collected.add(item)
                            if (collected.size >= 10) break
                        }
                    }
                    latestNextPage = data.nextPage
                    latestHasMore = data.hasMore
                    if (collected.isEmpty() && data.hasMore && data.nextPage != null && data.nextPage != currentPage) {
                        currentPage = data.nextPage
                    } else {
                        break
                    }
                }

                var catalogAdded = false
                if (collected.size < 8) {
                    val catalogMore = fetchNextHomeCatalogTracks(
                        mood = st.selectedMood,
                        languages = prefs.selectedLanguages,
                        hiddenIds = excludedIds,
                        seenVideoIds = seenSpotlightVideoIds,
                        existingTitleArtistKeys = existingTitleArtists,
                        limit = 16
                    )
                    if (catalogMore.isNotEmpty()) {
                        collected.addAll(catalogMore.take(10 - collected.size.coerceAtMost(10)))
                        catalogAdded = true
                    }
                }

                if (collected.isEmpty() && ytError != null) {
                    throw ytError
                }

                if (homeFeedResetEpoch != requestEpoch) return@launch
                _uiState.update { s ->
                    val existingIds = s.spotlightTracks.mapNotNull { it.videoId }.toHashSet()
                    val dedupedNew = collected.filter { it.videoId != null && it.videoId !in existingIds }
                    s.copy(
                        spotlightTracks = s.spotlightTracks + dedupedNew,
                        spotlightNextPage = latestNextPage,
                        spotlightHasMore = (latestHasMore && latestNextPage != null) || catalogAdded || homeCatalogQueryIdx < 12,
                        spotlightLoadingMore = false,
                        spotlightLoadMoreError = null
                    )
                }
                val currentUi = _uiState.value
                val feedKey = "${prefs.searchSource.apiValue}|${currentUi.selectedMood}|${prefs.selectedLanguages.joinToString(",")}"
                repository.updateCachedHomeFeed(feedKey) { existing ->
                    existing.copy(
                        spotlightTracks = currentUi.spotlightTracks,
                        spotlightNextPage = currentUi.spotlightNextPage,
                        spotlightHasMore = currentUi.spotlightHasMore,
                        cachedAtMs = System.currentTimeMillis()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (homeFeedResetEpoch != requestEpoch) return@launch
                _uiState.update {
                    it.copy(
                        spotlightLoadingMore = false,
                        spotlightLoadMoreError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Unable to load more spotlight tracks.",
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
                        val curated = MoodActivityPlaylists.ALL.firstOrNull { it.id == screen.playlistId }
                        if (curated != null) {
                            homeRefreshCycle += 1
                            openMoodActivityPlaylist(curated, forceRefresh = true)
                            return@launch
                        }
                        val currentPlaylist = st.playlistDetails
                        if (currentPlaylist == null) {
                            openPlaylist(screen.playlistId, screen.titleHint)
                            return@launch
                        }
                        val existingIds = withContext(Dispatchers.Default) {
                            currentPlaylist.tracks.map { it.videoId }.toSet()
                        }
                        val hiddenIds = effectiveHiddenIds()
                        var newTracks = try {
                            val fetched = repository.getPlaylistDetails(screen.playlistId).tracks
                            withContext(Dispatchers.Default) {
                                fetched.filter { it.videoId !in existingIds && it.videoId !in hiddenIds }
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
                                    .mapNotNull { item ->
                                        val vid = item.videoId ?: return@mapNotNull null
                                        if (vid in existingIds || vid in hiddenIds) return@mapNotNull null
                                        MusicAlbumTrack(
                                            videoId = vid,
                                            title = item.title,
                                            artists = item.artists,
                                            duration = item.duration,
                                            durationSeconds = item.durationSeconds,
                                            thumbnail = item.thumbnail,
                                            isExplicit = item.isExplicit
                                        )
                                    }
                                    .take(8)
                            }
                        }

                        if (newTracks.isNotEmpty()) {
                            var updatedPlaylist: MusicPlaylistDetails? = null
                            _uiState.update { s ->
                                val prev = s.playlistDetails ?: return@update s
                                val prevIds = prev.tracks.map { it.videoId }.toSet()
                                val deduped = newTracks.filter { it.videoId !in prevIds }
                                val combined = deduped + prev.tracks
                                val nextPlaylist = prev.copy(
                                    tracks = combined,
                                    trackCount = "${combined.size} tracks"
                                )
                                updatedPlaylist = nextPlaylist
                                s.copy(playlistDetails = nextPlaylist)
                            }
                            updatedPlaylist?.let { repository.savePlaylistToCache(it) }
                        }
                    }

                    is MusicScreen.Home -> {
                        homeFeedResetEpoch += 1L
                        loadMoreRecommendationsJob?.cancel()
                        loadMoreRecommendationsJob = null
                        loadMoreSpotlightJob?.cancel()
                        loadMoreSpotlightJob = null
                        crossPlaylistRefreshJob?.cancel()
                        crossPlaylistRefreshJob = null
                        spotlightHasUserLoadedMore = false
                        pullRefreshPage = 1
                        homeCatalogPage = 1
                        homeCatalogQueryIdx = 0
                        crossPlaylistCycle = 0

                        val resetSpotlight = st.spotlightTracks.take(8)
                        seenSpotlightVideoIds.clear()
                        resetSpotlight.mapNotNullTo(seenSpotlightVideoIds) { it.videoId }

                        _uiState.update { cur ->
                            cur.copy(
                                recBatches = emptyList(),
                                recLoadingMore = false,
                                recLoadMoreError = null,
                                recHasMore = true,
                                spotlightTracks = cur.spotlightTracks.take(8),
                                spotlightNextPage = 1,
                                spotlightHasMore = true,
                                spotlightLoadingMore = false,
                                spotlightLoadMoreError = null
                            )
                        }
                        val resetFeedKey = "${prefs.searchSource.apiValue}|${st.selectedMood}|${prefs.selectedLanguages.joinToString(",")}"
                        repository.updateCachedHomeFeed(resetFeedKey) { existing ->
                            existing.copy(
                                recBatches = emptyList(),
                                recNextPage = 1,
                                recHasMore = true,
                                spotlightTracks = existing.spotlightTracks.take(8),
                                spotlightNextPage = 1,
                                spotlightHasMore = true
                            )
                        }

                        activeUid()?.let { refreshCollaborativeRecommendations(it, forcePublish = false) }
                        val tasteProfile = withContext(Dispatchers.Default) { buildCurrentTasteProfile() }
                        if (st.songMixes.isEmpty() && st.homeSections.isEmpty()) {
                            homeRefreshCycle += 1
                            recentHomeShownVideoIds.clear()
                            recentHomeShownArtistIds.clear()
                            loadInitialDiscovery(bypassCache = true)
                            return@launch
                        }

                        discoveryJob?.cancel()
                        spotlightMetadataJob?.cancel()

                        homeRefreshCycle += 1
                        val cycle = homeRefreshCycle
                        val mood = st.selectedMood
                        val feedKey = "${prefs.searchSource.apiValue}|$mood|${prefs.selectedLanguages.joinToString(",")}"
                        lastLoadedFeedKey = feedKey
                        lastLoadedTasteSignature = tasteProfile.signature
                        lastLoadedHadPersonalization = tasteProfile.hasPersonalization

                        val previousVideoIds = withContext(Dispatchers.Default) {
                            buildSet {
                                st.songMixes.mapNotNullTo(this) { it.videoId }
                                st.homeSections.forEach { shelf ->
                                    shelf.items.forEach { item ->
                                        (item.videoId ?: item.playlistId ?: item.browseId)?.let(::add)
                                    }
                                }
                                st.spotlightTracks.mapNotNullTo(this) { it.videoId }
                                st.recBatches.forEach { batch -> batch.items.mapNotNullTo(this) { it.videoId } }
                                st.discoverSpotlight?.track?.videoId?.let(::add)
                            }
                        }
                        if (recentHomeShownVideoIds.size > 160) {
                            recentHomeShownVideoIds.clear()
                        }
                        recentHomeShownVideoIds.addAll(previousVideoIds)
                        val excludeVideoIdsSnapshot = recentHomeShownVideoIds.toSet()

                        val previousArtistIds = withContext(Dispatchers.Default) {
                            st.featuredArtists.mapNotNullTo(HashSet()) { it.browseId?.lowercase() }
                        }
                        if (recentHomeShownArtistIds.size > 80) {
                            recentHomeShownArtistIds.clear()
                        }
                        recentHomeShownArtistIds.addAll(previousArtistIds)
                        val excludeArtistIdsSnapshot = recentHomeShownArtistIds.toSet()

                        val seen = HashSet<String>()
                        val refreshedShelves = mutableListOf<MusicHomeShelf>()
                        val seedId = if (mood == "all") {
                            val pool = tasteProfile.seedVideoIds
                            if (pool.isNotEmpty()) {
                                pool[cycle % pool.size]
                            } else {
                                playerState.value.activeTrack?.videoId
                            }
                        } else null

                        repository.loadDiscoveryFeedProgressive(
                            source = prefs.searchSource,
                            seedVideoId = seedId,
                            mood = mood,
                            languages = prefs.selectedLanguages,
                            tasteProfile = tasteProfile,
                            bypassCache = true,
                            refreshIteration = cycle,
                            excludeVideoIds = excludeVideoIdsSnapshot,
                            excludeArtistIds = excludeArtistIdsSnapshot
                        ) { chunk ->
                            when (chunk) {
                                is MusicDiscoverSectionChunk.CachedFull -> Unit

                                is MusicDiscoverSectionChunk.SongMixesReady -> {
                                    val hiddenIds = effectiveHiddenIds()
                                    val cleanMixes = withContext(Dispatchers.Default) {
                                        chunk.songMixes.filter { item ->
                                            val vid = item.videoId
                                            vid != null && vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seen.add(vid)
                                        }
                                    }
                                    seenRecVideoIds.clear()
                                    seenRecVideoIds.addAll(seen)
                                    spotlightHasUserLoadedMore = false
                                    if (cleanMixes.isNotEmpty()) {
                                        _uiState.update { cur ->
                                            cur.copy(
                                                songMixes = cleanMixes,
                                                recBatches = emptyList(),
                                                recNextPage = chunk.nextPage,
                                                recHasMore = true,
                                                recError = null,
                                                recLoadMoreError = null,
                                                spotlightLoadMoreError = null,
                                                tasteSummary = tasteProfile.summarySubtitle
                                            )
                                        }
                                    }
                                }

                                is MusicDiscoverSectionChunk.FeaturedArtistsReady -> {
                                    if (chunk.featuredArtists.isNotEmpty()) {
                                        _uiState.update { cur ->
                                            cur.copy(featuredArtists = chunk.featuredArtists)
                                        }
                                    }
                                }

                                is MusicDiscoverSectionChunk.HomeShelfReady -> {
                                    val hiddenIds = effectiveHiddenIds()
                                    val cleanItems = withContext(Dispatchers.Default) {
                                        chunk.shelf.items.filter { item ->
                                            val vid = item.videoId
                                            if (vid != null) {
                                                vid !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(item) && seen.add(vid)
                                            } else {
                                                item.title.isNotBlank() && MusicApiClient.isAllowedOnHomeFeed(item)
                                            }
                                        }
                                    }
                                    seenRecVideoIds.addAll(seen)
                                    if (cleanItems.isNotEmpty()) {
                                        val cleanShelf = chunk.shelf.copy(items = cleanItems)
                                        refreshedShelves.removeAll { it.id == cleanShelf.id }
                                        refreshedShelves.add(cleanShelf)
                                        _uiState.update { cur ->
                                            val merged = cur.homeSections.toMutableList()
                                            val existingIdx = merged.indexOfFirst { it.id == cleanShelf.id }
                                            if (existingIdx >= 0) {
                                                merged[existingIdx] = cleanShelf
                                            } else {
                                                merged.add(cleanShelf)
                                            }
                                            val nextSpotlight = if (refreshedShelves.size == 1) {
                                                val playable = cleanItems.filter { it.videoId != null }.take(8)
                                                if (playable.isNotEmpty()) {
                                                    seenSpotlightVideoIds.clear()
                                                    playable.mapNotNullTo(seenSpotlightVideoIds) { it.videoId }
                                                    playable
                                                } else {
                                                    cur.spotlightTracks
                                                }
                                            } else {
                                                cur.spotlightTracks
                                            }
                                            cur.copy(
                                                homeSections = merged,
                                                spotlightTracks = nextSpotlight
                                            )
                                        }
                                    }
                                }

                                is MusicDiscoverSectionChunk.SpotlightReady -> {
                                    val hiddenIds = effectiveHiddenIds()
                                    val safeSpotlight = chunk.spotlight?.takeIf {
                                        it.track.videoId !in hiddenIds && MusicApiClient.isAllowedOnHomeFeed(it.track)
                                    }
                                    _uiState.update { cur ->
                                        val nextSpotlight = (
                                            refreshedShelves.firstOrNull()?.items?.filter { it.videoId != null }?.take(8)
                                                ?.takeIf { it.isNotEmpty() }
                                                ?: cur.songMixes.drop(6).take(8).ifEmpty { cur.songMixes.take(8) }
                                            )
                                        if (nextSpotlight.isNotEmpty()) {
                                            seenSpotlightVideoIds.clear()
                                            nextSpotlight.mapNotNullTo(seenSpotlightVideoIds) { it.videoId }
                                        }
                                        cur.copy(
                                            homeSections = if (refreshedShelves.isNotEmpty()) refreshedShelves.toList() else cur.homeSections,
                                            discoverSpotlight = safeSpotlight ?: cur.discoverSpotlight,
                                            spotlightTracks = nextSpotlight.ifEmpty { cur.spotlightTracks },
                                            spotlightNextPage = chunk.completedResponse.nextPage ?: 1,
                                            spotlightHasMore = true,
                                            spotlightLoadingMore = false,
                                            spotlightLoadMoreError = null
                                        )
                                    }
                                    val currentUi = _uiState.value
                                    pullRefreshPage = currentUi.recNextPage ?: 1
                                    repository.saveCachedHomeFeed(
                                        CachedHomeFeedSnapshot(
                                            feedKey = feedKey,
                                            discover = chunk.completedResponse.copy(
                                                songMixes = currentUi.songMixes,
                                                homeSections = currentUi.homeSections,
                                                featuredArtists = currentUi.featuredArtists,
                                                spotlight = currentUi.discoverSpotlight
                                            ),
                                            spotlightTracks = currentUi.spotlightTracks,
                                            spotlightNextPage = currentUi.spotlightNextPage,
                                            spotlightHasMore = currentUi.spotlightHasMore,
                                            recBatches = currentUi.recBatches,
                                            recNextPage = currentUi.recNextPage,
                                            recHasMore = currentUi.recHasMore,
                                            tasteSummary = currentUi.tasteSummary
                                        )
                                    )
                                    val spotlightTrack = currentUi.discoverSpotlight?.track ?: currentUi.songMixes.firstOrNull()
                                    if (spotlightTrack?.videoId != null && playerState.value.activeTrack == null) {
                                        loadSpotlightMetadata(spotlightTrack, bypassCache = true, feedKeyForCache = feedKey)
                                    }
                                    schedulePlayabilityPrecheck(
                                        isHome = true,
                                        candidates = listOfNotNull(currentUi.discoverSpotlight?.track) + currentUi.spotlightTracks + currentUi.songMixes
                                    )
                                    crossPlaylistCycle += 1
                                    scheduleCrossPlaylistRecommendations(
                                        mood = mood,
                                        prefs = prefs,
                                        bypassCache = true,
                                        iteration = crossPlaylistCycle
                                    )
                                }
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
        searchMoreJob?.cancel()
        suggestionJob?.cancel()
        searchOverflowBuffer = emptyList()
        searchFallbackStep = 0
        searchUsedContinuation = false
        searchCatalogPage = 1
        searchCatalogExhausted = false
        searchRanOfflineOnly = false
        _uiState.update {
            it.copy(
                isHeaderSearchOpen = false,
                searchQuery = "",
                submittedQuery = "",
                searchFilter = "",
                searchResults = emptyList(),
                searchLoading = false,
                searchLoadingMore = false,
                searchHasMore = false,
                searchContinuationToken = null,
                searchError = null,
                searchLoadMoreError = null,
                suggestions = emptyList(),
                showSuggestions = false
            )
        }
    }

    private fun buildOfflineSearchPool(): List<MusicSearchItem> {
        val lib = userLibraryRepository.state.value
        val disliked = lib.dislikedIds
        val seenVideoIds = HashSet<String>()
        val items = ArrayList<MusicSearchItem>(lib.offlineTracks.size + _uiState.value.deviceAudioTracks.size)
        for (offline in lib.offlineTracks) {
            val vid = offline.track.videoId
            if (vid.isBlank() || vid in disliked || !seenVideoIds.add(vid)) continue
            val base = offline.toHomeSearchItem()
            val art = resolveOfflineDisplayArtwork(offline, offlineDownloadManager.getLocalArtworkFile(vid))
            items.add(if (art.isNotBlank()) base.copy(thumbnail = art) else base)
        }
        for (device in _uiState.value.deviceAudioTracks) {
            val vid = device.track.videoId
            if (vid.isBlank() || vid in disliked || !seenVideoIds.add(vid)) continue
            items.add(device.toHomeSearchItem())
        }
        return items
    }

    fun onSearchQueryChanged(query: String) {
        val trimmed = query.trim()
        val parsedLink = com.sdmusic.app.data.deeplink.ExternalMusicLinkParser.parse(trimmed)
        val isUrlInput = parsedLink != null || com.sdmusic.app.data.deeplink.ExternalMusicLinkParser.looksLikeUrl(trimmed)
        _uiState.update {
            it.copy(
                searchQuery = query,
                showSuggestions = !isUrlInput && trimmed.length >= 2
            )
        }

        suggestionJob?.cancel()
        if (parsedLink != null || isUrlInput) {
            _uiState.update { it.copy(suggestions = emptyList(), showSuggestions = false) }
            return
        }
        if (trimmed.length < 2) {
            _uiState.update { it.copy(suggestions = emptyList(), showSuggestions = false) }
            if (trimmed.isEmpty()) {
                searchJob?.cancel()
                searchMoreJob?.cancel()
                searchOverflowBuffer = emptyList()
                searchFallbackStep = 0
                searchUsedContinuation = false
                searchCatalogPage = 1
                searchCatalogExhausted = false
                searchRanOfflineOnly = false
                _uiState.update {
                    it.copy(
                        submittedQuery = "",
                        searchResults = emptyList(),
                        searchLoading = false,
                        searchLoadingMore = false,
                        searchHasMore = false,
                        searchContinuationToken = null,
                        searchError = null,
                        searchLoadMoreError = null
                    )
                }
            }
            return
        }

        suggestionJob = viewModelScope.launch(vmErrorHandler) {
            val offlinePool = buildOfflineSearchPool()
            val localSuggestions = withContext(Dispatchers.Default) {
                buildOfflineSearchSuggestions(offlinePool, trimmed)
            }
            val isOfflineNow = _uiState.value.isOffline || !networkMonitor.checkCurrentConnectivity()
            if (isOfflineNow) {
                _uiState.update { it.copy(suggestions = localSuggestions) }
                return@launch
            }
            if (localSuggestions.isNotEmpty()) {
                _uiState.update { it.copy(suggestions = localSuggestions) }
            }
            delay(320L)
            val remoteList = try {
                repository.getSuggestions(trimmed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val mergedSuggestions = mergeSearchSuggestions(localSuggestions, remoteList)
            _uiState.update { it.copy(suggestions = mergedSuggestions) }
        }
    }

    private fun resolveAndSearchExternalLink(
        link: com.sdmusic.app.data.deeplink.ExternalMusicLink,
        filterOverride: String? = null
    ) {
        val filter = filterOverride ?: _uiState.value.searchFilter
        searchJob?.cancel()
        searchMoreJob?.cancel()
        searchOverflowBuffer = emptyList()
        searchFallbackStep = 0
        searchUsedContinuation = false
        searchCatalogPage = 1
        searchCatalogExhausted = false
        searchRanOfflineOnly = false
        _uiState.update { st ->
            val nextStack = when (st.currentScreen) {
                is MusicScreen.Search,
                is MusicScreen.SearchResults -> st.navStack.dropLast(1) + MusicScreen.SearchResults(link.rawUrl)
                else -> st.navStack + MusicScreen.SearchResults(link.rawUrl)
            }
            st.copy(
                submittedQuery = link.rawUrl,
                searchFilter = filter,
                searchLoading = true,
                searchLoadingMore = false,
                searchHasMore = false,
                searchContinuationToken = null,
                searchError = null,
                searchLoadMoreError = null,
                showSuggestions = false,
                isHeaderSearchOpen = false,
                navStack = nextStack
            )
        }

        searchJob = viewModelScope.launch(vmErrorHandler) {
            val resolved = try {
                repository.resolveExternalMusicLink(link)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            if (resolved == null) {
                _uiState.update {
                    it.copy(
                        searchLoading = false,
                        searchResults = emptyList(),
                        searchError = ErrorMapper.toUiError(
                            Exception("Could not read song details from this link."),
                            fallbackMessage = "Could not read song details from this link. Try searching by song name.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
                return@launch
            }

            val directItem = resolved.youtubeVideoId?.let { videoId ->
                MusicSearchItem(
                    type = MusicItemType.SONG,
                    videoId = videoId,
                    title = resolved.title.ifBlank { "Shared Track" },
                    subtitle = resolved.artist.ifBlank { "YouTube" },
                    artists = resolved.artist
                        .split(',')
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .map { MusicArtistRef(name = it) },
                    duration = resolved.durationText,
                    thumbnail = resolved.thumbnail.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
                )
            }

            val queryToSearch = resolved.searchQuery
            if (queryToSearch.isNotBlank() && !queryToSearch.equals("Shared Track", ignoreCase = true)) {
                val related = runCatching {
                    repository.search(
                        query = queryToSearch,
                        source = preferences.value.searchSource,
                        filter = if (filter == "videos") "videos" else "songs"
                    ).results
                }.getOrDefault(emptyList())
                val merged = buildList {
                    if (directItem != null) add(directItem)
                    related.forEach { item ->
                        if (directItem == null || item.videoId != directItem.videoId) {
                            add(item)
                        }
                    }
                }
                if (merged.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            submittedQuery = queryToSearch,
                            searchResults = merged,
                            searchLoading = false,
                            searchHasMore = false,
                            searchError = null
                        )
                    }
                    if (resolved.platformLabel.isNotBlank()) {
                        showNotice("Found from ${resolved.platformLabel} link")
                    }
                    return@launch
                }
            }

            if (directItem != null) {
                _uiState.update {
                    it.copy(
                        submittedQuery = resolved.searchQuery.ifBlank { resolved.title },
                        searchResults = listOf(directItem),
                        searchLoading = false,
                        searchHasMore = false,
                        searchError = null
                    )
                }
                showNotice("Found from YouTube link")
            } else {
                _uiState.update {
                    it.copy(
                        searchLoading = false,
                        searchResults = emptyList(),
                        searchError = ErrorMapper.toUiError(
                            Exception("No matching song found for this link."),
                            fallbackMessage = "No matching song found for this link.",
                            isOnline = networkMonitor.checkCurrentConnectivity()
                        )
                    )
                }
            }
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
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.recordSearchQuery(q)
        }
        _uiState.update { st ->
            val resultsRoute = MusicScreen.SearchResults(q)
            val nextStack = when (st.currentScreen) {
                is MusicScreen.Search,
                is MusicScreen.SearchResults -> st.navStack.dropLast(1) + resultsRoute
                else -> st.navStack + resultsRoute
            }
            st.copy(
                searchQuery = q,
                showSuggestions = false,
                isHeaderSearchOpen = false,
                navStack = nextStack
            )
        }
        executeSearch(q, keepSuggestionsOpen = false)
    }

    fun removeSearchHistoryItem(query: String) {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.removeSearchHistoryItem(query)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.clearSearchHistory()
            showNotice("History cleared")
        }
    }

    fun executeSearch(
        query: String,
        filterOverride: String? = null,
        bypassCache: Boolean = false,
        keepSuggestionsOpen: Boolean = false
    ) {
        val cleanQ = query.trim()
        if (cleanQ.isEmpty()) return
        com.sdmusic.app.data.deeplink.ExternalMusicLinkParser.parse(cleanQ)?.let { externalLink ->
            resolveAndSearchExternalLink(externalLink, filterOverride = filterOverride)
            return
        }
        val filter = filterOverride ?: _uiState.value.searchFilter
        val source = preferences.value.searchSource

        searchJob?.cancel()
        searchMoreJob?.cancel()
        searchOverflowBuffer = emptyList()
        searchFallbackStep = 0
        searchUsedContinuation = false
        searchCatalogPage = 1
        searchCatalogExhausted = false
        searchRanOfflineOnly = false
        _uiState.update {
            it.copy(
                submittedQuery = cleanQ,
                searchFilter = filter,
                searchLoading = true,
                searchLoadingMore = false,
                searchHasMore = false,
                searchContinuationToken = null,
                searchError = null,
                searchLoadMoreError = null,
                showSuggestions = if (keepSuggestionsOpen) it.showSuggestions else false
            )
        }

        searchJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val hiddenIds = effectiveHiddenIds()
                val offlinePool = buildOfflineSearchPool()
                val offlineMatches = withContext(Dispatchers.Default) {
                    indexOfflineTracksForSearch(
                        offlineItems = offlinePool,
                        query = cleanQ,
                        filter = filter,
                        source = source
                    ).filter { it.videoId == null || it.videoId !in hiddenIds }
                }
                val isOfflineNow = _uiState.value.isOffline || !networkMonitor.checkCurrentConnectivity()
                if (isOfflineNow && (offlinePool.isNotEmpty() || offlineMatches.isNotEmpty())) {
                    searchRanOfflineOnly = true
                    val rankedOffline = withContext(Dispatchers.Default) {
                        rankSearchResults(offlineMatches, cleanQ, filter)
                    }
                    val initialPage = rankedOffline.take(SEARCH_PAGE_SIZE)
                    searchOverflowBuffer = if (rankedOffline.size > SEARCH_PAGE_SIZE) {
                        rankedOffline.drop(SEARCH_PAGE_SIZE)
                    } else {
                        emptyList()
                    }
                    _uiState.update {
                        it.copy(
                            searchResults = initialPage,
                            searchLoading = false,
                            searchLoadingMore = false,
                            searchHasMore = searchOverflowBuffer.isNotEmpty(),
                            searchContinuationToken = null,
                            searchError = null,
                            searchLoadMoreError = null
                        )
                    }
                    return@launch
                }

                val isAllYtmFilter = source == MusicSearchSource.YTMUSIC &&
                    (filter.isEmpty() || filter.equals("all", ignoreCase = true))
                val supportsSongRelated = filter.isEmpty() ||
                    filter.equals("all", ignoreCase = true) ||
                    filter.equals("songs", ignoreCase = true) ||
                    filter.equals("videos", ignoreCase = true)
                var res: MusicSearchResponse? = null
                var songsSupplement: MusicSearchResponse? = null
                var catalogMatches: List<MusicApiClient.GaanaSongMatch> = emptyList()
                var primaryError: Exception? = null
                coroutineScope {
                    val catalogDeferred = if (supportsSongRelated) {
                        async {
                            withTimeoutOrNull(3_500L) {
                                runCatching { repository.searchPlayableFallbackTracks(cleanQ, limit = 15, page = 1) }.getOrNull()
                            }.orEmpty()
                        }
                    } else {
                        null
                    }
                    val allDeferred = async {
                        try {
                            repository.search(cleanQ, source, filter, bypassCache)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            primaryError = e
                            null
                        }
                    }
                    val songsDeferred = if (isAllYtmFilter) {
                        async {
                            runCatching { repository.search(cleanQ, source, "songs", bypassCache) }.getOrNull()
                        }
                    } else {
                        null
                    }
                    res = allDeferred.await()
                    songsSupplement = songsDeferred?.await()
                    catalogMatches = catalogDeferred?.await().orEmpty()
                }
                if (supportsSongRelated) {
                    searchCatalogPage = 2
                    searchCatalogExhausted = catalogMatches.isEmpty()
                }
                if (res == null && songsSupplement == null && catalogMatches.isEmpty()) {
                    if (offlineMatches.isNotEmpty()) {
                        searchRanOfflineOnly = true
                        val rankedOffline = withContext(Dispatchers.Default) {
                            rankSearchResults(offlineMatches, cleanQ, filter)
                        }
                        val initialPage = rankedOffline.take(SEARCH_PAGE_SIZE)
                        searchOverflowBuffer = if (rankedOffline.size > SEARCH_PAGE_SIZE) {
                            rankedOffline.drop(SEARCH_PAGE_SIZE)
                        } else {
                            emptyList()
                        }
                        _uiState.update {
                            it.copy(
                                searchResults = initialPage,
                                searchLoading = false,
                                searchLoadingMore = false,
                                searchHasMore = searchOverflowBuffer.isNotEmpty(),
                                searchContinuationToken = null,
                                searchError = null,
                                searchLoadMoreError = null
                            )
                        }
                        return@launch
                    }
                    throw (primaryError ?: IllegalStateException("Search failed. Please try again."))
                }

                val combinedResults = buildList {
                    res?.results?.let(::addAll)
                    songsSupplement?.results?.let(::addAll)
                }
                val mergedWithOffline = mergeOnlineAndOfflineSearchResults(
                    onlineResults = combinedResults,
                    offlineMatches = offlineMatches
                )
                val rankedDirect = withContext(Dispatchers.Default) {
                    val visible = mergedWithOffline.filter { it.videoId == null || it.videoId !in hiddenIds }
                    rankSearchResults(visible, cleanQ, filter)
                }
                val catalogItems = if (supportsSongRelated && catalogMatches.isNotEmpty()) {
                    catalogMatches.map { it.toCatalogSearchItem() }
                } else {
                    emptyList()
                }
                val rankedWithRelated = if (supportsSongRelated) {
                    val cleanPlayableCount = rankedDirect.count { item ->
                        (item.type == MusicItemType.SONG || item.type == MusicItemType.VIDEO) &&
                            !isSearchCompilationOrVariant(item.title)
                    }
                    if (cleanPlayableCount < SEARCH_PAGE_SIZE) {
                        val seedVideoId = rankedDirect.firstOrNull {
                            (it.type == MusicItemType.SONG || it.type == MusicItemType.VIDEO) &&
                                !it.videoId.isNullOrBlank()
                        }?.videoId
                        val related = if (!seedVideoId.isNullOrBlank()) {
                            withTimeoutOrNull(2_800L) {
                                runCatching { repository.getSongDetails(seedVideoId).related }.getOrNull()
                            }.orEmpty()
                        } else {
                            emptyList()
                        }
                        mergeRankedWithRelatedSongs(rankedDirect, related, hiddenIds)
                    } else {
                        rankedDirect
                    }
                } else {
                    rankedDirect
                }
                val ranked = mergeCatalogIntoSearchResults(rankedWithRelated, catalogItems, hiddenIds)

                val effectiveContinuation = res?.continuationToken?.takeIf { it.isNotBlank() }
                    ?: songsSupplement?.continuationToken?.takeIf { it.isNotBlank() }
                if (songsSupplement != null && effectiveContinuation == null) {
                    searchUsedContinuation = true
                }
                val initialPage = ranked.take(SEARCH_PAGE_SIZE)
                searchOverflowBuffer = if (ranked.size > SEARCH_PAGE_SIZE) {
                    ranked.drop(SEARCH_PAGE_SIZE)
                } else {
                    emptyList()
                }
                val canLoadMore = searchOverflowBuffer.isNotEmpty() ||
                    (res?.hasMore == true) ||
                    (songsSupplement?.hasMore == true) ||
                    !effectiveContinuation.isNullOrBlank() ||
                    (supportsSongRelated && !searchCatalogExhausted)
                _uiState.update {
                    it.copy(
                        searchResults = initialPage,
                        searchLoading = false,
                        searchLoadingMore = false,
                        searchHasMore = canLoadMore,
                        searchContinuationToken = effectiveContinuation,
                        searchError = null,
                        searchLoadMoreError = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        searchLoading = false,
                        searchLoadingMore = false,
                        searchHasMore = false,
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

    fun loadMoreSearchResults() {
        val st = _uiState.value
        if (st.searchLoading || st.searchLoadingMore || !st.searchHasMore) return
        val cleanQ = st.submittedQuery.ifBlank { st.searchQuery }.trim()
        if (cleanQ.isEmpty()) return
        val filter = st.searchFilter
        val source = preferences.value.searchSource

        searchMoreJob?.cancel()
        _uiState.update { it.copy(searchLoadingMore = true, searchLoadMoreError = null) }

        searchMoreJob = viewModelScope.launch(vmErrorHandler) {
            try {
                val existingKeys = st.searchResults.mapTo(HashSet()) { searchItemKey(it) }
                val existingTitleArtists = st.searchResults.mapTo(HashSet()) { catalogTitleArtistKey(it) }
                val collected = mutableListOf<MusicSearchItem>()

                val hiddenIds = effectiveHiddenIds()

                // 1. Drain buffered ranked items first
                if (searchOverflowBuffer.isNotEmpty()) {
                    val remaining = mutableListOf<MusicSearchItem>()
                    for (item in searchOverflowBuffer) {
                        if (item.videoId != null && item.videoId in hiddenIds) continue
                        val key = searchItemKey(item)
                        if (collected.size < SEARCH_PAGE_SIZE) {
                            if (existingKeys.add(key)) {
                                existingTitleArtists.add(catalogTitleArtistKey(item))
                                collected.add(item)
                            }
                        } else {
                            remaining.add(item)
                        }
                    }
                    searchOverflowBuffer = remaining
                }

                if (searchRanOfflineOnly) {
                    _uiState.update { current ->
                        val currentKeys = current.searchResults.mapTo(HashSet()) { searchItemKey(it) }
                        val safeAppend = collected.filter { currentKeys.add(searchItemKey(it)) }
                        current.copy(
                            searchResults = current.searchResults + safeAppend,
                            searchLoadingMore = false,
                            searchHasMore = searchOverflowBuffer.isNotEmpty(),
                            searchLoadMoreError = null
                        )
                    }
                    return@launch
                }

                // 2. Fetch real continuations / fallback pages if needed
                var token = st.searchContinuationToken
                var attempts = 0
                val supportsSongFallback = filter.isEmpty() || filter == "all" || filter == "songs" || filter == "videos"

                while (collected.size < SEARCH_PAGE_SIZE && attempts < 3) {
                    attempts++
                    val moreResp: MusicSearchResponse? = when {
                        !token.isNullOrBlank() -> {
                            runCatching { repository.searchMore(cleanQ, source, filter, token) }.getOrNull()
                        }
                        !searchUsedContinuation -> {
                            searchUsedContinuation = true
                            runCatching { repository.searchMore(cleanQ, source, filter, null) }.getOrNull()
                        }
                        supportsSongFallback && searchFallbackStep < SEARCH_FALLBACK_SUFFIXES.size -> {
                            val suffix = SEARCH_FALLBACK_SUFFIXES[searchFallbackStep++]
                            val fallbackFilter = if (filter.isEmpty()) "songs" else filter
                            runCatching { repository.search("$cleanQ $suffix", source, fallbackFilter, bypassCache = true) }.getOrNull()
                        }
                        else -> null
                    }

                    if (moreResp == null) break

                    token = moreResp.continuationToken
                    val freshRanked = withContext(Dispatchers.Default) {
                        val visible = moreResp.results.filter { it.videoId == null || it.videoId !in hiddenIds }
                        rankSearchResults(visible, cleanQ, filter)
                    }
                    val overflow = mutableListOf<MusicSearchItem>()
                    for (item in freshRanked) {
                        val key = searchItemKey(item)
                        if (!existingKeys.add(key)) continue
                        existingTitleArtists.add(catalogTitleArtistKey(item))
                        if (collected.size < SEARCH_PAGE_SIZE) {
                            collected.add(item)
                        } else {
                            overflow.add(item)
                        }
                    }
                    if (overflow.isNotEmpty()) {
                        searchOverflowBuffer = searchOverflowBuffer + overflow
                    }

                    if (token == null && searchUsedContinuation &&
                        (!supportsSongFallback || searchFallbackStep >= SEARCH_FALLBACK_SUFFIXES.size)
                    ) {
                        break
                    }
                }

                // 3. Unlimited playable catalog pagination when YouTube results are exhausted or short
                if (collected.size < SEARCH_PAGE_SIZE && supportsSongFallback && !searchCatalogExhausted) {
                    val catalogPage = searchCatalogPage
                    val catalogMore = withTimeoutOrNull(4_500L) {
                        runCatching { repository.searchPlayableFallbackTracks(cleanQ, limit = 20, page = catalogPage) }.getOrNull()
                    }.orEmpty()
                    if (catalogMore.isEmpty()) {
                        searchCatalogExhausted = true
                    } else {
                        searchCatalogPage = catalogPage + 1
                        val overflow = mutableListOf<MusicSearchItem>()
                        for (match in catalogMore) {
                            val item = match.toCatalogSearchItem()
                            val vid = item.videoId ?: continue
                            if (vid in hiddenIds) continue
                            val key = searchItemKey(item)
                            val taKey = catalogTitleArtistKey(item)
                            if (taKey in existingTitleArtists) continue
                            if (!existingKeys.add(key)) continue
                            existingTitleArtists.add(taKey)
                            if (collected.size < SEARCH_PAGE_SIZE) {
                                collected.add(item)
                            } else {
                                overflow.add(item)
                            }
                        }
                        if (overflow.isNotEmpty()) {
                            searchOverflowBuffer = searchOverflowBuffer + overflow
                        }
                    }
                }

                val hasMoreNext = searchOverflowBuffer.isNotEmpty() ||
                    !token.isNullOrBlank() ||
                    !searchUsedContinuation ||
                    (supportsSongFallback && (searchFallbackStep < SEARCH_FALLBACK_SUFFIXES.size || !searchCatalogExhausted))

                _uiState.update { current ->
                    val currentKeys = current.searchResults.mapTo(HashSet()) { searchItemKey(it) }
                    val safeAppend = collected.filter { currentKeys.add(searchItemKey(it)) }
                    current.copy(
                        searchResults = current.searchResults + safeAppend,
                        searchLoadingMore = false,
                        searchHasMore = hasMoreNext && (safeAppend.isNotEmpty() || !token.isNullOrBlank() || (supportsSongFallback && !searchCatalogExhausted)),
                        searchContinuationToken = token,
                        searchLoadMoreError = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        searchLoadingMore = false,
                        searchLoadMoreError = ErrorMapper.toUiError(
                            e,
                            fallbackMessage = "Unable to load more search results.",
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
        openPlayerOnPlay: Boolean = true,
        parentId: String? = null,
        parentTitle: String? = null
    ) {
        when (item.type) {
            MusicItemType.ALBUM -> {
                val bid = item.browseId
                if (bid.isNullOrBlank()) showErrorNotice("Album unavailable")
                else openAlbum(bid, item.title)
            }
            MusicItemType.ARTIST -> {
                val bid = item.browseId
                if (bid.isNullOrBlank()) showErrorNotice("Artist unavailable")
                else openArtist(bid, item.title)
            }
            MusicItemType.PLAYLIST -> {
                val pid = item.playlistId ?: item.browseId?.removePrefix("VL")
                if (pid.isNullOrBlank()) showErrorNotice("Playlist unavailable")
                else openPlaylist(pid, item.title)
            }
            MusicItemType.SONG, MusicItemType.VIDEO -> {
                val track = item.toQueueTrack()
                if (track == null || isTrackHidden(track.videoId)) {
                    showErrorNotice("Track unavailable")
                    return
                }
                if (playerState.value.activeTrack?.videoId == track.videoId &&
                    (parentId == null || playerState.value.activeParentId == parentId)
                ) {
                    val label = if (playerController.isPlayingOrStartingPlayback()) "pause playback" else "play music"
                    runPlaybackControlOrWarn(label) {
                        playerController.togglePlayPause()
                        if (openPlayerOnPlay && autoOpenPlayerOnPlay) openNowPlaying()
                    }
                    return
                }
                runPlaybackControlOrWarn("play a different song") {
                    val hiddenIds = effectiveHiddenIds()
                    if (contextQueue.size <= 16) {
                        val qTracks = contextQueue.mapNotNull { it.toQueueTrack() }
                            .filter { it.videoId !in hiddenIds }
                            .ifEmpty { listOf(track) }
                        val idx = qTracks.indexOfFirst { it.videoId == track.videoId }.takeIf { it >= 0 } ?: 0
                        playerController.loadAndPlayTrack(
                            track,
                            qTracks,
                            idx,
                            parentId = parentId,
                            parentTitle = parentTitle
                        )
                        if (openPlayerOnPlay && autoOpenPlayerOnPlay) openNowPlaying()
                    } else {
                        viewModelScope.launch(vmErrorHandler) {
                            val (qTracks, idx) = withContext(Dispatchers.Default) {
                                val mapped = contextQueue.mapNotNull { it.toQueueTrack() }
                                    .filter { it.videoId !in hiddenIds }
                                    .ifEmpty { listOf(track) }
                                val foundIdx = mapped.indexOfFirst { it.videoId == track.videoId }.takeIf { it >= 0 } ?: 0
                                mapped to foundIdx
                            }
                            playerController.loadAndPlayTrack(
                                track,
                                qTracks,
                                idx,
                                parentId = parentId,
                                parentTitle = parentTitle
                            )
                            if (openPlayerOnPlay && autoOpenPlayerOnPlay) openNowPlaying()
                        }
                    }
                }
            }
        }
    }

    fun playAllSongMixes() {
        val mixes = _uiState.value.songMixes
        if (mixes.isEmpty()) {
            showErrorNotice("No playable tracks")
            return
        }
        val hiddenIds = effectiveHiddenIds()
        val moodId = _uiState.value.selectedMood
        val moodTitle = HOME_MOOD_CHIPS.firstOrNull { it.id == moodId }?.label ?: "Mix"
        viewModelScope.launch(vmErrorHandler) {
            val tracks = withContext(Dispatchers.Default) {
                mixes.mapNotNull { it.toQueueTrack() }.filter { it.videoId !in hiddenIds }
            }
            playTracksQueue(
                tracks = tracks,
                startIndex = 0,
                openPlayer = true,
                parentId = ActiveSourceKeys.mix(moodId),
                parentTitle = moodTitle
            )
        }
    }

    fun playTracksQueue(
        tracks: List<QueueTrack>,
        startIndex: Int = 0,
        openPlayer: Boolean = true,
        playlistContext: PlaylistIntent? = null,
        parentId: String? = null,
        parentTitle: String? = null
    ) {
        val hiddenIds = effectiveHiddenIds()
        val targetTrack = tracks.getOrNull(startIndex)
        val filtered = tracks.filter { it.videoId !in hiddenIds }
        if (filtered.isEmpty()) {
            showErrorNotice("No playable tracks")
            return
        }
        val resolvedIdx = if (targetTrack != null) {
            filtered.indexOfFirst { it.videoId == targetTrack.videoId }.takeIf { it >= 0 }
                ?: startIndex.coerceIn(0, filtered.lastIndex)
        } else {
            startIndex.coerceIn(0, filtered.lastIndex)
        }
        if (playlistContext != null && playlistContext.hasConstraints) {
            playerController.setActivePlaylistContext(playlistContext)
        } else {
            playerController.clearActivePlaylistContext()
        }
        runPlaybackControlOrWarn("play a different song") {
            playerController.loadAndPlayTrack(
                filtered[resolvedIdx],
                filtered,
                resolvedIdx,
                parentId = parentId,
                parentTitle = parentTitle
            )
            if (openPlayer && autoOpenPlayerOnPlay) openNowPlaying()
        }
    }

    fun playNext(item: MusicSearchItem) {
        val track = item.toQueueTrack()
        if (track == null || isTrackHidden(track.videoId)) {
            showErrorNotice("Can't queue item")
            return
        }
        playerController.playTrackNext(track)
        showNotice("Playing next")
    }

    fun addToQueue(item: MusicSearchItem) {
        val track = item.toQueueTrack()
        if (track == null || isTrackHidden(track.videoId)) {
            showErrorNotice("Can't queue item")
            return
        }
        playerController.addTrackToQueue(track)
        showNotice("Added to queue")
    }

    private val analyticsPrefs by lazy {
        runCatching {
            offlineDownloadManager.appContext.getSharedPreferences(
                "sd_music_analytics_prefs",
                Context.MODE_PRIVATE
            )
        }.getOrNull()
    }

    private fun loadPersistedAnalyticsRange(): AnalyticsTimeRange {
        val savedName = runCatching {
            analyticsPrefs?.getString("analytics_time_range", null)
        }.getOrNull()
        return AnalyticsTimeRange.entries.firstOrNull { it.name == savedName }
            ?: AnalyticsTimeRange.LAST_7_DAYS
    }

    private val _analyticsRange = MutableStateFlow(loadPersistedAnalyticsRange())
    val analyticsRange: StateFlow<AnalyticsTimeRange> = _analyticsRange.asStateFlow()

    private val _analyticsPeriodOffset = MutableStateFlow(0)
    val analyticsPeriodOffset: StateFlow<Int> = _analyticsPeriodOffset.asStateFlow()

    fun flushPendingPlayDuration(useDetachedScope: Boolean = false) {
        val videoId = durationTrackerVideoId
        val pendingMs = durationTrackerPendingMs
        if (videoId.isNullOrBlank() || pendingMs <= 0L) return
        durationTrackerPendingMs = 0L
        if (useDetachedScope) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { flushPlayDuration(videoId, pendingMs) }
            }
        } else {
            viewModelScope.launch(vmErrorHandler) {
                flushPlayDuration(videoId, pendingMs)
            }
        }
    }

    private fun selectRootTab(tab: MusicScreen) {
        _uiState.update { st ->
            val nextStack = if (preserveNowPlayingInStack && st.navStack.any { it is MusicScreen.NowPlaying }) {
                listOf(MusicScreen.NowPlaying, tab)
            } else {
                listOf(tab)
            }
            if (st.navStack == nextStack) st else st.copy(navStack = nextStack)
        }
    }

    private fun withPreservedNowPlaying(
        stack: List<MusicScreen>,
        keepPlayer: Boolean
    ): List<MusicScreen> {
        val clean = stack.filterNot { it is MusicScreen.NowPlaying }.ifEmpty { listOf(MusicScreen.Home) }
        return if (keepPlayer) listOf(MusicScreen.NowPlaying) + clean else clean
    }

    fun openHomeTab() {
        selectRootTab(MusicScreen.Home)
    }

    fun openMixTab() {
        selectRootTab(MusicScreen.Mix)
    }

    fun openAnalyticsTab() {
        selectRootTab(MusicScreen.Analytics)
    }

    fun setAnalyticsRange(range: AnalyticsTimeRange) {
        if (_analyticsRange.value != range) {
            _analyticsRange.value = range
            _analyticsPeriodOffset.value = 0
            runCatching {
                analyticsPrefs?.edit()?.putString("analytics_time_range", range.name)?.apply()
            }
        }
    }

    fun stepAnalyticsPeriod(delta: Int) {
        if (_analyticsRange.value == AnalyticsTimeRange.ALL_TIME) return
        _analyticsPeriodOffset.update { (it + delta).coerceAtLeast(0) }
    }

    fun searchForQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        openSearchScreen()
        onSearchQueryChanged(clean)
        submitSearch(clean)
    }

    private val _openDownloadsToken = MutableStateFlow(0)
    val openDownloadsToken: StateFlow<Int> = _openDownloadsToken.asStateFlow()

    private val _scrollToActiveTrackToken = MutableStateFlow(0)
    val scrollToActiveTrackToken: StateFlow<Int> = _scrollToActiveTrackToken.asStateFlow()

    private val _libraryFocusTarget = MutableStateFlow(LibraryFocusTarget())
    val libraryFocusTarget: StateFlow<LibraryFocusTarget> = _libraryFocusTarget.asStateFlow()

    fun openLibraryTab() {
        selectRootTab(MusicScreen.Library)
    }

    fun openDownloadsSection() {
        val nextToken = maxOf(_libraryFocusTarget.value.token, _openDownloadsToken.value) + 1
        _libraryFocusTarget.value = LibraryFocusTarget(
            filter = LibraryFilter.DOWNLOADS,
            token = nextToken
        )
        _openDownloadsToken.value = nextToken
        selectRootTab(MusicScreen.Library)
    }

    fun openPlayingTrackSourcePlaylist() {
        val pState = playerState.value
        val track = pState.activeTrack ?: return
        val parentId = pState.activeParentId?.trim()
        val parentTitle = pState.activeParentTitle

        val keepPlayer = preserveNowPlayingInStack &&
            _uiState.value.navStack.any { it is MusicScreen.NowPlaying }
        val baseStack = _uiState.value.navStack
            .filterNot { it is MusicScreen.NowPlaying }
            .ifEmpty { listOf(MusicScreen.Home) }
        val nextLibraryToken = maxOf(_libraryFocusTarget.value.token, _openDownloadsToken.value) + 1

        if (parentId.isNullOrBlank()) {
            fallbackOpenPlayingTrackSource(track, pState, baseStack, nextLibraryToken, keepPlayer)
            return
        }

        when {
            parentId.startsWith("pl:") -> {
                val cleanId = parentId.removePrefix("pl:").removePrefix("VL").trim()
                if (cleanId.isBlank()) {
                    fallbackOpenPlayingTrackSource(track, pState, baseStack, nextLibraryToken, keepPlayer)
                    return
                }
                val isCurated = MoodActivityPlaylists.ALL.any { it.id == cleanId }
                if (!isCurated && !MusicApiClient.isValidPlaylistId(cleanId)) {
                    fallbackOpenPlayingTrackSource(track, pState, baseStack, nextLibraryToken, keepPlayer)
                    return
                }
                val existingIdx = baseStack.indexOfLast {
                    it is MusicScreen.Playlist && it.playlistId.removePrefix("VL").trim() == cleanId
                }
                if (existingIdx >= 0) {
                    val trimmedStack = baseStack.take(existingIdx + 1)
                    val cachedPlaylist = _uiState.value.playlistDetails
                    val isSameCached = cachedPlaylist?.playlistId?.removePrefix("VL")?.trim() == cleanId
                    if (isSameCached && cachedPlaylist.tracks.isNotEmpty()) {
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(trimmedStack, keepPlayer),
                                showSuggestions = false
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(trimmedStack.dropLast(1), keepPlayer),
                                showSuggestions = false
                            )
                        }
                        openPlaylist(cleanId, parentTitle, forceRefresh = isSameCached)
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            navStack = withPreservedNowPlaying(baseStack, keepPlayer),
                            showSuggestions = false
                        )
                    }
                    openPlaylist(cleanId, parentTitle)
                }
                _scrollToActiveTrackToken.update { it + 1 }
            }

            parentId.startsWith("upl:") -> {
                val uplId = parentId.removePrefix("upl:").trim()
                when {
                    libraryState.value.playlists.any { it.id == uplId } ||
                        (uplId.isNotBlank() && libraryState.value.playlists.isEmpty()) -> {
                        // Also keep target playlist open when playlists are still syncing after refresh/restart.
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                                showSuggestions = false
                            )
                        }
                        _libraryFocusTarget.value = LibraryFocusTarget(
                            filter = LibraryFilter.PLAYLISTS,
                            userPlaylistId = uplId,
                            targetVideoId = track.videoId,
                            token = nextLibraryToken
                        )
                    }
                    else -> {
                        fallbackOpenPlayingTrackSource(track, pState, baseStack, nextLibraryToken, keepPlayer)
                    }
                }
            }

            parentId.startsWith("yt:") -> {
                val targetYtId = if (parentId == ActiveSourceKeys.YOUTUBE_LIKED) {
                    "LM"
                } else {
                    parentId.removePrefix("yt:").removePrefix("VL").trim()
                }
                val ytPlaylist = youTubeLibraryState.value.playlists.firstOrNull {
                    it.id.removePrefix("VL") == targetYtId
                } ?: youTubeLibraryState.value.selectedPlaylist?.takeIf {
                    it.id.removePrefix("VL") == targetYtId
                }
                when {
                    ytPlaylist != null -> {
                        val needsReload = youTubeLibraryState.value.selectedPlaylist?.id != ytPlaylist.id ||
                            (youTubeLibraryState.value.selectedPlaylistTracks.isEmpty() && !youTubeLibraryState.value.isLoadingTracks)
                        if (needsReload) {
                            openYouTubePlaylist(ytPlaylist)
                        }
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                                showSuggestions = false
                            )
                        }
                        _libraryFocusTarget.value = LibraryFocusTarget(
                            filter = LibraryFilter.PLAYLISTS,
                            keepYouTubePlaylistOpen = true,
                            targetVideoId = track.videoId,
                            token = nextLibraryToken
                        )
                    }
                    targetYtId == "LM" && !ytAccessToken.isNullOrBlank() -> {
                        val likedSummary = YouTubePlaylistSummary(
                            id = "LM",
                            title = parentTitle?.takeIf(String::isNotBlank) ?: "Liked Music"
                        )
                        openYouTubePlaylist(likedSummary)
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                                showSuggestions = false
                            )
                        }
                        _libraryFocusTarget.value = LibraryFocusTarget(
                            filter = LibraryFilter.PLAYLISTS,
                            keepYouTubePlaylistOpen = true,
                            targetVideoId = track.videoId,
                            token = nextLibraryToken
                        )
                    }
                    targetYtId != "LM" && targetYtId.isNotBlank() && !ytAccessToken.isNullOrBlank() -> {
                        val summary = YouTubePlaylistSummary(
                            id = targetYtId,
                            title = parentTitle?.takeIf(String::isNotBlank) ?: "Playlist"
                        )
                        openYouTubePlaylist(summary)
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                                showSuggestions = false
                            )
                        }
                        _libraryFocusTarget.value = LibraryFocusTarget(
                            filter = LibraryFilter.PLAYLISTS,
                            keepYouTubePlaylistOpen = true,
                            targetVideoId = track.videoId,
                            token = nextLibraryToken
                        )
                    }
                    targetYtId != "LM" && MusicApiClient.isValidPlaylistId(targetYtId) -> {
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(baseStack, keepPlayer),
                                showSuggestions = false
                            )
                        }
                        openPlaylist(targetYtId, parentTitle)
                        _scrollToActiveTrackToken.update { it + 1 }
                    }
                    else -> {
                        fallbackOpenPlayingTrackSource(track, pState, baseStack, nextLibraryToken, keepPlayer)
                    }
                }
            }

            parentId.startsWith("alb:") -> {
                val browseId = parentId.removePrefix("alb:").trim()
                if (!MusicApiClient.isValidBrowseId(browseId)) {
                    fallbackOpenPlayingTrackSource(track, pState, baseStack, nextLibraryToken, keepPlayer)
                    return
                }
                val existingIdx = baseStack.indexOfLast { it is MusicScreen.Album && it.browseId == browseId }
                if (existingIdx >= 0) {
                    val trimmedStack = baseStack.take(existingIdx + 1)
                    val cachedAlbum = _uiState.value.albumDetails
                    val isSameCached = cachedAlbum?.browseId == browseId
                    if (isSameCached && cachedAlbum.tracks.isNotEmpty()) {
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(trimmedStack, keepPlayer),
                                showSuggestions = false
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(trimmedStack.dropLast(1), keepPlayer),
                                showSuggestions = false
                            )
                        }
                        openAlbum(browseId, parentTitle, forceRefresh = isSameCached)
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            navStack = withPreservedNowPlaying(baseStack, keepPlayer),
                            showSuggestions = false
                        )
                    }
                    openAlbum(browseId, parentTitle)
                }
                _scrollToActiveTrackToken.update { it + 1 }
            }

            parentId.startsWith("art:") -> {
                val browseId = parentId.removePrefix("art:").trim()
                if (!MusicApiClient.isValidBrowseId(browseId)) {
                    fallbackOpenPlayingTrackSource(track, pState, baseStack, nextLibraryToken, keepPlayer)
                    return
                }
                val existingIdx = baseStack.indexOfLast { it is MusicScreen.Artist && it.browseId == browseId }
                if (existingIdx >= 0) {
                    val trimmedStack = baseStack.take(existingIdx + 1)
                    val cachedArtist = _uiState.value.artistDetails
                    val isSameCached = cachedArtist?.browseId == browseId
                    if (isSameCached && cachedArtist.topSongs.isNotEmpty()) {
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(trimmedStack, keepPlayer),
                                showSuggestions = false
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                navStack = withPreservedNowPlaying(trimmedStack.dropLast(1), keepPlayer),
                                showSuggestions = false
                            )
                        }
                        openArtist(browseId, parentTitle, forceRefresh = isSameCached)
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            navStack = withPreservedNowPlaying(baseStack, keepPlayer),
                            showSuggestions = false
                        )
                    }
                    openArtist(browseId, parentTitle)
                }
                _scrollToActiveTrackToken.update { it + 1 }
            }

            parentId == ActiveSourceKeys.LIKED -> {
                _uiState.update {
                    it.copy(
                        navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                        showSuggestions = false
                    )
                }
                _libraryFocusTarget.value = LibraryFocusTarget(
                    filter = LibraryFilter.LIKED,
                    targetVideoId = track.videoId,
                    token = nextLibraryToken
                )
            }

            parentId == ActiveSourceKeys.DOWNLOADS -> {
                _uiState.update {
                    it.copy(
                        navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                        showSuggestions = false
                    )
                }
                _libraryFocusTarget.value = LibraryFocusTarget(
                    filter = LibraryFilter.DOWNLOADS,
                    targetVideoId = track.videoId,
                    token = nextLibraryToken
                )
            }

            parentId == ActiveSourceKeys.HISTORY -> {
                _uiState.update {
                    it.copy(
                        navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                        showSuggestions = false
                    )
                }
                _libraryFocusTarget.value = LibraryFocusTarget(
                    filter = LibraryFilter.HISTORY,
                    targetVideoId = track.videoId,
                    token = nextLibraryToken
                )
            }

            parentId.startsWith("mix:") || parentId == ActiveSourceKeys.SONG_MIXES -> {
                if (parentId.startsWith("mix:")) {
                    val moodId = parentId.removePrefix("mix:").trim()
                    if (moodId.isNotBlank() && _uiState.value.selectedMood != moodId) {
                        selectMood(moodId)
                    }
                }
                _uiState.update {
                    it.copy(
                        navStack = withPreservedNowPlaying(listOf(MusicScreen.Home), keepPlayer),
                        showSuggestions = false
                    )
                }
                _scrollToActiveTrackToken.update { it + 1 }
            }

            else -> {
                fallbackOpenPlayingTrackSource(track, pState, baseStack, nextLibraryToken, keepPlayer)
            }
        }
    }

    private fun fallbackOpenPlayingTrackSource(
        track: QueueTrack,
        pState: MusicPlayerUiState,
        baseStack: List<MusicScreen>,
        nextLibraryToken: Int,
        keepPlayer: Boolean
    ) {
        val albumBrowseId = pState.songDetails?.album?.browseId?.trim()
        val albumTitle = pState.songDetails?.album?.name
        val containingUserPlaylist = libraryState.value.playlists.firstOrNull { pl ->
            pl.tracks.any { it.videoId == track.videoId }
        }
        val artistRef = pState.songDetails?.artists?.firstOrNull { ref ->
            val id = ref.browseId?.trim()
            !id.isNullOrBlank() && MusicApiClient.isValidBrowseId(id)
        }
        val artistBrowseId = artistRef?.browseId?.trim()

        when {
            !albumBrowseId.isNullOrBlank() && MusicApiClient.isValidBrowseId(albumBrowseId) -> {
                _uiState.update {
                    it.copy(
                        navStack = withPreservedNowPlaying(baseStack, keepPlayer),
                        showSuggestions = false
                    )
                }
                openAlbum(albumBrowseId, albumTitle)
                _scrollToActiveTrackToken.update { it + 1 }
            }
            containingUserPlaylist != null -> {
                _uiState.update {
                    it.copy(
                        navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                        showSuggestions = false
                    )
                }
                _libraryFocusTarget.value = LibraryFocusTarget(
                    filter = LibraryFilter.PLAYLISTS,
                    userPlaylistId = containingUserPlaylist.id,
                    targetVideoId = track.videoId,
                    token = nextLibraryToken
                )
            }
            track.videoId in libraryState.value.likedIds -> {
                _uiState.update {
                    it.copy(
                        navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                        showSuggestions = false
                    )
                }
                _libraryFocusTarget.value = LibraryFocusTarget(
                    filter = LibraryFilter.LIKED,
                    targetVideoId = track.videoId,
                    token = nextLibraryToken
                )
            }
            track.videoId in libraryState.value.offlineIds -> {
                _uiState.update {
                    it.copy(
                        navStack = withPreservedNowPlaying(listOf(MusicScreen.Library), keepPlayer),
                        showSuggestions = false
                    )
                }
                _libraryFocusTarget.value = LibraryFocusTarget(
                    filter = LibraryFilter.DOWNLOADS,
                    targetVideoId = track.videoId,
                    token = nextLibraryToken
                )
            }
            !artistBrowseId.isNullOrBlank() -> {
                _uiState.update {
                    it.copy(
                        navStack = withPreservedNowPlaying(baseStack, keepPlayer),
                        showSuggestions = false
                    )
                }
                openArtist(artistBrowseId, artistRef?.name ?: track.artist)
                _scrollToActiveTrackToken.update { it + 1 }
            }
            else -> {
                showNotice("This song is not playing from a playlist")
            }
        }
    }

    fun refreshDownloadNotification() {
        offlineDownloadManager.refreshSystemNotification(force = true)
    }

    fun openSearchScreen() {
        _uiState.update { st ->
            if (st.currentScreen is MusicScreen.Search) st
            else st.copy(navStack = st.navStack + MusicScreen.Search, isHeaderSearchOpen = false)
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
                        if (added) "Added to Liked"
                        else "Removed from Liked"
                    )
                }.onFailure {
                    showErrorNotice("Saved locally · Sync failed")
                }
            } else {
                showNotice(if (added) "Added to Liked" else "Removed from Liked")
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
                showNotice("Disliked")
                if (playerState.value.activeTrack?.videoId == track.videoId) {
                    playerController.playNextTrack()
                }
            } else {
                showNotice("Dislike removed")
            }
        }
    }

    fun downloadOrDeleteTrack(track: QueueTrack) {
        viewModelScope.launch(vmErrorHandler) {
            if (track.videoId in libraryState.value.offlineIds) {
                offlineDownloadManager.deleteDownload(track.videoId)
                showNotice("Download removed")
                return@launch
            }
            val existingTask = downloadTasks.value[track.videoId]
            if (existingTask?.status == DownloadStatus.DOWNLOADING || existingTask?.status == DownloadStatus.QUEUED) {
                showNotice("Already queued")
                return@launch
            }
            if (existingTask?.status == DownloadStatus.PAUSED) {
                offlineDownloadManager.resumeDownload(track.videoId)
                showNotice("Download resumed")
                return@launch
            }
            showNotice("Queued for download")
            val activeStreams = playerState.value.streamData
                ?.takeIf { it.videoId == track.videoId && !playerState.value.isPlayingOffline }
                ?.streams
                .orEmpty()
            offlineDownloadManager.enqueueTrack(track, preferredStreams = activeStreams)
        }
    }

    fun pauseDownload(videoId: String) {
        offlineDownloadManager.pauseDownload(videoId)
    }

    fun resumeDownload(videoId: String) {
        offlineDownloadManager.resumeDownload(videoId)
    }

    fun cancelDownload(videoId: String) {
        offlineDownloadManager.cancelDownload(videoId)
    }

    fun pauseAllDownloads() {
        offlineDownloadManager.pauseAll()
    }

    fun resumeAllDownloads() {
        offlineDownloadManager.resumeAll()
    }

    fun cancelAllDownloads() {
        offlineDownloadManager.cancelAll()
    }

    fun deleteDownloads(tracks: List<QueueTrack>) {
        val targets = tracks.distinctBy { it.videoId }
            .filter { it.videoId in libraryState.value.offlineIds }
        if (targets.isEmpty()) return
        viewModelScope.launch(vmErrorHandler) {
            targets.forEach { track ->
                offlineDownloadManager.deleteDownload(track.videoId)
            }
            if (targets.size == 1) {
                showNotice("Download removed")
            } else {
                showNotice("Removed ${targets.size} downloads")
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
                    .onSuccess { showNotice("Playlist created") }
                    .onFailure {
                        showErrorNotice("Saved locally · Sync failed")
                    }
            } else {
                showNotice("Playlist created")
            }
        }
    }

    fun savePlaylistToLibrary(title: String, tracks: List<QueueTrack>) {
        viewModelScope.launch(vmErrorHandler) {
            val session = authClient.currentSession()
            val saved = userLibraryRepository.savePlaylist(title, tracks, session)
            val uid = activeUid()
            if (uid != null) {
                firestoreUserDataRepository.savePlaylistFull(uid, saved.playlist)
                    .onFailure {
                        showErrorNotice("Saved locally · Sync failed")
                        return@launch
                    }
            }
            val msg = when {
                saved.alreadyExisted && saved.addedTracksCount > 0 ->
                    "+${saved.addedTracksCount} added"
                saved.alreadyExisted ->
                    "Already saved"
                else ->
                    "Saved to Library"
            }
            showNotice(msg)
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        viewModelScope.launch(vmErrorHandler) {
            val session = authClient.currentSession()
            userLibraryRepository.renamePlaylist(playlistId, newName, session)
            val uid = activeUid()
            if (uid != null) {
                firestoreUserDataRepository.renamePlaylist(uid, playlistId, newName)
                    .onFailure {
                        showErrorNotice("Renamed locally · Sync failed")
                        return@launch
                    }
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
                    .onFailure {
                        showErrorNotice("Deleted locally · Sync failed")
                        return@launch
                    }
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
                        .onFailure {
                            showErrorNotice("Saved locally · Sync failed")
                            return@launch
                        }
                }
                showNotice("Added to $playlistName")
            } else {
                showNotice("Already in $playlistName")
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, videoId: String) {
        viewModelScope.launch(vmErrorHandler) {
            val session = authClient.currentSession()
            userLibraryRepository.removeTrackFromPlaylist(playlistId, videoId, session)
            activeUid()?.let { uid ->
                firestoreUserDataRepository.removeTrackFromPlaylist(uid, playlistId, videoId)
                    .onFailure {
                        showErrorNotice("Removed locally · Sync failed")
                        return@launch
                    }
            }
            showNotice("Removed from playlist")
        }
    }

    fun clearHistory() {
        viewModelScope.launch(vmErrorHandler) {
            val session = authClient.currentSession()
            userLibraryRepository.clearHistory(session)
            activeUid()?.let { uid ->
                firestoreUserDataRepository.clearHistory(uid)
            }
            showNotice("History cleared")
        }
    }

    fun syncLibraryWithCloud() {
        viewModelScope.launch(vmErrorHandler) {
            val user = authClient.currentUser()
            if (user == null || user.id.isBlank()) {
                showNotice("Sign in to sync")
                return@launch
            }
            val uid = user.id
            userLibraryRepository.setCloudSyncStatus(
                isSyncing = true,
                statusText = "Syncing library & settings with Cloud..."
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
                val mergedUnplayable = userLibraryRepository.applyTrackAudioStatusesFromFirebase(
                    statusMap = snapshot.unplayableVideoIds.associateWith { TrackAudioStatusDoc.STATUS_UNPLAYABLE },
                    ownerUid = uid
                )
                failedVideoIdSet.addAll(mergedUnplayable)
                purgeHiddenTracksFromUiAndQueue()
                preferencesRepository.setFavoriteTrackIds(snapshot.likedTracks.mapTo(HashSet()) { it.videoId })
                val remoteSettings = snapshot.settings
                if (remoteSettings == null) {
                    val currentPrefs = preferencesRepository.preferencesFlow.first()
                    val localEditMs = maxOf(
                        lastLocalPreferencesEditMs,
                        preferencesRepository.getLocalPreferencesUpdatedAtMs()
                    )
                    firestoreUserDataRepository.savePreferences(
                        uid,
                        currentPrefs,
                        user.displayName,
                        updatedAtMs = if (localEditMs > 0L) localEditMs else System.currentTimeMillis()
                    )
                } else {
                    val currentPrefs = preferencesRepository.preferencesFlow.first()
                    val localEditMs = maxOf(
                        lastLocalPreferencesEditMs,
                        preferencesRepository.getLocalPreferencesUpdatedAtMs()
                    )
                    lastLocalPreferencesEditMs = localEditMs
                    val hasLocalSaved = preferencesRepository.hasSavedLocalPreferences()
                    val unTimestampedRemoteOverLocal =
                        localEditMs == 0L && remoteSettings.updatedAtMs == 0L && hasLocalSaved
                    val isStaleSnapshot = unTimestampedRemoteOverLocal ||
                        isCloudPreferencesSnapshotStale(
                            localUpdatedAtMs = localEditMs,
                            remoteUpdatedAtMs = remoteSettings.updatedAtMs
                        )
                    val mergedCloudPrefs = mergeRemotePreferences(currentPrefs, remoteSettings)
                    if (!isStaleSnapshot && !currentPrefs.sameSettingsAs(mergedCloudPrefs)) {
                        preferencesRepository.applyCloudPreferences(
                            cloud = mergedCloudPrefs,
                            cloudUpdatedAtMs = remoteSettings.updatedAtMs
                        )
                    } else if (localEditMs > remoteSettings.updatedAtMs || unTimestampedRemoteOverLocal) {
                        firestoreUserDataRepository.savePreferences(
                            uid,
                            currentPrefs,
                            user.displayName,
                            updatedAtMs = if (localEditMs > 0L) localEditMs else System.currentTimeMillis()
                        )
                    }
                }
                startObservingCloudAccount(uid)
                showNotice("Synced")
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Cloud sync failed"
                userLibraryRepository.setCloudSyncStatus(
                    isSyncing = false,
                    statusText = "Saved locally · Cloud sync failed",
                    syncError = msg
                )
                showErrorNotice(msg)
            }
        }
    }

    fun setNowPlayingStyle(style: NowPlayingStyle) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setNowPlayingStyle(style, editedAtMs = editMs)
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setAppIconStyle(style: AppIconStyle) {
        val appContext = offlineDownloadManager.appContext
        if (preferences.value.appIconStyle == style &&
            com.sdmusic.app.core.platform.AppIconSwitcher.isStyleActive(appContext, style)
        ) {
            showNotice("Already using ${style.label}")
            return
        }
        val editMs = beginLocalPreferencesEdit()
        com.sdmusic.app.core.platform.AppIconSwitcher.apply(appContext, style)
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setAppIconStyle(style, editedAtMs = editMs)
            showNotice("Icon set to ${style.label}")
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setLyricsStyle(style: LyricsStyle) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setLyricsStyle(style, editedAtMs = editMs)
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setAnimatedLyricsBackground(enabled: Boolean) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setAnimatedLyricsBackground(enabled, editedAtMs = editMs)
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setPulseToTheBeat(enabled: Boolean) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setPulseToTheBeat(enabled, editedAtMs = editMs)
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setEndlessQueue(enabled: Boolean) {
        val editMs = beginLocalPreferencesEdit()
        playerController.setEndlessQueue(enabled)
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setEndlessQueue(enabled, editedAtMs = editMs)
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        val editMs = beginLocalPreferencesEdit()
        playerController.setSkipSilenceEnabled(enabled)
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setSkipSilenceEnabled(enabled, editedAtMs = editMs)
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setStrictPlaylistMatch(enabled: Boolean) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setStrictPlaylistMatch(enabled, editedAtMs = editMs)
            showNotice(
                if (enabled) "Strict match on"
                else "Strict match off"
            )
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setKeepPlaybackWhenAppClosed(enabled: Boolean) {
        val editMs = beginLocalPreferencesEdit()
        com.sdmusic.app.data.prefs.MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(
            offlineDownloadManager.appContext,
            enabled,
            commit = true
        )
        com.sdmusic.app.player.SdMusicPlaybackService.onBackgroundPlaybackSettingChanged(
            offlineDownloadManager.appContext,
            enabled
        )
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setKeepPlaybackWhenAppClosed(enabled, editedAtMs = editMs)
            showNotice(
                if (enabled) "Background play on"
                else "Background play off"
            )
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setAutoSaveSongsEnabled(enabled: Boolean) {
        val currentMode = preferences.value.autoSaveSongsMode
        playerController.setAutoSaveSongsConfig(enabled, currentMode)
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setAutoSaveSongsEnabled(enabled)
            showNotice(
                if (enabled) "Auto save on"
                else "Auto save off"
            )
        }
    }

    fun setAutoSaveSongsMode(mode: AutoSaveSongsMode) {
        val currentEnabled = preferences.value.autoSaveSongsEnabled
        playerController.setAutoSaveSongsConfig(currentEnabled, mode)
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setAutoSaveSongsMode(mode)
        }
    }

    fun setPreferredAudioQuality(kbps: Int) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setPreferredAudioQuality(kbps, editedAtMs = editMs)
            showNotice("Quality: $kbps kbps")
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun setMainLyricsProvider(provider: LyricsProviderPreference) {
        val editMs = beginLocalPreferencesEdit()
        viewModelScope.launch(vmErrorHandler) {
            preferencesRepository.setMainLyricsProvider(provider, editedAtMs = editMs)
            playerState.value.activeTrack?.videoId?.let { vid ->
                userLibraryRepository.unmarkLyricsDeleted(vid)
                activeUid()?.let { uid -> firestoreUserDataRepository.unmarkLyricsDeleted(uid, vid) }
            }
            playerController.setLyricsProvider(provider, reloadNow = true)
            showNotice("Lyrics: ${provider.label}")
            persistPreferencesToCloudIfSignedIn(updatedAtMs = editMs)
        }
    }

    fun deleteLyricsForTrack(videoId: String) {
        viewModelScope.launch(vmErrorHandler) {
            userLibraryRepository.markLyricsDeleted(videoId)
            activeUid()?.let { uid -> firestoreUserDataRepository.markLyricsDeleted(uid, videoId) }
            if (playerState.value.activeTrack?.videoId == videoId) {
                playerController.deleteCurrentTrackLyrics()
            }
            showNotice("Lyrics deleted")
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
        if (isTrackHidden(track.videoId)) {
            showErrorNotice("Track unavailable")
            return
        }
        runPlaybackControlOrWarn("start a different song") {
            playerController.startRadioFromTrack(track)
            if (autoOpenPlayerOnPlay) openNowPlaying()
            showNotice("Starting radio")
        }
    }

    fun playNextTrack(track: QueueTrack) {
        if (isTrackHidden(track.videoId)) {
            showErrorNotice("Track unavailable")
            return
        }
        playerController.playTrackNext(track)
        showNotice("Playing next")
    }

    fun addTrackToQueueDirect(track: QueueTrack) {
        if (isTrackHidden(track.videoId)) {
            showErrorNotice("Track unavailable")
            return
        }
        playerController.addTrackToQueue(track)
        showNotice("Added to queue")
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

    companion object {
        internal const val GUEST_STARTUP_ZERO_SEEK_THRESHOLD_MS = ListenTogetherSessionManager.GUEST_STARTUP_ZERO_CLAMP_MS
        private const val SEARCH_PAGE_SIZE = 12

        internal fun isCloudPreferencesSnapshotStale(
            localUpdatedAtMs: Long,
            remoteUpdatedAtMs: Long
        ): Boolean = localUpdatedAtMs > 0L && remoteUpdatedAtMs <= localUpdatedAtMs

        internal fun mergeRemotePreferences(
            currentPrefs: MusicUserPreferences,
            remoteSettings: CloudUserSettings
        ): MusicUserPreferences {
            val fields = remoteSettings.presentFields
            fun has(field: String): Boolean = fields == null || field in fields
            val remote = remoteSettings.prefs
            return currentPrefs.copy(
                searchSource = if (has("searchSource")) remote.searchSource else currentPrefs.searchSource,
                selectedLanguages = if (has("selectedLanguages")) remote.selectedLanguages else currentPrefs.selectedLanguages,
                preferredAudioQuality = if (has("preferredAudioQuality")) remote.preferredAudioQuality else currentPrefs.preferredAudioQuality,
                themeMode = if (has("themeMode")) remote.themeMode else currentPrefs.themeMode,
                appMode = if (has("appMode")) remote.appMode else currentPrefs.appMode,
                nowPlayingStyle = if (has("nowPlayingStyle")) remote.nowPlayingStyle else currentPrefs.nowPlayingStyle,
                appIconStyle = if (has("appIconStyle")) remote.appIconStyle else currentPrefs.appIconStyle,
                lyricsStyle = if (has("lyricsStyle")) remote.lyricsStyle else currentPrefs.lyricsStyle,
                animatedLyricsBackground = if (has("animatedLyricsBackground")) remote.animatedLyricsBackground else currentPrefs.animatedLyricsBackground,
                pulseToTheBeat = if (has("pulseToTheBeat")) remote.pulseToTheBeat else currentPrefs.pulseToTheBeat,
                endlessQueue = if (has("endlessQueue")) remote.endlessQueue else currentPrefs.endlessQueue,
                strictPlaylistMatch = if (remoteSettings.hasStrictPlaylistMatch && has("strictPlaylistMatch")) {
                    remote.strictPlaylistMatch
                } else {
                    currentPrefs.strictPlaylistMatch
                },
                keepPlaybackWhenAppClosed = if (remoteSettings.hasKeepPlaybackWhenAppClosed && has("keepPlaybackWhenAppClosed")) {
                    remote.keepPlaybackWhenAppClosed
                } else {
                    currentPrefs.keepPlaybackWhenAppClosed
                },
                mainLyricsProvider = if (has("mainLyricsProvider")) remote.mainLyricsProvider else currentPrefs.mainLyricsProvider,
                skipSilenceEnabled = if (remoteSettings.hasSkipSilenceEnabled && has("skipSilenceEnabled")) {
                    remote.skipSilenceEnabled
                } else {
                    currentPrefs.skipSilenceEnabled
                }
            )
        }

        internal fun guestStartupInitialPositionMs(targetPosMs: Long): Long =
            ListenTogetherSessionManager.guestStartupInitialPositionMs(targetPosMs)

        internal fun shouldApplyGuestSeekCorrection(
            streamLoading: Boolean,
            isBuffering: Boolean
        ): Boolean = ListenTogetherSessionManager.shouldApplyGuestSeekCorrection(
            streamLoading = streamLoading,
            isBuffering = isBuffering
        )
        private val SEARCH_FALLBACK_SUFFIXES = listOf("songs", "hits", "official audio", "live")
        private val PUNCT_REGEX = Regex("[^\\p{L}\\p{N}\\s]+")
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val SEARCH_COMPILATION_REGEX = Regex(
            "\\b(nonstop|non-stop|jukebox|mashup|1 hour|2 hour|3 hour|full album|audio jukebox|back to back|ringtone|status video)\\b",
            RegexOption.IGNORE_CASE
        )
        private val SEARCH_VARIANT_REGEX = Regex(
            "\\b(slowed|reverb|8d|nightcore|karaoke|instrumental|sped up)\\b",
            RegexOption.IGNORE_CASE
        )

        internal fun searchItemKey(item: MusicSearchItem): String =
            "${item.type.name}_${item.videoId ?: item.browseId ?: item.playlistId ?: item.title.lowercase()}"

        internal fun MusicApiClient.GaanaSongMatch.toCatalogSearchItem(): MusicSearchItem {
            val cleanArtist = artists.trim()
            val formattedDuration = durationSeconds?.takeIf { it > 0 }?.let { sec ->
                val m = sec / 60
                val s = sec % 60
                "$m:${s.toString().padStart(2, '0')}"
            }
            return MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = trackId.trim(),
                title = title.trim(),
                subtitle = cleanArtist,
                artists = if (cleanArtist.isNotEmpty()) listOf(MusicArtistRef(cleanArtist)) else emptyList(),
                album = album.trim().takeIf { it.isNotEmpty() }?.let { MusicAlbumRef(it) },
                duration = formattedDuration,
                durationSeconds = durationSeconds?.takeIf { it > 0 },
                thumbnail = artworkUrl.trim()
            )
        }

        internal fun catalogTitleArtistKey(item: MusicSearchItem): String {
            val normTitle = item.title.lowercase().replace(Regex("[^a-z0-9\\u0980-\\u09FF\\u0900-\\u097F]+"), " ").trim()
            val normArtist = (item.artists.firstOrNull()?.name ?: item.subtitle)
                .split(",", "&", "·", "•")
                .firstOrNull()
                .orEmpty()
                .lowercase()
                .replace(Regex("[^a-z0-9\\u0980-\\u09FF\\u0900-\\u097F]+"), " ")
                .trim()
            return "$normTitle|$normArtist"
        }

        internal fun mergeCatalogIntoSearchResults(
            primary: List<MusicSearchItem>,
            catalog: List<MusicSearchItem>,
            hiddenIds: Set<String>
        ): List<MusicSearchItem> {
            if (catalog.isEmpty()) return primary
            val seenKeys = primary.mapTo(HashSet()) { searchItemKey(it) }
            val seenTitleArtists = primary.mapTo(HashSet()) { catalogTitleArtistKey(it) }
            val additions = catalog.filter { item ->
                val vid = item.videoId ?: return@filter false
                vid !in hiddenIds &&
                    seenTitleArtists.add(catalogTitleArtistKey(item)) &&
                    seenKeys.add(searchItemKey(item))
            }
            return if (additions.isEmpty()) primary else primary + additions
        }

        internal fun isSearchCompilationOrVariant(title: String): Boolean =
            SEARCH_COMPILATION_REGEX.containsMatchIn(title) || SEARCH_VARIANT_REGEX.containsMatchIn(title)

        internal fun mergeRankedWithRelatedSongs(
            rankedDirect: List<MusicSearchItem>,
            relatedSongs: List<MusicSearchItem>,
            hiddenIds: Set<String>
        ): List<MusicSearchItem> {
            if (relatedSongs.isEmpty()) return rankedDirect
            val cleanDirectPlayables = rankedDirect.filter { item ->
                (item.type == MusicItemType.SONG || item.type == MusicItemType.VIDEO) &&
                    !isSearchCompilationOrVariant(item.title)
            }
            val cleanDirectKeys = cleanDirectPlayables.mapTo(HashSet()) { searchItemKey(it) }
            val existingKeys = rankedDirect.mapTo(HashSet()) { searchItemKey(it) }
            val existingVideoIds = rankedDirect.mapNotNullTo(HashSet()) { it.videoId }

            val cleanRelated = relatedSongs.filter { item ->
                val vid = item.videoId ?: return@filter false
                (item.type == MusicItemType.SONG || item.type == MusicItemType.VIDEO) &&
                    vid !in hiddenIds &&
                    !isSearchCompilationOrVariant(item.title) &&
                    vid !in existingVideoIds &&
                    searchItemKey(item) !in existingKeys
            }
            if (cleanRelated.isEmpty()) return rankedDirect

            val remainingDirect = rankedDirect.filter { searchItemKey(it) !in cleanDirectKeys }
            val out = ArrayList<MusicSearchItem>(rankedDirect.size + cleanRelated.size)
            val seenOutKeys = HashSet<String>()
            fun appendUnique(items: List<MusicSearchItem>) {
                for (item in items) {
                    if (seenOutKeys.add(searchItemKey(item))) {
                        out.add(item)
                    }
                }
            }
            appendUnique(cleanDirectPlayables)
            appendUnique(cleanRelated)
            appendUnique(remainingDirect)
            return out
        }

        internal fun normalizeSearchText(raw: String): String =
            raw.lowercase()
                .replace(PUNCT_REGEX, " ")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()

        /**
         * Organizes search results so that songs matching the searched artist or song name
         * appear at the top, prioritizing relevant playable tracks while deduplicating entries.
         */
        internal fun rankSearchResults(
            items: List<MusicSearchItem>,
            query: String,
            filter: String = ""
        ): List<MusicSearchItem> {
            if (items.isEmpty()) return emptyList()
            val seen = HashSet<String>()
            val deduped = items.filter { seen.add(searchItemKey(it)) }
            val queryNorm = normalizeSearchText(query)
            if (queryNorm.isEmpty()) return deduped

            val queryTokens = queryNorm.split(' ').filter { it.isNotEmpty() }
            val cleanFilter = filter.trim().lowercase()
            val prioritizeSongs = cleanFilter.isEmpty() || cleanFilter == "all" ||
                cleanFilter == "songs" || cleanFilter == "videos"
            val queryAsksCompilation = SEARCH_COMPILATION_REGEX.containsMatchIn(queryNorm)
            val queryAsksVariant = SEARCH_VARIANT_REGEX.containsMatchIn(queryNorm)

            return deduped.withIndex()
                .sortedWith(
                    compareByDescending<IndexedValue<MusicSearchItem>> { (idx, item) ->
                        scoreSearchItem(
                            item = item,
                            queryNorm = queryNorm,
                            queryTokens = queryTokens,
                            prioritizeSongs = prioritizeSongs,
                            cleanFilter = cleanFilter,
                            queryAsksCompilation = queryAsksCompilation,
                            queryAsksVariant = queryAsksVariant,
                            originalIndex = idx
                        )
                    }.thenBy { it.index }
                )
                .map { it.value }
        }

        private fun scoreSearchItem(
            item: MusicSearchItem,
            queryNorm: String,
            queryTokens: List<String>,
            prioritizeSongs: Boolean,
            cleanFilter: String,
            queryAsksCompilation: Boolean,
            queryAsksVariant: Boolean,
            originalIndex: Int
        ): Int {
            var score = 0

            // 1. Item type priority
            if (prioritizeSongs) {
                score += when (item.type) {
                    MusicItemType.SONG -> 5000
                    MusicItemType.VIDEO -> 4000
                    MusicItemType.ARTIST -> 1500
                    MusicItemType.ALBUM -> 1200
                    MusicItemType.PLAYLIST -> 800
                }
            } else {
                val matchesExplicitFilter = when (cleanFilter) {
                    "albums" -> item.type == MusicItemType.ALBUM
                    "artists", "channels" -> item.type == MusicItemType.ARTIST
                    "playlists" -> item.type == MusicItemType.PLAYLIST
                    else -> false
                }
                if (matchesExplicitFilter) score += 5000
            }

            // 2. Title, Artist & Album relevance
            val titleNorm = normalizeSearchText(item.title)
            val artistList = item.artists.map { normalizeSearchText(it.name) }.filter { it.isNotEmpty() }
            val artistsNorm = artistList.joinToString(" ").ifEmpty { normalizeSearchText(item.subtitle) }
            val subtitleNorm = normalizeSearchText(item.subtitle)
            val albumNorm = item.album?.name?.let(::normalizeSearchText).orEmpty()

            when {
                titleNorm == queryNorm -> score += 2600
                titleNorm.startsWith(queryNorm) -> score += 1700
                titleNorm.contains(queryNorm) -> score += 1200
            }

            when {
                artistList.any { it == queryNorm } || artistsNorm == queryNorm -> score += 2300
                artistList.any { it.startsWith(queryNorm) || it.contains(queryNorm) } ||
                    artistsNorm.contains(queryNorm) ||
                    subtitleNorm.contains(queryNorm) -> score += 1500
            }

            if (albumNorm.isNotEmpty()) {
                when {
                    albumNorm == queryNorm -> score += 1100
                    albumNorm.contains(queryNorm) -> score += 700
                }
            }

            if (queryTokens.isNotEmpty()) {
                val titleHits = queryTokens.count { titleNorm.contains(it) }
                val artistHits = queryTokens.count { artistsNorm.contains(it) || subtitleNorm.contains(it) }
                val albumHits = if (albumNorm.isNotEmpty()) queryTokens.count { albumNorm.contains(it) } else 0
                val combinedHits = queryTokens.count {
                    titleNorm.contains(it) || artistsNorm.contains(it) || subtitleNorm.contains(it) || albumNorm.contains(it)
                }
                if (combinedHits == queryTokens.size) {
                    score += 900
                }
                score += titleHits * 260 + artistHits * 240 + albumHits * 120
                if (queryTokens.size >= 2 && titleHits > 0 && artistHits > 0) {
                    score += 600
                }
            }

            // 3. Quality & clean track preference
            if (!queryAsksCompilation && SEARCH_COMPILATION_REGEX.containsMatchIn(item.title)) {
                score -= 900
            }
            if (!queryAsksVariant && SEARCH_VARIANT_REGEX.containsMatchIn(item.title)) {
                score -= 350
            }

            // Subtle tie-breaker keeping provider's relevance order among equal matches
            score += (100 - originalIndex).coerceAtLeast(0)
            return score
        }

        internal fun indexOfflineTracksForSearch(
            offlineItems: List<MusicSearchItem>,
            query: String,
            filter: String = "",
            source: MusicSearchSource = MusicSearchSource.YTMUSIC
        ): List<MusicSearchItem> {
            if (offlineItems.isEmpty()) return emptyList()
            val queryNorm = normalizeSearchText(query)
            if (queryNorm.isEmpty()) return emptyList()
            val queryTokens = queryNorm.split(' ').filter { it.isNotEmpty() }
            val cleanFilter = filter.trim().lowercase()
            val allowsSongs = when (cleanFilter) {
                "", "all", "songs" -> true
                "videos" -> source == MusicSearchSource.YOUTUBE
                else -> false
            }
            if (!allowsSongs) return emptyList()

            return offlineItems.filter { item ->
                if (item.type != MusicItemType.SONG && item.type != MusicItemType.VIDEO) return@filter false
                val titleNorm = normalizeSearchText(item.title)
                val artistNames = item.artists.map { normalizeSearchText(it.name) }.filter { it.isNotEmpty() }
                val artistsNorm = artistNames.joinToString(" ").ifEmpty { normalizeSearchText(item.subtitle) }
                val subtitleNorm = normalizeSearchText(item.subtitle)
                val albumNorm = item.album?.name?.let(::normalizeSearchText).orEmpty()
                val directMatch = titleNorm.contains(queryNorm) ||
                    artistsNorm.contains(queryNorm) ||
                    subtitleNorm.contains(queryNorm) ||
                    (albumNorm.isNotEmpty() && albumNorm.contains(queryNorm))
                if (directMatch) return@filter true
                queryTokens.isNotEmpty() && queryTokens.all { token ->
                    titleNorm.contains(token) ||
                        artistsNorm.contains(token) ||
                        subtitleNorm.contains(token) ||
                        (albumNorm.isNotEmpty() && albumNorm.contains(token))
                }
            }
        }

        internal fun buildOfflineSearchSuggestions(
            offlineItems: List<MusicSearchItem>,
            query: String,
            limit: Int = 6
        ): List<String> {
            val queryNorm = normalizeSearchText(query)
            if (offlineItems.isEmpty() || queryNorm.isEmpty()) return emptyList()
            val matched = indexOfflineTracksForSearch(offlineItems, query, filter = "")
            if (matched.isEmpty()) return emptyList()
            val candidates = LinkedHashMap<String, String>()
            fun addCandidate(raw: String) {
                val clean = raw.trim()
                if (clean.isBlank()) return
                val norm = normalizeSearchText(clean)
                if (norm.contains(queryNorm) || queryNorm.split(' ').all { it.isNotEmpty() && norm.contains(it) }) {
                    candidates.putIfAbsent(clean.lowercase(), clean)
                }
            }
            matched.forEach { item ->
                addCandidate(item.title)
                item.artists.forEach { addCandidate(it.name) }
                addCandidate(item.subtitle)
                item.album?.name?.let(::addCandidate)
            }
            return candidates.values
                .sortedByDescending { candidate ->
                    val norm = normalizeSearchText(candidate)
                    when {
                        norm == queryNorm -> 3
                        norm.startsWith(queryNorm) -> 2
                        else -> 1
                    }
                }
                .take(limit)
        }

        internal fun mergeSearchSuggestions(
            localSuggestions: List<String>,
            remoteSuggestions: List<String>,
            limit: Int = 8
        ): List<String> {
            val seen = HashSet<String>()
            val merged = ArrayList<String>(limit)
            for (s in localSuggestions + remoteSuggestions) {
                val clean = s.trim()
                if (clean.isNotEmpty() && seen.add(clean.lowercase())) {
                    merged.add(clean)
                    if (merged.size >= limit) break
                }
            }
            return merged
        }

        internal fun mergeOnlineAndOfflineSearchResults(
            onlineResults: List<MusicSearchItem>,
            offlineMatches: List<MusicSearchItem>
        ): List<MusicSearchItem> {
            if (offlineMatches.isEmpty()) return onlineResults
            if (onlineResults.isEmpty()) return offlineMatches
            val offlineByKey = offlineMatches.associateBy { searchItemKey(it) }
            val merged = ArrayList<MusicSearchItem>(onlineResults.size + offlineMatches.size)
            val seenKeys = HashSet<String>()
            for (item in onlineResults) {
                val key = searchItemKey(item)
                if (!seenKeys.add(key)) continue
                val offlineMatch = offlineByKey[key]
                val enriched = if (offlineMatch != null && item.thumbnail.isBlank() && offlineMatch.thumbnail.isNotBlank()) {
                    item.copy(thumbnail = offlineMatch.thumbnail)
                } else {
                    item
                }
                merged.add(enriched)
            }
            for (offlineItem in offlineMatches) {
                val key = searchItemKey(offlineItem)
                if (seenKeys.add(key)) {
                    merged.add(offlineItem)
                }
            }
            return merged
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
        private val firestoreUserDataRepository: FirestoreUserDataRepository,
        private val listenTogetherRepository: ListenTogetherRepository,
        private val listenTogetherSessionManager: ListenTogetherSessionManager,
        private val collaborativeTasteRepository: CollaborativeTasteRepository? = null,
        private val appNotificationStore: AppNotificationStore = AppNotificationStore()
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
                firestoreUserDataRepository = firestoreUserDataRepository,
                listenTogetherRepository = listenTogetherRepository,
                listenTogetherSessionManager = listenTogetherSessionManager,
                collaborativeTasteRepository = collaborativeTasteRepository,
                appNotificationStore = appNotificationStore
            ) as T
        }
    }
}
