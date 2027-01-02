package com.sdmusic.app.ui.screens

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.annotation.OptIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.sdmusic.app.R
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.sdmusic.app.player.SdMusicPlaybackService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.ArtistMetadataCard
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.TrackMetadataCard
import com.sdmusic.app.ui.components.resolvePreferredTrackArtworkUrl
import com.sdmusic.app.ui.components.upgradeArtworkUrl
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.motion.SdResponsiveModalSheet
import com.sdmusic.app.ui.theme.BlurredAlbumBackdrop
import com.sdmusic.app.ui.theme.GLASS_FROSTED_ALPHA_DARK
import com.sdmusic.app.ui.theme.GLASS_SPECULAR_STRENGTH_DARK
import com.sdmusic.app.ui.theme.GlassContrastIcon
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.rememberGlassTextShadow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.max

private enum class NowPlayingMode {
    PLAYER,
    LYRICS,
    QUEUE,
    ARTISTS,
    INFO
}

private val ACTIVE_PASTEL_PILL = Color(0xFFEDE1DE)
private val ACTIVE_PASTEL_ICON = Color(0xFF1A1615)

internal data class OutputDeviceDisplay(
    val name: String,
    val isBluetooth: Boolean,
    val activeOptionKey: String
)

internal enum class AudioOutputOptionKind {
    PHONE_SPEAKER,
    BLUETOOTH,
    WIRED_HEADSET
}

internal data class AudioOutputOption(
    val key: String,
    val deviceId: Int?,
    val label: String,
    val subtitle: String,
    val kind: AudioOutputOptionKind,
    val deviceInfo: AudioDeviceInfo?
)

internal var audioDeviceNameExtractor: (AudioDeviceInfo) -> String? = { info ->
    info.productName?.toString()
}

internal fun bluetoothOutputPriority(type: Int): Int = when {
    type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 0
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET -> 1
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_SPEAKER -> 2
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && type == AudioDeviceInfo.TYPE_BLE_BROADCAST -> 3
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID -> 4
    type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 5
    else -> Int.MAX_VALUE
}

internal fun isWiredAudioOutputType(type: Int): Boolean = when {
    type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
        type == AudioDeviceInfo.TYPE_USB_DEVICE ||
        type == AudioDeviceInfo.TYPE_USB_HEADSET ||
        type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
        type == AudioDeviceInfo.TYPE_LINE_DIGITAL -> true
    else -> false
}

internal fun isBleBluetoothOutputType(type: Int): Boolean =
    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)) ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && type == AudioDeviceInfo.TYPE_BLE_BROADCAST)

internal fun extractCleanDeviceName(info: AudioDeviceInfo): String? =
    audioDeviceNameExtractor(info)
        ?.trim()
        ?.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }

internal fun resolveConnectedBluetoothAudioName(devices: Array<out AudioDeviceInfo>): String? {
    val btDevices = devices
        .filter { bluetoothOutputPriority(it.type) != Int.MAX_VALUE }
        .sortedBy { bluetoothOutputPriority(it.type) }
    if (btDevices.isEmpty()) return null
    val named = btDevices.firstNotNullOfOrNull(::extractCleanDeviceName)
    return named ?: "Bluetooth Audio"
}

internal fun buildAudioOutputOptions(
    context: Context,
    devices: Array<out AudioDeviceInfo>
): List<AudioOutputOption> {
    val phoneName = resolveInstalledPhoneName(context)
    val btOptions = devices
        .filter { bluetoothOutputPriority(it.type) != Int.MAX_VALUE }
        .sortedBy { bluetoothOutputPriority(it.type) }
        .distinctBy { info ->
            extractCleanDeviceName(info)?.lowercase() ?: "bt_type_${info.type}_${info.id}"
        }
        .map { info ->
            val name = extractCleanDeviceName(info) ?: "Bluetooth Audio"
            val subtitle = if (isBleBluetoothOutputType(info.type)) "Bluetooth LE audio" else "Bluetooth audio"
            AudioOutputOption(
                key = "bt_${info.type}_${info.id}",
                deviceId = info.id,
                label = name,
                subtitle = subtitle,
                kind = AudioOutputOptionKind.BLUETOOTH,
                deviceInfo = info
            )
        }

    val wiredOptions = devices
        .filter { isWiredAudioOutputType(it.type) }
        .distinctBy { info ->
            extractCleanDeviceName(info)?.lowercase() ?: "wired_${info.type}"
        }
        .map { info ->
            val name = extractCleanDeviceName(info) ?: "Wired headphones"
            AudioOutputOption(
                key = "wired_${info.type}_${info.id}",
                deviceId = info.id,
                label = name,
                subtitle = "Wired audio",
                kind = AudioOutputOptionKind.WIRED_HEADSET,
                deviceInfo = info
            )
        }

    val speakerInfo = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    val phoneOption = AudioOutputOption(
        key = "phone_speaker",
        deviceId = speakerInfo?.id,
        label = phoneName,
        subtitle = "Phone speaker",
        kind = AudioOutputOptionKind.PHONE_SPEAKER,
        deviceInfo = speakerInfo
    )

    return btOptions + wiredOptions + phoneOption
}

internal fun resolveActiveOutputDevice(
    context: Context,
    preferredDeviceId: Int? = null,
    preferredOptionKey: String? = null
): OutputDeviceDisplay {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val devices = runCatching {
        audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
    }.getOrDefault(emptyArray())
    val options = buildAudioOutputOptions(context, devices)

    if (preferredOptionKey != null) {
        val matchedByKey = options.firstOrNull { it.key == preferredOptionKey }
        if (matchedByKey != null) {
            return OutputDeviceDisplay(
                name = matchedByKey.label,
                isBluetooth = matchedByKey.kind == AudioOutputOptionKind.BLUETOOTH,
                activeOptionKey = matchedByKey.key
            )
        }
    }

    if (preferredDeviceId != null) {
        val matched = options.firstOrNull { it.deviceId == preferredDeviceId }
        if (matched != null) {
            return OutputDeviceDisplay(
                name = matched.label,
                isBluetooth = matched.kind == AudioOutputOptionKind.BLUETOOTH,
                activeOptionKey = matched.key
            )
        }
    }

    val firstBt = options.firstOrNull { it.kind == AudioOutputOptionKind.BLUETOOTH }
    if (firstBt != null) {
        return OutputDeviceDisplay(
            name = firstBt.label,
            isBluetooth = true,
            activeOptionKey = firstBt.key
        )
    }
    return OutputDeviceDisplay(
        name = resolveInstalledPhoneName(context),
        isBluetooth = false,
        activeOptionKey = "phone_speaker"
    )
}

internal fun resolveInstalledPhoneName(context: Context): String {
    val resolver = context.contentResolver
    val candidates = listOfNotNull(
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME)
            } else {
                null
            }
        }.getOrNull(),
        runCatching { Settings.Global.getString(resolver, "device_name") }.getOrNull(),
        runCatching { Settings.System.getString(resolver, "market_name") }.getOrNull(),
        runCatching { Settings.Secure.getString(resolver, "bluetooth_name") }.getOrNull()
    ).map { it.trim() }.filter { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }

    val preferredSettingName = candidates.firstOrNull()
    if (!preferredSettingName.isNullOrBlank()) {
        return preferredSettingName
    }

    val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
    val model = Build.MODEL?.trim().orEmpty()
    return when {
        model.isEmpty() -> manufacturer.ifEmpty { "Android Device" }
        manufacturer.isEmpty() -> model
        model.startsWith(manufacturer, ignoreCase = true) -> model
        else -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
    }
}

private fun formatAppleClock(seconds: Double): String {
    val total = max(0L, seconds.toLong())
    val mins = total / 60L
    val secs = total % 60L
    return "%02d:%02d".format(mins, secs)
}

