package com.sdmusic.app.ui.theme

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.size.Size as CoilSize
import coil.transform.Transformation
import kotlin.math.roundToInt

/**
 * Lightweight 2-pass box blur transformation used only on Android 8-11 (API < 31)
 * where Jetpack Compose's GPU Modifier.blur is a no-op.
 */
private class FastBoxBlurTransformation(private val radius: Int = 6) : Transformation {
    override val cacheKey: String = "sd_fast_box_blur_$radius"

    override suspend fun transform(input: Bitmap, size: CoilSize): Bitmap {
        val src = if (input.config == Bitmap.Config.ARGB_8888 && input.isMutable) {
            input
        } else {
            input.copy(Bitmap.Config.ARGB_8888, true) ?: return input
        }
        val w = src.width
        val h = src.height
        if (w <= 2 || h <= 2 || radius < 1) return src

        val r = radius.coerceAtMost(minOf(w, h) / 2)
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        repeat(2) {
            // Horizontal pass
            for (y in 0 until h) {
                val rowOffset = y * w
                for (x in 0 until w) {
                    var aSum = 0
                    var rSum = 0
                    var gSum = 0
                    var bSum = 0
                    val xStart = maxOf(0, x - r)
                    val xEnd = minOf(w - 1, x + r)
                    val count = xEnd - xStart + 1
                    for (ix in xStart..xEnd) {
                        val c = pixels[rowOffset + ix]
                        aSum += (c ushr 24) and 0xFF
                        rSum += (c ushr 16) and 0xFF
                        gSum += (c ushr 8) and 0xFF
                        bSum += c and 0xFF
                    }
                    temp[rowOffset + x] =
                        ((aSum / count) shl 24) or
                            ((rSum / count) shl 16) or
                            ((gSum / count) shl 8) or
                            (bSum / count)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                for (y in 0 until h) {
                    var aSum = 0
                    var rSum = 0
                    var gSum = 0
                    var bSum = 0
                    val yStart = maxOf(0, y - r)
                    val yEnd = minOf(h - 1, y + r)
                    val count = yEnd - yStart + 1
                    for (iy in yStart..yEnd) {
                        val c = temp[iy * w + x]
                        aSum += (c ushr 24) and 0xFF
                        rSum += (c ushr 16) and 0xFF
                        gSum += (c ushr 8) and 0xFF
                        bSum += c and 0xFF
                    }
                    pixels[y * w + x] =
                        ((aSum / count) shl 24) or
                            ((rSum / count) shl 16) or
                            ((gSum / count) shl 8) or
                            (bSum / count)
                }
            }
        }

        src.setPixels(pixels, 0, w, 0, 0, w, h)
        return src
    }
}

/**
 * Shared state linking a scrolling/content backdrop source to one or more frosted-glass overlays
 * (e.g. sticky top header and floating bottom mini-player) for real-time GPU backdrop blur on API 31+.
 */
@Stable
class BackdropBlurState internal constructor(
    internal val graphicsLayer: GraphicsLayer
) {
    internal var sourceOriginInWindow: Offset = Offset.Unspecified
    internal var sourceSizePx: IntSize = IntSize.Zero
    internal var hasRecorded: Boolean = false
    internal var isRecording: Boolean = false
    internal var sourceVersion: Long = 0L
    private val targetInvalidators = LinkedHashSet<() -> Unit>()

    internal fun registerTarget(invalidator: () -> Unit) {
        targetInvalidators.add(invalidator)
    }

    internal fun unregisterTarget(invalidator: () -> Unit) {
        targetInvalidators.remove(invalidator)
    }

    internal fun notifySourceDrawn() {
        if (targetInvalidators.isEmpty()) return
        for (invalidate in targetInvalidators.toList()) {
            invalidate()
        }
    }
}

@Composable
fun rememberBackdropBlurState(): BackdropBlurState {
    val graphicsLayer = rememberGraphicsLayer()
    return remember(graphicsLayer) { BackdropBlurState(graphicsLayer) }
}

/**
 * Marks a sibling content container as the live backdrop source for frosted-glass overlays.
 * On Android 12+ (API 31+), records its draw pass into a GPU GraphicsLayer and notifies attached
 * blur targets without causing recompositions. On API < 31, acts as a zero-overhead pass-through.
 */
fun Modifier.backdropBlurSource(
    state: BackdropBlurState,
    backgroundColor: Color = Color.Unspecified
): Modifier = this.then(BackdropBlurSourceElement(state, backgroundColor))

private data class BackdropBlurSourceElement(
    val state: BackdropBlurState,
    val backgroundColor: Color
) : ModifierNodeElement<BackdropBlurSourceNode>() {
    override fun create(): BackdropBlurSourceNode = BackdropBlurSourceNode(state, backgroundColor)

    override fun update(node: BackdropBlurSourceNode) {
        if (node.state !== state) {
            node.state.hasRecorded = false
            node.state = state
        }
        node.backgroundColor = backgroundColor
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "backdropBlurSource"
    }
}

private object BackdropBlurCoordinator {
    var activeRecordDepth: Int = 0
    val activeSources: LinkedHashSet<BackdropBlurState> = LinkedHashSet()
}

private class BackdropBlurSourceNode(
    var state: BackdropBlurState,
    var backgroundColor: Color
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var suppressNextNestedNotify: Boolean = false

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        val nextOrigin = coordinates.positionInWindow()
        val nextSize = coordinates.size
        if (nextOrigin != state.sourceOriginInWindow || nextSize != state.sourceSizePx) {
            state.sourceOriginInWindow = nextOrigin
            state.sourceSizePx = nextSize
            state.sourceVersion++
            if (!state.isRecording) {
                state.notifySourceDrawn()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            drawContent()
            return
        }
        if (!size.width.isFinite() || !size.height.isFinite()) {
            drawContent()
            return
        }
        val w = size.width.roundToInt()
        val h = size.height.roundToInt()
        if (w <= 0 || h <= 0 || state.isRecording || state in BackdropBlurCoordinator.activeSources) {
            drawContent()
            return
        }

        val targetSize = IntSize(w, h)
        val isNestedInOuterSource = BackdropBlurCoordinator.activeRecordDepth > 0
        state.sourceSizePx = targetSize
        state.isRecording = true
        BackdropBlurCoordinator.activeRecordDepth++
        BackdropBlurCoordinator.activeSources.add(state)
        var recordedOk = false
        try {
            // IMPORTANT: Call DrawScope's GraphicsLayer.record(size) member extension (NOT the
            // 4-arg GraphicsLayer.record(density, layoutDirection, size, block)) so Compose swaps
            // this ContentDrawScope's canvas to the layer before executing drawContent().
            state.graphicsLayer.record(size = targetSize) {
                if (backgroundColor != Color.Unspecified) {
                    drawRect(color = backgroundColor)
                }
                this@draw.drawContent()
            }
            state.hasRecorded = true
            state.sourceVersion++
            recordedOk = true
        } catch (_: Exception) {
            state.hasRecorded = false
        } finally {
            state.isRecording = false
            BackdropBlurCoordinator.activeSources.remove(state)
            BackdropBlurCoordinator.activeRecordDepth = (BackdropBlurCoordinator.activeRecordDepth - 1).coerceAtLeast(0)
        }

        if (!recordedOk) {
            drawContent()
            return
        }

        drawLayer(state.graphicsLayer)

        if (!isNestedInOuterSource) {
            suppressNextNestedNotify = false
            state.notifySourceDrawn()
        } else if (!suppressNextNestedNotify) {
            suppressNextNestedNotify = true
            state.notifySourceDrawn()
        } else {
            suppressNextNestedNotify = false
        }
    }

    override fun onDetach() {
        state.hasRecorded = false
        suppressNextNestedNotify = false
    }
}

private fun Modifier.backdropBlurTarget(
    state: BackdropBlurState,
    blurRadius: Dp,
    fallbackBackgroundColor: Color
): Modifier = composed {
    val targetLayer = rememberGraphicsLayer()
    this.then(
        BackdropBlurTargetElement(
            state = state,
            targetLayer = targetLayer,
            blurRadius = blurRadius,
            fallbackBackgroundColor = fallbackBackgroundColor
        )
    )
}

private data class BackdropBlurTargetElement(
    val state: BackdropBlurState,
    val targetLayer: GraphicsLayer,
    val blurRadius: Dp,
    val fallbackBackgroundColor: Color
) : ModifierNodeElement<BackdropBlurTargetNode>() {
    override fun create(): BackdropBlurTargetNode = BackdropBlurTargetNode(
        state = state,
        targetLayer = targetLayer,
        blurRadius = blurRadius,
        fallbackBackgroundColor = fallbackBackgroundColor
    )

    override fun update(node: BackdropBlurTargetNode) {
        node.updateParams(state, targetLayer, blurRadius, fallbackBackgroundColor)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "backdropBlurTarget"
        properties["blurRadius"] = blurRadius
    }
}

private class BackdropBlurTargetNode(
    private var state: BackdropBlurState,
    private var targetLayer: GraphicsLayer,
    private var blurRadius: Dp,
    private var fallbackBackgroundColor: Color
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var targetCoordinates: LayoutCoordinates? = null
    private var targetOriginInWindow: Offset = Offset.Unspecified
    private var lastEffectRadiusPx: Float = -1f
    private var lastAppliedAlpha: Float = -1f
    private var lastBlurredVersion: Long = -1L
    private var lastBlurredDx: Float = Float.NaN
    private var lastBlurredDy: Float = Float.NaN
    private var lastBlurredScaledW: Int = -1
    private var lastBlurredScaledH: Int = -1
    private var lastBlurredFallbackColor: Color = Color.Unspecified
    private var isRecordingTarget: Boolean = false
    private val invalidator: () -> Unit = {
        if (isAttached && !isRecordingTarget && !state.isRecording) {
            invalidateDraw()
        }
    }

    fun updateParams(
        newState: BackdropBlurState,
        newTargetLayer: GraphicsLayer,
        newBlurRadius: Dp,
        newFallbackBackgroundColor: Color
    ) {
        var needsInvalidate = false
        if (state !== newState) {
            if (isAttached) {
                state.unregisterTarget(invalidator)
                newState.registerTarget(invalidator)
            }
            state = newState
            lastBlurredVersion = -1L
            needsInvalidate = true
        }
        if (targetLayer !== newTargetLayer) {
            targetLayer = newTargetLayer
            lastEffectRadiusPx = -1f
            lastAppliedAlpha = -1f
            lastBlurredVersion = -1L
            needsInvalidate = true
        }
        if (blurRadius != newBlurRadius) {
            blurRadius = newBlurRadius
            needsInvalidate = true
        }
        if (fallbackBackgroundColor != newFallbackBackgroundColor) {
            fallbackBackgroundColor = newFallbackBackgroundColor
            lastBlurredVersion = -1L
            needsInvalidate = true
        }
        if (needsInvalidate && isAttached) {
            invalidateDraw()
        }
    }

    override fun onAttach() {
        state.registerTarget(invalidator)
    }

    override fun onDetach() {
        state.unregisterTarget(invalidator)
        targetCoordinates = null
        targetOriginInWindow = Offset.Unspecified
        lastBlurredVersion = -1L
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        targetCoordinates = coordinates
        val pos = coordinates.positionInWindow()
        if (pos != targetOriginInWindow) {
            targetOriginInWindow = pos
            if (isAttached) {
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val srcOrigin = state.sourceOriginInWindow
        val tgtOrigin = targetCoordinates?.takeIf { it.isAttached }?.positionInWindow() ?: targetOriginInWindow
        if (tgtOrigin.isSpecified) {
            targetOriginInWindow = tgtOrigin
        }
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            state.hasRecorded &&
            !state.isRecording &&
            !isRecordingTarget &&
            state !in BackdropBlurCoordinator.activeSources &&
            srcOrigin.isSpecified &&
            tgtOrigin.isSpecified &&
            size.width.isFinite() &&
            size.height.isFinite() &&
            size.width > 1f &&
            size.height > 1f &&
            blurRadius > 0.05.dp
        ) {
            val radiusPx = blurRadius.toPx().coerceAtLeast(1f)
            val downsample = 0.5f
            // Align origin deltas to whole pixels to prevent sub-pixel shimmer during drags.
            val rawDx = srcOrigin.x - tgtOrigin.x
            val rawDy = srcOrigin.y - tgtOrigin.y
            val dx = if (rawDx.isFinite()) rawDx.roundToInt().toFloat() else 0f
            val dy = if (rawDy.isFinite()) rawDy.roundToInt().toFloat() else 0f
            val sourceOverlapsTarget = state.sourceSizePx.width > 0 &&
                state.sourceSizePx.height > 0 &&
                dx < size.width &&
                dy < size.height &&
                dx + state.sourceSizePx.width > 0f &&
                dy + state.sourceSizePx.height > 0f

            if (!sourceOverlapsTarget) {
                lastBlurredVersion = -1L
            } else {
                // Keep blur padding constant and even-pixel aligned so the downsampled GraphicsLayer
                // texture never resizes, reallocates, or shifts by half a pixel while dragging.
                val maxPad = 96f
                val padLeft = evenFloor(maxPad.coerceAtMost(maxOf(0f, -dx)))
                val padTop = evenFloor(maxPad.coerceAtMost(maxOf(0f, -dy)))
                val padRight = evenFloor(maxPad.coerceAtMost(maxOf(0f, (state.sourceSizePx.width + dx) - size.width)))
                val padBottom = evenFloor(maxPad.coerceAtMost(maxOf(0f, (state.sourceSizePx.height + dy) - size.height)))

                val scaledW = ((size.width + padLeft + padRight) * downsample).roundToInt().coerceAtLeast(1)
                val scaledH = ((size.height + padTop + padBottom) * downsample).roundToInt().coerceAtLeast(1)
                // Quantize to 1px steps in downsampled space to reduce RenderEffect churn.
                val effectRadiusPx = (radiusPx * downsample).roundToInt().toFloat().coerceIn(1f, 80f)
                // Smoothly fade the blur layer across 0..2.5dp instead of popping on/off at 0.5dp.
                val blurAlpha = (blurRadius.value / 2.5f).coerceIn(0f, 1f)

                if (effectRadiusPx != lastEffectRadiusPx) {
                    targetLayer.renderEffect = BlurEffect(effectRadiusPx, effectRadiusPx, TileMode.Clamp)
                    targetLayer.clip = true
                    lastEffectRadiusPx = effectRadiusPx
                }
                if (blurAlpha != lastAppliedAlpha) {
                    targetLayer.alpha = blurAlpha
                    lastAppliedAlpha = blurAlpha
                }

                // BlurEffect is applied when drawing targetLayer, so radius-only changes do not
                // need to re-record the cached backdrop display list.
                val currentVersion = state.sourceVersion
                val needsRecord = currentVersion != lastBlurredVersion ||
                    dx != lastBlurredDx ||
                    dy != lastBlurredDy ||
                    scaledW != lastBlurredScaledW ||
                    scaledH != lastBlurredScaledH ||
                    fallbackBackgroundColor != lastBlurredFallbackColor

                var canDrawBlurred = !needsRecord
                if (needsRecord) {
                    isRecordingTarget = true
                    try {
                        targetLayer.record(size = IntSize(scaledW, scaledH)) {
                            if (fallbackBackgroundColor != Color.Unspecified && fallbackBackgroundColor.alpha > 0.001f) {
                                drawRect(color = fallbackBackgroundColor)
                            }
                            scale(scaleX = downsample, scaleY = downsample, pivot = Offset.Zero) {
                                translate(left = dx + padLeft, top = dy + padTop) {
                                    drawLayer(state.graphicsLayer)
                                }
                            }
                        }
                        lastBlurredVersion = currentVersion
                        lastBlurredDx = dx
                        lastBlurredDy = dy
                        lastBlurredScaledW = scaledW
                        lastBlurredScaledH = scaledH
                        lastBlurredFallbackColor = fallbackBackgroundColor
                        canDrawBlurred = true
                    } catch (_: Exception) {
                        lastBlurredVersion = -1L
                        canDrawBlurred = false
                    } finally {
                        isRecordingTarget = false
                    }
                }

                if (canDrawBlurred && blurAlpha > 0.001f) {
                    clipRect {
                        translate(left = -padLeft, top = -padTop) {
                            scale(scaleX = 1f / downsample, scaleY = 1f / downsample, pivot = Offset.Zero) {
                                drawLayer(targetLayer)
                            }
                        }
                    }
                }
            }
        }
        drawContent()
    }
}

private fun evenFloor(v: Float): Float = ((v.coerceAtLeast(0f).toInt()) and 1.inv()).toFloat()

@Composable
fun isSdDarkTheme(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

internal const val GLASS_OPACITY_DEFAULT_ANCHOR = 0.14f

// Shared frosted glass & high-contrast legibility tokens matching MiniPlayerBar & LiquidBottomNavBar.
const val GLASS_FROSTED_ALPHA_DARK = 0.24f
const val GLASS_FROSTED_ALPHA_LIGHT = 0.34f
const val GLASS_SPECULAR_STRENGTH_DARK = 1.08f
const val GLASS_SPECULAR_STRENGTH_LIGHT = 1.28f
val GLASS_BLUR_RADIUS: Dp = 22.dp

fun glassFrostedAlpha(isDark: Boolean): Float =
    if (isDark) GLASS_FROSTED_ALPHA_DARK else GLASS_FROSTED_ALPHA_LIGHT

fun glassSpecularStrength(isDark: Boolean): Float =
    if (isDark) GLASS_SPECULAR_STRENGTH_DARK else GLASS_SPECULAR_STRENGTH_LIGHT

fun glassPrimaryTextColor(isDark: Boolean): Color =
    if (isDark) Color.White else Color(0xFF090F1E)

fun glassSecondaryTextColor(isDark: Boolean): Color =
    if (isDark) Color.White.copy(alpha = 0.88f) else Color(0xFF1E293B)

fun glassIconShadowColor(isDark: Boolean): Color =
    if (isDark) Color.Black.copy(alpha = 0.76f) else Color.White.copy(alpha = 0.78f)

@Composable
fun rememberGlassTextShadow(isDark: Boolean): Shadow = remember(isDark) {
    Shadow(
        color = if (isDark) Color.Black.copy(alpha = 0.86f) else Color.White.copy(alpha = 0.82f),
        offset = Offset(0f, 1f),
        blurRadius = 5f
    )
}

/**
 * High-contrast icon matching MiniPlayerBar and LiquidBottomNavBar: renders a subtle
 * offset drop-shadow silhouette behind the foreground icon so glyphs remain legible
 * over any bright or busy blurred backdrop.
 */
@Composable
fun GlassContrastIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    tint: Color,
    isDark: Boolean = isSdDarkTheme(),
    modifier: Modifier = Modifier
) {
    Box(contentAlignment = Alignment.Center) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            tint = glassIconShadowColor(isDark),
            modifier = modifier.offset(y = 0.8.dp)
        )
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier
        )
    }
}

