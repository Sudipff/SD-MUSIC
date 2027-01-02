package com.sdmusic.app.ui.screens

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.R
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.cache.StorageCacheManager
import com.sdmusic.app.data.cache.StorageCacheSnapshot
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.data.update.AppUpdateUiState
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.components.LyricsProviderPickerDialog
import com.sdmusic.app.ui.motion.LocalSdDialogPaneBounds
import com.sdmusic.app.ui.motion.LocalSdDialogRequestDismiss
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.AppHapticFeedback
import com.sdmusic.app.ui.theme.GLASS_BLUR_RADIUS
import com.sdmusic.app.ui.theme.GlassContrastIcon
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalLiquidGlassIntensity
import com.sdmusic.app.ui.theme.LocalLiquidGlassOpacity
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.glassFrostedAlpha
import com.sdmusic.app.ui.theme.glassPrimaryTextColor
import com.sdmusic.app.ui.theme.glassSecondaryTextColor
import com.sdmusic.app.ui.theme.glassSpecularStrength
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberGlassTextShadow
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction
import kotlin.math.abs
import kotlin.math.roundToInt

private val AUDIO_QUALITY_CHOICES = listOf(64, 128, 192, 256, 320)

@Immutable
private data class DarkGlassSettingsColors(
    val isDark: Boolean,
    val bgBase: Color,
    val topGlow: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val searchBg: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val sectionLabel: Color,
    val skyAccent: Color
)

