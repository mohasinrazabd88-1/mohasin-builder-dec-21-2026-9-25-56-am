package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.AppBrandingPatcher
import com.example.core.ManifestPermissionPatcher
import com.example.core.PendingBuildCache
import com.example.data.local.BuildEntity
import com.example.data.local.BuildStatus
import com.example.data.local.BuildTarget
import com.example.data.local.ProjectEntity
import com.example.data.remote.GitTreeEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class EditTab(val labelBn: String) {
    QUICK_EDIT("Quick Edit"),
    PERMISSIONS("Permissions"),
    CODE_FILES("Code Files")
}

enum class FileCategoryFilter(val labelBn: String) {
    ALL("All"),
    GRADLE("Gradle"),
    KOTLIN("Kotlin"),
    XML("XML"),
    MANIFEST("Manifest")
}

data class FileEditorUiState(
    val activeTab: EditTab = EditTab.QUICK_EDIT,
    val project: ProjectEntity? = null,
    val allFiles: List<GitTreeEntry> = emptyList(),
    val filteredFiles: List<GitTreeEntry> = emptyList(),
    val searchQuery: String = "",
    val categoryFilter: FileCategoryFilter = FileCategoryFilter.ALL,
    val isLoadingFiles: Boolean = false,
    // Quick App Edit fields
    val quickAppName: String = "",
    val quickVersionName: String = "1.0.0",
    val quickVersionCodeText: String = "1",
    val quickLogoName: String = "",
    val quickLogoBitmap: Bitmap? = null,
    val isLoadingLogo: Boolean = false,
    val gradlePathDetected: String? = null,
    val gradleOriginalContent: String? = null,
    val stringsPathDetected: String? = null,
    val stringsOriginalContent: String? = null,
    // Manifest Permissions fields
    val manifestPathDetected: String? = null,
    val manifestOriginalContent: String? = null,
    val manifestPermissions: List<String> = emptyList(),
    val customPermissionInput: String = "",
    val isLoadingQuickMeta: Boolean = false,
    val quickSavingTarget: BuildTarget? = null,
    // Code File Editor fields
    val selectedPath: String = "",
    val fileContent: String = "",
    val isLoadingContent: Boolean = false,
    val replacedFileName: String? = null,
    val replacedFileBytes: ByteArray? = null,
    val commitMessage: String = "",
    val rebuildAfterCommit: Boolean = true,
    val rebuildTarget: BuildTarget = BuildTarget.RELEASE_APK,
    val isCommitting: Boolean = false,
    val commitProgressText: String? = null,
    val errorMessage: String? = null,
    val successMessage: String? = null
) {
    val parsedQuickVersionCode: Int
        get() = quickVersionCodeText.toIntOrNull()?.takeIf { it >= 1 } ?: 0

    val canSaveQuickEdit: Boolean
        get() = project != null &&
            !isCommitting &&
            quickAppName.isNotBlank() &&
            quickVersionName.isNotBlank() &&
            parsedQuickVersionCode >= 1
}

