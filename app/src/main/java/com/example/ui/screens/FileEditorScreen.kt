package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.BuildTarget
import com.example.ui.components.MessageBanner
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.viewmodel.EditTab
import com.example.ui.viewmodel.FileEditorViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileEditorScreen(
    viewModel: FileEditorViewModel,
    onBack: () -> Unit,
    onCommittedAndRebuild: (projectId: Long, newBuildId: Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onReplacementFilePicked(uri)
        }
    }

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onQuickLogoSelected(uri)
        }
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
                        onClick = {
                            if (state.activeTab == EditTab.CODE_FILES && state.selectedPath.isNotBlank()) {
                                viewModel.clearSelectedFile()
                            } else {
                                onBack()
                            }
                        },
                        modifier = Modifier.testTag("file_editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.file_editor_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    IconButton(
                        onClick = viewModel::refreshRepoFiles,
                        enabled = !state.isLoadingFiles && !state.isCommitting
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
                EditModeTabBar(
                    activeTab = state.activeTab,
                    onSelectTab = viewModel::selectTab
                )

                if (state.activeTab == EditTab.QUICK_EDIT) {
                    QuickAppEditContent(
                        state = state,
                        onAppNameChange = viewModel::updateQuickAppName,
                        onVersionNameChange = viewModel::updateQuickVersionName,
                        onVersionCodeChange = viewModel::updateQuickVersionCode,
                        onIncrementVersionCode = viewModel::incrementQuickVersionCode,
                        onPickLogo = {
                            logoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onClearLogo = viewModel::clearQuickLogo,
                        onSaveOnly = {
                            viewModel.saveQuickEdit(rebuildTarget = null) {}
                        },
                        onSaveAndRebuild = { target ->
                            viewModel.saveQuickEdit(rebuildTarget = target) { newBuildId ->
                                state.project?.let { proj ->
                                    onCommittedAndRebuild(proj.id, newBuildId)
                                }
                            }
                        },
                        onOpenCodeTab = { viewModel.selectTab(EditTab.CODE_FILES) }
                    )
                } else if (state.activeTab == EditTab.PERMISSIONS) {
                    PermissionsEditorContent(
                        state = state,
                        onAddPermission = viewModel::addPermission,
                        onRemovePermission = viewModel::removePermission,
                        onCustomPermissionChange = viewModel::updateCustomPermissionInput,
                        onAddCustomPermission = viewModel::addCustomPermission,
                        onSaveOnly = {
                            viewModel.saveQuickEdit(rebuildTarget = null) {}
                        },
                        onSaveAndRebuild = { target ->
                            viewModel.saveQuickEdit(rebuildTarget = target) { newBuildId ->
                                state.project?.let { proj ->
                                    onCommittedAndRebuild(proj.id, newBuildId)
                                }
                            }
                        }
                    )
                } else if (state.selectedPath.isBlank()) {
                    // Categorized File Browser
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        state.errorMessage?.let { MessageBanner(text = it, isError = true) }

                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::updateSearch,
                            leadingIcon = {
                                Icon(imageVector = Icons.Outlined.Search, contentDescription = null)
                            },
                            placeholder = { Text("Search files (e.g., MainActivity, build.gradle.kts)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("file_search_input"),
                            shape = RoundedCornerShape(14.dp)
                        )

                        FileCategoryChipsRow(
                            selected = state.categoryFilter,
                            onSelect = viewModel::updateCategoryFilter
                        )

                        if (state.isLoadingFiles) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        } else if (state.filteredFiles.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No files match this filter.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(state.filteredFiles, key = { it.path }) { entry ->
                                    CodeFileListRow(
                                        entry = entry,
                                        onClick = { viewModel.selectFile(entry.path) }
                                    )
                                }
                                item { Spacer(Modifier.height(16.dp)) }
                            }
                        }
                    }
                } else {
                    // Single-file Code Editor & Replace
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MohasinCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Selected File · ${state.fileContent.lines().size} lines",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = state.selectedPath,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = JetBrainsMono
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(onClick = viewModel::clearSelectedFile) {
                                    Text("Files")
                                }
                            }
                        }

                        state.errorMessage?.let { MessageBanner(text = it, isError = true) }
                        state.successMessage?.let { MessageBanner(text = it, isError = false) }

                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("pick_replacement_file_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.UploadFile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = state.replacedFileName?.let { "Replacing with: $it" }
                                    ?: "Replace with a file from your device",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (state.isLoadingContent) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        } else {
                            OutlinedTextField(
                                value = state.fileContent,
                                onValueChange = viewModel::updateContent,
                                label = { Text("Edit code (${state.fileContent.length} chars)") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 240.dp, max = 420.dp)
                                    .testTag("file_content_editor"),
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                ),
                                shape = RoundedCornerShape(14.dp)
                            )
                        }

                        OutlinedTextField(
                            value = state.commitMessage,
                            onValueChange = viewModel::updateCommitMessage,
                            label = { Text("Commit Message") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Trigger rebuild immediately after commit",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = state.rebuildAfterCommit,
                                onCheckedChange = viewModel::updateRebuildToggle
                            )
                        }

                        if (state.rebuildAfterCommit) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BuildTarget.entries.forEach { target ->
                                    FilterChip(
                                        selected = state.rebuildTarget == target,
                                        onClick = { viewModel.updateRebuildTarget(target) },
                                        label = {
                                            Text(
                                                text = when (target) {
                                                    BuildTarget.DEBUG_APK -> "Debug"
                                                    BuildTarget.RELEASE_APK -> "Release"
                                                    BuildTarget.RELEASE_AAB -> "AAB"
                                                },
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                viewModel.commitFile { newBuildId ->
                                    state.project?.let { proj ->
                                        onCommittedAndRebuild(proj.id, newBuildId)
                                    }
                                }
                            },
                            enabled = !state.isCommitting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("commit_single_file_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            if (state.isCommitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.4.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Committing…")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CloudUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (state.rebuildAfterCommit) {
                                        "Commit & Build ${state.rebuildTarget.labelBn}"
                                    } else {
                                        "Commit File Only"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}
