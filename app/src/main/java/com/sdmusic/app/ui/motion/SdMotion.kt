package com.sdmusic.app.ui.motion

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/**
 * Centralized physics-based motion tokens and adaptive transition builders.
 *
 * Spring animations are evaluated continuously against system display vsync timestamps,
 * scaling smoothly from 1 Hz LTPO idle states up to 120 Hz+ high-refresh interactions
 * with full mid-flight interruption and velocity preservation.
 */
object SdMotion {
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    fun <T> spatialSpring(
        dampingRatio: Float = 0.86f,
        stiffness: Float = 420f
    ) = spring<T>(
        dampingRatio = dampingRatio,
        stiffness = stiffness
    )

    fun <T> snappySpring() = spring<T>(
        dampingRatio = 0.82f,
        stiffness = 620f
    )

    fun <T> gentleSpring() = spring<T>(
        dampingRatio = 0.90f,
        stiffness = 280f
    )

    fun <T> expressiveSpring() = spring<T>(
        dampingRatio = 0.72f,
        stiffness = 380f
    )

    fun intOffsetSpring() = spring<IntOffset>(
        dampingRatio = 0.88f,
        stiffness = 460f
    )

    fun intSizeSpring() = spring<IntSize>(
        dampingRatio = 0.88f,
        stiffness = 440f
    )

    fun floatSpring() = spring<Float>(
        dampingRatio = 0.86f,
        stiffness = 440f
    )

    fun screenPushTransition(reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) {
            return fadeIn(tween(140)) togetherWith fadeOut(tween(120))
        }
        val enter = slideInHorizontally(
            animationSpec = tween(durationMillis = 320, easing = EmphasizedDecelerate),
            initialOffsetX = { fullWidth -> (fullWidth * 0.16f).toInt() }
        ) + fadeIn(
            animationSpec = tween(durationMillis = 220, easing = StandardEasing)
        ) + scaleIn(
            animationSpec = tween(durationMillis = 320, easing = EmphasizedDecelerate),
            initialScale = 0.97f
        )