internal fun resolveGlassFillAlpha(
    baseAlpha: Float,
    opacitySetting: Float,
    isDark: Boolean
): Float {
    val safeOpacity = if (opacitySetting.isFinite()) opacitySetting.coerceIn(0f, 1f) else GLASS_OPACITY_DEFAULT_ANCHOR
    val safeBase = baseAlpha.coerceIn(0f, 1f)
    return if (safeOpacity <= GLASS_OPACITY_DEFAULT_ANCHOR) {
        (safeBase * (safeOpacity / GLASS_OPACITY_DEFAULT_ANCHOR)).coerceIn(0f, 1f)
    } else {
        val solidMax = if (isDark) 0.95f else 0.97f
        val fraction = (safeOpacity - GLASS_OPACITY_DEFAULT_ANCHOR) / (1f - GLASS_OPACITY_DEFAULT_ANCHOR)
        (safeBase + (solidMax - safeBase) * fraction).coerceIn(0f, 1f)
    }
}

/**
 * Reusable glossy glassmorphism container with:
 * - Optional real-time GPU frosted backdrop blur (API 31+) with graceful fallback
 * - Translucent frosted vertical depth gradient
 * - Subtle ambient primary/secondary color sheen
 * - Top glossy specular reflection band + luminous glass catchlight
 * - Crisp diagonal luminous glass rim border
 */
