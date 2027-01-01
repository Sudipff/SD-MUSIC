package com.sdmusic.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.R
import com.sdmusic.app.data.update.AppNotificationCategory
import com.sdmusic.app.data.update.AppNotificationItem
import com.sdmusic.app.data.update.AppNotificationStore
import com.sdmusic.app.data.update.AppNotificationUiState
import com.sdmusic.app.ui.components.RouteSkeletonLoader
import com.sdmusic.app.ui.components.RouteSkeletonSpec
import com.sdmusic.app.ui.components.SkeletonRouteKey
import com.sdmusic.app.ui.motion.LocalSdDialogRequestDismiss
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.isSdDarkTheme

@Composable
fun NotificationScreen(
    notificationState: AppNotificationUiState,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onMarkAllRead: () -> Unit,
    onItemClick: (AppNotificationItem) -> Unit,
    onOpenItemAction: (AppNotificationItem) -> Unit
) {
    BackHandler(onBack = onBack)

    val isDark = isSdDarkTheme()
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val useNavRail = LocalUseNavigationRail.current
    val bgBrush = if (isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1A2A2D),
                Color(0xFF13181D),
                Color(0xFF0E1116)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFEAF3F7),
                MaterialTheme.colorScheme.background,
                MaterialTheme.colorScheme.background
            )
        )
    }

    var selectedDetailItem by remember { mutableStateOf<AppNotificationItem?>(null) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .testTag("notification_screen")
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val hPad = responsive.horizontalMargin
        val bottomPad = navBottomPad + if (useNavRail) {
            if (hasMiniPlayer) 88.dp else 20.dp
        } else if (hasMiniPlayer) {
            152.dp
        } else {
            92.dp
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .widthIn(max = responsive.contentMaxWidth)
                .align(Alignment.TopCenter)
        ) {
            // Header bar matching reference screenshot 2 ("< Notification")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = statusTopPad + 8.dp, start = 8.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("notification_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBackIos,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.profile_menu_notification),
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (notificationState.unreadCount > 0) {
                    IconButton(
                        onClick = onMarkAllRead,
                        modifier = Modifier.testTag("notification_mark_all_read_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = stringResource(R.string.notification_mark_all_read),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !notificationState.isRefreshing,
                    modifier = Modifier.testTag("notification_refresh_button")
                ) {
                    if (notificationState.isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.notification_refresh),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            when {
                notificationState.items.isEmpty() && notificationState.isRefreshing -> {
                    RouteSkeletonLoader(
                        route = SkeletonRouteKey.NOTIFICATIONS,
                        spec = RouteSkeletonSpec(
                            route = SkeletonRouteKey.NOTIFICATIONS,
                            hPad = hPad,
                            bottomPad = bottomPad,
                            itemCount = 6
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }

                notificationState.items.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = hPad + 16.dp, vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.testTag("notification_empty_state")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isDark) Color.White.copy(alpha = 0.08f)
                                        else Color.Black.copy(alpha = 0.06f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Notifications,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.notification_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = stringResource(R.string.notification_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedButton(
                                onClick = onRefresh,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("notification_empty_refresh_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.notification_check_updates),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                else -> {
                    val nowMs = System.currentTimeMillis()
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("notification_list"),
                        contentPadding = PaddingValues(
                            start = hPad,
                            end = hPad,
                            top = 10.dp,
                            bottom = bottomPad
                        ),
                        verticalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        items(
                            items = notificationState.items,
                            key = { it.id }
                        ) { item ->
                            NotificationFeedRow(
                                item = item,
                                nowMs = nowMs,
                                isDark = isDark,
                                onClick = {
                                    onItemClick(item)
                                    selectedDetailItem = item
                                }
                            )
                        }

                        item(key = "notification_retention_footer") {
                            Text(
                                text = stringResource(R.string.notification_retention_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .testTag("notification_retention_footer")
                            )
                        }
                    }
                }
            }
        }
    }

    selectedDetailItem?.let { item ->
        SdAnimatedAlertDialog(
            onDismissRequest = { selectedDetailItem = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = item.category.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = item.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (item.category == AppNotificationCategory.APP_RELEASE) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.notification_release_github_star_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            dismissButton = if (
                item.category == AppNotificationCategory.APP_RELEASE ||
                !item.actionUrl.isNullOrBlank() ||
                !item.versionName.isNullOrBlank()
            ) {
                {
                    TextButton(
                        onClick = {
                            selectedDetailItem = null
                            onOpenItemAction(item)
                        }
                    ) {
                        Text(stringResource(R.string.notification_view_details))
                    }
                }
            } else {
                null
            },
            confirmButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(onClick = { requestDismiss?.invoke() ?: run { selectedDetailItem = null } }) {
                    Text(stringResource(R.string.notification_close))
                }
            }
        )
    }
}

@Composable
private fun NotificationFeedRow(
    item: AppNotificationItem,
    nowMs: Long,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val iconVector = when (item.category) {
        AppNotificationCategory.APP_RELEASE -> Icons.Rounded.RssFeed
        AppNotificationCategory.FEATURE_UPDATE -> Icons.Rounded.AutoAwesome
        AppNotificationCategory.IMPORTANT_ALERT -> Icons.Rounded.NotificationsActive
    }
    val badgeBg = if (isDark) {
        when (item.category) {
            AppNotificationCategory.APP_RELEASE -> Color(0xFF2B3136)
            AppNotificationCategory.FEATURE_UPDATE -> Color(0xFF1F3142)
            AppNotificationCategory.IMPORTANT_ALERT -> Color(0xFF3A2922)
        }
    } else {
        when (item.category) {
            AppNotificationCategory.APP_RELEASE -> Color(0xFFE2E8F0)
            AppNotificationCategory.FEATURE_UPDATE -> Color(0xFFDBEAFE)
            AppNotificationCategory.IMPORTANT_ALERT -> Color(0xFFFEE2E2)
        }
    }
    val iconTint = when (item.category) {
        AppNotificationCategory.APP_RELEASE -> if (isDark) Color.White else Color(0xFF0F172A)
        AppNotificationCategory.FEATURE_UPDATE -> if (isDark) Color(0xFF8FD3FE) else Color(0xFF1D4ED8)
        AppNotificationCategory.IMPORTANT_ALERT -> if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    }
    val titleColor = if (isDark) Color.White else Color(0xFF0F172A)
    val metaColor = if (isDark) Color(0xFFCDD5DF) else Color(0xFF334155)
    val bodyColor = if (isDark) Color(0xFF9CA7B4) else Color(0xFF475569)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag("notification_item_${item.id}"),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier.size(52.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = iconVector,
                    contentDescription = item.category.label,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp)
                )
            }
            if (!item.isRead) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.category.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = metaColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = AppNotificationStore.formatRelativeTime(item.timestampMs, nowMs),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                    color = metaColor,
                    maxLines = 1
                )
            }

            Text(
                text = item.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 20.sp,
                    lineHeight = 26.sp
                ),
                fontWeight = FontWeight.ExtraBold,
                color = titleColor,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = item.message,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                ),
                color = bodyColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