        val exit = slideOutHorizontally(
            animationSpec = tween(durationMillis = 280, easing = StandardEasing),
            targetOffsetX = { fullWidth -> -(fullWidth * 0.08f).toInt() }
        ) + fadeOut(
            animationSpec = tween(durationMillis = 190, easing = EmphasizedAccelerate)
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = 1f
        }
    }

    fun screenPopTransition(reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) {
            return fadeIn(tween(140)) togetherWith fadeOut(tween(120))
        }
        val enter = slideInHorizontally(
            animationSpec = tween(durationMillis = 300, easing = EmphasizedDecelerate),
            initialOffsetX = { fullWidth -> -(fullWidth * 0.08f).toInt() }
        ) + fadeIn(
            animationSpec = tween(durationMillis = 220, easing = StandardEasing)
        )

        val exit = slideOutHorizontally(
            animationSpec = tween(durationMillis = 280, easing = EmphasizedDecelerate),
            targetOffsetX = { fullWidth -> (fullWidth * 0.18f).toInt() }
        ) + fadeOut(
            animationSpec = tween(durationMillis = 190, easing = EmphasizedAccelerate)
        ) + scaleOut(
            animationSpec = tween(durationMillis = 260, easing = EmphasizedAccelerate),
            targetScale = 0.96f
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = 0f
        }
    }

    fun modalPlayerEnterTransition(reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) {
            return fadeIn(tween(140)) togetherWith fadeOut(tween(120))
        }
        val enter = slideInVertically(
            animationSpec = tween(durationMillis = 380, easing = EmphasizedDecelerate),
            initialOffsetY = { fullHeight -> (fullHeight * 0.86f).toInt() }
        ) + fadeIn(
            animationSpec = tween(durationMillis = 120, easing = StandardEasing)
        ) + scaleIn(
            animationSpec = tween(durationMillis = 380, easing = EmphasizedDecelerate),
            initialScale = 0.92f
        )

        val exit = scaleOut(
            animationSpec = tween(durationMillis = 360, easing = EmphasizedDecelerate),
            targetScale = 0.96f
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = 2f
        }
    }

    fun modalPlayerExitTransition(reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) {
            return fadeIn(tween(140)) togetherWith fadeOut(tween(120))
        }
        val enter = scaleIn(
            animationSpec = tween(durationMillis = 320, easing = EmphasizedDecelerate),
            initialScale = 0.96f
        )

        val exit = slideOutVertically(
            animationSpec = tween(durationMillis = 320, easing = EmphasizedDecelerate),
            targetOffsetY = { fullHeight -> (fullHeight * 0.88f).toInt() }
        ) + fadeOut(
            animationSpec = tween(durationMillis = 140, delayMillis = 160, easing = EmphasizedAccelerate)
        ) + scaleOut(
            animationSpec = tween(durationMillis = 320, easing = EmphasizedDecelerate),
            targetScale = 0.92f
        )

        return (enter togetherWith exit).apply {
            // Keep exiting NowPlaying above the incoming Home/MiniPlayer screen while it glides down
            targetContentZIndex = -1f
        }
    }

    fun contentCrossfade(reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) {
            return fadeIn(tween(120)) togetherWith fadeOut(tween(100))
        }
        return (fadeIn(tween(220, easing = EmphasizedDecelerate)) +
            scaleIn(tween(240, easing = EmphasizedDecelerate), initialScale = 0.985f)) togetherWith
            fadeOut(tween(160, easing = EmphasizedAccelerate))
    }

    fun directionalTabTransition(forward: Boolean, reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) {
            return fadeIn(tween(120)) togetherWith fadeOut(tween(100))
        }
        val dir = if (forward) 1 else -1
        return (slideInHorizontally(
            animationSpec = tween(260, easing = EmphasizedDecelerate),
            initialOffsetX = { (it * 0.12f * dir).toInt() }
        ) + fadeIn(tween(200, easing = StandardEasing))) togetherWith
            (slideOutHorizontally(
                animationSpec = tween(220, easing = StandardEasing),
                targetOffsetX = { (-it * 0.08f * dir).toInt() }
            ) + fadeOut(tween(160, easing = EmphasizedAccelerate)))
    }

    fun expandVerticalSpring(): EnterTransition = expandVertically(
        animationSpec = intSizeSpring(),
        expandFrom = Alignment.Top
    ) + fadeIn(
        animationSpec = tween(200, easing = EmphasizedDecelerate)
    )

    fun shrinkVerticalSpring(): ExitTransition = shrinkVertically(
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 500f),
        shrinkTowards = Alignment.Top
    ) + fadeOut(
        animationSpec = tween(150, easing = EmphasizedAccelerate)
    )

    fun overlaySearchEnterTransition(reducedMotion: Boolean = false): EnterTransition {
        if (reducedMotion) return fadeIn(tween(120))
        return slideInVertically(
            animationSpec = tween(durationMillis = 270, easing = EmphasizedDecelerate),
            initialOffsetY = { fullHeight -> (fullHeight * 0.06f).toInt() }
        ) + fadeIn(
            animationSpec = tween(durationMillis = 210, easing = StandardEasing)
        ) + scaleIn(
            animationSpec = tween(durationMillis = 270, easing = EmphasizedDecelerate),
            initialScale = 0.98f
        )
    }

    fun overlaySearchExitTransition(reducedMotion: Boolean = false): ExitTransition {
        if (reducedMotion) return fadeOut(tween(100))
        return slideOutVertically(
            animationSpec = tween(durationMillis = 210, easing = EmphasizedAccelerate),
            targetOffsetY = { fullHeight -> (fullHeight * 0.06f).toInt() }
        ) + fadeOut(
            animationSpec = tween(durationMillis = 160, easing = EmphasizedAccelerate)
        ) + scaleOut(
            animationSpec = tween(durationMillis = 210, easing = EmphasizedAccelerate),
            targetScale = 0.98f
        )
    }

    fun isReducedMotionEnabled(context: Context): Boolean = runCatching {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        scale == 0f
    }.getOrDefault(false)
}

/**
 * Configures the Android window to allow adaptive high-refresh-rate display modes (up to 120Hz+)
 * on supported hardware while allowing LTPO displays to idle down cleanly when static.
 */
object AdaptiveRefreshRateHelper {

    @Suppress("DEPRECATION")
    fun configureHighRefreshRateWindow(context: Context, window: Window) {
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display
            } else {
                window.windowManager?.defaultDisplay
            } ?: return

            val currentMode = activeDisplay.mode
            val candidates = activeDisplay.supportedModes
                .filter { mode ->
                    mode.physicalWidth == currentMode.physicalWidth &&
                        mode.physicalHeight == currentMode.physicalHeight
                }
                .ifEmpty { activeDisplay.supportedModes.toList() }

            // Pick up to 120Hz (or highest available if device supports 90/120Hz)
            val preferredMode = candidates
                .filter { it.refreshRate <= 125f }
                .maxByOrNull { it.refreshRate }
                ?: candidates.maxByOrNull { it.refreshRate }
                ?: return

