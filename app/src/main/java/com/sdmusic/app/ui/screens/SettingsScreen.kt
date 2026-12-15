package com.sdmusic.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.R
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.model.AppThemeMode
import com.sdmusic.app.data.model.MUSIC_LANGUAGE_OPTIONS
import com.sdmusic.app.data.model.MusicSearchSource
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.data.update.AppUpdateUiState
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.motion.springTouchScale
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import kotlinx.coroutines.delay

private const val DEVELOPER_LOGO_URL =
    "https://ouzymmnemjkzogggkqul.supabase.co/storage/v1/object/sign/Love%20dates/1792895968215.png?token=eyJraWQiOiJjOGJmZTE2ZS0yZWIyLTRiMTMtOWU4OC05NDZlYjFlNmIzYzIiLCJhbGciOiJIUzUxMiJ9.eyJ1cmwiOiJMb3ZlIGRhdGVzLzE3OTI4OTU5NjgyMTUucG5nIiwic2NvcGUiOiJkb3dubG9hZCIsImlhdCI6MTc5NzI1ODE0OSwiZXhwIjo0OTUwODU4MTQ5fQ.Ani8kccon-9X_C92X0aftf5ra7N5Sq1gGNRYyXPzww8lJYUAZFLBFwL1dl4o7BTkJ4Z-6ZhcjVirQ7e1LURM0w"

private val EASE_VIEW_FADE = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val EASE_SETTINGS_ENTER = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

@Immutable
private data class SettingsPalette(
    val isDark: Boolean,
    val pageBg: Color,
    val headerBg: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val divider: Color,
    val expandedBg: Color,
    val expandedBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val sectionTitle: Color,
    val controlBg: Color,
    val controlBorder: Color,
    val backBtnBg: Color,
    val activeTabBg: Color,
    val avatarRing: Color,
    val dialogBg: Color
)

private fun settingsPalette(isDark: Boolean): SettingsPalette = if (isDark) {
    SettingsPalette(
        isDark = true,
        pageBg = Color(0xFF020617),           // slate-950
        headerBg = Color(0xCC020617),         // slate-950/80
        cardBg = Color(0xB30F172A),           // slate-900/70
        cardBorder = Color(0xB3334155),       // slate-700/70
        divider = Color(0x99334155),          // slate-700/60
        expandedBg = Color(0x800F172A),       // slate-900/50
        expandedBorder = Color(0xFF1E293B),   // slate-800
        textPrimary = Color(0xFFF8FAFC),      // slate-50
        textSecondary = Color(0xFFCBD5E1),    // slate-300
        textMuted = Color(0xFF94A3B8),        // slate-400
        sectionTitle = Color(0xFFCBD5E1),     // slate-300
        controlBg = Color(0xE61E293B),        // slate-800/90
        controlBorder = Color(0xCC334155),    // slate-700/80
        backBtnBg = Color(0xCC1E293B),        // slate-800/80
        activeTabBg = Color(0xFF0F172A),      // slate-900
        avatarRing = Color(0xFF0F172A),       // slate-900
        dialogBg = Color(0xF20F172A)          // slate-900/95
    )
} else {
    SettingsPalette(
        isDark = false,
        pageBg = Color(0xFFF8FAFC),           // slate-50
        headerBg = Color(0xCCFFFFFF),         // white/80
        cardBg = Color(0xD9FFFFFF),           // white/85
        cardBorder = Color(0xE6FFFFFF),       // white/90
        divider = Color(0xB3E2E8F0),          // slate-200/70
        expandedBg = Color(0x99F8FAFC),       // slate-50/60
        expandedBorder = Color(0xFFF1F5F9),   // slate-100
        textPrimary = Color(0xFF0F172A),      // slate-900
        textSecondary = Color(0xFF475569),    // slate-600
        textMuted = Color(0xFF64748B),        // slate-500
        sectionTitle = Color(0xFF334155),     // slate-700
        controlBg = Color(0xE6F1F5F9),        // slate-100/90
        controlBorder = Color(0xCCE2E8F0),    // slate-200/80
        backBtnBg = Color(0xCCF1F5F9),        // slate-100/80
        activeTabBg = Color.White,
        avatarRing = Color.White,
        dialogBg = Color(0xF5FFFFFF)
    )
}

