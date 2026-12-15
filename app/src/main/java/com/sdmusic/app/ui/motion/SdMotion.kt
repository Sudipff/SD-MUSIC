package com.sdmusic.app.ui.motion

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.Window
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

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
            animationSpec = tween(durationMillis = 420, easing = EmphasizedDecelerate),
            initialOffsetY = { fullHeight -> (fullHeight * 0.88f).toInt() }
        ) + fadeIn(
            animationSpec = tween(durationMillis = 240, easing = StandardEasing)
        ) + scaleIn(
            animationSpec = tween(durationMillis = 420, easing = EmphasizedDecelerate),
            initialScale = 0.93f
        )

        val exit = scaleOut(
            animationSpec = tween(durationMillis = 360, easing = EmphasizedDecelerate),
            targetScale = 0.94f
        ) + fadeOut(
            animationSpec = tween(durationMillis = 260, easing = StandardEasing)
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
            animationSpec = tween(durationMillis = 360, easing = EmphasizedDecelerate),
            initialScale = 0.94f
        ) + fadeIn(
            animationSpec = tween(durationMillis = 280, easing = StandardEasing)
        )

        val exit = slideOutVertically(
            animationSpec = tween(durationMillis = 360, easing = EmphasizedDecelerate),
            targetOffsetY = { fullHeight -> fullHeight }
        ) + fadeOut(
            animationSpec = tween(durationMillis = 240, delayMillis = 70, easing = EmphasizedAccelerate)
        ) + scaleOut(
            animationSpec = tween(durationMillis = 340, easing = EmphasizedDecelerate),
            targetScale = 0.94f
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