            val attrs = window.attributes
            var changed = false
            if (attrs.preferredDisplayModeId != preferredMode.modeId) {
                attrs.preferredDisplayModeId = preferredMode.modeId
                changed = true
            }
            if (attrs.preferredRefreshRate != preferredMode.refreshRate) {
                attrs.preferredRefreshRate = preferredMode.refreshRate
                changed = true
            }
            if (changed) {
                window.attributes = attrs
            }
        }
    }
}

/**
 * GPU-accelerated spring press feedback for cards, rows, and buttons without intercepting clicks.
 */
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.97f,
    enabled: Boolean = true
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val target = if (enabled && isPressed) pressedScale else 1f
    val scale by animateFloatAsState(
        targetValue = target,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "press_scale_interaction"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Lightweight pointer-driven spring press feedback for clickable containers that don't hoist an
 * InteractionSource, keeping tap ripples and click handlers completely intact.
 */
fun Modifier.springTouchScale(
    pressedScale: Float = 0.975f,
    enabled: Boolean = true
): Modifier = composed {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = 650f
        ),
        label = "spring_touch_scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                pressed = true
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val active = event.changes.any { it.id == down.id && it.pressed }
                        val movedFar = event.changes.any {
                            it.id == down.id && (it.position - down.position).getDistanceSquared() > 400f
                        }
                        if (!active || movedFar) break
                    }
                } finally {
                    pressed = false
                }
            }
        }
}

data class SdDialogPaneBounds(
    val startInset: Dp,
    val endInset: Dp,
    val topInset: Dp = 0.dp,
    val bottomInset: Dp = 0.dp
)

