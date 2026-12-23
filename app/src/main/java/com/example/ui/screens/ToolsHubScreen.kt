package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.AppCacheDialog
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.BackupManagerTab
import com.example.ui.viewmodel.DirectApkTab
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.OfflineTab

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsHubScreen(
    mainViewModel: MainViewModel,
    onBack: () -> Unit,
    onOpenGitHubApi: () -> Unit,
    onOpenOfflineBuilder: (OfflineTab) -> Unit,
    onOpenDirectApkEditor: (DirectApkTab) -> Unit,
    onOpenKeystoreGenerator: () -> Unit,
    onOpenBackupManager: (BackupManagerTab) -> Unit,
    onOpenThemePicker: () -> Unit
) {
    val state by mainViewModel.uiState.collectAsStateWithLifecycle()
    val cacheState by mainViewModel.cacheDialog.collectAsStateWithLifecycle()
    val ext = MohasinTheme.extended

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
                        modifier = Modifier.testTag("tools_hub_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.tools_hub_title),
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
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ToolsSectionGroup(title = "Connections & API Keys") {
                    ToolsMenuRow(
                        icon = Icons.Outlined.Key,
                        iconTint = if (state.tokenConnected) ext.success else MaterialTheme.colorScheme.primary,
                        title = "GitHub & API Keys",
                        subtitle = if (state.tokenConnected && state.githubUsername.isNotBlank()) {
                            "Connected as @${state.githubUsername}"
                        } else if (state.tokenConnected) {
                            "GitHub token connected"
                        } else {
                            "Add GitHub Personal Access Token"
                        },
                        testTag = "tools_github_api_row",
                        onClick = onOpenGitHubApi
                    )
                }

                ToolsSectionGroup(title = "Build & APK Tools") {
                    ToolsMenuRow(
                        icon = Icons.Outlined.CloudOff,
                        iconTint = ext.success,
                        title = "Offline Build Studio",
                        subtitle = "Build, patch & sign APKs or project ZIPs offline",
                        testTag = "tools_offline_studio_row",
                        onClick = { onOpenOfflineBuilder(OfflineTab.BUILD_APK) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 62.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    ToolsMenuRow(
                        icon = Icons.Rounded.Tune,
                        iconTint = MaterialTheme.colorScheme.primary,
                        title = "Direct APK Editor",
                        subtitle = "Edit name, version, logo & permissions on phone",
                        testTag = "tools_apk_editor_row",
                        onClick = { onOpenDirectApkEditor(DirectApkTab.INFO) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 62.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    ToolsMenuRow(
                        icon = Icons.Rounded.Key,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = "Keystore Generator",
                        subtitle = "Generate & export standalone RSA-2048 .jks keys",
                        testTag = "tools_keystore_row",
                        onClick = onOpenKeystoreGenerator
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 62.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    ToolsMenuRow(
                        icon = Icons.Outlined.Inventory2,
                        iconTint = MaterialTheme.colorScheme.tertiary,
                        title = "Backup, XAPK & File Manager",
                        subtitle = "App backups, split installer & built-in file manager",
                        testTag = "tools_backup_manager_row",
                        onClick = { onOpenBackupManager(BackupManagerTab.APPS) }
                    )
                }

                ToolsSectionGroup(title = "Appearance & Storage") {
                    ToolsMenuRow(
                        icon = Icons.Rounded.Palette,
                        iconTint = MaterialTheme.colorScheme.primary,
                        title = "Theme & Colors",
                        subtitle = "Customize accent color & light/dark mode",
                        testTag = "tools_theme_row",
                        onClick = onOpenThemePicker
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 62.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    ToolsMenuRow(
                        icon = Icons.Outlined.CleaningServices,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = "App Cache & Storage",
                        subtitle = "Clear temporary cache (projects & backups stay safe)",
                        testTag = "tools_cache_row",
                        onClick = mainViewModel::openCacheDialog
                    )
                }

                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (cacheState.visible) {
        AppCacheDialog(
            summary = cacheState.summary,
            isClearing = cacheState.isClearing,
            message = cacheState.message,
            onClearCache = mainViewModel::clearAppCache,
            onDismiss = mainViewModel::dismissCacheDialog
        )
    }
}

@Composable
private fun ToolsSectionGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun ToolsMenuRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = iconTint.copy(alpha = 0.14f),
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