@Composable
fun NowPlayingScreen(
    playerState: MusicPlayerUiState,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    prefs: MusicUserPreferences,
    isLiked: Boolean,
    excludedVideoIds: Set<String> = emptySet(),
    onToggleLike: (QueueTrack) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onOpenAddToPlaylist: (QueueTrack) -> Unit,
    onBack: () -> Unit,
    onSeek: (Double) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleEndlessQueue: (Boolean) -> Unit,
    onSetVolume: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit = {},
    onToggleMute: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onRetry: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onDismissError: () -> Unit = {},
    onRetryLyrics: () -> Unit = {},
    onRetryMetadata: () -> Unit = {},
    onAdjustLyricsOffset: (Long) -> Unit = {},
    onResetLyricsOffset: () -> Unit = {},
    onPlayQueueIndex: (Int) -> Unit,
    onPlayMetadataTrack: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onQueueMetadataTrack: (MusicSearchItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit,
    onOpenListenTogether: () -> Unit = {},
    onCyclePlaybackOrderMode: () -> Unit = {},
    onOpenSourcePlaylist: () -> Unit = {},
    isDockedSidePane: Boolean = false,
    isListenTogetherOpen: Boolean = false
) {
    val track = playerState.activeTrack ?: return
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val heroArtworkUrl = resolvePreferredTrackArtworkUrl(track.thumbnail, playerState.songDetails?.thumbnail)
    val displayTitle = playerState.songDetails?.title ?: track.title
    val displayArtist = playerState.songDetails?.artists?.displayNames(track.artist) ?: track.artist

    var activeModeName by rememberSaveable { mutableStateOf(NowPlayingMode.PLAYER.name) }
    val activeMode = remember(activeModeName) {
        NowPlayingMode.entries.firstOrNull { it.name == activeModeName } ?: NowPlayingMode.PLAYER
    }
    var isFullscreenLyrics by rememberSaveable { mutableStateOf(false) }
    var showLyricsOffsetBar by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(activeMode) {
        if (activeMode != NowPlayingMode.LYRICS) {
            isFullscreenLyrics = false
            showLyricsOffsetBar = false
        }
    }

    val preferredOutputDeviceId by SdMusicPlaybackService.preferredAudioDeviceIdFlow.collectAsStateWithLifecycle()
    val preferredOutputKey by SdMusicPlaybackService.preferredAudioOutputKeyFlow.collectAsStateWithLifecycle()
    var showAudioOutputSheet by remember { mutableStateOf(false) }
    var audioOutputOptions by remember(context) {
        mutableStateOf(
            run {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val devs = runCatching { am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty() }
                    .getOrDefault(emptyArray())
                buildAudioOutputOptions(context, devs)
            }
        )
    }
    var outputDevice by remember(context, preferredOutputDeviceId, preferredOutputKey) {
        mutableStateOf(resolveActiveOutputDevice(context, preferredOutputDeviceId, preferredOutputKey))
    }
    DisposableEffect(context, lifecycleOwner, preferredOutputDeviceId, preferredOutputKey) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        fun refreshOutputs(removedDevices: Array<out AudioDeviceInfo>? = null) {
            val devs = runCatching { am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty() }
                .getOrDefault(emptyArray())
            val updatedOptions = buildAudioOutputOptions(context, devs)
            val currentPinnedKey = SdMusicPlaybackService.preferredAudioOutputKeyFlow.value
            val currentPinnedId = SdMusicPlaybackService.preferredAudioDeviceIdFlow.value
            if (removedDevices != null && (currentPinnedKey != null || currentPinnedId != null)) {
                val removedBt = removedDevices.any { bluetoothOutputPriority(it.type) != Int.MAX_VALUE }
                val noBluetoothLeft = updatedOptions.none { it.kind == AudioOutputOptionKind.BLUETOOTH }
                val pinnedKeyMissing = currentPinnedKey != null &&
                    currentPinnedKey != "phone_speaker" &&
                    updatedOptions.none { it.key == currentPinnedKey }
                if (pinnedKeyMissing || (currentPinnedKey == "phone_speaker" && removedBt && noBluetoothLeft)) {
                    SdMusicPlaybackService.setPreferredAudioOutputDevice(null, null)
                }
            }
            audioOutputOptions = updatedOptions
            outputDevice = resolveActiveOutputDevice(
                context = context,
                preferredDeviceId = SdMusicPlaybackService.preferredAudioDeviceIdFlow.value,
                preferredOptionKey = SdMusicPlaybackService.preferredAudioOutputKeyFlow.value
            )
        }
        refreshOutputs()
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                refreshOutputs()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                refreshOutputs(removedDevices)
            }
        }
        runCatching { am?.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper())) }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshOutputs()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            runCatching { am?.unregisterAudioDeviceCallback(callback) }
        }
    }

    val shareLyrics: () -> Unit = {
        val lyrics = playerState.lyricsData
        val body = when {
            lyrics != null && lyrics.lines.isNotEmpty() -> lyrics.lines.joinToString("\n") { it.text }
            lyrics != null && lyrics.plainLyrics.isNotBlank() -> lyrics.plainLyrics
            else -> {
                val shareLink = "https://music.youtube.com/watch?v=${track.videoId}"
                "$displayTitle — $displayArtist\n$shareLink"
            }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "$displayTitle - Lyrics")
            putExtra(Intent.EXTRA_TEXT, "$displayTitle — $displayArtist\n\n$body")
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "Share lyrics")) }
    }

    val showAnimatedLyricsBg = prefs.animatedLyricsBackground &&
        activeMode == NowPlayingMode.LYRICS &&
        playerState.isPlaying

    // Animated warm album-art backdrop + drifting motion strictly on the Lyrics page when enabled
    val ambientScale: Float
    val ambientDriftX: Float
    val ambientDriftY: Float
    val ambientRotation: Float
    if (showAnimatedLyricsBg) {
        val ambientTransition = rememberInfiniteTransition(label = "np_ambient")
        ambientScale = ambientTransition.animateFloat(
            initialValue = 1.20f,
            targetValue = 1.30f,
            animationSpec = infiniteRepeatable(
                animation = tween(8_500, easing = FastOutSlowInEasing),
                repeatMode = AnimRepeatMode.Reverse
            ),
            label = "ambient_scale"
        ).value
        ambientDriftX = ambientTransition.animateFloat(
            initialValue = -18f,
            targetValue = 18f,
            animationSpec = infiniteRepeatable(
                animation = tween(11_000, easing = FastOutSlowInEasing),
                repeatMode = AnimRepeatMode.Reverse
            ),
            label = "ambient_drift_x"
        ).value
        ambientDriftY = ambientTransition.animateFloat(
            initialValue = -14f,
            targetValue = 14f,
            animationSpec = infiniteRepeatable(
                animation = tween(9_500, easing = FastOutSlowInEasing),
                repeatMode = AnimRepeatMode.Reverse
            ),
            label = "ambient_drift_y"
        ).value
        ambientRotation = ambientTransition.animateFloat(
            initialValue = -2.0f,
            targetValue = 2.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(13_000, easing = FastOutSlowInEasing),
                repeatMode = AnimRepeatMode.Reverse
            ),
            label = "ambient_rotation"
        ).value
    } else {
        ambientScale = 1.06f
        ambientDriftX = 0f
        ambientDriftY = 0f
        ambientRotation = 0f
    }
    val beatPulse = if (prefs.pulseToTheBeat && playerState.isPlaying) {
        val beatTransition = rememberInfiniteTransition(label = "np_beat")
        beatTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.035f,
            animationSpec = infiniteRepeatable(
                animation = tween(520, easing = FastOutSlowInEasing),
                repeatMode = AnimRepeatMode.Reverse
            ),
            label = "beat_pulse"
        ).value
    } else {
        1.0f
    }

    val activeBitrateKbps = remember(playerState.streamData, playerState.selectedStreamIdx, playerState.streamLoading) {
        val bps = playerState.streamData?.streams?.getOrNull(playerState.selectedStreamIdx)?.bitrate ?: 0
        when {
            bps > 0 -> (bps / 1000).coerceAtLeast(32)
            playerState.streamLoading -> null
            else -> prefs.preferredAudioQuality
        }
    }
    val sampleKhz = remember(playerState.sampleRateHz) {
        (playerState.sampleRateHz / 1000).coerceAtLeast(44)
    }
    val activeQualityLabel = remember(activeBitrateKbps, sampleKhz) {
        when {
            activeBitrateKbps == null -> "-- kbps · $sampleKhz kHz"
            activeBitrateKbps >= 250 -> "HQ · $activeBitrateKbps kbps · $sampleKhz kHz"
            else -> "$activeBitrateKbps kbps · $sampleKhz kHz"
        }
    }

    val currentTrackSearchItem = remember(track, playerState.songDetails) {
        MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = track.videoId,
            title = displayTitle,
            subtitle = displayArtist,
            artists = playerState.songDetails?.artists?.takeIf { it.isNotEmpty() } ?: track.artists,
            album = playerState.songDetails?.album ?: track.album,
            duration = track.duration,
            thumbnail = heroArtworkUrl
        )
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissOffsetPx = remember { Animatable(0f) }
    var screenHeightPx by remember { mutableFloatStateOf(2000f) }
    var isSwipeDismissed by remember { mutableStateOf(false) }
    val dismissThresholdPx = with(density) { 108.dp.toPx() }
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                isSwipeDismissed = false
                scope.launch { dismissOffsetPx.snapTo(0f) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val swipeDownModifier = Modifier.pointerInput(Unit) {
        val velocityTracker = VelocityTracker()
        var lastDy = 0f
        detectVerticalDragGestures(
            onDragStart = {
                lastDy = 0f
                velocityTracker.resetTracking()
            },
            onVerticalDrag = { change, dragAmount ->
                if (isSwipeDismissed) return@detectVerticalDragGestures
                lastDy = dragAmount
                velocityTracker.addPosition(change.uptimeMillis, change.position)
                val next = (dismissOffsetPx.value + dragAmount).coerceAtLeast(0f)
                scope.launch { dismissOffsetPx.snapTo(next) }
            },
            onDragEnd = {
                if (isSwipeDismissed) return@detectVerticalDragGestures
                val velocityY = velocityTracker.calculateVelocity().y
                val shouldDismiss = dismissOffsetPx.value > dismissThresholdPx ||
                    (velocityY > 900f && dismissOffsetPx.value > 24f) ||
                    (lastDy > 16f && dismissOffsetPx.value > 36f)
                if (shouldDismiss) {
                    isSwipeDismissed = true
                    onBack()
                } else {
                    scope.launch {
                        dismissOffsetPx.animateTo(
                            targetValue = 0f,
                            initialVelocity = velocityY.coerceAtMost(0f),
                            animationSpec = spring(
                                dampingRatio = 0.84f,
                                stiffness = 440f
                            )
                        )
                    }
                }
            },
            onDragCancel = {
                if (isSwipeDismissed) return@detectVerticalDragGestures
                scope.launch {
                    dismissOffsetPx.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.84f,
                            stiffness = 440f
                        )
                    )
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { if (it.height > 0) screenHeightPx = it.height.toFloat() }
            .graphicsLayer {
                val dy = dismissOffsetPx.value.coerceAtLeast(0f)
                translationY = dy
                if (dy > 0.5f) {
                    val progress = (dy / screenHeightPx).coerceIn(0f, 1f)
                    val scale = 1f - (0.065f * progress)
                    scaleX = scale
                    scaleY = scale
                    alpha = (1f - (0.20f * progress)).coerceIn(0.80f, 1f)
                    val cornerPx = with(density) { (32.dp * (progress * 3.5f).coerceAtMost(1f)).toPx() }
                    shape = RoundedCornerShape(topStart = cornerPx, topEnd = cornerPx)
                    clip = true
                } else {
                    scaleX = 1f
                    scaleY = 1f
                    alpha = 1f
                    shape = RectangleShape
                    clip = false
                }
            }
            .background(Color(0xFF141318))
            .testTag("now_playing_root")
    ) {
        // Full-screen blurred album art background (replaces solid dark background)
        BlurredAlbumBackdrop(
            artworkUrl = heroArtworkUrl,
            blurRadius = 56.dp,
            scrimAlphaMultiplier = 0.32f,
            useAmbientHalo = false,
            forceImmersiveDark = true,
            transitionKey = track.videoId,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = ambientScale * beatPulse
                    scaleX = s
                    scaleY = s
                    translationX = ambientDriftX
                    translationY = ambientDriftY
                    rotationZ = ambientRotation
                }
        )

        // Balanced dark overlay so blurred album tones stay rich while white text & controls pop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.Black.copy(alpha = 0.14f),
                        0.48f to Color.Black.copy(alpha = 0.24f),
                        1.00f to Color.Black.copy(alpha = 0.42f)
                    )
                )
        )

        AnimatedVisibility(
            visible = showAnimatedLyricsBg,
            enter = fadeIn(animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)),
            exit = fadeOut(animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize()
        ) {
            AnimatedLyricsBackdrop(
                trackId = track.videoId,
                isLyricsMode = true,
                isPlaying = playerState.isPlaying,
                artworkUrl = heroArtworkUrl,
                modifier = Modifier.fillMaxSize()
            )
        }

        val activeStyle = prefs.nowPlayingStyle

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        if (isDockedSidePane) WindowInsetsSides.End else WindowInsetsSides.Horizontal
                    )
                )
                .statusBarsPadding()
                .testTag("now_playing_style_${activeStyle.value}"),
            contentAlignment = Alignment.TopCenter
        ) {
            val containerWidth = maxWidth
            val containerHeight = maxHeight
            val responsive = remember(containerWidth, containerHeight) {
                calculateResponsiveSpec(containerWidth, containerHeight)
            }
            val isLandscapeSplit = !isDockedSidePane && responsive.isLandscape && (responsive.isShortScreen || responsive.isExpanded)
            val isCompactDocked = isDockedSidePane && containerHeight < 520.dp
            val compactDeck = isCompactDocked || responsive.isShortScreen || responsive.isNarrow
            val deckHPad = when {
                isDockedSidePane -> (containerWidth * 0.028f).coerceAtLeast(6.dp)
                isLandscapeSplit -> 6.dp
                responsive.isNarrow -> 14.dp
                compactDeck -> 18.dp
                else -> 22.dp
            }
            val deckGap = when {
                isCompactDocked -> (containerHeight * 0.002f).coerceAtLeast(0.dp)
                isLandscapeSplit -> 4.dp
                compactDeck -> 8.dp
                else -> 12.dp
            }
            val dockedArtSize = minOf(containerWidth * 0.145f, containerHeight * 0.11f).coerceAtLeast(36.dp)
            val transportSideBtn = if (isCompactDocked || compactDeck) 48.dp else 56.dp
            val transportSideIcon = when {
                isCompactDocked -> minOf(containerWidth * 0.105f, containerHeight * 0.082f)
                isLandscapeSplit -> 30.dp
                compactDeck -> 34.dp
                else -> 40.dp
            }
            val playBtnSize = when {
                isCompactDocked -> minOf(containerWidth * 0.185f, containerHeight * 0.138f).coerceAtLeast(48.dp)
                isLandscapeSplit -> 56.dp
                compactDeck -> 60.dp
                else -> 68.dp
            }
            val playIconSize = when {
                isCompactDocked -> minOf(containerWidth * 0.135f, containerHeight * 0.105f)
                isLandscapeSplit -> 42.dp
                compactDeck -> 46.dp
                else -> 54.dp
            }

            val openAudioOutputSheet: () -> Unit = {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val devs = runCatching { am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty() }
                    .getOrDefault(emptyArray())
                audioOutputOptions = buildAudioOutputOptions(context, devs)
                outputDevice = resolveActiveOutputDevice(
                    context = context,
                    preferredDeviceId = preferredOutputDeviceId,
                    preferredOptionKey = preferredOutputKey
                )
                showAudioOutputSheet = true
            }

            val centerStageContent: @Composable (Modifier) -> Unit = { stageModifier ->
                Box(modifier = stageModifier) {
                    AnimatedContent(
                        targetState = activeMode,
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
                        label = "now_playing_center_mode",
                        modifier = Modifier.fillMaxSize()
                    ) { mode ->
                        when (mode) {
                            NowPlayingMode.PLAYER -> {
                                if (activeStyle == NowPlayingStyle.APPLE_MUSIC) {
                                    ApplePlayerCoverStage(
                                        trackId = track.videoId,
                                        transitionDirection = playerState.trackTransitionDirection,
                                        artworkUrl = heroArtworkUrl,
                                        title = displayTitle,
                                        artist = displayArtist,
                                        isLiked = isLiked,
                                        beatScale = beatPulse,
                                        isMediaTypeVideo = playerState.isMediaTypeVideo,
                                        videoPlaybackError = playerState.videoPlaybackError,
                                        isLandscapeSplit = isLandscapeSplit,
                                        onNext = onNext,
                                        onPrevious = onPrevious,
                                        onAddToPlaylist = { onOpenAddToPlaylist(track) },
                                        onToggleLike = { onToggleLike(track) },
                                        onMoreClick = { onOpenTrackMenu(track) },
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(swipeDownModifier)
                                    )
                                } else {
                                    StyledPlayerCoverStage(
                                        style = activeStyle,
                                        trackId = track.videoId,
                                        transitionDirection = playerState.trackTransitionDirection,
                                        artworkUrl = heroArtworkUrl,
                                        title = displayTitle,
                                        artist = displayArtist,
                                        isLiked = isLiked,
                                        beatScale = beatPulse,
                                        isMediaTypeVideo = playerState.isMediaTypeVideo,
                                        videoPlaybackError = playerState.videoPlaybackError,
                                        compactDeck = compactDeck,
                                        onNext = onNext,
                                        onPrevious = onPrevious,
                                        onAddToPlaylist = { onOpenAddToPlaylist(track) },
                                        onToggleLike = { onToggleLike(track) },
                                        onMoreClick = { onOpenTrackMenu(track) },
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(swipeDownModifier)
                                    )
                                }
                            }

                            NowPlayingMode.LYRICS -> {
                                AppleSyncedLyricsStage(
                                    playerState = playerState,
                                    progressStateFlow = progressStateFlow,
                                    lyricsStyle = prefs.lyricsStyle,
                                    isFullscreen = isFullscreenLyrics,
                                    showOffsetBar = showLyricsOffsetBar,
                                    onSeekToSec = onSeek,
                                    onRetryLyrics = onRetryLyrics,
                                    onToggleOffsetBar = { showLyricsOffsetBar = !showLyricsOffsetBar },
                                    onAdjustOffsetMs = onAdjustLyricsOffset,
                                    onResetOffset = onResetLyricsOffset,
                                    onShareLyrics = shareLyrics,
                                    onToggleFullscreen = { isFullscreenLyrics = !isFullscreenLyrics }
                                )
                            }

                            NowPlayingMode.QUEUE -> {
                                AppleUpNextQueueStage(
                                    playerState = playerState,
                                    displayTitle = displayTitle,
                                    compactMode = isCompactDocked,
                                    onOpenInfo = { activeModeName = NowPlayingMode.INFO.name },
                                    onAddToPlaylist = { onOpenAddToPlaylist(track) },
                                    onToggleShuffle = onToggleShuffle,
                                    onCycleRepeat = onCycleRepeat,
                                    onToggleEndlessQueue = onToggleEndlessQueue,
                                    onPlayQueueIndex = onPlayQueueIndex,
                                    onOpenTrackMenu = onOpenTrackMenu
                                )
                            }

                            NowPlayingMode.ARTISTS -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    if (playerState.trackMetadata == null && !playerState.metadataLoading && playerState.metadataError != null) {
                                        TextButton(onClick = onRetryMetadata) {
                                            Text("Retry artist info", color = Color.White)
                                        }
                                    }
                                    ArtistMetadataCard(
                                        metadata = playerState.trackMetadata,
                                        loading = playerState.metadataLoading,
                                        activeVideoId = track.videoId,
                                        excludedVideoIds = excludedVideoIds,
                                        onPlayTrack = onPlayMetadataTrack,
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum,
                                        glassStyle = true
                                    )
                                }
                            }

                            NowPlayingMode.INFO -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    if (playerState.trackMetadata == null && !playerState.metadataLoading && playerState.metadataError != null) {
                                        TextButton(onClick = onRetryMetadata) {
                                            Text("Retry track info", color = Color.White)
                                        }
                                    }
                                    TrackMetadataCard(
                                        metadata = playerState.trackMetadata,
                                        loading = playerState.metadataLoading,
                                        activeVideoId = track.videoId,
                                        isPlaying = playerState.isPlaying,
                                        excludedVideoIds = excludedVideoIds,
                                        streamQualityLabel = activeQualityLabel,
                                        onPlayTrack = onPlayMetadataTrack,
                                        onQueueTrack = onQueueMetadataTrack,
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum,
                                        onOpenLyrics = { activeModeName = NowPlayingMode.LYRICS.name },
                                        glassStyle = true
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val bottomModeBarContent: @Composable () -> Unit = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (isLandscapeSplit || isCompactDocked) 0.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val lyricsSelected = activeMode == NowPlayingMode.LYRICS
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (lyricsSelected) ACTIVE_PASTEL_PILL
                                else Color.Transparent
                            )
                            .clickable {
                                activeModeName = if (lyricsSelected) NowPlayingMode.PLAYER.name else NowPlayingMode.LYRICS.name
                            }
                            .testTag("np_mode_lyrics"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = "Lyrics",
                            tint = if (lyricsSelected) ACTIVE_PASTEL_ICON else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(23.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f, fill = !isDockedSidePane)
                            .padding(horizontal = if (isDockedSidePane) (containerWidth * 0.008f).coerceIn(2.dp, 6.dp) else 6.dp)
                            .then(
                                if (isDockedSidePane) Modifier else Modifier.widthIn(max = 192.dp)
                            )
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val listenTogetherSelected = isDockedSidePane && isListenTogetherOpen
                        SegmentIconButton(
                            icon = Icons.Rounded.Groups,
                            contentDescription = "Listen Together",
                            selected = listenTogetherSelected,
                            tag = "np_mode_listen_together",
                            onClick = onOpenListenTogether,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .width(0.8.dp)
                                .height(22.dp)
                                .background(Color.White.copy(alpha = 0.18f))
                        )
                        SegmentIconButton(
                            icon = Icons.Rounded.Headphones,
                            contentDescription = "Player",
                            selected = activeMode == NowPlayingMode.PLAYER && !listenTogetherSelected,
                            tag = "np_mode_player",
                            onClick = { activeModeName = NowPlayingMode.PLAYER.name },
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .width(0.8.dp)
                                .height(22.dp)
                                .background(Color.White.copy(alpha = 0.18f))
                        )
                        val queueSelected = activeMode == NowPlayingMode.QUEUE
                        SegmentIconButton(
                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "Up Next",
                            selected = queueSelected,
                            tag = "np_mode_queue",
                            onClick = {
                                activeModeName = if (queueSelected) NowPlayingMode.PLAYER.name else NowPlayingMode.QUEUE.name
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    val playbackOrderMode = remember(playerState.repeatMode, playerState.shuffleEnabled) {
                        PlaybackOrderMode.resolve(playerState.repeatMode, playerState.shuffleEnabled)
                    }
                    val orderActive = playbackOrderMode != PlaybackOrderMode.NONE
                    val orderIcon = when (playbackOrderMode) {
                        PlaybackOrderMode.REPEAT_ONE -> Icons.Rounded.RepeatOne
                        PlaybackOrderMode.REPEAT_ALL -> Icons.Rounded.Repeat
                        PlaybackOrderMode.SHUFFLE -> Icons.Rounded.Shuffle
                        PlaybackOrderMode.NONE -> Icons.Rounded.Repeat
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (orderActive) ACTIVE_PASTEL_PILL
                                else Color.Transparent
                            )
                            .clickable(onClick = onCyclePlaybackOrderMode)
                            .testTag("np_mode_playback_order"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = orderIcon,
                            contentDescription = playbackOrderMode.label(),
                            tint = if (orderActive) ACTIVE_PASTEL_ICON else Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }
            }

            val outputDeviceRowContent: @Composable () -> Unit = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = openAudioOutputSheet)
                        .padding(vertical = if (isLandscapeSplit || isCompactDocked) 1.dp else 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (outputDevice.isBluetooth) {
                        Icon(
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = "Bluetooth audio device",
                            tint = Color.White.copy(alpha = 0.72f),
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .size(14.dp)
                        )
                    }
                    Text(
                        text = outputDevice.name,
                        style = if (isCompactDocked) {
                            MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, lineHeight = 14.sp)
                        } else {
                            MaterialTheme.typography.labelMedium
                        },
                        color = Color.White.copy(alpha = 0.70f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("np_output_device_label")
                    )
                }
            }

            val dockedBottomFooterContent: @Composable () -> Unit = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = deckHPad)
                        .padding(
                            top = if (isCompactDocked) 1.dp else 4.dp,
                            bottom = if (isCompactDocked) 2.dp else 6.dp
                        )
                        .testTag("now_playing_docked_bottom_footer"),
                    verticalArrangement = Arrangement.spacedBy(if (isCompactDocked) 0.dp else 2.dp)
                ) {
                    bottomModeBarContent()
                    outputDeviceRowContent()
                }
            }

            val playerDeckContent: @Composable (Boolean) -> Unit = { includeBottomFooter ->
                val dockedCardPad = if (isDockedSidePane) (maxWidth * 0.014f).coerceAtLeast(3.dp) else 0.dp
                val deckContainerModifier = when (activeStyle) {
                    NowPlayingStyle.CLASSIC -> Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isDockedSidePane) dockedCardPad else 12.dp, vertical = if (isCompactDocked) 2.dp else 4.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.Black.copy(alpha = 0.28f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp))
                    NowPlayingStyle.MATERIAL_3 -> Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isDockedSidePane) dockedCardPad else 10.dp, vertical = if (isCompactDocked) 2.dp else 4.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.30f))
                        .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), RoundedCornerShape(28.dp))
                    NowPlayingStyle.SOUNDCLOUD -> Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isDockedSidePane) dockedCardPad else 8.dp, vertical = if (isCompactDocked) 1.dp else 2.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black.copy(alpha = 0.44f))
                    NowPlayingStyle.APPLE_MUSIC, NowPlayingStyle.EXPRESSIVE -> Modifier.fillMaxWidth()
                }
                Column(
                    modifier = deckContainerModifier
                        .then(swipeDownModifier)
                        .padding(horizontal = deckHPad)
                        .padding(
                            top = if (isLandscapeSplit || isCompactDocked) 0.dp else if (compactDeck) 6.dp else 10.dp,
                            bottom = if (isLandscapeSplit || isCompactDocked) 0.dp else if (compactDeck) 6.dp else 10.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(deckGap)
                ) {
                    val syncedPreviewLines = playerState.lyricsData?.lines.orEmpty()
                    val showInlineLyrics = activeMode == NowPlayingMode.PLAYER && syncedPreviewLines.isNotEmpty()
                    if (activeStyle == NowPlayingStyle.APPLE_MUSIC) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (showInlineLyrics) {
                                InlineSyncedLyricTicker(
                                    trackId = track.videoId,
                                    syncedLines = syncedPreviewLines,
                                    lyricsOffsetMs = playerState.lyricsOffsetMs,
                                    progressStateFlow = progressStateFlow,
                                    compactMode = isCompactDocked,
                                    onClick = { activeModeName = NowPlayingMode.LYRICS.name }
                                )
                            }
                            AppleProgressDeck(
                                trackId = track.videoId,
                                progressStateFlow = progressStateFlow,
                                bitrateKbps = activeBitrateKbps,
                                sampleKhz = sampleKhz,
                                isOffline = playerState.isPlayingOffline,
                                isCached = playerState.isActiveTrackCached,
                                compactSpacing = isCompactDocked,
                                onSeek = onSeek,
                                onClickQualityBadge = { activeModeName = NowPlayingMode.INFO.name }
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = if (compactDeck) 0.dp else 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = if (isDockedSidePane) Modifier.weight(1f) else Modifier,
                                contentAlignment = Alignment.Center
                            ) {
                                IconButton(
                                    onClick = onPrevious,
                                    modifier = Modifier
                                        .size(transportSideBtn)
                                        .testTag("now_playing_prev_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FastRewind,
                                        contentDescription = "Previous",
                                        tint = Color.White,
                                        modifier = Modifier.size(transportSideIcon)
                                    )
                                }
                            }

                            Box(
                                modifier = if (isDockedSidePane) Modifier.weight(1f) else Modifier,
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(playBtnSize)
                                        .clip(CircleShape)
                                        .clickable(onClick = onTogglePlayPause)
                                        .testTag("now_playing_play_pause_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (playerState.streamLoading || playerState.isBuffering) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 3.dp,
                                            modifier = Modifier.size(32.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                                            tint = Color.White,
                                            modifier = Modifier.size(playIconSize)
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = if (isDockedSidePane) Modifier.weight(1f) else Modifier,
                                contentAlignment = Alignment.Center
                            ) {
                                IconButton(
                                    onClick = onNext,
                                    modifier = Modifier
                                        .size(transportSideBtn)
                                        .testTag("now_playing_next_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FastForward,
                                        contentDescription = "Next",
                                        tint = Color.White,
                                        modifier = Modifier.size(transportSideIcon)
                                    )
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (showInlineLyrics) {
                                InlineSyncedLyricTicker(
                                    trackId = track.videoId,
                                    syncedLines = syncedPreviewLines,
                                    lyricsOffsetMs = playerState.lyricsOffsetMs,
                                    progressStateFlow = progressStateFlow,
                                    compactMode = isCompactDocked,
                                    onClick = { activeModeName = NowPlayingMode.LYRICS.name }
                                )
                            }
                            StyledProgressDeck(
                                style = activeStyle,
                                trackId = track.videoId,
                                isPlaying = playerState.isPlaying,
                                progressStateFlow = progressStateFlow,
                                bitrateKbps = activeBitrateKbps,
                                sampleKhz = sampleKhz,
                                isOffline = playerState.isPlayingOffline,
                                isCached = playerState.isActiveTrackCached,
                                onSeek = onSeek,
                                onClickQualityBadge = { activeModeName = NowPlayingMode.INFO.name }
                            )
                        }

                        StyledTransportControls(
                            style = activeStyle,
                            isPlaying = playerState.isPlaying,
                            isLoading = playerState.streamLoading || playerState.isBuffering,
                            compactDeck = compactDeck,
                            isLandscapeSplit = isLandscapeSplit,
                            isCompactDocked = isCompactDocked,
                            onPrevious = onPrevious,
                            onTogglePlayPause = onTogglePlayPause,
                            onNext = onNext
                        )
                    }

                    AppleVolumeSliderRow(
                        volume = if (playerState.isMuted) 0f else playerState.volume,
                        isMuted = playerState.isMuted,
                        compactSpacing = isDockedSidePane,
                        onVolumeChange = onSetVolume,
                        onVolumeChangeFinished = onVolumeChangeFinished,
                        onToggleMute = onToggleMute
                    )

                    if (includeBottomFooter) {
                        bottomModeBarContent()
                        outputDeviceRowContent()
                    }
                }
            }

            if (isLandscapeSplit && !(isFullscreenLyrics && activeMode == NowPlayingMode.LYRICS)) {
                Row(
                    modifier = Modifier
                        .widthIn(max = responsive.contentMaxWidth)
                        .fillMaxSize()
                        .padding(top = 12.dp, bottom = 0.dp, start = 12.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1.05f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (activeMode != NowPlayingMode.PLAYER) {
                            Box(modifier = Modifier.fillMaxWidth().then(swipeDownModifier)) {
                                NowPlayingCompactHeader(
                                    artworkUrl = heroArtworkUrl,
                                    title = displayTitle,
                                    artist = displayArtist,
                                    isLiked = isLiked,
                                    onClickHeader = if (activeMode == NowPlayingMode.LYRICS) onOpenSourcePlaylist else null,
                                    onClickArtwork = { activeModeName = NowPlayingMode.PLAYER.name },
                                    onAddToPlaylist = { onOpenAddToPlaylist(track) },
                                    onToggleLike = { onToggleLike(track) },
                                    onMoreClick = { onOpenTrackMenu(track) }
                                )
                            }
                        }
                        centerStageContent(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clipToBounds()
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        playerDeckContent(true)
                    }
                }
            } else if (isCompactDocked && activeMode == NowPlayingMode.PLAYER) {
                // Dedicated compact right-docked pane layout for short landscape phones:
                // Percentage/weight-based header, evenly spaced actions, unclipped controls,
                // and centered device model label at the bottom matching portrait mode.
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(top = 48.dp)
                        .testTag("now_playing_compact_docked_layout")
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = deckHPad)
                                .then(swipeDownModifier),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy((containerWidth * 0.028f).coerceAtLeast(6.dp))
                        ) {
                            ArtworkImage(
                                url = heroArtworkUrl,
                                contentDescription = displayTitle,
                                modifier = Modifier.size(dockedArtSize),
                                shape = ArtworkShape.ROUNDED,
                                decodeSizePx = 220
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayTitle,
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, lineHeight = 19.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .basicMarquee(iterations = Int.MAX_VALUE)
                                        .testTag("np_docked_title")
                                )
                                Text(
                                    text = displayArtist,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.sp),
                                    color = Color.White.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("np_docked_artist")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                IconButton(
                                    onClick = { onOpenAddToPlaylist(track) },
                                    modifier = Modifier.testTag("np_cover_add_playlist")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AddCircleOutline,
                                        contentDescription = "Add to playlist",
                                        tint = Color.White,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                IconButton(
                                    onClick = { onToggleLike(track) },
                                    modifier = Modifier.testTag("np_cover_star_like")
                                ) {
                                    Icon(
                                        imageVector = if (isLiked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = if (isLiked) "Liked" else "Like",
                                        tint = if (isLiked) Color(0xFFFDE047) else Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                IconButton(
                                    onClick = { onOpenTrackMenu(track) },
                                    modifier = Modifier.testTag("np_cover_more_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "More options",
                                        tint = Color.White,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                        }
                    }

                        playerDeckContent(false)
                    }

                    dockedBottomFooterContent()
                }
            } else {
                val hideUpperForDockedQueueOrLyrics =
                    isDockedSidePane && (activeMode == NowPlayingMode.QUEUE || activeMode == NowPlayingMode.LYRICS)
                Column(
                    modifier = Modifier
                        .widthIn(max = if (isLandscapeSplit) responsive.contentMaxWidth else 640.dp)
                        .fillMaxSize()
                        .then(if (isDockedSidePane) Modifier.padding(top = 48.dp) else Modifier)
                        .navigationBarsPadding()
                ) {
                    // Non-player modes pad below drag handle and show compact track header
                    // (hidden for Queue & Lyrics in landscape docked mode so the full pane displays content)
                    if (activeMode != NowPlayingMode.PLAYER && !hideUpperForDockedQueueOrLyrics) {
                        if (!isDockedSidePane) {
                            Spacer(modifier = Modifier.height(if (compactDeck) 24.dp else 28.dp))
                        }
                        Box(modifier = Modifier.fillMaxWidth().then(swipeDownModifier)) {
                            NowPlayingCompactHeader(
                                artworkUrl = heroArtworkUrl,
                                title = displayTitle,
                                artist = displayArtist,
                                isLiked = isLiked,
                                onClickHeader = if (activeMode == NowPlayingMode.LYRICS) onOpenSourcePlaylist else null,
                                onClickArtwork = { activeModeName = NowPlayingMode.PLAYER.name },
                                onAddToPlaylist = { onOpenAddToPlaylist(track) },
                                onToggleLike = { onToggleLike(track) },
                                onMoreClick = { onOpenTrackMenu(track) }
                            )
                        }
                    }

                    centerStageContent(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )

                    if (isDockedSidePane) {
                        if (!hideUpperForDockedQueueOrLyrics) {
                            playerDeckContent(false)
                        }
                        // Bottom control bar & device model label stay always visible in landscape docked mode
                        dockedBottomFooterContent()
                    } else {
                        // PERSISTENT BOTTOM PLAYER DECK (hidden only during Fullscreen Lyrics mode!)
                        AnimatedVisibility(visible = !isFullscreenLyrics) {
                            playerDeckContent(true)
                        }
                    }
                }
            }
            // Floating Top Drag Handle Pill overlay: in landscape docked mode, the close arrow sits
            // horizontally straight across from the pill on the right edge with zero overlap below it.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .then(swipeDownModifier)
                    .clickable(onClick = onBack)
                    .then(
                        if (isDockedSidePane) {
                            Modifier.height(48.dp)
                        } else {
                            Modifier.padding(top = 8.dp, bottom = 12.dp)
                        }
                    )
                    .testTag("now_playing_drag_handle"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.56f))
                        .testTag("now_playing_drag_handle_pill")
                )
                if (isDockedSidePane) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .testTag("now_playing_docked_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Close player",
                            tint = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        if (isDockedSidePane) {
            DockedAudioOutputOverlay(
                visible = showAudioOutputSheet,
                options = audioOutputOptions,
                activeOptionKey = outputDevice.activeOptionKey,
                volume = if (playerState.isMuted) 0f else playerState.volume,
                isMuted = playerState.isMuted,
                onSelectOption = { option ->
                    SdMusicPlaybackService.setPreferredAudioOutputDevice(option.deviceInfo, option.key)
                    outputDevice = OutputDeviceDisplay(
                        name = option.label,
                        isBluetooth = option.kind == AudioOutputOptionKind.BLUETOOTH,
                        activeOptionKey = option.key
                    )
                    showAudioOutputSheet = false
                },
                onVolumeChange = onSetVolume,
                onVolumeChangeFinished = onVolumeChangeFinished,
                onToggleMute = onToggleMute,
                onDismiss = { showAudioOutputSheet = false }
            )
        } else if (showAudioOutputSheet) {
            AudioOutputBottomSheet(
                options = audioOutputOptions,
                activeOptionKey = outputDevice.activeOptionKey,
                volume = if (playerState.isMuted) 0f else playerState.volume,
                isMuted = playerState.isMuted,
                onSelectOption = { option ->
                    SdMusicPlaybackService.setPreferredAudioOutputDevice(option.deviceInfo, option.key)
                    outputDevice = OutputDeviceDisplay(
                        name = option.label,
                        isBluetooth = option.kind == AudioOutputOptionKind.BLUETOOTH,
                        activeOptionKey = option.key
                    )
                    showAudioOutputSheet = false
                },
                onVolumeChange = onSetVolume,
                onVolumeChangeFinished = onVolumeChangeFinished,
                onToggleMute = onToggleMute,
                onDismiss = { showAudioOutputSheet = false }
            )
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioOutputBottomSheet(
    options: List<AudioOutputOption>,
    activeOptionKey: String,
    volume: Float,
    isMuted: Boolean,
    onSelectOption: (AudioOutputOption) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit,
    onToggleMute: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetBg = Color(0xFF212327)
    val primaryText = Color.White
    val secondaryText = Color.White.copy(alpha = 0.62f)
    SdResponsiveModalSheet(
        onDismissRequest = onDismiss,
        containerColor = sheetBg,
        contentColor = primaryText,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 10.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f))
            )
        }
    ) { isLandscapePopup ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (!isLandscapePopup) {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.TopCenter
        ) {
            AudioOutputSheetContent(
                options = options,
                activeOptionKey = activeOptionKey,
                volume = volume,
                isMuted = isMuted,
                compactMode = isLandscapePopup,
                onSelectOption = onSelectOption,
                onVolumeChange = onVolumeChange,
                onVolumeChangeFinished = onVolumeChangeFinished,
                onToggleMute = onToggleMute
            )
        }
    }
}

