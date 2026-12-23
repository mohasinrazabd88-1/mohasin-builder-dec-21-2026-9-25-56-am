package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.FormatUtils
import com.example.data.remote.GitHubRepo
import com.example.ui.components.BuildTargetButtonsCard
import com.example.ui.components.KeystoreConfigCard
import com.example.ui.components.MessageBanner
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.BuildMode
import com.example.ui.viewmodel.NewBuildViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewBuildScreen(
    viewModel: NewBuildViewModel,
    preselectProjectId: Long?,
    onBack: () -> Unit,
    onOpenGitHubApi: () -> Unit,
    onBuildStarted: (projectId: Long, buildId: Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshTokenState()
        viewModel.preselectProject(preselectProjectId)
    }

    val zipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onZipSelected(uri)
        }
    }

    val htmlPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onHtmlFileSelected(uri)
        }
    }

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onLogoSelected(uri)
        }
    }

    val keystorePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onKeystoreFileSelected(uri)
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
                        onClick = onBack,
                        modifier = Modifier.testTag("new_build_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.new_build_title),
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
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Mode selector: Android ZIP vs Web App / Web Link
                BuildModeSelectorCard(
                    selectedMode = state.buildMode,
                    onSelectMode = viewModel::updateBuildMode
                )

                // Step 1: Select or Create GitHub Repository
                MohasinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StepHeaderBadge(
                            stepNumber = "1",
                            title = "Select Repository",
                            subtitle = "Pick an existing repository or create a new one",
                            isDone = state.selectedRepo != null
                        )

                        if (!state.tokenConnected) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "GitHub API Key not connected",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = "Add your GitHub Personal Access Token to list repositories and run Cloud Builds.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Button(
                                        onClick = onOpenGitHubApi,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("new_build_connect_github_button"),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Key,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Connect GitHub API Key")
                                    }
                                }
                            }
                        }

                        state.selectedRepo?.let { repo ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MohasinTheme.extended.successContainer,
                                border = BorderStroke(
                                    1.dp,
                                    MohasinTheme.extended.success.copy(alpha = 0.35f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MohasinTheme.extended.success
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Selected Repository",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MohasinTheme.extended.success
                                        )
                                        Text(
                                            text = repo.fullName,
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontFamily = JetBrainsMono
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                                    ) {
                                        Text(
                                            text = if (repo.isPrivate) "Private" else "Public",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.toggleCreateRepo(!state.showCreateRepo) },
                                enabled = state.tokenConnected,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("toggle_create_repo_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CreateNewFolder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (state.showCreateRepo) "Show List" else "New Repo")
                            }
                            IconButton(
                                onClick = { viewModel.loadRepos() },
                                enabled = state.tokenConnected && !state.isLoadingRepos,
                                modifier = Modifier.testTag("refresh_repos_button")
                            ) {
                                if (state.isLoadingRepos) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = stringResource(R.string.cd_refresh)
                                    )
                                }
                            }
                        }

                        state.repoError?.let {
                            MessageBanner(text = it, isError = true)
                        }

                        if (state.showCreateRepo) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = state.newRepoName,
                                        onValueChange = viewModel::updateNewRepoName,
                                        label = { Text("New repository name") },
                                        placeholder = { Text("my-android-app") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("new_repo_name_input"),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Private repository (recommended)",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Switch(
                                            checked = state.newRepoPrivate,
                                            onCheckedChange = viewModel::updateNewRepoPrivate
                                        )
                                    }
                                    Button(
                                        onClick = viewModel::createNewRepo,
                                        enabled = !state.isCreatingRepo,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("create_repo_confirm_button"),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        if (state.isCreatingRepo) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text("Create Repo")
                                    }
                                }
                            }
                        } else if (state.tokenConnected) {
                            OutlinedTextField(
                                value = state.repoSearch,
                                onValueChange = viewModel::updateRepoSearch,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Search,
                                        contentDescription = null
                                    )
                                },
                                placeholder = { Text("Search repositories…") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )

                            if (state.isLoadingRepos) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 20.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                }
                            } else if (state.filteredRepos.isEmpty()) {
                                Text(
                                    text = "No repositories found. Use the button above to create a new one.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(state.filteredRepos, key = { it.id }) { repo ->
                                        RepoChoiceRow(
                                            repo = repo,
                                            selected = state.selectedRepo?.id == repo.id,
                                            onClick = { viewModel.selectRepo(repo) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Step 2: Source Input (Android ZIP or Web App / HTML)
                if (state.buildMode == BuildMode.ANDROID_ZIP) {
                    MohasinCard {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            StepHeaderBadge(
                                stepNumber = "2",
                                title = "Select Android Project ZIP",
                                subtitle = "Extracts and verifies Gradle structure automatically",
                                isDone = state.zipResult?.isValid == true
                            )

                            OutlinedButton(
                                onClick = {
                                    zipPicker.launch(
                                        arrayOf(
                                            "application/zip",
                                            "application/x-zip-compressed",
                                            "application/octet-stream"
                                        )
                                    )
                                },
                                enabled = !state.isExtractingZip,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("pick_zip_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    1.5.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                )
                            ) {
                                if (state.isExtractingZip) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.2.dp
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text("Validating ZIP…")
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.UploadFile,
                                        contentDescription = null
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (state.zipDisplayName.isNotBlank()) {
                                            state.zipDisplayName
                                        } else {
                                            "Choose Project ZIP"
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            state.zipResult?.let { zip ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.FolderZip,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                text = "${zip.files.size} files · ${FormatUtils.formatBytes(zip.totalBytes)}",
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                        }
                                        if (zip.rootPrefixStripped.isNotBlank()) {
                                            Text(
                                                text = "Stripped wrapper folder automatically: ${zip.rootPrefixStripped}/",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        ValidationCheckItem("settings.gradle / .kts", zip.hasSettingsGradle)
                                        ValidationCheckItem("app/build.gradle / .kts", zip.hasAppBuildGradle)
                                        ValidationCheckItem(
                                            label = if (zip.hasGradleWrapper) {
                                                "gradlew included"
                                            } else {
                                                "gradlew missing (Actions will generate it)"
                                            },
                                            passed = true
                                        )
                                    }
                                }
                            }

                            if (state.zipResult?.isValid == true) {
                                OutlinedTextField(
                                    value = state.customProjectName,
                                    onValueChange = viewModel::updateCustomProjectName,
                                    label = { Text("Project / App Name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                        }
                    }
                } else {
                    WebAppSourceCard(
                        state = state,
                        onSelectSourceType = viewModel::updateWebSourceType,
                        onUrlChange = viewModel::updateWebUrl,
                        onPickHtmlFile = {
                            htmlPicker.launch(
                                arrayOf(
                                    "text/html",
                                    "application/xhtml+xml",
                                    "application/zip",
                                    "application/x-zip-compressed",
                                    "application/octet-stream"
                                )
                            )
                        },
                        onAppNameChange = viewModel::updateCustomProjectName,
                        onPackageNameChange = viewModel::updatePackageName,
                        onToggleJs = viewModel::updateWebJsEnabled,
                        onTogglePullToRefresh = viewModel::updateWebPullToRefresh,
                        onToggleZoom = viewModel::updateWebAllowZoom,
                        onToggleFullscreen = viewModel::updateWebFullscreen,
                        onToggleExternalLinks = viewModel::updateWebExternalLinks
                    )
                }

                // Step 3: Shared Custom App Logo & Update Version Card
                BrandingAndVersionCard(
                    versionName = state.versionName,
                    versionCodeText = state.versionCodeText,
                    detectedVersionLabel = state.detectedVersionLabel,
                    customLogoName = state.customLogoName,
                    customLogoBitmap = state.customLogoBitmap,
                    isLoadingLogo = state.isLoadingLogo,
                    onVersionNameChange = viewModel::updateVersionName,
                    onVersionCodeChange = viewModel::updateVersionCodeText,
                    onIncrementVersionCode = viewModel::incrementVersionCode,
                    onPickLogo = {
                        logoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onClearLogo = viewModel::clearCustomLogo
                )

                state.errorMessage?.let {
                    MessageBanner(text = it, isError = true)
                }

                // Automatic / Manual Signing Keystore switch card
                KeystoreConfigCard(
                    autoKeystoreEnabled = state.autoKeystoreEnabled,
                    manualMode = state.manualKeystoreMode,
                    keyAlias = state.manualKeystoreAlias,
                    storePassword = state.manualStorePassword,
                    keyPassword = state.manualKeyPassword,
                    importedFileName = state.importedKeystoreName,
                    hasImportedFile = state.importedKeystoreBytes != null,
                    isLoadingFile = state.isLoadingKeystore,
                    onAutoToggle = viewModel::updateAutoKeystoreEnabled,
                    onSelectManualMode = viewModel::updateManualKeystoreMode,
                    onKeyAliasChange = viewModel::updateManualKeystoreAlias,
                    onStorePasswordChange = viewModel::updateManualStorePassword,
                    onKeyPasswordChange = viewModel::updateManualKeyPassword,
                    onPickKeystoreFile = {
                        keystorePicker.launch(arrayOf("*/*"))
                    },
                    onClearKeystoreFile = viewModel::clearImportedKeystore
                )

                // Three Release / Build Action Buttons: Debug APK, Release APK, Play Store AAB
                BuildTargetButtonsCard(
                    title = "Release & Build",
                    subtitle = "Files will be pushed and your chosen artifact will be compiled",
                    enabled = state.canStartBuild,
                    loadingTarget = if (state.isStartingBuild) state.startingTarget else null,
                    onSelectTarget = { target -> viewModel.startBuild(target, onBuildStarted) }
                )

                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun RepoChoiceRow(
    repo: GitHubRepo,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (repo.isPrivate) Icons.Outlined.Lock else Icons.Outlined.Public,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = repo.fullName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${if (repo.isPrivate) "Private" else "Public"} · ${repo.defaultBranch}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
