package com.sdmusic.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.sdmusic.app.R
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.data.update.AppUpdateUiState
import com.sdmusic.app.data.update.AppVersionManifest
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppUpdatePromptHost(
    updateState: AppUpdateUiState,
    onStartUpdate: (AppVersionManifest) -> Unit,
    onDismissUpdate: () -> Unit,
    onMoveToBackground: () -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onInstallReadyApk: () -> Unit = {},
    onDismissReadyToInstall: () -> Unit = {},
    onRestartApp: () -> Unit,
    onDismissRestart: () -> Unit
) {
    val available = updateState.status as? AppUpdateStatus.Available
    if (updateState.showUpdateDialog && available != null) {
        val manifest = available.manifest
        SdAnimatedAlertDialog(
            onDismissRequest = {
                if (!manifest.mandatory) onDismissUpdate()
            },
            properties = DialogProperties(
                dismissOnBackPress = !manifest.mandatory,
                dismissOnClickOutside = !manifest.mandatory
            ),
            modifier = Modifier.testTag("update_available_dialog"),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = stringResource(R.string.update_available_title),
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.update_available_title),
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                        ) {
                            Text(
                                text = "v${updateState.currentVersionName}  ->  v${manifest.versionName}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        manifest.apkSizeBytes?.takeIf { it > 0L }?.let { bytes ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                            ) {
                                Text(
                                    text = formatUpdateBytes(bytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.update_available_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (manifest.releaseNotes.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "WHAT'S NEW",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = manifest.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onStartUpdate(manifest) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("update_now_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.update_now_action),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = if (!manifest.mandatory) {
                {
                    TextButton(
                        onClick = onDismissUpdate,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("update_later_button")
                    ) {
                        Text(text = stringResource(R.string.update_later_action))
                    }
                }
            } else {
                null
            }
        )
    }

    val downloading = updateState.status as? AppUpdateStatus.Downloading
    if (updateState.showDownloadDialog && downloading != null) {
        val manifest = downloading.manifest
        val hasKnownTotal = downloading.totalBytes > 0L
        SdAnimatedAlertDialog(
            onDismissRequest = onMoveToBackground,
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false
            ),
            modifier = Modifier.testTag("update_downloading_dialog"),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.CloudDownload,
                    contentDescription = stringResource(R.string.update_downloading_title),
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.update_downloading_title),
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    ) {
                        Text(
                            text = "SD MUSIC v${manifest.versionName}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    if (hasKnownTotal) {
                        LinearProgressIndicator(
                            progress = { (downloading.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("update_download_progress_bar")
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("update_download_progress_bar")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val sizeText = if (hasKnownTotal) {
                            "${formatUpdateBytes(downloading.bytesDownloaded)} / ${formatUpdateBytes(downloading.totalBytes)}"
                        } else {
                            formatUpdateBytes(downloading.bytesDownloaded)
                        }
                        Text(
                            text = sizeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        if (hasKnownTotal) {
                            Text(
                                text = "${downloading.progressPercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = onMoveToBackground,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("update_background_button")
                ) {
                    Text(
                        text = stringResource(R.string.update_background_action),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onCancelDownload,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("update_cancel_button")
                ) {
                    Text(text = stringResource(R.string.update_cancel_action))
                }
            }
        )
    }

    val readyToInstall = updateState.status as? AppUpdateStatus.ReadyToInstall
    if (updateState.showReadyToInstallDialog && readyToInstall != null) {
        val manifest = readyToInstall.manifest
        SdAnimatedAlertDialog(
            onDismissRequest = {
                if (!manifest.mandatory) onDismissReadyToInstall()
            },
            properties = DialogProperties(
                dismissOnBackPress = !manifest.mandatory,
                dismissOnClickOutside = !manifest.mandatory
            ),
            modifier = Modifier.testTag("update_ready_install_dialog"),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.InstallMobile,
                    contentDescription = stringResource(R.string.update_ready_install_title),
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.update_ready_install_title),
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = "Version ${manifest.versionName}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        if (readyToInstall.fileSizeBytes > 0L) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                            ) {
                                Text(
                                    text = formatUpdateBytes(readyToInstall.fileSizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.update_ready_install_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onInstallReadyApk,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("update_install_now_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.InstallMobile,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.update_install_action),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = if (!manifest.mandatory) {
                {
                    TextButton(
                        onClick = onDismissReadyToInstall,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("update_install_later_button")
                    ) {
                        Text(text = stringResource(R.string.update_later_action))
                    }
                }
            } else {
                null
            }
        )
    }

    val readyToRestart = updateState.status as? AppUpdateStatus.ReadyToRestart
    if (updateState.showRestartDialog && readyToRestart != null) {
        val manifest = readyToRestart.manifest
        SdAnimatedAlertDialog(
            onDismissRequest = {
                if (!manifest.mandatory) onDismissRestart()
            },
            properties = DialogProperties(
                dismissOnBackPress = !manifest.mandatory,
                dismissOnClickOutside = !manifest.mandatory
            ),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = stringResource(R.string.update_restart_title),
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.update_restart_title),
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = "Version ${manifest.versionName}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.update_restart_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onRestartApp,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("restart_app_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.update_restart_action),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = if (!manifest.mandatory) {
                {
                    TextButton(
                        onClick = onDismissRestart,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("restart_later_button")
                    ) {
                        Text(text = stringResource(R.string.update_later_action))
                    }
                }
            } else {
                null
            }
        )
    }
}

/**
 * In-app Home notification banner displayed when a GitHub update APK finishes
 * downloading while the user is inside the app, or while downloading in the background.
 */
@Composable
fun HomeUpdateNotificationBanner(
    updateState: AppUpdateUiState,
    onInstallNow: () -> Unit,
    onOpenProgress: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val downloading = updateState.status as? AppUpdateStatus.Downloading
    val ready = updateState.status as? AppUpdateStatus.ReadyToInstall

    when {
        ready != null && updateState.showHomeInstallBanner -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                shadowElevation = 4.dp,
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onInstallNow)
                    .testTag("home_update_ready_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = stringResource(R.string.update_ready_install_title),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SD MUSIC v${ready.manifest.versionName} downloaded",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Download complete · Tap Install to update & restart",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onInstallNow,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("home_update_install_button")
                    ) {
                        Text(
                            text = "Install",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (!ready.manifest.mandatory) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("home_update_dismiss_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss update notification",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
        downloading != null && updateState.isDownloadingInBackground -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onOpenProgress)
                    .testTag("home_update_downloading_banner")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = stringResource(R.string.update_downloading_title),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Downloading SD MUSIC v${downloading.manifest.versionName}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (downloading.totalBytes > 0L) {
                            Text(
                                text = "${downloading.progressPercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (downloading.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { (downloading.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
fun UpdateRestartBanner(
    versionName: String,
    onRestartApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        shadowElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onRestartApp)
            .testTag("update_restart_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.RestartAlt,
                contentDescription = stringResource(R.string.update_restart_action),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Update v$versionName ready",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tap to restart SD MUSIC and apply the update",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Restart",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private fun formatUpdateBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        val kb = (bytes / 1024L).coerceAtLeast(1L)
        "$kb KB"
    }
}