@Composable
fun GlossyGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    shadowElevation: Dp = 6.dp,
    frostedAlpha: Float = 0.44f,
    specularStrength: Float = 0.90f,
    accentTint: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    backdropBlurState: BackdropBlurState? = null,
    blurRadius: Dp = 0.dp,
    forceDarkGlass: Boolean = false,
    surfaceTintColor: Color = Color.Unspecified,
    borderColorOverride: Color = Color.Unspecified,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = forceDarkGlass || isSdDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val rawIntensity = LocalLiquidGlassIntensity.current
    val rawOpacity = LocalLiquidGlassOpacity.current
    val glassIntensity = (if (rawIntensity.isFinite()) rawIntensity else 1f).coerceIn(0f, 1.5f)
    val glassOpacity = (if (rawOpacity.isFinite()) rawOpacity else GLASS_OPACITY_DEFAULT_ANCHOR).coerceIn(0f, 1.0f)
    val glassSurface = if (forceDarkGlass) Color(0xFF141218) else scheme.surface
    val glassBackground = if (forceDarkGlass) Color(0xFF0A090D) else scheme.background
    val effectiveBlurRadius = (blurRadius.value * glassIntensity).coerceAtLeast(0f).dp
    val effectiveSpecular = (specularStrength * glassIntensity).coerceIn(0f, 1.8f)
    val liveBlurBlend = if (backdropBlurState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (effectiveBlurRadius.value / 2.5f).coerceIn(0f, 1f)
    } else {
        0f
    }
    val baseFrostedAlpha = resolveGlassFillAlpha(
        baseAlpha = frostedAlpha,
        opacitySetting = glassOpacity,
        isDark = isDark
    )
    // Smoothly blend the non-blur fill boost across 0..2.5dp to prevent a sudden brightness jump.
    val effectiveFrostedAlpha = if (
        glassIntensity > 0.001f &&
        backdropBlurState != null &&
        glassOpacity > 0.02f
    ) {
        (baseFrostedAlpha + 0.06f * (1f - liveBlurBlend)).coerceAtMost(0.95f)
    } else {
        baseFrostedAlpha
    }

    // Optical glass body tint: keep center clearer when live blur is active so underlying colors bleed warmly through.
    val clarityScale = if (backdropBlurState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        1f - (0.34f * liveBlurBlend)
    } else {
        1f
    }
    val baseFillBrush = remember(isDark, glassSurface, glassBackground, accentTint, effectiveFrostedAlpha, clarityScale) {
        if (isDark) {
            val topA = (effectiveFrostedAlpha * 0.62f * clarityScale).coerceIn(0f, 0.96f)
            val midA = (effectiveFrostedAlpha * 0.42f * clarityScale).coerceIn(0f, 0.94f)
            val botA = (effectiveFrostedAlpha * 0.68f * clarityScale).coerceIn(0f, 0.97f)
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFF1F1C1A).copy(alpha = topA),
                    0.50f to glassSurface.copy(alpha = midA),
                    1.0f to glassBackground.copy(alpha = botA)
                )
            )
        } else {
            val topA = (effectiveFrostedAlpha * 0.78f * clarityScale).coerceIn(0f, 0.97f)
            val midA = (effectiveFrostedAlpha * 0.56f * clarityScale).coerceIn(0f, 0.95f)
            val botA = (effectiveFrostedAlpha * 0.66f * clarityScale).coerceIn(0f, 0.96f)
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = topA),
                    0.52f to glassSurface.copy(alpha = midA),
                    1.0f to glassBackground.copy(alpha = botA)
                )
            )
        }
    }

    // Convex liquid-lens inner reflection: luminous top dome highlight + clear middle + soft lower bounce.
    val specularGlossBrush = remember(isDark, effectiveSpecular, accentTint, glassIntensity) {
        val topAlpha = (if (isDark) 0.27f else 0.52f) * effectiveSpecular
        val upperMidAlpha = (if (isDark) 0.08f else 0.20f) * effectiveSpecular
        val bottomBounce = (if (isDark) 0.14f else 0.24f) * effectiveSpecular
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = topAlpha.coerceIn(0f, 0.70f)),
                0.24f to Color.White.copy(alpha = upperMidAlpha.coerceIn(0f, 0.34f)),
                0.56f to Color.Transparent,
                0.84f to accentTint.copy(alpha = (0.045f * glassIntensity).coerceIn(0f, 0.09f)),
                1.0f to Color.White.copy(alpha = bottomBounce.coerceIn(0f, 0.34f))
            )
        )
    }

    // Soft diagonal optical sweep creating realistic directional light refraction & curved depth.
    val diagonalFlareBrush = remember(isDark, effectiveSpecular, accentTint, glassIntensity) {
        val flareAlpha = (if (isDark) 0.16f else 0.34f) * effectiveSpecular
        val accentEchoAlpha = (if (isDark) 0.08f else 0.12f) * glassIntensity
        Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = flareAlpha.coerceIn(0f, 0.42f)),
                0.22f to Color.White.copy(alpha = (flareAlpha * 0.28f).coerceIn(0f, 0.16f)),
                0.50f to Color.Transparent,
                0.80f to accentTint.copy(alpha = accentEchoAlpha.coerceIn(0f, 0.14f)),
                1.00f to Color.White.copy(alpha = (flareAlpha * 0.45f).coerceIn(0f, 0.22f))
            )
        )
    }

    // Crisp double-edge 3D Liquid Glass rim (bright top-left lip & bottom-right bounce, subtle waist).
    val rimBorderBrush = remember(isDark, effectiveSpecular, accentTint, scheme.outline, glassIntensity) {
        val rimFactor = glassIntensity.coerceIn(0f, 1.5f)
        if (isDark) {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(
                        alpha = if (rimFactor <= 0.001f) 0.14f else (0.68f * effectiveSpecular).coerceIn(0.20f, 0.88f)
                    ),
                    0.24f to Color.White.copy(
                        alpha = if (rimFactor <= 0.001f) 0.08f else (0.30f * effectiveSpecular).coerceIn(0.10f, 0.46f)
                    ),
                    0.50f to Color.White.copy(
                        alpha = (0.11f * rimFactor).coerceIn(0.05f, 0.24f)
                    ),
                    0.76f to Color.White.copy(
                        alpha = (0.26f * effectiveSpecular).coerceIn(0.08f, 0.44f)
                    ),
                    1.00f to Color.White.copy(
                        alpha = if (rimFactor <= 0.001f) 0.12f else (0.50f * effectiveSpecular).coerceIn(0.14f, 0.70f)
                    )
                )
            )
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = (0.96f * rimFactor).coerceIn(0.22f, 1.0f)),
                    0.34f to Color.White.copy(alpha = (0.56f * rimFactor).coerceIn(0.14f, 0.78f)),
                    0.55f to accentTint.copy(alpha = (0.18f * rimFactor).coerceIn(0f, 0.28f)),
                    0.82f to Color.White.copy(alpha = (0.68f * rimFactor).coerceIn(0.16f, 0.84f)),
                    1.00f to scheme.outline.copy(alpha = 0.28f)
                )
            )
        }
    }

    val ambientShadow = if (isDark) Color.Black.copy(alpha = 0.38f) else accentTint.copy(alpha = 0.14f)
    val spotShadow = if (isDark) Color.Black.copy(alpha = 0.46f) else Color.Black.copy(alpha = 0.12f)
    val topCatchlightBrush = remember(isDark, effectiveSpecular) {
        Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = (if (isDark) 0.52f else 0.86f) * effectiveSpecular.coerceAtMost(1.3f)),
                Color.Transparent
            )
        )
    }
    val bottomCatchlightBrush = remember(isDark, effectiveSpecular) {
        Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = (if (isDark) 0.28f else 0.52f) * effectiveSpecular.coerceAtMost(1.3f)),
                Color.Transparent
            )
        )
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                ambientColor = ambientShadow,
                spotColor = spotShadow
            )
            .clip(shape)
            .then(
                if (backdropBlurState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Modifier.backdropBlurTarget(
                        state = backdropBlurState,
                        blurRadius = effectiveBlurRadius,
                        fallbackBackgroundColor = Color.Transparent
                    )
                } else {
                    Modifier
                }
            )
            .background(baseFillBrush)
            .then(
                if (surfaceTintColor != Color.Unspecified && surfaceTintColor.alpha > 0.001f) {
                    Modifier.background(surfaceTintColor)
                } else {
                    Modifier
                }
            )
            .drawBehind {
                if (glassIntensity > 0.001f) {
                    drawRect(brush = specularGlossBrush)
                    drawRect(brush = diagonalFlareBrush)
                    // Soft radial overhead light bloom anchored at top-left quadrant
                    val bloomRadius = (size.width * 0.55f).coerceAtLeast(size.height * 0.9f)
                    if (bloomRadius > 1f) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color.White.copy(
                                        alpha = (if (isDark) 0.13f else 0.28f) * effectiveSpecular.coerceAtMost(1.25f)
                                    ),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.18f, 0f),
                                radius = bloomRadius
                            ),
                            radius = bloomRadius,
                            center = Offset(size.width * 0.18f, 0f)
                        )
                    }
                    val insetPx = 1.dp.toPx()
                    val strokePx = 1.1.dp.toPx()
                    // Luminous overhead glass catchlight arc (soft halo + crisp filament)
                    drawLine(
                        brush = topCatchlightBrush,
                        start = Offset(size.width * 0.08f, insetPx + 0.6.dp.toPx()),
                        end = Offset(size.width * 0.92f, insetPx + 0.6.dp.toPx()),
                        strokeWidth = strokePx * 2.2f,
                        alpha = 0.28f
                    )
                    drawLine(
                        brush = topCatchlightBrush,
                        start = Offset(size.width * 0.10f, insetPx),
                        end = Offset(size.width * 0.90f, insetPx),
                        strokeWidth = strokePx
                    )
                    // Soft lower caustic bounce catchlight
                    drawLine(
                        brush = bottomCatchlightBrush,
                        start = Offset(size.width * 0.15f, (size.height - insetPx).coerceAtLeast(0f)),
                        end = Offset(size.width * 0.85f, (size.height - insetPx).coerceAtLeast(0f)),
                        strokeWidth = strokePx
                    )
                }
            }
            .border(
                width = 1.2.dp,
                brush = if (borderColorOverride != Color.Unspecified && borderColorOverride.alpha > 0.001f) {
                    SolidColor(borderColorOverride)
                } else {
                    rimBorderBrush
                },
                shape = shape
            )
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/**
 * Smoothly derives a 0f..1f header reveal fraction from a LazyListState scroll position.
 * At rest (0f) the header blends seamlessly with the background; as the user scrolls past
 * [threshold], it transitions smoothly to 1f (frosted blurred glass with luminous bottom rim).
 */