@Composable
private fun DockedAudioOutputOverlay(
    visible: Boolean,
    options: List<AudioOutputOption>,
    activeOptionKey: String,
    volume: Float,
    isMuted: Boolean,
    onSelectOption: (AudioOutputOption) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit,
    onToggleMute: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }

    BackHandler(enabled = visible, onBack = onDismiss)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxSheetHeight = (maxHeight * 0.78f).coerceAtLeast(180.dp)

        AnimatedVisibility(
            visible = visible,
            enter = if (reducedMotion) fadeIn(tween(120)) else fadeIn(tween(180)),
            exit = if (reducedMotion) fadeOut(tween(100)) else fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f))
                    .clickable(onClick = onDismiss)
                    .testTag("audio_output_bottom_sheet_scrim")
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = if (reducedMotion) {
                fadeIn(tween(120))
            } else {
                slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(180))
            },
            exit = if (reducedMotion) {
                fadeOut(tween(100))
            } else {
                slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(140))
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        ) {
            val tapBlocker = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Color(0xFF212327))
                    .clickable(
                        interactionSource = tapBlocker,
                        indication = null,
                        onClick = {}
                    )
                    .testTag("audio_output_docked_sheet"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onDismiss)
                        .padding(top = 8.dp, bottom = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.28f))
                    )
                }

                AudioOutputSheetContent(
                    options = options,
                    activeOptionKey = activeOptionKey,
                    volume = volume,
                    isMuted = isMuted,
                    compactMode = true,
                    onSelectOption = onSelectOption,
                    onVolumeChange = onVolumeChange,
                    onVolumeChangeFinished = onVolumeChangeFinished,
                    onToggleMute = onToggleMute
                )
            }
        }
    }
}

