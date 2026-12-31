package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.R
import com.example.ui.viewmodel.AppUpdateState
import com.example.update.AppUpdateError
import com.example.update.AppUpdateErrorKind
import com.example.update.AppUpdateManager
import com.example.update.GitHubRelease

@Composable
fun AppUpdateDialog(
    state: AppUpdateState,
    onStartDownload: (GitHubRelease) -> Unit,
    onCancelDownload: () -> Unit,
    onDismiss: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onInstallNow: (AppUpdateState.ReadyToInstall) -> Unit
) {
    val cleanCurrent = AppUpdateManager.normalizeVersion(BuildConfig.VERSION_NAME)
        .ifBlank { BuildConfig.VERSION_NAME }

    when (state) {
        is AppUpdateState.Available -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.NewReleases,
                        contentDescription = stringResource(R.string.update_available_title),
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = {
                    Text(
                        text = stringResource(R.string.update_available_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.update_version_transition,
                                        cleanCurrent,
                                        state.release.displayVersion
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            if (state.release.apkSizeBytes > 0L) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = AppUpdateManager.formatBytes(state.release.apkSizeBytes),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = stringResource(R.string.update_release_notes_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            if (state.release.releaseNotes.isNotBlank()) {
                                MarkdownText(
                                    markdown = state.release.releaseNotes,
                                    selectable = false,
                                    textColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.update_no_release_notes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { onStartDownload(state.release) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("update_download_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.update_download_cta))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("update_cancel_button")
                    ) {
                        Text(stringResource(R.string.cancel_action))
                    }
                }
            )
        }

        is AppUpdateState.Downloading -> {
            val percent = state.progress?.let { (it * 100f).toInt().coerceIn(0, 100) }
            val sizeLabel = if (state.totalBytes > 0L) {
                stringResource(
                    R.string.update_download_size_progress,
                    AppUpdateManager.formatBytes(state.bytesDownloaded),
                    AppUpdateManager.formatBytes(state.totalBytes)
                )
            } else {
                AppUpdateManager.formatBytes(state.bytesDownloaded)
            }
            AlertDialog(
                onDismissRequest = {},
                properties = DialogProperties(
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false
                ),
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = stringResource(R.string.update_downloading_title),
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = {
                    Text(
                        text = stringResource(R.string.update_downloading_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.update_version_badge, state.release.displayVersion),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (percent != null) "$percent%" else "",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        SmoothThinProgressLine(
                            progress = state.progress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("update_progress_bar")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = sizeLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = stringResource(R.string.update_downloading_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(
                        onClick = onCancelDownload,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("update_download_cancel_button")
                    ) {
                        Text(stringResource(R.string.cancel_action))
                    }
                }
            )
        }

        is AppUpdateState.ReadyToInstall -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.InstallMobile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = {
                    Text(
                        text = if (state.needsPermission) {
                            stringResource(R.string.update_permission_dialog_title)
                        } else {
                            stringResource(R.string.update_ready_title)
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = if (state.needsPermission) {
                            stringResource(R.string.update_install_permission_hint)
                        } else {
                            "v${state.release.displayVersion} • ${AppUpdateManager.formatBytes(state.apkFile.length())}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    if (state.needsPermission) {
                        Button(
                            onClick = onOpenPermissionSettings,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("update_open_settings_button")
                        ) {
                            Text(stringResource(R.string.update_allow_install_cta))
                        }
                    } else {
                        Button(
                            onClick = { onInstallNow(state) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("update_install_now_button")
                        ) {
                            Text(stringResource(R.string.update_install_now_cta))
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("update_close_button")
                    ) {
                        Text(stringResource(R.string.cancel_action))
                    }
                }
            )
        }

        is AppUpdateState.Error -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = stringResource(R.string.update_error_title),
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                title = {
                    Text(
                        text = stringResource(R.string.update_error_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = localizedUpdateError(state.error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    val retryRelease = state.retryRelease
                    if (retryRelease != null) {
                        Button(
                            onClick = { onStartDownload(retryRelease) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("update_retry_button")
                        ) {
                            Text(stringResource(R.string.update_retry_cta))
                        }
                    } else {
                        Button(
                            onClick = onDismiss,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("update_error_close_button")
                        ) {
                            Text(stringResource(R.string.update_close_cta))
                        }
                    }
                },
                dismissButton = {
                    if (state.retryRelease != null) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("update_error_dismiss_button")
                        ) {
                            Text(stringResource(R.string.update_close_cta))
                        }
                    }
                }
            )
        }

        else -> Unit
    }
}

@Composable
fun SmoothThinProgressLine(
    progress: Float?,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val trackColor = activeColor.copy(alpha = 0.14f)
    if (progress == null) {
        LinearProgressIndicator(
            modifier = modifier
                .height(4.dp)
                .clip(CircleShape),
            color = activeColor,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round
        )
    } else {
        val animatedProgress by animateFloatAsState(
            targetValue = progress.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            label = "smooth_update_progress"
        )
        Canvas(
            modifier = modifier
                .height(4.dp)
                .clip(CircleShape)
        ) {
            val strokePx = size.height
            val centerY = size.height / 2f
            val radius = strokePx / 2f
            val startX = radius
            val endX = (size.width - radius).coerceAtLeast(startX)
            val usableWidth = (endX - startX).coerceAtLeast(0f)

            drawLine(
                color = trackColor,
                start = Offset(startX, centerY),
                end = Offset(endX, centerY),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
            if (animatedProgress > 0f) {
                val fillSpan = usableWidth * animatedProgress
                if (layoutDirection == LayoutDirection.Rtl) {
                    drawLine(
                        color = activeColor,
                        start = Offset(endX, centerY),
                        end = Offset(endX - fillSpan, centerY),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )
                } else {
                    drawLine(
                        color = activeColor,
                        start = Offset(startX, centerY),
                        end = Offset(startX + fillSpan, centerY),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun localizedUpdateError(error: AppUpdateError): String {
    return when (error.kind) {
        AppUpdateErrorKind.NO_RELEASE -> stringResource(R.string.update_error_no_release)
        AppUpdateErrorKind.RATE_LIMITED -> stringResource(R.string.update_error_rate_limited)
        AppUpdateErrorKind.NO_APK_ASSET -> stringResource(R.string.update_error_no_apk)
        AppUpdateErrorKind.INVALID_URL -> stringResource(R.string.update_error_invalid_url)
        AppUpdateErrorKind.INVALID_APK -> stringResource(R.string.update_error_invalid_apk)
        AppUpdateErrorKind.DOWNLOAD_FAILED -> stringResource(R.string.update_error_download_failed)
        AppUpdateErrorKind.NETWORK -> {
            if (!error.detail.isNullOrBlank()) {
                stringResource(R.string.update_error_network_detail, error.detail)
            } else {
                stringResource(R.string.update_error_network)
            }
        }
    }
}
