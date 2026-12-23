package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.FormatUtils
import com.example.ui.theme.JetBrainsMono
import com.example.ui.viewmodel.AppUpdateUiState
import kotlin.math.roundToInt

@Composable
fun AppUpdateDialog(
    state: AppUpdateUiState,
    onUpdateClick: () -> Unit,
    onInstallClick: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onOpenBrowser: () -> Unit,
    onDismiss: () -> Unit,
    onSkipVersion: () -> Unit
) {
    val customInfo = state.customUpdate ?: return
    if (!state.showDialog) return

    val versionTransition =
        "v${state.currentVersionName} (${state.currentVersionCode}) → v${customInfo.versionName} (${customInfo.versionCode})"
    val notes = customInfo.notes.trim()
    val hasDownloadedApk = state.downloadedFile != null && state.downloadedFile.exists()
    val hasDirectDownload = state.hasDirectDownload
    val browserUrl = state.browserUrl

    AlertDialog(
        onDismissRequest = { if (!state.isDownloading) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = "New Update v${customInfo.versionName}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = versionTransition,
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (notes.isNotBlank()) {
                    Text(
                        text = "What's new in this update:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Text(
                            text = notes.take(2000),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        )
                    }
                } else {
                    Text(
                        text = "Tap Update below to download and install the latest APK.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (state.isDownloading) {
                    val progress = state.downloadProgress
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Text(
                                text = "Downloading: ${(progress * 100).roundToInt()}% (${FormatUtils.formatBytes(state.downloadedBytes)} / ${FormatUtils.formatBytes(state.totalBytes)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Text(
                                text = "Downloading: ${FormatUtils.formatBytes(state.downloadedBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                state.dialogError?.let { err ->
                    MessageBanner(text = err, isError = true)
                }

                if (state.needsInstallPermission) {
                    OutlinedButton(
                        onClick = onOpenPermissionSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("update_permission_settings_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Open Permission Settings")
                    }
                }

                if (!state.isDownloading) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onSkipVersion,
                            modifier = Modifier.testTag("update_skip_version_button")
                        ) {
                            Text("Skip this version", style = MaterialTheme.typography.labelMedium)
                        }
                        if (browserUrl.isNotBlank()) {
                            TextButton(
                                onClick = onOpenBrowser,
                                modifier = Modifier.testTag("update_open_browser_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInBrowser,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Browser", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (hasDownloadedApk) onInstallClick() else onUpdateClick() },
                enabled = !state.isDownloading,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("update_confirm_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (state.isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Downloading…")
                } else if (hasDownloadedApk) {
                    Icon(
                        imageVector = Icons.Rounded.InstallMobile,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Install")
                } else if (!hasDirectDownload) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInBrowser,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Open Link")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Update")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isDownloading,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("update_later_button")
            ) {
                Text("Later")
            }
        }
    )
}