@Composable
private fun AudioOutputSheetContent(
    options: List<AudioOutputOption>,
    activeOptionKey: String,
    volume: Float,
    isMuted: Boolean,
    compactMode: Boolean,
    onSelectOption: (AudioOutputOption) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit,
    onToggleMute: () -> Unit
) {
    val primaryText = Color.White
    val secondaryText = Color.White.copy(alpha = 0.62f)
    val hPad = if (compactMode) 16.dp else 24.dp

    Column(
        modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = if (compactMode) 12.dp else 20.dp)
            .testTag("audio_output_bottom_sheet")
    ) {
        Text(
            text = stringResource(R.string.audio_output_title),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = if (compactMode) 18.sp else 20.sp),
            fontWeight = FontWeight.Bold,
            color = primaryText,
            modifier = Modifier
                .padding(horizontal = hPad)
                .padding(top = if (compactMode) 0.dp else 2.dp, bottom = if (compactMode) 6.dp else 10.dp)
                .testTag("audio_output_sheet_title")
        )

        options.forEach { option ->
            val isSelected = option.key == activeOptionKey
            val iconVector = when (option.kind) {
                AudioOutputOptionKind.BLUETOOTH -> Icons.Rounded.Bluetooth
                AudioOutputOptionKind.WIRED_HEADSET -> Icons.Rounded.Headphones
                AudioOutputOptionKind.PHONE_SPEAKER -> Icons.Rounded.Smartphone
            }
            val fallbackSubtitle = when (option.kind) {
                AudioOutputOptionKind.PHONE_SPEAKER -> stringResource(R.string.audio_output_phone_speaker)
                AudioOutputOptionKind.WIRED_HEADSET -> stringResource(R.string.audio_output_wired)
                AudioOutputOptionKind.BLUETOOTH -> if (option.subtitle.contains("LE")) {
                    stringResource(R.string.audio_output_ble)
                } else {
                    stringResource(R.string.audio_output_bluetooth)
                }
            }
            val subtitleText = if (isSelected) {
                stringResource(R.string.audio_output_playing_here)
            } else {
                fallbackSubtitle
            }
            val contentAlpha = if (isSelected) 1f else 0.78f

            Surface(
                onClick = { onSelectOption(option) },
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = if (compactMode) 50.dp else 58.dp)
                    .testTag("audio_output_option_${option.key}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad, vertical = if (compactMode) 8.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compactMode) 12.dp else 18.dp)
                ) {
                    Icon(
                        imageVector = iconVector,
                        contentDescription = fallbackSubtitle,
                        tint = primaryText.copy(alpha = contentAlpha),
                        modifier = Modifier.size(if (compactMode) 22.dp else 24.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = if (compactMode) 14.5.sp else 16.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = primaryText.copy(alpha = contentAlpha),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = if (compactMode) 12.sp else 13.sp),
                            color = secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("audio_output_subtitle_${option.key}")
                        )
                    }
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selected audio output",
                            tint = primaryText,
                            modifier = Modifier
                                .size(20.dp)
                                .testTag("audio_output_selected_${option.key}")
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = hPad, vertical = if (compactMode) 8.dp else 12.dp),
            thickness = 1.dp,
            color = Color.White.copy(alpha = 0.12f)
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = hPad, vertical = if (compactMode) 2.dp else 6.dp)
                .testTag("audio_output_volume_row")
        ) {
            AppleVolumeSliderRow(
                volume = volume,
                isMuted = isMuted,
                compactSpacing = compactMode,
                onVolumeChange = onVolumeChange,
                onVolumeChangeFinished = onVolumeChangeFinished,
                onToggleMute = onToggleMute
            )
        }
    }
}

