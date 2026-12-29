package com.sdmusic.app.player

import android.content.Context
import android.os.SystemClock
import com.sdmusic.app.core.error.AppException
import com.sdmusic.app.core.error.ErrorMapper
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.AuthUser
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.firestore.GuestSyncCorrectionMode
import com.sdmusic.app.data.firestore.ListenTogetherPlaybackSnapshot
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.firestore.ListenTogetherRole
import com.sdmusic.app.data.firestore.ListenTogetherRoomDoc
import com.sdmusic.app.data.firestore.ListenTogetherSessionStorage
import com.sdmusic.app.ui.viewmodel.ListenTogetherUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max

data class PendingGuestControlAction(
    val actionLabel: String,
    val execute: () -> Unit
)

class ListenTogetherSessionManager(
    private val listenTogetherRepository: ListenTogetherRepository,
    private val playerController: MusicPlayerController,
    private val networkMonitor: NetworkMonitor,
    private val authClient: FirebaseAuthClient,
    private val sessionStore: ListenTogetherSessionStorage?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val errorHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        val msg = ErrorMapper.toUserMessage(
            throwable = throwable,
            fallbackMessage = "Listen Together encountered an unexpected issue.",
            isOnline = networkMonitor.checkCurrentConnectivity()
        )
        _state.update { it.copy(isBusy = false, isConnectingAuth = false, errorMessage = msg) }
        onErrorNotice?.invoke(msg)
    }

    private val _state = MutableStateFlow(ListenTogetherUiState())
    val state: StateFlow<ListenTogetherUiState> = _state.asStateFlow()

    private val _pendingGuestControl = MutableStateFlow<PendingGuestControlAction?>(null)
    val pendingGuestControl: StateFlow<PendingGuestControlAction?> = _pendingGuestControl.asStateFlow()

    var onNotice: ((String) -> Unit)? = null
    var onErrorNotice: ((String) -> Unit)? = null
    var onSignedIn: ((AuthUser) -> Unit)? = null
    var onAuthError: ((String?) -> Unit)? = null
    var onAuthLoading: ((Boolean) -> Unit)? = null

    private var observerJob: Job? = null
    private var hostHeartbeatJob: Job? = null
    private var guestDriftMonitorJob: Job? = null
    private var restoreJob: Job? = null
    private var restoreRetryJob: Job? = null
    @Volatile
    private var hasCleanedUpStaleRoomsThisSession: Boolean = false
    private val writeMutex = Mutex()
    private val syncPausedMutex = Mutex()
    private var hostSyncSeq: Long = 1L
    @Volatile
    private var latestHostPublishGeneration: Long = 0L
    private var lastPublishedHostKey: String? = null
    @Volatile
    private var lastPublishedHostElapsedMs: Long = 0L
    private var lastAppliedGuestSyncSeq: Long = -1L
    private var lastAppliedGuestTrackId: String? = null
    private var lastAppliedGuestPlaying: Boolean? = null
    private var lastObservedGuestSnapshotSeq: Long = -1L
    private var guestMinClockSampleMs: Long? = null
    @Volatile
    private var guestClockOffsetMs: Long = 0L

    val hasActiveRoom: Boolean
        get() = _state.value.isInRoom || !_state.value.roomCode.isNullOrBlank()

    init {
        attachControllerProviders()
        val persisted = sessionStore?.load()
        if (persisted != null) {
            _state.update { prev ->
                prev.copy(
                    displayName = prev.displayName.ifBlank { persisted.displayName },
                    joinCodeInput = prev.joinCodeInput.ifBlank { persisted.roomCode }
                )
            }
        }
    }

    private fun attachControllerProviders() {
        playerController.hasActiveListenTogetherRoomProvider = {
            hasActiveRoom
        }
        playerController.onGuestBlockedAction = { actionLabel, execute ->
            requestGuestControlledAction(actionLabel, execute)
        }
    }

    fun updateDisplayName(raw: String) {
        val cleaned = raw.replace("\n", "").take(40)
        _state.update { it.copy(displayName = cleaned, errorMessage = null) }
    }

    fun updateJoinCode(raw: String) {
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(raw)
        _state.update { it.copy(joinCodeInput = cleanCode, errorMessage = null) }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun clearMessages() {
        _state.update { it.copy(errorMessage = null, statusNote = null) }
    }

    fun setQrScannerOpen(open: Boolean) {
        _state.update { it.copy(isQrScannerOpen = open, errorMessage = null) }
    }

    fun onQrCodeScanned(rawPayload: String) {
        val extracted = ListenTogetherRoomDoc.extractRoomCodeFromQr(rawPayload)
        if (extracted != null) {
            _state.update {
                it.copy(
                    joinCodeInput = extracted,
                    isQrScannerOpen = false,
                    errorMessage = null,
                    statusNote = "Room code $extracted scanned."
                )
            }
            onNotice?.invoke("Room $extracted scanned")
        } else {
            _state.update {
                it.copy(
                    isQrScannerOpen = false,
                    errorMessage = "Could not find a valid 8-character Listen Together room code in that QR image."
                )
            }
        }
    }

    fun onAuthDisplayNameAvailable(displayName: String) {
        val fallbackName = displayName.trim()
        if (fallbackName.isNotBlank() && _state.value.displayName.isBlank()) {
            _state.update { it.copy(displayName = fallbackName) }
        }
    }

    fun onAuthUnavailable() {
        hasCleanedUpStaleRoomsThisSession = false
        // Preserve persisted Listen Together session and avoid leaving the room on transient null auth
        // (e.g. cold start, token refresh, or relaunch right after an app update).
        resetLocalState(
            clearPersistedSession = false,
            statusNote = null
        )
    }

    fun onAuthSignedOut() {
        hasCleanedUpStaleRoomsThisSession = false
        val code = _state.value.roomCode ?: sessionStore?.load()?.roomCode
        if (!code.isNullOrBlank()) {
            scope.launch(NonCancellable) {
                listenTogetherRepository.leaveRoom(code)
            }
        }
        resetLocalState(
            clearPersistedSession = true,
            statusNote = if (_state.value.isInRoom) "Disconnected because you signed out." else null
        )
    }

    fun ensureAttachedAndRestoreIfSignedIn() {
        attachControllerProviders()
        val currentUser = authClient.currentUser() ?: return
        if (currentUser.id.isBlank()) return
        onAuthDisplayNameAvailable(currentUser.displayName)
        restorePersistedSessionIfNeeded(currentUser)
    }

    fun restorePersistedSessionIfNeeded(user: AuthUser) {
        attachControllerProviders()
        if (_state.value.isInRoom || observerJob?.isActive == true || restoreJob?.isActive == true) {
            return
        }
        val persisted = sessionStore?.load()
        if (persisted == null) {
            if (!hasCleanedUpStaleRoomsThisSession && networkMonitor.checkCurrentConnectivity()) {
                hasCleanedUpStaleRoomsThisSession = true
                scope.launch {
                    runCatching { listenTogetherRepository.cleanupExitedOrEmptyHostedRooms() }
                        .onFailure { if (it is CancellationException) throw it }
                }
            }
            return
        }
        if (!networkMonitor.checkCurrentConnectivity()) {
            _state.update {
                it.copy(
                    displayName = it.displayName.ifBlank { persisted.displayName.ifBlank { user.displayName.take(40) } },
                    joinCodeInput = persisted.roomCode,
                    statusNote = "Waiting for internet to reconnect to room ${persisted.roomCode}."
                )
            }
            return
        }

        restoreRetryJob?.cancel()
        restoreRetryJob = null

        val resolvedName = persisted.displayName
            .ifBlank { _state.value.displayName }
            .ifBlank { user.displayName.take(40) }
            .ifBlank { "Listener" }

        restoreJob = scope.launch(errorHandler) {
            _state.update {
                it.copy(
                    displayName = it.displayName.ifBlank { resolvedName },
                    joinCodeInput = persisted.roomCode,
                    isBusy = true,
                    errorMessage = null,
                    statusNote = "Reconnecting to room ${persisted.roomCode}..."
                )
            }
            val result = listenTogetherRepository.joinRoom(persisted.roomCode, resolvedName)
            result.onSuccess { room ->
                activateConnectedRoom(
                    room = room,
                    roomCode = persisted.roomCode,
                    displayName = resolvedName,
                    userId = user.id,
                    statusNote = if (room.hostUid == user.id) {
                        "Reconnected to room ${persisted.roomCode} as Host."
                    } else {
                        "Reconnected to ${room.hostName}'s room (${persisted.roomCode})."
                    }
                )
                if (!hasCleanedUpStaleRoomsThisSession) {
                    hasCleanedUpStaleRoomsThisSession = true
                    scope.launch {
                        runCatching {
                            listenTogetherRepository.cleanupExitedOrEmptyHostedRooms(
                                excludeRoomCodes = setOf(persisted.roomCode)
                            )
                        }.onFailure { if (it is CancellationException) throw it }
                    }
                }
                onNotice?.invoke("Rejoined ${persisted.roomCode}")
            }.onFailure { err ->
                val rawMsg = err.message.orEmpty().lowercase()
                val roomEndedOrMissing = err is ListenTogetherRepository.RoomNotFoundOrEndedException ||
                    rawMsg.contains("was not found") ||
                    rawMsg.contains("already ended")
                val roomFull = err is ListenTogetherRepository.RoomFullException ||
                    rawMsg.contains("room is full")
                if (roomEndedOrMissing || roomFull) {
                    resetLocalState(
                        clearPersistedSession = true,
                        statusNote = if (roomFull) {
                            "Room ${persisted.roomCode} is full (max ${ListenTogetherRoomDoc.MAX_PARTICIPANTS} listeners)."
                        } else {
                            "Previous room ${persisted.roomCode} has ended."
                        }
                    )
                } else {
                    val msg = ErrorMapper.toUserMessage(
                        throwable = err,
                        fallbackMessage = "Could not reconnect to room ${persisted.roomCode}.",
                        isOnline = networkMonitor.checkCurrentConnectivity()
                    )
                    _state.update { it.copy(isBusy = false, statusNote = msg) }
                    scheduleRestoreRetry(persisted.roomCode)
                }
            }
        }
    }

    private fun scheduleRestoreRetry(expectedRoomCode: String) {
        restoreRetryJob?.cancel()
        restoreRetryJob = scope.launch {
            val retryDelaysMs = longArrayOf(2_500L, 5_000L, 10_000L)
            for (delayMs in retryDelaysMs) {
                delay(delayMs)
                if (!isActive ||
                    _state.value.isInRoom ||
                    observerJob?.isActive == true ||
                    restoreJob?.isActive == true
                ) {
                    return@launch
                }
                val persisted = sessionStore?.load()
                if (persisted?.roomCode != expectedRoomCode) return@launch
                val currentUser = authClient.currentUser() ?: return@launch
                if (currentUser.id.isBlank()) return@launch
                if (networkMonitor.checkCurrentConnectivity()) {
                    restorePersistedSessionIfNeeded(currentUser)
                    return@launch
                }
            }
        }
    }

    fun connectAccount(activityContext: Context) {
        if (_state.value.isConnectingAuth) return
        if (!networkMonitor.checkCurrentConnectivity()) {
            _state.update {
                it.copy(errorMessage = "You're offline. Connect to the internet to use Listen Together.")
            }
            return
        }
        scope.launch(errorHandler) {
            val signedInUser = ensureSignedIn(activityContext)
            if (signedInUser != null) {
                onNotice?.invoke("Signed in")
            }
        }
    }

    fun createRoom(activityContext: Context) {
        val stateNow = _state.value
        if (stateNow.isBusy || stateNow.isConnectingAuth) return
        val cleanName = ListenTogetherRoomDoc.normalizeDisplayName(stateNow.displayName)
        if (cleanName.isBlank()) {
            _state.update {
                it.copy(errorMessage = "Please enter a display name before creating a room.")
            }
            return
        }
        if (!networkMonitor.checkCurrentConnectivity()) {
            _state.update {
                it.copy(errorMessage = "No internet connection. Reconnect and try again.")
            }
            return
        }
        scope.launch(errorHandler) {
            val user = ensureSignedIn(activityContext) ?: return@launch
            val existingCode = _state.value.roomCode
            if (!existingCode.isNullOrBlank()) {
                listenTogetherRepository.leaveRoom(existingCode)
                resetLocalState(clearPersistedSession = true)
            }

            _state.update { it.copy(isBusy = true, errorMessage = null, statusNote = null) }
            val currentTrack = playerController.state.value.activeTrack
            val isPlayingNow = playerController.isPlayingOrStartingPlayback()
            val posMs = playerController.currentPlaybackPositionMs()
            val speed = playerController.state.value.playbackSpeed

            val result = listenTogetherRepository.createRoom(
                displayName = cleanName,
                initialTrack = currentTrack,
                playing = isPlayingNow,
                positionMs = posMs,
                playbackSpeed = speed
            )
            result.onSuccess { room ->
                val resolvedCode = room.resolvedRoomCode()
                activateConnectedRoom(
                    room = room,
                    roomCode = resolvedCode,
                    displayName = cleanName,
                    userId = user.id,
                    statusNote = "Room $resolvedCode created (${user.displayName})."
                )
                onNotice?.invoke("Room $resolvedCode created")
            }.onFailure { err ->
                val msg = ErrorMapper.toUserMessage(
                    throwable = err,
                    fallbackMessage = "Could not create room. Please try again.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _state.update { it.copy(isBusy = false, errorMessage = msg) }
            }
        }
    }

    fun joinRoom(activityContext: Context) {
        val stateNow = _state.value
        if (stateNow.isBusy || stateNow.isConnectingAuth) return
        val cleanName = ListenTogetherRoomDoc.normalizeDisplayName(stateNow.displayName)
        if (cleanName.isBlank()) {
            _state.update {
                it.copy(errorMessage = "Please enter your display name before joining.")
            }
            return
        }
        val cleanCode = ListenTogetherRoomDoc.normalizeRoomCodeInput(stateNow.joinCodeInput)
        if (!ListenTogetherRoomDoc.isValidRoomCode(cleanCode)) {
            _state.update {
                it.copy(errorMessage = "Enter a valid 8-character room code or scan a QR code.")
            }
            return
        }
        if (!networkMonitor.checkCurrentConnectivity()) {
            _state.update {
                it.copy(errorMessage = "No internet connection. Reconnect and try again.")
            }
            return
        }

        scope.launch(errorHandler) {
            val user = ensureSignedIn(activityContext) ?: return@launch
            val existingCode = _state.value.roomCode
            if (!existingCode.isNullOrBlank() && existingCode != cleanCode) {
                listenTogetherRepository.leaveRoom(existingCode)
                resetLocalState(clearPersistedSession = true)
            }

            _state.update { it.copy(isBusy = true, errorMessage = null, statusNote = null) }
            val result = listenTogetherRepository.joinRoom(cleanCode, cleanName)
            result.onSuccess { room ->
                activateConnectedRoom(
                    room = room,
                    roomCode = cleanCode,
                    displayName = cleanName,
                    userId = user.id,
                    statusNote = if (room.hostUid == user.id) {
                        "Rejoined room $cleanCode as Host."
                    } else {
                        "Joined ${room.hostName}'s room ($cleanCode)."
                    }
                )
                onNotice?.invoke("Joined $cleanCode")
            }.onFailure { err ->
                val msg = ErrorMapper.toUserMessage(
                    throwable = err,
                    fallbackMessage = "Could not join room $cleanCode.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                _state.update { it.copy(isBusy = false, errorMessage = msg) }
            }
        }
    }

    private fun activateConnectedRoom(
        room: ListenTogetherRoomDoc,
        roomCode: String,
        displayName: String,
        userId: String,
        statusNote: String
    ) {
        val resolvedRole = if (room.hostUid == userId) {
            ListenTogetherRole.ADMIN
        } else {
            ListenTogetherRole.GUEST
        }
        lastAppliedGuestSyncSeq = -1L
        lastAppliedGuestTrackId = null
        lastAppliedGuestPlaying = null
        lastObservedGuestSnapshotSeq = -1L
        guestMinClockSampleMs = null
        guestClockOffsetMs = 0L
        _pendingGuestControl.value = null
        attachControllerProviders()

        if (resolvedRole == ListenTogetherRole.ADMIN) {
            hostSyncSeq = room.syncSeq.coerceAtLeast(1L)
            latestHostPublishGeneration = 0L
            lastPublishedHostKey = null
            playerController.isListenTogetherGuest = false
            playerController.onGuestTrackReadyForSync = null
            attachHostPlaybackSyncCallback()
            startHostHeartbeatLoop(roomCode)
        } else {
            playerController.onHostPlaybackEvent = null
            playerController.isListenTogetherGuest = true
            playerController.clearPrequeuedNextTrack()
            attachGuestReadySyncCallback()
            startGuestDriftMonitorLoop()
        }

        sessionStore?.save(
            roomCode = roomCode,
            role = resolvedRole,
            displayName = displayName
        )

        _state.update {
            it.copy(
                displayName = displayName,
                joinCodeInput = roomCode,
                roomCode = roomCode,
                role = resolvedRole,
                roomDoc = room,
                isBusy = false,
                isGuestSyncPaused = false,
                errorMessage = null,
                statusNote = statusNote
            )
        }
        if (resolvedRole == ListenTogetherRole.GUEST) {
            applyGuestPlaybackSync(room, fromReadyTransition = false)
        }
        startObservingRoom(roomCode, resolvedRole)
    }

    fun leaveRoom(showToast: Boolean = true) {
        val code = _state.value.roomCode ?: sessionStore?.load()?.roomCode
        val wasHost = _state.value.isHost
        resetLocalState(
            clearPersistedSession = true,
            statusNote = if (wasHost) "Room ended." else "Left the room."
        )
        if (!code.isNullOrBlank()) {
            scope.launch(NonCancellable) {
                listenTogetherRepository.leaveRoom(code)
            }
        }
        if (showToast && !code.isNullOrBlank()) {
            onNotice?.invoke(if (wasHost) "Room closed" else "Left room")
        }
    }

    fun removeParticipant(targetUid: String, targetName: String) {
        val st = _state.value
        val code = st.roomCode ?: return
        val cleanUid = targetUid.trim()
        if (!st.isHost || cleanUid.isBlank() || cleanUid == st.roomDoc?.hostUid) return
        scope.launch(errorHandler) {
            val result = listenTogetherRepository.removeParticipant(code, cleanUid)
            result.onSuccess {
                onNotice?.invoke("Removed ${targetName.ifBlank { "listener" }}")
            }.onFailure { err ->
                val msg = ErrorMapper.toUserMessage(
                    throwable = err,
                    fallbackMessage = "Could not remove listener.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                onErrorNotice?.invoke(msg)
            }
        }
    }

    fun transferHost(targetUid: String, targetName: String) {
        val st = _state.value
        val code = st.roomCode ?: return
        val cleanUid = targetUid.trim()
        if (!st.isHost || cleanUid.isBlank() || cleanUid == st.roomDoc?.hostUid) return
        val resolvedName = targetName.trim().ifBlank { "listener" }
        scope.launch(errorHandler) {
            val result = listenTogetherRepository.transferHost(code, cleanUid)
            result.onSuccess {
                onNotice?.invoke("$resolvedName is host")
            }.onFailure { err ->
                val msg = ErrorMapper.toUserMessage(
                    throwable = err,
                    fallbackMessage = "Could not promote listener to host.",
                    isOnline = networkMonitor.checkCurrentConnectivity()
                )
                onErrorNotice?.invoke(msg)
            }
        }
    }

    fun resyncGuest() {
        val st = _state.value
        if (!st.isGuest) return
        if (st.isGuestSyncPaused) {
            resumeGuestSync()
            return
        }
        val doc = st.roomDoc ?: return
        lastAppliedGuestSyncSeq = -1L
        applyGuestPlaybackSync(doc, fromReadyTransition = true)
        onNotice?.invoke("Synced with host")
    }

    fun pauseGuestSync() {
        val st = _state.value
        if (!st.isGuest || st.isGuestSyncPaused) return
        val roomCode = st.roomCode
        guestDriftMonitorJob?.cancel()
        guestDriftMonitorJob = null
        playerController.onHostPlaybackEvent = null
        playerController.isListenTogetherGuest = false
        playerController.onGuestTrackReadyForSync = null
        playerController.resetGuestReadySyncTracking()
        _pendingGuestControl.value = null
        _state.update {
            it.copy(
                isGuestSyncPaused = true,
                statusNote = "Sync paused. You can use the app freely without leaving the room."
            )
        }
        if (!roomCode.isNullOrBlank()) {
            publishGuestSyncPausedState(roomCode)
        }
        onNotice?.invoke("Sync paused")
    }

    fun resumeGuestSync() {
        val st = _state.value
        if (!st.isGuest || !st.isGuestSyncPaused) return
        val roomCode = st.roomCode
        val doc = st.roomDoc
        val playerUi = playerController.state.value
        playerController.onHostPlaybackEvent = null
        playerController.isListenTogetherGuest = true
        playerController.clearPrequeuedNextTrack()
        if (doc != null && (
                playerUi.streamLoading ||
                    playerUi.isBuffering ||
                    playerUi.activeTrack?.videoId != doc.trackVideoId
                )
        ) {
            playerController.resetGuestReadySyncTracking()
        }
        attachGuestReadySyncCallback()
        lastAppliedGuestSyncSeq = -1L
        lastAppliedGuestTrackId = null
        lastAppliedGuestPlaying = null
        _pendingGuestControl.value = null
        _state.update {
            it.copy(
                isGuestSyncPaused = false,
                statusNote = doc?.let { d -> "Synced with ${d.hostName}." } ?: "Resumed sync."
            )
        }
        if (!roomCode.isNullOrBlank()) {
            publishGuestSyncPausedState(roomCode)
        }
        startGuestDriftMonitorLoop()
        if (doc != null) {
            applyGuestPlaybackSync(doc, fromReadyTransition = true)
            onNotice?.invoke("Sync resumed")
        } else {
            onNotice?.invoke("Sync resumed")
        }
    }

    private fun publishGuestSyncPausedState(roomCode: String) {
        scope.launch {
            syncPausedMutex.withLock {
                val latest = _state.value
                if (!latest.isGuest || latest.roomCode != roomCode) return@withLock
                runCatching {
                    listenTogetherRepository.updateParticipantSyncPaused(
                        roomCode = roomCode,
                        syncPaused = latest.isGuestSyncPaused
                    )
                }
            }
        }
    }

    fun isGuestLocked(): Boolean = _state.value.isGuest && !_state.value.isGuestSyncPaused

    fun requestGuestControlledAction(actionLabel: String, action: () -> Unit): Boolean {
        if (!isGuestLocked()) {
            action()
            return true
        }
        _pendingGuestControl.value = PendingGuestControlAction(
            actionLabel = actionLabel,
            execute = action
        )
        return false
    }

    fun confirmPendingGuestControlAndLeave() {
        val pending = _pendingGuestControl.value ?: return
        _pendingGuestControl.value = null
        leaveRoom(showToast = false)
        pending.execute()
        onNotice?.invoke("Left room")
    }

    fun dismissPendingGuestControl() {
        _pendingGuestControl.value = null
    }

    private suspend fun ensureSignedIn(activityContext: Context): AuthUser? {
        val currentUser = authClient.currentUser()
        if (currentUser != null && currentUser.id.isNotBlank()) {
            return currentUser
        }
        _state.update { it.copy(isConnectingAuth = true, errorMessage = null) }
        onAuthLoading?.invoke(true)
        return try {
            val signedIn = authClient.signInWithGoogle(activityContext)
            onSignedIn?.invoke(signedIn)
            _state.update { prev ->
                prev.copy(
                    isConnectingAuth = false,
                    displayName = if (prev.displayName.isBlank()) signedIn.displayName.take(40) else prev.displayName,
                    statusNote = "Connected as ${signedIn.displayName}."
                )
            }
            signedIn
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppException.AuthException) {
            val msg = e.message ?: "Google sign-in failed."
            onAuthError?.invoke(if (e.isCancelled) null else msg)
            _state.update {
                it.copy(
                    isConnectingAuth = false,
                    errorMessage = if (e.isCancelled) "Sign-in is required to connect to Listen Together." else msg
                )
            }
            null
        } catch (e: Exception) {
            val msg = ErrorMapper.toUserMessage(
                throwable = e,
                fallbackMessage = "Could not connect your Google account.",
                isOnline = networkMonitor.checkCurrentConnectivity()
            )
            onAuthError?.invoke(msg)
            _state.update { it.copy(isConnectingAuth = false, errorMessage = msg) }
            null
        } finally {
            onAuthLoading?.invoke(false)
        }
    }

    private fun attachHostPlaybackSyncCallback() {
        playerController.onHostPlaybackEvent = { event ->
            publishHostPlaybackEvent(event)
        }
    }

    private fun attachGuestReadySyncCallback() {
        playerController.onGuestTrackReadyForSync = { readyVideoId ->
            val st = _state.value
            val doc = st.roomDoc
            if (st.isGuest && !st.isGuestSyncPaused && doc != null && doc.trackVideoId == readyVideoId) {
                applyGuestPlaybackSync(doc, fromReadyTransition = true)
            }
        }
    }

    private fun publishHostPlaybackEvent(event: HostPlaybackSyncEvent) {
        val st = _state.value
        val code = st.roomCode ?: return
        if (!st.isHost) return

        val fingerprint = "${event.action.wireValue}|${event.track?.videoId}|${event.playing}|${event.positionMs / 250}|${event.playbackSpeed}"
        val nowElapsed = SystemClock.elapsedRealtime()
        if (fingerprint == lastPublishedHostKey && nowElapsed - lastPublishedHostElapsedMs < 80L) {
            return
        }
        lastPublishedHostKey = fingerprint
        lastPublishedHostElapsedMs = nowElapsed
        val generation = ++latestHostPublishGeneration

        scope.launch(errorHandler) {
            writeMutex.withLock {
                if (generation != latestHostPublishGeneration) return@withLock
                val latest = _state.value
                if (!latest.isHost || latest.roomCode != code) return@withLock
                hostSyncSeq += 1L
                lastPublishedHostElapsedMs = SystemClock.elapsedRealtime()
                listenTogetherRepository.syncHostPlayback(
                    roomCode = code,
                    track = event.track,
                    playing = event.playing,
                    positionMs = event.positionMs,
                    playbackSpeed = event.playbackSpeed,
                    syncSeq = hostSyncSeq,
                    action = event.action.wireValue
                )
            }
        }
    }

    private fun startHostHeartbeatLoop(roomCode: String) {
        hostHeartbeatJob?.cancel()
        hostHeartbeatJob = scope.launch(errorHandler) {
            while (true) {
                delay(4_000L)
                val st = _state.value
                if (!st.isHost || st.roomCode != roomCode) break
                val elapsedSinceWrite = SystemClock.elapsedRealtime() - lastPublishedHostElapsedMs
                if (elapsedSinceWrite < 2_500L) continue
                if (playerController.isPlayingOrStartingPlayback()) {
                    val active = playerController.state.value.activeTrack
                    if (active != null) {
                        val beatGen = ++latestHostPublishGeneration
                        writeMutex.withLock {
                            if (beatGen != latestHostPublishGeneration) return@withLock
                            val current = _state.value
                            if (!current.isHost || current.roomCode != roomCode) return@withLock
                            hostSyncSeq += 1L
                            lastPublishedHostElapsedMs = SystemClock.elapsedRealtime()
                            listenTogetherRepository.syncHostPlayback(
                                roomCode = roomCode,
                                track = active,
                                playing = true,
                                positionMs = playerController.currentPlaybackPositionMs(),
                                playbackSpeed = playerController.state.value.playbackSpeed,
                                syncSeq = hostSyncSeq,
                                action = "heartbeat"
                            )
                        }
                    }
                }
            }
        }
    }

    private fun startGuestDriftMonitorLoop() {
        guestDriftMonitorJob?.cancel()
        guestDriftMonitorJob = scope.launch(errorHandler) {
            var nextPollDelayMs = 350L
            while (true) {
                delay(nextPollDelayMs)
                val st = _state.value
                if (!st.isGuest || st.isGuestSyncPaused) break
                val room = st.roomDoc
                if (room == null) {
                    nextPollDelayMs = 1_000L
                    continue
                }
                val snapshot = room.toPlaybackSnapshot()
                val remoteTrack = snapshot.track
                if (remoteTrack == null) {
                    nextPollDelayMs = 1_000L
                    continue
                }
                val playerUi = playerController.state.value
                val trackReadyAndAligned = playerUi.activeTrack?.videoId == remoteTrack.videoId &&
                    !playerUi.streamLoading &&
                    !playerUi.isBuffering &&
                    playerUi.isPlayableReady
                if (!trackReadyAndAligned) {
                    nextPollDelayMs = computeGuestDriftPollIntervalMs(
                        isRoomPlaying = snapshot.playing,
                        isTrackReadyAndAligned = false,
                        correctionMode = null
                    )
                    continue
                }
                val baseSpeed = snapshot.playbackSpeed.toFloat().coerceIn(0.5f, 2.0f)
                if (!snapshot.playing) {
                    playerController.setPlaybackSpeedFromRemoteSync(baseSpeed)
                    nextPollDelayMs = computeGuestDriftPollIntervalMs(
                        isRoomPlaying = false,
                        isTrackReadyAndAligned = true,
                        correctionMode = null
                    )
                    continue
                }
                val targetPosMs = snapshot.estimateLivePositionMsWithClockOffset(
                    nowEpochMs = System.currentTimeMillis(),
                    guestMinusHostClockMs = guestClockOffsetMs
                )
                val localPosMs = playerController.currentPlaybackPositionMs()
                val correction = snapshot.computeGuestSyncCorrection(
                    localPositionMs = localPosMs,
                    targetPositionMs = targetPosMs,
                    baseSpeed = baseSpeed,
                    fromExplicitSeekOrReady = false
                )
                when (correction.mode) {
                    GuestSyncCorrectionMode.HARD_SEEK -> {
                        playerController.setPlaybackSpeedFromRemoteSync(baseSpeed)
                        playerController.seekFromRemoteSync(correction.targetPositionMs)
                    }
                    GuestSyncCorrectionMode.MICRO_SPEED -> {
                        playerController.setPlaybackSpeedFromRemoteSync(correction.effectiveSpeed)
                    }
                    GuestSyncCorrectionMode.NONE -> {
                        playerController.setPlaybackSpeedFromRemoteSync(baseSpeed)
                    }
                }
                nextPollDelayMs = computeGuestDriftPollIntervalMs(
                    isRoomPlaying = true,
                    isTrackReadyAndAligned = true,
                    correctionMode = correction.mode
                )
            }
        }
    }

    private fun startObservingRoom(roomCode: String, role: ListenTogetherRole) {
        observerJob?.cancel()
        observerJob = scope.launch {
            val retryDelaysMs = longArrayOf(2_000L, 4_000L, 8_000L)
            var attempt = 0
            var shouldStopObserving = false
            while (isActive && !shouldStopObserving) {
                var streamError: Throwable? = null
                listenTogetherRepository.observeRoom(roomCode)
                    .catch { err ->
                        if (err is CancellationException) throw err
                        streamError = err
                    }
                    .collect { updatedRoom ->
                        attempt = 0
                        val prevRole = _state.value.role.takeIf { it != ListenTogetherRole.NONE } ?: role
                        if (updatedRoom == null || !updatedRoom.status.equals("active", ignoreCase = true)) {
                            shouldStopObserving = true
                            val closedMessage = if (prevRole == ListenTogetherRole.ADMIN) {
                                "Room closed"
                            } else {
                                "Host ended room"
                            }
                            resetLocalState(
                                clearPersistedSession = true,
                                statusNote = closedMessage
                            )
                            if (prevRole == ListenTogetherRole.GUEST) {
                                onNotice?.invoke(closedMessage)
                            }
                            return@collect
                        }

                        val currentUid = authClient.currentUser()?.id
                        val effectiveRole = if (!currentUid.isNullOrBlank()) {
                            if (updatedRoom.hostUid == currentUid) ListenTogetherRole.ADMIN else ListenTogetherRole.GUEST
                        } else {
                            prevRole
                        }

                        if (prevRole == ListenTogetherRole.ADMIN && effectiveRole == ListenTogetherRole.GUEST) {
                            hostHeartbeatJob?.cancel()
                            hostHeartbeatJob = null
                            playerController.onHostPlaybackEvent = null
                            playerController.isListenTogetherGuest = true
                            playerController.clearPrequeuedNextTrack()
                            playerController.resetGuestReadySyncTracking()
                            attachGuestReadySyncCallback()
                            lastAppliedGuestSyncSeq = -1L
                            lastAppliedGuestTrackId = null
                            lastAppliedGuestPlaying = null
                            lastObservedGuestSnapshotSeq = -1L
                            guestMinClockSampleMs = null
                            guestClockOffsetMs = 0L
                            sessionStore?.save(roomCode, ListenTogetherRole.GUEST, _state.value.displayName)
                            startGuestDriftMonitorLoop()
                            val demotedNote = "${updatedRoom.hostName.ifBlank { "Another listener" }} is host"
                            _state.update { prev ->
                                if (prev.roomCode != roomCode) prev else prev.copy(
                                    role = ListenTogetherRole.GUEST,
                                    isGuestSyncPaused = false,
                                    roomDoc = updatedRoom,
                                    statusNote = demotedNote
                                )
                            }
                            onNotice?.invoke(demotedNote)
                        } else if (prevRole == ListenTogetherRole.GUEST && effectiveRole == ListenTogetherRole.ADMIN) {
                            guestDriftMonitorJob?.cancel()
                            guestDriftMonitorJob = null
                            playerController.onGuestTrackReadyForSync = null
                            playerController.resetGuestReadySyncTracking()
                            playerController.isListenTogetherGuest = false
                            _pendingGuestControl.value = null
                            hostSyncSeq = max(hostSyncSeq, updatedRoom.syncSeq).coerceAtLeast(1L)
                            latestHostPublishGeneration = 0L
                            lastPublishedHostKey = null
                            lastPublishedHostElapsedMs = SystemClock.elapsedRealtime()
                            attachHostPlaybackSyncCallback()
                            sessionStore?.save(roomCode, ListenTogetherRole.ADMIN, _state.value.displayName)
                            startHostHeartbeatLoop(roomCode)
                            val promotedNote = "You are now the host. You have full playback control."
                            _state.update { prev ->
                                if (prev.roomCode != roomCode) prev else prev.copy(
                                    role = ListenTogetherRole.ADMIN,
                                    isGuestSyncPaused = false,
                                    roomDoc = updatedRoom,
                                    statusNote = promotedNote
                                )
                            }
                            onNotice?.invoke("You're now host")
                        } else {
                            if (effectiveRole == ListenTogetherRole.ADMIN) {
                                hostSyncSeq = max(hostSyncSeq, updatedRoom.syncSeq)
                            }
                            _state.update { prev ->
                                if (prev.roomCode != roomCode) prev else prev.copy(roomDoc = updatedRoom)
                            }
                        }

                        if (effectiveRole == ListenTogetherRole.GUEST) {
                            if (!currentUid.isNullOrBlank() &&
                                updatedRoom.participantUids.isNotEmpty() &&
                                currentUid !in updatedRoom.participantUids
                            ) {
                                shouldStopObserving = true
                                val removedMsg = "Removed by host"
                                resetLocalState(
                                    clearPersistedSession = true,
                                    statusNote = removedMsg
                                )
                                onNotice?.invoke(removedMsg)
                                return@collect
                            }
                            updateGuestClockOffsetIfNeeded(updatedRoom.toPlaybackSnapshot(), System.currentTimeMillis())
                            if (!_state.value.isGuestSyncPaused) {
                                applyGuestPlaybackSync(updatedRoom, fromReadyTransition = false)
                            }
                        }
                    }

                if (shouldStopObserving || !isActive) break
                val persistedCode = sessionStore?.load()?.roomCode
                if (_state.value.roomCode != roomCode || (persistedCode != null && persistedCode != roomCode)) {
                    break
                }
                val err = streamError
                val isOnline = networkMonitor.checkCurrentConnectivity()
                val statusMsg = if (!isOnline) {
                    "Waiting for internet connection for room $roomCode..."
                } else if (err != null) {
                    ErrorMapper.toUserMessage(
                        throwable = err,
                        fallbackMessage = "Reconnecting to room $roomCode...",
                        isOnline = true
                    )
                } else {
                    "Reconnecting to room $roomCode..."
                }
                _state.update { prev ->
                    if (prev.roomCode != roomCode) prev else prev.copy(statusNote = statusMsg)
                }
                val waitMs = retryDelaysMs[attempt.coerceAtMost(retryDelaysMs.lastIndex)]
                attempt++
                delay(waitMs)
            }
        }
    }

    private fun updateGuestClockOffsetIfNeeded(
        snapshot: ListenTogetherPlaybackSnapshot,
        arrivalNowMs: Long
    ) {
        if (lastObservedGuestSnapshotSeq >= 0L && snapshot.syncSeq > lastObservedGuestSnapshotSeq) {
            val (nextMin, nextOffset) = ListenTogetherPlaybackSnapshot
                .updateObservedClockOffsetMs(
                    previousMinSampleMs = guestMinClockSampleMs,
                    syncEpochMs = snapshot.syncEpochMs,
                    localArrivalMs = arrivalNowMs
                )
            guestMinClockSampleMs = nextMin
            guestClockOffsetMs = nextOffset
        }
        lastObservedGuestSnapshotSeq = max(lastObservedGuestSnapshotSeq, snapshot.syncSeq)
    }

    private fun applyGuestPlaybackSync(
        room: ListenTogetherRoomDoc,
        fromReadyTransition: Boolean = false
    ) {
        if (_state.value.isGuestSyncPaused) return
        val snapshot = room.toPlaybackSnapshot()
        val remoteTrack = snapshot.track ?: return
        val arrivalNowMs = System.currentTimeMillis()
        if (!fromReadyTransition) {
            updateGuestClockOffsetIfNeeded(snapshot, arrivalNowMs)
        }

        val targetPosMs = snapshot.estimateLivePositionMsWithClockOffset(
            nowEpochMs = arrivalNowMs,
            guestMinusHostClockMs = guestClockOffsetMs
        )
        val targetSpeed = snapshot.playbackSpeed.toFloat().coerceIn(0.5f, 2.0f)

        val currentState = playerController.state.value
        val localTrackId = currentState.activeTrack?.videoId
        val isTrackSwitchAction = snapshot.lastAction in setOf("track", "next", "previous", "create")

        if (localTrackId != remoteTrack.videoId) {
            lastAppliedGuestTrackId = remoteTrack.videoId
            lastAppliedGuestSyncSeq = snapshot.syncSeq
            lastAppliedGuestPlaying = snapshot.playing
            playerController.setPlaybackSpeedFromRemoteSync(targetSpeed)
            val startupInitialPosMs = guestStartupInitialPositionMs(targetPosMs)
            playerController.loadAndPlayTrack(
                track = remoteTrack,
                nextQueue = listOf(remoteTrack),
                indexInQueue = 0,
                initialPositionMs = startupInitialPosMs,
                transitionDirection = if (snapshot.lastAction == "previous") -1 else 1,
                autoPlay = snapshot.playing,
                suppressHostSync = true
            )
            return
        }

        val localPlaying = playerController.isPlayingOrStartingPlayback()
        val canApplyCorrectionNow = shouldApplyGuestSeekCorrection(currentState.streamLoading, currentState.isBuffering)
        if (snapshot.playing != localPlaying || lastAppliedGuestPlaying != snapshot.playing) {
            lastAppliedGuestPlaying = snapshot.playing
            playerController.setPlayingFromRemoteSync(
                shouldPlay = snapshot.playing,
                targetPosMs = if (canApplyCorrectionNow) targetPosMs else null
            )
        }

        val localPosMs = playerController.currentPlaybackPositionMs()
        val hasPendingSeekAction = snapshot.syncSeq > lastAppliedGuestSyncSeq &&
            (snapshot.lastAction == "seek" || isTrackSwitchAction || snapshot.lastAction == "play")
        val explicitNewSeek = if (fromReadyTransition) {
            snapshot.syncSeq > lastAppliedGuestSyncSeq && snapshot.lastAction == "seek"
        } else {
            hasPendingSeekAction
        }
        val correction = snapshot.computeGuestSyncCorrection(
            localPositionMs = localPosMs,
            targetPositionMs = targetPosMs,
            baseSpeed = targetSpeed,
            fromExplicitSeekOrReady = explicitNewSeek
        )
        if (canApplyCorrectionNow) {
            when (correction.mode) {
                GuestSyncCorrectionMode.HARD_SEEK -> {
                    playerController.setPlaybackSpeedFromRemoteSync(targetSpeed)
                    playerController.seekFromRemoteSync(correction.targetPositionMs)
                }
                GuestSyncCorrectionMode.MICRO_SPEED -> {
                    playerController.setPlaybackSpeedFromRemoteSync(correction.effectiveSpeed)
                }
                GuestSyncCorrectionMode.NONE -> {
                    playerController.setPlaybackSpeedFromRemoteSync(targetSpeed)
                }
            }
            lastAppliedGuestSyncSeq = max(lastAppliedGuestSyncSeq, snapshot.syncSeq)
        } else {
            playerController.setPlaybackSpeedFromRemoteSync(targetSpeed)
        }
    }

    internal fun resetLocalState(
        clearPersistedSession: Boolean,
        errorMessage: String? = null,
        statusNote: String? = null
    ) {
        observerJob?.cancel()
        observerJob = null
        hostHeartbeatJob?.cancel()
        hostHeartbeatJob = null
        guestDriftMonitorJob?.cancel()
        guestDriftMonitorJob = null
        restoreJob?.cancel()
        restoreJob = null
        restoreRetryJob?.cancel()
        restoreRetryJob = null
        if (clearPersistedSession) {
            sessionStore?.clear()
        }
        playerController.onHostPlaybackEvent = null
        playerController.onGuestTrackReadyForSync = null
        playerController.resetGuestReadySyncTracking()
        playerController.isListenTogetherGuest = false
        _pendingGuestControl.value = null
        lastAppliedGuestSyncSeq = -1L
        lastAppliedGuestTrackId = null
        lastAppliedGuestPlaying = null
        lastObservedGuestSnapshotSeq = -1L
        guestMinClockSampleMs = null
        guestClockOffsetMs = 0L
        latestHostPublishGeneration = 0L
        lastPublishedHostKey = null
        _state.update {
            it.copy(
                roomCode = null,
                role = ListenTogetherRole.NONE,
                roomDoc = null,
                isBusy = false,
                isConnectingAuth = false,
                isQrScannerOpen = false,
                isGuestSyncPaused = false,
                errorMessage = errorMessage,
                statusNote = statusNote
            )
        }
    }

    companion object {
        internal const val GUEST_STARTUP_ZERO_CLAMP_MS = 2_000L

        internal fun guestStartupInitialPositionMs(targetPosMs: Long): Long {
            return if (targetPosMs < GUEST_STARTUP_ZERO_CLAMP_MS) 0L else targetPosMs
        }

        internal fun shouldApplyGuestSeekCorrection(
            streamLoading: Boolean,
            isBuffering: Boolean
        ): Boolean = !streamLoading && !isBuffering

        internal fun computeGuestDriftPollIntervalMs(
            isRoomPlaying: Boolean,
            isTrackReadyAndAligned: Boolean,
            correctionMode: GuestSyncCorrectionMode?
        ): Long = when {
            !isRoomPlaying || !isTrackReadyAndAligned -> 1_000L
            correctionMode == GuestSyncCorrectionMode.HARD_SEEK ||
                correctionMode == GuestSyncCorrectionMode.MICRO_SPEED -> 350L
            else -> 750L
        }
    }
}
