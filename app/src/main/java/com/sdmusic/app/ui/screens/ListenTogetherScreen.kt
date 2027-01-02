package com.sdmusic.app.ui.screens

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.sdmusic.app.R
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.firestore.ListenTogetherParticipant
import com.sdmusic.app.data.firestore.ListenTogetherRoomDoc
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.ListenTogetherQrImage
import com.sdmusic.app.ui.components.QrCodeGenerator
import com.sdmusic.app.ui.components.QrCodeScannerDialog
import com.sdmusic.app.ui.motion.LocalSdDialogRequestDismiss
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.viewmodel.ListenTogetherUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max

private val LT_BG_TOP = Color(0xFF1A2C35)
private val LT_BG_MID = Color(0xFF0E151B)
private val LT_BG_BOTTOM = Color(0xFF0A0D10)
private val LT_BACK_BTN_BG = Color(0xFF23333C)
private val LT_BACK_BTN_BORDER = Color(0xFF394D58)
private val LT_SKY_ACCENT = Color(0xFFAADDF5)
private val LT_SKY_DARK_TEXT = Color(0xFF09161F)
private val LT_FIELD_BG = Color(0xFF1B2026)
private val LT_FIELD_BORDER = Color(0xFF2A323B)
private val LT_CARD_BG = Color(0xFF14191F)
private val LT_CARD_BORDER = Color(0xFF252E37)
private val LT_CODE_BOX_BG = Color(0xFF181D23)
private val LT_PILL_BG = Color(0xFF1E242B)
private val LT_TEXT_PRIMARY = Color(0xFFF3F6F9)
private val LT_TEXT_SECONDARY = Color(0xFFC1CBD2)
private val LT_TEXT_MUTED = Color(0xFF8C969F)
private val LT_DIVIDER = Color(0xFF262E36)
private val LT_OUTLINED_BORDER = Color(0xFF454E57)
private val LT_DOT_GREEN = Color(0xFF4ADE80)

