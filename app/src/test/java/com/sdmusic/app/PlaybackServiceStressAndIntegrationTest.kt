package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Binder
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.model.PlaybackError
import com.sdmusic.app.data.model.PlaybackErrorCode
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackActionDelegate
import com.sdmusic.app.player.SdMusicPlaybackService
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * Comprehensive QA Stress Tests (Part 1), MediaSession & Lifecycle Integration Tests (Part 2),
 * and Exploratory Concurrency / Penetration Tests (Part 3) for [SdMusicPlaybackService],
 * [MusicPlayerController], and [NetworkMonitor].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackServiceStressAndIntegrationTest {

    private lateinit var context: Context
    private var activeServiceController: ServiceController<TestHarnessService>? = null
    private val controllersToRelease = mutableListOf<MusicPlayerController>()
    private val monitorsToRelease = mutableListOf<NetworkMonitor>()

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        context = ApplicationProvider.getApplicationContext()
        val shadowApp = Shadows.shadowOf(context as Application)
        shadowApp.setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        shadowApp.setComponentNameAndServiceForBindService(
            ComponentName(context, TestHarnessService::class.java),
            Binder()
        )
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
    }

    @After
    fun tearDown() {
        controllersToRelease.forEach { runCatching { it.release() } }
        controllersToRelease.clear()
        monitorsToRelease.forEach { runCatching { it.release() } }
        monitorsToRelease.clear()
        activeServiceController?.let { runCatching { it.destroy() } }
        activeServiceController = null
        Dispatchers.resetMain()
    }

    // ============================================================================================
    // PART 1: QA ENGINEER STRESS TESTS (Rapid Skip, Network Drops, Extended Background Playback)
    // ============================================================================================

    @Test
    fun qaStress_rapidTrackSkipping35Times_convergesToFinalTrackWithoutCrashingOrCorruptingQueue() {
        val streamLookupCount = AtomicInteger(0)
        val localAudioFile = createTempAudioPlaceholder("qa_skip.mp3")
        val queue = (0 until 10).map { i ->
            QueueTrack(
                videoId = "stressTrk0$i",
                title = "Stress Track $i",
                artist = "Artist $i",
                durationSeconds = 180 + i
            )
        }
        val controller = createController(
            resolveLocalUri = { _ ->
                streamLookupCount.incrementAndGet()
                localAudioFile.toURI().toString()
            }
        )
        val service = createService(controller)

        controller.loadAndPlayTrack(queue[0], queue, 0)
        // Hammer next/previous 35 times in immediate succession
        repeat(35) { step ->
            if (step % 7 == 5) {
                controller.playPreviousTrack()
            } else {
                controller.playNextTrack()
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(1_000L, TimeUnit.MILLISECONDS)

        val finalState = controller.state.value
        assertNotNull("Active track must remain non-null after 35 rapid skips", finalState.activeTrack)
        assertEquals("Queue size must stay intact", 10, finalState.queue.size)
        assertTrue(
            "Current index must remain within queue bounds",
            finalState.currentTrackIndex in finalState.queue.indices
        )
        assertEquals(
            "Active track must match queue[currentTrackIndex]",
            finalState.queue[finalState.currentTrackIndex].videoId,
            finalState.activeTrack?.videoId
        )
        assertFalse("Foreground service must not stop itself mid-queue", Shadows.shadowOf(service).isStoppedBySelf)
        // Verify notification coalesce/update completed cleanly without exceptions
        service.triggerNotificationRefresh(forceForeground = false)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(800L, TimeUnit.MILLISECONDS)
        assertTrue("Service updated notification safely after rapid skips", service.updateNotificationCalls >= 1)
    }

    @Test
    fun qaStress_networkDropAndSameNetworkReconnect_bumpsEpochAndRecoversPlayback() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val activeNet = cm.activeNetwork
        val validatedCaps = buildValidatedWifiCaps()
        val offlineCaps = ShadowNetworkCapabilities.newInstance()

        shadowCm.setDefaultNetworkActive(true)
        shadowCm.setNetworkCapabilities(activeNet, validatedCaps)

        val monitor = NetworkMonitor(context).also { monitorsToRelease.add(it) }
        val callbackField = NetworkMonitor::class.java.getDeclaredField("networkCallback")
            .apply { isAccessible = true }
        val callback = callbackField.get(monitor) as ConnectivityManager.NetworkCallback
        val wifiNetwork: Network = activeNet!!

        // 1. Initial connection establishes same Wi-Fi Network
        callback.onAvailable(wifiNetwork)
        assertTrue(monitor.isOnline.value)
        val epochBeforeDrop = monitor.networkEpoch.value

        // 2. Simulate full connectivity drop on the SAME Wi-Fi network
        shadowCm.setNetworkCapabilities(wifiNetwork, offlineCaps)
        shadowCm.setDefaultNetworkActive(false)
        callback.onLost(wifiNetwork)
        assertFalse("NetworkMonitor must report offline after loss", monitor.isOnline.value)

        // 3. Reconnect on the EXACT SAME Network handle (e.g. Wi-Fi sleep / router bounce)
        shadowCm.setDefaultNetworkActive(true)
        shadowCm.setNetworkCapabilities(wifiNetwork, validatedCaps)
        callback.onAvailable(wifiNetwork)
        callback.onCapabilitiesChanged(wifiNetwork, validatedCaps)

        assertTrue("NetworkMonitor must report online after same-network reconnect", monitor.isOnline.value)
        assertTrue(
            "networkEpoch must increment when transitioning offline -> online even on same Network handle",
            monitor.networkEpoch.value > epochBeforeDrop
        )
    }

    @Test
    fun qaStress_networkInterruptionWhileTrackStopped_offlineReconnectRecoversOrArmsAutoResume() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val activeNet = cm.activeNetwork!!
        shadowCm.setDefaultNetworkActive(false)
        shadowCm.setNetworkCapabilities(activeNet, ShadowNetworkCapabilities.newInstance())

        val monitor = NetworkMonitor(context).also { monitorsToRelease.add(it) }
        val localFile = createTempAudioPlaceholder("reconnect_track.mp3")
        val retryResolvedCount = AtomicInteger(0)

        val controller = createController(
            networkMonitor = monitor,
            resolveLocalUri = { _ ->
                if (monitor.checkCurrentConnectivity()) {
                    retryResolvedCount.incrementAndGet()
                    localFile.toURI().toString()
                } else {
                    null
                }
            }
        )
        val track = QueueTrack("netDrop001", "Reconnect Song", "Artist", durationSeconds = 210)

        // Put controller in post-timeout/offline error state with active queue track
        setUiState(
            controller,
            controller.state.value.copy(
                queue = listOf(track),
                currentTrackIndex = 0,
                activeTrack = track,
                isPlaying = false,
                streamLoading = false,
                isPlayingOffline = false,
                playbackError = PlaybackError(
                    code = PlaybackErrorCode.NETWORK,
                    message = "Network lost",
                    recoverable = true
                )
            )
        )
        setBooleanField(controller, "pausedForNetworkDrop", true)
        setBooleanField(controller, "userPausedPlayback", false)

        // Simulate OS delivering same-network reconnection
        val validatedCaps = buildValidatedWifiCaps()
        val callbackField = NetworkMonitor::class.java.getDeclaredField("networkCallback")
            .apply { isAccessible = true }
        val callback = callbackField.get(monitor) as ConnectivityManager.NetworkCallback

        shadowCm.setDefaultNetworkActive(true)
        shadowCm.setNetworkCapabilities(activeNet, validatedCaps)
        callback.onAvailable(activeNet)
        callback.onCapabilitiesChanged(activeNet, validatedCaps)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(500L, TimeUnit.MILLISECONDS)

        assertTrue(
            "Controller must attempt track retry upon network reconnect",
            retryResolvedCount.get() >= 1 || !getBooleanField(controller, "pausedForNetworkDrop")
        )
    }

    @Test
    fun qaStress_extendedBackgroundPlayback_renewsWakeLockContinuouslyAndRecoversIdleStateOnKeepAlive() {
        val localFile = createTempAudioPlaceholder("extended_bg.mp3")
        val controller = createController(resolveLocalUri = { _ -> localFile.toURI().toString() })
        val service = createService(controller)
        val forwardingPlayer = SdMusicPlaybackService.activePlayerFlow.value!!

        val track1 = QueueTrack("extendTrk01", "Extended Song 1", "Artist", durationSeconds = 300)
        val track2 = QueueTrack("extendTrk02", "Extended Song 2", "Artist", durationSeconds = 300)
        setUiState(
            controller,
            controller.state.value.copy(
                queue = listOf(track1, track2),
                currentTrackIndex = 0,
                activeTrack = track1,
                isPlaying = false,
                streamLoading = false,
                isPlayingOffline = false
            )
        )
        // Simulate raw player prepared -> later unexpectedly dropped into STATE_IDLE while backgrounded
        forwardingPlayer.setMediaItem(
            MediaItem.Builder().setMediaId(track1.videoId).setUri(localFile.toURI().toString()).build()
        )
        forwardingPlayer.stop() // puts raw ExoPlayer in STATE_IDLE while expectingAutoPlay=true
        setBooleanField(controller, "userPausedPlayback", false)
        setBooleanField(controller, "expectingAutoPlay", true)

        service.keepAliveIntervalMs = 50L
        service.wakeLockAcquireCount = 0
        val keepAliveField = SdMusicPlaybackService::class.java.getDeclaredField("keepAliveRunnable")
            .apply { isAccessible = true }
        val keepAlive = keepAliveField.get(service) as Runnable

        // Simulate 25 keep-alive cycles (representing extended background duration past WakeLock timeout)
        repeat(25) {
            keepAlive.run()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(60L, TimeUnit.MILLISECONDS)
        }

        assertTrue(
            "WakeLock must be repeatedly renewed during extended background session",
            service.wakeLockAcquireCount >= 10
        )
        assertTrue(
            "Extended keepAlive tick must recover playback from unexpected STATE_IDLE rather than stalling silently",
            controller.state.value.streamLoading ||
                forwardingPlayer.playbackState != Player.STATE_IDLE ||
                forwardingPlayer.playWhenReady
        )
    }

    // ============================================================================================
    // PART 2: MEDIASESSION & ANDROID LIFECYCLE INTEGRATION TESTS
    // ============================================================================================

    @Test
    fun integration_startForegroundCommandWhenPlayerEmptyOrIdle_callsStartForegroundSynchronously() {
        val controller = createController()
        val service = createService(controller)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        val rawPlayer = SdMusicPlaybackService.unwrapPlayer(player) as ExoPlayer

        // Case A: Queue loading (mediaItemCount == 0)
        assertEquals(0, rawPlayer.mediaItemCount)
        service.onStartCommand(
            Intent(context, TestHarnessService::class.java).apply {
                action = SdMusicPlaybackService.ACTION_START_FOREGROUND_PLAYBACK
            },
            0,
            101
        )
        assertEquals(
            "startForeground must be invoked synchronously with PLAYBACK_NOTIFICATION_ID when empty",
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Shadows.shadowOf(service).lastForegroundNotificationId
        )
        assertFalse(
            "awaitingSystemStartForeground must clear once foreground promotion succeeds",
            service.awaitingSystemStartForeground
        )

        // Case B: MediaItem already set, but rawPlayer is in STATE_IDLE (e.g. skip-after-error)
        player.setMediaItem(MediaItem.Builder().setMediaId("idle_track").setUri("https://example.com/a.mp3").build())
        rawPlayer.stop()
        assertEquals(Player.STATE_IDLE, rawPlayer.playbackState)
        assertEquals(1, rawPlayer.mediaItemCount)

        service.onStartCommand(
            Intent(context, TestHarnessService::class.java).apply {
                action = SdMusicPlaybackService.ACTION_START_FOREGROUND_PLAYBACK
            },
            0,
            102
        )
        assertFalse(
            "awaitingSystemStartForeground must NEVER linger unpromoted on STATE_IDLE item",
            service.awaitingSystemStartForeground
        )
        assertEquals(
            "startForeground notification ID must remain promoted on STATE_IDLE item",
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Shadows.shadowOf(service).lastForegroundNotificationId
        )
    }

    @Test
    fun integration_audioBecomingNoisyAndFocusLoss_marksUserPausedAndPreventsSpeakerAutoResume() {
        val controller = createController()
        val service = createService(controller)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!

        val track = QueueTrack("focusTrk001", "Focus Song", "Artist", durationSeconds = 200)
        player.setMediaItem(MediaItem.Builder().setMediaId(track.videoId).setUri("https://example.com/f.mp3").build())
        player.prepare()
        setUiState(
            controller,
            controller.state.value.copy(
                queue = listOf(track),
                currentTrackIndex = 0,
                activeTrack = track,
                isPlaying = true,
                streamLoading = false
            )
        )
        setBooleanField(controller, "userPausedPlayback", false)
        setBooleanField(controller, "expectingAutoPlay", true)

        val listenerField = MusicPlayerController::class.java.getDeclaredField("playerListener")
            .apply { isAccessible = true }
        val listener = listenerField.get(controller) as Player.Listener

        // Simulate headphone unplug (AUDIO_BECOMING_NOISY)
        listener.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        assertTrue(
            "AUDIO_BECOMING_NOISY must mark userPausedPlayback=true so keepAlive never blasts speakers",
            controller.isUserPaused()
        )
        assertFalse(
            "AUDIO_BECOMING_NOISY must clear expectingAutoPlay",
            getBooleanField(controller, "expectingAutoPlay")
        )
        assertFalse(controller.state.value.isPlaying)

        // Reset to active playback and test permanent AUDIO_FOCUS_LOSS (e.g. another music app took focus)
        setBooleanField(controller, "userPausedPlayback", false)
        setBooleanField(controller, "expectingAutoPlay", true)
        listener.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
        assertTrue("AUDIO_FOCUS_LOSS must mark userPausedPlayback=true", controller.isUserPaused())
        assertFalse("AUDIO_FOCUS_LOSS must clear expectingAutoPlay", getBooleanField(controller, "expectingAutoPlay"))
        // Keep-alive tick after permanent focus loss must NOT forcibly restart audio
        controller.onKeepAliveTick()
        assertTrue(controller.isUserPaused())
        assertNotNull(service)
    }

    @Test
    fun integration_transientAudioFocusSuppressionCleared_recoversReadyBufferingAndEndedQueue() {
        val localFile = createTempAudioPlaceholder("transient_focus.mp3")
        val controller = createController(resolveLocalUri = { _ -> localFile.toURI().toString() })
        createService(controller)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!

        val t1 = QueueTrack("transTrk001", "Track 1", "Artist", durationSeconds = 180)
        val t2 = QueueTrack("transTrk002", "Track 2", "Artist", durationSeconds = 190)
        setUiState(
            controller,
            controller.state.value.copy(
                queue = listOf(t1, t2),
                currentTrackIndex = 0,
                activeTrack = t1,
                repeatMode = RepeatMode.ALL,
                streamLoading = false
            )
        )
        setBooleanField(controller, "userPausedPlayback", false)
        setBooleanField(controller, "expectingAutoPlay", false)
        setBooleanField(controller, "hasCurrentTrackReachedPlayable", true)

        val listenerField = MusicPlayerController::class.java.getDeclaredField("playerListener")
            .apply { isAccessible = true }
        val listener = listenerField.get(controller) as Player.Listener

        // Simulate track hitting STATE_BUFFERING or losing focus transiently during a phone call
        player.setMediaItem(MediaItem.Builder().setMediaId(t1.videoId).setUri(localFile.toURI().toString()).build())
        player.prepare()
        player.playWhenReady = true

        // Clear suppression while in buffering/ready state
        listener.onPlaybackSuppressionReasonChanged(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(500L, TimeUnit.MILLISECONDS)
        assertTrue(
            "Clearing transient audio focus suppression must keep expectingAutoPlay armed",
            getBooleanField(controller, "expectingAutoPlay") || player.playWhenReady
        )

        // Also test queue auto-advance if the song finished during transient suppression!
        val fakeEndedPlayer = FakePlaybackPlayer(playbackState = Player.STATE_ENDED, mediaId = t1.videoId, playWhenReady = true)
        setServiceActivePlayerForTest(fakeEndedPlayer)
        setBooleanField(controller, "userPausedPlayback", false)
        listener.onPlaybackSuppressionReasonChanged(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(500L, TimeUnit.MILLISECONDS)
        assertEquals(
            "If active track reached STATE_ENDED during transient focus loss, clearing suppression must advance queue to t2",
            t2.videoId,
            controller.state.value.activeTrack?.videoId
        )
    }

    @Test
    fun integration_forwardingPlayerAndLifecycle_handlesEndedPlayRebindAndTaskRemoval() {
        val delegate = SimpleTestDelegate()
        val service = createService(delegate)
        val forwarding = SdMusicPlaybackService.activePlayerFlow.value!!
        val rawPlayer = SdMusicPlaybackService.unwrapPlayer(forwarding) as ExoPlayer

        forwarding.setMediaItem(MediaItem.fromUri("https://example.com/end.mp3"))
        rawPlayer.stop()
        delegate.seekPositions.clear()
        // Verify onRebind resets stoppedForTaskRemoval & onTaskRemoved lifecycle works cleanly
        service.onRebind(Intent("androidx.media3.session.MediaSessionService"))
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))
        assertEquals(1, delegate.stopOnTaskRemovedCount)
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
    }

    // ============================================================================================
    // PART 3: EXPLORATORY PENETRATION / CONCURRENCY STRESS TESTS
    // ============================================================================================

    @Test
    fun penetration_skipThenImmediatePauseWhileStreamLoading_doesNotDropPauseOrStartAudio() {
        val localFile = createTempAudioPlaceholder("pen_pause.mp3")
        val queue = listOf(
            QueueTrack("penTrk00001", "Track P1", "Artist", durationSeconds = 180),
            QueueTrack("penTrk00002", "Track P2", "Artist", durationSeconds = 180),
            QueueTrack("penTrk00003", "Track P3", "Artist", durationSeconds = 180)
        )
        val controller = createController(resolveLocalUri = { _ -> localFile.toURI().toString() })
        val service = createService(controller)

        setUiState(
            controller,
            controller.state.value.copy(
                queue = queue,
                currentTrackIndex = 1,
                activeTrack = queue[1],
                streamLoading = true,
                isBuffering = true,
                isPlaying = false
            )
        )
        setBooleanField(controller, "userPausedPlayback", false)
        setBooleanField(controller, "expectingAutoPlay", true)

        // Penetration attack: user hits Pause WHILE streamLoading == true!
        controller.togglePlayPause()

        assertTrue(
            "togglePlayPause during streamLoading must record userPausedPlayback=true instead of dropping intent",
            controller.isUserPaused()
        )
        assertFalse(
            "togglePlayPause during streamLoading must clear expectingAutoPlay so audio won't blast later",
            getBooleanField(controller, "expectingAutoPlay")
        )
        assertFalse(controller.state.value.isPlaying)
        assertNotNull(service)
    }

    @Test
    fun penetration_concurrentPlayPauseSkipErrorsAndNetworkDrops_neverWedgesFlagsOrCrashes() {
        val localFile = createTempAudioPlaceholder("pen_burst.mp3")
        val queue = (0 until 8).map { i ->
            QueueTrack("burstTrk00$i", "Burst $i", "Artist", durationSeconds = 200)
        }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val net = cm.activeNetwork!!
        val goodCaps = buildValidatedWifiCaps()
        shadowCm.setDefaultNetworkActive(true)
        shadowCm.setNetworkCapabilities(net, goodCaps)
        val monitor = NetworkMonitor(context).also { monitorsToRelease.add(it) }

        val controller = createController(
            networkMonitor = monitor,
            resolveLocalUri = { _ -> localFile.toURI().toString() }
        )
        val service = createService(controller)

        val listenerField = MusicPlayerController::class.java.getDeclaredField("playerListener")
            .apply { isAccessible = true }
        val listener = listenerField.get(controller) as Player.Listener

        controller.loadAndPlayTrack(queue[0], queue, 0)

        // Rapidly interleave 60 adversarial concurrent events: skip, togglePlayPause, seek, error, network drop
        repeat(60) { i ->
            when (i % 6) {
                0 -> controller.playNextTrack()
                1 -> controller.togglePlayPause()
                2 -> controller.seekTo((i * 3).toDouble())
                3 -> listener.onPlayerError(
                    PlaybackException(
                        "Simulated transient network error",
                        IOException("Connection reset"),
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                    )
                )
                4 -> {
                    shadowCm.setDefaultNetworkActive(false)
                    shadowCm.setNetworkCapabilities(net, ShadowNetworkCapabilities.newInstance())
                    monitor.refreshCurrentConnectivity()
                }
                else -> {
                    shadowCm.setDefaultNetworkActive(true)
                    shadowCm.setNetworkCapabilities(net, goodCaps)
                    monitor.refreshCurrentConnectivity()
                    controller.playPreviousTrack()
                }
            }
        }
        // Settle network back online and pump main looper
        shadowCm.setDefaultNetworkActive(true)
        shadowCm.setNetworkCapabilities(net, goodCaps)
        monitor.refreshCurrentConnectivity()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(1_200L, TimeUnit.MILLISECONDS)

        val settled = controller.state.value
        assertNotNull("Controller activeTrack must stay valid after 60-action penetration burst", settled.activeTrack)
        assertTrue(settled.currentTrackIndex in settled.queue.indices)
        assertFalse(
            "Error recovery lock must never remain wedged after settling",
            getBooleanField(controller, "isErrorRecoveryInFlight")
        )
        assertFalse(
            "End-of-track auto-advance lock must not stay wedged",
            getBooleanField(controller, "isAdvancingTrackOnEnd")
        )
        assertNotNull(service)
    }

    // ============================================================================================
    // Helpers
    // ============================================================================================

    private fun buildValidatedWifiCaps(): NetworkCapabilities {
        return ShadowNetworkCapabilities.newInstance().apply {
            Shadows.shadowOf(this).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            Shadows.shadowOf(this).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            Shadows.shadowOf(this).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun setServiceActivePlayerForTest(player: Player?) {
        val field = SdMusicPlaybackService::class.java.getDeclaredField("_activePlayerFlow")
            .apply { isAccessible = true }
        val flow = field.get(null) as MutableStateFlow<Player?>
        flow.value = player
    }

    private fun createController(
        networkMonitor: NetworkMonitor? = null,
        resolveLocalUri: ((String) -> String?)? = null
    ): MusicPlayerController {
        val interceptor = Interceptor { chain ->
            val req: Request = chain.request()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("{}".toResponseBody("application/json".toMediaType()))
                .build()
        }
        val http = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val repo = MusicRepository(MusicApiClient(httpClient = http, apiBaseUrl = ""))
        return MusicPlayerController(
            context = context,
            repository = repo,
            networkMonitor = networkMonitor
        ).apply {
            resolveLocalAudioUri = resolveLocalUri
        }.also { controllersToRelease.add(it) }
    }

    private fun createService(delegate: PlaybackActionDelegate): TestHarnessService {
        val controller = Robolectric.buildService(TestHarnessService::class.java)
        activeServiceController = controller
        val service = controller.get()
        service.testDelegate = delegate
        controller.create()
        return service
    }

    private fun createTempAudioPlaceholder(name: String): File {
        val f = File(context.cacheDir, name)
        if (!f.exists()) {
            f.writeBytes(byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00)) // minimal ID3 header bytes
        }
        return f
    }

    private fun setUiState(controller: MusicPlayerController, state: MusicPlayerUiState) {
        val field = MusicPlayerController::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(controller) as MutableStateFlow<MusicPlayerUiState>
        flow.value = state
    }

    private fun setBooleanField(target: Any, name: String, value: Boolean) {
        val f = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
        f.setBoolean(target, value)
    }

    private fun getBooleanField(target: Any, name: String): Boolean {
        val f = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
        return f.getBoolean(target)
    }

    class TestHarnessService : SdMusicPlaybackService() {
        var testDelegate: PlaybackActionDelegate? = null
        var updateNotificationCalls = 0
        override fun playbackDelegate(): PlaybackActionDelegate? = testDelegate
        override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
            updateNotificationCalls += 1
            super.onUpdateNotification(session, startInForegroundRequired)
        }
    }

    private class SimpleTestDelegate : PlaybackActionDelegate {
        var stopOnTaskRemovedCount = 0
        val seekPositions = mutableListOf<Long>()
        override fun hasActiveTrack(): Boolean = true
        override fun hasActiveQueue(): Boolean = true
        override fun isTransitioningTrack(): Boolean = false
        override fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean = false
        override fun skipToNextFromSession() = Unit
        override fun skipToPreviousFromSession() = Unit
        override fun resumeOrRetryFromSession() = Unit
        override fun stopPlaybackOnTaskRemoved() {
            stopOnTaskRemovedCount += 1
        }
        override fun onExternalSeekRequested(positionMs: Long) {
            seekPositions.add(positionMs)
        }
    }

    private class FakePlaybackPlayer(
        private var playbackState: Int,
        private val mediaId: String,
        private var playWhenReady: Boolean
    ) : androidx.media3.common.SimpleBasePlayer(Looper.getMainLooper()) {
        override fun getState(): State = State.Builder()
            .setPlaybackState(playbackState)
            .setPlayWhenReady(playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaylist(
                listOf(
                    MediaItemData.Builder(mediaId)
                        .setMediaItem(MediaItem.Builder().setMediaId(mediaId).setUri("https://example.com/$mediaId.mp3").build())
                        .build()
                )
            )
            .setCurrentMediaItemIndex(0)
            .build()

        override fun handleSetPlayWhenReady(playWhenReady: Boolean) =
            com.google.common.util.concurrent.Futures.immediateVoidFuture().also {
                this.playWhenReady = playWhenReady
            }
    }
}
