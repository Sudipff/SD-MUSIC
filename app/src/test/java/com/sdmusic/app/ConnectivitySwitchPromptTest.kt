package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Binder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.screens.ConnectivitySwitchDialog
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.ConnectivityPromptMode
import com.sdmusic.app.ui.viewmodel.MusicViewModel
import com.sdmusic.app.ui.viewmodel.resolveConnectivityPrompt
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConnectivitySwitchPromptTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            if (predicate()) return
            Thread.sleep(25L)
        }
        assertTrue("Timed out waiting for condition", predicate())
    }

    private fun setSimulatedConnectivity(context: Context, online: Boolean) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val activeNetwork = cm.activeNetwork
        if (online) {
            val caps = ShadowNetworkCapabilities.newInstance()
            Shadows.shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowCm.setNetworkCapabilities(activeNetwork, caps)
        } else {
            shadowCm.setNetworkCapabilities(activeNetwork, null)
        }
    }

    private fun createViewModel(context: Context): MusicViewModel {
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val mockHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val tempCacheDir = java.io.File(context.cacheDir, "connectivity_test_cache_${System.nanoTime()}")
        val diskCacheStore = DiscoveryDiskCacheStore(tempCacheDir)
        val api = MusicApiClient(
            httpClient = mockHttpClient,
            apiBaseUrl = "",
            diskCacheStore = diskCacheStore
        )
        val repository = MusicRepository(api)
        val libraryRepo = UserLibraryRepository(context, mockHttpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, mockHttpClient, repository, libraryRepo)
        val playerController = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
        val auth = FirebaseAuth.getInstance()
        val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

        return MusicViewModel(
            authClient = FirebaseAuthClient(context),
            repository = repository,
            preferencesRepository = MusicPreferencesRepository(context),
            playerController = playerController,
            networkMonitor = networkMonitor,
            appUpdateManager = AppUpdateManager(mockHttpClient, versionFileUrl = ""),
            userLibraryRepository = libraryRepo,
            offlineDownloadManager = offlineDownloadManager,
            firestoreLikedTracksRepository = FirestoreLikedTracksRepository(db, auth),
            firestoreUserDataRepository = FirestoreUserDataRepository(db, auth),
            listenTogetherRepository = ListenTogetherRepository(db, auth)
        )
    }

    @Test
    fun resolveConnectivityPrompt_onlyPromptsOnModeVsNetworkMismatch() {
        assertEquals(
            ConnectivityPromptMode.CONTINUE_OFFLINE,
            resolveConnectivityPrompt(isOfflineMode = false, isNetworkOnline = false)
        )
        assertNull(resolveConnectivityPrompt(isOfflineMode = false, isNetworkOnline = true))
        assertEquals(
            ConnectivityPromptMode.CONTINUE_ONLINE,
            resolveConnectivityPrompt(isOfflineMode = true, isNetworkOnline = true)
        )
        assertNull(resolveConnectivityPrompt(isOfflineMode = true, isNetworkOnline = false))
    }

    @Test
    fun viewModel_startupAndRestart_autoSelectsOnlineOrOfflineWithoutPopup() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Startup when online -> Online mode automatically, no popup
        setSimulatedConnectivity(context, online = true)
        val onlineVm = createViewModel(context)
        waitUntil { !onlineVm.uiState.value.isOffline && onlineVm.uiState.value.pendingConnectivityPrompt == null }
        assertFalse(onlineVm.uiState.value.isOffline)
        assertNull(onlineVm.uiState.value.pendingConnectivityPrompt)

        // Simulated app restart when offline -> Offline mode automatically, no popup
        setSimulatedConnectivity(context, online = false)
        val restartedOfflineVm = createViewModel(context)
        waitUntil { restartedOfflineVm.uiState.value.isOffline && restartedOfflineVm.uiState.value.pendingConnectivityPrompt == null }
        assertTrue(restartedOfflineVm.uiState.value.isOffline)
        assertNull(restartedOfflineVm.uiState.value.pendingConnectivityPrompt)

        // Simulated app restart when online again -> Online mode automatically, no popup
        setSimulatedConnectivity(context, online = true)
        val restartedOnlineVm = createViewModel(context)
        waitUntil { !restartedOnlineVm.uiState.value.isOffline && restartedOnlineVm.uiState.value.pendingConnectivityPrompt == null }
        assertFalse(restartedOnlineVm.uiState.value.isOffline)
        assertNull(restartedOnlineVm.uiState.value.pendingConnectivityPrompt)
    }

    @Test
    fun viewModel_inAppDisconnectAndReconnect_requiresContinueToSwitchAndCancelKeepsMode() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setSimulatedConnectivity(context, online = true)
        val vm = createViewModel(context)
        waitUntil { !vm.uiState.value.isOffline }

        // 1. Internet drops while inside the app -> shows Continue Offline popup, keeps Online mode until confirmed
        vm.onConnectivityChanged(online = false)
        assertEquals(ConnectivityPromptMode.CONTINUE_OFFLINE, vm.uiState.value.pendingConnectivityPrompt)
        assertFalse(vm.uiState.value.isOffline)

        // 2. User taps Cancel -> closes popup and remains in Online mode
        vm.dismissConnectivityPrompt()
        assertNull(vm.uiState.value.pendingConnectivityPrompt)
        assertFalse(vm.uiState.value.isOffline)

        // 3. Internet drops again & user taps Continue -> switches to Offline mode
        vm.onConnectivityChanged(online = false)
        assertEquals(ConnectivityPromptMode.CONTINUE_OFFLINE, vm.uiState.value.pendingConnectivityPrompt)
        vm.confirmConnectivityPrompt()
        assertNull(vm.uiState.value.pendingConnectivityPrompt)
        assertTrue(vm.uiState.value.isOffline)

        // 4. Internet returns while in Offline mode -> shows Continue Online popup, keeps Offline mode until confirmed
        vm.onConnectivityChanged(online = true)
        assertEquals(ConnectivityPromptMode.CONTINUE_ONLINE, vm.uiState.value.pendingConnectivityPrompt)
        assertTrue(vm.uiState.value.isOffline)

        // 5. User taps Cancel -> closes popup and remains in Offline mode
        vm.dismissConnectivityPrompt()
        assertNull(vm.uiState.value.pendingConnectivityPrompt)
        assertTrue(vm.uiState.value.isOffline)

        // 6. Internet returns & user taps Continue -> switches back to Online mode
        vm.onConnectivityChanged(online = true)
        assertEquals(ConnectivityPromptMode.CONTINUE_ONLINE, vm.uiState.value.pendingConnectivityPrompt)
        vm.confirmConnectivityPrompt()
        assertNull(vm.uiState.value.pendingConnectivityPrompt)
        assertFalse(vm.uiState.value.isOffline)
    }

    @Test
    fun connectivitySwitchDialog_rendersMessagesAndHandlesCancelAndContinueClicks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var mode by mutableStateOf<ConnectivityPromptMode?>(ConnectivityPromptMode.CONTINUE_OFFLINE)
        var confirmedCount = 0
        var dismissedCount = 0

        composeRule.setContent {
            SdMusicTheme {
                mode?.let { current ->
                    ConnectivitySwitchDialog(
                        mode = current,
                        onConfirm = {
                            confirmedCount++
                            mode = null
                        },
                        onDismiss = {
                            dismissedCount++
                            mode = null
                        }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("connectivity_switch_dialog").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.connectivity_continue_offline_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.connectivity_continue_offline_body)).assertIsDisplayed()
        composeRule.onNodeWithTag("connectivity_switch_cancel").assertIsDisplayed()
        composeRule.onNodeWithTag("connectivity_switch_confirm").assertIsDisplayed()

        // Tap Cancel -> dismiss callback runs and dialog closes
        composeRule.onNodeWithTag("connectivity_switch_cancel").performClick()
        assertEquals(1, dismissedCount)
        assertEquals(0, confirmedCount)
        assertTrue(composeRule.onAllNodesWithTag("connectivity_switch_dialog").fetchSemanticsNodes().isEmpty())

        // Show Continue Online dialog and tap Continue -> confirm callback runs
        composeRule.runOnIdle {
            mode = ConnectivityPromptMode.CONTINUE_ONLINE
        }
        composeRule.onNodeWithTag("connectivity_switch_dialog").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.connectivity_continue_online_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.connectivity_continue_online_body)).assertIsDisplayed()
        composeRule.onNodeWithTag("connectivity_switch_confirm").performClick()
        assertEquals(1, confirmedCount)
        assertEquals(1, dismissedCount)
        assertTrue(composeRule.onAllNodesWithTag("connectivity_switch_dialog").fetchSemanticsNodes().isEmpty())
    }
}