private fun settingsColors(isDark: Boolean): DarkGlassSettingsColors = if (isDark) {
    DarkGlassSettingsColors(
        isDark = true,
        bgBase = Color(0xFF0B0E11),
        topGlow = Color(0xFF395561),
        cardBg = Color(0xFF14181D).copy(alpha = 0.88f),
        cardBorder = Color.White.copy(alpha = 0.06f),
        searchBg = Color(0xFF1D232A).copy(alpha = 0.74f),
        divider = Color.White.copy(alpha = 0.08f),
        textPrimary = Color(0xFFF5F7FA),
        textSecondary = Color(0xFFA0A8B3),
        sectionLabel = Color(0xFF9EA6B2),
        skyAccent = Color(0xFF8FD3FE)
    )
} else {
    DarkGlassSettingsColors(
        isDark = false,
        bgBase = Color(0xFFF3F6FA),
        topGlow = Color(0xFFBAE6FD),
        cardBg = Color.White.copy(alpha = 0.94f),
        cardBorder = Color(0xFFCBD5E1).copy(alpha = 0.75f),
        searchBg = Color(0xFFE8EEF5),
        divider = Color(0xFFE2E8F0),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF475569),
        sectionLabel = Color(0xFF64748B),
        skyAccent = Color(0xFF0284C7)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    prefs: MusicUserPreferences,
    authState: AuthUiState,
    libraryState: UserLibraryState,
    updateState: AppUpdateUiState = AppUpdateUiState(),
    storageCacheState: StorageCacheSnapshot = StorageCacheSnapshot(),
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onOpenAccount: () -> Unit,
    onSignOut: () -> Unit,
    onUpdateDisplayName: (String) -> Unit,
    onSyncLibraryNow: () -> Unit,
    onSelectSearchSource: (MusicSearchSource) -> Unit,
    onToggleLanguage: (String) -> Unit,
    onResetLanguages: () -> Unit,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onSetLiquidGlassIntensity: (Float) -> Unit = {},
    onSetLiquidGlassOpacity: (Float) -> Unit = {},
    onSelectNowPlayingStyle: (NowPlayingStyle) -> Unit,
    onSelectAppIconStyle: (AppIconStyle) -> Unit,
    onSelectLyricsStyle: (LyricsStyle) -> Unit,
    onSetAnimatedLyricsBackground: (Boolean) -> Unit,
    onSetPulseToTheBeat: (Boolean) -> Unit,
    onSetVibrationEnabled: (Boolean) -> Unit = {},
    onSetVibrationIntensity: (Float) -> Unit = {},
    onSetEndlessQueue: (Boolean) -> Unit,
    onSetSkipSilenceEnabled: (Boolean) -> Unit = {},
    onSetStrictPlaylistMatch: (Boolean) -> Unit = {},
    onSetKeepPlaybackWhenAppClosed: (Boolean) -> Unit = {},
    onSetAutoSaveSongsEnabled: (Boolean) -> Unit = {},
    onSetAutoSaveSongsMode: (AutoSaveSongsMode) -> Unit = {},
    onSelectAudioQuality: (Int) -> Unit,
    onSelectLyricsProvider: (LyricsProviderPreference) -> Unit,
    onCheckForUpdates: () -> Unit = {},
    onRefreshFeed: () -> Unit,
    onRefreshCacheStats: () -> Unit = {},
    onClearAudioCache: () -> Unit = {},
    onClearImageCache: () -> Unit = {},
    onClearDiscoveryCache: () -> Unit = {},
    onClearNetworkCache: () -> Unit = {},
    onClearAllCaches: () -> Unit = {},
    audioSessionId: Int = 0,
    onEqualizerUnavailable: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val equalizerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { }
    val systemDark = isSystemInDarkTheme()
    val isDark = when (prefs.themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }
    val colors = remember(isDark) { settingsColors(isDark) }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val currentUser = authState.user
    val isSignedIn = currentUser != null
    val displayName = currentUser?.displayName ?: "Not signed in"
    val appVersion = BuildConfig.VERSION_NAME.ifBlank { updateState.currentVersionName }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    val q = searchQuery.trim().lowercase()

    fun matches(vararg keywords: String): Boolean {
        if (q.isEmpty()) return true
        return keywords.any { it.lowercase().contains(q) }
    }

    // Active dialog states
    var showAccountDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showNowPlayingStyleDialog by remember { mutableStateOf(false) }
    var showAppIconDialog by remember { mutableStateOf(false) }
    var showLyricsStyleDialog by remember { mutableStateOf(false) }
    var showLanguagesDialog by remember { mutableStateOf(false) }
    var showSearchSourceDialog by remember { mutableStateOf(false) }
    var showAudioQualityDialog by remember { mutableStateOf(false) }
    var showLyricsProviderDialog by remember { mutableStateOf(false) }
    var showStorageCacheDialog by remember { mutableStateOf(false) }
    var showClearAllCacheConfirm by remember { mutableStateOf(false) }
    var showRefreshDiscoveryConfirmDialog by remember { mutableStateOf(false) }
    var pendingCacheClear by remember { mutableStateOf<Triple<String, Long, () -> Unit>?>(null) }
    var showDeveloperDialog by remember { mutableStateOf(false) }
    var showSignOutConfirmDialog by remember { mutableStateOf(false) }
    var showLibrarySyncPage by rememberSaveable { mutableStateOf(false) }

    val cloudUsageBytes = remember(
        authState.isSignedIn,
        authState.user?.id,
        libraryState.likedTracks,
        libraryState.dislikedTracks,
        libraryState.playlists,
        libraryState.history,
        libraryState.deletedLyricsVideoIds,
        libraryState.unplayableVideoIds
    ) {
        if (authState.isSignedIn) {
            UserLibraryRepository.estimateUserCloudUsageBytes(authState.user?.id, libraryState)
        } else {
            0L
        }
    }

    BackHandler(enabled = showLibrarySyncPage) {
        showLibrarySyncPage = false
    }

    // Visibility per row based on live search filter
    val showAccountRow = matches("account", "sign in", "profile", "sd music", "device", "login")
    val showSyncRow = matches("library sync", "cloud", "sync", "backup", "likes", "playlists", "history", "settings", "preferences")
    val showAccountGroup = showAccountRow || showSyncRow

    val showThemeRow = matches("theme", "dark", "light", "system", "appearance")
    val showLiquidGlassRow = matches("liquid glass", "liquid glass look", "glass", "clear", "clearer", "tint", "tinted", "blur", "transparency", "frost", "intensity", "opacity")
    val showNowPlayingRow = matches("now playing", "apple music", "player", "style", "glass")
    val showAppIconRow = matches("app icon", "liquid glass", "icon")
    val showLyricsStyleRow = matches("lyrics style", "apple music", "centered", "compact")
    val showAnimLyricsRow = matches("animated lyrics background", "motion", "blur", "aura")
    val showPulseBeatRow = matches("pulse to the beat", "bass", "swells", "beat")
    val showVibrationRow = matches("vibration", "haptic", "feedback", "tactile", "intensity", "strength", "navigation", "touch")
    val showInterfaceGroup = showThemeRow || showLiquidGlassRow || showNowPlayingRow || showAppIconRow ||
        showLyricsStyleRow || showAnimLyricsRow || showPulseBeatRow || showVibrationRow

    val showLanguagesRow = matches("music languages", "language", "bengali", "hindi", "english", "filter")
    val showSourceRow = matches("search source", "youtube", "ytmusic", "source")
    val showQualityRow = matches("audio quality", "kbps", "bitrate", "sound", "high quality")
    val showEqualizerRow = matches("equalizer", "eq", "audio effects", "bass", "sound", "audio", "system equalizer")
    val showLyricsProviderRow = matches("main lyrics provider", "lrclib", "lyrics", "provider")
    val showEndlessRow = matches("endless queue", "autoplay", "radio", "similar")
    val showSkipSilenceRow = matches("skip silence", "silent", "silence", "dead air", "gap", "audio", "playback")
    val showStrictPlaylistRow = matches("strict playlist", "playlist match", "playlist filter", "mood", "language", "sad", "devotional")
    val showBackgroundPlayRow = matches("background playback", "close", "minimize", "recent", "app close", "continue playing", "stop")
    val showBatteryRow = matches("battery", "unrestricted", "optimization", "background data", "data saver", "doze", "screen off", "kill", "power", "restriction")
    val showOemBatteryRow = matches("autostart", "oem", "xiaomi", "redmi", "poco", "hyperos", "miui", "samsung", "oneui", "oppo", "realme", "oneplus", "vivo", "iqoo", "huawei", "honor", "asus", "never sleep", "battery", "background", "kill")
    val showNotificationReminderRow = matches("notification", "lock screen", "controls", "permission", "background", "kill")
    val showSongsAutoSaveRow = matches("songs auto save", "auto save", "download", "cache", "2 gb", "offline", "30s", "fully cached")
    val showRefreshRow = matches("refresh discovery", "cache", "reload", "feed")
    val showCacheRow = matches("storage", "cache", "clear", "size", "audio cache", "image cache", "network cache", "offline")
    val showContentGroup = showLanguagesRow || showSourceRow || showQualityRow ||
        showEqualizerRow || showLyricsProviderRow || showEndlessRow || showSkipSilenceRow || showStrictPlaylistRow || showBackgroundPlayRow ||
        showBatteryRow || showOemBatteryRow || showNotificationReminderRow || showSongsAutoSaveRow || showRefreshRow || showCacheRow

    val showUpdatesRow = matches("app updates", "version", "update", "changelog")
    val showDevRow = matches("developer", "sudip debnath", "about", "credits")
    val showAboutGroup = showUpdatesRow || showDevRow

    val selectedLanguageSummary = remember(prefs.selectedLanguages) {
        if (prefs.selectedLanguages.isEmpty()) {
            "All languages"
        } else {
            prefs.selectedLanguages.mapNotNull { id ->
                MUSIC_LANGUAGE_OPTIONS.firstOrNull { it.id == id }?.label
            }.joinToString(", ")
        }
    }

    val updateSubtitle = remember(updateState.status, appVersion) {
        when (val st = updateState.status) {
            is AppUpdateStatus.Checking -> "Checking GitHub Releases..."
            is AppUpdateStatus.Available -> "Update v${st.manifest.versionName} available · Tap to download"
            is AppUpdateStatus.Downloading -> {
                val pctSuffix = if (st.totalBytes > 0L) "${st.progressPercent}%" else "in progress"
                "Downloading v${st.manifest.versionName} · $pctSuffix"
            }
            is AppUpdateStatus.ReadyToInstall -> "v${st.manifest.versionName} downloaded · Tap to install"
            is AppUpdateStatus.ReadyToRestart -> "Ready to restart · v${st.manifest.versionName}"
            is AppUpdateStatus.UpToDate -> "v$appVersion · Up to date"
            is AppUpdateStatus.Error -> "v$appVersion · Tap to check again"
            else -> "v$appVersion · Tap to check for updates"
        }
    }

    val syncSubtitle = remember(isSignedIn, libraryState) {
        if (!isSignedIn) {
            "Not signed in · Sync likes, playlists, history and settings"
        } else if (libraryState.isSyncing) {
            "Syncing library & settings with Cloud..."
        } else if (!libraryState.syncError.isNullOrBlank()) {
            "Saved locally · Tap to retry cloud sync"
        } else {
            "${libraryState.syncStatusText} · ${libraryState.likedTracks.size} likes, ${libraryState.playlists.size} playlists & settings"
        }
    }

    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }
    val headerBlurState = rememberBackdropBlurState()
    val settingsListState = rememberLazyListState()
    val librarySyncListState = rememberLazyListState()
    val headerScrollFraction = rememberHeaderScrollFraction(
        if (showLibrarySyncPage) librarySyncListState else settingsListState
    )
    val density = LocalDensity.current
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 56.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgBase)
            .testTag("settings_screen")
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val useNavRail = LocalUseNavigationRail.current
        val navPad = if (useNavRail) navBottom else navBottom + 74.dp
        val bottomClearance = navPad + if (hasMiniPlayer) 92.dp else 20.dp
        val outerHPad = responsive.horizontalMargin
        val maxContentW = responsive.detailMaxWidth
        val sectionGap = if (responsive.isNarrow) 10.dp else 12.dp
        val rowHPad = if (responsive.isNarrow) 10.dp else 12.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .backdropBlurSource(headerBlurState, colors.bgBase)
                .background(colors.bgBase)
                .drawBehind {
                    // Atmospheric dark teal top-left glow
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.topGlow.copy(alpha = if (colors.isDark) 0.62f else 0.45f),
                                colors.topGlow.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.12f, size.height * 0.08f),
                            radius = size.maxDimension * 0.72f
                        )
                    )
                },
            contentAlignment = Alignment.TopCenter
        ) {
            AnimatedContent(
                targetState = showLibrarySyncPage,
                transitionSpec = {
                    if (targetState) {
                        SdMotion.screenPushTransition(reducedMotion)
                    } else {
                        SdMotion.screenPopTransition(reducedMotion)
                    }
                },
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = maxContentW)
                    .fillMaxSize(),
                label = "settings_subpage_transition"
            ) { isLibrarySync ->
                if (isLibrarySync) {
                    LazyColumn(
                        state = librarySyncListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("settings_library_sync_list"),
                        contentPadding = PaddingValues(
                            start = outerHPad,
                            end = outerHPad,
                            top = effectiveHeaderTopPad + 6.dp,
                            bottom = bottomClearance
                        ),
                        verticalArrangement = Arrangement.spacedBy(sectionGap)
                    ) {
                        item(key = "library_sync_card") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(colors.cardBg)
                                    .border(1.dp, colors.cardBorder, RoundedCornerShape(18.dp))
                                    .clickable(onClick = onSyncLibraryNow)
                                    .padding(horizontal = if (responsive.isNarrow) 12.dp else 16.dp, vertical = 14.dp)
                                    .testTag("library_sync_card"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = if (authState.isSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync,
                                    contentDescription = null,
                                    tint = Color(0xFF8FD3FE),
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (authState.isSignedIn) "Cloud Library Sync" else "Local Library · Sign in to Sync",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = libraryState.syncStatusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = StorageCacheManager.formatSize(cloudUsageBytes),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        modifier = Modifier.testTag("library_cloud_usage_value")
                                    )
                                    if (libraryState.isSyncing) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text(
                                            text = if (authState.isSignedIn) "Sync" else "Sign in",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF8FD3FE),
                                            modifier = Modifier.testTag("library_sync_action_text")
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = settingsListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("settings_lazy_list"),
                        contentPadding = PaddingValues(
                            start = outerHPad,
                            end = outerHPad,
                            top = effectiveHeaderTopPad + 6.dp,
                            bottom = bottomClearance
                        ),
                        verticalArrangement = Arrangement.spacedBy(sectionGap)
                    ) {
                // Rounded glass Search settings bar
                item(key = "settings_search") {
                    GlossyGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        shadowElevation = 10.dp,
                        frostedAlpha = glassFrostedAlpha(colors.isDark),
                        specularStrength = glassSpecularStrength(colors.isDark),
                        accentTint = colors.skyAccent,
                        backdropBlurState = null,
                        blurRadius = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_search_input")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search settings",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search settings",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textSecondary,
                                        fontWeight = FontWeight.Normal
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = colors.textPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    cursorBrush = SolidColor(colors.skyAccent),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_search_field")
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    tint = colors.textSecondary,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(18.dp)
                                        .clickable { searchQuery = "" }
                                )
                            }
                        }
                    }
                }

                // SECTION 1: ACCOUNT & SYNC (matches Screenshot 1 DEVICES card layout)
                if (showAccountGroup) {
                    item(key = "section_account_sync") {
                        SettingsSectionBlock(title = "ACCOUNT & SYNC", colors = colors) {
                            if (showAccountRow) {
                                SettingsActionRow(
                                    title = if (isSignedIn) displayName else "SD Music Account",
                                    subtitle = if (isSignedIn) {
                                        "${currentUser?.email.orEmpty()} · Manage profile or sign out"
                                    } else {
                                        "Sign in to back up and sync your library across devices"
                                    },
                                    colors = colors,
                                    onClick = {
                                        if (isSignedIn) showAccountDialog = true else onOpenAccount()
                                    },
                                    testTag = "settings_account_row"
                                )
                            }
                            if (showAccountRow && showSyncRow) {
                                HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                            }
                            if (showSyncRow) {
                                SettingsActionRow(
                                    title = "Library sync",
                                    subtitle = syncSubtitle,
                                    colors = colors,
                                    trailing = {
                                        if (libraryState.isSyncing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(20.dp),
                                                strokeWidth = 2.dp,
                                                color = colors.skyAccent
                                            )
                                        }
                                    },
                                    onClick = { showLibrarySyncPage = true },
                                    testTag = "settings_library_sync_row"
                                )
                            }
                        }
                    }
                }

                // SECTION 2: INTERFACE (exact 6 items from Screenshot 1)
                if (showInterfaceGroup) {
                    item(key = "section_interface") {
                        SettingsSectionBlock(title = "INTERFACE", colors = colors) {
                            var added = false
                            if (showThemeRow) {
                                SettingsActionRow(
                                    title = "Theme",
                                    subtitle = prefs.themeMode.label,
                                    colors = colors,
                                    onClick = { showThemeDialog = true },
                                    testTag = "settings_theme_row"
                                )
                                added = true
                            }
                            if (showLiquidGlassRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsLiquidGlassRow(
                                    intensity = prefs.liquidGlassIntensity,
                                    opacity = prefs.liquidGlassOpacity,
                                    colors = colors,
                                    onIntensityChange = onSetLiquidGlassIntensity,
                                    onOpacityChange = onSetLiquidGlassOpacity
                                )
                                added = true
                            }
                            if (showNowPlayingRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsActionRow(
                                    title = "Now Playing style",
                                    subtitle = prefs.nowPlayingStyle.label,
                                    colors = colors,
                                    onClick = { showNowPlayingStyleDialog = true },
                                    testTag = "settings_now_playing_style_row"
                                )
                                added = true
                            }
                            if (showAppIconRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsActionRow(
                                    title = "App icon",
                                    subtitle = prefs.appIconStyle.label,
                                    colors = colors,
                                    trailing = {
                                        AppIconPreviewBadge(
                                            style = prefs.appIconStyle,
                                            size = 34.dp,
                                            cornerRadius = 9.dp,
                                            testTag = "settings_app_icon_preview"
                                        )
                                    },
                                    onClick = { showAppIconDialog = true },
                                    testTag = "settings_app_icon_row"
                                )
                                added = true
                            }
                            if (showLyricsStyleRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsActionRow(
                                    title = "Lyrics style",
                                    subtitle = prefs.lyricsStyle.label,
                                    colors = colors,
                                    onClick = { showLyricsStyleDialog = true },
                                    testTag = "settings_lyrics_style_row"
                                )
                                added = true
                            }
                            if (showAnimLyricsRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsToggleRow(
                                    title = "Animated lyrics background",
                                    subtitle = "Smooth moving album glow behind the lyrics",
                                    checked = prefs.animatedLyricsBackground,
                                    colors = colors,
                                    onCheckedChange = onSetAnimatedLyricsBackground,
                                    testTag = "settings_animated_lyrics_toggle"
                                )
                                added = true
                            }
                            if (showPulseBeatRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsToggleRow(
                                    title = "Pulse to the beat",
                                    subtitle = "Background swells with the bass",
                                    checked = prefs.pulseToTheBeat,
                                    colors = colors,
                                    onCheckedChange = onSetPulseToTheBeat,
                                    testTag = "settings_pulse_beat_toggle"
                                )
                                added = true
                            }
                            if (showVibrationRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsVibrationRow(
                                    enabled = prefs.vibrationEnabled,
                                    intensity = prefs.vibrationIntensity,
                                    colors = colors,
                                    onEnabledChange = onSetVibrationEnabled,
                                    onIntensityChange = onSetVibrationIntensity
                                )
                            }
                        }
                    }
                }

                // SECTION 3: CONTENT & AUDIO (preserved SD Music settings in exact same dark card style)
                if (showContentGroup) {
                    item(key = "section_content_audio") {
                        SettingsSectionBlock(title = "CONTENT & AUDIO", colors = colors) {
                            var added = false
                            if (showLanguagesRow) {
                                SettingsActionRow(
                                    title = "Music languages",
                                    subtitle = selectedLanguageSummary,
                                    colors = colors,
                                    onClick = { showLanguagesDialog = true },
                                    testTag = "settings_languages_row"
                                )
                                added = true
                            }
                            if (showSourceRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsActionRow(
                                    title = "Search source",
                                    subtitle = prefs.searchSource.displayName,
                                    colors = colors,
                                    onClick = { showSearchSourceDialog = true },
                                    testTag = "settings_source_row"
                                )
                                added = true
                            }
                            if (showQualityRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsActionRow(
                                    title = "Audio quality",
                                    subtitle = "${prefs.preferredAudioQuality} kbps · High fidelity stream",
                                    colors = colors,
                                    onClick = { showAudioQualityDialog = true },
                                    testTag = "settings_audio_quality_row"
                                )
                                added = true
                            }
                            if (showEqualizerRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsActionRow(
                                    title = "Equalizer",
                                    subtitle = "Open your device's native system equalizer",
                                    colors = colors,
                                    trailing = {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = "Open system equalizer",
                                            tint = colors.skyAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        val eqIntent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                                            putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                                            putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                                            if (audioSessionId > 0) {
                                                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
                                            }
                                        }
                                        runCatching {
                                            equalizerLauncher.launch(eqIntent)
                                        }.onFailure {
                                            onEqualizerUnavailable("No system equalizer is available on this device.")
                                        }
                                    },
                                    testTag = "settings_equalizer_row"
                                )
                                added = true
                            }
                            if (showLyricsProviderRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsActionRow(
                                    title = "Main Lyrics Provider",
                                    subtitle = prefs.mainLyricsProvider.label,
                                    colors = colors,
                                    onClick = { showLyricsProviderDialog = true },
                                    testTag = "settings_lyrics_provider_row"
                                )
                                added = true
                            }
                            if (showEndlessRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsToggleRow(
                                    title = "Endless queue",
                                    subtitle = "Auto-play related songs when the queue ends",
                                    checked = prefs.endlessQueue,
                                    colors = colors,
                                    onCheckedChange = onSetEndlessQueue,
                                    testTag = "settings_endless_queue_toggle"
                                )
                                added = true
                            }
                            if (showSkipSilenceRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsToggleRow(
                                    title = "Skip silence",
                                    subtitle = "Automatically detect and skip silent parts during playback",
                                    checked = prefs.skipSilenceEnabled,
                                    colors = colors,
                                    onCheckedChange = onSetSkipSilenceEnabled,
                                    testTag = "settings_skip_silence_toggle"
                                )
                                added = true
                            }
                            if (showStrictPlaylistRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsToggleRow(
                                    title = "Strict playlist match",
                                    subtitle = "Hide clearly mismatched mood or language songs in playlists",
                                    checked = prefs.strictPlaylistMatch,
                                    colors = colors,
                                    onCheckedChange = onSetStrictPlaylistMatch,
                                    testTag = "settings_strict_playlist_match_toggle"
                                )
                                added = true
                            }
                            if (showBackgroundPlayRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsToggleRow(
                                    title = "Background playback after close",
                                    subtitle = if (prefs.keepPlaybackWhenAppClosed) {
                                        "Keep playing music when closed from Recents"
                                    } else {
                                        "Stop music and close player when removed from Recents"
                                    },
                                    checked = prefs.keepPlaybackWhenAppClosed,
                                    colors = colors,
                                    onCheckedChange = { enabled ->
                                        onSetKeepPlaybackWhenAppClosed(enabled)
                                    },
                                    testTag = "settings_background_playback_toggle"
                                )
                                added = true
                            }
                            if (showBatteryRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsBatteryOptimizationRow(colors = colors)
                                added = true
                            }
                            if (showOemBatteryRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsOemBackgroundGuideRow(colors = colors)
                                added = true
                            }
                            if (showNotificationReminderRow) {
                                SettingsNotificationPermissionReminderRow(
                                    colors = colors,
                                    showTopDivider = added
                                )
                            }
                            if (showSongsAutoSaveRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsSongsAutoSaveSection(
                                    enabled = prefs.autoSaveSongsEnabled,
                                    selectedMode = prefs.autoSaveSongsMode,
                                    colors = colors,
                                    onToggleEnabled = onSetAutoSaveSongsEnabled,
                                    onSelectMode = onSetAutoSaveSongsMode
                                )
                                added = true
                            }
                            if (showRefreshRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                SettingsActionRow(
                                    title = "Refresh discovery cache",
                                    subtitle = "Fetch fresh song mixes, moods and recommendations",
                                    colors = colors,
                                    onClick = { showRefreshDiscoveryConfirmDialog = true },
                                    testTag = "settings_refresh_feed_row"
                                )
                                added = true
                            }
                            if (showCacheRow) {
                                if (added) HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
                                val totalFormatted = if (storageCacheState.isLoading && storageCacheState.totalCacheBytes == 0L) {
                                    "Calculating…"
                                } else {
                                    "${StorageCacheManager.formatSize(storageCacheState.totalCacheBytes)} cached"
                                }
                                SettingsActionRow(
                                    title = "Storage & cache",
                                    subtitle = "$totalFormatted · View breakdown and clear cache",
                                    colors = colors,
                                    onClick = {
                                        onRefreshCacheStats()
                                        showStorageCacheDialog = true
                                    },
                                    testTag = "settings_storage_cache_row"
                                )
                            }
                        }
                    }
                }

                // SECTION 4: APP & ABOUT
                if (showUpdatesRow) {
                    item(key = "section_app_about") {
                        SettingsSectionBlock(title = "APP & ABOUT", colors = colors) {
                            SettingsActionRow(
                                title = "App updates",
                                subtitle = updateSubtitle,
                                colors = colors,
                                trailing = {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_launcher_art),
                                        contentDescription = "SD Music app icon",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .testTag("settings_about_app_icon")
                                    )
                                },
                                onClick = onCheckForUpdates,
                                testTag = "settings_updates_row"
                            )
                        }
                    }
                }

                // LARGE ABOUT THE DEVELOPER CARD (matching screenshot exactly on settings page)
                if (showDevRow) {
                    item(key = "section_about_developer_card") {
                        val context = LocalContext.current
                        val devAvatarOuter = if (responsive.isNarrow) 110.dp else 122.dp
                        val devAvatarInner = if (responsive.isNarrow) 102.dp else 114.dp
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "ABOUT THE DEVELOPER",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp,
                                color = colors.sectionLabel,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = colors.cardBg,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (colors.isDark) {
                                        colors.skyAccent.copy(alpha = 0.22f)
                                    } else {
                                        colors.cardBorder
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(24.dp))
                                    .testTag("settings_developer_row")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = if (responsive.isNarrow) 12.dp else 14.dp, vertical = 18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(devAvatarOuter)
                                                .clip(CircleShape)
                                                .background(colors.skyAccent.copy(alpha = if (colors.isDark) 0.14f else 0.12f))
                                                .border(2.dp, colors.skyAccent.copy(alpha = 0.65f), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.developer_photo),
                                                contentDescription = "Sudip Debnath",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(devAvatarInner)
                                                    .clip(CircleShape)
                                            )
                                        }

                                        Spacer(Modifier.height(6.dp))

                                        Text(
                                            text = "Crafted by Sudip Debnath",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.textPrimary,
                                            textAlign = TextAlign.Center
                                        )

                                        Text(
                                            text = "SD Music v$appVersion",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.textSecondary,
                                            textAlign = TextAlign.Center
                                        )
                                    }

                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // Instagram Row
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = colors.searchBg,
                                            border = BorderStroke(1.dp, colors.cardBorder),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    runCatching {
                                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/sudipdebnath416?avpt=MWUzbTA1ZW43a2w4Ng=="))
                                                        context.startActivity(intent)
                                                    }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(
                                                            Brush.linearGradient(
                                                                colors = listOf(Color(0xFF833AB4), Color(0xFFFD1D1D), Color(0xFFFCB045))
                                                            )
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.CameraAlt,
                                                        contentDescription = "Instagram",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Follow @sudipdebnath416 on Instagram",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = colors.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "Instagram profile",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = colors.textSecondary,
                                                        maxLines = 1
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                    contentDescription = "Open",
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }

                                        // Facebook Row
                                        val contactUnavailableMsg = stringResource(R.string.contact_unavailable_now)
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = colors.searchBg,
                                            border = BorderStroke(1.dp, colors.cardBorder),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    Toast.makeText(context, contactUnavailableMsg, Toast.LENGTH_SHORT).show()
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(Color(0xFF1877F2)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Public,
                                                        contentDescription = "Facebook",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Connect on Facebook",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = colors.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = contactUnavailableMsg,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = colors.textSecondary,
                                                        maxLines = 1
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                    contentDescription = contactUnavailableMsg,
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }

                                        // Feedback / Email Row
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = colors.searchBg,
                                            border = BorderStroke(1.dp, colors.cardBorder),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    Toast.makeText(context, contactUnavailableMsg, Toast.LENGTH_SHORT).show()
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(colors.skyAccent),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Email,
                                                        contentDescription = "Email",
                                                        tint = if (colors.isDark) Color(0xFF0A1622) else Color.White,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Feedback",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = colors.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = contactUnavailableMsg,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = colors.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Rounded.ChevronRight,
                                                    contentDescription = contactUnavailableMsg,
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (!showAccountGroup && !showInterfaceGroup && !showContentGroup && !showAboutGroup) {
                    item(key = "settings_empty_search") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SearchOff,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "No settings match \"$searchQuery\"",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
                    }
                }
            }
        }

        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBlurState,
            fallbackBackgroundColor = colors.bgBase,
            blurRadius = 18.dp,
            accentTint = colors.skyAccent,
            scrollFraction = headerScrollFraction,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = maxContentW)
                    .fillMaxWidth()
                    .padding(horizontal = outerHPad, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = {
                        if (showLibrarySyncPage) {
                            showLibrarySyncPage = false
                        } else {
                            onBack()
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("settings_back_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = "Back",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                AnimatedContent(
                    targetState = showLibrarySyncPage,
                    transitionSpec = { SdMotion.contentCrossfade(reducedMotion) },
                    label = "settings_header_title"
                ) { isLibrarySync ->
                    Text(
                        text = if (isLibrarySync) stringResource(R.string.settings_library_sync_title) else "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                }
            }
        }
    }

    // --- Dialogs ---
    if (showAccountDialog && currentUser != null) {
        var editedName by remember(currentUser.displayName) { mutableStateOf(currentUser.displayName) }
        SdAnimatedAlertDialog(
            onDismissRequest = { showAccountDialog = false },
            title = { Text("SD Music Account", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = currentUser.email,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = editedName,
                        onValueChange = { editedName = it.take(60) },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editedName.isNotBlank()) onUpdateDisplayName(editedName.trim())
                        showAccountDialog = false
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showAccountDialog = false
                        showSignOutConfirmDialog = true
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Sign Out", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }

    if (showSignOutConfirmDialog) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showSignOutConfirmDialog = false },
            modifier = Modifier.testTag("settings_sign_out_confirm_dialog"),
            title = { Text("Sign Out?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Your local library on this device will be cleared for this account. You can sign back in anytime to restore your cloud library."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutConfirmDialog = false
                        onSignOut()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_confirm_sign_out_button")
                ) {
                    Text("Sign Out", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = { requestDismiss?.invoke() ?: run { showSignOutConfirmDialog = false } },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_cancel_sign_out_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showThemeDialog) {
        SingleChoiceSettingsDialog(
            title = "Theme",
            options = AppThemeMode.entries.map { it to it.label },
            selected = prefs.themeMode,
            onSelect = {
                onSelectThemeMode(it)
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showNowPlayingStyleDialog) {
        SingleChoiceSettingsDialog(
            title = "Now Playing style",
            options = NowPlayingStyle.entries.map { it to it.label },
            selected = prefs.nowPlayingStyle,
            onSelect = {
                onSelectNowPlayingStyle(it)
                showNowPlayingStyleDialog = false
            },
            onDismiss = { showNowPlayingStyleDialog = false }
        )
    }

    if (showAppIconDialog) {
        AppIconPickerDialog(
            selected = prefs.appIconStyle,
            colors = colors,
            onSelect = {
                onSelectAppIconStyle(it)
                showAppIconDialog = false
            },
            onDismiss = { showAppIconDialog = false }
        )
    }

    if (showLyricsStyleDialog) {
        SingleChoiceSettingsDialog(
            title = "Lyrics style",
            options = LyricsStyle.entries.map { it to it.label },
            selected = prefs.lyricsStyle,
            onSelect = {
                onSelectLyricsStyle(it)
                showLyricsStyleDialog = false
            },
            onDismiss = { showLyricsStyleDialog = false }
        )
    }

    if (showSearchSourceDialog) {
        SingleChoiceSettingsDialog(
            title = "Search source",
            options = MusicSearchSource.entries.map { it to it.displayName },
            selected = prefs.searchSource,
            onSelect = {
                onSelectSearchSource(it)
                showSearchSourceDialog = false
            },
            onDismiss = { showSearchSourceDialog = false }
        )
    }

    if (showAudioQualityDialog) {
        SingleChoiceSettingsDialog(
            title = "Audio quality",
            options = AUDIO_QUALITY_CHOICES.map { it to "$it kbps" },
            selected = prefs.preferredAudioQuality,
            onSelect = {
                onSelectAudioQuality(it)
                showAudioQualityDialog = false
            },
            onDismiss = { showAudioQualityDialog = false }
        )
    }

    if (showLyricsProviderDialog) {
        LyricsProviderPickerDialog(
            selected = prefs.mainLyricsProvider,
            onSelect = {
                onSelectLyricsProvider(it)
                showLyricsProviderDialog = false
            },
            onDismiss = { showLyricsProviderDialog = false }
        )
    }

    if (showLanguagesDialog) {
        val isScopedPane = LocalSdDialogPaneBounds.current != null
        SdAnimatedAlertDialog(
            onDismissRequest = { showLanguagesDialog = false },
            title = { Text("Music languages", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = if (isScopedPane) 180.dp else 360.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isScopedPane) 0.dp else 2.dp)
                ) {
                    items(MUSIC_LANGUAGE_OPTIONS.size) { index ->
                        val lang = MUSIC_LANGUAGE_OPTIONS[index]
                        val selected = lang.id in prefs.selectedLanguages
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onToggleLanguage(lang.id) }
                                .padding(horizontal = if (isScopedPane) 4.dp else 6.dp, vertical = if (isScopedPane) 2.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isScopedPane) 6.dp else 10.dp)
                        ) {
                            Checkbox(
                                checked = selected,
                                onCheckedChange = { onToggleLanguage(lang.id) }
                            )
                            Text(
                                text = lang.label,
                                style = if (isScopedPane) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(onClick = { requestDismiss?.invoke() ?: run { showLanguagesDialog = false } }) { Text("Done") }
            },
            dismissButton = {
                if (prefs.selectedLanguages.isNotEmpty()) {
                    TextButton(onClick = onResetLanguages) { Text("Reset All") }
                }
            }
        )
    }

    if (showStorageCacheDialog) {
        StorageCacheDialog(
            snapshot = storageCacheState,
            colors = colors,
            onDismiss = { showStorageCacheDialog = false },
            onClearAudio = {
                pendingCacheClear = Triple("audio stream cache", storageCacheState.audioCacheBytes, onClearAudioCache)
            },
            onClearImage = {
                pendingCacheClear = Triple("artwork & image cache", storageCacheState.imageCacheBytes, onClearImageCache)
            },
            onClearDiscovery = {
                pendingCacheClear = Triple("discovery & search cache", storageCacheState.discoveryCacheBytes, onClearDiscoveryCache)
            },
            onClearNetwork = {
                pendingCacheClear = Triple("network & API cache", storageCacheState.networkCacheBytes, onClearNetworkCache)
            },
            onRequestClearAll = { showClearAllCacheConfirm = true }
        )
    }

    if (showClearAllCacheConfirm) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showClearAllCacheConfirm = false },
            containerColor = colors.cardBg,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = "Clear all cache?",
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = "This clears audio, artwork, discovery, and network caches (${StorageCacheManager.formatSize(storageCacheState.totalCacheBytes)}). Your offline downloads, playlists, likes, and settings stay safe.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAllCacheConfirm = false
                        onClearAllCaches()
                    },
                    modifier = Modifier.testTag("cache_confirm_clear_all_btn")
                ) {
                    Text("Clear all", color = Color(0xFFF87171), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(onClick = { requestDismiss?.invoke() ?: run { showClearAllCacheConfirm = false } }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            }
        )
    }

    pendingCacheClear?.let { (label, bytes, action) ->
        SdAnimatedAlertDialog(
            onDismissRequest = { pendingCacheClear = null },
            containerColor = colors.cardBg,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.testTag("cache_confirm_clear_single_dialog"),
            title = {
                Text(
                    text = stringResource(R.string.confirm_clear_cache_title, label),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.confirm_clear_cache_body,
                        label,
                        StorageCacheManager.formatSize(bytes)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingCacheClear = null
                        action()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cache_confirm_clear_single_btn")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_clear_action),
                        color = Color(0xFFF87171),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = { requestDismiss?.invoke() ?: run { pendingCacheClear = null } },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cache_cancel_clear_single_btn")
                ) {
                    Text(stringResource(R.string.confirm_cancel_action), color = colors.textSecondary)
                }
            }
        )
    }

    if (showRefreshDiscoveryConfirmDialog) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showRefreshDiscoveryConfirmDialog = false },
            containerColor = colors.cardBg,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.testTag("settings_refresh_feed_confirm_dialog"),
            title = {
                Text(
                    text = stringResource(R.string.confirm_refresh_discovery_cache_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.confirm_refresh_discovery_cache_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRefreshDiscoveryConfirmDialog = false
                        onRefreshFeed()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_refresh_feed_confirm_btn")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_refresh_action),
                        color = colors.skyAccent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = {
                        requestDismiss?.invoke() ?: run { showRefreshDiscoveryConfirmDialog = false }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_refresh_feed_cancel_btn")
                ) {
                    Text(stringResource(R.string.confirm_cancel_action), color = colors.textSecondary)
                }
            }
        )
    }

    if (showDeveloperDialog) {
        val devContext = LocalContext.current
        val isScopedPane = LocalSdDialogPaneBounds.current != null
        val avatarOuter = if (isScopedPane) 64.dp else 96.dp
        val avatarInner = if (isScopedPane) 58.dp else 88.dp
        SdAnimatedAlertDialog(
            onDismissRequest = { showDeveloperDialog = false },
            containerColor = colors.cardBg,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = "ABOUT THE DEVELOPER",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isScopedPane) 10.dp else 16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (isScopedPane) 4.dp else 6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(avatarOuter)
                                .clip(CircleShape)
                                .border(2.dp, colors.skyAccent.copy(alpha = 0.65f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.developer_photo),
                                contentDescription = "Sudip Debnath",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(avatarInner)
                                    .clip(CircleShape)
                            )
                        }
                        if (!isScopedPane) Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Crafted by Sudip Debnath",
                            style = if (isScopedPane) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "SD Music v$appVersion",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Instagram Row
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.searchBg,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/sudipdebnath416?avpt=MWUzbTA1ZW43a2w4Ng=="))
                                        devContext.startActivity(intent)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            Brush.linearGradient(
                                                colors = listOf(Color(0xFF833AB4), Color(0xFFFD1D1D), Color(0xFFFCB045))
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = "Instagram",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Follow @sudipdebnath416 on Instagram",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Instagram profile",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = 1
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Open",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        // Facebook Row
                        val dialogContactUnavailableMsg = stringResource(R.string.contact_unavailable_now)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.searchBg,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Toast.makeText(devContext, dialogContactUnavailableMsg, Toast.LENGTH_SHORT).show()
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFF1877F2)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = "Facebook",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Connect on Facebook",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = dialogContactUnavailableMsg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = 1
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = dialogContactUnavailableMsg,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        // Feedback / Email Row
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.searchBg,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Toast.makeText(devContext, dialogContactUnavailableMsg, Toast.LENGTH_SHORT).show()
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.skyAccent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Email,
                                        contentDescription = "Email",
                                        tint = if (colors.isDark) Color(0xFF0A1622) else Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Feedback",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = dialogContactUnavailableMsg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = dialogContactUnavailableMsg,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = { requestDismiss?.invoke() ?: run { showDeveloperDialog = false } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Close",
                        fontWeight = FontWeight.Bold,
                        color = colors.skyAccent
                    )
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionBlock(
    title: String,
    colors: DarkGlassSettingsColors,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = colors.sectionLabel,
            modifier = Modifier.padding(start = 6.dp)
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.cardBg,
            border = BorderStroke(1.dp, colors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }
    }
}

internal fun liquidGlassLookFromPair(intensity: Float, opacity: Float): Float {
    val defaultIntensity = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY
    val defaultOpacity = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY
    val safeIntensity = if (intensity.isFinite()) intensity.coerceIn(0f, 1.5f) else defaultIntensity
    val safeOpacity = if (opacity.isFinite()) opacity.coerceIn(0f, 1f) else defaultOpacity
    val fromIntensity = if (safeIntensity <= defaultIntensity) {
        if (defaultIntensity > 0f) 0.5f * (safeIntensity / defaultIntensity) else 0.5f
    } else {
        0.5f + 0.5f * ((safeIntensity - defaultIntensity) / (1.5f - defaultIntensity))
    }
    val fromOpacity = if (safeOpacity <= defaultOpacity) {
        if (defaultOpacity > 0f) 0.5f * (safeOpacity / defaultOpacity) else 0.5f
    } else {
        0.5f + 0.5f * ((safeOpacity - defaultOpacity) / (1f - defaultOpacity))
    }
    return ((fromIntensity + fromOpacity) * 0.5f).coerceIn(0f, 1f)
}

internal fun liquidGlassLookToPair(lookValue: Float): Pair<Float, Float> {
    val defaultIntensity = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY
    val defaultOpacity = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY
    val t = if (lookValue.isFinite()) lookValue.coerceIn(0f, 1f) else 0.5f
    return if (t <= 0.5f) {
        val f = t / 0.5f
        val intensity = ((defaultIntensity * f) * 100f).roundToInt().coerceIn(0, 150) / 100f
        val opacity = ((defaultOpacity * f) * 100f).roundToInt().coerceIn(0, 100) / 100f
        intensity to opacity
    } else {
        val f = (t - 0.5f) / 0.5f
        val rawIntensity = defaultIntensity + (1.5f - defaultIntensity) * f
        val rawOpacity = defaultOpacity + (1f - defaultOpacity) * f
        val intensity = (rawIntensity * 100f).roundToInt().coerceIn(0, 150) / 100f
        val opacity = (rawOpacity * 100f).roundToInt().coerceIn(0, 100) / 100f
        intensity to opacity
    }
}

@Composable
private fun SettingsLiquidGlassRow(
    intensity: Float,
    opacity: Float,
    colors: DarkGlassSettingsColors,
    onIntensityChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit
) {
    val defaultIntensity = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY
    val defaultOpacity = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY
    val mappedValue = remember(intensity, opacity) {
        liquidGlassLookFromPair(intensity, opacity)
    }

    var localValue by remember { mutableFloatStateOf(mappedValue) }
    var isDragging by remember { mutableStateOf(false) }
    var pendingValue by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(mappedValue) {
        if (isDragging) return@LaunchedEffect
        val pending = pendingValue
        if (pending == null || abs(mappedValue - pending) < 0.02f) {
            pendingValue = null
            localValue = mappedValue
        }
    }

    val lookPercent by remember {
        derivedStateOf { (localValue * 100f).roundToInt().coerceIn(0, 100) }
    }
    val lookLabel = when {
        lookPercent <= 20 -> "Clear"
        lookPercent in 45..55 -> "Default"
        lookPercent < 45 -> "Light"
        lookPercent <= 80 -> "Tinted"
        else -> "Strong"
    }
    val accent = if (colors.isDark) Color(0xFF8FD3FE) else Color(0xFF0284C7)
    var expanded by rememberSaveable { mutableStateOf(false) }
    val dropdownRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "liquid_glass_dropdown_rotation"
    )
    val sliderColors = SliderDefaults.colors(
        thumbColor = accent,
        activeTrackColor = accent,
        inactiveTrackColor = colors.textSecondary.copy(alpha = 0.25f)
    )

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .padding(start = 12.dp, end = 6.dp, top = 11.dp, bottom = 11.dp)
                .testTag("settings_liquid_glass_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Liquid Glass Look",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary
                )
                Text(
                    text = "Make the glass clearer or more tinted",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(140))
            ) {
                Text(
                    text = "Reset",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable {
                            isDragging = false
                            pendingValue = 0.5f
                            localValue = 0.5f
                            onIntensityChange(defaultIntensity)
                            onOpacityChange(defaultOpacity)
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("settings_liquid_glass_reset")
                )
            }
            IconButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("settings_liquid_glass_dropdown")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(
                        if (expanded) R.string.cd_collapse_liquid_glass else R.string.cd_expand_liquid_glass
                    ),
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer { rotationZ = dropdownRotation }
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = tween(240)) + fadeIn(animationSpec = tween(200)),
            exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(animationSpec = tween(150))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = lookLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "$lookPercent%",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .widthIn(min = 42.dp)
                            .testTag("settings_liquid_glass_value")
                    )
                }
                Slider(
                    value = localValue,
                    onValueChange = { updated ->
                        isDragging = true
                        pendingValue = null
                        val clamped = updated.coerceIn(0f, 1f)
                        localValue = clamped
                        val (nextIntensity, nextOpacity) = liquidGlassLookToPair(clamped)
                        onIntensityChange(nextIntensity)
                        onOpacityChange(nextOpacity)
                    },
                    onValueChangeFinished = {
                        val snapped = (localValue * 100f).roundToInt().coerceIn(0, 100) / 100f
                        pendingValue = snapped
                        localValue = snapped
                        isDragging = false
                        val (nextIntensity, nextOpacity) = liquidGlassLookToPair(snapped)
                        onIntensityChange(nextIntensity)
                        onOpacityChange(nextOpacity)
                    },
                    valueRange = 0f..1f,
                    colors = sliderColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_liquid_glass_slider")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Clearer",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = "Default",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = "More tinted",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsVibrationRow(
    enabled: Boolean,
    intensity: Float,
    colors: DarkGlassSettingsColors,
    onEnabledChange: (Boolean) -> Unit,
    onIntensityChange: (Float) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val defaultIntensity = MusicPreferencesRepository.DEFAULT_VIBRATION_INTENSITY
    val normalizedIntensity = remember(intensity) {
        MusicPreferencesRepository.normalizeVibrationIntensity(intensity)
    }
    var localValue by remember { mutableFloatStateOf(normalizedIntensity) }
    var isDragging by remember { mutableStateOf(false) }
    var pendingValue by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(normalizedIntensity) {
        if (isDragging) return@LaunchedEffect
        val pending = pendingValue
        if (pending == null || abs(normalizedIntensity - pending) < 0.02f) {
            pendingValue = null
            localValue = normalizedIntensity
        }
    }

    val intensityPercent by remember {
        derivedStateOf { (localValue * 100f).roundToInt().coerceIn(10, 100) }
    }
    val strengthLabel = when {
        intensityPercent <= 30 -> "Gentle"
        intensityPercent in 52..68 -> "Default"
        intensityPercent < 52 -> "Light"
        intensityPercent <= 82 -> "Medium"
        else -> "Strong"
    }
    val accent = if (colors.isDark) Color(0xFF8FD3FE) else Color(0xFF0284C7)
    var expanded by rememberSaveable { mutableStateOf(false) }
    val dropdownRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "vibration_dropdown_rotation"
    )
    val sliderColors = SliderDefaults.colors(
        thumbColor = accent,
        activeTrackColor = accent,
        inactiveTrackColor = colors.textSecondary.copy(alpha = 0.25f),
        disabledThumbColor = colors.textSecondary.copy(alpha = 0.45f),
        disabledActiveTrackColor = colors.textSecondary.copy(alpha = 0.30f),
        disabledInactiveTrackColor = colors.textSecondary.copy(alpha = 0.14f)
    )
    val previewPulse: (Float) -> Unit = remember(context, view) {
        { sampleIntensity ->
            AppHapticFeedback(
                context = context,
                view = view,
                enabledProvider = { true },
                intensityProvider = { sampleIntensity }
            ).performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 11.dp)
                .testTag("settings_vibration_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_vibration_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = if (enabled) {
                        stringResource(R.string.settings_vibration_subtitle_on, intensityPercent)
                    } else {
                        stringResource(R.string.settings_vibration_subtitle_off)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(140))
            ) {
                Text(
                    text = "Reset",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable {
                            isDragging = false
                            pendingValue = defaultIntensity
                            localValue = defaultIntensity
                            onIntensityChange(defaultIntensity)
                            if (enabled) previewPulse(defaultIntensity)
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("settings_vibration_reset")
                )
            }
            IconButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("settings_vibration_dropdown")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(
                        if (expanded) R.string.cd_collapse_vibration_options else R.string.cd_expand_vibration_options
                    ),
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer { rotationZ = dropdownRotation }
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = { checked ->
                    onEnabledChange(checked)
                    if (checked) {
                        previewPulse(localValue)
                    }
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF0A1622),
                    checkedTrackColor = colors.skyAccent,
                    uncheckedThumbColor = Color(0xFF9EA6B2),
                    uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                    uncheckedBorderColor = Color.White.copy(alpha = 0.34f)
                ),
                modifier = Modifier.testTag("settings_vibration_switch")
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = tween(240)) + fadeIn(animationSpec = tween(200)),
            exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(animationSpec = tween(150))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (enabled) "Strength · $strengthLabel" else "Strength · Off",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (enabled) colors.textPrimary else colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "$intensityPercent%",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = if (enabled) accent else colors.textSecondary,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .widthIn(min = 42.dp)
                            .testTag("settings_vibration_value")
                    )
                }
                Slider(
                    value = localValue,
                    enabled = enabled,
                    onValueChange = { updated ->
                        isDragging = true
                        pendingValue = null
                        val clamped = MusicPreferencesRepository.normalizeVibrationIntensity(updated)
                        localValue = clamped
                        onIntensityChange(clamped)
                    },
                    onValueChangeFinished = {
                        val snapped = MusicPreferencesRepository.normalizeVibrationIntensity(
                            (localValue * 100f).roundToInt() / 100f
                        )
                        pendingValue = snapped
                        localValue = snapped
                        isDragging = false
                        onIntensityChange(snapped)
                        if (enabled) previewPulse(snapped)
                    },
                    valueRange = MusicPreferencesRepository.MIN_VIBRATION_INTENSITY..MusicPreferencesRepository.MAX_VIBRATION_INTENSITY,
                    colors = sliderColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_vibration_slider")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Gentle",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = "Default",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = "Strong",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    colors: DarkGlassSettingsColors,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    testTag: String,
    horizontalPadding: Dp = 12.dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 11.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun SettingsBatteryOptimizationRow(
    colors: DarkGlassSettingsColors,
    horizontalPadding: Dp = 12.dp
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isUnrestricted by remember(context) {
        mutableStateOf(isIgnoringBatteryOptimizations(context))
    }
    var isDataRestricted by remember(context) {
        mutableStateOf(isBackgroundDataRestricted(context))
    }
    var isBgRestricted by remember(context) {
        mutableStateOf(isAppBackgroundRestricted(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isUnrestricted = isIgnoringBatteryOptimizations(context)
                isDataRestricted = isBackgroundDataRestricted(context)
                isBgRestricted = isAppBackgroundRestricted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SettingsActionRow(
        title = "Battery & background data",
        subtitle = when {
            isBgRestricted ->
                "Background restricted · Tap to set Battery to Unrestricted"
            isUnrestricted && !isDataRestricted ->
                "Unrestricted · Doze bypassed & background data allowed"
            isUnrestricted && isDataRestricted ->
                "Doze bypassed · Tap to allow unrestricted background data"
            else ->
                "Tap to bypass Doze & battery optimization so music never stops"
        },
        colors = colors,
        onClick = { openBatteryAndAppSettings(context) },
        testTag = "settings_battery_optimization_row",
        horizontalPadding = horizontalPadding
    )
}

internal fun isAppBackgroundRestricted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
    return runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.isBackgroundRestricted ?: false
    }.getOrDefault(false)
}

internal fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    return runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    }.getOrDefault(false)
}

