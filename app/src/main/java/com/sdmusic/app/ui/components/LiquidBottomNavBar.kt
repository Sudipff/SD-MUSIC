package com.sdmusic.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.ui.motion.pressScale
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.isSdDarkTheme

enum class BottomNavTab { HOME, MIX, LIBRARY, SEARCH }

private val LIQUID_SKY_ACCENT = Color(0xFF8FD3FE)
private val LIQUID_SKY_ACCENT_LIGHT = Color(0xFF0284C7)

/**
 * Floating Liquid Glass Bottom Navigation Bar (`Home` | `Mix` | `Library`)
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
    backdropBlurState: BackdropBlurState? = null,
    navPillHideProgress: Float = 0f,
    modifier: Modifier = Modifier
) {
    val isDark = isSdDarkTheme()
    val accent = if (isDark) LIQUID_SKY_ACCENT else LIQUID_SKY_ACCENT_LIGHT
    val inactiveColor = if (isDark) Color.White.copy(alpha = 0.88f) else Color(0xFF1E293B)
    val density = LocalDensity.current
    val pillHideDistancePx = with(density) { 96.dp.toPx() }

    var lastMainTabIndex by remember { mutableIntStateOf(0) }
    val activeMainTabIndex = when (activeTab) {
        BottomNavTab.HOME -> 0
        BottomNavTab.MIX -> 1
        BottomNavTab.LIBRARY -> 2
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
            .widthIn(max = 720.dp)
            .fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val isNarrow = maxWidth < 360.dp
        val barHeight = if (isNarrow) 58.dp else 64.dp
        val barHPad = if (isNarrow) 8.dp else 12.dp
        val barGap = if (isNarrow) 8.dp else 12.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = barHPad)
            .padding(top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(barGap)
    ) {
        // Main 3-tab Liquid Glass capsule pill (hides smoothly on scroll down while Search stays anchored)
        GlossyGlassSurface(
            modifier = Modifier
                .weight(1f)
                .height(barHeight)
                .graphicsLayer {
                    if (navPillHideProgress > 0.001f) {
                        translationY = navPillHideProgress * pillHideDistancePx
                        alpha = (1f - navPillHideProgress * 1.45f).coerceIn(0f, 1f)
                        val s = 1f - (0.06f * navPillHideProgress)
                        scaleX = s
                        scaleY = s
                    }
                }
                .testTag("liquid_bottom_nav_pill"),
            shape = CircleShape,
            shadowElevation = 18.dp,
            frostedAlpha = if (isDark) 0.30f else 0.58f,
            specularStrength = 1.65f,
            backdropBlurState = backdropBlurState,
            blurRadius = 36.dp
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                val tabGap = 4.dp
                val tabWidth = ((maxWidth - (tabGap * 2)) / 3f).coerceAtLeast(0.dp)
                val stepPx = with(density) { (tabWidth + tabGap).toPx() }

                // Smoothly gliding active tab glass pill
                if (indicatorAlpha > 0.01f) {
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
                            .background(
                                if (isDark) Color.White.copy(alpha = 0.14f)
                                else Color.Black.copy(alpha = 0.085f)
                            )
                            .border(
                                width = 0.85.dp,
                                color = Color.White.copy(alpha = if (isDark) 0.24f else 0.60f),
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
                        onClick = onSelectHome,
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
                        onClick = onSelectMix,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bottom_nav_mix")
                    )
                    LiquidNavTabItem(
                        label = "Library",
                        icon = if (activeTab == BottomNavTab.LIBRARY) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic,
                        selected = activeTab == BottomNavTab.LIBRARY,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        onClick = onSelectLibrary,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bottom_nav_library")
                    )
                }
            }
        }

        // Separate floating circular Liquid Glass Search button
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

        GlossyGlassSurface(
            modifier = Modifier
                .size(barHeight)
                .pressScale(searchInteraction, pressedScale = 0.90f)
                .testTag("bottom_nav_search_circle"),
            shape = CircleShape,
            shadowElevation = 18.dp,
            frostedAlpha = if (isDark) 0.32f else 0.58f,
            specularStrength = 1.7f,
            backdropBlurState = backdropBlurState,
            blurRadius = 36.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(searchBg)
                    .clickable(
                        interactionSource = searchInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onSelectSearch
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search",
                    tint = searchTint,
                    modifier = Modifier
                        .size(if (isNarrow) 23.dp else 26.dp)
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

@Composable
private fun LiquidNavTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    inactiveColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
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

    Column(
        modifier = modifier
            .fillMaxHeight()
            .pressScale(interaction, pressedScale = 0.94f)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1
        )
    }
}
