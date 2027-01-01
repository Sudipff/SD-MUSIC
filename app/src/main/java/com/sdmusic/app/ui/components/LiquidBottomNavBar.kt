package com.sdmusic.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.path
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.sdmusic.app.R
import com.sdmusic.app.ui.motion.pressScale
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LocalLiquidGlassOpacity
import com.sdmusic.app.ui.theme.isSdDarkTheme

enum class BottomNavTab { HOME, MIX, ANALYTICS, LIBRARY, SEARCH }

private val LIQUID_SKY_ACCENT = Color(0xFF9EE0FF)
private val LIQUID_SKY_ACCENT_LIGHT = Color(0xFF0369A1)

/**
 * Custom sparkle + rising line-chart icon matching the Analytics tab silhouette in the reference screenshot.
 */
private val AnalyticsSparkleIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "AnalyticsSparkle",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Rising trend zigzag line
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4f, 18.5f)
            lineTo(9.2f, 13.0f)
            lineTo(13.2f, 16.0f)
            lineTo(19.5f, 9.2f)
        }
        // Main top sparkle star
        path(fill = SolidColor(Color.Black)) {
            moveTo(11.0f, 3.0f)
            lineTo(11.85f, 5.65f)
            lineTo(14.5f, 6.5f)
            lineTo(11.85f, 7.35f)
            lineTo(11.0f, 10.0f)
            lineTo(10.15f, 7.35f)
            lineTo(7.5f, 6.5f)
            lineTo(10.15f, 5.65f)
            close()
        }
        // Secondary small sparkle
        path(fill = SolidColor(Color.Black)) {
            moveTo(16.2f, 3.2f)
            lineTo(16.7f, 4.7f)
            lineTo(18.2f, 5.2f)
            lineTo(16.7f, 5.7f)
            lineTo(16.2f, 7.2f)
            lineTo(15.7f, 5.7f)
            lineTo(14.2f, 5.2f)
            lineTo(15.7f, 4.7f)
            close()
        }
        // Tiny left sparkle dot
        path(fill = SolidColor(Color.Black)) {
            moveTo(6.0f, 9.2f)
            lineTo(6.4f, 10.4f)
            lineTo(7.6f, 10.8f)
            lineTo(6.4f, 11.2f)
            lineTo(6.0f, 12.4f)
            lineTo(5.6f, 11.2f)
            lineTo(4.4f, 10.8f)
            lineTo(5.6f, 10.4f)
            close()
        }
    }.build()
}

/**
 * Floating Liquid Glass Bottom Navigation Bar (`Home` | `Mix` | `Analytics` | `Library`)
 * paired with a separate floating circular Liquid Glass `Search` button on the right,
 * featuring a spring-driven sliding liquid glass active indicator pill.
 */
