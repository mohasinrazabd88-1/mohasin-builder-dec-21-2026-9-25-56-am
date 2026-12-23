package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.MessageBanner
import com.example.ui.viewmodel.BackupFileManagerViewModel
import com.example.ui.viewmodel.BackupManagerTab
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupFileManagerScreen(
    viewModel: BackupFileManagerViewModel,
    onBack: () -> Unit,
    onEditApkPath: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val exportAppLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) viewModel.exportAppToUri(uri)
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) viewModel.exportFileToUri(uri)
    }

    val pickBundleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = resolveUriName(context, uri) ?: "package.xapk"
            viewModel.loadBundleFromUri(uri, name)
        }
    }

    val linkFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.linkPhoneFolder(uri)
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
                        modifier = Modifier.testTag("backup_mgr_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.backup_manager_title),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Backup APK/APKS · Install XAPK · Files",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            when (state.selectedTab) {
                                BackupManagerTab.APPS -> viewModel.loadInstalledApps()
                                BackupManagerTab.FILES -> viewModel.refreshCurrentFolder()
                                BackupManagerTab.INSTALL -> viewModel.clearBanners()
                            }
                        },
                        modifier = Modifier.testTag("backup_mgr_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh)
                        )
                    }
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
            ) {
                PrimaryTabRow(
                    selectedTabIndex = state.selectedTab.ordinal,
                    containerColor = MaterialTheme.colorScheme.background
                ) {
                    BackupManagerTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            BackupManagerTab.APPS -> Icons.Outlined.Apps
                            BackupManagerTab.INSTALL -> Icons.Rounded.InstallMobile
                            BackupManagerTab.FILES -> Icons.Outlined.Folder
                        }
                        Tab(
                            selected = state.selectedTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            text = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            modifier = Modifier.testTag("backup_tab_${tab.name.lowercase()}")
                        )
                    }
                }

                state.errorMessage?.let { msg ->
                    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        MessageBanner(text = msg, isError = true)
                    }
                }
                state.successMessage?.let { msg ->
                    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        MessageBanner(text = msg, isError = false)
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (state.selectedTab) {
                        BackupManagerTab.APPS -> InstalledAppsTabContent(
                            state = state,
                            onSearchChange = viewModel::updateAppSearch,
                            onFilterChange = viewModel::updateAppFilter,
                            onBackupToVault = viewModel::backupAppToVault,
                            onSaveAs = { app ->
                                viewModel.prepareExportApp(app)
                                exportAppLauncher.launch(app.suggestedBackupFileName)
                            },
                            onEditSingleApk = { app ->
                                if (!app.isSplitApp) onEditApkPath(app.baseApkPath)
                            }
                        )

                        BackupManagerTab.INSTALL -> BundleInstallerTabContent(
                            state = state,
                            onPickBundle = {
                                pickBundleLauncher.launch(
                                    arrayOf(
                                        "application/vnd.android.package-archive",
                                        "application/zip",
                                        "application/x-zip-compressed",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            },
                            onInstallNow = viewModel::installLoadedBundle,
                            onEditInApkEditor = { bundle ->
                                if (!bundle.isSplitBundle) {
                                    onEditApkPath(bundle.sourceFile.absolutePath)
                                }
                            }
                        )

                        BackupManagerTab.FILES -> FileManagerTabContent(
                            state = state,
                            onSelectRoot = viewModel::selectFileRoot,
                            onLinkFolder = { linkFolderLauncher.launch(null) },
                            onSearchChange = viewModel::updateFileSearch,
                            onSortChange = viewModel::updateSortOrder,
                            onBreadcrumbClick = viewModel::navigateBreadcrumb,
                            onOpenFolder = viewModel::openFolder,
                            onInstallPackage = viewModel::inspectAndOpenFileInInstaller,
                            onEditApk = { item ->
                                scope.launch {
                                    val staged = viewModel.stageApkForDirectEditor(item)
                                    if (staged != null) onEditApkPath(staged)
                                }
                            },
                            onShareFile = viewModel::shareFile,
                            onExportFile = { item ->
                                viewModel.prepareExportFile(item)
                                exportFileLauncher.launch(item.name)
                            },
                            onCreateFolder = viewModel::createFolder,
                            onRenameItem = viewModel::renameFile,
                            onDeleteItem = viewModel::deleteFile
                        )
                    }
                }
            }
        }
    }
}

private fun resolveUriName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
}