internal fun isBackgroundDataRestricted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
    return runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        cm?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }.getOrDefault(false)
}

internal fun buildBatteryOptimizationExemptionIntent(context: Context): Intent =
    Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.fromParts("package", context.packageName, null)
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

internal fun buildBackgroundDataSettingsIntent(context: Context): Intent =
    Intent(
        Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

internal fun requestBatteryOptimizationExemption(context: Context) {
    val requestIntent = buildBatteryOptimizationExemptionIntent(context)
    val batteryListIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val appDetailsIntent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(requestIntent) }
        .onFailure {
            runCatching { context.startActivity(batteryListIntent) }
                .onFailure { runCatching { context.startActivity(appDetailsIntent) } }
        }
}

private fun openBatteryAndAppSettings(context: Context) {
    val appDetailsIntent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    when {
        isAppBackgroundRestricted(context) -> {
            runCatching { context.startActivity(appDetailsIntent) }
                .onFailure { requestBatteryOptimizationExemption(context) }
        }
        !isIgnoringBatteryOptimizations(context) -> {
            requestBatteryOptimizationExemption(context)
        }
        isBackgroundDataRestricted(context) -> {
            val dataIntent = buildBackgroundDataSettingsIntent(context)
            runCatching { context.startActivity(dataIntent) }
                .onFailure { runCatching { context.startActivity(appDetailsIntent) } }
        }
        else -> {
            val batteryListIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(appDetailsIntent) }
                .onFailure { runCatching { context.startActivity(batteryListIntent) } }
        }
    }
}