@Composable
fun LiquidBottomNavBar(
    activeTab: BottomNavTab,
    onSelectHome: () -> Unit,
    onSelectMix: () -> Unit,
    onSelectLibrary: () -> Unit,
    onSelectSearch: () -> Unit,
    onSelectAnalytics: () -> Unit = {},
    backdropBlurState: BackdropBlurState? = null,
    navPillHideProgress: Float = 0f,
    keepSearchOnScrollDock: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isDark = isSdDarkTheme()
    val rawOpacity = LocalLiquidGlassOpacity.current
    val glassOpacity = if (rawOpacity.isFinite()) rawOpacity.coerceIn(0f, 1f) else 0.14f
    val scrimFactor = (1f - (glassOpacity / 0.85f)).coerceIn(0.30f, 1f)
    val legibilityBackdropBrush = remember(isDark, scrimFactor) {
        if (isDark) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to Color(0xFF070A12).copy(alpha = (0.48f * scrimFactor).coerceIn(0.18f, 0.52f)),
                    0.50f to Color(0xFF080C17).copy(alpha = (0.60f * scrimFactor).coerceIn(0.24f, 0.62f)),
                    1.00f to Color(0xFF050810).copy(alpha = (0.52f * scrimFactor).coerceIn(0.20f, 0.56f))
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to Color(0xFFF8FAFC).copy(alpha = (0.52f * scrimFactor).coerceIn(0.20f, 0.56f)),
                    0.50f to Color(0xFFF8FAFC).copy(alpha = (0.64f * scrimFactor).coerceIn(0.26f, 0.66f)),
                    1.00f to Color(0xFFF1F5F9).copy(alpha = (0.56f * scrimFactor).coerceIn(0.22f, 0.60f))
                )
            )
        }
    }
    val accent = if (isDark) LIQUID_SKY_ACCENT else LIQUID_SKY_ACCENT_LIGHT
    val inactiveColor = if (isDark) Color.White.copy(alpha = 0.96f) else Color(0xFF0F172A)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val pillHideDistancePx = with(density) { 96.dp.toPx() }

    var lastMainTabIndex by remember { mutableIntStateOf(0) }
    val activeMainTabIndex = when (activeTab) {
        BottomNavTab.HOME -> 0
        BottomNavTab.MIX -> 1
        BottomNavTab.ANALYTICS -> 2
        BottomNavTab.LIBRARY -> 3
        BottomNavTab.SEARCH -> -1
    }
    if (activeMainTabIndex >= 0) {
        lastMainTabIndex = activeMainTabIndex
    }

    val indicatorFraction by animateFloatAsState(
        targetValue = lastMainTabIndex.toFloat(),
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = 420f
        ),
        label = "nav_pill_slide"
    )
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (activeMainTabIndex >= 0) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "nav_pill_alpha"
    )
    val indicatorScale by animateFloatAsState(
        targetValue = if (activeMainTabIndex >= 0) 1f else 0.88f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "nav_pill_scale"
    )

    BoxWithConstraints(
        modifier = modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val isNarrow = maxWidth < 360.dp
        val barHeight = if (isNarrow) 58.dp else 64.dp
        val searchButtonSize = if (isNarrow) 52.dp else 56.dp
        val barHPad = if (isNarrow) 10.dp else 14.dp
        val barGap = if (isNarrow) 8.dp else 10.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = barHPad)
            .padding(top = 6.dp, bottom = 8.dp)
            .height(barHeight),
        contentAlignment = Alignment.CenterStart
    ) {
        val hideFactor = navPillHideProgress.coerceIn(0f, 1f)
        val hideAlpha = (1f - hideFactor * 1.45f).coerceIn(0f, 1f)
        val hideScale = 1f - (0.06f * hideFactor)
        val hideTranslationY = hideFactor * pillHideDistancePx
        val expandedInteractive = hideFactor < 0.5f

        val searchHideFactor = if (keepSearchOnScrollDock) 0f else hideFactor
        val searchHideAlpha = (1f - searchHideFactor * 1.45f).coerceIn(0f, 1f)
        val searchHideScale = 1f - (0.06f * searchHideFactor)
        val searchHideTranslationY = searchHideFactor * pillHideDistancePx
        val searchInteractive = searchHideFactor < 0.5f

        if (hideFactor < 0.98f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .padding(end = searchButtonSize + barGap)
                    .height(barHeight)
                    .offset { IntOffset(0, hideTranslationY.roundToInt()) }
                    .graphicsLayer {
                        alpha = hideAlpha
                        scaleX = hideScale
                        scaleY = hideScale
                    }
            ) {
                // Main Liquid Glass capsule pill matching MiniPlayerBar frosted transparency
                GlossyGlassSurface(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("liquid_bottom_nav_pill"),
                    shape = CircleShape,
                    shadowElevation = 14.dp,
                    frostedAlpha = if (isDark) 0.24f else 0.34f,
                    specularStrength = if (isDark) 1.08f else 1.28f,
                    backdropBlurState = backdropBlurState,
                    blurRadius = 22.dp
                ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                val tabGap = if (isNarrow) 1.dp else 2.dp
                val tabWidth = ((maxWidth - (tabGap * 3)) / 4f).coerceAtLeast(0.dp)
                val stepPx = with(density) { (tabWidth + tabGap).toPx() }

                // Smoothly gliding active tab optical glass lens pill (matches screenshot Home bubble)
                if (indicatorAlpha > 0.01f) {
                    val activePillFill = remember(isDark) {
                        if (isDark) {
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to Color.White.copy(alpha = 0.22f),
                                    0.28f to Color.Black.copy(alpha = 0.16f),
                                    0.72f to Color.Black.copy(alpha = 0.24f),
                                    1.00f to Color.White.copy(alpha = 0.14f)
                                )
                            )
                        } else {
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to Color.White.copy(alpha = 0.86f),
                                    0.48f to Color.White.copy(alpha = 0.58f),
                                    1.00f to Color.White.copy(alpha = 0.72f)
                                )
                            )
                        }
                    }
                    val activePillRim = remember(isDark) {
                        if (isDark) {
                            androidx.compose.ui.graphics.Brush.linearGradient(
                                colorStops = arrayOf(
                                    0.00f to Color.White.copy(alpha = 0.92f),
                                    0.28f to Color.White.copy(alpha = 0.38f),
                                    0.62f to Color.White.copy(alpha = 0.24f),
                                    1.00f to Color.White.copy(alpha = 0.72f)
                                )
                            )
                        } else {
                            androidx.compose.ui.graphics.Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.98f),
                                    Color.White.copy(alpha = 0.56f),
                                    Color.Black.copy(alpha = 0.10f)
                                )
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(tabWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                translationX = indicatorFraction * stepPx
                                alpha = indicatorAlpha
                                scaleX = indicatorScale
                                scaleY = indicatorScale
                            }
                            .clip(CircleShape)
                            .background(activePillFill)
                            .drawBehind {
                                val r = size.width * 0.52f
                                if (r > 1f) {
                                    drawCircle(
                                        brush = androidx.compose.ui.graphics.Brush.radialGradient(
                                            colors = listOf(
                                                Color.White.copy(alpha = if (isDark) 0.24f else 0.46f),
                                                Color.Transparent
                                            ),
                                            center = androidx.compose.ui.geometry.Offset(size.width * 0.34f, size.height * 0.14f),
                                            radius = r
                                        ),
                                        radius = r,
                                        center = androidx.compose.ui.geometry.Offset(size.width * 0.34f, size.height * 0.14f)
                                    )
                                }
                                val inset = 1.2.dp.toPx()
                                drawLine(
                                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                                        listOf(
                                            Color.Transparent,
                                            Color.White.copy(alpha = if (isDark) 0.72f else 0.94f),
                                            Color.Transparent
                                        )
                                    ),
                                    start = androidx.compose.ui.geometry.Offset(size.width * 0.18f, inset),
                                    end = androidx.compose.ui.geometry.Offset(size.width * 0.82f, inset),
                                    strokeWidth = 1.1.dp.toPx()
                                )
                                drawLine(
                                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                                        listOf(
                                            Color.Transparent,
                                            Color.White.copy(alpha = if (isDark) 0.30f else 0.52f),
                                            Color.Transparent
                                        )
                                    ),
                                    start = androidx.compose.ui.geometry.Offset(size.width * 0.24f, size.height - inset),
                                    end = androidx.compose.ui.geometry.Offset(size.width * 0.76f, size.height - inset),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }
                            .border(
                                width = 1.35.dp,
                                brush = activePillRim,
                                shape = CircleShape
                            )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tabGap)
                ) {
                    LiquidNavTabItem(
                        label = "Home",
                        icon = if (activeTab == BottomNavTab.HOME) Icons.Rounded.Home else Icons.Outlined.Home,
                        selected = activeTab == BottomNavTab.HOME,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        compact = isNarrow,
                        enabled = expandedInteractive,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectHome()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bottom_nav_home")
                    )
                    LiquidNavTabItem(
                        label = "Mix",
                        icon = Icons.Rounded.Sensors,
                        selected = activeTab == BottomNavTab.MIX,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        compact = isNarrow,
                        enabled = expandedInteractive,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectMix()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bottom_nav_mix")
                    )
                    LiquidNavTabItem(
                        label = "Analytics",
                        icon = AnalyticsSparkleIcon,
                        selected = activeTab == BottomNavTab.ANALYTICS,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        compact = isNarrow,
                        enabled = expandedInteractive,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectAnalytics()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bottom_nav_analytics")
                    )
                    LiquidNavTabItem(
                        label = "Library",
                        icon = if (activeTab == BottomNavTab.LIBRARY) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic,
                        selected = activeTab == BottomNavTab.LIBRARY,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        compact = isNarrow,
                        enabled = expandedInteractive,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectLibrary()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bottom_nav_library")
                    )
                }
                }
                }
            }
        }

        // Separate floating circular Liquid Glass Search button (stays pinned on right during Home scroll-dock)
        if (keepSearchOnScrollDock || searchHideFactor < 0.98f) {
            val searchSelected = activeTab == BottomNavTab.SEARCH
            val searchInteraction = remember { MutableInteractionSource() }
            val searchBg by animateColorAsState(
                targetValue = if (searchSelected) accent.copy(alpha = if (isDark) 0.24f else 0.18f)
                else Color.Transparent,
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                label = "nav_search_bg"
            )
            val searchTint by animateColorAsState(
                targetValue = if (searchSelected) accent else inactiveColor,
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                label = "nav_search_tint"
            )
            val searchIconScale by animateFloatAsState(
                targetValue = if (searchSelected) 1.09f else 1.0f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
                label = "nav_search_scale"
            )

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(searchButtonSize)
                    .offset { IntOffset(0, searchHideTranslationY.roundToInt()) }
                    .graphicsLayer {
                        alpha = searchHideAlpha
                        scaleX = searchHideScale
                        scaleY = searchHideScale
                    }
            ) {
                GlossyGlassSurface(
                    modifier = Modifier
                        .fillMaxSize()
                        .pressScale(searchInteraction, pressedScale = 0.90f)
                        .testTag("bottom_nav_search_circle"),
                    shape = CircleShape,
                    shadowElevation = 14.dp,
                    frostedAlpha = if (isDark) 0.24f else 0.34f,
                    specularStrength = if (isDark) 1.08f else 1.28f,
                    backdropBlurState = backdropBlurState,
                    blurRadius = 22.dp
                ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(searchBg)
                        .clickable(
                            enabled = searchInteractive,
                            interactionSource = searchInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectSearch()
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val searchIconSize = if (isNarrow) 20.dp else 22.dp
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = if (isDark) Color.Black.copy(alpha = 0.76f) else Color.White.copy(alpha = 0.78f),
                            modifier = Modifier
                                .offset(y = 0.8.dp)
                                .size(searchIconSize)
                                .graphicsLayer {
                                    scaleX = searchIconScale * 1.04f
                                    scaleY = searchIconScale * 1.04f
                                }
                        )
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = searchTint,
                            modifier = Modifier
                                .size(searchIconSize)
                                .graphicsLayer {
                                    scaleX = searchIconScale
                                    scaleY = searchIconScale
                                }
                        )
                    }
                }
                }
            }
        }

        // Docked left circular Liquid Glass Home icon (shown on non-Home screens when nav & Search hide on scroll)
        if (!keepSearchOnScrollDock && hideFactor > 0.02f) {
            val dockedHomeReveal = ((hideFactor - 0.15f) / 0.55f).coerceIn(0f, 1f)
            val dockedHomeInteraction = remember { MutableInteractionSource() }
            val homeIconSize = if (isNarrow) 22.dp else 24.dp

            GlossyGlassSurface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(searchButtonSize)
                    .graphicsLayer {
                        alpha = dockedHomeReveal
                        val s = 0.84f + (0.16f * dockedHomeReveal)
                        scaleX = s
                        scaleY = s
                    }
                    .pressScale(dockedHomeInteraction, pressedScale = 0.90f)
                    .testTag("bottom_nav_docked_home_circle"),
                shape = CircleShape,
                shadowElevation = 14.dp,
                frostedAlpha = if (isDark) 0.24f else 0.34f,
                specularStrength = if (isDark) 1.08f else 1.28f,
                backdropBlurState = backdropBlurState,
                blurRadius = 22.dp
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Transparent)
                        .clickable(
                            enabled = hideFactor >= 0.35f,
                            interactionSource = dockedHomeInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectHome()
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Home,
                            contentDescription = null,
                            tint = if (isDark) Color.Black.copy(alpha = 0.76f) else Color.White.copy(alpha = 0.78f),
                            modifier = Modifier
                                .offset(y = 0.8.dp)
                                .size(homeIconSize)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Home,
                            contentDescription = "Home",
                            tint = inactiveColor,
                            modifier = Modifier.size(homeIconSize)
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun LiquidNavTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    inactiveColor: Color,
    compact: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSdDarkTheme()
    val interaction = remember { MutableInteractionSource() }
    val contentColor by animateColorAsState(
        targetValue = if (selected) accent else inactiveColor,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "nav_tab_color"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.09f else 1.0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "nav_tab_icon_scale"
    )
    val labelShadow = remember(isDark) {
        Shadow(
            color = if (isDark) Color.Black.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.84f),
            offset = Offset(0f, 1f),
            blurRadius = 5.5f
        )
    }
    val iconSize = if (compact) 21.dp else 23.dp

    Column(
        modifier = modifier
            .fillMaxHeight()
            .pressScale(interaction, pressedScale = 0.94f)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(horizontal = if (compact) 2.dp else 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isDark) Color.Black.copy(alpha = 0.76f) else Color.White.copy(alpha = 0.78f),
                modifier = Modifier
                    .offset(y = 0.8.dp)
                    .size(iconSize)
                    .graphicsLayer {
                        scaleX = iconScale * 1.04f
                        scaleY = iconScale * 1.04f
                    }
            )
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 10.5.sp else 11.5.sp,
                lineHeight = 14.sp,
                shadow = labelShadow
            ),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Adaptive vertical Left Navigation Rail used on landscape phones, foldables, and tablets.
 * Displays the app logo at top followed by Home, Mix, Library, and Search destinations
 * inside a safe-inset-aware, vertically scrollable sidebar so short screens never clip tabs.
 */