@Composable
private fun NowPlayingCompactHeader(
    artworkUrl: String,
    title: String,
    artist: String,
    isLiked: Boolean,
    onClickHeader: (() -> Unit)? = null,
    onClickArtwork: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleLike: () -> Unit,
    onMoreClick: () -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val isNarrow = maxWidth < 380.dp
        val textShadow = rememberGlassTextShadow(isDark = true)
        GlossyGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isNarrow) 8.dp else 12.dp, vertical = 4.dp),
            shape = RoundedCornerShape(22.dp),
            shadowElevation = 10.dp,
            frostedAlpha = GLASS_FROSTED_ALPHA_DARK,
            specularStrength = GLASS_SPECULAR_STRENGTH_DARK,
            forceDarkGlass = true
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isNarrow) 6.dp else 12.dp, vertical = if (isNarrow) 6.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 2.dp else 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .then(
                            if (onClickHeader != null) {
                                Modifier
                                    .clickable(onClick = onClickHeader)
                                    .testTag("np_lyrics_source_card")
                            } else {
                                Modifier
                            }
                        )
                        .padding(end = if (isNarrow) 2.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 8.dp else 12.dp)
                ) {
                    ArtworkImage(
                        url = artworkUrl,
                        contentDescription = title,
                        modifier = Modifier
                            .size(if (isNarrow) 38.dp else 50.dp)
                            .then(
                                if (onClickHeader == null) {
                                    Modifier.clickable(onClick = onClickArtwork)
                                } else {
                                    Modifier
                                }
                            ),
                        shape = ArtworkShape.ROUNDED,
                        decodeSizePx = 220
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = if (isNarrow) 14.5.sp else 16.sp,
                                shadow = textShadow
                            ),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = if (isNarrow) 11.5.sp else 12.5.sp,
                                shadow = textShadow
                            ),
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            IconButton(onClick = onAddToPlaylist, modifier = Modifier.testTag("np_header_add_playlist")) {
                GlassContrastIcon(Icons.Rounded.AddCircleOutline, contentDescription = "Add to playlist", tint = Color.White, isDark = true, modifier = Modifier.size(if (isNarrow) 20.dp else 22.dp))
            }
            IconButton(onClick = onToggleLike, modifier = Modifier.testTag("np_header_star_like")) {
                GlassContrastIcon(
                    imageVector = if (isLiked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = if (isLiked) "Liked" else "Like",
                    tint = if (isLiked) Color(0xFFFDE047) else Color.White,
                    isDark = true,
                    modifier = Modifier.size(if (isNarrow) 21.dp else 23.dp)
                )
            }
            IconButton(onClick = onMoreClick, modifier = Modifier.testTag("np_header_more")) {
                GlassContrastIcon(Icons.Rounded.MoreVert, contentDescription = "Track options", tint = Color.White, isDark = true, modifier = Modifier.size(if (isNarrow) 21.dp else 23.dp))
            }
        }
    }
    }
}

@Immutable
private data class CoverTrackKey(
    val videoId: String,
    val direction: Int
)

