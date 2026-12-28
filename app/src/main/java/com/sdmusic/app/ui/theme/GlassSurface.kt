package com.sdmusic.app.ui.theme

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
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
            state.notifySourceDrawn()
        }
    }

    override fun ContentDrawScope.draw() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            drawContent()
            return
        }
        val w = size.width.roundToInt()
        val h = size.height.roundToInt()
        if (w <= 0 || h <= 0 || state.isRecording) {
            drawContent()
            return
        }

        val targetSize = IntSize(w, h)
        val isNestedInOuterSource = BackdropBlurCoordinator.activeRecordDepth > 0
        state.sourceSizePx = targetSize
        state.isRecording = true
        BackdropBlurCoordinator.activeRecordDepth++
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
        } finally {
            state.isRecording = false
            BackdropBlurCoordinator.activeRecordDepth--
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

    private var targetOriginInWindow: Offset = Offset.Unspecified
    private var lastEffectRadiusPx: Float = -1f
    private var lastAppliedAlpha: Float = -1f
    private var lastBlurredVersion: Long = -1L
    private var lastBlurredDx: Float = Float.NaN
    private var lastBlurredDy: Float = Float.NaN
    private var lastBlurredScaledW: Int = -1
    private var lastBlurredScaledH: Int = -1
    private var lastBlurredFallbackColor: Color = Color.Unspecified
    private val invalidator: () -> Unit = {
        if (isAttached) {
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
        lastBlurredVersion = -1L
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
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
        val tgtOrigin = targetOriginInWindow
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            state.hasRecorded &&
            !state.isRecording &&
            srcOrigin.isSpecified &&
            tgtOrigin.isSpecified &&
            size.width > 1f &&
            size.height > 1f &&
            blurRadius > 0.05.dp
        ) {
            val radiusPx = blurRadius.toPx().coerceAtLeast(1f)
            val downsample = 0.5f
            // Align origin deltas to whole pixels to prevent sub-pixel shimmer during drags.
            val dx = (srcOrigin.x - tgtOrigin.x).roundToInt().toFloat()
            val dy = (srcOrigin.y - tgtOrigin.y).roundToInt().toFloat()

            // Keep blur padding constant and even-pixel aligned so the downsampled GraphicsLayer
            // texture never resizes, reallocates, or shifts by half a pixel while dragging.
            val maxPad = 96f
            fun evenFloor(v: Float): Float = ((v.coerceAtLeast(0f).toInt()) and 1.inv()).toFloat()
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

            if (needsRecord) {
                targetLayer.record(size = IntSize(scaledW, scaledH)) {
                    if (fallbackBackgroundColor != Color.Unspecified) {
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
            }

            if (blurAlpha > 0.001f) {
                clipRect {
                    translate(left = -padLeft, top = -padTop) {
                        scale(scaleX = 1f / downsample, scaleY = 1f / downsample, pivot = Offset.Zero) {
                            drawLayer(targetLayer)
                        }
                    }
                }
            }
        }
        drawContent()
    }
}

@Composable
fun isSdDarkTheme(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

internal const val GLASS_OPACITY_DEFAULT_ANCHOR = 0.14f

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
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = forceDarkGlass || isSdDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val glassIntensity = LocalLiquidGlassIntensity.current.coerceIn(0f, 1.5f)
    val glassOpacity = LocalLiquidGlassOpacity.current.coerceIn(0f, 1.0f)
    val glassSurface = if (forceDarkGlass) Color(0xFF161A26) else scheme.surface
    val glassBackground = if (forceDarkGlass) Color(0xFF0A0E18) else scheme.background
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
        (baseFrostedAlpha + 0.08f * (1f - liveBlurBlend)).coerceAtMost(0.95f)
    } else {
        baseFrostedAlpha
    }

    val baseFillBrush = remember(isDark, glassSurface, glassBackground, accentTint, effectiveFrostedAlpha) {
        if (isDark) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to glassSurface.copy(alpha = (effectiveFrostedAlpha * 0.72f).coerceIn(0f, 0.96f)),
                    0.55f to glassSurface.copy(alpha = (effectiveFrostedAlpha * 0.56f).coerceIn(0f, 0.94f)),
                    1.0f to glassBackground.copy(alpha = (effectiveFrostedAlpha * 0.76f).coerceIn(0f, 0.97f))
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = (effectiveFrostedAlpha * 0.85f).coerceIn(0f, 0.97f)),
                    0.55f to glassSurface.copy(alpha = (effectiveFrostedAlpha * 0.66f).coerceIn(0f, 0.95f)),
                    1.0f to glassBackground.copy(alpha = (effectiveFrostedAlpha * 0.72f).coerceIn(0f, 0.96f))
                )
            )
        }
    }

    val specularGlossBrush = remember(isDark, effectiveSpecular, accentTint, glassIntensity) {
        val topAlpha = (if (isDark) 0.10f else 0.32f) * effectiveSpecular
        val midAlpha = (if (isDark) 0.03f else 0.09f) * effectiveSpecular
        val accentAlpha = (if (isDark) 0.025f else 0.018f) * glassIntensity.coerceAtMost(1.5f)
        val bottomAlpha = (if (isDark) 0.02f else 0.05f) * glassIntensity.coerceAtMost(1.5f)
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = topAlpha.coerceIn(0f, 0.52f)),
                0.35f to Color.White.copy(alpha = midAlpha.coerceIn(0f, 0.24f)),
                0.68f to accentTint.copy(alpha = accentAlpha.coerceIn(0f, 0.08f)),
                1.0f to Color.White.copy(alpha = bottomAlpha.coerceIn(0f, 0.12f))
            )
        )
    }

    val rimBorderBrush = remember(isDark, effectiveSpecular, accentTint, scheme.outline, glassIntensity) {
        val rimFactor = glassIntensity.coerceIn(0f, 1.5f)
        if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(
                        alpha = if (rimFactor <= 0.001f) 0.10f else (0.24f * effectiveSpecular).coerceIn(0.10f, 0.44f)
                    ),
                    accentTint.copy(alpha = (0.16f * rimFactor).coerceIn(0f, 0.28f)),
                    Color.White.copy(alpha = (0.08f * rimFactor).coerceIn(0.04f, 0.16f))
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = (0.66f * rimFactor).coerceIn(0f, 0.86f)),
                    accentTint.copy(alpha = (0.14f * rimFactor).coerceIn(0f, 0.24f)),
                    scheme.outline.copy(alpha = 0.24f)
                )
            )
        }
    }

    val ambientShadow = if (isDark) Color.Black.copy(alpha = 0.26f) else accentTint.copy(alpha = 0.09f)
    val catchlightBrush = remember(isDark, effectiveSpecular) {
        Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = (if (isDark) 0.16f else 0.46f) * effectiveSpecular.coerceAtMost(1.35f)),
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
                spotColor = ambientShadow
            )
            .clip(shape)
            .then(
                if (backdropBlurState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Modifier.backdropBlurTarget(
                        state = backdropBlurState,
                        blurRadius = effectiveBlurRadius,
                        fallbackBackgroundColor = scheme.background
                    )
                } else {
                    Modifier
                }
            )
            .background(baseFillBrush)
            .drawBehind {
                if (glassIntensity > 0.001f) {
                    drawRect(brush = specularGlossBrush)
                    // Crisp overhead glass catchlight sheen along top rim
                    drawLine(
                        brush = catchlightBrush,
                        start = Offset(0f, 1.dp.toPx()),
                        end = Offset(size.width, 1.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
            .border(width = 1.dp, brush = rimBorderBrush, shape = shape)
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/**
 * Full-width edge-to-edge Liquid Glass top header bar with live GPU backdrop blur (API 31+)
 * and refractive translucent tint + bottom glass catchlight rim, so any content scrolling
 * underneath blurs and refracts visibly through the header.
 */
@Composable
fun LiquidGlassTopHeaderBar(
    backdropBlurState: BackdropBlurState,
    modifier: Modifier = Modifier,
    fallbackBackgroundColor: Color = MaterialTheme.colorScheme.background,
    blurRadius: Dp = 15.dp,
    accentTint: Color = MaterialTheme.colorScheme.primary,
    compactLandscapeTopPadding: Boolean = false,
    onHeightChanged: ((Int) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = isSdDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val headerTopInsetModifier = Modifier
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
        .padding(top = if (compactLandscapeTopPadding) 0.dp else 2.dp)
    val glassIntensity = LocalLiquidGlassIntensity.current.coerceIn(0f, 1.5f)
    val glassOpacity = LocalLiquidGlassOpacity.current.coerceIn(0f, 1.0f)
    val effectiveBlurRadius = (blurRadius.value * glassIntensity).coerceAtLeast(0f).dp
    val liveBlurBlend = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (effectiveBlurRadius.value / 2.5f).coerceIn(0f, 1f)
    } else {
        0f
    }

    val glassTintBrush = remember(isDark, liveBlurBlend, scheme.surface, fallbackBackgroundColor, glassOpacity) {
        val baseColor = if (fallbackBackgroundColor != Color.Unspecified) {
            fallbackBackgroundColor
        } else {
            scheme.background
        }
        fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
        if (isDark) {
            val topBase = lerp(0.42f, 0.08f, liveBlurBlend)
            val midBase = lerp(0.22f, 0.04f, liveBlurBlend)
            val lowBase = lerp(0.08f, 0.02f, liveBlurBlend)
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to baseColor.copy(alpha = resolveGlassFillAlpha(topBase, glassOpacity, isDark = true)),
                    0.56f to scheme.surface.copy(alpha = resolveGlassFillAlpha(midBase, glassOpacity, isDark = true)),
                    0.86f to scheme.surface.copy(alpha = resolveGlassFillAlpha(lowBase, glassOpacity, isDark = true)),
                    1.00f to Color.Transparent
                )
            )
        } else {
            val topBase = lerp(0.44f, 0.12f, liveBlurBlend)
            val midBase = lerp(0.26f, 0.07f, liveBlurBlend)
            val lowBase = lerp(0.10f, 0.03f, liveBlurBlend)
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = resolveGlassFillAlpha(topBase, glassOpacity, isDark = false)),
                    0.56f to Color.White.copy(alpha = resolveGlassFillAlpha(midBase, glassOpacity, isDark = false)),
                    0.86f to scheme.surface.copy(alpha = resolveGlassFillAlpha(lowBase, glassOpacity, isDark = false)),
                    1.00f to Color.Transparent
                )
            )
        }
    }

    val specularSheenBrush = remember(isDark, accentTint, glassIntensity) {
        val factor = glassIntensity.coerceIn(0f, 1.5f)
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = ((if (isDark) 0.05f else 0.14f) * factor).coerceIn(0f, 0.30f)),
                0.38f to Color.White.copy(alpha = ((if (isDark) 0.015f else 0.05f) * factor).coerceIn(0f, 0.14f)),
                0.72f to Color.Transparent,
                1.00f to Color.White.copy(alpha = ((if (isDark) 0.03f else 0.08f) * factor).coerceIn(0f, 0.18f))
            )
        )
    }

    val bottomRimBrush = remember(isDark, accentTint, glassIntensity) {
        val factor = glassIntensity.coerceIn(0f, 1.5f)
        Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = ((if (isDark) 0.12f else 0.44f) * factor).coerceIn(0f, 0.72f)),
                accentTint.copy(alpha = (0.10f * factor).coerceIn(0f, 0.22f)),
                Color.White.copy(alpha = ((if (isDark) 0.10f else 0.40f) * factor).coerceIn(0f, 0.66f)),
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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
                if (glassIntensity > 0.001f) {
                    drawRect(brush = specularSheenBrush)
                    val y = (size.height - 0.75.dp.toPx()).coerceAtLeast(0f)
                    drawLine(
                        brush = bottomRimBrush,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 0.75.dp.toPx()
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

    val bgBrush = remember(isDark, selected, useLiveBlur, scheme.primary, scheme.secondary, scheme.surface) {
        if (selected) {
            Brush.verticalGradient(
                colors = listOf(
                    scheme.primary.copy(alpha = 0.92f),
                    scheme.secondary.copy(alpha = 0.85f)
                )
            )
        } else if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (useLiveBlur) 0.14f else 0.12f),
                    Color.White.copy(alpha = if (useLiveBlur) 0.05f else 0.04f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (useLiveBlur) 0.46f else 0.56f),
                    scheme.surface.copy(alpha = if (useLiveBlur) 0.26f else 0.34f)
                )
            )
        }
    }

    val borderBrush = remember(isDark, selected, scheme.primary, scheme.outline) {
        if (selected) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.62f),
                    scheme.primary.copy(alpha = 0.44f)
                )
            )
        } else if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.28f),
                    scheme.primary.copy(alpha = 0.14f),
                    Color.White.copy(alpha = 0.08f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.72f),
                    scheme.primary.copy(alpha = 0.14f),
                    scheme.outline.copy(alpha = 0.26f)
                )
            )
        }
    }

    val iconColor = if (selected) scheme.onPrimary else scheme.onSurface

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(
                if (useLiveBlur) {
                    Modifier.backdropBlurTarget(
                        state = backdropBlurState!!,
                        blurRadius = blurRadius,
                        fallbackBackgroundColor = scheme.background
                    )
                } else {
                    Modifier
                }
            )
            .background(bgBrush)
            .border(1.dp, borderBrush, shape)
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
                colors = listOf(
                    Color.White.copy(alpha = 0.72f),
                    scheme.primary.copy(alpha = 0.45f),
                    Color.White.copy(alpha = 0.35f)
                )
            )
        } else if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.36f),
                    scheme.primary.copy(alpha = 0.22f),
                    Color.White.copy(alpha = 0.12f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.96f),
                    scheme.primary.copy(alpha = 0.22f),
                    scheme.outline.copy(alpha = 0.38f)
                )
            )
        }
    }

    val textColor = if (selected) scheme.onPrimary else scheme.onSurface

    Box(
        modifier = modifier
            .shadow(
                elevation = if (selected) 8.dp else 4.dp,
                shape = shape,
                ambientColor = if (selected) scheme.primary.copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.22f),
                spotColor = if (selected) scheme.primary.copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.22f)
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
                }
                .border(1.dp, rimBrush, shape)
        )
        CompositionLocalProvider(LocalContentColor provides textColor) {
            content()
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
                val request = remember(context, url, supportsNativeBlur) {
                    ImageRequest.Builder(context)
                        .data(url)
                        .diskCacheKey(url)
                        .memoryCacheKey("${url}_backdrop_${if (supportsNativeBlur) "gpu" else "sw"}")
                        .precision(Precision.INEXACT)
                        .scale(Scale.FILL)
                        .size(if (supportsNativeBlur) 180 else 72)
                        .apply {
                            if (!supportsNativeBlur) {
                                allowHardware(false)
                                transformations(FastBoxBlurTransformation(radius = 8))
                            } else {
                                allowRgb565(true)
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
                                    radius = blurRadius,
                                    edgeTreatment = BlurredEdgeTreatment.Unbounded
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