@Composable
fun LiquidNavigationRail(
    activeTab: BottomNavTab,
    onSelectHome: () -> Unit,
    onSelectMix: () -> Unit,
    onSelectLibrary: () -> Unit,
    onSelectSearch: () -> Unit,
    onSelectAnalytics: () -> Unit = {},
    backdropBlurState: BackdropBlurState? = null,
    modifier: Modifier = Modifier
) {
    val isDark = isSdDarkTheme()
    val accent = if (isDark) LIQUID_SKY_ACCENT else LIQUID_SKY_ACCENT_LIGHT
    val inactiveColor = if (isDark) Color.White.copy(alpha = 0.84f) else Color(0xFF1E293B)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFCBD5E1).copy(alpha = 0.7f)

    val railBg = if (isDark) Color(0xFF0A0F14) else Color(0xFFF1F5F9)
    val haptic = LocalHapticFeedback.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .background(railBg)
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Start + WindowInsetsSides.Top + WindowInsetsSides.Bottom
                )
            )
            .testTag("liquid_navigation_rail")
    ) {
        val isShort = maxHeight < 460.dp
        val railWidth = if (isShort) 78.dp else 88.dp
        val logoSize = if (isShort) 42.dp else 48.dp
        val itemGap = if (isShort) 4.dp else 10.dp

        Row(modifier = Modifier.fillMaxHeight()) {
            Column(
                modifier = Modifier
                    .width(railWidth)
                    .fillMaxHeight()
                    .padding(horizontal = 6.dp, vertical = if (isShort) 8.dp else 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(logoSize)
                        .clip(CircleShape)
                        .background(if (isDark) Color(0xFF141B24) else Color.White)
                        .border(
                            width = 1.dp,
                            color = if (isDark) Color.White.copy(alpha = 0.20f) else Color(0xFFCBD5E1),
                            shape = CircleShape
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectHome()
                        }
                        .testTag("nav_rail_logo"),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_art),
                        contentDescription = "SD MUSIC",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                }

                Spacer(Modifier.height(if (isShort) 8.dp else 16.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(itemGap, Alignment.CenterVertically)
                ) {
                    LiquidNavRailItem(
                        label = "Home",
                        icon = if (activeTab == BottomNavTab.HOME) Icons.Rounded.Home else Icons.Outlined.Home,
                        selected = activeTab == BottomNavTab.HOME,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        isDark = isDark,
                        compact = isShort,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectHome()
                        },
                        modifier = Modifier.testTag("nav_rail_home")
                    )
                    LiquidNavRailItem(
                        label = "Mix",
                        icon = Icons.Rounded.Sensors,
                        selected = activeTab == BottomNavTab.MIX,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        isDark = isDark,
                        compact = isShort,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectMix()
                        },
                        modifier = Modifier.testTag("nav_rail_mix")
                    )
                    LiquidNavRailItem(
                        label = "Analytics",
                        icon = AnalyticsSparkleIcon,
                        selected = activeTab == BottomNavTab.ANALYTICS,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        isDark = isDark,
                        compact = isShort,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectAnalytics()
                        },
                        modifier = Modifier.testTag("nav_rail_analytics")
                    )
                    LiquidNavRailItem(
                        label = "Library",
                        icon = if (activeTab == BottomNavTab.LIBRARY) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic,
                        selected = activeTab == BottomNavTab.LIBRARY,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        isDark = isDark,
                        compact = isShort,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectLibrary()
                        },
                        modifier = Modifier.testTag("nav_rail_library")
                    )
                    LiquidNavRailItem(
                        label = "Search",
                        icon = Icons.Rounded.Search,
                        selected = activeTab == BottomNavTab.SEARCH,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        isDark = isDark,
                        compact = isShort,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectSearch()
                        },
                        modifier = Modifier.testTag("nav_rail_search")
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(0.8.dp)
                    .fillMaxHeight()
                    .background(dividerColor)
            )
        }
    }
}

@Composable
private fun LiquidNavRailItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    inactiveColor: Color,
    isDark: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pillBg by animateColorAsState(
        targetValue = when {
            selected && isDark -> accent.copy(alpha = 0.22f)
            selected -> accent.copy(alpha = 0.16f)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "rail_pill_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) accent else inactiveColor,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "rail_content_color"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.07f else 1.0f,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 460f),
        label = "rail_icon_scale"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .pressScale(interaction, pressedScale = 0.94f)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(vertical = if (compact) 4.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .width(if (compact) 52.dp else 56.dp)
                .height(if (compact) 28.dp else 32.dp)
                .clip(CircleShape)
                .background(pillBg)
                .then(
                    if (selected) {
                        Modifier.border(
                            width = 0.8.dp,
                            color = accent.copy(alpha = if (isDark) 0.35f else 0.45f),
                            shape = CircleShape
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier
                    .size(if (compact) 20.dp else 22.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
        }
        Spacer(Modifier.height(if (compact) 2.dp else 3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = if (compact) 10.5.sp else 11.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
