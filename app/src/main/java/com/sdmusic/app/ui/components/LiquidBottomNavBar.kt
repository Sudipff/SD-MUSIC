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
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.R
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
            .widthIn(max = 640.dp)
            .fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val isNarrow = maxWidth < 360.dp
        val barHeight = if (isNarrow) 54.dp else 58.dp
        val searchButtonSize = if (isNarrow) 48.dp else 52.dp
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
            shadowElevation = 6.dp,
            frostedAlpha = if (isDark) 0.14f else 0.26f,
            specularStrength = 0.90f,
            backdropBlurState = backdropBlurState,
            blurRadius = 36.dp
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (isNarrow) 4.dp else 6.dp, vertical = 3.dp)
            ) {
                val tabGap = if (isNarrow) 2.dp else 4.dp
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
                                if (isDark) Color.White.copy(alpha = 0.10f)
                                else Color.Black.copy(alpha = 0.06f)
                            )
                            .border(
                                width = 0.85.dp,
                                color = Color.White.copy(alpha = if (isDark) 0.18f else 0.42f),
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
                        compact = isNarrow,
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
                        compact = isNarrow,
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
                .size(searchButtonSize)
                .pressScale(searchInteraction, pressedScale = 0.90f)
                .testTag("bottom_nav_search_circle"),
            shape = CircleShape,
            shadowElevation = 6.dp,
            frostedAlpha = if (isDark) 0.14f else 0.26f,
            specularStrength = 0.90f,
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
                        .size(if (isNarrow) 17.dp else 19.dp)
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
    compact: Boolean = false,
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
            )
            .padding(horizontal = if (compact) 2.dp else 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier
                .size(if (compact) 17.dp else 19.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 9.5.sp else 10.sp,
                lineHeight = 12.sp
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
    modifier: Modifier = Modifier
) {
    val isDark = isSdDarkTheme()
    val accent = if (isDark) LIQUID_SKY_ACCENT else LIQUID_SKY_ACCENT_LIGHT
    val inactiveColor = if (isDark) Color.White.copy(alpha = 0.84f) else Color(0xFF1E293B)
    val railBg = if (isDark) Color(0xFF0A0F14) else Color(0xFFF1F5F9)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFCBD5E1).copy(alpha = 0.7f)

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
                        .clickable(onClick = onSelectHome)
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
                        onClick = onSelectHome,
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
                        onClick = onSelectMix,
                        modifier = Modifier.testTag("nav_rail_mix")
                    )
                    LiquidNavRailItem(
                        label = "Library",
                        icon = if (activeTab == BottomNavTab.LIBRARY) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic,
                        selected = activeTab == BottomNavTab.LIBRARY,
                        accent = accent,
                        inactiveColor = inactiveColor,
                        isDark = isDark,
                        compact = isShort,
                        onClick = onSelectLibrary,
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
                        onClick = onSelectSearch,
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