internal data class OemBackgroundGuide(
    val brandLabel: String,
    val subtitle: String,
    val steps: List<String>
)

internal fun resolveOemBackgroundGuide(manufacturer: String = Build.MANUFACTURER): OemBackgroundGuide {
    val norm = manufacturer.trim().lowercase()
    return when {
        norm.contains("xiaomi") || norm.contains("redmi") || norm.contains("poco") -> OemBackgroundGuide(
            brandLabel = "Xiaomi / HyperOS",
            subtitle = "Enable Autostart & set Battery saver to No restrictions",
            steps = listOf(
                "Open Autostart / Background autostart and turn ON for SD Music.",
                "Go to Battery saver and select \"No restrictions\".",
                "In Recents, lock the SD Music card so Clear All keeps it alive."
            )
        )
        norm.contains("oppo") || norm.contains("realme") || norm.contains("oneplus") -> OemBackgroundGuide(
            brandLabel = "Oppo / Realme / OnePlus",
            subtitle = "Allow background activity & auto-launch in Battery settings",
            steps = listOf(
                "Open App info → Battery usage and enable \"Allow background activity\".",
                "Turn ON \"Allow auto-launch\" if shown.",
                "Lock SD Music in Recents to prevent aggressive task clearing."
            )
        )
        norm.contains("vivo") || norm.contains("iqoo") -> OemBackgroundGuide(
            brandLabel = "Vivo / iQOO",
            subtitle = "Allow high background power usage & Autostart",
            steps = listOf(
                "Open Battery → Background power consumption management → allow SD Music.",
                "Enable Autostart in iManager / Permissions if available.",
                "Lock SD Music in Recents so playback stays active when screen is off."
            )
        )
        norm.contains("samsung") -> OemBackgroundGuide(
            brandLabel = "Samsung One UI",
            subtitle = "Set Battery to Unrestricted & add to Never sleeping apps",
            steps = listOf(
                "Open App info → Battery and choose \"Unrestricted\".",
                "Go to Device care → Battery → Background usage limits → Never sleeping apps → add SD Music."
            )
        )
        norm.contains("huawei") || norm.contains("honor") -> OemBackgroundGuide(
            brandLabel = "Huawei / Honor",
            subtitle = "Set App launch to Manage manually & keep Run in background ON",
            steps = listOf(
                "Open Battery → App launch → find SD Music and switch to \"Manage manually\".",
                "Keep Auto-launch, Secondary launch, and Run in background enabled."
            )
        )
        norm.contains("asus") -> OemBackgroundGuide(
            brandLabel = "Asus ZenUI",
            subtitle = "Allow SD Music in Auto-start Manager",
            steps = listOf(
                "Open Mobile Manager → PowerMaster → Auto-start Manager and allow SD Music.",
                "Set Battery optimization to \"Unrestricted\"."
            )
        )
        else -> OemBackgroundGuide(
            brandLabel = "Device battery guide",
            subtitle = "Keep background playback unrestricted in system settings",
            steps = listOf(
                "Open App info → Battery and choose \"Unrestricted\".",
                "Disable any system App freezer, Sleep, or Auto-clean rule for SD Music.",
                "Note: Manually pressing \"Force stop\" always stops audio on Android."
            )
        )
    }
}