@OptIn(UnstableApi::class)
@Composable
private fun ApplePlayerCoverStage(
    trackId: String,
    transitionDirection: Int,
    artworkUrl: String,
    title: String,
    artist: String,
    isLiked: Boolean,
    beatScale: Float,
    isMediaTypeVideo: Boolean,
    videoPlaybackError: Boolean,
    isLandscapeSplit: Boolean = false,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleLike: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var dragTotalX by remember { mutableStateOf(0f) }
    val swipeThreshold = with(LocalDensity.current) { 50.dp.toPx() }
    val currentArtworkUrl by rememberUpdatedState(artworkUrl)
    val currentTitle by rememberUpdatedState(title)
    val currentBeatScale by rememberUpdatedState(beatScale)
    val currentIsVideo by rememberUpdatedState(isMediaTypeVideo)
    val currentVideoError by rememberUpdatedState(videoPlaybackError)

    val swipeModifier = Modifier.pointerInput(trackId, onNext, onPrevious) {
        detectHorizontalDragGestures(
            onDragStart = { dragTotalX = 0f },
            onHorizontalDrag = { _, dragAmount ->
                dragTotalX += dragAmount
            },
            onDragEnd = {
                if (dragTotalX < -swipeThreshold) {
                    onNext()
                } else if (dragTotalX > swipeThreshold) {
                    onPrevious()
                }
                dragTotalX = 0f
            },
            onDragCancel = {
                dragTotalX = 0f
            }
        )
    }

    val coverTrackKey = remember(trackId, transitionDirection) {
        CoverTrackKey(videoId = trackId, direction = transitionDirection)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .then(swipeModifier)
    ) {
        // Stationary clipped offscreen layer keeps the feathered DstIn mask pixel-locked
        // to the poster bounds during track transitions and beat-pulse scaling on large screens.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (isLandscapeSplit) 0.dp else 18.dp)
                .clipToBounds()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    val h = size.height.coerceAtLeast(1f)
                    val handleBlendStop = ((if (isLandscapeSplit) 12.dp.toPx() else 16.dp.toPx()) / h)
                        .coerceIn(0.02f, 0.14f)
                    val fullCrispStop = ((if (isLandscapeSplit) 34.dp.toPx() else 52.dp.toPx()) / h)
                        .coerceIn(handleBlendStop + 0.04f, 0.28f)
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.00f to Color.Transparent,
                            handleBlendStop to Color.White.copy(alpha = 0.42f),
                            fullCrispStop to Color.White,
                            (if (isLandscapeSplit) 0.68f else 0.60f) to Color.White,
                            (if (isLandscapeSplit) 0.88f else 0.84f) to Color.White.copy(alpha = 0.28f),
                            1.00f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                    if (isLandscapeSplit) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0.00f to Color.Transparent,
                                0.06f to Color.White.copy(alpha = 0.50f),
                                0.15f to Color.White,
                                0.82f to Color.White,
                                0.93f to Color.White.copy(alpha = 0.42f),
                                1.00f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
                }
        ) {
            // Keyed strictly on track videoId so metadata/songDetails arrivals for the same track
            // never re-trigger the horizontal slide/fade animation or reload the hero artwork.
            AnimatedContent(
                targetState = coverTrackKey,
                contentKey = { it.videoId },
                transitionSpec = {
                    val enterSign = if (targetState.direction < 0) -1 else 1
                    (slideInHorizontally(initialOffsetX = { fullWidth -> (fullWidth / 2) * enterSign }, animationSpec = tween(300)) + fadeIn(animationSpec = tween(300)))
                        .togetherWith(
                            slideOutHorizontally(targetOffsetX = { fullWidth -> -(fullWidth / 2) * enterSign }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                        )
                },
                label = "apple_cover_swipe_transition",
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            ) { target ->
                var frozenArtworkUrl by remember(target.videoId) { mutableStateOf(currentArtworkUrl) }
                var frozenTitle by remember(target.videoId) { mutableStateOf(currentTitle) }
                val slotArtworkUrl = if (target.videoId == trackId) currentArtworkUrl else frozenArtworkUrl
                val slotTitle = if (target.videoId == trackId) currentTitle else frozenTitle
                val slotIsVideo = target.videoId == trackId && currentIsVideo
                val slotVideoError = target.videoId == trackId && currentVideoError
                val slotBeatScale = if (target.videoId == trackId) currentBeatScale else 1f
                val slotCacheKey = remember(target.videoId, slotArtworkUrl) {
                    slotArtworkUrl.takeIf { it.isNotBlank() }?.let { "${upgradeArtworkUrl(it, 1080)}_hero_edge_bleed" }
                }
                var previousCacheKey by remember(target.videoId) { mutableStateOf(slotCacheKey) }
                SideEffect {
                    if (target.videoId == trackId) {
                        if (frozenArtworkUrl != currentArtworkUrl) frozenArtworkUrl = currentArtworkUrl
                        if (frozenTitle != currentTitle) frozenTitle = currentTitle
                    }
                    if (slotCacheKey != null && previousCacheKey != slotCacheKey) {
                        previousCacheKey = slotCacheKey
                    }
                }

                Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
                if (slotIsVideo && !slotVideoError) {
                    val activePlayer by SdMusicPlaybackService.activePlayerFlow.collectAsStateWithLifecycle()
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = activePlayer
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                            }
                        },
                        update = { view ->
                            if (view.player !== activePlayer) {
                                view.player = activePlayer
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = slotBeatScale
                                scaleY = slotBeatScale
                            }
                            .testTag("now_playing_video_player")
                    )
                } else if (slotArtworkUrl.isNotBlank()) {
                    val request = remember(context, target.videoId, slotArtworkUrl) {
                        val crispUrl = upgradeArtworkUrl(slotArtworkUrl, 1080)
                        val memKey = "${crispUrl}_hero_edge_bleed"
                        ImageRequest.Builder(context)
                            .data(crispUrl)
                            .diskCacheKey(crispUrl)
                            .memoryCacheKey(memKey)
                            .apply {
                                previousCacheKey?.let { placeholderMemoryCacheKey(it) }
                            }
                            .allowRgb565(false)
                            .precision(Precision.EXACT)
                            .scale(Scale.FILL)
                            .size(1080)
                            .crossfade(false)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = slotTitle,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = slotBeatScale
                                scaleY = slotBeatScale
                            }
                            .testTag("now_playing_hero_artwork")
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier
                            .size(84.dp)
                            .align(Alignment.Center)
                    )
                }
                }
            }
        }

        // Track title, artist, and + / ☆ / ⋮ actions seated over the feathered transition
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
        ) {
            val isNarrow = maxWidth < 360.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isLandscapeSplit) 14.dp else if (isNarrow) 16.dp else 22.dp,
                        vertical = if (isLandscapeSplit) 6.dp else if (isNarrow) 10.dp else 14.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 2.dp else 4.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = if (isNarrow) 20.sp else 23.sp),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = if (isNarrow) 13.5.sp else 15.sp),
                        color = Color.White.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            IconButton(
                onClick = onAddToPlaylist,
                modifier = Modifier.testTag("np_cover_add_playlist")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddCircleOutline,
                    contentDescription = "Add to playlist",
                    tint = Color.White,
                    modifier = Modifier.size(25.dp)
                )
            }
            IconButton(
                onClick = onToggleLike,
                modifier = Modifier.testTag("np_cover_star_like")
            ) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = if (isLiked) "Liked" else "Like",
                    tint = if (isLiked) Color(0xFFFDE047) else Color.White,
                    modifier = Modifier.size(25.dp)
                )
            }
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.testTag("np_cover_more_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "More options",
                    tint = Color.White,
                    modifier = Modifier.size(25.dp)
                )
            }
        }
        }
    }
}

