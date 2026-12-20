package com.sdmusic.app.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import com.sdmusic.app.R
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.firestore.ListenTogetherParticipant
import com.sdmusic.app.data.firestore.ListenTogetherRoomDoc
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.ListenTogetherQrImage
import com.sdmusic.app.ui.components.QrCodeScannerDialog
import com.sdmusic.app.ui.viewmodel.ListenTogetherUiState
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
    onOpenNowPlaying: () -> Unit,
    onBrowseMusic: () -> Unit,
    onCopyCodeNotice: (String) -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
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
            val minContentHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = minContentHeight),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(10.dp))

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

                        Spacer(Modifier.height(22.dp))

                        Text(
                            text = stringResource(R.string.listen_together_title),
                            color = LT_TEXT_PRIMARY,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.6).sp
                        )

                        Spacer(Modifier.height(12.dp))

                        Text(
                            text = stringResource(R.string.listen_together_subtitle),
                            color = LT_TEXT_SECONDARY,
                            fontSize = 15.sp,
                            lineHeight = 22.sp
                        )

                        Spacer(Modifier.height(22.dp))

                        ConnectionStatusRow(
                            uiState = uiState,
                            authState = authState,
                            onConnect = onConnect,
                            onLeaveRoom = onLeaveRoom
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
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "listen_together_mode"
                        ) { inRoom ->
                            if (inRoom && uiState.roomDoc != null) {
                                ActiveRoomContent(
                                    room = uiState.roomDoc,
                                    uiState = uiState,
                                    currentUid = authState.user?.id,
                                    playerState = playerState,
                                    progressState = progressState,
                                    onTogglePlayPause = onTogglePlayPause,
                                    onNextTrack = onNextTrack,
                                    onPreviousTrack = onPreviousTrack,
                                    onSeekToSeconds = onSeekToSeconds,
                                    onResyncGuest = onResyncGuest,
                                    onOpenNowPlaying = onOpenNowPlaying,
                                    onBrowseMusic = onBrowseMusic,
                                    onLeaveRoom = onLeaveRoom,
                                    onCopyCode = { copiedCode ->
                                        onCopyCodeNotice("Room code $copiedCode copied")
                                    },
                                    onShareRoom = { sharePayload, code ->
                                        val shareText = "Join my Listen Together room on SD Music!\nRoom Code: $code\n$sharePayload"
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, shareText)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share Listen Together Room"))
                                    }
                                )
                            } else {
                                LobbyFormContent(
                                    uiState = uiState,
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
    }

    if (uiState.isQrScannerOpen) {
        QrCodeScannerDialog(
            onCodeScanned = onQrCodeScanned,
            onDismiss = onDismissQrScanner
        )
    }
}

