package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.ActiveBuildState
import com.example.core.BuildMonitorService
import com.example.core.FormatUtils
import com.example.data.local.BuildStatus
import com.example.data.local.ProjectEntity
import com.example.ui.components.AppCacheDialog
import com.example.ui.components.MohasinCard
import com.example.ui.components.MohasinLogoBadge
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.BackupManagerTab
import com.example.ui.viewmodel.DirectApkTab
import com.example.ui.viewmodel.EditTab
import com.example.ui.viewmodel.FileCategoryFilter
import com.example.ui.viewmodel.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onNewBuild: () -> Unit,
    onRepushProject: (Long) -> Unit,
    onOpenProject: (projectId: Long, buildId: Long) -> Unit,
    onOpenResult: (projectId: Long, buildId: Long) -> Unit,
    onOpenFileEditor: (projectId: Long, tab: EditTab, category: FileCategoryFilter) -> Unit,
    onOpenDirectApkEditor: (DirectApkTab) -> Unit,
    onOpenBackupManager: (BackupManagerTab) -> Unit,
    onOpenKeystoreGenerator: () -> Unit,
    onOpenThemePicker: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val cacheDialogState by viewModel.cacheDialog.collectAsStateWithLifecycle()
    val activeBuild by BuildMonitorService.activeState.collectAsStateWithLifecycle()
    var deleteCandidate by remember { mutableStateOf<ProjectEntity?>(null) }
    var selectedEditorProjectId by remember { mutableLongStateOf(0L) }
    val activeEditorProject = remember(state.projects, selectedEditorProjectId) {
        state.projects.firstOrNull { it.id == selectedEditorProjectId } ?: state.projects.firstOrNull()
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
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MohasinLogoBadge(size = 36.dp)
                        Column {
                            Text(
                                text = stringResource(R.string.home_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = if (state.tokenConnected && state.githubUsername.isNotBlank()) {
                                    "@${state.githubUsername} · Connected"
                                } else {
                                    stringResource(R.string.home_subtitle)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.tokenConnected) {
                                    MohasinTheme.extended.success
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenThemePicker,
                        modifier = Modifier.testTag("home_theme_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = stringResource(R.string.cd_theme_picker),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = viewModel::openCacheDialog,
                        modifier = Modifier.testTag("home_cache_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CleaningServices,
                            contentDescription = "App cache and storage",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onOpenKeystoreGenerator,
                        modifier = Modifier.testTag("home_keystore_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = stringResource(R.string.cd_keystore_generator),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewBuild,
                modifier = Modifier
                    .navigationBarsPadding()
                    .testTag("home_new_build_fab"),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp),
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.cd_new_build)
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.home_fab_new_build),
                        style = MaterialTheme.typography.labelLarge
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
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Live background build protection banner (shown only while compiling)
                if (activeBuild.isActive) {
                    item(key = "active_background_build") {
                        ActiveBackgroundBuildBanner(
                            activeBuild = activeBuild,
                            onClick = {
                                if (activeBuild.projectId > 0L) {
                                    onOpenProject(activeBuild.projectId, activeBuild.buildId)
                                }
                            }
                        )
                    }
                }

                // Compact summary strip
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SummaryMetricTile(
                            title = "Projects",
                            value = state.totalProjects.toString(),
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        SummaryMetricTile(
                            title = "Succeeded",
                            value = state.successfulBuilds.toString(),
                            accent = MohasinTheme.extended.success,
                            modifier = Modifier.weight(1f)
                        )
                        SummaryMetricTile(
                            title = "Running",
                            value = state.activeBuilds.toString(),
                            accent = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Front-screen APK Editor Hub (always visible right on Home)
                item(key = "home_apk_editor_hub") {
                    FrontApkEditorCard(
                        projects = state.projects,
                        selectedProject = activeEditorProject,
                        onSelectProject = { selectedEditorProjectId = it.id },
                        onOpenDirectApk = { onOpenDirectApkEditor(DirectApkTab.INFO) },
                        onOpenOption = { tab, category ->
                            val target = activeEditorProject
                            if (target != null) {
                                onOpenFileEditor(target.id, tab, category)
                            } else if (tab == EditTab.PERMISSIONS) {
                                onOpenDirectApkEditor(DirectApkTab.PERMISSIONS)
                            } else {
                                onNewBuild()
                            }
                        }
                    )
                }

                // Backup, Split XAPK/APKS Installer & Built-in File Manager Hub
                item(key = "home_backup_tools_hub") {
                    BackupToolsHubCard(
                        onOpenTab = onOpenBackupManager
                    )
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Your Projects",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (state.geminiConfigured) {
                            Surface(
                                shape = CircleShape,
                                color = MohasinTheme.extended.successContainer
                            ) {
                                Text(
                                    text = "Gemini Ready",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MohasinTheme.extended.success,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                if (state.projects.isEmpty()) {
                    item {
                        MohasinCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.size(64.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.FolderZip,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(32.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "No projects yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Select an Android Gradle ZIP. The app pushes to GitHub, generates a keystore, and builds your APK/AAB automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = onNewBuild,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.testTag("home_empty_new_build_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Start First Build")
                                }
                            }
                        }
                    }
                } else {
                    items(state.projects, key = { it.id }) { project ->
                        ProjectCard(
                            project = project,
                            isSavedLocally = project.id in state.savedProjectIds,
                            onOpenStatus = {
                                onOpenProject(project.id, project.lastBuildId ?: 0L)
                            },
                            onOpenResult = {
                                onOpenResult(project.id, project.lastBuildId ?: 0L)
                            },
                            onEdit = { onOpenFileEditor(project.id, EditTab.QUICK_EDIT, FileCategoryFilter.ALL) },
                            onRepush = { onRepushProject(project.id) },
                            onDelete = { deleteCandidate = project }
                        )
                    }
                }
            }
        }
    }

    deleteCandidate?.let { proj ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Delete project?") },
            text = {
                Text("\"${proj.name}\" will be removed from this list and local keystore storage. Your GitHub repository remains safe.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteProject(proj.id)
                        deleteCandidate = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (cacheDialogState.visible) {
        AppCacheDialog(
            summary = cacheDialogState.summary,
            isClearing = cacheDialogState.isClearing,
            message = cacheDialogState.message,
            onClearCache = viewModel::clearAppCache,
            onDismiss = viewModel::dismissCacheDialog
        )
    }
}

@Composable
private fun FrontApkEditorCard(
    projects: List<ProjectEntity>,
    selectedProject: ProjectEntity?,
    onSelectProject: (ProjectEntity) -> Unit,
    onOpenDirectApk: () -> Unit,
    onOpenOption: (tab: EditTab, category: FileCategoryFilter) -> Unit
) {
    val ext = MohasinTheme.extended
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_apk_editor_card"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "APK Editor & Rebuild",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (selectedProject != null) {
                            "${selectedProject.name} · v${selectedProject.lastVersionName} (${selectedProject.lastVersionCode})"
                        } else {
                            "Import a phone .apk directly or edit a cloud project"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Button(
                onClick = onOpenDirectApk,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("home_import_apk_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.FileOpen,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Import & Edit .apk from Phone", fontWeight = FontWeight.SemiBold)
            }

            if (projects.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    projects.forEach { proj ->
                        FilterChip(
                            selected = proj.id == selectedProject?.id,
                            onClick = { onSelectProject(proj) },
                            label = {
                                Text(
                                    text = proj.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            modifier = Modifier.testTag("home_editor_proj_chip_${proj.id}")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ApkEditorQuickTile(
                    icon = Icons.Outlined.Badge,
                    title = "Name & Version",
                    subtitle = "App name & vCode",
                    accent = MaterialTheme.colorScheme.primary,
                    testTag = "home_editor_name_version_tile",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenOption(EditTab.QUICK_EDIT, FileCategoryFilter.ALL) }
                )
                ApkEditorQuickTile(
                    icon = Icons.Outlined.Image,
                    title = "Change Logo",
                    subtitle = "Set a new app icon",
                    accent = ext.success,
                    testTag = "home_editor_logo_tile",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenOption(EditTab.QUICK_EDIT, FileCategoryFilter.ALL) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ApkEditorQuickTile(
                    icon = Icons.Outlined.Code,
                    title = "Code Editor",
                    subtitle = "Edit or replace files",
                    accent = MaterialTheme.colorScheme.tertiary,
                    testTag = "home_editor_code_tile",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenOption(EditTab.CODE_FILES, FileCategoryFilter.ALL) }
                )
                ApkEditorQuickTile(
                    icon = Icons.Rounded.RocketLaunch,
                    title = "Quick Rebuild",
                    subtitle = "Debug / Release / AAB",
                    accent = MaterialTheme.colorScheme.secondary,
                    testTag = "home_editor_rebuild_tile",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenOption(EditTab.QUICK_EDIT, FileCategoryFilter.ALL) }
                )
            }

            ApkEditorQuickTile(
                icon = Icons.Rounded.Security,
                title = "App Permissions (ON / OFF)",
                subtitle = "Toggle Camera, Location, Internet, Mic and more with switches",
                accent = MaterialTheme.colorScheme.primary,
                testTag = "home_editor_permissions_tile",
                modifier = Modifier.fillMaxWidth(),
                onClick = { onOpenOption(EditTab.PERMISSIONS, FileCategoryFilter.ALL) }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val quickCats = listOf(
                    FileCategoryFilter.GRADLE,
                    FileCategoryFilter.KOTLIN,
                    FileCategoryFilter.XML,
                    FileCategoryFilter.MANIFEST
                )
                quickCats.forEach { cat ->
                    FilterChip(
                        selected = false,
                        onClick = { onOpenOption(EditTab.CODE_FILES, cat) },
                        label = {
                            Text(
                                text = cat.labelBn,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono)
                            )
                        },
                        modifier = Modifier.testTag("home_editor_cat_${cat.name.lowercase()}")
                    )
                }
            }
        }
    }
}

@Composable
private fun ApkEditorQuickTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .testTag(testTag)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = accent.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accent.copy(alpha = 0.16f),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BackupToolsHubCard(
    onOpenTab: (BackupManagerTab) -> Unit
) {
    val ext = MohasinTheme.extended
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_backup_tools_card"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Inventory2,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Backup, XAPK & File Manager",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Backup APK/APKS, install XAPK splits & manage files",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ApkEditorQuickTile(
                    icon = Icons.Rounded.Archive,
                    title = "App Backup",
                    subtitle = "APK & APKS",
                    accent = ext.success,
                    testTag = "home_backup_apps_tile",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenTab(BackupManagerTab.APPS) }
                )
                ApkEditorQuickTile(
                    icon = Icons.Rounded.InstallMobile,
                    title = "Install XAPK",
                    subtitle = "APK / APKS",
                    accent = MaterialTheme.colorScheme.tertiary,
                    testTag = "home_install_xapk_tile",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenTab(BackupManagerTab.INSTALL) }
                )
            }

            ApkEditorQuickTile(
                icon = Icons.Outlined.Folder,
                title = "Built-in File Manager",
                subtitle = "Browse Backups, Edited APKs, Downloads & linked phone folder",
                accent = MaterialTheme.colorScheme.primary,
                testTag = "home_file_manager_tile",
                modifier = Modifier.fillMaxWidth(),
                onClick = { onOpenTab(BackupManagerTab.FILES) }
            )
        }
    }
}

@Composable
private fun SummaryMetricTile(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ActiveBackgroundBuildBanner(
    activeBuild: ActiveBuildState,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_active_build_banner")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Building in Background",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${activeBuild.projectName} · ${activeBuild.statusText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "View build status",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (activeBuild.progressTotal > 0 && activeBuild.progressDone in 0..activeBuild.progressTotal) {
                LinearProgressIndicator(
                    progress = {
                        (activeBuild.progressDone.toFloat() / activeBuild.progressTotal.toFloat()).coerceIn(0f, 1f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.tertiary
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: ProjectEntity,
    isSavedLocally: Boolean,
    onOpenStatus: () -> Unit,
    onOpenResult: () -> Unit,
    onEdit: () -> Unit,
    onRepush: () -> Unit,
    onDelete: () -> Unit
) {
    val isSuccess = project.lastStatus == BuildStatus.SUCCESS.name
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("project_card_${project.id}")
            .clickable(onClick = onOpenStatus),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (project.isPrivate) Icons.Outlined.Lock else Icons.Outlined.Public,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = project.repoFullName,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(statusName = project.lastStatus)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "v${project.lastVersionName} (${project.lastVersionCode})",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (isSavedLocally) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MohasinTheme.extended.successContainer
                        ) {
                            Text(
                                text = "Saved",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MohasinTheme.extended.success,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = FormatUtils.formatRelativeTime(project.updatedAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (project.keystoreGenerated) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = null,
                                tint = MohasinTheme.extended.success,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Keystore ready",
                                style = MaterialTheme.typography.labelSmall,
                                color = MohasinTheme.extended.success
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_project_${project.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isSuccess) {
                    Button(
                        onClick = onOpenResult,
                        modifier = Modifier.weight(1.25f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MohasinTheme.extended.success,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("Download", maxLines = 1)
                    }
                } else {
                    Button(
                        onClick = onOpenStatus,
                        modifier = Modifier.weight(1.25f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Build,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("Status", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_project_${project.id}"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Edit", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onRepush,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("repush_project_${project.id}"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Text("ZIP", maxLines = 1)
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}