val LocalSdDialogPaneBounds = staticCompositionLocalOf<SdDialogPaneBounds?> { null }
val LocalSdDialogRequestDismiss = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Material 3 dialog with smooth spring/emphasized scale + fade enter and exit transitions.
 * Child confirm/dismiss buttons can invoke [LocalSdDialogRequestDismiss] to play the exit
 * animation cleanly before [onDismissRequest] unmounts the dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SdAnimatedAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties()
) {
    val context = LocalContext.current
    val paneBounds = LocalSdDialogPaneBounds.current
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }
    val visibilityState = remember { MutableTransitionState(false) }
    var isClosing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visibilityState.targetState = true
    }

    val requestDismiss: () -> Unit = {
        if (!isClosing) {
            isClosing = true
            visibilityState.targetState = false
        }
    }

    LaunchedEffect(isClosing, visibilityState.isIdle, visibilityState.currentState) {
        if (isClosing && visibilityState.isIdle && !visibilityState.currentState) {
            onDismissRequest()
        }
    }

    Dialog(
        onDismissRequest = requestDismiss,
        properties = DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            securePolicy = properties.securePolicy
        )
    ) {
        val view = LocalView.current
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow, view) {
            dialogWindow?.let { win ->
                win.setWindowAnimations(0)
                win.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
                win.setBackgroundDrawableResource(android.R.color.transparent)
                win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching {
                        val attrs = win.attributes
                        val hostMode = (context as? android.app.Activity)?.window?.attributes?.layoutInDisplayCutoutMode
                            ?: WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        if (attrs.layoutInDisplayCutoutMode != hostMode) {
                            attrs.layoutInDisplayCutoutMode = hostMode
                            win.attributes = attrs
                        }
                    }
                }
                WindowCompat.setDecorFitsSystemWindows(win, false)
            }
            onDispose { }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (paneBounds != null) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = properties.dismissOnClickOutside,
                            onClick = requestDismiss
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (paneBounds != null) {
                        Modifier
                            .padding(
                                start = paneBounds.startInset,
                                end = paneBounds.endInset,
                                top = paneBounds.topInset,
                                bottom = paneBounds.bottomInset
                            )
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
                            .imePadding()
                            .clipToBounds()
                    } else {
                        Modifier
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                            .imePadding()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            val isLandscape = maxWidth > maxHeight
            val isScopedPane = paneBounds != null
            val isCompactLandscape = (isLandscape || isScopedPane) && maxHeight < 480.dp
            val dialogHPad = when {
                isScopedPane && maxWidth < 360.dp -> 18.dp
                isScopedPane -> 24.dp
                maxWidth < 360.dp -> 16.dp
                else -> 24.dp
            }
            val dialogVPad = when {
                isScopedPane && maxHeight < 480.dp -> 18.dp
                isScopedPane -> 24.dp
                isLandscape && maxHeight < 480.dp -> 20.dp
                isLandscape -> 28.dp
                maxHeight < 480.dp -> 10.dp
                else -> 16.dp
            }
            val dialogInnerPad = when {
                isScopedPane && (maxWidth < 360.dp || maxHeight < 480.dp) -> 12.dp
                isScopedPane -> 16.dp
                isCompactLandscape -> 16.dp
                isLandscape -> 22.dp
                maxWidth < 360.dp || maxHeight < 480.dp -> 18.dp
                else -> 24.dp
            }
            val availableWidth = (maxWidth - dialogHPad * 2).coerceAtLeast(180.dp)
            val dialogMinWidth = minOf(if (isScopedPane) 220.dp else 280.dp, availableWidth)
            val dialogMaxWidth = when {
                isScopedPane -> minOf(380.dp, (maxWidth * 0.86f).coerceAtLeast(dialogMinWidth), availableWidth)
                isLandscape -> minOf(420.dp, (maxWidth * 0.62f).coerceAtLeast(dialogMinWidth), availableWidth)
                else -> minOf(560.dp, availableWidth)
            }
            val dialogMaxHeight = when {
                isScopedPane -> minOf(maxHeight - dialogVPad * 2, maxHeight * 0.82f).coerceAtLeast(160.dp)
                isLandscape -> minOf(maxHeight - dialogVPad * 2, maxHeight * 0.80f).coerceAtLeast(180.dp)
                else -> (maxHeight - dialogVPad * 2).coerceAtLeast(180.dp)
            }

            AnimatedVisibility(
                visibleState = visibilityState,
                enter = fadeIn(
                    animationSpec = tween(
                        durationMillis = if (reducedMotion) 100 else 200,
                        easing = SdMotion.StandardEasing
                    )
                ),
                exit = fadeOut(
                    animationSpec = tween(
                        durationMillis = if (reducedMotion) 90 else 160,
                        easing = SdMotion.EmphasizedAccelerate
                    )
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.52f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = properties.dismissOnClickOutside,
                            onClick = requestDismiss
                        )
                )
            }

            val cardEnter = if (reducedMotion) {
                fadeIn(tween(110))
            } else {
                scaleIn(
                    animationSpec = tween(durationMillis = 250, easing = SdMotion.EmphasizedDecelerate),
                    initialScale = 0.88f
                ) + fadeIn(
                    animationSpec = tween(durationMillis = 190, easing = SdMotion.StandardEasing)
                )
            }
            val cardExit = if (reducedMotion) {
                fadeOut(tween(90))
            } else {
                scaleOut(
                    animationSpec = tween(durationMillis = 180, easing = SdMotion.EmphasizedAccelerate),
                    targetScale = 0.90f
                ) + fadeOut(
                    animationSpec = tween(durationMillis = 140, easing = SdMotion.EmphasizedAccelerate)
                )
            }

            AnimatedVisibility(
                visibleState = visibilityState,
                enter = cardEnter,
                exit = cardExit
            ) {
                CompositionLocalProvider(LocalSdDialogRequestDismiss provides requestDismiss) {
                    Surface(
                        shape = shape,
                        color = containerColor,
                        tonalElevation = tonalElevation,
                        shadowElevation = 12.dp,
                        modifier = modifier
                            .padding(horizontal = dialogHPad, vertical = dialogVPad)
                            .widthIn(min = dialogMinWidth, max = dialogMaxWidth)
                            .heightIn(max = dialogMaxHeight)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(dialogInnerPad)
                        ) {
                            if (icon != null) {
                                CompositionLocalProvider(LocalContentColor provides iconContentColor) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = if (isCompactLandscape) 8.dp else 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        icon()
                                    }
                                }
                            }
                            if (title != null) {
                                CompositionLocalProvider(LocalContentColor provides titleContentColor) {
                                    ProvideTextStyle(MaterialTheme.typography.headlineSmall) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(
                                                    bottom = when {
                                                        text != null && isScopedPane && isCompactLandscape -> 6.dp
                                                        text != null && isCompactLandscape -> 8.dp
                                                        text != null -> 12.dp
                                                        isScopedPane && isCompactLandscape -> 8.dp
                                                        isCompactLandscape -> 12.dp
                                                        else -> 20.dp
                                                    }
                                                ),
                                            contentAlignment = if (icon != null) Alignment.Center else Alignment.CenterStart
                                        ) {
                                            title()
                                        }
                                    }
                                }
                            }
                            if (text != null) {
                                CompositionLocalProvider(LocalContentColor provides textContentColor) {
                                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f, fill = false)
                                                .verticalScroll(rememberScrollState())
                                                .padding(
                                                    bottom = when {
                                                        isScopedPane && isCompactLandscape -> 8.dp
                                                        isCompactLandscape -> 12.dp
                                                        else -> 20.dp
                                                    }
                                                )
                                        ) {
                                            text()
                                        }
                                    }
                                }
                            }
                            Box(modifier = Modifier.align(Alignment.End)) {
                                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
                                    ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(if (isScopedPane && isCompactLandscape) 6.dp else 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(if (isScopedPane && isCompactLandscape) 4.dp else 8.dp)
                                        ) {
                                            dismissButton?.invoke()
                                            confirmButton()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * Adaptive modal sheet: keeps the standard [ModalBottomSheet] in portrait windows,
 * and presents a compact centered floating popup card in landscape windows so sheets
 * never stretch into a full-page overlay on short landscape screens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SdResponsiveModalSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    shape: Shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    dragHandle: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.(isLandscapePopup: Boolean) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight
        if (!isLandscape) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = onDismissRequest,
                sheetState = sheetState,
                modifier = modifier,
                containerColor = containerColor,
                contentColor = contentColor,
                shape = shape,
                dragHandle = dragHandle,
                content = { content(false) }
            )
        } else {
            val context = LocalContext.current
            val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }
            val visibilityState = remember { MutableTransitionState(false) }
            var isClosing by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                visibilityState.targetState = true
            }

            val requestDismiss: () -> Unit = {
                if (!isClosing) {
                    isClosing = true
                    visibilityState.targetState = false
                }
            }

            LaunchedEffect(isClosing, visibilityState.isIdle, visibilityState.currentState) {
                if (isClosing && visibilityState.isIdle && !visibilityState.currentState) {
                    onDismissRequest()
                }
            }

            LaunchedEffect(isClosing) {
                if (isClosing) {
                    kotlinx.coroutines.delay(450L)
                    onDismissRequest()
                }
            }

            Dialog(
                onDismissRequest = requestDismiss,
                properties = DialogProperties(
                    dismissOnBackPress = true,
                    dismissOnClickOutside = false,
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                val view = LocalView.current
                val dialogWindow = (view.parent as? DialogWindowProvider)?.window
                DisposableEffect(dialogWindow, view) {
                    dialogWindow?.let { win ->
                        win.setWindowAnimations(0)
                        win.setLayout(
                            WindowManager.LayoutParams.MATCH_PARENT,
                            WindowManager.LayoutParams.MATCH_PARENT
                        )
                        win.setBackgroundDrawableResource(android.R.color.transparent)
                        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                        WindowCompat.setDecorFitsSystemWindows(win, false)
                    }
                    onDispose { }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing)
                        .imePadding(),
                    contentAlignment = Alignment.Center
                ) {
                    val hPad = 24.dp
                    val vPad = if (maxHeight < 480.dp) 20.dp else 28.dp
                    val availableWidth = (maxWidth - hPad * 2).coerceAtLeast(220.dp)
                    val cardMinWidth = minOf(280.dp, availableWidth)
                    val cardMaxWidth = minOf(420.dp, (maxWidth * 0.62f).coerceAtLeast(cardMinWidth), availableWidth)
                    val cardMaxHeight = minOf(maxHeight - vPad * 2, maxHeight * 0.80f).coerceAtLeast(180.dp)

                    AnimatedVisibility(
                        visibleState = visibilityState,
                        enter = fadeIn(tween(if (reducedMotion) 100 else 200, easing = SdMotion.StandardEasing)),
                        exit = fadeOut(tween(if (reducedMotion) 90 else 160, easing = SdMotion.EmphasizedAccelerate)),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.52f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = requestDismiss
                                )
                        )
                    }

                    val cardEnter = if (reducedMotion) {
                        fadeIn(tween(110))
                    } else {
                        scaleIn(tween(240, easing = SdMotion.EmphasizedDecelerate), initialScale = 0.90f) +
                            fadeIn(tween(180, easing = SdMotion.StandardEasing))
                    }
                    val cardExit = if (reducedMotion) {
                        fadeOut(tween(90))
                    } else {
                        scaleOut(tween(170, easing = SdMotion.EmphasizedAccelerate), targetScale = 0.92f) +
                            fadeOut(tween(130, easing = SdMotion.EmphasizedAccelerate))
                    }

                    AnimatedVisibility(
                        visibleState = visibilityState,
                        enter = cardEnter,
                        exit = cardExit
                    ) {
                        CompositionLocalProvider(LocalSdDialogRequestDismiss provides requestDismiss) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = containerColor,
                                contentColor = contentColor,
                                shadowElevation = 12.dp,
                                modifier = modifier
                                    .padding(horizontal = hPad, vertical = vPad)
                                    .widthIn(min = cardMinWidth, max = cardMaxWidth)
                                    .heightIn(max = cardMaxHeight)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {}
                                    )
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    content = { content(true) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