@Composable
fun ListenTogetherScreen(
    uiState: ListenTogetherUiState,
    authState: AuthUiState,
    playerState: MusicPlayerUiState,
    progressState: PlaybackProgressState,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onConnect: () -> Unit,
    onDisplayNameChange: (String) -> Unit,
    onJoinCodeChange: (String) -> Unit,
    onCreateRoom: () -> Unit,
    onJoinRoom: () -> Unit,
    onLeaveRoom: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onDismissQrScanner: () -> Unit,
    onQrCodeScanned: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    onPreviousTrack: () -> Unit,
    onSeekToSeconds: (Double) -> Unit,
    onResyncGuest: () -> Unit,
    onPauseGuestSync: () -> Unit = {},
    onResumeGuestSync: () -> Unit = {},
    onRemoveParticipant: (String, String) -> Unit = { _, _ -> },
    onPromoteToHost: (String, String) -> Unit = { _, _ -> },
    onOpenNowPlaying: () -> Unit,
    onBrowseMusic: () -> Unit,
    onCopyCodeNotice: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val useNavRail = LocalUseNavigationRail.current
    var showListenersDialog by remember { mutableStateOf(false) }
    var showEndRoomConfirmDialog by remember { mutableStateOf(false) }
    var showLeaveRoomConfirmDialog by remember { mutableStateOf(false) }
    var participantPendingRemove by remember { mutableStateOf<ListenTogetherParticipant?>(null) }
    LaunchedEffect(uiState.isInRoom, uiState.isHost) {
        if (!uiState.isInRoom) {
            showEndRoomConfirmDialog = false
            showLeaveRoomConfirmDialog = false
            participantPendingRemove = null
        } else if (!uiState.isHost) {
            showEndRoomConfirmDialog = false
            participantPendingRemove = null
        }
    }
    val backdropBrush = remember {
        Brush.verticalGradient(
            0.0f to LT_BG_TOP,
            0.22f to LT_BG_MID,
            0.55f to LT_BG_BOTTOM,
            1.0f to LT_BG_BOTTOM
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backdropBrush)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .imePadding()
        ) {
            val responsive = remember(maxWidth, maxHeight) {
                calculateResponsiveSpec(maxWidth, maxHeight)
            }
            val useTwoColumn = (responsive.isLandscape && maxWidth >= 600.dp) || responsive.isMediumOrExpanded
            val outerHPad = responsive.horizontalMargin
            val cardPad = if (responsive.isNarrow) 12.dp else 14.dp
            val maxContentW = if (useTwoColumn) {
                responsive.contentMaxWidth.coerceAtMost(980.dp)
            } else {
                responsive.detailMaxWidth
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = outerHPad),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = maxContentW)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.Top
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Circular back button matching screenshot
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(LT_BACK_BTN_BG)
                                    .border(1.dp, LT_BACK_BTN_BORDER, CircleShape)
                                    .clickable(onClick = onBack)
                                    .testTag("listen_together_back_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = stringResource(R.string.cd_back),
                                    tint = LT_TEXT_PRIMARY,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            Text(
                                text = stringResource(R.string.listen_together_title),
                                color = LT_TEXT_PRIMARY,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )

                            if (uiState.isInRoom) {
                                val leaveContentDescription = if (uiState.isHost) {
                                    stringResource(R.string.listen_together_end_room)
                                } else {
                                    stringResource(R.string.listen_together_leave_room)
                                }
                                Surface(
                                    onClick = {
                                        if (uiState.isHost) {
                                            showEndRoomConfirmDialog = true
                                        } else {
                                            showLeaveRoomConfirmDialog = true
                                        }
                                    },
                                    shape = CircleShape,
                                    color = Color(0xFF211216),
                                    border = BorderStroke(1.2.dp, Color(0xFF6B3139)),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("listen_together_leave_room_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                                            contentDescription = leaveContentDescription,
                                            tint = Color(0xFFFCA5A5),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        ConnectionStatusRow(
                            uiState = uiState,
                            authState = authState,
                            onConnect = onConnect,
                            onShowListeners = { showListenersDialog = true }
                        )

                        uiState.errorMessage?.let { err ->
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFF2D161A),
                                border = BorderStroke(1.dp, Color(0xFF6B2A33)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("listen_together_error_banner")
                            ) {
                                Text(
                                    text = err,
                                    color = Color(0xFFFCA5A5),
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }

                        if (uiState.errorMessage == null && !uiState.statusNote.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF15252E),
                                border = BorderStroke(1.dp, Color(0xFF2A4554)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = uiState.statusNote,
                                    color = LT_SKY_ACCENT,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        AnimatedContent(
                            targetState = uiState.isInRoom,
                            transitionSpec = {
                                (fadeIn(tween(180)) togetherWith fadeOut(tween(120)))
                                    .using(SizeTransform(clip = false) { _, _ -> snap() })
                            },
                            label = "listen_together_mode"
                        ) { inRoom ->
                            if (inRoom && uiState.roomDoc != null) {
                                ActiveRoomContent(
                                    room = uiState.roomDoc,
                                    uiState = uiState,
                                    playerState = playerState,
                                    progressState = progressState,
                                    cardPadding = cardPad,
                                    useTwoColumn = useTwoColumn,
                                    onTogglePlayPause = onTogglePlayPause,
                                    onNextTrack = onNextTrack,
                                    onPreviousTrack = onPreviousTrack,
                                    onSeekToSeconds = onSeekToSeconds,
                                    onResyncGuest = onResyncGuest,
                                    onPauseGuestSync = onPauseGuestSync,
                                    onResumeGuestSync = onResumeGuestSync,
                                    onOpenNowPlaying = onOpenNowPlaying,
                                    onBrowseMusic = onBrowseMusic,
                                    onCopyCode = { copiedCode ->
                                        onCopyCodeNotice("Room code $copiedCode copied")
                                    },
                                    onShareRoom = { sharePayload, code ->
                                        scope.launch {
                                            shareListenTogetherQrInvite(
                                                context = context,
                                                sharePayload = sharePayload,
                                                roomCode = code
                                            )
                                        }
                                    }
                                )
                            } else {
                                LobbyFormContent(
                                    uiState = uiState,
                                    isNarrow = responsive.isNarrow,
                                    useTwoColumn = useTwoColumn,
                                    onDisplayNameChange = onDisplayNameChange,
                                    onJoinCodeChange = onJoinCodeChange,
                                    onCreateRoom = onCreateRoom,
                                    onJoinRoom = onJoinRoom,
                                    onOpenQrScanner = onOpenQrScanner
                                )
                            }
                        }
                    }

                    // Bottom disclaimer + navigation bar clearance
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                top = 22.dp,
                                bottom = if (hasMiniPlayer) 96.dp else 20.dp
                            )
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    ) {
                        Text(
                            text = stringResource(R.string.listen_together_leave_warning),
                            color = LT_TEXT_SECONDARY.copy(alpha = 0.88f),
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }
                }
            }
        }

        if (uiState.isQrScannerOpen) {
            QrCodeScannerDialog(
                onCodeScanned = onQrCodeScanned,
                onDismiss = onDismissQrScanner,
                inShell = useNavRail
            )
        }
    }

    if (showListenersDialog && uiState.isInRoom) {
        ListenersPopupDialog(
            participants = uiState.participants,
            currentUid = authState.user?.id,
            isHostViewer = uiState.isHost,
            onRemoveParticipant = { uid, name ->
                participantPendingRemove = uiState.participants.firstOrNull { it.uid == uid }
                    ?: ListenTogetherParticipant(uid = uid, displayName = name, role = "guest")
            },
            onPromoteToHost = onPromoteToHost,
            onDismiss = { showListenersDialog = false }
        )
    }

    participantPendingRemove?.let { target ->
        SdAnimatedAlertDialog(
            onDismissRequest = { participantPendingRemove = null },
            containerColor = LT_CARD_BG,
            titleContentColor = LT_TEXT_PRIMARY,
            textContentColor = LT_TEXT_SECONDARY,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.testTag("listen_together_remove_participant_dialog"),
            title = {
                Text(
                    text = stringResource(R.string.listen_together_remove_participant_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.listen_together_remove_participant_body,
                        target.displayName.ifBlank { "this listener" }
                    ),
                    color = LT_TEXT_SECONDARY,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        participantPendingRemove = null
                        onRemoveParticipant(target.uid, target.displayName)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("listen_together_confirm_remove_participant_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_remove_action),
                        color = Color(0xFFFCA5A5),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = { requestDismiss?.invoke() ?: run { participantPendingRemove = null } },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("listen_together_cancel_remove_participant_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_cancel_action),
                        color = LT_SKY_ACCENT,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }

    if (showLeaveRoomConfirmDialog && uiState.isInRoom && !uiState.isHost) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showLeaveRoomConfirmDialog = false },
            containerColor = LT_CARD_BG,
            titleContentColor = LT_TEXT_PRIMARY,
            textContentColor = LT_TEXT_SECONDARY,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.testTag("listen_together_leave_room_dialog"),
            title = {
                Text(
                    text = stringResource(R.string.listen_together_leave_room_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.listen_together_leave_room_body),
                    color = LT_TEXT_SECONDARY,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLeaveRoomConfirmDialog = false
                        onLeaveRoom()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("listen_together_confirm_leave_room_button")
                ) {
                    Text(
                        text = stringResource(R.string.listen_together_leave_room),
                        color = Color(0xFFFCA5A5),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = { requestDismiss?.invoke() ?: run { showLeaveRoomConfirmDialog = false } },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("listen_together_cancel_leave_room_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_cancel_action),
                        color = LT_SKY_ACCENT,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }

    if (showEndRoomConfirmDialog && uiState.isInRoom && uiState.isHost) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showEndRoomConfirmDialog = false },
            containerColor = LT_CARD_BG,
            titleContentColor = LT_TEXT_PRIMARY,
            textContentColor = LT_TEXT_SECONDARY,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.testTag("listen_together_end_room_dialog"),
            title = {
                Text(
                    text = "End room?",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = "Everyone in this room will be disconnected and playback sync will stop.",
                    color = LT_TEXT_SECONDARY,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEndRoomConfirmDialog = false
                        onLeaveRoom()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("listen_together_confirm_end_room_button")
                ) {
                    Text(
                        text = stringResource(R.string.listen_together_end_room),
                        color = Color(0xFFFCA5A5),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = { requestDismiss?.invoke() ?: run { showEndRoomConfirmDialog = false } },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("listen_together_cancel_end_room_button")
                ) {
                    Text(
                        text = "Cancel",
                        color = LT_SKY_ACCENT,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }
}

@Composable
private fun ConnectionStatusRow(
    uiState: ListenTogetherUiState,
    authState: AuthUiState,
    onConnect: () -> Unit,
    onShowListeners: () -> Unit
) {
    val user = authState.user
    val isSignedIn = user != null && user.id.isNotBlank()
    val dotColor = when {
        uiState.isConnectingAuth || uiState.isBusy -> LT_SKY_ACCENT
        uiState.isInRoom || isSignedIn -> LT_DOT_GREEN
        else -> LT_TEXT_MUTED
    }
    val statusTitle = when {
        uiState.isConnectingAuth -> "Connecting..."
        uiState.isHost -> "Connected · Host"
        uiState.isGuest && uiState.isGuestSyncPaused -> "Connected · Sync paused"
        uiState.isGuest -> "Connected · Listener"
        isSignedIn -> stringResource(R.string.listen_together_connected)
        else -> stringResource(R.string.listen_together_not_connected)
    }
    val statusSubtitle = when {
        uiState.isInRoom -> "Room ${uiState.roomCode} · ${uiState.participants.size}/${ListenTogetherRoomDoc.MAX_PARTICIPANTS} listening"
        isSignedIn -> "${user?.displayName?.ifBlank { user.email }.orEmpty()} · Ready"
        else -> stringResource(R.string.listen_together_server_subtitle)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = statusTitle,
                    color = LT_TEXT_PRIMARY,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!uiState.isInRoom) {
                    Text(
                        text = statusSubtitle,
                        color = LT_TEXT_MUTED,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (uiState.isInRoom) {
            Surface(
                onClick = onShowListeners,
                shape = CircleShape,
                color = LT_PILL_BG,
                border = BorderStroke(1.dp, LT_FIELD_BORDER),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("listen_together_listeners_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = "View listeners",
                        tint = LT_SKY_ACCENT,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = uiState.participants.size.toString(),
                        color = LT_TEXT_PRIMARY,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        } else {
            TextButton(
                onClick = onConnect,
                enabled = !uiState.isConnectingAuth && !authState.isLoading,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("listen_together_connect_button")
            ) {
                if (uiState.isConnectingAuth || authState.isLoading) {
                    CircularProgressIndicator(
                        color = LT_SKY_ACCENT,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        text = if (isSignedIn) "Account" else stringResource(R.string.listen_together_connect),
                        color = LT_SKY_ACCENT,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun LobbyFormContent(
    uiState: ListenTogetherUiState,
    isNarrow: Boolean,
    useTwoColumn: Boolean = false,
    onDisplayNameChange: (String) -> Unit,
    onJoinCodeChange: (String) -> Unit,
    onCreateRoom: () -> Unit,
    onJoinRoom: () -> Unit,
    onOpenQrScanner: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var nameFocused by remember { mutableStateOf(false) }

    val hostCreateSection: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.listen_together_display_name),
                    color = LT_TEXT_PRIMARY,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Text(
                    text = stringResource(R.string.listen_together_required),
                    color = LT_TEXT_MUTED,
                    fontSize = 14.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(LT_FIELD_BG)
                    .border(
                        width = if (nameFocused) 1.5.dp else 1.dp,
                        color = if (nameFocused) LT_SKY_ACCENT else LT_FIELD_BORDER,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                BasicTextField(
                    value = uiState.displayName,
                    onValueChange = onDisplayNameChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = LT_TEXT_PRIMARY,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(LT_SKY_ACCENT),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { nameFocused = it.isFocused }
                        .testTag("listen_together_display_name_input"),
                    decorationBox = { innerTextField ->
                        if (uiState.displayName.isEmpty()) {
                            Text(
                                text = "Enter your name",
                                color = LT_TEXT_MUTED.copy(alpha = 0.55f),
                                fontSize = 15.sp
                            )
                        }
                        innerTextField()
                    }
                )
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.listen_together_display_name_hint),
                color = LT_TEXT_SECONDARY.copy(alpha = 0.9f),
                fontSize = 13.sp
            )

            Spacer(Modifier.height(22.dp))

            Button(
                onClick = {
                    focusManager.clearFocus()
                    onCreateRoom()
                },
                enabled = !uiState.isBusy && !uiState.isConnectingAuth,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LT_SKY_ACCENT,
                    contentColor = LT_SKY_DARK_TEXT,
                    disabledContainerColor = LT_SKY_ACCENT.copy(alpha = 0.6f),
                    disabledContentColor = LT_SKY_DARK_TEXT
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("listen_together_create_room_button")
            ) {
                if (uiState.isBusy) {
                    CircularProgressIndicator(
                        color = LT_SKY_DARK_TEXT,
                        strokeWidth = 2.2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.listen_together_create_room),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    val joinRoomSection: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    thickness = 1.dp,
                    color = LT_DIVIDER
                )
                Text(
                    text = stringResource(R.string.listen_together_or_join),
                    color = LT_TEXT_MUTED,
                    fontSize = 14.sp
                )
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    thickness = 1.dp,
                    color = LT_DIVIDER
                )
            }

            Spacer(Modifier.height(22.dp))

            RoomCodeOtpInput(
                code = uiState.joinCodeInput,
                isNarrow = isNarrow,
                onCodeChange = onJoinCodeChange,
                onSubmit = {
                    focusManager.clearFocus()
                    onJoinRoom()
                }
            )

            Spacer(Modifier.height(18.dp))

            Surface(
                onClick = {
                    focusManager.clearFocus()
                    onOpenQrScanner()
                },
                shape = CircleShape,
                color = LT_PILL_BG,
                border = BorderStroke(1.dp, LT_FIELD_BORDER),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("listen_together_scan_qr_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = LT_SKY_ACCENT,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = stringResource(R.string.listen_together_scan_qr),
                        color = LT_TEXT_PRIMARY,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            OutlinedButton(
                onClick = {
                    focusManager.clearFocus()
                    onJoinRoom()
                },
                enabled = !uiState.isBusy && !uiState.isConnectingAuth,
                shape = CircleShape,
                border = BorderStroke(1.2.dp, LT_OUTLINED_BORDER),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = LT_TEXT_PRIMARY,
                    disabledContentColor = LT_TEXT_MUTED
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("listen_together_join_room_button")
            ) {
                Text(
                    text = stringResource(R.string.listen_together_join_room),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (useTwoColumn) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(modifier = Modifier.weight(1f)) { hostCreateSection() }
            Box(modifier = Modifier.weight(1f)) { joinRoomSection() }
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            hostCreateSection()
            Spacer(Modifier.height(24.dp))
            joinRoomSection()
        }
    }
}

@Composable
private fun RoomCodeOtpInput(
    code: String,
    isNarrow: Boolean,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    var isFocused by remember { mutableStateOf(false) }
    val activeSlotIndex = code.length.coerceIn(0, ListenTogetherRoomDoc.ROOM_CODE_LENGTH - 1)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { focusRequester.requestFocus() },
        contentAlignment = Alignment.Center
    ) {
        // Hidden interactive BasicTextField handling real keyboard input, paste, and IME done
        BasicTextField(
            value = code,
            onValueChange = { next ->
                onCodeChange(next)
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier
                .matchParentSize()
                .alpha(0.01f)
                .focusRequester(focusRequester)
                .onFocusChanged { isFocused = it.isFocused }
                .testTag("listen_together_code_input"),
            cursorBrush = SolidColor(Color.Transparent)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 4.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (index in 0 until ListenTogetherRoomDoc.ROOM_CODE_LENGTH) {
                val charAt = code.getOrNull(index)
                val isCurrentSlot = isFocused && index == activeSlotIndex ||
                    (!isFocused && index == 0 && code.isEmpty())
                val borderColor = when {
                    isCurrentSlot -> LT_SKY_ACCENT
                    charAt != null -> Color(0xFF42525E)
                    else -> LT_FIELD_BORDER
                }
                val borderWidth = if (isCurrentSlot) 1.6.dp else 1.dp

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(if (isNarrow) 48.dp else 56.dp)
                        .clip(RoundedCornerShape(if (isNarrow) 10.dp else 14.dp))
                        .background(LT_CODE_BOX_BG)
                        .border(borderWidth, borderColor, RoundedCornerShape(if (isNarrow) 10.dp else 14.dp))
                        .clickable { focusRequester.requestFocus() },
                    contentAlignment = Alignment.Center
                ) {
                    if (charAt != null) {
                        Text(
                            text = charAt.toString(),
                            color = LT_TEXT_PRIMARY,
                            fontSize = if (isNarrow) 15.sp else 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveRoomContent(
    room: ListenTogetherRoomDoc,
    uiState: ListenTogetherUiState,
    playerState: MusicPlayerUiState,
    progressState: PlaybackProgressState,
    cardPadding: androidx.compose.ui.unit.Dp,
    useTwoColumn: Boolean = false,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    onPreviousTrack: () -> Unit,
    onSeekToSeconds: (Double) -> Unit,
    onResyncGuest: () -> Unit,
    onPauseGuestSync: () -> Unit = {},
    onResumeGuestSync: () -> Unit = {},
    onOpenNowPlaying: () -> Unit,
    onBrowseMusic: () -> Unit,
    onCopyCode: (String) -> Unit,
    onShareRoom: (String, String) -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val roomCode = room.resolvedRoomCode()
    val formattedCode = remember(roomCode) {
        if (roomCode.length == 8) "${roomCode.substring(0, 4)} ${roomCode.substring(4)}" else roomCode
    }
    val sharePayload = remember(roomCode) { ListenTogetherRoomDoc.buildSharePayload(roomCode) }
    var isRoomCardExpanded by remember(roomCode) { mutableStateOf(false) }
    val roomCardArrowRotation by animateFloatAsState(
        targetValue = if (isRoomCardExpanded) 180f else 0f,
        label = "room_card_arrow_rotation"
    )
    val hostTrack = room.toTrackOrNull()
    val guestParticipants = remember(uiState.participants, room.hostUid) {
        uiState.participants.filter {
            it.uid.isNotBlank() && it.uid != room.hostUid && it.role != "admin"
        }
    }
    val hasAnyListenerInRoom = remember(guestParticipants, room.participantUids, room.hostUid) {
        guestParticipants.isNotEmpty() || room.participantUids.any { it.isNotBlank() && it != room.hostUid }
    }
    val hasActiveSyncedListener = remember(guestParticipants, room.participantUids, room.hostUid) {
        if (guestParticipants.isNotEmpty()) {
            guestParticipants.any { !it.syncPaused }
        } else {
            room.participantUids.any { it.isNotBlank() && it != room.hostUid }
        }
    }
    val isHostWaitingForListeners = uiState.isHost && !hasActiveSyncedListener
    val isHostAllListenersPaused = isHostWaitingForListeners && hasAnyListenerInRoom
    val isGuestSyncPaused = uiState.isGuest && uiState.isGuestSyncPaused
    val syncedTrack = if (uiState.isGuest && !isGuestSyncPaused) {
        hostTrack ?: playerState.activeTrack
    } else {
        playerState.activeTrack ?: hostTrack
    }
    val canControlPlayback = (uiState.isHost && hasActiveSyncedListener) || isGuestSyncPaused
    val showPlaybackControlsSection = uiState.isHost || isGuestSyncPaused
    val showHostTransportButtons = uiState.isHost
    val playbackControlsEnabled = canControlPlayback

    val roomCodeCard: @Composable () -> Unit = {
        // Room Code + QR Card (collapsible via dropdown icon)
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = LT_CARD_BG,
            border = BorderStroke(1.dp, LT_CARD_BORDER),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("listen_together_room_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(cardPadding),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { isRoomCardExpanded = !isRoomCardExpanded }
                        .testTag("listen_together_room_card_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Room code",
                            color = LT_TEXT_MUTED,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (!isRoomCardExpanded) {
                            Text(
                                text = formattedCode,
                                color = LT_TEXT_PRIMARY,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.5.sp
                            )
                        }
                    }
                    IconButton(
                        onClick = { isRoomCardExpanded = !isRoomCardExpanded },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (isRoomCardExpanded) "Hide room QR card" else "Show room QR card",
                            tint = LT_SKY_ACCENT,
                            modifier = Modifier
                                .size(26.dp)
                                .rotate(roomCardArrowRotation)
                        )
                    }
                }

                AnimatedVisibility(
                    visible = isRoomCardExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = formattedCode,
                            color = LT_TEXT_PRIMARY,
                            fontSize = if (cardPadding <= 14.dp) 24.sp else 30.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = if (cardPadding <= 14.dp) 1.8.sp else 3.sp,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("listen_together_active_code_text")
                        )

                        ListenTogetherQrImage(
                            payload = sharePayload,
                            size = 172.dp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(roomCode))
                                    onCopyCode(roomCode)
                                },
                                shape = CircleShape,
                                color = LT_PILL_BG,
                                border = BorderStroke(1.dp, LT_FIELD_BORDER),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("listen_together_copy_code_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = null,
                                        tint = LT_SKY_ACCENT,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Copy code",
                                        color = LT_TEXT_PRIMARY,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Surface(
                                onClick = { onShareRoom(sharePayload, roomCode) },
                                shape = CircleShape,
                                color = LT_SKY_ACCENT,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("listen_together_share_room_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = null,
                                        tint = LT_SKY_DARK_TEXT,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Share invite",
                                        color = LT_SKY_DARK_TEXT,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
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

    val playbackCard: @Composable () -> Unit = {
        // Live Synced Playback Card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = if (isHostWaitingForListeners) LT_CARD_BG.copy(alpha = 0.72f) else LT_CARD_BG,
            border = BorderStroke(
                1.dp,
                if (isHostWaitingForListeners) LT_CARD_BORDER.copy(alpha = 0.6f) else LT_CARD_BORDER
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("listen_together_playback_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(cardPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            isHostAllListenersPaused -> "LISTENERS PAUSED SYNC"
                            isHostWaitingForListeners -> "WAITING FOR LISTENERS"
                            isGuestSyncPaused -> "SYNC PAUSED"
                            room.playing || playerState.isPlaying -> "NOW SYNCING"
                            else -> "PAUSED"
                        },
                        color = when {
                            isHostAllListenersPaused -> LT_SKY_ACCENT
                            isHostWaitingForListeners -> LT_TEXT_MUTED
                            isGuestSyncPaused -> LT_SKY_ACCENT
                            room.playing || playerState.isPlaying -> LT_DOT_GREEN
                            else -> LT_TEXT_MUTED
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                    )
                    if (uiState.isGuest && !isGuestSyncPaused) {
                        Surface(
                            onClick = onResyncGuest,
                            shape = CircleShape,
                            color = LT_PILL_BG,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("listen_together_resync_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = "Resync with host",
                                    tint = LT_SKY_ACCENT,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Resync",
                                    color = LT_TEXT_PRIMARY,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                if (syncedTrack != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !isHostWaitingForListeners, onClick = onOpenNowPlaying)
                            .alpha(if (isHostWaitingForListeners) 0.45f else 1f)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ArtworkImage(
                            url = syncedTrack.thumbnail,
                            contentDescription = syncedTrack.title,
                            shape = ArtworkShape.ROUNDED,
                            modifier = Modifier.size(56.dp),
                            decodeSizePx = 192
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = syncedTrack.title,
                                color = LT_TEXT_PRIMARY,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = syncedTrack.artist,
                                color = LT_TEXT_SECONDARY,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val progressMatchesSyncedTrack = playerState.activeTrack?.videoId == syncedTrack.videoId
                    val effectiveProgressDurationSec = if (progressMatchesSyncedTrack) progressState.durationSec else 0.0
                    val effectiveProgressPosSec = if (progressMatchesSyncedTrack) {
                        progressState.currentTimeSec
                    } else {
                        room.positionMs.coerceAtLeast(0L) / 1000.0
                    }
                    val rawTotalSec = max(
                        effectiveProgressDurationSec,
                        (syncedTrack.durationSeconds ?: 0).toDouble()
                    )
                    var stableTotalSec by remember(syncedTrack.videoId) {
                        mutableDoubleStateOf(rawTotalSec)
                    }
                    if (rawTotalSec > 0.0) {
                        stableTotalSec = rawTotalSec
                    }
                    var isDraggingSlider by remember(syncedTrack.videoId) { mutableStateOf(false) }
                    var sliderDragSec by remember(syncedTrack.videoId) { mutableFloatStateOf(0f) }
                    var pendingSeekTargetSec by remember(syncedTrack.videoId) { mutableStateOf<Double?>(null) }
                    var pendingSeekSetElapsedMs by remember(syncedTrack.videoId) { mutableLongStateOf(0L) }
                    LaunchedEffect(pendingSeekTargetSec, effectiveProgressPosSec) {
                        val target = pendingSeekTargetSec ?: return@LaunchedEffect
                        if (abs(effectiveProgressPosSec - target) <= 1.2) {
                            pendingSeekTargetSec = null
                            return@LaunchedEffect
                        }
                        val elapsed = SystemClock.uptimeMillis() - pendingSeekSetElapsedMs
                        val remaining = (900L - elapsed).coerceAtLeast(0L)
                        if (remaining > 0L) {
                            delay(remaining)
                        }
                        pendingSeekTargetSec = null
                    }
                    val hasKnownDuration = stableTotalSec > 0.0
                    val safeMaxSec = max(stableTotalSec, 1.0)
                    val sliderValueRange = 0f..safeMaxSec.toFloat()
                    val pendingSeekSnapshot = pendingSeekTargetSec
                    val curSec = when {
                        !hasKnownDuration -> 0.0
                        isDraggingSlider && playbackControlsEnabled ->
                            sliderDragSec.toDouble().coerceIn(0.0, safeMaxSec)
                        pendingSeekSnapshot != null ->
                            pendingSeekSnapshot.coerceIn(0.0, safeMaxSec)
                        else -> effectiveProgressPosSec.coerceIn(0.0, safeMaxSec)
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (isHostWaitingForListeners) 0.45f else 1f)
                    ) {
                        Slider(
                            value = curSec.toFloat(),
                            onValueChange = { nextSec ->
                                if (playbackControlsEnabled && hasKnownDuration) {
                                    isDraggingSlider = true
                                    sliderDragSec = nextSec
                                }
                            },
                            onValueChangeFinished = {
                                if (playbackControlsEnabled && hasKnownDuration && isDraggingSlider) {
                                    val seekTarget = sliderDragSec.toDouble().coerceIn(0.0, safeMaxSec)
                                    pendingSeekTargetSec = seekTarget
                                    pendingSeekSetElapsedMs = SystemClock.uptimeMillis()
                                    onSeekToSeconds(seekTarget)
                                }
                                isDraggingSlider = false
                            },
                            enabled = playbackControlsEnabled && hasKnownDuration,
                            valueRange = sliderValueRange,
                            colors = SliderDefaults.colors(
                                thumbColor = LT_SKY_ACCENT,
                                activeTrackColor = LT_SKY_ACCENT,
                                inactiveTrackColor = LT_DIVIDER,
                                disabledThumbColor = LT_SKY_ACCENT.copy(alpha = if (hasKnownDuration) 0.7f else 0.35f),
                                disabledActiveTrackColor = LT_SKY_ACCENT.copy(alpha = if (hasKnownDuration) 0.7f else 0.35f),
                                disabledInactiveTrackColor = LT_DIVIDER
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("listen_together_seek_slider")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (hasKnownDuration) formatDurationMmSs(curSec) else "0:00",
                                color = LT_TEXT_MUTED,
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                            Text(
                                text = if (hasKnownDuration) formatDurationMmSs(stableTotalSec) else "--:--",
                                color = LT_TEXT_MUTED,
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }

                    if (showPlaybackControlsSection) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (isHostWaitingForListeners) 0.42f else 1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (showHostTransportButtons) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = onPreviousTrack,
                                        enabled = playbackControlsEnabled,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("listen_together_host_prev_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SkipPrevious,
                                            contentDescription = "Previous track",
                                            tint = LT_TEXT_PRIMARY,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }

                                    Surface(
                                        onClick = onTogglePlayPause,
                                        enabled = playbackControlsEnabled,
                                        shape = CircleShape,
                                        color = LT_SKY_ACCENT,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .testTag("listen_together_host_play_pause_button")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (playerState.streamLoading || playerState.isBuffering) {
                                                CircularProgressIndicator(
                                                    color = LT_SKY_DARK_TEXT,
                                                    strokeWidth = 2.5.dp,
                                                    modifier = Modifier.size(24.dp)
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                    contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                                                    tint = LT_SKY_DARK_TEXT,
                                                    modifier = Modifier.size(30.dp)
                                                )
                                            }
                                        }
                                    }

                                    IconButton(
                                        onClick = onNextTrack,
                                        enabled = playbackControlsEnabled,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("listen_together_host_next_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SkipNext,
                                            contentDescription = "Next track",
                                            tint = LT_TEXT_PRIMARY,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                            }

                            TextButton(
                                onClick = onBrowseMusic,
                                enabled = playbackControlsEnabled,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("listen_together_host_choose_song_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = LT_SKY_ACCENT,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Choose another song to play",
                                    color = LT_SKY_ACCENT,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (isHostWaitingForListeners) {
                            Text(
                                text = if (isHostAllListenersPaused) {
                                    "All listeners have paused sync. Playback controls activate once a listener resumes sync."
                                } else {
                                    "Waiting for a listener to join. Playback controls activate once a listener joins the room."
                                },
                                color = LT_TEXT_SECONDARY,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("listen_together_host_waiting_message")
                            )
                        }
                    } else {
                        Text(
                            text = if (playerState.streamLoading) {
                                "Loading Host's track..."
                            } else {
                                "Only the Host controls playback."
                            },
                            color = LT_TEXT_MUTED,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 20.dp)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = when {
                                isHostAllListenersPaused -> "All listeners have paused sync. Playback controls activate once a listener resumes sync."
                                isHostWaitingForListeners -> "No listeners in this room yet. Playback controls activate once a listener joins the room."
                                uiState.isHost -> "No song playing yet. Pick any song and it will play on every listener's device."
                                isGuestSyncPaused -> "Sync is paused. You can browse and play any song freely."
                                else -> "Waiting for ${room.hostName} to play a song..."
                            },
                            color = LT_TEXT_SECONDARY,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center,
                            modifier = if (isHostWaitingForListeners) {
                                Modifier.testTag("listen_together_host_waiting_message")
                            } else {
                                Modifier
                            }
                        )
                        if (showPlaybackControlsSection) {
                            Surface(
                                onClick = onBrowseMusic,
                                enabled = playbackControlsEnabled,
                                shape = CircleShape,
                                color = LT_SKY_ACCENT,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .alpha(if (isHostWaitingForListeners) 0.42f else 1f)
                                    .testTag("listen_together_host_browse_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = LT_SKY_DARK_TEXT,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Browse songs",
                                        color = LT_SKY_DARK_TEXT,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
                if (uiState.isGuest) {
                    if (isGuestSyncPaused && hostTrack != null && hostTrack.videoId != playerState.activeTrack?.videoId) {
                        Text(
                            text = "Host is playing: ${hostTrack.title}",
                            color = LT_TEXT_MUTED,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Surface(
                        onClick = if (isGuestSyncPaused) onResumeGuestSync else onPauseGuestSync,
                        shape = CircleShape,
                        color = if (isGuestSyncPaused) LT_SKY_ACCENT else LT_PILL_BG,
                        border = if (isGuestSyncPaused) null else BorderStroke(1.dp, LT_FIELD_BORDER),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("listen_together_pause_resume_sync_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isGuestSyncPaused) Icons.Rounded.Sync else Icons.Rounded.Pause,
                                contentDescription = if (isGuestSyncPaused) "Resume Sync" else "Pause Sync",
                                tint = if (isGuestSyncPaused) LT_SKY_DARK_TEXT else LT_SKY_ACCENT,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isGuestSyncPaused) "Resume Sync" else "Pause Sync",
                                color = if (isGuestSyncPaused) LT_SKY_DARK_TEXT else LT_TEXT_PRIMARY,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (isGuestSyncPaused) {
                        Text(
                            text = "Sync paused — you can use the app freely without leaving the room.",
                            color = LT_TEXT_MUTED,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    if (useTwoColumn) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(modifier = Modifier.weight(0.92f)) { roomCodeCard() }
            Box(modifier = Modifier.weight(1.08f)) { playbackCard() }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            roomCodeCard()
            playbackCard()
        }
    }
}

@Composable
private fun ListenersPopupDialog(
    participants: List<ListenTogetherParticipant>,
    currentUid: String?,
    isHostViewer: Boolean,
    onRemoveParticipant: (String, String) -> Unit,
    onPromoteToHost: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    SdAnimatedAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LT_CARD_BG,
        titleContentColor = LT_TEXT_PRIMARY,
        textContentColor = LT_TEXT_SECONDARY,
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.testTag("listen_together_listeners_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Groups,
                    contentDescription = null,
                    tint = LT_SKY_ACCENT,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Listeners (${participants.size}/${ListenTogetherRoomDoc.MAX_PARTICIPANTS})",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            if (participants.isEmpty()) {
                Text(
                    text = "No listeners in this room yet.",
                    color = LT_TEXT_MUTED,
                    fontSize = 14.sp
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    participants.forEach { member ->
                        ParticipantRow(
                            participant = member,
                            isYou = currentUid != null && member.uid == currentUid,
                            isHostViewer = isHostViewer,
                            onPromoteToHost = { onPromoteToHost(member.uid, member.displayName) },
                            onRemove = { onRemoveParticipant(member.uid, member.displayName) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            TextButton(
                onClick = { requestDismiss?.invoke() ?: onDismiss() },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = "Close",
                    color = LT_SKY_ACCENT,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}

internal suspend fun shareListenTogetherQrInvite(
    context: Context,
    sharePayload: String,
    roomCode: String
) {
    val shareText = "Join my Listen Together room on SD Music!\nRoom Code: $roomCode\n$sharePayload"
    val qrUri = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = QrCodeGenerator.generateBitmap(
                content = sharePayload,
                sizePx = 640,
                margin = 3
            ) ?: return@runCatching null
            val dir = File(context.cacheDir, "shared_qr").apply { mkdirs() }
            val safeCode = roomCode.filter { it.isLetterOrDigit() }.ifBlank { "room" }
            val outFile = File(dir, "listen_together_$safeCode.png")
            FileOutputStream(outFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            bitmap.recycle()
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
        }.getOrNull()
    }

    val intent = if (qrUri != null) {
        Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, qrUri)
            putExtra(Intent.EXTRA_TEXT, shareText)
            clipData = ClipData.newRawUri("Listen Together QR Code", qrUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
    }
    val chooser = Intent.createChooser(intent, "Share Listen Together Invite")
    if (qrUri != null) {
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(chooser) }
}

@Composable
private fun ParticipantRow(
    participant: ListenTogetherParticipant,
    isYou: Boolean,
    isHostViewer: Boolean = false,
    onPromoteToHost: () -> Unit = {},
    onRemove: () -> Unit = {}
) {
    val isAdmin = participant.role == "admin"
    val initial = participant.displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "L"

    if (!isAdmin && isHostViewer) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = LT_PILL_BG,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = initial,
                            color = LT_TEXT_PRIMARY,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (isYou) "${participant.displayName} (You)" else participant.displayName,
                        color = LT_TEXT_PRIMARY,
                        fontSize = 14.sp,
                        fontWeight = if (isYou) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (participant.syncPaused) {
                        Text(
                            text = "Sync paused",
                            color = LT_SKY_ACCENT,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onPromoteToHost,
                    shape = CircleShape,
                    color = LT_SKY_ACCENT.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, LT_SKY_ACCENT.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("listen_together_promote_participant_${participant.uid}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.listen_together_make_host),
                            color = LT_SKY_ACCENT,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Surface(
                    onClick = onRemove,
                    shape = CircleShape,
                    color = Color(0xFF2D161A),
                    border = BorderStroke(1.dp, Color(0xFF6B3139)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("listen_together_remove_participant_${participant.uid}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "Remove",
                            color = Color(0xFFFCA5A5),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isAdmin) LT_SKY_ACCENT.copy(alpha = 0.2f) else LT_PILL_BG,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = initial,
                            color = if (isAdmin) LT_SKY_ACCENT else LT_TEXT_PRIMARY,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (isYou) "${participant.displayName} (You)" else participant.displayName,
                        color = LT_TEXT_PRIMARY,
                        fontSize = 14.sp,
                        fontWeight = if (isYou) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!isAdmin && participant.syncPaused) {
                        Text(
                            text = "Sync paused",
                            color = LT_SKY_ACCENT,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }

            Surface(
                shape = CircleShape,
                color = if (isAdmin) LT_SKY_ACCENT.copy(alpha = 0.16f) else LT_PILL_BG
            ) {
                Text(
                    text = if (isAdmin) "Host" else "Listener",
                    color = if (isAdmin) LT_SKY_ACCENT else LT_TEXT_MUTED,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

private fun formatDurationMmSs(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val mins = total / 60
    val secs = total % 60
    return "%d:%02d".format(mins, secs)
}
