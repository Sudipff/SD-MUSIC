package com.sdmusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.core.config.RuntimeConfigManager
import com.sdmusic.app.core.security.LocalDataCipher
import com.sdmusic.app.core.security.RuntimeSecurityGuard
import com.sdmusic.app.core.security.SecurityPosture
import com.sdmusic.app.data.firestore.ListenTogetherRole
import com.sdmusic.app.data.firestore.ListenTogetherSessionStore
import com.sdmusic.app.data.firestore.OperationType
import com.sdmusic.app.data.firestore.handleFirestoreError
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.player.PersistedPlaybackSession
import com.sdmusic.app.player.PlaybackSessionStore
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecurityHardeningTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        LocalDataCipher.forceEncryptionForTesting = true
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(ListenTogetherSessionStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("sd_music_playback_session_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("sd_music_app_update", Context.MODE_PRIVATE)
            .edit().clear().commit()
        File(context.filesDir, "sd_library").deleteRecursively()
        File(context.filesDir, "updates").deleteRecursively()
        File(context.filesDir, "outside.apk").delete()
        File(context.filesDir, "outside_audio.m4a").delete()
    }

    @After
    fun tearDown() {
        LocalDataCipher.forceEncryptionForTesting = false
    }

    @Test
    fun localDataCipher_isRelaxedInDebugBuildsByDefault() {
        LocalDataCipher.forceEncryptionForTesting = false
        val raw = """{"sample":"value"}"""
        val stored = LocalDataCipher.encrypt(raw)
        assertFalse(LocalDataCipher.isEncrypted(stored))
        assertEquals(raw, stored)
        assertEquals(raw, LocalDataCipher.decryptOrLegacyPlaintext(stored))
    }

    @Test
    fun localDataCipher_encryptsWithEnvelopeAndRejectsTamperedCiphertext() {
        val secret = """{"roomCode":"AB12CD34","token":"sensitive"}"""
        val encrypted = LocalDataCipher.encrypt(secret)

        assertTrue(LocalDataCipher.isEncrypted(encrypted))
        assertFalse(encrypted.contains("AB12CD34"))
        assertEquals(secret, LocalDataCipher.decryptOrLegacyPlaintext(encrypted))

        // Tampering with ciphertext bytes must fail GCM authentication and return null
        val tampered = encrypted.dropLast(4) + "AAAA"
        assertNull(LocalDataCipher.decryptOrLegacyPlaintext(tampered))

        // Legacy unencrypted strings remain readable for migration
        assertEquals("legacy_plain", LocalDataCipher.decryptOrLegacyPlaintext("legacy_plain"))
    }

    @Test
    fun listenTogetherSessionStore_encryptsAtRest_andMigratesLegacyPlaintext() {
        val store = ListenTogetherSessionStore(context)
        store.save("AB3K9M2P", ListenTogetherRole.ADMIN, "Sudip")

        val prefs = context.getSharedPreferences(ListenTogetherSessionStore.PREFS_NAME, Context.MODE_PRIVATE)
        val rawCode = prefs.getString("active_room_code", null)
        val rawRole = prefs.getString("active_room_role", null)
        val rawName = prefs.getString("active_room_display_name", null)
        assertTrue(LocalDataCipher.isEncrypted(rawCode))
        assertTrue(LocalDataCipher.isEncrypted(rawRole))
        assertTrue(LocalDataCipher.isEncrypted(rawName))
        assertFalse(rawCode.orEmpty().contains("AB3K9M2P"))

        val loaded = store.load()
        assertNotNull(loaded)
        assertEquals("AB3K9M2P", loaded?.roomCode)
        assertEquals(ListenTogetherRole.ADMIN, loaded?.role)
        assertEquals("Sudip", loaded?.displayName)

        // Simulate legacy plaintext preferences and verify transparent migration
        prefs.edit()
            .putString("active_room_code", "ZX9Q7W2L")
            .putString("active_room_role", ListenTogetherRole.GUEST.wireValue)
            .putString("active_room_display_name", "Riya")
            .commit()

        val migrated = store.load()
        assertEquals("ZX9Q7W2L", migrated?.roomCode)
        assertEquals(ListenTogetherRole.GUEST, migrated?.role)
        assertTrue(LocalDataCipher.isEncrypted(prefs.getString("active_room_code", null)))
    }

    @Test
    fun playbackSessionStore_encryptsSessionPayloadAtRest_andRestoresCleanly() {
        val store = PlaybackSessionStore(context)
        val track = QueueTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Secret Listening Track",
            artist = "Test Artist",
            thumbnail = "https://example.com/thumb.jpg"
        )
        store.save(
            PersistedPlaybackSession(
                queue = listOf(track),
                currentTrackIndex = 0,
                activeTrack = track,
                positionMs = 42_000L,
                durationMs = 180_000L,
                shuffleEnabled = true,
                repeatMode = RepeatMode.ALL
            ),
            commitImmediately = true
        )

        val prefs = context.getSharedPreferences("sd_music_playback_session_v1", Context.MODE_PRIVATE)
        val storedJson = prefs.getString("session_v1", null)
        assertTrue(LocalDataCipher.isEncrypted(storedJson))
        assertFalse(storedJson.orEmpty().contains("Secret Listening Track"))

        val freshStore = PlaybackSessionStore(context)
        val restored = freshStore.load()
        assertNotNull(restored)
        assertEquals("dQw4w9WgXcQ", restored?.activeTrack?.videoId)
        assertEquals("Secret Listening Track", restored?.activeTrack?.title)
        assertEquals(42_000L, restored?.positionMs)
        assertEquals(RepeatMode.ALL, restored?.repeatMode)
    }

    @Test
    fun userLibraryRepository_encryptsLibraryFileAtRest() = runBlocking<Unit> {
        val repo = UserLibraryRepository(context)
        val track = QueueTrack(
            videoId = "libSecTrack01",
            title = "Private Liked Track",
            artist = "Indie Artist",
            thumbnail = "https://example.com/art.jpg"
        )
        repo.toggleLike(track, session = null)

        val libraryFile = File(File(context.filesDir, "sd_library"), "library_v1.json")
        assertTrue(libraryFile.exists())
        val onDisk = libraryFile.readText()
        assertTrue(LocalDataCipher.isEncrypted(onDisk))
        assertFalse(onDisk.contains("Private Liked Track"))

        val freshRepo = UserLibraryRepository(context)
        freshRepo.loadFromDisk()
        assertTrue(freshRepo.state.value.likedIds.contains("libSecTrack01"))
    }

    @Test
    fun firestoreErrorHandler_redactsUserUidAndNeverExposesEmailOrProviderData() {
        val json = handleFirestoreError(
            exception = RuntimeException("PERMISSION_DENIED"),
            operationType = OperationType.WRITE,
            path = "users/sensitiveUid12345/playlists/my_list"
        )
        val parsed = org.json.JSONObject(json)
        assertFalse(json.contains("sensitiveUid12345"))
        assertEquals("users/<redacted>/playlists/my_list", parsed.optString("path"))
        assertFalse(json.contains("authInfo"))
        assertFalse(json.contains("email"))
        assertFalse(json.contains("providerInfo"))
    }

    @Test
    fun appUpdateManager_rejectsApkPathOutsideUpdatesDirectory() {
        val outsideApk = File(context.filesDir, "outside.apk").apply { writeText("evil") }
        context.getSharedPreferences("sd_music_app_update", Context.MODE_PRIVATE)
            .edit()
            .putString("apk_path", outsideApk.absolutePath)
            .putInt("version_code", 999)
            .putString("version_name", "9.9.9")
            .commit()

        val manager = AppUpdateManager(
            baseHttpClient = OkHttpClient(),
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 100,
            currentVersionName = "1.0.0",
            appContext = context
        )

        assertTrue(manager.uiState.value.status is AppUpdateStatus.Idle)
    }

    @Test
    fun offlineDownloadManager_confinesLocalAudioPathToFilesDir() = runBlocking<Unit> {
        val repo = UserLibraryRepository(context)
        val outsideFile = File(context.filesDir.parentFile, "outside_audio.m4a").apply {
            writeBytes(ByteArray(24_000) { 1 })
        }
        val track = QueueTrack(
            videoId = "pathEscape01",
            title = "Outside Path Track",
            artist = "Test",
            thumbnail = ""
        )
        repo.saveOfflineTrack(
            OfflineTrack(
                track = track,
                localPath = outsideFile.absolutePath,
                sizeBytes = outsideFile.length()
            )
        )

        val manager = OfflineDownloadManager(
            context = context,
            httpClient = OkHttpClient(),
            musicRepository = MusicRepository(),
            libraryRepository = repo
        )

        assertNull(manager.getLocalAudioFile("pathEscape01"))
        outsideFile.delete()
    }

    @Test
    fun runtimeSecurityGuard_blocksRootedOrEmulatedInRelease_butNotInDebug() {
        val posture = RuntimeSecurityGuard.evaluate(context)
        assertNotNull(posture)

        val rootedRelease = SecurityPosture(
            isDebugBuild = false,
            isDebuggerAttached = false,
            isDebuggableFlagTampered = false,
            isRooted = true,
            isEmulator = false,
            signingCertSha256 = null
        )
        assertTrue(rootedRelease.isCompromisedEnvironmentInRelease)
        assertTrue(rootedRelease.isBlockedInRelease)

        val emulatorRelease = rootedRelease.copy(isRooted = false, isEmulator = true)
        assertTrue(emulatorRelease.isCompromisedEnvironmentInRelease)
        assertTrue(emulatorRelease.isBlockedInRelease)

        val rootedDebug = rootedRelease.copy(isDebugBuild = true, isEmulator = true)
        assertFalse(rootedDebug.isCompromisedEnvironmentInRelease)
        assertFalse(rootedDebug.isBlockedInRelease)
    }

    @Test
    fun sharedPreferences_serviceFlagsPlaybackOrderAndUpdatesAreEncryptedAtRest() {
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, enabled = true, commit = true)
        val flagsPrefs = context.getSharedPreferences("sd_music_service_flags", Context.MODE_PRIVATE)
        val storedFlag = flagsPrefs.getString("keep_playback_when_app_closed_v2", null)
        assertTrue(LocalDataCipher.isEncrypted(storedFlag))
        assertTrue(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))

        val playbackStore = PlaybackSessionStore(context)
        playbackStore.savePlaybackOrder(RepeatMode.ONE, shuffleEnabled = true, commitImmediately = true)
        val playbackPrefs = context.getSharedPreferences("sd_music_playback_session_v1", Context.MODE_PRIVATE)
        val rawRepeat = playbackPrefs.getString("playback_order_repeat_mode_v1", null)
        val rawShuffle = playbackPrefs.getString("playback_order_shuffle_enabled_v1", null)
        assertTrue(LocalDataCipher.isEncrypted(rawRepeat))
        assertTrue(LocalDataCipher.isEncrypted(rawShuffle))
        assertFalse(rawRepeat.orEmpty().contains("ONE"))
        val (restoredRepeat, restoredShuffle) = PlaybackSessionStore(context).loadPlaybackOrder()
        assertEquals(RepeatMode.ONE, restoredRepeat)
        assertTrue(restoredShuffle)

        AppUpdateManager.onPackageReplaced(context)
        val updatePrefs = context.getSharedPreferences("sd_music_app_update", Context.MODE_PRIVATE)
        val rawUpdatedVer = updatePrefs.getString("just_updated_version", null)
        assertTrue(LocalDataCipher.isEncrypted(rawUpdatedVer))
        assertNotNull(AppUpdateManager.consumeJustUpdatedVersion(context))
    }

    @Test
    fun runtimeConfigManager_fetchesSanitizesAndEncryptsServerConfig() = runBlocking<Unit> {
        val serverPayload = """
            {
              "minSupportedVersionCode": 5,
              "latestVersionCode": 12,
              "latestVersionName": "1.2.0",
              "updateUrl": "http://localhost:8080/evil.json",
              "gaanaApiBaseUrl": "https://gaana-api.sudipdebnathgff1.workers.dev/api/",
              "mandatoryUpdate": true,
              "enforceSecurityGate": true,
              "lastFmConfigured": true
            }
        """.trimIndent()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(serverPayload.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val manager = RuntimeConfigManager(
            context = context,
            httpClient = client,
            configEndpointUrl = "https://sd-music.sudipdebnathgff1.workers.dev/api/config"
        )
        val cfg = manager.refresh()

        assertEquals(5, cfg.minSupportedVersionCode)
        assertEquals(12, cfg.latestVersionCode)
        assertEquals("1.2.0", cfg.latestVersionName)
        // Rejects insecure http://localhost updateUrl and falls back safely
        assertTrue(cfg.updateUrl.startsWith("https://"))
        assertEquals("https://gaana-api.sudipdebnathgff1.workers.dev/api", cfg.gaanaApiBaseUrl)
        assertTrue(cfg.lastFmConfigured)

        val prefs = context.getSharedPreferences(RuntimeConfigManager.PREFS_NAME, Context.MODE_PRIVATE)
        val rawStored = prefs.getString("runtime_config_v1", null)
        assertTrue(LocalDataCipher.isEncrypted(rawStored))
        assertFalse(rawStored.orEmpty().contains("1.2.0"))

        val reloaded = RuntimeConfigManager(context = context, httpClient = client).current()
        assertEquals(12, reloaded.latestVersionCode)
        assertEquals("1.2.0", reloaded.latestVersionName)
    }

    @Test
    fun mainActivity_launchesWithoutCrashing() {
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(context)
        }
        val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java)
        val activity = controller.create().start().resume().get()
        assertNotNull(activity)
        assertFalse(activity.isFinishing)
    }
}