@Composable
private fun AppleUpNextQueueStage(
    playerState: MusicPlayerUiState,
    displayTitle: String,
    compactMode: Boolean = false,
    onOpenInfo: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleEndlessQueue: (Boolean) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit
) {
    val fadeBrush = remember {
        Brush.verticalGradient(
            0.00f to Color.White,
            0.84f to Color.White,
            1.00f to Color.Transparent
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = if (compactMode) 2.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(if (compactMode) 8.dp else 14.dp)
    ) {
        // 4 Equal Frosted Pill Buttons Row (exact Screenshot 5!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compactMode) 12.dp else 20.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compactMode) 8.dp else 10.dp)
        ) {
            QueueActionPill(
                icon = Icons.Rounded.Info,
                contentDescription = "Track Info",
                active = false,
                onClick = onOpenInfo,
                modifier = Modifier.weight(1f).testTag("queue_pill_info")
            )
            QueueActionPill(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                contentDescription = "Add to playlist",
                active = false,
                onClick = onAddToPlaylist,
                modifier = Modifier.weight(1f).testTag("queue_pill_add_playlist")
            )
            QueueActionPill(
                icon = Icons.Rounded.Shuffle,
                contentDescription = "Shuffle",
                active = playerState.shuffleEnabled,
                onClick = onToggleShuffle,
                modifier = Modifier.weight(1f).testTag("queue_pill_shuffle")
            )
            QueueActionPill(
                icon = if (playerState.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                contentDescription = "Repeat",
                active = playerState.repeatMode != RepeatMode.OFF,
                onClick = onCycleRepeat,
                modifier = Modifier.weight(1f).testTag("queue_pill_repeat")
            )
        }

        // Now Playing "<Track>"  +  Endless queue Switch (exact Screenshot 5!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compactMode) 12.dp else 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = if (compactMode) 6.dp else 10.dp)) {
                Text(
                    text = "Now Playing",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "\"$displayTitle\"",
                    style = if (compactMode) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactMode) 4.dp else 8.dp)
            ) {
                Text(
                    text = "Endless queue",
                    style = if (compactMode) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Switch(
                    checked = playerState.endlessQueue,
                    onCheckedChange = onToggleEndlessQueue,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Color.White.copy(alpha = 0.38f),
                        uncheckedThumbColor = Color.White.copy(alpha = 0.85f),
                        uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                        uncheckedBorderColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.testTag("queue_endless_switch")
                )
            }
        }

        // Up Next Queue List with soft bottom fade (exact Screenshot 5!)
        val upcomingIndexed = remember(playerState.queue, playerState.currentTrackIndex) {
            playerState.queue.mapIndexed { idx, t -> idx to t }
                .filter { (idx, _) -> idx > playerState.currentTrackIndex }
                .ifEmpty { playerState.queue.mapIndexed { idx, t -> idx to t } }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
                },
            contentPadding = PaddingValues(
                start = if (compactMode) 12.dp else 20.dp,
                end = if (compactMode) 8.dp else 12.dp,
                bottom = if (compactMode) 12.dp else 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(if (compactMode) 6.dp else 10.dp)
        ) {
            itemsIndexed(
                items = upcomingIndexed,
                key = { _, pair -> "q_${pair.first}_${pair.second.videoId}" }
            ) { _, (originalIndex, qTrack) ->
                val isCurrent = originalIndex == playerState.currentTrackIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPlayQueueIndex(originalIndex) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ArtworkImage(
                        url = qTrack.thumbnail,
                        contentDescription = qTrack.title,
                        modifier = Modifier.size(48.dp),
                        shape = ArtworkShape.ROUNDED,
                        decodeSizePx = 160
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = qTrack.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isCurrent) Color(0xFF8FD3FE) else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = qTrack.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.70f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onOpenTrackMenu(qTrack) }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Track options",
                            tint = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueActionPill(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgBrush = remember(active) {
        if (active) {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.24f),
                    ACTIVE_PASTEL_PILL,
                    ACTIVE_PASTEL_PILL
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.11f),
                    Color.White.copy(alpha = 0.16f)
                )
            )
        }
    }
    val rimBrush = remember(active) {
        Brush.linearGradient(
            colors = if (active) {
                listOf(Color.White.copy(alpha = 0.85f), ACTIVE_PASTEL_PILL.copy(alpha = 0.45f), Color.White.copy(alpha = 0.62f))
            } else {
                listOf(Color.White.copy(alpha = 0.56f), Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.36f))
            }
        )
    }
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(44.dp)
            .clip(CircleShape)
            .background(bgBrush)
            .border(1.dp, rimBrush, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) ACTIVE_PASTEL_ICON else Color.White,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun AppleSyncedLyricsStage(
    playerState: MusicPlayerUiState,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    lyricsStyle: LyricsStyle,
    isFullscreen: Boolean,
    showOffsetBar: Boolean,
    onSeekToSec: (Double) -> Unit,
    onRetryLyrics: () -> Unit,
    onToggleOffsetBar: () -> Unit,
    onAdjustOffsetMs: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onShareLyrics: () -> Unit,
    onToggleFullscreen: () -> Unit
) {
    val lyricsData = playerState.lyricsData
    val syncedLines = lyricsData?.lines.orEmpty()

    val textAlign = if (lyricsStyle == LyricsStyle.CENTERED) TextAlign.Center else TextAlign.Start
    val activeSize = if (lyricsStyle == LyricsStyle.COMPACT) 22.sp else 27.sp
    val activeLineHeight = if (lyricsStyle == LyricsStyle.COMPACT) 30.sp else 36.sp
    val lineSpacing = if (lyricsStyle == LyricsStyle.COMPACT) 14.dp else 22.dp

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            playerState.lyricsLoading -> {
                com.sdmusic.app.ui.components.ShimmerLyricsSkeleton()
            }

            syncedLines.isNotEmpty() -> {
                SyncedLyricsList(
                    syncedLines = syncedLines,
                    lyricsOffsetMs = playerState.lyricsOffsetMs,
                    progressStateFlow = progressStateFlow,
                    textAlign = textAlign,
                    activeSize = activeSize,
                    activeLineHeight = activeLineHeight,
                    lineSpacing = lineSpacing,
                    onSeekToSec = onSeekToSec
                )
            }

            lyricsData != null && lyricsData.plainLyrics.isNotBlank() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 24.dp, end = 74.dp, top = 24.dp, bottom = 60.dp)
                ) {
                    Text(
                        text = lyricsData.plainLyrics,
                        fontSize = 21.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.92f),
                        textAlign = textAlign
                    )
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = playerState.lyricsError?.message ?: "No lyrics available for this song.",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onRetryLyrics,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Text("Reload Lyrics")
                    }
                }
            }
        }

        // Right-side 3 Floating Circular Frosted Buttons (exact Screenshot 7!)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LyricsFloatingButton(
                icon = Icons.Rounded.AvTimer,
                contentDescription = "Lyrics sync offset",
                highlighted = showOffsetBar || playerState.lyricsOffsetMs != 0L,
                tag = "lyrics_btn_offset",
                onClick = onToggleOffsetBar
            )
            LyricsFloatingButton(
                icon = Icons.Rounded.Share,
                contentDescription = "Share lyrics",
                highlighted = false,
                tag = "lyrics_btn_share",
                onClick = onShareLyrics
            )
            LyricsFloatingButton(
                icon = if (isFullscreen) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                contentDescription = if (isFullscreen) "Exit fullscreen lyrics" else "Expand lyrics",
                highlighted = isFullscreen,
                tag = "lyrics_btn_fullscreen",
                onClick = onToggleFullscreen
            )
        }

        // Compact Lyrics Offset Sync Bar when toggled
        AnimatedVisibility(
            visible = showOffsetBar,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, end = 74.dp, bottom = 18.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "-0.5s",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable { onAdjustOffsetMs(-500L) }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
                Text(
                    text = "${if (playerState.lyricsOffsetMs >= 0) "+" else ""}${"%.1f".format(playerState.lyricsOffsetMs / 1000.0)}s",
                    color = Color(0xFF8FD3FE),
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onResetOffset)
                )
                Text(
                    text = "+0.5s",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable { onAdjustOffsetMs(500L) }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun SyncedLyricsList(
    syncedLines: List<SyncedLyricLine>,
    lyricsOffsetMs: Long,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    textAlign: TextAlign,
    activeSize: androidx.compose.ui.unit.TextUnit,
    activeLineHeight: androidx.compose.ui.unit.TextUnit,
    lineSpacing: androidx.compose.ui.unit.Dp,
    onSeekToSec: (Double) -> Unit
) {
    val progress by progressStateFlow.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val effectiveTimeMs = ((progress.currentTimeSec * 1000.0).toLong() + lyricsOffsetMs).coerceAtLeast(0L)

    val activeLineIdx = remember(syncedLines, effectiveTimeMs) {
        if (syncedLines.isEmpty()) -1
        else {
            var idx = -1
            for (i in syncedLines.indices) {
                if (syncedLines[i].timeMs <= effectiveTimeMs) idx = i else break
            }
            idx
        }
    }

    // Pause auto-scroll & clear blur briefly while the user manually browses lyrics
    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    var isUserBrowsing by remember(syncedLines) { mutableStateOf(false) }
    var hasInitialCentered by remember(syncedLines) { mutableStateOf(false) }

    LaunchedEffect(isUserDragging) {
        if (isUserDragging) {
            isUserBrowsing = true
        } else if (isUserBrowsing) {
            delay(3_200L)
            isUserBrowsing = false
        }
    }

    val lineTransformOrigin = remember(textAlign) {
        if (textAlign == TextAlign.Center) TransformOrigin.Center else TransformOrigin(0f, 0.5f)
    }

    val lyricsFadeBrush = remember {
        Brush.verticalGradient(
            0.00f to Color.Transparent,
            0.10f to Color.White,
            0.84f to Color.White,
            1.00f to Color.Transparent
        )
    }

    val inactiveTint = remember { Color(0xFFE6ECFF) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val topPadding = (maxHeight * 0.22f).coerceIn(24.dp, 120.dp)
        val bottomPadding = (maxHeight * 0.45f).coerceIn(96.dp, 260.dp)
        val viewportHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val targetAnchorPx = with(density) { (maxHeight * 0.28f).toPx() }
        val topPaddingPx = with(density) { topPadding.toPx() }
        val driftUnitPx = with(density) { 4.dp.toPx() }

        // Spring-like scrolling to keep the active lyric smoothly anchored near the reading sweet spot
        LaunchedEffect(activeLineIdx, syncedLines, isUserBrowsing, targetAnchorPx) {
            if (activeLineIdx < 0 || isUserBrowsing) return@LaunchedEffect

            val layoutInfo = listState.layoutInfo
            val visibleItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeLineIdx }
            val desiredOffsetPx = layoutInfo.viewportStartOffset + targetAnchorPx

            if (!hasInitialCentered) {
                hasInitialCentered = true
                val initialOffset = -(targetAnchorPx - topPaddingPx).toInt()
                runCatching {
                    listState.scrollToItem(index = activeLineIdx, scrollOffset = initialOffset)
                }
                return@LaunchedEffect
            }

            runCatching {
                if (visibleItem != null && abs(visibleItem.offset - desiredOffsetPx) < viewportHeightPx * 1.4f) {
                    val deltaPx = visibleItem.offset - desiredOffsetPx
                    if (abs(deltaPx) > 1.5f) {
                        listState.animateScrollBy(
                            value = deltaPx,
                            animationSpec = spring(
                                dampingRatio = 0.80f,
                                stiffness = Spring.StiffnessLow
                            )
                        )
                    }
                } else {
                    val targetScrollOffset = -(targetAnchorPx - topPaddingPx).toInt()
                    listState.animateScrollToItem(
                        index = activeLineIdx,
                        scrollOffset = targetScrollOffset
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(brush = lyricsFadeBrush, blendMode = BlendMode.DstIn)
                }
                .testTag("synced_lyrics_list"),
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 74.dp,
                top = topPadding,
                bottom = bottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(lineSpacing)
        ) {
            itemsIndexed(
                items = syncedLines,
                key = { idx, line -> "${idx}_${line.timeMs}" }
            ) { idx, line ->
                val isActive = idx == activeLineIdx
                val hasActiveLine = activeLineIdx >= 0
                val rawDistance = if (hasActiveLine) idx - activeLineIdx else idx
                val absDistance = abs(rawDistance)
                val isPast = hasActiveLine && idx < activeLineIdx

                val targetAlpha = when {
                    !hasActiveLine -> when (idx) {
                        0 -> 0.78f
                        1 -> 0.50f
                        2 -> 0.34f
                        else -> 0.22f
                    }
                    isActive -> 1.0f
                    isUserBrowsing -> 0.82f
                    absDistance == 1 && isPast -> 0.38f
                    absDistance == 1 -> 0.54f
                    absDistance == 2 && isPast -> 0.24f
                    absDistance == 2 -> 0.34f
                    else -> 0.18f
                }

                val targetScale = when {
                    !hasActiveLine -> if (idx == 0) 0.97f else 0.94f
                    isActive -> 1.0f
                    isUserBrowsing -> 0.97f
                    absDistance == 1 -> 0.94f
                    else -> 0.90f
                }

                val targetBlur = when {
                    isUserBrowsing -> 0.dp
                    !hasActiveLine -> when {
                        idx <= 0 -> 0.dp
                        idx == 1 -> 1.4.dp
                        idx == 2 -> 2.8.dp
                        else -> 4.2.dp
                    }
                    isActive -> 0.dp
                    absDistance == 1 -> 1.6.dp
                    absDistance == 2 -> 3.0.dp
                    else -> 4.6.dp
                }

                val targetOffsetY = when {
                    !hasActiveLine || isUserBrowsing -> 0f
                    isActive -> 0f
                    isPast -> -(driftUnitPx * absDistance.coerceAtMost(2) * 0.65f)
                    else -> driftUnitPx * absDistance.coerceAtMost(2) * 0.85f
                }

                val lineAlpha by animateFloatAsState(
                    targetValue = targetAlpha,
                    animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                    label = "lyric_alpha"
                )
                val lineScale by animateFloatAsState(
                    targetValue = targetScale,
                    animationSpec = spring(
                        dampingRatio = 0.72f,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "lyric_scale"
                )
                val lineBlur by animateDpAsState(
                    targetValue = targetBlur,
                    animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
                    label = "lyric_blur"
                )
                val lineOffsetY by animateFloatAsState(
                    targetValue = targetOffsetY,
                    animationSpec = spring(
                        dampingRatio = 0.78f,
                        stiffness = Spring.StiffnessLow
                    ),
                    label = "lyric_offset_y"
                )
                val lineColor by animateColorAsState(
                    targetValue = if (isActive) Color.White else inactiveTint,
                    animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                    label = "lyric_color"
                )
                val glowAlpha by animateFloatAsState(
                    targetValue = if (isActive) 0.36f else 0f,
                    animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                    label = "lyric_glow"
                )

                val lyricTextStyle = remember(activeSize, activeLineHeight, glowAlpha) {
                    TextStyle(
                        fontSize = activeSize,
                        lineHeight = activeLineHeight,
                        fontWeight = FontWeight.ExtraBold,
                        shadow = if (glowAlpha > 0.01f) {
                            Shadow(
                                color = Color.White.copy(alpha = glowAlpha),
                                offset = Offset.Zero,
                                blurRadius = 18f
                            )
                        } else {
                            null
                        }
                    )
                }

                val blurModifier = if (lineBlur > 0.1.dp) {
                    Modifier.blur(
                        radius = lineBlur,
                        edgeTreatment = BlurredEdgeTreatment.Unbounded
                    )
                } else {
                    Modifier
                }

                Text(
                    text = line.text,
                    style = lyricTextStyle,
                    color = lineColor,
                    textAlign = textAlign,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            isUserBrowsing = false
                            onSeekToSec(line.timeSec)
                        }
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                        .graphicsLayer {
                            scaleX = lineScale
                            scaleY = lineScale
                            translationY = lineOffsetY
                            alpha = lineAlpha
                            transformOrigin = lineTransformOrigin
                        }
                        .then(blurModifier)
                        .testTag("synced_lyric_line_$idx")
                )
            }
        }
    }
}

@Composable
private fun LyricsFloatingButton(
    icon: ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val bgBrush = remember(highlighted) {
        if (highlighted) {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.28f),
                    ACTIVE_PASTEL_PILL,
                    ACTIVE_PASTEL_PILL
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.30f),
                    Color.White.copy(alpha = 0.14f),
                    Color.White.copy(alpha = 0.20f)
                )
            )
        }
    }
    val rimBrush = remember(highlighted) {
        Brush.linearGradient(
            colors = if (highlighted) {
                listOf(Color.White.copy(alpha = 0.88f), ACTIVE_PASTEL_PILL.copy(alpha = 0.48f), Color.White.copy(alpha = 0.64f))
            } else {
                listOf(Color.White.copy(alpha = 0.64f), Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.42f))
            }
        )
    }
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(44.dp)
            .clip(CircleShape)
            .background(bgBrush)
            .border(1.dp, rimBrush, CircleShape)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (highlighted) ACTIVE_PASTEL_ICON else Color.White,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun AppleProgressDeck(
    trackId: String,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    bitrateKbps: Int?,
    sampleKhz: Int,
    isOffline: Boolean,
    isCached: Boolean = false,
    compactSpacing: Boolean = false,
    onSeek: (Double) -> Unit,
    onClickQualityBadge: () -> Unit
) {
    val progress by progressStateFlow.collectAsStateWithLifecycle()
    val duration = progress.durationSec.coerceAtLeast(1.0)
    var isScrubbing by remember(trackId) { mutableStateOf(false) }
    var scrubFraction by remember(trackId) { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableIntStateOf(1) }

    val targetFraction = if (isScrubbing) scrubFraction else progress.progressPercent.coerceIn(0f, 1f)
    val rawBufferedFraction = progress.bufferedPercent.coerceIn(0f, 1f)
    val targetBufferedFraction = if (isOffline) {
        0f
    } else {
        maxOf(targetFraction, rawBufferedFraction)
    }.coerceIn(0f, 1f)

    val progressAnimatable = remember(trackId) { Animatable(targetFraction) }
    val bufferedAnimatable = remember(trackId) { Animatable(targetBufferedFraction) }
    var wasScrubbingProgress by remember(trackId) { mutableStateOf(false) }
    var wasScrubbingBuffer by remember(trackId) { mutableStateOf(false) }

    LaunchedEffect(targetFraction, isScrubbing) {
        val justReleasedScrub = wasScrubbingProgress && !isScrubbing
        wasScrubbingProgress = isScrubbing
        val delta = kotlin.math.abs(targetFraction - progressAnimatable.value)
        when {
            isScrubbing || justReleasedScrub || targetFraction == 0f || delta > 0.08f -> {
                progressAnimatable.snapTo(targetFraction)
            }
            else -> {
                progressAnimatable.animateTo(
                    targetValue = targetFraction,
                    animationSpec = tween(durationMillis = 190, easing = LinearEasing)
                )
            }
        }
    }

    LaunchedEffect(targetBufferedFraction, isScrubbing, isOffline) {
        val justReleasedScrub = wasScrubbingBuffer && !isScrubbing
        wasScrubbingBuffer = isScrubbing
        val delta = kotlin.math.abs(targetBufferedFraction - bufferedAnimatable.value)
        when {
            isOffline || targetBufferedFraction <= 0f -> bufferedAnimatable.snapTo(0f)
            isScrubbing || justReleasedScrub || delta > 0.15f -> bufferedAnimatable.snapTo(targetBufferedFraction)
            else -> {
                bufferedAnimatable.animateTo(
                    targetValue = targetBufferedFraction,
                    animationSpec = tween(durationMillis = 180, easing = LinearEasing)
                )
            }
        }
    }

    val displayedFraction = (if (isScrubbing) scrubFraction else progressAnimatable.value).coerceIn(0f, 1f)
    val displayedBufferedFraction = if (isOffline) {
        0f
    } else {
        maxOf(displayedFraction, bufferedAnimatable.value).coerceIn(0f, 1f)
    }
    val currentSec = targetFraction * duration
    val remainingSec = (duration - currentSec).coerceAtLeast(0.0)

    Column(verticalArrangement = Arrangement.spacedBy(if (compactSpacing) 1.dp else 8.dp)) {
        // Thick capsule progress bar (exact Screenshots 5 & 7!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compactSpacing) 20.dp else 22.dp)
                .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
                .pointerInput(trackId, duration) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / barWidthPx.toFloat()).coerceIn(0f, 1f)
                        onSeek(frac * duration)
                    }
                }
                .pointerInput(trackId, duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isScrubbing = true
                            scrubFraction = (offset.x / barWidthPx.toFloat()).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            scrubFraction = (change.position.x / barWidthPx.toFloat()).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val finalSec = scrubFraction * duration
                            isScrubbing = false
                            onSeek(finalSec)
                        },
                        onDragCancel = { isScrubbing = false }
                    )
                }
                .testTag("now_playing_progress_bar"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.24f))
            ) {
                if (!isOffline && displayedBufferedFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(displayedBufferedFraction)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.44f))
                            .testTag("now_playing_buffer_bar")
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(displayedFraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }

        val bitrateText = when {
            bitrateKbps == null -> "-- kbps · $sampleKhz kHz"
            bitrateKbps >= 250 -> "HQ · $bitrateKbps kbps · $sampleKhz kHz"
            else -> "$bitrateKbps kbps · $sampleKhz kHz"
        }
        val tabularLabelStyle = MaterialTheme.typography.labelMedium.copy(
            fontFeatureSettings = "tnum",
            lineHeight = if (compactSpacing) 14.sp else MaterialTheme.typography.labelMedium.lineHeight
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatAppleClock(currentSec),
                style = tabularLabelStyle,
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                softWrap = false
            )
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 6.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClickQualityBadge)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("now_playing_quality_badge"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = when {
                        isOffline -> Icons.Rounded.OfflinePin
                        isCached -> Icons.Rounded.CheckCircle
                        else -> Icons.Rounded.Headphones
                    },
                    contentDescription = if (isCached && !isOffline) "Cached" else null,
                    tint = Color.White.copy(alpha = if (isCached && !isOffline) 0.90f else 0.72f),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (isOffline) "Offline · $bitrateText" else bitrateText,
                    style = tabularLabelStyle,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = if (isCached && !isOffline) 0.90f else 0.76f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "-${formatAppleClock(remainingSec)}",
                style = tabularLabelStyle,
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Single-line live synced lyric preview positioned immediately above the player progress bar.
 * Features a smooth left-to-right feathered white fill synced to the active line's timestamp window
 * and an upward vertical slide + fade transition when advancing to the next line.
 */
@Composable
private fun InlineSyncedLyricTicker(
    trackId: String,
    syncedLines: List<SyncedLyricLine>,
    lyricsOffsetMs: Long,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    compactMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }
    val progress by progressStateFlow.collectAsStateWithLifecycle()

    val effectiveTimeMs = ((progress.currentTimeSec * 1000.0).toLong() + lyricsOffsetMs).coerceAtLeast(0L)
    val durationMs = (progress.durationSec * 1000.0).toLong().coerceAtLeast(0L)

    val activeIdx = remember(syncedLines, effectiveTimeMs) {
        var found = -1
        for (i in syncedLines.indices) {
            if (syncedLines[i].timeMs <= effectiveTimeMs) found = i else break
        }
        found
    }
    val displayIdx = if (activeIdx >= 0) activeIdx else 0
    val activeLine = syncedLines.getOrNull(displayIdx) ?: return
    val displayText = activeLine.text.trim()
    if (displayText.isEmpty()) return

    val targetSweep = if (activeIdx < 0) {
        0f
    } else {
        val lineStartMs = activeLine.timeMs
        val nextStartMs = syncedLines.getOrNull(activeIdx + 1)?.timeMs
            ?: durationMs.coerceAtLeast(lineStartMs + 3500L)
        val windowMs = (nextStartMs - lineStartMs).coerceIn(800L, 12_000L)
        ((effectiveTimeMs - lineStartMs).toFloat() / windowMs.toFloat()).coerceIn(0f, 1f)
    }

    val sweepAnimatable = remember(trackId, displayIdx) { Animatable(targetSweep) }
    LaunchedEffect(targetSweep, displayIdx, reducedMotion) {
        val delta = kotlin.math.abs(targetSweep - sweepAnimatable.value)
        if (reducedMotion || delta > 0.25f || targetSweep == 0f) {
            sweepAnimatable.snapTo(targetSweep)
        } else {
            sweepAnimatable.animateTo(
                targetValue = targetSweep,
                animationSpec = tween(durationMillis = 190, easing = LinearEasing)
            )
        }
    }

    val fontSize = if (compactMode) 12.sp else 14.5.sp
    val lineHeight = if (compactMode) 15.sp else 20.sp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .clipToBounds()
            .testTag("np_inline_lyric_ticker"),
        contentAlignment = Alignment.CenterStart
    ) {
        AnimatedContent(
            targetState = displayIdx to displayText,
            transitionSpec = {
                val forward = targetState.first >= initialState.first
                val spec = if (reducedMotion) {
                    fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                } else if (forward) {
                    (slideInVertically(tween(260, easing = FastOutSlowInEasing)) { h -> h } +
                        fadeIn(tween(230, easing = FastOutSlowInEasing))) togetherWith
                        (slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { h -> -h } +
                            fadeOut(tween(180, easing = FastOutSlowInEasing)))
                } else {
                    (slideInVertically(tween(240, easing = FastOutSlowInEasing)) { h -> -h } +
                        fadeIn(tween(210, easing = FastOutSlowInEasing))) togetherWith
                        (slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { h -> h } +
                            fadeOut(tween(170, easing = FastOutSlowInEasing)))
                }
                spec using SizeTransform(clip = true)
            },
            label = "np_inline_lyric_line"
        ) { (lineIdx, text) ->
            var textWidthPx by remember(text) { mutableFloatStateOf(1f) }
            val isCurrent = lineIdx == displayIdx
            val currentSweep = if (isCurrent) sweepAnimatable.value.coerceIn(0f, 1f) else 1f

            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.1).sp
                ),
                color = Color.White,
                textAlign = TextAlign.Start,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    textWidthPx = result.size.width.toFloat().coerceAtLeast(1f)
                },
                modifier = Modifier
                    .wrapContentWidth(align = Alignment.Start)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        when {
                            currentSweep <= 0.002f -> {
                                drawRect(
                                    color = Color.White.copy(alpha = 0.46f),
                                    blendMode = BlendMode.DstIn
                                )
                            }
                            currentSweep < 0.998f -> {
                                val startFade = currentSweep.coerceIn(0.001f, 0.997f)
                                val endFade = (startFade + 0.14f * (1f - startFade)).coerceIn(startFade + 0.001f, 0.999f)
                                val maskBrush = Brush.horizontalGradient(
                                    0f to Color.White,
                                    startFade to Color.White,
                                    endFade to Color.White.copy(alpha = 0.46f),
                                    1f to Color.White.copy(alpha = 0.46f),
                                    startX = 0f,
                                    endX = textWidthPx.coerceAtLeast(1f)
                                )
                                drawRect(brush = maskBrush, blendMode = BlendMode.DstIn)
                            }
                        }
                    }
                    .testTag("np_inline_lyric_text")
            )
        }
    }
}