@Composable
fun rememberHeaderScrollFraction(
    listState: LazyListState,
    threshold: Dp = 44.dp
): Float {
    val thresholdPx = with(LocalDensity.current) { threshold.toPx().coerceAtLeast(1f) }
    val fraction by remember(listState, thresholdPx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (listState.firstVisibleItemScrollOffset / thresholdPx).coerceIn(0f, 1f)
            }
        }
    }
    return fraction
}

/**
 * Full-width edge-to-edge Liquid Glass top header bar with live GPU backdrop blur (API 31+)
 * and refractive translucent tint + bottom glass catchlight rim, so any content scrolling
 * underneath blurs and refracts visibly through the header.
 *
 * When [scrollFraction] is 0f, the header blends seamlessly with the background (no tint slab,
 * no specular sheen, no blur, no bottom edge line). As [scrollFraction] rises toward 1f, the
 * frosted glass, lighting, and bottom catchlight rim fade in smoothly.
 */
@Composable
fun LiquidGlassTopHeaderBar(
    backdropBlurState: BackdropBlurState,
    modifier: Modifier = Modifier,
    fallbackBackgroundColor: Color = MaterialTheme.colorScheme.background,
    blurRadius: Dp = 15.dp,
    accentTint: Color = MaterialTheme.colorScheme.primary,
    scrollFraction: Float = 1f,
    compactLandscapeTopPadding: Boolean = false,
    onHeightChanged: ((Int) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = isSdDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val headerTopInsetModifier = Modifier
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
        .padding(top = if (compactLandscapeTopPadding) 0.dp else 2.dp)
    // Header styling is intentionally decoupled from the Liquid Glass slider settings so it stays static.
    val glassIntensity = 0.27f
    val glassOpacity = 0.12f
    val safeScrollFraction = (if (scrollFraction.isFinite()) scrollFraction else 1f).coerceIn(0f, 1f)

    val animatedScrollFraction by animateFloatAsState(
        targetValue = safeScrollFraction,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "header_scroll_reveal"
    )
    val effectiveBlurRadius = (blurRadius.value * glassIntensity * animatedScrollFraction)
        .coerceAtLeast(0f).dp
    val liveBlurBlend = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (effectiveBlurRadius.value / 2.5f).coerceIn(0f, 1f)
    } else {
        0f
    }

    val glassTintBrush = remember(isDark, liveBlurBlend, scheme.surface, fallbackBackgroundColor, animatedScrollFraction) {
        val reveal = animatedScrollFraction
        fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
        if (isDark) {
            val restTop = 0.78f
            val restMid = 0.56f
            val restLow = 0.24f
            val scrolledTop = maxOf(0.82f, resolveGlassFillAlpha(lerp(0.92f, 0.78f, liveBlurBlend), glassOpacity, isDark = true))
            val scrolledMid = maxOf(0.62f, resolveGlassFillAlpha(lerp(0.74f, 0.58f, liveBlurBlend), glassOpacity, isDark = true))
            val scrolledLow = maxOf(0.28f, resolveGlassFillAlpha(lerp(0.40f, 0.26f, liveBlurBlend), glassOpacity, isDark = true))
            val darkBase = Color.Black
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to darkBase.copy(alpha = lerp(restTop, scrolledTop, reveal).coerceIn(0f, 0.96f)),
                    0.56f to darkBase.copy(alpha = lerp(restMid, scrolledMid, reveal).coerceIn(0f, 0.88f)),
                    0.88f to darkBase.copy(alpha = lerp(restLow, scrolledLow, reveal).coerceIn(0f, 0.64f)),
                    1.00f to Color.Transparent
                )
            )
        } else {
            val lightDarkTint = Color(0xFF0F172A)
            val restTop = 0.44f
            val restMid = 0.30f
            val restLow = 0.12f
            val scrolledTop = maxOf(0.48f, resolveGlassFillAlpha(lerp(0.58f, 0.46f, liveBlurBlend), glassOpacity, isDark = false))
            val scrolledMid = maxOf(0.34f, resolveGlassFillAlpha(lerp(0.42f, 0.32f, liveBlurBlend), glassOpacity, isDark = false))
            val scrolledLow = maxOf(0.14f, resolveGlassFillAlpha(lerp(0.22f, 0.14f, liveBlurBlend), glassOpacity, isDark = false))
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to lightDarkTint.copy(alpha = lerp(restTop, scrolledTop, reveal).coerceIn(0f, 0.64f)),
                    0.56f to lightDarkTint.copy(alpha = lerp(restMid, scrolledMid, reveal).coerceIn(0f, 0.48f)),
                    0.88f to lightDarkTint.copy(alpha = lerp(restLow, scrolledLow, reveal).coerceIn(0f, 0.28f)),
                    1.00f to Color.Transparent
                )
            )
        }
    }

    val specularSheenBrush = remember(isDark, accentTint, animatedScrollFraction) {
        val factor = glassIntensity * animatedScrollFraction
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = ((if (isDark) 0.08f else 0.14f) * factor).coerceIn(0f, 0.24f)),
                0.36f to Color.White.copy(alpha = ((if (isDark) 0.02f else 0.05f) * factor).coerceIn(0f, 0.10f)),
                0.72f to Color.Transparent,
                1.00f to Color.White.copy(alpha = ((if (isDark) 0.05f else 0.10f) * factor).coerceIn(0f, 0.16f))
            )
        )
    }

    val bottomRimBrush = remember(isDark, accentTint, animatedScrollFraction) {
        val factor = glassIntensity * animatedScrollFraction
        Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = ((if (isDark) 0.34f else 0.70f) * factor).coerceIn(0f, 0.88f)),
                accentTint.copy(alpha = (0.14f * factor).coerceIn(0f, 0.26f)),
                Color.White.copy(alpha = ((if (isDark) 0.30f else 0.62f) * factor).coerceIn(0f, 0.82f)),
                Color.Transparent
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onHeightChanged != null) {
                    Modifier.onSizeChanged { onHeightChanged(it.height) }
                } else {
                    Modifier
                }
            )
            .clipToBounds()
            .then(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && effectiveBlurRadius > 0.2.dp) {
                    Modifier.backdropBlurTarget(
                        state = backdropBlurState,
                        blurRadius = effectiveBlurRadius,
                        fallbackBackgroundColor = fallbackBackgroundColor
                    )
                } else {
                    Modifier
                }
            )
            .background(glassTintBrush)
            .drawBehind {
                if (glassIntensity > 0.001f && animatedScrollFraction > 0.01f) {
                    drawRect(brush = specularSheenBrush)
                    val y = (size.height - 0.85.dp.toPx()).coerceAtLeast(0f)
                    drawLine(
                        brush = bottomRimBrush,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 0.85.dp.toPx()
                    )
                }
            }
            .then(headerTopInsetModifier)
    ) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            content()
        }
    }
}

