package com.sdmusic.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sdmusic.app.R
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.ui.motion.LocalSdDialogRequestDismiss
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.motion.springTouchScale
import androidx.compose.foundation.lazy.rememberLazyListState
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction

@Composable
fun LoginScreen(
    authState: AuthUiState,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onDismissError: () -> Unit = {}
) {
    val user = authState.user
    val headerBlurState = rememberBackdropBlurState()
    val listState = rememberLazyListState()
    val headerScrollFraction = rememberHeaderScrollFraction(listState)
    val bgColor = MaterialTheme.colorScheme.background
    val density = LocalDensity.current
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    var showSignOutConfirmDialog by remember { mutableStateOf(false) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 56.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val useNavRail = LocalUseNavigationRail.current
        val hPad = responsive.screenPadding
        val bottomPad = if (useNavRail) {
            navBottomPad + if (hasMiniPlayer) 92.dp else 24.dp
        } else {
            navBottomPad + if (hasMiniPlayer) 116.dp else 32.dp
        }

        val formMaxW = responsive.formMaxWidth
        LazyColumn(
            state = listState,
            modifier = Modifier
                .widthIn(max = formMaxW)
                .fillMaxSize()
                .backdropBlurSource(headerBlurState, bgColor)
                .imePadding(),
            contentPadding = PaddingValues(
                start = hPad,
                end = hPad,
                top = effectiveHeaderTopPad + 12.dp,
                bottom = bottomPad
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Branding Hero
            item(key = "auth_hero") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_art),
                        contentDescription = "SD MUSIC",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .testTag("login_app_icon")
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SD MUSIC",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Google Account Authentication",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Error Banner
            item(key = "auth_error") {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !authState.errorMessage.isNullOrBlank(),
                    enter = SdMotion.expandVerticalSpring(),
                    exit = SdMotion.shrinkVerticalSpring()
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = authState.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onDismissError,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("auth_error_dismiss_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss sign-in error",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Status Banner
            item(key = "auth_status") {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !authState.statusMessage.isNullOrBlank(),
                    enter = SdMotion.expandVerticalSpring(),
                    exit = SdMotion.shrinkVerticalSpring()
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = authState.statusMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item(key = "auth_main_card") {
                AnimatedContent(
                    targetState = user,
                    transitionSpec = { SdMotion.contentCrossfade() },
                    label = "login_account_card"
                ) { currentUser ->
            if (currentUser != null) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                        tonalElevation = 2.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(52.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = currentUser.displayName.take(1).uppercase(),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = currentUser.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = currentUser.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Signed in via ${currentUser.provider.replaceFirstChar { it.uppercase() }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            Button(
                                onClick = { showSignOutConfirmDialog = true },
                                enabled = !authState.isLoading,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .springTouchScale(pressedScale = 0.97f)
                                    .testTag("sign_out_button")
                            ) {
                                Text("Sign Out", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
            } else {
                // Google-only Authentication Card
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                        tonalElevation = 2.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "Sign in to sync your profile",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Use your Google account to securely sign in and manage your SD MUSIC profile.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onGoogleSignIn,
                                enabled = !authState.isLoading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .springTouchScale(pressedScale = 0.97f)
                                    .testTag("continue_with_google_button")
                            ) {
                                if (authState.isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Continue with Google", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
            }
                }
            }
        }

        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBlurState,
            fallbackBackgroundColor = bgColor,
            blurRadius = 18.dp,
            scrollFraction = headerScrollFraction,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = formMaxW)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("login_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back"
                    )
                }
                Text(
                    text = if (user != null) "Your Account" else "Sign In to SD MUSIC",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showSignOutConfirmDialog) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showSignOutConfirmDialog = false },
            modifier = Modifier.testTag("login_sign_out_confirm_dialog"),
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
                        .testTag("login_confirm_sign_out_button")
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
                        .testTag("login_cancel_sign_out_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
