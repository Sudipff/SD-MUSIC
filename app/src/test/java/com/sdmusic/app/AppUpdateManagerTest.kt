package com.sdmusic.app

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.data.update.AppVersionManifest
import com.sdmusic.app.data.update.PackageReplacedReceiver
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppUpdateManagerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("sd_music_app_update", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        File(context.filesDir, "updates").deleteRecursively()
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancelAll()
    }

    @Test
    fun githubLatestRelease_selectsBestNonDebugApkAsset_andSurfacesAvailablePrompt() = runBlocking {
        val githubJson = """
            {
              "tag_name": "v2.4.0",
              "html_url": "https://github.com/Sudipff/SD-MUSIC/releases/tag/v2.4.0",
              "body": "## What's New\nFaster streaming engine & battery saver\nversionCode: 240",
              "assets": [
                {
                  "name": "sd-music-v2.4.0-debug.apk",
                  "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/v2.4.0/sd-music-v2.4.0-debug.apk",
                  "size": 18000000
                },
                {
                  "name": "sd-music-v2.4.0-arm64-v8a-release.apk",
                  "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/v2.4.0/sd-music-v2.4.0-arm64-v8a-release.apk",
                  "size": 15200000
                },
                {
                  "name": "sd-music-v2.4.0-armeabi-v7a-release.apk",
                  "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/v2.4.0/sd-music-v2.4.0-armeabi-v7a-release.apk",
                  "size": 14100000
                }
              ]
            }
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(githubJson.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 100,
            currentVersionName = "1.0.0",
            appContext = context,
            supportedAbis = arrayOf("arm64-v8a", "armeabi-v7a")
        )

        val status = manager.checkForUpdate(isManual = false)
        assertTrue(status is AppUpdateStatus.Available)
        val manifest = (status as AppUpdateStatus.Available).manifest
        assertEquals("2.4.0", manifest.versionName)
        assertEquals(240, manifest.versionCode)
        assertEquals("sd-music-v2.4.0-arm64-v8a-release.apk", manifest.apkFileName)
        assertEquals(15200000L, manifest.apkSizeBytes)
        assertTrue(manager.uiState.value.showUpdateDialog)
    }

    @Test
    fun githubLatest404_fallsBackToReleasesListAndSkipsDrafts() = runBlocking {
        val listJson = """
            [
              {
                "tag_name": "v9.9.9",
                "draft": true,
                "assets": []
              },
              {
                "tag_name": "v1.5.0",
                "draft": false,
                "html_url": "https://github.com/Sudipff/SD-MUSIC/releases/tag/v1.5.0",
                "body": "Stable build",
                "assets": [
                  {
                    "name": "sd-music-v1.5.0-universal.apk",
                    "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/v1.5.0/sd-music-v1.5.0-universal.apk",
                    "size": 12000000
                  }
                ]
              }
            ]
        """.trimIndent()

        val requestedUrls = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                requestedUrls += url
                if (url.endsWith("/releases/latest")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("""{"message":"Not Found"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(listJson.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 1,
            currentVersionName = "1.0.0",
            appContext = context
        )

        val status = manager.checkForUpdate(isManual = true)
        assertTrue(status is AppUpdateStatus.Available)
        assertEquals("1.5.0", (status as AppUpdateStatus.Available).manifest.versionName)
        assertTrue(requestedUrls.any { it.endsWith("/releases/latest") })
        assertTrue(requestedUrls.any { it.contains("/releases?per_page=10") })
    }

    @Test
    fun backgroundDownload_foregroundNotifiesHomeBanner_andPersistsAcrossRestart() = runBlocking {
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val fakeApkPayload = ByteArray(16 * 1024) { (it % 127).toByte() }
        val latestJson = """
            {
              "tag_name": "v2.0.0",
              "html_url": "https://github.com/Sudipff/SD-MUSIC/releases/tag/v2.0.0",
              "body": "APK download test\nversionCode: 200",
              "assets": [
                {
                  "name": "sd-music-v2.0.0.apk",
                  "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/v2.0.0/sd-music-v2.0.0.apk",
                  "size": ${fakeApkPayload.size}
                }
              ]
            }
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                if (url.endsWith(".apk")) {
                    Thread.sleep(150)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(fakeApkPayload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(latestJson.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 100,
            currentVersionName = "1.0.0",
            appContext = context
        )
        manager.setAppForegroundState(true)

        var inAppCompleteVersion: String? = null
        manager.onInAppDownloadCompleteNotice = { manifest ->
            inAppCompleteVersion = manifest.versionName
        }

        val available = manager.checkForUpdate(isManual = false) as AppUpdateStatus.Available
        assertTrue(manager.startApkDownload(available.manifest))
        manager.moveDownloadToBackground()
        assertTrue(manager.uiState.value.isDownloadingInBackground)
        assertFalse(manager.uiState.value.showDownloadDialog)

        // Wait for download job completion
        var attempts = 0
        while (manager.uiState.value.status !is AppUpdateStatus.ReadyToInstall && attempts < 100) {
            delay(30)
            attempts++
        }
        delay(50)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val ready = manager.uiState.value.status as? AppUpdateStatus.ReadyToInstall
        assertNotNull("Expected ReadyToInstall status", ready)
        assertEquals("2.0.0", ready!!.manifest.versionName)
        assertTrue(File(ready.apkFilePath).exists())
        assertTrue(manager.uiState.value.showHomeInstallBanner)
        assertEquals("2.0.0", inAppCompleteVersion)

        // Re-creating AppUpdateManager restores the persisted APK immediately for Settings & Home
        val restoredManager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 100,
            currentVersionName = "1.0.0",
            appContext = context
        )
        val restoredStatus = restoredManager.uiState.value.status as? AppUpdateStatus.ReadyToInstall
        assertNotNull(restoredStatus)
        assertEquals("2.0.0", restoredStatus!!.manifest.versionName)
        assertEquals(ready.apkFilePath, restoredStatus.apkFilePath)
    }

    @Test
    fun backgroundDownload_whenOutsideApp_postsSystemNotification() = runBlocking {
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val fakeApkPayload = ByteArray(8 * 1024) { 42 }
        val latestJson = """
            {
              "tag_name": "v2.1.0",
              "html_url": "https://github.com/Sudipff/SD-MUSIC/releases/tag/v2.1.0",
              "body": "Background system notification test\nversionCode: 210",
              "assets": [
                {
                  "name": "sd-music-v2.1.0.apk",
                  "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/v2.1.0/sd-music-v2.1.0.apk",
                  "size": ${fakeApkPayload.size}
                }
              ]
            }
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                if (url.endsWith(".apk")) {
                    Thread.sleep(150)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(fakeApkPayload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(latestJson.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 100,
            currentVersionName = "1.0.0",
            appContext = context
        )

        val available = manager.checkForUpdate(isManual = false) as AppUpdateStatus.Available
        manager.setAppForegroundState(false)
        assertTrue(manager.startApkDownload(available.manifest))
        manager.moveDownloadToBackground()

        var attempts = 0
        while (manager.uiState.value.status !is AppUpdateStatus.ReadyToInstall && attempts < 100) {
            delay(30)
            attempts++
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val nm = context.getSystemService(NotificationManager::class.java)!!
        val notifications = Shadows.shadowOf(nm).allNotifications
        assertTrue(notifications.isNotEmpty())
        val extras = notifications.last().extras
        val title = extras.getString(android.app.Notification.EXTRA_TITLE).orEmpty()
        assertTrue(title.contains("2.1.0"))
        assertTrue(title.contains("Ready to Install"))
    }

    @Test
    fun packageReplacedReceiver_cleansApkFilesAndMarksJustUpdated() {
        val updatesDir = File(context.filesDir, "updates").apply { mkdirs() }
        val dummyApk = File(updatesDir, "sd-music-v2.0.0.apk").apply { writeText("apk-bytes") }
        assertTrue(dummyApk.exists())

        val receiver = PackageReplacedReceiver()
        receiver.onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        assertFalse("Downloaded APK should be deleted after update install", dummyApk.exists())
        val justUpdated = AppUpdateManager.consumeJustUpdatedVersion(context)
        assertNotNull(justUpdated)
    }

    @Test
    fun matchingInstalledVersion_returnsUpToDate_andHidesAllPrompts() = runBlocking {
        val sameReleaseJson = """
            {
              "tag_name": "v1.0.1",
              "html_url": "https://github.com/Sudipff/SD-MUSIC/releases/tag/v1.0.1",
              "body": "Release v1.0.1\nversionCode: 12",
              "assets": [
                {
                  "name": "app-release.apk",
                  "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/v1.0.1/app-release.apk",
                  "size": 15000000
                }
              ]
            }
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(sameReleaseJson.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 12,
            currentVersionName = "1.0.1",
            appContext = context
        )

        val status = manager.checkForUpdate(isManual = false)
        assertTrue(status is AppUpdateStatus.UpToDate)
        assertEquals("1.0.1", (status as AppUpdateStatus.UpToDate).currentVersionName)
        assertFalse(manager.uiState.value.showUpdateDialog)
        assertFalse(manager.uiState.value.showHomeInstallBanner)
        assertFalse(manager.uiState.value.showReadyToInstallDialog)
    }

    @Test
    fun newerReleaseAfterUpgrade_surfacesUpdateAvailableAgain() = runBlocking {
        val newerReleaseJson = """
            {
              "tag_name": "v1.0.2",
              "html_url": "https://github.com/Sudipff/SD-MUSIC/releases/tag/v1.0.2",
              "body": "Release v1.0.2\nversionCode: 13",
              "assets": [
                {
                  "name": "app-release.apk",
                  "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/v1.0.2/app-release.apk",
                  "size": 15200000
                }
              ]
            }
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(newerReleaseJson.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 12,
            currentVersionName = "1.0.1",
            appContext = context
        )

        val status = manager.checkForUpdate(isManual = false)
        assertTrue(status is AppUpdateStatus.Available)
        val manifest = (status as AppUpdateStatus.Available).manifest
        assertEquals("1.0.2", manifest.versionName)
        assertEquals(13, manifest.versionCode)
        assertTrue(manager.uiState.value.showUpdateDialog)
    }

    @Test
    fun staleDownloadedApkAfterUpgrade_isDeletedAndClearedOnInit() {
        val updatesDir = File(context.filesDir, "updates").apply { mkdirs() }
        val staleApk = File(updatesDir, "app-release.apk").apply { writeText("old-apk") }
        context.getSharedPreferences("sd_music_app_update", Context.MODE_PRIVATE)
            .edit()
            .putString("apk_path", staleApk.absolutePath)
            .putInt("version_code", 12)
            .putString("version_name", "1.0.1")
            .commit()

        val manager = AppUpdateManager(
            baseHttpClient = OkHttpClient(),
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 12,
            currentVersionName = "1.0.1",
            appContext = context
        )

        assertFalse("Stale APK must be deleted once installed version matches", staleApk.exists())
        assertTrue(manager.uiState.value.status is AppUpdateStatus.Idle)
        assertFalse(manager.uiState.value.showHomeInstallBanner)
        assertFalse(manager.uiState.value.showReadyToInstallDialog)
    }

    @Test
    fun downloadedUpdate_staysReadyWhenSameVersion_butSwitchesToNewerReleaseWhenPublished() = runBlocking {
        val updatesDir = File(context.filesDir, "updates").apply { mkdirs() }
        val downloadedApk = File(updatesDir, "app-release.apk").apply { writeText("apk-v101") }
        context.getSharedPreferences("sd_music_app_update", Context.MODE_PRIVATE)
            .edit()
            .putString("apk_path", downloadedApk.absolutePath)
            .putInt("version_code", 12)
            .putString("version_name", "1.0.1")
            .commit()

        var remoteTag = "v1.0.1"
        var remoteCode = 12
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val json = """
                    {
                      "tag_name": "$remoteTag",
                      "html_url": "https://github.com/Sudipff/SD-MUSIC/releases/tag/$remoteTag",
                      "body": "Release $remoteTag\nversionCode: $remoteCode",
                      "assets": [
                        {
                          "name": "app-release.apk",
                          "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/$remoteTag/app-release.apk",
                          "size": 15000000
                        }
                      ]
                    }
                """.trimIndent()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 11,
            currentVersionName = "1.0.0",
            appContext = context
        )

        // When GitHub still serves the same downloaded version, ReadyToInstall remains intact
        val sameStatus = manager.checkForUpdate(isManual = false)
        assertTrue(sameStatus is AppUpdateStatus.ReadyToInstall)
        assertTrue(manager.uiState.value.showHomeInstallBanner)

        // When GitHub publishes a strictly newer version, switch cleanly to Available
        remoteTag = "v1.0.2"
        remoteCode = 13
        val newerStatus = manager.checkForUpdate(isManual = false)
        assertTrue(newerStatus is AppUpdateStatus.Available)
        assertEquals("1.0.2", (newerStatus as AppUpdateStatus.Available).manifest.versionName)
        assertTrue(manager.uiState.value.showUpdateDialog)
        assertFalse(manager.uiState.value.showHomeInstallBanner)
    }

    @Test
    fun parseManifest_hidesVersionCodeAndReleaseHeaderFromDisplayedNotes() {
        val manager = AppUpdateManager(
            baseHttpClient = OkHttpClient(),
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 10,
            currentVersionName = "1.0.0",
            appContext = context
        )
        val rawJson = """
            {
              "tag_name": "v1.0.3",
              "html_url": "https://github.com/Sudipff/SD-MUSIC/releases/tag/v1.0.3",
              "body": "Release v1.0.3\n• Landscape header status bar fix\n• More playlists in From the community\n\nversionCode: 15",
              "assets": [
                {
                  "name": "app-release.apk",
                  "browser_download_url": "https://github.com/Sudipff/SD-MUSIC/releases/download/v1.0.3/app-release.apk",
                  "size": 15200000
                }
              ]
            }
        """.trimIndent()

        val manifest = manager.parseManifest(rawJson)
        assertEquals(15, manifest.versionCode)
        assertEquals("1.0.3", manifest.versionName)
        assertFalse(manifest.releaseNotes.contains("versionCode", ignoreCase = true))
        assertFalse(manifest.releaseNotes.contains("Release v1.0.3", ignoreCase = true))
        assertTrue(manifest.releaseNotes.contains("• Landscape header status bar fix"))
        assertTrue(manifest.releaseNotes.contains("• More playlists in From the community"))
    }

    @Test
    fun githubApiRateLimit403_fallsBackToWebRedirectAndDetectsNewVersion() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                requestedUrls += url
                if (url.contains("api.github.com")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("rate limit exceeded")
                        .body("""{"message":"API rate limit exceeded"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://github.com/Sudipff/SD-MUSIC/releases/tag/v2.5.0")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 10,
            currentVersionName = "2.0.0",
            appContext = context
        )

        val status = manager.checkForUpdate(isManual = false)
        assertTrue(status is AppUpdateStatus.Available)
        val manifest = (status as AppUpdateStatus.Available).manifest
        assertEquals("2.5.0", manifest.versionName)
        assertEquals("https://github.com/Sudipff/SD-MUSIC/releases/tag/v2.5.0", manifest.updateUrl)
        assertTrue(manager.uiState.value.showUpdateDialog)
        assertTrue(requestedUrls.any { it.contains("github.com/Sudipff/SD-MUSIC/releases/latest") })
    }

    @Test
    fun failedCheck_setsLastCheckFailedAtMsWithoutPoisoningLastCheckedAtMs() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(503)
                    .message("Service Unavailable")
                    .body("error".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 10,
            currentVersionName = "1.0.0",
            appContext = context
        )

        val status = manager.checkForUpdate(isManual = false)
        assertTrue(status is AppUpdateStatus.Error)
        assertEquals(null, manager.uiState.value.lastCheckedAtMs)
        assertNotNull(manager.uiState.value.lastCheckFailedAtMs)
    }

    @Test
    fun parseManifest_arrayPrefersHighestStableNonDraftRelease() {
        val rawArray = """
            [
              { "tag_name": "v3.0.0-beta.1", "draft": false, "prerelease": true, "assets": [] },
              { "tag_name": "v9.9.9", "draft": true, "prerelease": false, "assets": [] },
              { "tag_name": "v2.1.0", "draft": false, "prerelease": false, "assets": [] },
              { "tag_name": "v2.3.0", "draft": false, "prerelease": false, "assets": [] }
            ]
        """.trimIndent()
        val manager = AppUpdateManager(
            baseHttpClient = OkHttpClient(),
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 1,
            currentVersionName = "1.0.0",
            appContext = context
        )
        val manifest = manager.parseManifest(rawArray)
        assertEquals("2.3.0", manifest.versionName)
    }

    @Test
    fun fetchRecentReleases_fallsBackToAtomWhenApiRateLimited() = runBlocking {
        val atomXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <title>SD MUSIC v2.6.0</title>
                <updated>2026-12-29T10:00:00Z</updated>
                <link rel="alternate" type="text/html" href="https://github.com/Sudipff/SD-MUSIC/releases/tag/v2.6.0"/>
                <content type="html">&lt;p&gt;Bug fixes and faster playback&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                if (url.contains("api.github.com")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(atomXml.toResponseBody("application/atom+xml".toMediaType()))
                        .build()
                }
            })
            .build()

        val manager = AppUpdateManager(
            baseHttpClient = client,
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 10,
            currentVersionName = "2.0.0",
            appContext = context
        )

        val releases = manager.fetchRecentReleases(limit = 5, forceRefresh = true)
        assertEquals(1, releases.size)
        assertEquals("2.6.0", releases.first().versionName)
        assertEquals("SD MUSIC v2.6.0", releases.first().title)
        assertTrue(releases.first().releaseNotes.contains("Bug fixes"))
    }

    @Test
    fun notifyNewReleaseIfNeeded_postsOncePerNewerVersionWithPromptExtra() {
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = context.getSystemService(NotificationManager::class.java)!!
        val shadowNm = Shadows.shadowOf(nm)
        nm.cancelAll()

        val manager = AppUpdateManager(
            baseHttpClient = OkHttpClient(),
            versionFileUrl = AppUpdateManager.GITHUB_LATEST_RELEASE_URL,
            currentVersionCode = 10,
            currentVersionName = "2.0.0",
            appContext = context
        )

        val sameVersionManifest = AppVersionManifest(
            versionCode = 10,
            versionName = "2.0.0",
            updateUrl = "https://github.com/Sudipff/SD-MUSIC/releases/tag/v2.0.0",
            releaseNotes = "Same version",
            mandatory = false,
            minSupportedVersionCode = 0
        )
        assertFalse(manager.notifyNewReleaseIfNeeded(sameVersionManifest))
        assertEquals(0, shadowNm.allNotifications.size)

        val v210 = AppVersionManifest(
            versionCode = 11,
            versionName = "2.1.0",
            updateUrl = "https://github.com/Sudipff/SD-MUSIC/releases/tag/v2.1.0",
            releaseNotes = "- Faster lyrics sync\n- Bug fixes",
            mandatory = false,
            minSupportedVersionCode = 0
        )
        assertTrue(manager.notifyNewReleaseIfNeeded(v210))
        val firstNotif = shadowNm.getNotification(AppUpdateManager.NEW_RELEASE_NOTIFICATION_ID)
        assertNotNull(firstNotif)
        assertTrue(
            Shadows.shadowOf(firstNotif.contentIntent).savedIntent
                .getBooleanExtra(AppUpdateManager.EXTRA_OPEN_APP_UPDATE_PROMPT, false)
        )

        // Second call for the same version must be deduplicated
        assertFalse(manager.notifyNewReleaseIfNeeded(v210))

        // Strictly newer version notifies again
        val v220 = v210.copy(versionCode = 12, versionName = "2.2.0")
        assertTrue(manager.notifyNewReleaseIfNeeded(v220))
    }
}