private enum class ExpandedAccountSection { PROFILE_INFO, SECURITY }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    prefs: MusicUserPreferences,
    authState: AuthUiState,
    updateState: AppUpdateUiState = AppUpdateUiState(),
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onOpenAccount: () -> Unit,
    onSignOut: () -> Unit,
    onUpdateDisplayName: (String) -> Unit,
    onSelectSearchSource: (MusicSearchSource) -> Unit,
    onToggleLanguage: (String) -> Unit,
    onResetLanguages: () -> Unit,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onCheckForUpdates: () -> Unit = {},
    onNotify: (String) -> Unit,
    onRefreshFeed: () -> Unit,
    onNotifyError: (String) -> Unit = onNotify
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val isDark = when (prefs.themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }
    val palette = remember(isDark) { settingsPalette(isDark) }

    val currentUser = authState.user
    val isSignedIn = currentUser != null
    val displayName = currentUser?.let {
        it.fullName.ifBlank { it.email.substringBefore("@").ifBlank { "Guest User" } }
    } ?: "Guest User"
    val displayEmail = currentUser?.email?.ifBlank { "Not signed in" } ?: "Not signed in"
    val avatarUrl = currentUser?.avatarUrl.orEmpty()
    val provider = currentUser?.provider?.lowercase().orEmpty()
    val isGoogleUser = provider == "google"
    val isEmailPasswordUser = isSignedIn && !isGoogleUser

    val appVersion = BuildConfig.VERSION_NAME.ifBlank { "2.5.0" }

    var expandedAccount by remember { mutableStateOf<ExpandedAccountSection?>(null) }
    var isMusicLanguageExpanded by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }

    var editName by remember(displayName) { mutableStateOf(displayName) }

    // 7-tap Developer Mode within 2s window
    var isDeveloperMode by remember { mutableStateOf(false) }
    var showAdvancedDialog by remember { mutableStateOf(false) }
    var versionTapCount by remember { mutableIntStateOf(0) }
    var lastVersionTapMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(displayName) {
        editName = displayName
    }

    fun openExternalUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            onNotifyError("No app available to open this link.")
        }
    }

    fun handleToggleTheme() {
        val next = if (isDark) AppThemeMode.LIGHT else AppThemeMode.DARK
        onSelectThemeMode(next)
    }

    fun handleAppVersionTap() {
        if (isDeveloperMode) {
            onNotify("Developer Mode is already enabled")
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastVersionTapMs > 2000L) {
            versionTapCount = 1
        } else {
            versionTapCount += 1
        }
        lastVersionTapMs = now
        if (versionTapCount >= 7) {
            versionTapCount = 0
            isDeveloperMode = true
            onNotify("Developer Mode unlocked!")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.pageBg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Sticky Header (calcmax-header-enter-fade: 200ms fade)
            StaggeredSettingsEnter(
                delayMillis = 0,
                durationMillis = 200,
                slideY = 0.dp,
                initialScale = 1f,
                easing = EASE_VIEW_FADE
            ) {
                Surface(
                    color = palette.headerBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .widthIn(max = 880.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(palette.backBtnBg)
                                        .clickable(onClick = onBack),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Back",
                                        tint = palette.textPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Text(
                                    text = "Settings",
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Black,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isSignedIn) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isDark) Color(0x994C0519) else Color(0xFFFFF1F2),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isDark) Color(0xFF9F1239) else Color(0xFFFECDD3)
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { showSignOutConfirm = true }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                                            contentDescription = null,
                                            tint = if (isDark) Color(0xFFFDA4AF) else Color(0xFFE11D48),
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "Sign Out",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isDark) Color(0xFFFDA4AF) else Color(0xFFE11D48),
                                            maxLines = 1
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isDark) Color(0x991E1B4B) else Color(0xFFEEF2FF),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isDark) Color(0xFF4338CA) else Color(0xFFC7D2FE)
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable(onClick = onOpenAccount)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Login,
                                            contentDescription = null,
                                            tint = if (isDark) Color(0xFFA5B4FC) else Color(0xFF4F46E5),
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "Sign In",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isDark) Color(0xFFA5B4FC) else Color(0xFF4F46E5),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

            // Scrollable Settings Body
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                contentAlignment = Alignment.TopCenter
            ) {
                val responsive = remember(maxWidth, maxHeight) {
                    calculateResponsiveSpec(maxWidth, maxHeight)
                }
                val isCompact = responsive.isNarrow
                val hPad = responsive.horizontalMargin
                val bottomPad = navBottomPad + if (hasMiniPlayer) 96.dp else 36.dp

            LazyColumn(
                modifier = Modifier
                    .widthIn(max = responsive.contentMaxWidth.coerceAtMost(880.dp))
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(
                    start = hPad,
                    end = hPad,
                    top = 6.dp,
                    bottom = bottomPad
                ),
                verticalArrangement = Arrangement.spacedBy(responsive.sectionSpacing)
            ) {
                // User Identity Hero Card
                item(key = "user_identity") {
                    StaggeredSettingsEnter(
                        delayMillis = 25,
                        durationMillis = 280,
                        slideY = 12.dp,
                        initialScale = 0.96f,
                        easing = EASE_SETTINGS_ENTER
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (avatarUrl.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .size(84.dp)
                                            .shadow(6.dp, CircleShape)
                                            .clip(CircleShape)
                                            .background(if (isDark) Color(0xCC1E293B) else Color(0xCCFFFFFF))
                                            .padding(4.dp)
                                    ) {
                                        ArtworkImage(
                                            url = avatarUrl,
                                            contentDescription = displayName,
                                            shape = ArtworkShape.CIRCLE,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(84.dp)
                                            .shadow(6.dp, CircleShape)
                                            .clip(CircleShape)
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(Color(0xFF6366F1), Color(0xFF9333EA))
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = (displayName.firstOrNull() ?: 'U').uppercaseChar().toString(),
                                            fontSize = 28.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color.White
                                        )
                                    }
                                }

                                if (isSignedIn) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .offset(x = 2.dp, y = 2.dp)
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF10B981))
                                            .border(2.dp, palette.avatarRing, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Verified Cloud Account",
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }

                            Text(
                                text = displayName,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )

                            if (!isSignedIn) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isDark) Color(0x661E1B4B) else Color(0xFFEEF2FF),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isDark) Color(0xFF4338CA) else Color(0xFFC7D2FE)
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(onClick = onOpenAccount)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Login,
                                            contentDescription = null,
                                            tint = if (isDark) Color(0xFFA5B4FC) else Color(0xFF4F46E5),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Sign in to sync data",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isDark) Color(0xFFA5B4FC) else Color(0xFF4F46E5)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // GROUP 1: ACCOUNT DETAILS
                item(key = "group_account_details") {
                    StaggeredSettingsEnter(
                        delayMillis = 50,
                        durationMillis = 280,
                        slideY = 14.dp,
                        initialScale = 1f,
                        easing = EASE_SETTINGS_ENTER
                    ) {
                        SettingsSectionContainer(title = "ACCOUNT DETAILS", palette = palette) {
                            val profileExpanded = isSignedIn && expandedAccount == ExpandedAccountSection.PROFILE_INFO
                            val profileChevronRotation by animateFloatAsState(
                                targetValue = if (profileExpanded) 90f else 0f,
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                label = "profile_chevron"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (isSignedIn) {
                                            expandedAccount = if (profileExpanded) null else ExpandedAccountSection.PROFILE_INFO
                                        } else {
                                            onOpenAccount()
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    GradientIconBadge(
                                        icon = Icons.Rounded.Person,
                                        colors = listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))
                                    )
                                    Text(
                                        text = "Profile Info",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = if (isSignedIn) "Edit" else "Sign In",
                                        fontSize = 13.5.sp,
                                        fontWeight = if (isSignedIn) FontWeight.Medium else FontWeight.Bold,
                                        color = if (isSignedIn) palette.textMuted else if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = Color(0xFF94A3B8),
                                        modifier = Modifier
                                            .size(20.dp)
                                            .rotate(profileChevronRotation)
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = profileExpanded,
                                enter = SdMotion.expandVerticalSpring(),
                                exit = SdMotion.shrinkVerticalSpring()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.expandedBg)
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Display Name",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textSecondary
                                    )
                                    if (isCompact) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = editName,
                                                onValueChange = { editName = it.take(60) },
                                                singleLine = true,
                                                placeholder = { Text("Your display name") },
                                                shape = RoundedCornerShape(12.dp),
                                                colors = OutlinedTextFieldDefaults.colors(
                                                    focusedContainerColor = if (isDark) Color(0xFF1E293B) else Color.White,
                                                    unfocusedContainerColor = if (isDark) Color(0xFF1E293B) else Color.White,
                                                    focusedBorderColor = Color(0xFF60A5FA),
                                                    unfocusedBorderColor = palette.controlBorder,
                                                    focusedTextColor = palette.textPrimary,
                                                    unfocusedTextColor = palette.textPrimary
                                                ),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Button(
                                                onClick = { onUpdateDisplayName(editName.trim()) },
                                                enabled = editName.isNotBlank() && !authState.isLoading,
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = Color(0xFF2563EB),
                                                    contentColor = Color.White
                                                ),
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                            ) {
                                                Text(
                                                    text = if (authState.isLoading) "Saving..." else "Save",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = editName,
                                                onValueChange = { editName = it.take(60) },
                                                singleLine = true,
                                                placeholder = { Text("Your display name") },
                                                shape = RoundedCornerShape(12.dp),
                                                colors = OutlinedTextFieldDefaults.colors(
                                                    focusedContainerColor = if (isDark) Color(0xFF1E293B) else Color.White,
                                                    unfocusedContainerColor = if (isDark) Color(0xFF1E293B) else Color.White,
                                                    focusedBorderColor = Color(0xFF60A5FA),
                                                    unfocusedBorderColor = palette.controlBorder,
                                                    focusedTextColor = palette.textPrimary,
                                                    unfocusedTextColor = palette.textPrimary
                                                ),
                                                modifier = Modifier.weight(1f)
                                            )
                                            Button(
                                                onClick = { onUpdateDisplayName(editName.trim()) },
                                                enabled = editName.isNotBlank() && !authState.isLoading,
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = Color(0xFF2563EB),
                                                    contentColor = Color.White
                                                ),
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text(
                                                    text = if (authState.isLoading) "Saving..." else "Save",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = "Email: $displayEmail",
                                        fontSize = 13.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            HorizontalDivider(color = palette.divider)

                            val securityExpanded = expandedAccount == ExpandedAccountSection.SECURITY
                            val securityChevronRotation by animateFloatAsState(
                                targetValue = if (securityExpanded) 90f else 0f,
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                label = "security_chevron"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        expandedAccount = if (securityExpanded) null else ExpandedAccountSection.SECURITY
                                    }
                                    .padding(horizontal = 16.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    GradientIconBadge(
                                        icon = Icons.Rounded.Shield,
                                        colors = listOf(Color(0xFF10B981), Color(0xFF0D9488)),
                                        boxSize = 40.dp,
                                        iconSize = 20.dp
                                    )
                                    Text(
                                        text = "Security & Password",
                                        fontSize = 16.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = if (isSignedIn) "Encrypted" else "Sign In",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSignedIn) {
                                            if (isDark) Color(0xFF34D399) else Color(0xFF047857)
                                        } else {
                                            if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
                                        }
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = Color(0xFF94A3B8),
                                        modifier = Modifier
                                            .size(20.dp)
                                            .rotate(securityChevronRotation)
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = securityExpanded,
                                enter = SdMotion.expandVerticalSpring(),
                                exit = SdMotion.shrinkVerticalSpring()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.expandedBg)
                                        .padding(horizontal = 16.dp, vertical = 16.dp)
                                ) {
                                    if (!isSignedIn) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isDark) Color(0xFF1E293B) else Color.White,
                                            border = BorderStroke(1.dp, palette.controlBorder),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable(onClick = onOpenAccount)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.Login,
                                                    contentDescription = null,
                                                    tint = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = "Sign In to Manage Password",
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.textPrimary
                                                )
                                            }
                                        }
                                    } else if (isEmailPasswordUser) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isDark) Color(0xFF1E293B) else Color.White,
                                            border = BorderStroke(1.dp, palette.controlBorder),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable(onClick = onOpenAccount)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Key,
                                                    contentDescription = null,
                                                    tint = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = "Change Account Password",
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.textPrimary
                                                )
                                            }
                                        }
                                    } else {
                                        Text(
                                            text = if (isGoogleUser) "Managed by Google Account" else "Active session",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // GROUP 2: PREFERENCES (includes Music Language, Music Source, Theme)
                item(key = "group_preferences") {
                    StaggeredSettingsEnter(
                        delayMillis = 90,
                        durationMillis = 280,
                        slideY = 14.dp,
                        initialScale = 1f,
                        easing = EASE_SETTINGS_ENTER
                    ) {
                    SettingsSectionContainer(title = "PREFERENCES", palette = palette) {
                        // 1. Music Language Selector Accordion
                        val langChevronRotation by animateFloatAsState(
                            targetValue = if (isMusicLanguageExpanded) 180f else 0f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "lang_chevron"
                        )
                        val selectedLanguageSummary = if (prefs.selectedLanguages.isEmpty()) {
                            "All languages · Default mix"
                        } else {
                            prefs.selectedLanguages.joinToString(", ") { id ->
                                MUSIC_LANGUAGE_OPTIONS.firstOrNull { it.id == id }?.label ?: id
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isMusicLanguageExpanded = !isMusicLanguageExpanded }
                                .padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                GradientIconBadge(
                                    icon = Icons.Rounded.Translate,
                                    colors = listOf(Color(0xFF10B981), Color(0xFF0D9488))
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Music Language",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = selectedLanguageSummary,
                                        fontSize = 12.5.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (prefs.selectedLanguages.isEmpty()) {
                                        "All"
                                    } else {
                                        "${prefs.selectedLanguages.size} selected"
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = Color(0xFF94A3B8),
                                    modifier = Modifier
                                        .size(20.dp)
                                        .rotate(langChevronRotation)
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = isMusicLanguageExpanded,
                            enter = SdMotion.expandVerticalSpring(),
                            exit = SdMotion.shrinkVerticalSpring()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isDark) Color(0x401E293B) else Color(0x66F8FAFC))
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Selected languages are prioritized at the top of the Music Player.",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textMuted,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (prefs.selectedLanguages.isNotEmpty()) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Reset All",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable(onClick = onResetLanguages)
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MUSIC_LANGUAGE_OPTIONS.forEach { option ->
                                        val selected = option.id in prefs.selectedLanguages
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (selected) {
                                                Color(0xFF4F46E5)
                                            } else if (isDark) {
                                                Color(0xD91E293B)
                                            } else {
                                                Color(0xD9FFFFFF)
                                            },
                                            border = if (selected) {
                                                null
                                            } else {
                                                BorderStroke(1.dp, palette.controlBorder)
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 36.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { onToggleLanguage(option.id) }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                                Text(
                                                    text = option.label,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) Color.White else palette.textPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = palette.divider)

                        // 2. Music Source Switcher
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    GradientIconBadge(
                                        icon = if (prefs.searchSource == MusicSearchSource.YOUTUBE) {
                                            Icons.Rounded.PlayCircle
                                        } else {
                                            Icons.Rounded.Album
                                        },
                                        colors = listOf(Color(0xFFF43F5E), Color(0xFFDC2626))
                                    )
                                    Text(
                                        text = "Music Source",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = palette.controlBg,
                                border = BorderStroke(1.dp, palette.controlBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val isYtMusic = prefs.searchSource == MusicSearchSource.YTMUSIC
                                    SourceSegmentButton(
                                        label = "YouTube Music",
                                        icon = Icons.Rounded.Album,
                                        selected = isYtMusic,
                                        activeContentColor = if (isDark) Color(0xFFA5B4FC) else Color(0xFF4F46E5),
                                        activeBg = palette.activeTabBg,
                                        inactiveColor = palette.textMuted,
                                        onClick = {
                                            if (!isYtMusic) onSelectSearchSource(MusicSearchSource.YTMUSIC)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    val isYoutube = prefs.searchSource == MusicSearchSource.YOUTUBE
                                    SourceSegmentButton(
                                        label = "YouTube",
                                        icon = Icons.Rounded.PlayCircle,
                                        selected = isYoutube,
                                        activeContentColor = if (isDark) Color(0xFFFB7185) else Color(0xFFE11D48),
                                        activeBg = palette.activeTabBg,
                                        inactiveColor = palette.textMuted,
                                        onClick = {
                                            if (!isYoutube) onSelectSearchSource(MusicSearchSource.YOUTUBE)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = palette.divider)

                        // 2. Theme Toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { handleToggleTheme() }
                                .padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                GradientIconBadge(
                                    icon = if (isDark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                                    colors = listOf(Color(0xFF3B82F6), Color(0xFF4F46E5))
                                )
                                Text(
                                    text = "Theme",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = if (isDark) "Dark" else "Light",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textSecondary
                                )
                                ThemePillSwitch(
                                    checked = isDark,
                                    isDarkPalette = isDark,
                                    onToggle = { handleToggleTheme() }
                                )
                            }
                        }
                    }
                    }
                }

                // GROUP 3: APP & DEVELOPER (calcmax-settings-stagger-3: 130ms delay)
                item(key = "group_app_developer") {
                    StaggeredSettingsEnter(
                        delayMillis = 130,
                        durationMillis = 280,
                        slideY = 14.dp,
                        initialScale = 1f,
                        easing = EASE_SETTINGS_ENTER
                    ) {
                    SettingsSectionContainer(title = "APP & DEVELOPER", palette = palette) {
                        // App Version (7-tap unlock)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { handleAppVersionTap() }
                                .padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                GradientIconBadge(
                                    icon = Icons.Rounded.Info,
                                    colors = listOf(Color(0xFF475569), Color(0xFF1E293B))
                                )
                                Text(
                                    text = "App Version",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = appVersion,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textSecondary
                            )
                        }

                        HorizontalDivider(color = palette.divider)

                        // Check for Updates (Cloudflare version.json)
                        val isCheckingUpdates = updateState.status is AppUpdateStatus.Checking
                        val updateSubtitle = when (val st = updateState.status) {
                            is AppUpdateStatus.Checking -> stringResource(R.string.update_checking)
                            is AppUpdateStatus.UpToDate -> stringResource(R.string.update_up_to_date)
                            is AppUpdateStatus.Available -> "v${st.manifest.versionName} available"
                            is AppUpdateStatus.ReadyToRestart -> "Restart to finish applying v${st.manifest.versionName}"
                            is AppUpdateStatus.Error -> st.message
                            AppUpdateStatus.Idle -> "Check Cloudflare for latest version"
                        }
                        val updateTrailingLabel = when (updateState.status) {
                            is AppUpdateStatus.Available -> "Update"
                            is AppUpdateStatus.ReadyToRestart -> "Restart"
                            is AppUpdateStatus.UpToDate -> "Check"
                            is AppUpdateStatus.Error -> "Retry"
                            AppUpdateStatus.Idle -> "Check"
                            AppUpdateStatus.Checking -> ""
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable(enabled = !isCheckingUpdates, onClick = onCheckForUpdates)
                                .testTag("settings_check_updates_row")
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                GradientIconBadge(
                                    icon = if (updateState.status is AppUpdateStatus.ReadyToRestart) {
                                        Icons.Rounded.RestartAlt
                                    } else {
                                        Icons.Rounded.SystemUpdate
                                    },
                                    colors = listOf(Color(0xFF06B6D4), Color(0xFF2563EB))
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.update_check_title),
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = updateSubtitle,
                                        fontSize = 12.5.sp,
                                        color = when (updateState.status) {
                                            is AppUpdateStatus.Available,
                                            is AppUpdateStatus.ReadyToRestart -> if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
                                            else -> palette.textMuted
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (isCheckingUpdates) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    text = updateTrailingLabel,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
                                )
                            }
                        }

                        // Developer Mode Entry (7-tap unlock)
                        AnimatedVisibility(
                            visible = isDeveloperMode,
                            enter = SdMotion.expandVerticalSpring(),
                            exit = SdMotion.shrinkVerticalSpring()
                        ) {
                            Column {
                                HorizontalDivider(color = palette.divider)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showAdvancedDialog = true }
                                        .padding(horizontal = 16.dp, vertical = 15.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        GradientIconBadge(
                                            icon = Icons.Rounded.Code,
                                            colors = listOf(Color(0xFF8B5CF6), Color(0xFF4F46E5))
                                        )
                                        Text(
                                            text = "Advanced Options",
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = Color(0xFF94A3B8),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                    }
                }

                // GROUP 4: ABOUT (calcmax-settings-stagger-4: 170ms delay)
                item(key = "group_about") {
                    StaggeredSettingsEnter(
                        delayMillis = 170,
                        durationMillis = 280,
                        slideY = 14.dp,
                        initialScale = 1f,
                        easing = EASE_SETTINGS_ENTER
                    ) {
                    SettingsSectionContainer(title = "ABOUT", palette = palette) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "ABOUT THE DEVELOPER",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.4.sp,
                                color = palette.textPrimary,
                                textAlign = TextAlign.Center
                            )

                            Box(
                                modifier = Modifier
                                    .size(128.dp)
                                    .shadow(8.dp, CircleShape)
                                    .clip(CircleShape)
                                    .background(if (isDark) Color(0xFF0F172A) else Color(0xFFF8FAFC))
                                    .border(
                                        4.dp,
                                        if (isDark) Color(0xFF1E293B) else Color(0xFFF1F5F9),
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                val developerImageRequest = remember(context) {
                                    ImageRequest.Builder(context)
                                        .data(DEVELOPER_LOGO_URL)
                                        .allowRgb565(false)
                                        .precision(Precision.EXACT)
                                        .size(512)
                                        .crossfade(160)
                                        .build()
                                }
                                AsyncImage(
                                    model = developerImageRequest,
                                    contentDescription = "Sudip Debnath",
                                    contentScale = ContentScale.Crop,
                                    alignment = Alignment.Center,
                                    filterQuality = FilterQuality.High,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Text(
                                text = buildAnnotatedString {
                                    withStyle(SpanStyle(color = palette.textSecondary)) {
                                        append("Crafted by ")
                                    }
                                    withStyle(
                                        SpanStyle(
                                            color = if (isDark) Color.White else Color(0xFF1E293B),
                                            fontWeight = FontWeight.Bold
                                        )
                                    ) {
                                        append("Sudip Debnath")
                                    }
                                },
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = buildAnnotatedString {
                                    withStyle(SpanStyle(color = palette.textMuted, fontWeight = FontWeight.Medium)) {
                                        append("Music Player ")
                                    }
                                    withStyle(
                                        SpanStyle(
                                            color = if (isDark) Color(0xFFE2E8F0) else Color(0xFF334155),
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    ) {
                                        append(appVersion)
                                    }
                                },
                                fontSize = 12.5.sp,
                                textAlign = TextAlign.Center
                            )

                            HorizontalDivider(
                                color = palette.expandedBorder,
                                modifier = Modifier.padding(top = 6.dp)
                            )

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AboutActionRow(
                                    title = "Follow on Instagram",
                                    subtitle = null,
                                    isLinkStyle = true,
                                    icon = Icons.Rounded.PhotoCamera,
                                    iconGradient = listOf(
                                        Color(0xFFF59E0B),
                                        Color(0xFFEC4899),
                                        Color(0xFF9333EA)
                                    ),
                                    trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                                    palette = palette,
                                    onClick = { openExternalUrl("https://www.instagram.com/sudipdebnath416") }
                                )
                                AboutActionRow(
                                    title = "Connect on Facebook",
                                    subtitle = null,
                                    isLinkStyle = true,
                                    icon = Icons.Rounded.Public,
                                    iconGradient = listOf(Color(0xFF1877F2), Color(0xFF1877F2)),
                                    trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                                    palette = palette,
                                    onClick = { openExternalUrl("https://www.facebook.com/") }
                                )
                                AboutActionRow(
                                    title = "Feedback",
                                    subtitle = "sudipdebnathgff1@gmail.com",
                                    isLinkStyle = false,
                                    icon = Icons.Rounded.Email,
                                    iconGradient = listOf(Color(0xFF4F46E5), Color(0xFF2563EB)),
                                    trailingIcon = Icons.Rounded.ChevronRight,
                                    palette = palette,
                                    onClick = {
                                        openExternalUrl("mailto:sudipdebnathgff1@gmail.com?subject=Music%20App%20Feedback")
                                    }
                                )
                            }
                        }
                    }
                    }
                }
            }
            }
        }
    }

    // Sign Out Confirmation Dialog
    if (showSignOutConfirm) {
        Dialog(
            onDismissRequest = { showSignOutConfirm = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = palette.dialogBg,
                border = BorderStroke(1.dp, palette.cardBorder),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x26F43F5E)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                tint = if (isDark) Color(0xFFFB7185) else Color(0xFFE11D48),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sign Out?",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = palette.textPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Only this device session will be signed out. Your preferences stay saved locally.",
                                fontSize = 13.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isDark) Color(0xFF1E293B) else Color(0xFFF1F5F9),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showSignOutConfirm = false }
                        ) {
                            Text(
                                text = "Cancel",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFE11D48),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    showSignOutConfirm = false
                                    onSignOut()
                                }
                        ) {
                            Text(
                                text = "Sign Out",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Advanced Developer Options Dialog
    if (showAdvancedDialog) {
        Dialog(
            onDismissRequest = { showAdvancedDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = palette.dialogBg,
                border = BorderStroke(1.dp, palette.cardBorder),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GradientIconBadge(
                                icon = Icons.Rounded.Code,
                                colors = listOf(Color(0xFF8B5CF6), Color(0xFF4F46E5)),
                                boxSize = 40.dp,
                                iconSize = 20.dp
                            )
                            Text(
                                text = "Advanced Options",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = palette.textPrimary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isDark) Color(0xFF1E293B) else Color(0xFFF1F5F9))
                                .clickable { showAdvancedDialog = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close",
                                tint = palette.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isDark) Color(0xBF1E293B) else Color(0xE6F8FAFC),
                        border = BorderStroke(1.dp, palette.controlBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                showAdvancedDialog = false
                                onRefreshFeed()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Refresh Discovery Cache",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isDark) Color(0x804C0519) else Color(0xFFFFF1F2),
                        border = BorderStroke(
                            1.dp,
                            if (isDark) Color(0xB39F1239) else Color(0xFFFECDD3)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                showAdvancedDialog = false
                                isDeveloperMode = false
                                onNotify("Developer Mode hidden")
                            }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Disable Developer Mode",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isDark) Color(0xFFFDA4AF) else Color(0xFFE11D48)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StaggeredSettingsEnter(
    delayMillis: Int,
    durationMillis: Int,
    slideY: Dp,
    initialScale: Float,
    easing: CubicBezierEasing,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }
    var hasAnimated by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (reducedMotion || hasAnimated) 1f else 0f) }
    val slidePx = with(LocalDensity.current) { slideY.toPx() }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion || hasAnimated) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        if (delayMillis > 0) {
            delay(delayMillis.toLong())
        }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = durationMillis, easing = easing)
        )
        hasAnimated = true
    }

    val p = progress.value
    val scale = initialScale + (1f - initialScale) * p

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                if (p < 1f) {
                    alpha = p
                    translationY = slidePx * (1f - p)
                    scaleX = scale
                    scaleY = scale
                }
            }
    ) {
        content()
    }
}