class FileEditorViewModel(
    private val container: AppContainer,
    private val projectId: Long,
    initialTab: EditTab = EditTab.QUICK_EDIT,
    initialCategory: FileCategoryFilter = FileCategoryFilter.ALL
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FileEditorUiState(
            activeTab = initialTab,
            categoryFilter = initialCategory
        )
    )
    val uiState: StateFlow<FileEditorUiState> = _uiState.asStateFlow()

    init {
        loadProjectAndFiles()
    }

    fun selectTab(tab: EditTab) {
        _uiState.update { it.copy(activeTab = tab, errorMessage = null, successMessage = null) }
    }

    fun refreshRepoFiles() {
        loadProjectAndFiles()
    }

    private fun loadProjectAndFiles() {
        viewModelScope.launch {
            val proj = container.projectRepository.getProject(projectId)
            if (proj == null) {
                _uiState.update { it.copy(errorMessage = "Project not found.") }
                return@launch
            }
            _uiState.update {
                it.copy(
                    project = proj,
                    quickAppName = it.quickAppName.ifBlank { proj.name },
                    quickVersionName = proj.lastVersionName.ifBlank { "1.0.0" },
                    quickVersionCodeText = proj.lastVersionCode.coerceAtLeast(1).toString(),
                    isLoadingFiles = true,
                    isLoadingQuickMeta = true,
                    errorMessage = null
                )
            }
            val result = container.gitHubClient.listRepoFiles(
                owner = proj.repoOwner,
                repo = proj.repoName,
                branch = proj.defaultBranch
            )
            result.onSuccess { files ->
                _uiState.update {
                    it.copy(
                        allFiles = files,
                        filteredFiles = filter(files, it.searchQuery, it.categoryFilter),
                        isLoadingFiles = false
                    )
                }
                loadQuickEditMetadata(proj, files)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingFiles = false,
                        isLoadingQuickMeta = false,
                        errorMessage = err.message ?: "Could not load file list."
                    )
                }
            }
        }
    }

    private fun loadQuickEditMetadata(proj: ProjectEntity, files: List<GitTreeEntry>) {
        viewModelScope.launch {
            val gradleEntry = files.firstOrNull { it.path == "app/build.gradle.kts" }
                ?: files.firstOrNull { it.path == "app/build.gradle" }
            val stringsEntry = files.firstOrNull { it.path == "app/src/main/res/values/strings.xml" }
            val manifestEntry = files.firstOrNull { it.path == "app/src/main/AndroidManifest.xml" }
                ?: files.firstOrNull { it.path.endsWith("/src/main/AndroidManifest.xml", ignoreCase = true) }

            var gradleContent: String? = null
            var detectedVersion: Pair<String, Int>? = null
            if (gradleEntry != null) {
                gradleContent = container.gitHubClient.getFileContent(
                    owner = proj.repoOwner,
                    repo = proj.repoName,
                    path = gradleEntry.path,
                    branch = proj.defaultBranch
                ).getOrNull()?.first
                detectedVersion = gradleContent?.let { AppBrandingPatcher.parseVersionFromGradle(it) }
            }

            var stringsContent: String? = null
            var detectedAppName: String? = null
            if (stringsEntry != null) {
                stringsContent = container.gitHubClient.getFileContent(
                    owner = proj.repoOwner,
                    repo = proj.repoName,
                    path = stringsEntry.path,
                    branch = proj.defaultBranch
                ).getOrNull()?.first
                detectedAppName = stringsContent?.let { AppBrandingPatcher.parseAppNameFromXml(it) }
            }

            var manifestContent: String? = null
            var detectedPermissions: List<String> = emptyList()
            if (manifestEntry != null) {
                manifestContent = container.gitHubClient.getFileContent(
                    owner = proj.repoOwner,
                    repo = proj.repoName,
                    path = manifestEntry.path,
                    branch = proj.defaultBranch
                ).getOrNull()?.first
                detectedPermissions = manifestContent?.let {
                    ManifestPermissionPatcher.parsePermissions(it)
                }.orEmpty()
            }

            _uiState.update { current ->
                current.copy(
                    gradlePathDetected = gradleEntry?.path,
                    gradleOriginalContent = gradleContent,
                    stringsPathDetected = stringsEntry?.path,
                    stringsOriginalContent = stringsContent,
                    manifestPathDetected = manifestEntry?.path,
                    manifestOriginalContent = manifestContent,
                    manifestPermissions = detectedPermissions,
                    quickAppName = detectedAppName?.ifBlank { current.quickAppName } ?: current.quickAppName,
                    quickVersionName = detectedVersion?.first ?: current.quickVersionName,
                    quickVersionCodeText = (detectedVersion?.second ?: current.parsedQuickVersionCode.coerceAtLeast(1)).toString(),
                    isLoadingQuickMeta = false
                )
            }
        }
    }

    // ---- Quick Edit actions ----
    fun updateQuickAppName(name: String) {
        _uiState.update { it.copy(quickAppName = name, errorMessage = null, successMessage = null) }
    }

    fun updateQuickVersionName(name: String) {
        _uiState.update { it.copy(quickVersionName = name.take(30), errorMessage = null, successMessage = null) }
    }

    fun updateQuickVersionCode(raw: String) {
        val digits = raw.filter { it.isDigit() }.take(9)
        _uiState.update { it.copy(quickVersionCodeText = digits, errorMessage = null, successMessage = null) }
    }

    fun incrementQuickVersionCode() {
        _uiState.update { current ->
            val next = (current.quickVersionCodeText.toIntOrNull() ?: 0).coerceAtLeast(0) + 1
            current.copy(quickVersionCodeText = next.toString(), errorMessage = null, successMessage = null)
        }
    }

    fun onQuickLogoSelected(uri: Uri) {
        val name = resolveName(uri).ifBlank { "app_logo.png" }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingLogo = true, errorMessage = null) }
            val bmp = withContext(Dispatchers.IO) {
                AppBrandingPatcher.loadLogoBitmap(container.appContext, uri, maxDim = 1024)
            }
            if (bmp == null) {
                _uiState.update {
                    it.copy(isLoadingLogo = false, errorMessage = "Could not read logo image. Please choose a PNG or JPG.")
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoadingLogo = false,
                        quickLogoName = name,
                        quickLogoBitmap = bmp,
                        successMessage = null
                    )
                }
            }
        }
    }

    fun clearQuickLogo() {
        _uiState.update { it.copy(quickLogoName = "", quickLogoBitmap = null) }
    }

    // ---- Manifest Permission actions ----
    fun addPermission(permission: String) {
        val normalized = ManifestPermissionPatcher.normalizePermissionName(permission)
        if (!ManifestPermissionPatcher.isValidPermissionName(normalized)) {
            _uiState.update { it.copy(errorMessage = "Enter a valid permission name (e.g., CAMERA or android.permission.NFC).") }
            return
        }
        _uiState.update { current ->
            if (normalized in current.manifestPermissions) {
                current.copy(errorMessage = null)
            } else {
                current.copy(
                    manifestPermissions = current.manifestPermissions + normalized,
                    errorMessage = null,
                    successMessage = "Turned ON: ${ManifestPermissionPatcher.shortLabel(normalized)} (save below to apply)"
                )
            }
        }
    }

    fun removePermission(permission: String) {
        val normalized = ManifestPermissionPatcher.normalizePermissionName(permission)
        _uiState.update { current ->
            current.copy(
                manifestPermissions = current.manifestPermissions.filterNot { it == normalized },
                errorMessage = null,
                successMessage = "Turned OFF: ${ManifestPermissionPatcher.shortLabel(normalized)} (save below to apply)"
            )
        }
    }

    fun updateCustomPermissionInput(raw: String) {
        _uiState.update { it.copy(customPermissionInput = raw, errorMessage = null) }
    }

    fun addCustomPermission() {
        val raw = _uiState.value.customPermissionInput
        val normalized = ManifestPermissionPatcher.normalizePermissionName(raw)
        if (!ManifestPermissionPatcher.isValidPermissionName(normalized)) {
            _uiState.update { it.copy(errorMessage = "Enter a valid permission name (e.g., CAMERA or android.permission.NFC).") }
            return
        }
        _uiState.update { current ->
            val updated = if (normalized in current.manifestPermissions) {
                current.manifestPermissions
            } else {
                current.manifestPermissions + normalized
            }
            current.copy(
                manifestPermissions = updated,
                customPermissionInput = "",
                errorMessage = null,
                successMessage = "Turned ON: $normalized (save below to apply)"
            )
        }
    }

    fun saveQuickEdit(
        rebuildTarget: BuildTarget?,
        onRebuildStarted: (Long) -> Unit
    ) {
        val state = _uiState.value
        val proj = state.project ?: return
        val newName = state.quickAppName.trim()
        val newVerName = state.quickVersionName.trim().ifBlank { "1.0.0" }
        val newVerCode = state.parsedQuickVersionCode

        if (newName.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter an app name.") }
            return
        }
        if (newVerCode < 1) {
            _uiState.update { it.copy(errorMessage = "Enter a valid Version Code (1 or higher).") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCommitting = true,
                    quickSavingTarget = rebuildTarget,
                    commitProgressText = "Preparing changes…",
                    errorMessage = null,
                    successMessage = null
                )
            }

            val filesToCommit = withContext(Dispatchers.IO) {
                val map = linkedMapOf<String, ByteArray>()

                // 1. Patch app_name in strings.xml
                val stringsPath = state.stringsPathDetected
                val stringsOrig = state.stringsOriginalContent
                if (!stringsPath.isNullOrBlank() && stringsOrig != null) {
                    val patched = AppBrandingPatcher.applyAppNamePatch(stringsOrig, newName)
                    if (patched != stringsOrig) {
                        map[stringsPath] = patched.toByteArray(Charsets.UTF_8)
                    }
                }

                // 2. Patch versionName / versionCode in app/build.gradle(.kts)
                val gradlePath = state.gradlePathDetected
                val gradleOrig = state.gradleOriginalContent
                if (!gradlePath.isNullOrBlank() && gradleOrig != null) {
                    val patched = AppBrandingPatcher.applyVersionPatch(gradleOrig, newVerName, newVerCode)
                    if (patched != gradleOrig) {
                        map[gradlePath] = patched.toByteArray(Charsets.UTF_8)
                    }
                }

                // 3. Patch <uses-permission> entries in AndroidManifest.xml
                val manifestPath = state.manifestPathDetected
                val manifestOrig = state.manifestOriginalContent
                if (!manifestPath.isNullOrBlank() && manifestOrig != null) {
                    val patched = ManifestPermissionPatcher.applyChanges(manifestOrig, state.manifestPermissions)
                    if (patched != manifestOrig) {
                        map[manifestPath] = patched.toByteArray(Charsets.UTF_8)
                    }
                }

                // 4. Generate launcher icon PNGs & adaptive icon if user picked a new logo
                val logoBmp = state.quickLogoBitmap
                if (logoBmp != null) {
                    val tempRoot = File(container.appContext.cacheDir, "icon_patch_${System.currentTimeMillis()}")
                    try {
                        AppBrandingPatcher.applyCustomLogo(tempRoot, logoBmp)
                        AppBrandingPatcher.rebuildFileList(tempRoot).forEach { generated ->
                            map[generated.relativePath] = generated.file.readBytes()
                        }
                    } finally {
                        tempRoot.deleteRecursively()
                    }
                }
                map
            }

            // If no repo files changed but user tapped a Rebuild button, just dispatch rebuild directly
            if (filesToCommit.isEmpty()) {
                if (rebuildTarget != null) {
                    val now = System.currentTimeMillis()
                    val latest = container.projectRepository.getProject(proj.id) ?: proj
                    val newBuildId = container.projectRepository.saveBuild(
                        BuildEntity(
                            projectId = proj.id,
                            commitSha = latest.lastCommitSha,
                            status = BuildStatus.BUILDING.name,
                            buildTarget = rebuildTarget.name,
                            versionName = newVerName,
                            versionCode = newVerCode,
                            stepIndex = 4,
                            stepMessage = "Starting ${rebuildTarget.labelBn} (v$newVerName) build…",
                            startedAt = now
                        )
                    )
                    container.projectRepository.updateProject(
                        latest.copy(
                            name = newName,
                            lastVersionName = newVerName,
                            lastVersionCode = newVerCode,
                            lastStatus = BuildStatus.BUILDING.name,
                            lastBuildId = newBuildId,
                            updatedAt = now
                        )
                    )
                    PendingBuildCache.markNeedsDispatch(newBuildId)
                    _uiState.update { it.copy(isCommitting = false, quickSavingTarget = null, commitProgressText = null) }
                    onRebuildStarted(newBuildId)
                } else {
                    _uiState.update {
                        it.copy(
                            isCommitting = false,
                            quickSavingTarget = null,
                            commitProgressText = null,
                            successMessage = "No new changes — everything is already up to date."
                        )
                    }
                }
                return@launch
            }

            val commitMsg = "Edit app branding/version v$newVerName ($newVerCode) via Mohasin Builder"
            val commitRes = container.gitHubClient.commitMultipleFiles(
                owner = proj.repoOwner,
                repo = proj.repoName,
                branch = proj.defaultBranch,
                files = filesToCommit,
                commitMessage = commitMsg
            ) { done, total, path ->
                _uiState.update {
                    it.copy(commitProgressText = "Uploading ($done/$total): ${path.substringAfterLast('/')}")
                }
            }

            commitRes.onSuccess { newSha ->
                val now = System.currentTimeMillis()
                val latest = container.projectRepository.getProject(proj.id) ?: proj
                val updatedGradle = state.gradleOriginalContent?.let {
                    AppBrandingPatcher.applyVersionPatch(it, newVerName, newVerCode)
                }
                val updatedStrings = state.stringsOriginalContent?.let {
                    AppBrandingPatcher.applyAppNamePatch(it, newName)
                }
                val updatedManifest = state.manifestOriginalContent?.let {
                    ManifestPermissionPatcher.applyChanges(it, state.manifestPermissions)
                }
                if (rebuildTarget != null) {
                    val newBuildId = container.projectRepository.saveBuild(
                        BuildEntity(
                            projectId = proj.id,
                            commitSha = newSha,
                            status = BuildStatus.BUILDING.name,
                            buildTarget = rebuildTarget.name,
                            versionName = newVerName,
                            versionCode = newVerCode,
                            stepIndex = 4,
                            stepMessage = "Starting ${rebuildTarget.labelBn} (v$newVerName) build…",
                            startedAt = now
                        )
                    )
                    container.projectRepository.updateProject(
                        latest.copy(
                            name = newName,
                            lastCommitSha = newSha,
                            lastVersionName = newVerName,
                            lastVersionCode = newVerCode,
                            lastStatus = BuildStatus.BUILDING.name,
                            lastBuildId = newBuildId,
                            updatedAt = now
                        )
                    )
                    PendingBuildCache.markNeedsDispatch(newBuildId)
                    _uiState.update {
                        it.copy(
                            isCommitting = false,
                            quickSavingTarget = null,
                            commitProgressText = null,
                            gradleOriginalContent = updatedGradle,
                            stringsOriginalContent = updatedStrings,
                            manifestOriginalContent = updatedManifest,
                            quickLogoBitmap = null,
                            quickLogoName = "",
                            successMessage = "Changes & permissions saved, and ${rebuildTarget.labelBn} build started!"
                        )
                    }
                    onRebuildStarted(newBuildId)
                } else {
                    container.projectRepository.updateProject(
                        latest.copy(
                            name = newName,
                            lastCommitSha = newSha,
                            lastVersionName = newVerName,
                            lastVersionCode = newVerCode,
                            updatedAt = now
                        )
                    )
                    _uiState.update {
                        it.copy(
                            isCommitting = false,
                            quickSavingTarget = null,
                            commitProgressText = null,
                            gradleOriginalContent = updatedGradle,
                            stringsOriginalContent = updatedStrings,
                            manifestOriginalContent = updatedManifest,
                            quickLogoBitmap = null,
                            quickLogoName = "",
                            successMessage = "All changes saved to GitHub!"
                        )
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCommitting = false,
                        quickSavingTarget = null,
                        commitProgressText = null,
                        errorMessage = err.message ?: "Could not save changes."
                    )
                }
            }
        }
    }

    // ---- Code File Editor actions ----
    fun updateSearch(query: String) {
        _uiState.update {
            it.copy(
                searchQuery = query,
                filteredFiles = filter(it.allFiles, query, it.categoryFilter)
            )
        }
    }

    fun updateCategoryFilter(category: FileCategoryFilter) {
        _uiState.update {
            it.copy(
                categoryFilter = category,
                filteredFiles = filter(it.allFiles, it.searchQuery, category)
            )
        }
    }

    fun updateRebuildTarget(target: BuildTarget) {
        _uiState.update { it.copy(rebuildTarget = target) }
    }

    fun selectFile(path: String) {
        val proj = _uiState.value.project ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedPath = path,
                    isLoadingContent = true,
                    replacedFileBytes = null,
                    replacedFileName = null,
                    commitMessage = "Update $path",
                    errorMessage = null,
                    successMessage = null
                )
            }
            val result = container.gitHubClient.getFileContent(
                owner = proj.repoOwner,
                repo = proj.repoName,
                path = path,
                branch = proj.defaultBranch
            )
            result.onSuccess { (text, _) ->
                _uiState.update {
                    it.copy(
                        fileContent = text,
                        isLoadingContent = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingContent = false,
                        errorMessage = err.message ?: "Could not read file."
                    )
                }
            }
        }
    }

    fun updateContent(newText: String) {
        _uiState.update { it.copy(fileContent = newText) }
    }

    fun updateCommitMessage(msg: String) {
        _uiState.update { it.copy(commitMessage = msg) }
    }

    fun updateRebuildToggle(enabled: Boolean) {
        _uiState.update { it.copy(rebuildAfterCommit = enabled) }
    }

    fun clearSelectedFile() {
        _uiState.update {
            it.copy(
                selectedPath = "",
                fileContent = "",
                replacedFileBytes = null,
                replacedFileName = null,
                errorMessage = null,
                successMessage = null
            )
        }
    }

    fun onReplacementFilePicked(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val name = resolveName(uri)
                val bytes = container.appContext.contentResolver.openInputStream(uri)?.use {
                    it.readBytes()
                } ?: throw IllegalStateException("Could not read file")
                Pair(name, bytes)
            }.onSuccess { (name, bytes) ->
                val isText = bytes.size < 250_000 && bytes.none { it == 0.toByte() }
                _uiState.update {
                    it.copy(
                        replacedFileName = name,
                        replacedFileBytes = bytes,
                        fileContent = if (isText) String(bytes, Charsets.UTF_8) else it.fileContent,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Failed to load file.") }
            }
        }
    }

    fun commitFile(onRebuildStarted: (Long) -> Unit) {
        val state = _uiState.value
        val proj = state.project ?: return
        val path = state.selectedPath.trim().trimStart('/')
        if (path.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please select a file path.") }
            return
        }
        val bytes = state.replacedFileBytes ?: state.fileContent.toByteArray(Charsets.UTF_8)
        val message = state.commitMessage.trim().ifBlank { "Update $path via Mohasin Builder" }

        viewModelScope.launch {
            _uiState.update { it.copy(isCommitting = true, errorMessage = null, successMessage = null) }
            val result = container.gitHubClient.commitSingleFile(
                owner = proj.repoOwner,
                repo = proj.repoName,
                branch = proj.defaultBranch,
                path = path,
                contentBytes = bytes,
                commitMessage = message
            )
            result.onSuccess { newSha ->
                val now = System.currentTimeMillis()
                val latest = container.projectRepository.getProject(proj.id) ?: proj
                container.projectRepository.updateProject(
                    latest.copy(lastCommitSha = newSha, updatedAt = now)
                )
                if (state.rebuildAfterCommit) {
                    val target = state.rebuildTarget
                    val newBuildId = container.projectRepository.saveBuild(
                        BuildEntity(
                            projectId = proj.id,
                            commitSha = newSha,
                            status = BuildStatus.BUILDING.name,
                            buildTarget = target.name,
                            versionName = latest.lastVersionName,
                            versionCode = latest.lastVersionCode,
                            stepIndex = 4,
                            stepMessage = "Starting ${target.labelBn} build…",
                            startedAt = now
                        )
                    )
                    container.projectRepository.updateProject(
                        latest.copy(
                            lastCommitSha = newSha,
                            lastStatus = BuildStatus.BUILDING.name,
                            lastBuildId = newBuildId,
                            updatedAt = now
                        )
                    )
                    PendingBuildCache.markNeedsDispatch(newBuildId)
                    _uiState.update {
                        it.copy(
                            isCommitting = false,
                            successMessage = "File committed and rebuild started!"
                        )
                    }
                    onRebuildStarted(newBuildId)
                } else {
                    _uiState.update {
                        it.copy(
                            isCommitting = false,
                            successMessage = "$path committed successfully!"
                        )
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCommitting = false,
                        errorMessage = err.message ?: "Commit failed."
                    )
                }
            }
        }
    }

    private fun filter(
        list: List<GitTreeEntry>,
        query: String,
        category: FileCategoryFilter
    ): List<GitTreeEntry> {
        val q = query.trim().lowercase()
        return list.filter { entry ->
            val p = entry.path.lowercase()
            val matchCat = when (category) {
                FileCategoryFilter.ALL -> true
                FileCategoryFilter.GRADLE -> p.endsWith(".gradle") || p.endsWith(".gradle.kts") || p.endsWith(".properties") || p.endsWith(".toml")
                FileCategoryFilter.KOTLIN -> p.endsWith(".kt") || p.endsWith(".java")
                FileCategoryFilter.XML -> p.endsWith(".xml")
                FileCategoryFilter.MANIFEST -> p.endsWith("androidmanifest.xml")
            }
            val matchQuery = q.isEmpty() || p.contains(q)
            matchCat && matchQuery
        }
    }

    private fun resolveName(uri: Uri): String {
        return try {
            container.appContext.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx).orEmpty() else "replacement"
            } ?: "replacement"
        } catch (_: Exception) {
            "replacement"
        }
    }
}