@Composable
private fun AppleVolumeSliderRow(
    volume: Float,
    isMuted: Boolean,
    compactSpacing: Boolean = false,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit,
    onToggleMute: () -> Unit
) {
    var barWidthPx by remember { mutableIntStateOf(1) }
    val clamped = volume.coerceIn(0f, 1f)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compactSpacing) 6.dp else 12.dp)
    ) {
        Icon(
            imageVector = if (isMuted || clamped <= 0.01f) Icons.AutoMirrored.Rounded.VolumeMute else Icons.AutoMirrored.Rounded.VolumeDown,
            contentDescription = "Mute",
            tint = Color.White.copy(alpha = 0.78f),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(20.dp)
                .clickable(onClick = onToggleMute)
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .height(22.dp)
                .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val next = (offset.x / barWidthPx.toFloat()).coerceIn(0f, 1f)
                        onVolumeChange(next)
                        onVolumeChangeFinished()
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val next = (change.position.x / barWidthPx.toFloat()).coerceIn(0f, 1f)
                            onVolumeChange(next)
                        },
                        onDragEnd = { onVolumeChangeFinished() },
                        onDragCancel = { onVolumeChangeFinished() }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.24f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = "Volume up",
            tint = Color.White.copy(alpha = 0.78f),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(20.dp)
                .clickable {
                    onVolumeChange((clamped + 0.1f).coerceAtMost(1f))
                    onVolumeChangeFinished()
                }
        )
    }
}

@Composable
private fun SegmentIconButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .widthIn(min = 48.dp, max = 62.dp)
            .fillMaxHeight()
            .padding(3.dp)
            .clip(CircleShape)
            .background(if (selected) ACTIVE_PASTEL_PILL else Color.Transparent)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) ACTIVE_PASTEL_ICON else Color.White.copy(alpha = 0.78f),
            modifier = Modifier.size(21.dp)
        )
    }
}