/**
 * Glossy frosted glass icon button maintaining a 48.dp accessible touch target,
 * with optional real-time GPU backdrop blur (API 31+) and luminous glass specular sheen.
 */
@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    shape: Shape = CircleShape,
    selected: Boolean = false,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    backdropBlurState: BackdropBlurState? = null,
    blurRadius: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = isSdDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val useLiveBlur = backdropBlurState != null && blurRadius > 0.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val bgBrush = remember(isDark, selected, useLiveBlur, scheme.primary, scheme.secondary, scheme.surface, scheme.background) {
        if (selected) {
            Brush.verticalGradient(
                colors = listOf(
                    scheme.primary.copy(alpha = 0.92f),
                    scheme.secondary.copy(alpha = 0.85f)
                )
            )
        } else if (isDark) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to Color(0xFF1F1C1A).copy(alpha = if (useLiveBlur) 0.22f else 0.28f),
                    0.50f to scheme.surface.copy(alpha = if (useLiveBlur) 0.18f else 0.24f),
                    1.00f to scheme.background.copy(alpha = if (useLiveBlur) 0.26f else 0.34f)
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = if (useLiveBlur) 0.42f else 0.54f),
                    0.52f to scheme.surface.copy(alpha = if (useLiveBlur) 0.28f else 0.36f),
                    1.00f to scheme.background.copy(alpha = if (useLiveBlur) 0.34f else 0.42f)
                )
            )
        }
    }

    val borderBrush = remember(isDark, selected, scheme.primary, scheme.outline) {
        if (selected) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.78f),
                    scheme.primary.copy(alpha = 0.44f),
                    Color.White.copy(alpha = 0.48f)
                )
            )
        } else if (isDark) {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.72f),
                    0.35f to Color.White.copy(alpha = 0.28f),
                    0.65f to Color.White.copy(alpha = 0.16f),
                    1.00f to Color.White.copy(alpha = 0.52f)
                )
            )
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.96f),
                    0.45f to scheme.primary.copy(alpha = 0.16f),
                    0.82f to Color.White.copy(alpha = 0.68f),
                    1.00f to scheme.outline.copy(alpha = 0.28f)
                )
            )
        }
    }

    val iconColor = if (selected) scheme.onPrimary else glassPrimaryTextColor(isDark)

    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = if (selected) 8.dp else 6.dp,
                shape = shape,
                ambientColor = if (selected) scheme.primary.copy(alpha = 0.34f) else Color.Black.copy(alpha = 0.30f),
                spotColor = if (selected) scheme.primary.copy(alpha = 0.34f) else Color.Black.copy(alpha = 0.36f)
            )
            .clip(shape)
            .then(
                if (useLiveBlur && backdropBlurState != null) {
                    Modifier.backdropBlurTarget(
                        state = backdropBlurState,
                        blurRadius = blurRadius,
                        fallbackBackgroundColor = Color.Transparent
                    )
                } else {
                    Modifier
                }
            )
            .background(bgBrush)
            .drawBehind {
                // Soft top-left glass specular dome reflection for button depth
                val r = this.size.minDimension * 0.62f
                if (r > 1f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (selected) 0.30f else if (isDark) 0.20f else 0.56f),
                                Color.Transparent
                            ),
                            center = Offset(this.size.width * 0.28f, this.size.height * 0.16f),
                            radius = r
                        ),
                        radius = r,
                        center = Offset(this.size.width * 0.28f, this.size.height * 0.16f)
                    )
                }
                val inset = 1.dp.toPx()
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = if (selected) 0.72f else if (isDark) 0.42f else 0.85f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(this.size.width * 0.20f, inset),
                    end = Offset(this.size.width * 0.80f, inset),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .border(1.1.dp, borderBrush, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides iconColor) {
            content()
        }
    }
}