@Composable
private fun SettingsSectionContainer(
    title: String,
    palette: SettingsPalette,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.8.sp,
            color = palette.sectionTitle,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.cardBg,
            border = BorderStroke(1.dp, palette.cardBorder),
            shadowElevation = if (palette.isDark) 0.dp else 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }
    }
}

@Composable
private fun GradientIconBadge(
    icon: ImageVector,
    colors: List<Color>,
    boxSize: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    cornerRadius: Dp = 12.dp
) {
    Box(
        modifier = Modifier
            .size(boxSize)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.linearGradient(colors)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun SourceSegmentButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    activeContentColor: Color,
    activeBg: Color,
    inactiveColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) activeBg else Color.Transparent,
        animationSpec = tween(220, easing = SdMotion.StandardEasing),
        label = "segment_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) activeContentColor else inactiveColor,
        animationSpec = tween(220, easing = SdMotion.StandardEasing),
        label = "segment_fg"
    )
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        shadowElevation = if (selected) 1.dp else 0.dp,
        modifier = modifier
            .heightIn(min = 34.dp)
            .springTouchScale(pressedScale = 0.96f)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ThemePillSwitch(
    checked: Boolean,
    isDarkPalette: Boolean,
    onToggle: () -> Unit
) {
    val trackColor by animateColorAsState(
        targetValue = when {
            checked -> Color(0xFF2563EB)
            isDarkPalette -> Color(0xFF334155)
            else -> Color(0xFFCBD5E1)
        },
        label = "theme_switch_track"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "theme_switch_thumb"
    )
    Box(
        modifier = Modifier
            .width(48.dp)
            .height(28.dp)
            .clip(CircleShape)
            .background(trackColor)
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffset.roundToPx(), 0) }
                .size(24.dp)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

@Composable
private fun AboutActionRow(
    title: String,
    subtitle: String?,
    isLinkStyle: Boolean,
    icon: ImageVector,
    iconGradient: List<Color>,
    trailingIcon: ImageVector,
    palette: SettingsPalette,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (palette.isDark) Color(0xBF1E293B) else Color(0xE6F8FAFC),
        border = BorderStroke(1.dp, palette.controlBorder),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                GradientIconBadge(
                    icon = icon,
                    colors = iconGradient,
                    boxSize = 36.dp,
                    iconSize = 18.dp,
                    cornerRadius = 8.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isLinkStyle) {
                            if (palette.isDark) Color(0xFF38BDF8) else Color(0xFF2563EB)
                        } else {
                            palette.textPrimary
                        },
                        textDecoration = if (isLinkStyle) TextDecoration.Underline else TextDecoration.None,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            fontSize = 12.5.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = Color(0xFF94A3B8),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