internal fun buildOemBackgroundSettingsCandidates(
    context: Context,
    manufacturer: String = Build.MANUFACTURER
): List<Intent> {
    val norm = manufacturer.trim().lowercase()
    val pkg = context.packageName
    val candidates = mutableListOf<Intent>()
    fun addComponent(targetPkg: String, targetCls: String) {
        candidates.add(
            Intent().apply {
                component = ComponentName(targetPkg, targetCls)
                putExtra("package_name", pkg)
                putExtra("pkg", pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }
    when {
        norm.contains("xiaomi") || norm.contains("redmi") || norm.contains("poco") -> {
            addComponent("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
            addComponent("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
        }
        norm.contains("oppo") || norm.contains("realme") || norm.contains("oneplus") -> {
            addComponent("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
            addComponent("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity")
            addComponent("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity")
            addComponent("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity")
        }
        norm.contains("vivo") || norm.contains("iqoo") -> {
            addComponent("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")
            addComponent("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
            addComponent("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")
        }
        norm.contains("samsung") -> {
            addComponent("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity")
            addComponent("com.samsung.android.sm", "com.samsung.android.sm.battery.ui.BatteryActivity")
        }
        norm.contains("huawei") || norm.contains("honor") -> {
            addComponent("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
            addComponent("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")
        }
        norm.contains("asus") -> {
            addComponent("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity")
        }
    }
    candidates.add(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", pkg, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    )
    return candidates
}

internal fun openOemBackgroundSettings(context: Context, manufacturer: String = Build.MANUFACTURER) {
    val pm = context.packageManager
    val candidates = buildOemBackgroundSettingsCandidates(context, manufacturer)
    for (intent in candidates) {
        val resolvable = runCatching { pm.resolveActivity(intent, 0) != null }.getOrDefault(false)
        if (resolvable && runCatching { context.startActivity(intent) }.isSuccess) {
            return
        }
    }
    val fallback = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(fallback) }
}

internal fun buildAppNotificationSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

internal fun buildPlaybackChannelSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        putExtra(Settings.EXTRA_CHANNEL_ID, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

internal fun isPlaybackNotificationChannelEnabled(context: Context): Boolean {
    return runCatching {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return@runCatching true
        val channel = nm.getNotificationChannel(SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
            ?: return@runCatching true
        channel.importance != NotificationManager.IMPORTANCE_NONE
    }.getOrDefault(true)
}

internal fun areAppNotificationsEnabled(context: Context): Boolean =
    runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(true)

@Composable
private fun SettingsOemBackgroundGuideRow(
    colors: DarkGlassSettingsColors,
    horizontalPadding: Dp = 12.dp
) {
    val context = LocalContext.current
    val guide = remember { resolveOemBackgroundGuide() }
    var showGuideDialog by remember { mutableStateOf(false) }

    SettingsActionRow(
        title = "Phone autostart & sleep guide",
        subtitle = "${guide.brandLabel} · ${guide.subtitle}",
        colors = colors,
        onClick = { showGuideDialog = true },
        testTag = "settings_oem_background_guide_row",
        horizontalPadding = horizontalPadding
    )

    if (showGuideDialog) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showGuideDialog = false },
            title = {
                Text(
                    text = guide.brandLabel,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Follow these steps so your phone does not stop music when the screen is off:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    guide.steps.forEachIndexed { index, step ->
                        Text(
                            text = "${index + 1}. $step",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showGuideDialog = false
                        openOemBackgroundSettings(context)
                    }
                ) {
                    Text("Open settings")
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(onClick = { requestDismiss?.invoke() ?: run { showGuideDialog = false } }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun SettingsNotificationPermissionReminderRow(
    colors: DarkGlassSettingsColors,
    showTopDivider: Boolean,
    horizontalPadding: Dp = 12.dp
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var notificationsEnabled by remember(context) {
        mutableStateOf(areAppNotificationsEnabled(context))
    }
    var channelEnabled by remember(context) {
        mutableStateOf(isPlaybackNotificationChannelEnabled(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsEnabled = areAppNotificationsEnabled(context)
                channelEnabled = isPlaybackNotificationChannelEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!notificationsEnabled || !channelEnabled) {
        if (showTopDivider) {
            HorizontalDivider(color = colors.divider, thickness = 0.8.dp)
        }
        val onlyChannelOff = notificationsEnabled && !channelEnabled
        SettingsActionRow(
            title = if (onlyChannelOff) {
                "Enable playback notification channel"
            } else {
                "Allow playback notifications"
            },
            subtitle = if (onlyChannelOff) {
                "Playback channel is muted/off · Tap to restore lock-screen controls"
            } else {
                "Notifications are off · Tap to enable lock-screen controls & prevent kills"
            },
            colors = colors,
            onClick = {
                val primaryIntent = if (onlyChannelOff) {
                    buildPlaybackChannelSettingsIntent(context)
                } else {
                    buildAppNotificationSettingsIntent(context)
                }
                val appNotifIntent = buildAppNotificationSettingsIntent(context)
                val fallback = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                runCatching { context.startActivity(primaryIntent) }
                    .onFailure {
                        runCatching { context.startActivity(appNotifIntent) }
                            .onFailure { runCatching { context.startActivity(fallback) } }
                    }
            },
            testTag = "settings_notification_permission_row",
            horizontalPadding = horizontalPadding
        )
    }
}

@Composable
private fun SettingsSongsAutoSaveSection(
    enabled: Boolean,
    selectedMode: AutoSaveSongsMode,
    colors: DarkGlassSettingsColors,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectMode: (AutoSaveSongsMode) -> Unit,
    horizontalPadding: Dp = 12.dp
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsToggleRow(
            title = "Songs auto save",
            subtitle = if (enabled) {
                "Separate cache up to 2 GB · ${selectedMode.label}"
            } else {
                "Save cached songs to Downloads in a separate 2 GB cache"
            },
            checked = enabled,
            colors = colors,
            onCheckedChange = onToggleEnabled,
            testTag = "settings_songs_auto_save_toggle",
            horizontalPadding = horizontalPadding
        )
        AnimatedVisibility(
            visible = enabled,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = horizontalPadding, end = horizontalPadding, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AutoSaveSongsMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    val modeTag = when (mode) {
                        AutoSaveSongsMode.WHEN_FULLY_CACHED -> "settings_songs_auto_save_mode_fully_cached"
                        AutoSaveSongsMode.AFTER_30_SECONDS -> "settings_songs_auto_save_mode_after_30s"
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            colors.skyAccent.copy(alpha = if (colors.isDark) 0.16f else 0.12f)
                        } else {
                            colors.cardBg.copy(alpha = if (colors.isDark) 0.35f else 0.55f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.dp else 0.6.dp,
                            color = if (isSelected) colors.skyAccent.copy(alpha = 0.72f) else colors.divider
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectMode(mode) }
                            .testTag(modeTag)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (isSelected) {
                                    Icons.Rounded.RadioButtonChecked
                                } else {
                                    Icons.Rounded.RadioButtonUnchecked
                                },
                                contentDescription = mode.label,
                                tint = if (isSelected) colors.skyAccent else colors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = mode.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    colors: DarkGlassSettingsColors,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    horizontalPadding: Dp = 12.dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = horizontalPadding, vertical = 9.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF0A1622),
                checkedTrackColor = colors.skyAccent,
                uncheckedThumbColor = Color(0xFF9EA6B2),
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                uncheckedBorderColor = Color.White.copy(alpha = 0.34f)
            )
        )
    }
}

@Composable
private fun AppIconPreviewBadge(
    style: AppIconStyle,
    size: Dp = 34.dp,
    cornerRadius: Dp = 9.dp,
    testTag: String? = null
) {
    val shape = RoundedCornerShape(cornerRadius)
    val baseModifier = Modifier
        .size(size)
        .clip(shape)
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    when (style) {
        AppIconStyle.LIQUID_GLASS -> {
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_art),
                contentDescription = "${style.label} app icon",
                contentScale = ContentScale.Crop,
                modifier = baseModifier
            )
        }
        AppIconStyle.CLASSIC_DARK -> {
            Box(
                modifier = baseModifier
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF1F232B), Color(0xFF0A0B0F))
                        )
                    )
                    .border(1.dp, Color(0x40E5E7EB), shape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(size * 0.68f)
                        .border(1.dp, Color(0x40E5E7EB), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = "${style.label} app icon",
                        tint = Color(0xFFF3F4F6),
                        modifier = Modifier.size(size * 0.50f)
                    )
                }
            }
        }
        AppIconStyle.INDIGO_GLOW -> {
            Box(
                modifier = baseModifier
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF1E1B4B), Color(0xFF4338CA), Color(0xFF6366F1))
                        )
                    )
                    .border(1.2.dp, Color(0x8067E8F9), shape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(size * 0.70f)
                        .clip(CircleShape)
                        .background(Color(0x1AFFFFFF))
                        .border(1.2.dp, Color(0x8067E8F9), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = "${style.label} app icon",
                        tint = Color.White,
                        modifier = Modifier.size(size * 0.50f)
                    )
                }
            }
        }
    }
}

@Composable
private fun AppIconPickerDialog(
    selected: AppIconStyle,
    colors: DarkGlassSettingsColors,
    onSelect: (AppIconStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val isScopedPane = LocalSdDialogPaneBounds.current != null
    SdAnimatedAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardBg,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "App icon",
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(if (isScopedPane) 6.dp else 8.dp)) {
                AppIconStyle.entries.forEach { style ->
                    val isSelected = style == selected
                    val subtitle = when (style) {
                        AppIconStyle.LIQUID_GLASS -> "Frosted glass emblem"
                        AppIconStyle.CLASSIC_DARK -> "Minimal obsidian finish"
                        AppIconStyle.INDIGO_GLOW -> "Luminous indigo aura"
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            colors.skyAccent.copy(alpha = if (colors.isDark) 0.14f else 0.10f)
                        } else {
                            Color.Transparent
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.2.dp else 0.8.dp,
                            color = if (isSelected) colors.skyAccent.copy(alpha = 0.75f) else colors.cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = if (isScopedPane) 48.dp else 56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.RadioButton) { onSelect(style) }
                            .testTag("app_icon_option_${style.value}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = if (isScopedPane) 10.dp else 12.dp,
                                    vertical = if (isScopedPane) 6.dp else 10.dp
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isScopedPane) 10.dp else 12.dp)
                        ) {
                            AppIconPreviewBadge(
                                style = style,
                                size = if (isScopedPane) 34.dp else 42.dp,
                                cornerRadius = if (isScopedPane) 9.dp else 11.dp,
                                testTag = "app_icon_preview_${style.value}"
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = style.label,
                                    style = if (isScopedPane) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            RadioButton(
                                selected = isSelected,
                                onClick = null
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            TextButton(onClick = { requestDismiss?.invoke() ?: onDismiss() }) {
                Text("Close", color = colors.skyAccent)
            }
        }
    )
}

@Composable
private fun <T> SingleChoiceSettingsDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    val isScopedPane = LocalSdDialogPaneBounds.current != null
    SdAnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(if (isScopedPane) 0.dp else 2.dp)) {
                options.forEach { (value, label) ->
                    val isSelected = value == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(value) }
                            .padding(
                                horizontal = if (isScopedPane) 4.dp else 6.dp,
                                vertical = if (isScopedPane) 2.dp else 10.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isScopedPane) 6.dp else 10.dp)
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { onSelect(value) }
                        )
                        Text(
                            text = label,
                            style = if (isScopedPane) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        },
        confirmButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            TextButton(onClick = { requestDismiss?.invoke() ?: onDismiss() }) { Text("Close") }
        }
    )
}
@Composable
private fun StorageCacheDialog(
    snapshot: StorageCacheSnapshot,
    colors: DarkGlassSettingsColors,
    onDismiss: () -> Unit,
    onClearAudio: () -> Unit,
    onClearImage: () -> Unit,
    onClearDiscovery: () -> Unit,
    onClearNetwork: () -> Unit,
    onRequestClearAll: () -> Unit
) {
    val audioColor = Color(0xFF38BDF8)
    val imageColor = Color(0xFFA78BFA)
    val discoveryColor = Color(0xFF34D399)
    val networkColor = Color(0xFFFBBF24)
    val total = snapshot.totalCacheBytes.coerceAtLeast(1L).toFloat()

    val isScopedPane = LocalSdDialogPaneBounds.current != null
    val dialogContainerColor = if (colors.isDark) Color(0xFF0E1216) else Color.White
    SdAnimatedAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = dialogContainerColor,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Storage & cache",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                if (snapshot.isLoading) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = colors.skyAccent,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        text = StorageCacheManager.formatSize(snapshot.totalCacheBytes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.skyAccent,
                        modifier = Modifier.testTag("cache_total_size_label")
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(if (isScopedPane) 8.dp else 12.dp)
            ) {
                // Slim segmented breakdown bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isScopedPane) 6.dp else 8.dp)
                        .clip(CircleShape)
                        .background(colors.searchBg)
                ) {
                    if (snapshot.totalCacheBytes > 0L) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            val a = (snapshot.audioCacheBytes / total).coerceAtLeast(0f)
                            val i = (snapshot.imageCacheBytes / total).coerceAtLeast(0f)
                            val d = (snapshot.discoveryCacheBytes / total).coerceAtLeast(0f)
                            val n = (snapshot.networkCacheBytes / total).coerceAtLeast(0f)
                            if (a > 0f) Box(Modifier.fillMaxHeight().weight(a).background(audioColor))
                            if (i > 0f) Box(Modifier.fillMaxHeight().weight(i).background(imageColor))
                            if (d > 0f) Box(Modifier.fillMaxHeight().weight(d).background(discoveryColor))
                            if (n > 0f) Box(Modifier.fillMaxHeight().weight(n).background(networkColor))
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(if (isScopedPane) 2.dp else 6.dp)
                ) {
                    val audioCountLabel = when (snapshot.audioCachedTrackCount) {
                        0 -> "Max 500 MB"
                        1 -> "1 full song · Max 500 MB"
                        else -> "${snapshot.audioCachedTrackCount} full songs · Max 500 MB"
                    }
                    CacheBucketRow(
                        title = "Audio stream cache",
                        subtitle = "${StorageCacheManager.formatSize(snapshot.audioCacheBytes)} · $audioCountLabel",
                        dotColor = audioColor,
                        clearEnabled = snapshot.audioCacheBytes > 0L,
                        colors = colors,
                        onClear = onClearAudio,
                        clearTestTag = "cache_clear_audio_btn"
                    )
                    CacheBucketRow(
                        title = "Artwork & image cache",
                        subtitle = "${StorageCacheManager.formatSize(snapshot.imageCacheBytes)} · Max 64 MB",
                        dotColor = imageColor,
                        clearEnabled = snapshot.imageCacheBytes > 0L,
                        colors = colors,
                        onClear = onClearImage,
                        clearTestTag = "cache_clear_image_btn"
                    )
                    CacheBucketRow(
                        title = "Discovery & search cache",
                        subtitle = "${StorageCacheManager.formatSize(snapshot.discoveryCacheBytes)} · Feeds & metadata",
                        dotColor = discoveryColor,
                        clearEnabled = snapshot.discoveryCacheBytes > 0L,
                        colors = colors,
                        onClear = onClearDiscovery,
                        clearTestTag = "cache_clear_discovery_btn"
                    )
                    CacheBucketRow(
                        title = "Network & API cache",
                        subtitle = "${StorageCacheManager.formatSize(snapshot.networkCacheBytes)} · Max 16 MB",
                        dotColor = networkColor,
                        clearEnabled = snapshot.networkCacheBytes > 0L,
                        colors = colors,
                        onClear = onClearNetwork,
                        clearTestTag = "cache_clear_network_btn"
                    )
                }

                HorizontalDivider(color = colors.divider, thickness = 0.8.dp)

                // Read-only info row for Offline Downloads (intentionally NO delete/clear option)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cache_offline_info_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Offline downloads",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Saved locally · Never removed by cache clear",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    val offlineLabel = if (snapshot.offlineTrackCount == 1) {
                        "1 song · ${StorageCacheManager.formatSize(snapshot.offlineDownloadsBytes)}"
                    } else {
                        "${snapshot.offlineTrackCount} songs · ${StorageCacheManager.formatSize(snapshot.offlineDownloadsBytes)}"
                    }
                    Text(
                        text = offlineLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.textSecondary
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onRequestClearAll,
                enabled = snapshot.totalCacheBytes > 0L,
                modifier = Modifier.testTag("cache_clear_all_btn")
            ) {
                Text(
                    text = "Clear all",
                    color = if (snapshot.totalCacheBytes > 0L) Color(0xFFF87171) else colors.textSecondary.copy(alpha = 0.45f),
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        confirmButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            TextButton(
                onClick = { requestDismiss?.invoke() ?: onDismiss() },
                modifier = Modifier.testTag("cache_done_btn")
            ) {
                Text("Done", color = colors.skyAccent, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
private fun CacheBucketRow(
    title: String,
    subtitle: String,
    dotColor: Color,
    clearEnabled: Boolean,
    colors: DarkGlassSettingsColors,
    onClear: () -> Unit,
    clearTestTag: String
) {
    val isScopedPane = LocalSdDialogPaneBounds.current != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (isScopedPane) 0.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isScopedPane) 8.dp else 10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(if (isScopedPane) 8.dp else 9.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = if (isScopedPane) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Surface(
            shape = CircleShape,
            color = if (clearEnabled) colors.searchBg else colors.searchBg.copy(alpha = 0.45f),
            border = BorderStroke(
                0.8.dp,
                if (clearEnabled) colors.cardBorder else colors.divider
            ),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .clickable(enabled = clearEnabled, onClick = onClear)
                .testTag(clearTestTag)
        ) {
            Text(
                text = "Clear",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (clearEnabled) colors.textPrimary else colors.textSecondary.copy(alpha = 0.5f),
                modifier = Modifier.padding(
                    horizontal = if (isScopedPane) 10.dp else 12.dp,
                    vertical = if (isScopedPane) 4.dp else 6.dp
                )
            )
        }
    }
}
