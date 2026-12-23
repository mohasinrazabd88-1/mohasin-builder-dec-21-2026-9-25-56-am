package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.FormatUtils
import com.example.data.local.BuildTarget
import com.example.ui.components.BuildTargetBadge
import com.example.ui.components.BuildTargetButtonsCard
import com.example.ui.components.MessageBanner
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.BuildStatusViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    viewModel: BuildStatusViewModel,
    onBack: () -> Unit,
    onOpenFileEditor: (projectId: Long) -> Unit,
    onRepushZip: (projectId: Long) -> Unit,
    onRebuild: (BuildTarget) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var showPasswords by remember { mutableStateOf(false) }

    val project = state.project
    val build = state.build
    val ks = state.keystoreInfo

    val saveDebugApk = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val artId = build?.debugApkArtifactId
        if (uri != null && artId != null) {
            viewModel.downloadArtifact("debug", artId, uri, ".apk")
        }
    }

    val saveReleaseApk = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val artId = build?.releaseApkArtifactId
        if (uri != null && artId != null) {
            viewModel.downloadArtifact("release", artId, uri, ".apk")
        }
    }

    val saveReleaseAab = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val artId = build?.releaseAabArtifactId
        if (uri != null && artId != null) {
            viewModel.downloadArtifact("aab", artId, uri, ".aab")
        }
    }

    val saveKeystore = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            viewModel.saveKeystoreToUri(uri)
        }
    }

    val ext = MohasinTheme.extended
    val durationMs = if (build?.finishedAt != null && build.startedAt > 0L) {
        build.finishedAt - build.startedAt
    } else {
        0L
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("result_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.result_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Success Header Card
                MohasinCard(
                    borderColor = ext.success.copy(alpha = 0.45f),
                    containerColor = ext.successContainer.copy(alpha = 0.5f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = ext.success,
                            modifier = Modifier.size(52.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Build succeeded",
                                    tint = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Build Succeeded!",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = ext.success
                            )
                            Text(
                                text = project?.name.orEmpty() +
                                    (build?.let { " · v${it.versionName} (${it.versionCode})" }.orEmpty()) +
                                    if (durationMs > 0) " · Duration: ${FormatUtils.formatDuration(durationMs)}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(4.dp))
                            BuildTargetBadge(targetName = build?.buildTarget)
                        }
                    }
                }

                state.errorMessage?.let { MessageBanner(text = it, isError = true) }
                state.infoMessage?.let { MessageBanner(text = it, isError = false) }

                // Four Download Rows specified in the plan
                DownloadItemRow(
                    icon = Icons.Outlined.Android,
                    title = "app-debug.apk",
                    subtitle = "Debug APK for testing",
                    sizeLabel = when {
                        (build?.debugApkSize ?: 0L) > 0L -> FormatUtils.formatBytes(build?.debugApkSize ?: 0L)
                        build?.debugApkArtifactId != null -> "Ready"
                        else -> "Not built in this run"
                    },
                    enabled = build?.debugApkArtifactId != null,
                    isDownloading = state.downloadInProgressKey == "debug",
                    downloadProgress = state.downloadProgress,
                    downloadedBytes = state.downloadBytesDone,
                    totalBytes = state.downloadBytesTotal,
                    testTag = "download_debug_apk_button",
                    onDownload = { saveDebugApk.launch("app-debug.apk") }
                )

                DownloadItemRow(
                    icon = Icons.Outlined.Verified,
                    title = "app-release.apk",
                    subtitle = "Signed Release APK",
                    sizeLabel = when {
                        (build?.releaseApkSize ?: 0L) > 0L -> FormatUtils.formatBytes(build?.releaseApkSize ?: 0L)
                        build?.releaseApkArtifactId != null -> "Ready"
                        else -> "Not built in this run"
                    },
                    enabled = build?.releaseApkArtifactId != null,
                    isDownloading = state.downloadInProgressKey == "release",
                    downloadProgress = state.downloadProgress,
                    downloadedBytes = state.downloadBytesDone,
                    totalBytes = state.downloadBytesTotal,
                    testTag = "download_release_apk_button",
                    onDownload = { saveReleaseApk.launch("app-release.apk") }
                )

                DownloadItemRow(
                    icon = Icons.Outlined.Inventory2,
                    title = "app-release.aab",
                    subtitle = "Google Play Store Bundle",
                    sizeLabel = when {
                        (build?.releaseAabSize ?: 0L) > 0L -> FormatUtils.formatBytes(build?.releaseAabSize ?: 0L)
                        build?.releaseAabArtifactId != null -> "Ready"
                        else -> "Not built in this run"
                    },
                    enabled = build?.releaseAabArtifactId != null,
                    isDownloading = state.downloadInProgressKey == "aab",
                    downloadProgress = state.downloadProgress,
                    downloadedBytes = state.downloadBytesDone,
                    totalBytes = state.downloadBytesTotal,
                    testTag = "download_release_aab_button",
                    onDownload = { saveReleaseAab.launch("app-release.aab") }
                )

                DownloadItemRow(
                    icon = Icons.Outlined.Key,
                    title = "keystore.jks",
                    subtitle = "Signing keystore & passwords",
                    sizeLabel = ks?.let { FormatUtils.formatBytes(it.keystoreBytes.size.toLong()) }
                        ?: "Unavailable",
                    enabled = ks != null,
                    isDownloading = false,
                    downloadProgress = null,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    testTag = "download_keystore_button",
                    onDownload = { saveKeystore.launch("keystore.jks") }
                )

                // Keystore Password Vault Card
                ks?.let { keystore ->
                    MohasinCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Keystore Credentials",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                IconButton(
                                    onClick = { showPasswords = !showPasswords },
                                    modifier = Modifier.testTag("toggle_keystore_pw_button")
                                ) {
                                    Icon(
                                        imageVector = if (showPasswords) {
                                            Icons.Outlined.VisibilityOff
                                        } else {
                                            Icons.Outlined.Visibility
                                        },
                                        contentDescription = stringResource(R.string.cd_visibility_toggle)
                                    )
                                }
                            }

                            KeystoreInfoLine(
                                label = "Key Alias",
                                value = keystore.keyAlias,
                                masked = false,
                                onCopy = {
                                    scope.launch {
                                        clipboard.setClipEntry(
                                            ClipEntry(ClipData.newPlainText("key_alias", keystore.keyAlias))
                                        )
                                    }
                                }
                            )
                            KeystoreInfoLine(
                                label = "Store Password",
                                value = keystore.storePassword,
                                masked = !showPasswords,
                                onCopy = {
                                    scope.launch {
                                        clipboard.setClipEntry(
                                            ClipEntry(ClipData.newPlainText("store_password", keystore.storePassword))
                                        )
                                    }
                                }
                            )
                            KeystoreInfoLine(
                                label = "Key Password",
                                value = keystore.keyPassword,
                                masked = !showPasswords,
                                onCopy = {
                                    scope.launch {
                                        clipboard.setClipEntry(
                                            ClipEntry(ClipData.newPlainText("key_password", keystore.keyPassword))
                                        )
                                    }
                                }
                            )
                            Text(
                                text = "Important: Back up this keystore.jks and passwords safely for future Play Store updates.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Three Release / Build Buttons to generate another variant with one tap
                BuildTargetButtonsCard(
                    title = "Release & Rebuild",
                    subtitle = "Build another variant without re-uploading your ZIP",
                    enabled = !state.isPipelineRunning,
                    onSelectTarget = onRebuild
                )

                OutlinedButton(
                    onClick = { project?.let { onOpenFileEditor(it.id) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("result_edit_rebuild_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Edit & Rebuild App")
                }

                Button(
                    onClick = { project?.let { onRepushZip(it.id) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("result_repush_zip_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderZip,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Push New ZIP")
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun DownloadItemRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    sizeLabel: String,
    enabled: Boolean,
    isDownloading: Boolean,
    downloadProgress: Float?,
    downloadedBytes: Long,
    totalBytes: Long,
    testTag: String,
    onDownload: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.size(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$subtitle · $sizeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onDownload,
                    enabled = enabled && !isDownloading,
                    modifier = Modifier.testTag(testTag),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        if (downloadProgress != null) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${(downloadProgress * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = stringResource(R.string.cd_download),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (isDownloading) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (downloadProgress != null) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Text(
                            text = "Downloading ${(downloadProgress * 100).roundToInt()}% · ${FormatUtils.formatBytes(downloadedBytes)} / ${FormatUtils.formatBytes(totalBytes)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Text(
                            text = "Downloading ${FormatUtils.formatBytes(downloadedBytes)}…",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeystoreInfoLine(
    label: String,
    value: String,
    masked: Boolean,
    onCopy: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (masked) "••••••••••••" else value,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono)
                )
            }
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = stringResource(R.string.cd_copy),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