@Composable
private fun ConnectionStatusRow(
    uiState: ListenTogetherUiState,
    authState: AuthUiState,
    onConnect: () -> Unit,
    onLeaveRoom: () -> Unit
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
        uiState.isGuest -> "Connected · Listener"
        isSignedIn -> stringResource(R.string.listen_together_connected)
        else -> stringResource(R.string.listen_together_not_connected)
    }
    val statusSubtitle = when {
        uiState.isInRoom -> "Room ${uiState.roomCode} · ${uiState.participants.size} listening"
        isSignedIn -> "${user!!.displayName.ifBlank { user.email }} · Ready"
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
                Text(
                    text = statusSubtitle,
                    color = LT_TEXT_MUTED,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (uiState.isInRoom) {
            TextButton(
                onClick = onLeaveRoom,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("listen_together_header_leave_button")
            ) {
                Text(
                    text = if (uiState.isHost) "End" else "Leave",
                    color = Color(0xFFFCA5A5),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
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
    onDisplayNameChange: (String) -> Unit,
    onJoinCodeChange: (String) -> Unit,
    onCreateRoom: () -> Unit,
    onJoinRoom: () -> Unit,
    onOpenQrScanner: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var nameFocused by remember { mutableStateOf(false) }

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
                fontWeight = FontWeight.Medium
            )
            Text(
                text = stringResource(R.string.listen_together_required),
                color = LT_TEXT_MUTED,
                fontSize = 14.sp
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

        // Sky-blue primary CTA: Create room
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

        Spacer(Modifier.height(24.dp))

        // Hairline divider with "or join with a code"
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

        // 8-box Room Code OTP Input
        RoomCodeOtpInput(
            code = uiState.joinCodeInput,
            onCodeChange = onJoinCodeChange,
            onSubmit = {
                focusManager.clearFocus()
                onJoinRoom()
            }
        )

        Spacer(Modifier.height(18.dp))

        // "Scan QR code" pill button (48dp touch target)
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

        // Outlined "Join room" pill button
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

@Composable
private fun RoomCodeOtpInput(
    code: String,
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
            horizontalArrangement = Arrangement.spacedBy(7.dp),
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
                        .height(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LT_CODE_BOX_BG)
                        .border(borderWidth, borderColor, RoundedCornerShape(14.dp))
                        .clickable { focusRequester.requestFocus() },
                    contentAlignment = Alignment.Center
                ) {
                    if (charAt != null) {
                        Text(
                            text = charAt.toString(),
                            color = LT_TEXT_PRIMARY,
                            fontSize = 18.sp,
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
    currentUid: String?,
    playerState: MusicPlayerUiState,
    progressState: PlaybackProgressState,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    onPreviousTrack: () -> Unit,
    onSeekToSeconds: (Double) -> Unit,
    onResyncGuest: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onBrowseMusic: () -> Unit,
    onLeaveRoom: () -> Unit,
    onCopyCode: (String) -> Unit,
    onShareRoom: (String, String) -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val roomCode = room.resolvedRoomCode()
    val formattedCode = remember(roomCode) {
        if (roomCode.length == 8) "${roomCode.substring(0, 4)} ${roomCode.substring(4)}" else roomCode
    }
    val sharePayload = remember(roomCode) { ListenTogetherRoomDoc.buildSharePayload(roomCode) }
    val participants = uiState.participants
    val syncedTrack = playerState.activeTrack ?: room.toTrackOrNull()
    var showConnectPopup by rememberSaveable(roomCode) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Room Code + QR Card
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
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Room code",
                            color = LT_TEXT_MUTED,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Surface(
                            shape = CircleShape,
                            color = LT_SKY_ACCENT.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = if (uiState.isHost) "You are Host" else "Synced with ${room.hostName}",
                                color = LT_SKY_ACCENT,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = { showConnectPopup = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("listen_together_room_connect_icon")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(LT_PILL_BG)
                                    .border(1.dp, LT_SKY_ACCENT.copy(alpha = 0.38f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WifiTethering,
                                    contentDescription = stringResource(R.string.cd_listen_together_connect_popup),
                                    tint = LT_SKY_ACCENT,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(LT_DOT_GREEN)
                                    .border(1.5.dp, LT_CARD_BG, CircleShape)
                            )
                        }
                    }
                }

                Text(
                    text = formattedCode,
                    color = LT_TEXT_PRIMARY,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 3.sp,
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
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = LT_SKY_ACCENT,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Copy code",
                                color = LT_TEXT_PRIMARY,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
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
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = null,
                                tint = LT_SKY_DARK_TEXT,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Share invite",
                                color = LT_SKY_DARK_TEXT,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Live Synced Playback Card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = LT_CARD_BG,
            border = BorderStroke(1.dp, LT_CARD_BORDER),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("listen_together_playback_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (room.playing || playerState.isPlaying) "NOW SYNCING" else "PAUSED",
                        color = if (room.playing || playerState.isPlaying) LT_DOT_GREEN else LT_TEXT_MUTED,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    if (uiState.isGuest) {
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
                            .clickable(onClick = onOpenNowPlaying)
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

                    val totalSec = max(
                        progressState.durationSec,
                        (syncedTrack.durationSeconds ?: 0).toDouble()
                    )
                    val curSec = progressState.currentTimeSec.coerceIn(0.0, max(totalSec, 1.0))

                    if (totalSec > 0.0) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Slider(
                                value = curSec.toFloat(),
                                onValueChange = { nextSec ->
                                    if (uiState.isHost) {
                                        onSeekToSeconds(nextSec.toDouble())
                                    }
                                },
                                enabled = uiState.isHost,
                                valueRange = 0f..totalSec.toFloat().coerceAtLeast(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = LT_SKY_ACCENT,
                                    activeTrackColor = LT_SKY_ACCENT,
                                    inactiveTrackColor = LT_DIVIDER,
                                    disabledThumbColor = LT_SKY_ACCENT.copy(alpha = 0.7f),
                                    disabledActiveTrackColor = LT_SKY_ACCENT.copy(alpha = 0.7f),
                                    disabledInactiveTrackColor = LT_DIVIDER
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = formatDurationMmSs(curSec),
                                    color = LT_TEXT_MUTED,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = formatDurationMmSs(totalSec),
                                    color = LT_TEXT_MUTED,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    if (uiState.isHost) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onPreviousTrack,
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

                        TextButton(
                            onClick = onBrowseMusic,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .heightIn(min = 48.dp)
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
                                fontWeight = FontWeight.Medium
                            )
                        }
                    } else {
                        Text(
                            text = if (playerState.streamLoading || playerState.isBuffering) {
                                "Buffering Host's track..."
                            } else {
                                "Only the Host controls playback in this room."
                            },
                            color = LT_TEXT_MUTED,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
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
                            text = if (uiState.isHost) {
                                "No song playing yet. Pick any song and it will play on every listener's device."
                            } else {
                                "Waiting for ${room.hostName} to play a song..."
                            },
                            color = LT_TEXT_SECONDARY,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center
                        )
                        if (uiState.isHost) {
                            Surface(
                                onClick = onBrowseMusic,
                                shape = CircleShape,
                                color = LT_SKY_ACCENT,
                                modifier = Modifier.heightIn(min = 48.dp)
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
            }
        }

        // Leave / End room button
        OutlinedButton(
            onClick = onLeaveRoom,
            shape = CircleShape,
            border = BorderStroke(1.2.dp, Color(0xFF6B3139)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color(0xFF211216),
                contentColor = Color(0xFFFCA5A5)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("listen_together_leave_room_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (uiState.isHost) {
                    stringResource(R.string.listen_together_end_room)
                } else {
                    stringResource(R.string.listen_together_leave_room)
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    if (showConnectPopup) {
        ListenTogetherConnectPopup(
            room = room,
            formattedCode = formattedCode,
            isHost = uiState.isHost,
            participants = participants,
            currentUid = currentUid,
            onDismiss = { showConnectPopup = false }
        )
    }
}

@Composable
private fun ListenTogetherConnectPopup(
    room: ListenTogetherRoomDoc,
    formattedCode: String,
    isHost: Boolean,
    participants: List<ListenTogetherParticipant>,
    currentUid: String?,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = LT_CARD_BG,
            border = BorderStroke(1.dp, LT_CARD_BORDER),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("listen_together_connect_popup")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(LT_SKY_ACCENT.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WifiTethering,
                                contentDescription = null,
                                tint = LT_SKY_ACCENT,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.listen_together_connected_listeners_title),
                                color = LT_TEXT_PRIMARY,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(LT_DOT_GREEN)
                                )
                                Text(
                                    text = if (isHost) {
                                        "Connected · Host · $formattedCode"
                                    } else {
                                        "Synced with ${room.hostName} · $formattedCode"
                                    },
                                    color = LT_TEXT_MUTED,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("listen_together_connect_popup_close")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = LT_TEXT_MUTED,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = LT_DIVIDER)

                Text(
                    text = "Listeners (${participants.size})",
                    color = LT_TEXT_PRIMARY,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    participants.forEach { member ->
                        ParticipantRow(
                            participant = member,
                            isYou = currentUid != null && member.uid == currentUid
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParticipantRow(
    participant: ListenTogetherParticipant,
    isYou: Boolean
) {
    val isAdmin = participant.role == "admin"
    val initial = participant.displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "L"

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
            Text(
                text = if (isYou) "${participant.displayName} (You)" else participant.displayName,
                color = LT_TEXT_PRIMARY,
                fontSize = 14.sp,
                fontWeight = if (isYou) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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

private fun formatDurationMmSs(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val mins = total / 60
    val secs = total % 60
    return "%d:%02d".format(mins, secs)
}