/**
 * Frosted glossy glass filter pill with GPU-blurred ambient glow, translucent glass body,
 * overhead specular reflection, and luminous rim border.
 */
@Composable
fun GlassFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(999.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = isSdDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val supportsNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val interactionSource = remember { MutableInteractionSource() }

    val ambientGlowBrush = remember(selected, isDark, scheme.primary, scheme.secondary, scheme.tertiary) {
        if (selected) {
            Brush.horizontalGradient(
                colors = listOf(
                    scheme.primary.copy(alpha = 0.85f),
                    scheme.secondary.copy(alpha = 0.78f),
                    scheme.tertiary.copy(alpha = 0.65f)
                )
            )
        } else if (isDark) {
            Brush.horizontalGradient(
                colors = listOf(
                    scheme.primary.copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.12f),
                    scheme.secondary.copy(alpha = 0.20f)
                )
            )
        } else {
            Brush.horizontalGradient(
                colors = listOf(
                    scheme.primary.copy(alpha = 0.16f),
                    Color.White.copy(alpha = 0.55f),
                    scheme.secondary.copy(alpha = 0.14f)
                )
            )
        }
    }

    val glassFillBrush = remember(selected, isDark, scheme.primary, scheme.secondary, scheme.surface) {
        if (selected) {
            Brush.verticalGradient(
                colors = listOf(
                    scheme.primary.copy(alpha = 0.80f),
                    scheme.secondary.copy(alpha = 0.72f)
                )
            )
        } else if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.18f),
                    scheme.surface.copy(alpha = 0.44f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.82f),
                    scheme.surface.copy(alpha = 0.56f)
                )
            )
        }
    }

    val rimBrush = remember(selected, isDark, scheme.primary, scheme.outline) {
        if (selected) {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.88f),
                    0.38f to scheme.primary.copy(alpha = 0.45f),
                    0.78f to Color.White.copy(alpha = 0.48f),
                    1.00f to Color.White.copy(alpha = 0.64f)
                )
            )
        } else if (isDark) {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.62f),
                    0.32f to Color.White.copy(alpha = 0.22f),
                    0.65f to Color.White.copy(alpha = 0.14f),
                    1.00f to Color.White.copy(alpha = 0.42f)
                )
            )
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.96f),
                    0.45f to scheme.primary.copy(alpha = 0.20f),
                    0.82f to Color.White.copy(alpha = 0.64f),
                    1.00f to scheme.outline.copy(alpha = 0.34f)
                )
            )
        }
    }

    val textColor = if (selected) scheme.onPrimary else glassPrimaryTextColor(isDark)
    val labelShadow = rememberGlassTextShadow(if (selected) true else isDark)

    Box(
        modifier = modifier
            .shadow(
                elevation = if (selected) 8.dp else 6.dp,
                shape = shape,
                ambientColor = if (selected) scheme.primary.copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.28f),
                spotColor = if (selected) scheme.primary.copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.34f)
            )
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Tab,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        // Blurred ambient glass light underneath the frosted pill surface
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(
                    if (supportsNativeBlur) {
                        Modifier.blur(
                            radius = 14.dp,
                            edgeTreatment = BlurredEdgeTreatment.Rectangle
                        )
                    } else {
                        Modifier
                    }
                )
                .background(ambientGlowBrush)
        )
        val glossBrush = remember(selected, isDark) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = if (selected) 0.32f else if (isDark) 0.20f else 0.58f),
                    0.45f to Color.White.copy(alpha = 0.04f),
                    1.0f to Color.Transparent
                )
            )
        }
        // Frosted glass sheen + catchlight + crisp border
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(glassFillBrush)
                .drawBehind {
                    drawRect(brush = glossBrush)
                    val inset = 1.dp.toPx()
                    // Overhead catchlight reflection
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (selected) 0.80f else if (isDark) 0.44f else 0.86f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(size.width * 0.14f, inset),
                        end = Offset(size.width * 0.86f, inset),
                        strokeWidth = 1.dp.toPx()
                    )
                    // Lower caustic bounce
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (selected) 0.34f else if (isDark) 0.18f else 0.42f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(size.width * 0.22f, (size.height - inset).coerceAtLeast(0f)),
                        end = Offset(size.width * 0.78f, (size.height - inset).coerceAtLeast(0f)),
                        strokeWidth = 0.9.dp.toPx()
                    )
                }
                .border(1.dp, rimBrush, shape)
        )
        CompositionLocalProvider(LocalContentColor provides textColor) {
            ProvideTextStyle(LocalTextStyle.current.copy(shadow = labelShadow)) {
                content()
            }
        }
    }
}

@Immutable
private data class BackdropTransitionState(
    val transitionKey: Any,
    val artworkUrl: String
)

/**
 * Full-bleed smoothly crossfading blurred album art background with adaptive
 * glassmorphism scrims for guaranteed foreground legibility across Light & Dark themes.
 */
@Composable
fun BlurredAlbumBackdrop(
    artworkUrl: String?,
    modifier: Modifier = Modifier,
    blurRadius: Dp = 38.dp,
    scrimAlphaMultiplier: Float = 1f,
    useAmbientHalo: Boolean = false,
    forceImmersiveDark: Boolean = false,
    transitionKey: Any? = null
) {
    val context = LocalContext.current
    val isDark = forceImmersiveDark || isSdDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val supportsNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val isAndroid12Family = Build.VERSION.SDK_INT == Build.VERSION_CODES.S ||
        Build.VERSION.SDK_INT == Build.VERSION_CODES.S_V2
    val effectiveBlurRadius = if (isAndroid12Family) blurRadius.coerceAtMost(24.dp) else blurRadius
    val effectiveEdgeTreatment = if (isAndroid12Family) {
        BlurredEdgeTreatment.Rectangle
    } else {
        BlurredEdgeTreatment.Unbounded
    }

    val fallbackBrush = remember(isDark, forceImmersiveDark, scheme.background, scheme.primary, scheme.secondary) {
        if (forceImmersiveDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF2B2830),
                    Color(0xFF1D1B22),
                    Color(0xFF141318)
                )
            )
        } else if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    SdIndigo.copy(alpha = 0.32f),
                    scheme.surface,
                    scheme.background
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    scheme.primaryContainer.copy(alpha = 0.72f),
                    scheme.surface,
                    scheme.background
                )
            )
        }
    }

    val rawUrl = com.sdmusic.app.ui.components.normalizeArtworkUrl(artworkUrl)
    val effectiveTransitionState = remember(transitionKey, rawUrl) {
        BackdropTransitionState(
            transitionKey = transitionKey ?: rawUrl,
            artworkUrl = rawUrl
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(fallbackBrush)
    ) {
        AnimatedContent(
            targetState = effectiveTransitionState,
            contentKey = { it.transitionKey },
            transitionSpec = {
                if (transitionKey != null && initialState.transitionKey == targetState.transitionKey) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(durationMillis = 450)) togetherWith fadeOut(tween(durationMillis = 450))
                }
            },
            label = "blurred_album_backdrop_crossfade",
            modifier = Modifier.fillMaxSize()
        ) { target ->
            val url = target.artworkUrl
            if (url.isNotBlank()) {
                val request = remember(context, url, supportsNativeBlur, isAndroid12Family) {
                    ImageRequest.Builder(context)
                        .data(url)
                        .diskCacheKey(url)
                        .memoryCacheKey("${url}_backdrop_${if (supportsNativeBlur) "gpu" else "sw"}_${if (isAndroid12Family) "a12" else "std"}")
                        .precision(Precision.INEXACT)
                        .scale(Scale.FILL)
                        .size(if (supportsNativeBlur) 180 else 72)
                        .apply {
                            if (!supportsNativeBlur) {
                                allowHardware(false)
                                transformations(FastBoxBlurTransformation(radius = 8))
                            } else {
                                allowRgb565(!isAndroid12Family)
                            }
                        }
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // Overscale slightly so blurred edges stay edge-to-edge without empty margins
                            scaleX = 1.24f
                            scaleY = 1.24f
                        }
                        .then(
                            if (supportsNativeBlur) {
                                Modifier.blur(
                                    radius = effectiveBlurRadius,
                                    edgeTreatment = effectiveEdgeTreatment
                                )
                            } else {
                                Modifier
                            }
                        )
                )
            }
        }

        // Atmospheric tonal veil so album art colors shine through while keeping foreground crisp
        val scrimBrush = remember(isDark, forceImmersiveDark, scheme.background, scheme.surface, scrimAlphaMultiplier) {
            if (forceImmersiveDark) {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = (0.24f * scrimAlphaMultiplier).coerceIn(0.10f, 0.80f)),
                        0.45f to Color.Black.copy(alpha = (0.34f * scrimAlphaMultiplier).coerceIn(0.15f, 0.85f)),
                        0.78f to Color.Black.copy(alpha = (0.46f * scrimAlphaMultiplier).coerceIn(0.20f, 0.90f)),
                        1.0f to Color.Black.copy(alpha = (0.56f * scrimAlphaMultiplier).coerceIn(0.25f, 0.94f))
                    )
                )
            } else if (isDark) {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFF060A14).copy(alpha = (0.48f * scrimAlphaMultiplier).coerceIn(0.2f, 0.90f)),
                        0.42f to Color(0xFF0A1022).copy(alpha = (0.54f * scrimAlphaMultiplier).coerceIn(0.2f, 0.90f)),
                        0.76f to Color(0xFF060A14).copy(alpha = (0.76f * scrimAlphaMultiplier).coerceIn(0.3f, 0.95f)),
                        1.0f to Color(0xFF04070F).copy(alpha = (0.88f * scrimAlphaMultiplier).coerceIn(0.4f, 0.97f))
                    )
                )
            } else {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = (0.52f * scrimAlphaMultiplier).coerceIn(0.25f, 0.90f)),
                        0.45f to scheme.surface.copy(alpha = (0.64f * scrimAlphaMultiplier).coerceIn(0.30f, 0.92f)),
                        0.82f to scheme.background.copy(alpha = (0.80f * scrimAlphaMultiplier).coerceIn(0.40f, 0.95f)),
                        1.0f to scheme.background.copy(alpha = (0.90f * scrimAlphaMultiplier).coerceIn(0.50f, 0.97f))
                    )
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimBrush)
        )

        if (useAmbientHalo) {
            val haloColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.35f)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(haloColor, Color.Transparent),
                                center = Offset(size.width * 0.5f, size.height * 0.28f),
                                radius = minOf(size.width, size.height) * 0.72f
                            )
                        )
                    }
            )
        }
    }
}
