package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.AppBrandingPatcher
import com.example.core.FormatUtils
import com.example.core.KeystoreGenerator
import com.example.core.PendingBuildCache
import com.example.core.WebAppConfig
import com.example.core.WebAppProjectGenerator
import com.example.core.WebAppSource
import com.example.core.ZipProjectManager
import com.example.core.ZipValidationResult
import com.example.data.local.BuildEntity
import com.example.data.local.BuildStatus
import com.example.data.local.BuildTarget
import com.example.data.local.ProjectEntity
import com.example.data.local.StoredKeystore
import com.example.data.remote.GitHubRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BuildMode {
    ANDROID_ZIP,
    WEB_APP
}

enum class WebSourceType {
    WEB_LINK,
    HTML_FILE
}

enum class ManualKeystoreMode {
    CUSTOM_GENERATE,
    IMPORT_FILE
}

data class NewBuildUiState(
    val tokenConnected: Boolean = false,
    val buildMode: BuildMode = BuildMode.ANDROID_ZIP,
    val repos: List<GitHubRepo> = emptyList(),
    val filteredRepos: List<GitHubRepo> = emptyList(),
    val repoSearch: String = "",
    val isLoadingRepos: Boolean = false,
    val repoError: String? = null,
    val selectedRepo: GitHubRepo? = null,
    val showCreateRepo: Boolean = false,
    val newRepoName: String = "",
    val newRepoPrivate: Boolean = true,
    val isCreatingRepo: Boolean = false,
    val zipDisplayName: String = "",
    val isExtractingZip: Boolean = false,
    val zipResult: ZipValidationResult? = null,
    val webSourceType: WebSourceType = WebSourceType.WEB_LINK,
    val webUrl: String = "",
    val htmlFileName: String = "",
    val htmlFileBytes: ByteArray? = null,
    val htmlIsZip: Boolean = false,
    val isLoadingHtmlFile: Boolean = false,
    val packageName: String = "",
    val webJsEnabled: Boolean = true,
    val webAllowZoom: Boolean = false,
    val webFullscreen: Boolean = false,
    val webExternalLinks: Boolean = true,
    val webPullToRefresh: Boolean = true,
    val customProjectName: String = "",
    val versionName: String = "1.0.0",
    val versionCodeText: String = "1",
    val detectedVersionLabel: String? = null,
    val customLogoName: String = "",
    val customLogoBitmap: Bitmap? = null,
    val isLoadingLogo: Boolean = false,
    val autoKeystoreEnabled: Boolean = true,
    val manualKeystoreMode: ManualKeystoreMode = ManualKeystoreMode.CUSTOM_GENERATE,
    val manualKeystoreAlias: String = "mohasin_release",
    val manualStorePassword: String = "",
    val manualKeyPassword: String = "",
    val importedKeystoreName: String = "",
    val importedKeystoreBytes: ByteArray? = null,
    val isLoadingKeystore: Boolean = false,
    val isStartingBuild: Boolean = false,
    val startingTarget: BuildTarget? = null,
    val preselectedProjectId: Long? = null,
    val errorMessage: String? = null
) {
    val parsedVersionCode: Int
        get() = versionCodeText.toIntOrNull()?.takeIf { it >= 1 } ?: 0

    val isKeystoreConfigValid: Boolean
        get() = if (autoKeystoreEnabled) {
            true
        } else {
            when (manualKeystoreMode) {
                ManualKeystoreMode.CUSTOM_GENERATE ->
                    manualKeystoreAlias.trim().isNotBlank() && manualStorePassword.trim().length >= 6
                ManualKeystoreMode.IMPORT_FILE ->
                    importedKeystoreBytes != null &&
                        importedKeystoreBytes.isNotEmpty() &&
                        manualKeystoreAlias.trim().isNotBlank() &&
                        manualStorePassword.isNotBlank()
            }
        }

    val canStartBuild: Boolean
        get() {
            if (!tokenConnected || selectedRepo == null || isStartingBuild) return false
            if (versionName.isBlank() || parsedVersionCode < 1) return false
            if (!isKeystoreConfigValid) return false
            return when (buildMode) {
                BuildMode.ANDROID_ZIP -> zipResult?.isValid == true
                BuildMode.WEB_APP -> when (webSourceType) {
                    WebSourceType.WEB_LINK -> WebAppProjectGenerator.isValidUrl(webUrl)
                    WebSourceType.HTML_FILE -> htmlFileBytes != null && htmlFileBytes.isNotEmpty()
                }
            }
        }
}

class NewBuildViewModel(private val container: AppContainer) : ViewModel() {

    private val _uiState = MutableStateFlow(
        NewBuildUiState(
            tokenConnected = container.securePreferences.getGithubToken().isNotBlank(),
            newRepoPrivate = container.securePreferences.isDefaultRepoPrivate()
        )
    )
    val uiState: StateFlow<NewBuildUiState> = _uiState.asStateFlow()

    private var preselectedVersionApplied = false

    companion object {
        private const val MAX_HTML_UPLOAD_BYTES = 50L * 1024L * 1024L
        private const val MAX_KEYSTORE_BYTES = 2L * 1024L * 1024L
    }

    init {
        if (container.securePreferences.getGithubToken().isNotBlank()) {
            loadRepos()
        }
    }

    fun preselectProject(projectId: Long?) {
        if (projectId == null || projectId <= 0L) return
        viewModelScope.launch {
            val proj = container.projectRepository.getProject(projectId) ?: return@launch
            _uiState.update { current ->
                val shouldApplyVersion = !preselectedVersionApplied
                if (shouldApplyVersion) preselectedVersionApplied = true
                current.copy(
                    preselectedProjectId = proj.id,
                    customProjectName = current.customProjectName.ifBlank { proj.name },
                    versionName = if (shouldApplyVersion) {
                        proj.lastVersionName.ifBlank { "1.0.0" }
                    } else {
                        current.versionName
                    },
                    versionCodeText = if (shouldApplyVersion) {
                        (proj.lastVersionCode.coerceAtLeast(1) + 1).toString()
                    } else {
                        current.versionCodeText
                    }
                )
            }
            if (_uiState.value.repos.isEmpty()) {
                loadRepos(autoMatchFullName = proj.repoFullName)
            } else {
                val match = _uiState.value.repos.firstOrNull { r -> r.fullName == proj.repoFullName }
                if (match != null) {
                    _uiState.update { it.copy(selectedRepo = match) }
                }
            }
        }
    }

    fun refreshTokenState() {
        val connected = container.securePreferences.getGithubToken().isNotBlank()
        _uiState.update {
            it.copy(
                tokenConnected = connected,
                newRepoPrivate = container.securePreferences.isDefaultRepoPrivate()
            )
        }
        if (connected && _uiState.value.repos.isEmpty()) {
            loadRepos()
        }
    }

    fun loadRepos(autoMatchFullName: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRepos = true, repoError = null) }
            val result = container.gitHubClient.listRepos()
            result.onSuccess { repos ->
                val query = _uiState.value.repoSearch
                val matched = autoMatchFullName?.let { full ->
                    repos.firstOrNull { it.fullName.equals(full, ignoreCase = true) }
                }
                _uiState.update { current ->
                    current.copy(
                        repos = repos,
                        filteredRepos = filterList(repos, query),
                        isLoadingRepos = false,
                        selectedRepo = matched ?: current.selectedRepo
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingRepos = false,
                        repoError = err.message ?: "Could not load repository list."
                    )
                }
            }
        }
    }

    fun updateBuildMode(mode: BuildMode) {
        _uiState.update { it.copy(buildMode = mode, errorMessage = null) }
    }

    fun updateWebSourceType(sourceType: WebSourceType) {
        _uiState.update { it.copy(webSourceType = sourceType, errorMessage = null) }
    }

    fun updateWebUrl(url: String) {
        _uiState.update { it.copy(webUrl = url, errorMessage = null) }
    }

    fun updatePackageName(pkg: String) {
        _uiState.update { it.copy(packageName = pkg.replace(" ", "")) }
    }

    fun updateVersionName(name: String) {
        _uiState.update { it.copy(versionName = name.take(30), errorMessage = null) }
    }

    fun updateVersionCodeText(raw: String) {
        val digitsOnly = raw.filter { it.isDigit() }.take(9)
        _uiState.update { it.copy(versionCodeText = digitsOnly, errorMessage = null) }
    }

    fun incrementVersionCode() {
        _uiState.update { current ->
            val next = (current.versionCodeText.toIntOrNull() ?: 0).coerceAtLeast(0) + 1
            current.copy(versionCodeText = next.toString(), errorMessage = null)
        }
    }

    fun updateWebJsEnabled(enabled: Boolean) {
        _uiState.update { it.copy(webJsEnabled = enabled) }
    }

    fun updateWebAllowZoom(enabled: Boolean) {
        _uiState.update { it.copy(webAllowZoom = enabled) }
    }

    fun updateWebFullscreen(enabled: Boolean) {
        _uiState.update { it.copy(webFullscreen = enabled) }
    }

    fun updateWebExternalLinks(enabled: Boolean) {
        _uiState.update { it.copy(webExternalLinks = enabled) }
    }

    fun updateWebPullToRefresh(enabled: Boolean) {
        _uiState.update { it.copy(webPullToRefresh = enabled) }
    }

    fun updateRepoSearch(query: String) {
        _uiState.update {
            it.copy(
                repoSearch = query,
                filteredRepos = filterList(it.repos, query)
            )
        }
    }

    fun selectRepo(repo: GitHubRepo) {
        _uiState.update {
            it.copy(
                selectedRepo = repo,
                showCreateRepo = false,
                customProjectName = it.customProjectName.ifBlank { repo.name },
                errorMessage = null
            )
        }
    }

    fun toggleCreateRepo(show: Boolean) {
        _uiState.update { it.copy(showCreateRepo = show, repoError = null) }
    }

    fun updateNewRepoName(name: String) {
        _uiState.update { it.copy(newRepoName = name) }
    }

    fun updateNewRepoPrivate(isPrivate: Boolean) {
        _uiState.update { it.copy(newRepoPrivate = isPrivate) }
    }

    fun updateCustomProjectName(name: String) {
        _uiState.update { it.copy(customProjectName = name) }
    }

    fun onLogoSelected(uri: Uri) {
        val displayName = resolveDisplayName(uri).ifBlank { "app_logo.png" }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingLogo = true, errorMessage = null) }
            val bitmap = withContext(Dispatchers.IO) {
                AppBrandingPatcher.loadLogoBitmap(container.appContext, uri, maxDim = 1024)
            }
            if (bitmap == null) {
                _uiState.update {
                    it.copy(
                        isLoadingLogo = false,
                        errorMessage = "Could not read logo image. Please select a PNG or JPG file."
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoadingLogo = false,
                        customLogoName = displayName,
                        customLogoBitmap = bitmap
                    )
                }
            }
        }
    }

    fun clearCustomLogo() {
        _uiState.update { it.copy(customLogoName = "", customLogoBitmap = null) }
    }

    fun updateAutoKeystoreEnabled(enabled: Boolean) {
        _uiState.update { it.copy(autoKeystoreEnabled = enabled, errorMessage = null) }
    }

    fun updateManualKeystoreMode(mode: ManualKeystoreMode) {
        _uiState.update { it.copy(manualKeystoreMode = mode, errorMessage = null) }
    }

    fun updateManualKeystoreAlias(alias: String) {
        _uiState.update { it.copy(manualKeystoreAlias = alias.replace(" ", "_"), errorMessage = null) }
    }

    fun updateManualStorePassword(password: String) {
        _uiState.update { it.copy(manualStorePassword = password, errorMessage = null) }
    }

    fun updateManualKeyPassword(password: String) {
        _uiState.update { it.copy(manualKeyPassword = password, errorMessage = null) }
    }

    fun clearImportedKeystore() {
        _uiState.update {
            it.copy(importedKeystoreName = "", importedKeystoreBytes = null, errorMessage = null)
        }
    }

    fun onKeystoreFileSelected(uri: Uri) {
        val displayName = resolveDisplayName(uri).ifBlank { "keystore.jks" }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingKeystore = true, errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = container.appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var total = 0L
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            total += r
                            if (total > MAX_KEYSTORE_BYTES) {
                                throw IllegalArgumentException("Keystore file is too large (max 2 MB).")
                            }
                            out.write(buf, 0, r)
                        }
                        out.toByteArray()
                    } ?: throw IllegalArgumentException("Could not read keystore file.")
                    if (bytes.isEmpty()) {
                        throw IllegalArgumentException("Selected keystore file is empty.")
                    }
                    bytes
                }
            }
            result.onSuccess { bytes ->
                _uiState.update {
                    it.copy(
                        isLoadingKeystore = false,
                        importedKeystoreName = displayName,
                        importedKeystoreBytes = bytes,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingKeystore = false,
                        errorMessage = err.message ?: "Failed to load keystore file."
                    )
                }
            }
        }
    }

    fun onHtmlFileSelected(uri: Uri) {
        val displayName = resolveDisplayName(uri).ifBlank { "index.html" }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingHtmlFile = true, errorMessage = null) }
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = container.appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            total += r
                            if (total > MAX_HTML_UPLOAD_BYTES) {
                                throw IllegalArgumentException("File is too large (max 50 MB).")
                            }
                            out.write(buf, 0, r)
                        }
                        out.toByteArray()
                    } ?: throw IllegalArgumentException("Could not read file.")

                    if (bytes.isEmpty()) {
                        throw IllegalArgumentException("Selected file is empty.")
                    }

                    val isZipMagic = bytes.size >= 4 &&
                        bytes[0] == 0x50.toByte() &&
                        bytes[1] == 0x4B.toByte() &&
                        (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte() || bytes[2] == 0x07.toByte())
                    val isZip = isZipMagic || displayName.endsWith(".zip", ignoreCase = true)
                    if (!isZip &&
                        !displayName.endsWith(".html", ignoreCase = true) &&
                        !displayName.endsWith(".htm", ignoreCase = true)
                    ) {
                        val preview = String(bytes.take(256).toByteArray(), Charsets.UTF_8).lowercase()
                        if (!preview.contains("<html") && !preview.contains("<!doctype")) {
                            throw IllegalArgumentException("Please select an .html file or a website .zip bundle.")
                        }
                    }
                    bytes to isZip
                }
            }

            readResult.onSuccess { (bytes, isZip) ->
                val defaultName = displayName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
                _uiState.update { current ->
                    current.copy(
                        isLoadingHtmlFile = false,
                        htmlFileName = displayName,
                        htmlFileBytes = bytes,
                        htmlIsZip = isZip,
                        customProjectName = current.customProjectName.ifBlank { defaultName }
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingHtmlFile = false,
                        errorMessage = err.message ?: "Could not load HTML file."
                    )
                }
            }
        }
    }

    fun createNewRepo() {
        val raw = _uiState.value.newRepoName
        val safeName = FormatUtils.sanitizeRepoName(raw)
        if (raw.isBlank()) {
            _uiState.update { it.copy(repoError = "Enter a repository name.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingRepo = true, repoError = null) }
            val result = container.gitHubClient.createRepo(
                name = safeName,
                isPrivate = _uiState.value.newRepoPrivate,
                description = "Android project managed by Mohasin Builder"
            )
            result.onSuccess { created ->
                _uiState.update { current ->
                    val updated = listOf(created) + current.repos
                    current.copy(
                        repos = updated,
                        filteredRepos = filterList(updated, current.repoSearch),
                        selectedRepo = created,
                        showCreateRepo = false,
                        newRepoName = "",
                        customProjectName = current.customProjectName.ifBlank { created.name },
                        isCreatingRepo = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCreatingRepo = false,
                        repoError = err.message ?: "Could not create repository."
                    )
                }
            }
        }
    }

    fun onZipSelected(uri: Uri) {
        val displayName = resolveDisplayName(uri).ifBlank { "project.zip" }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    zipDisplayName = displayName,
                    isExtractingZip = true,
                    zipResult = null,
                    detectedVersionLabel = null,
                    errorMessage = null
                )
            }
            val result = ZipProjectManager.extractAndValidate(
                context = container.appContext,
                zipUri = uri,
                zipDisplayName = displayName
            )
            val detectedVersion = if (result.isValid) {
                withContext(Dispatchers.IO) {
                    AppBrandingPatcher.detectVersion(result.extractedDir)
                }
            } else {
                null
            }
            _uiState.update { current ->
                val currentCode = current.parsedVersionCode
                val useDetected = detectedVersion != null &&
                    (current.preselectedProjectId == null || detectedVersion.second > currentCode)
                current.copy(
                    isExtractingZip = false,
                    zipResult = result,
                    customProjectName = current.customProjectName.ifBlank {
                        result.detectedProjectName
                    },
                    detectedVersionLabel = detectedVersion?.let { "v${it.first} (${it.second})" },
                    versionName = if (useDetected) detectedVersion.first else current.versionName,
                    versionCodeText = if (useDetected) detectedVersion.second.toString() else current.versionCodeText,
                    errorMessage = if (!result.isValid) result.errorMessage else null
                )
            }
        }
    }

    fun startBuild(
        target: BuildTarget,
        onReady: (projectId: Long, buildId: Long) -> Unit
    ) {
        val state = _uiState.value
        val repo = state.selectedRepo
        val cleanVersionName = state.versionName.trim().ifBlank { "1.0.0" }
        val cleanVersionCode = state.parsedVersionCode

        if (repo == null) {
            _uiState.update { it.copy(errorMessage = "Please select a GitHub repository first.") }
            return
        }
        if (cleanVersionCode < 1) {
            _uiState.update { it.copy(errorMessage = "Enter a valid Version Code (1 or higher).") }
            return
        }

        if (state.buildMode == BuildMode.ANDROID_ZIP && (state.zipResult == null || !state.zipResult.isValid)) {
            _uiState.update { it.copy(errorMessage = "Please select a valid Android Gradle ZIP file.") }
            return
        }
        if (state.buildMode == BuildMode.WEB_APP) {
            when (state.webSourceType) {
                WebSourceType.WEB_LINK -> if (!WebAppProjectGenerator.isValidUrl(state.webUrl)) {
                    _uiState.update {
                        it.copy(errorMessage = "Enter a valid web URL, e.g., https://example.com")
                    }
                    return
                }
                WebSourceType.HTML_FILE -> if (state.htmlFileBytes == null || state.htmlFileBytes.isEmpty()) {
                    _uiState.update {
                        it.copy(errorMessage = "Select an HTML file or website ZIP bundle.")
                    }
                    return
                }
            }
        }

        if (!state.autoKeystoreEnabled) {
            when (state.manualKeystoreMode) {
                ManualKeystoreMode.CUSTOM_GENERATE -> {
                    if (state.manualKeystoreAlias.trim().isBlank()) {
                        _uiState.update { it.copy(errorMessage = "Enter a Key Alias for your custom keystore.") }
                        return
                    }
                    if (state.manualStorePassword.trim().length < 6) {
                        _uiState.update { it.copy(errorMessage = "Keystore password must be at least 6 characters.") }
                        return
                    }
                }
                ManualKeystoreMode.IMPORT_FILE -> {
                    if (state.importedKeystoreBytes == null || state.importedKeystoreBytes.isEmpty()) {
                        _uiState.update { it.copy(errorMessage = "Select a .jks or .keystore file to import.") }
                        return
                    }
                    if (state.manualKeystoreAlias.trim().isBlank() || state.manualStorePassword.isBlank()) {
                        _uiState.update { it.copy(errorMessage = "Enter your Key Alias and Store Password.") }
                        return
                    }
                }
            }
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(isStartingBuild = true, startingTarget = target, errorMessage = null)
            }

            val prepareResult = runCatching {
                when (state.buildMode) {
                    BuildMode.ANDROID_ZIP -> {
                        val zip = requireNotNull(state.zipResult)
                        withContext(Dispatchers.IO) {
                            AppBrandingPatcher.patchVersion(
                                projectRoot = zip.extractedDir,
                                versionName = cleanVersionName,
                                versionCode = cleanVersionCode
                            )
                            val desiredName = state.customProjectName.trim()
                            if (desiredName.isNotBlank()) {
                                AppBrandingPatcher.patchAppName(zip.extractedDir, desiredName)
                            }
                            state.customLogoBitmap?.let { bmp ->
                                AppBrandingPatcher.applyCustomLogo(zip.extractedDir, bmp)
                            }
                            val refreshedFiles = AppBrandingPatcher.rebuildFileList(zip.extractedDir)
                            zip.copy(
                                files = refreshedFiles,
                                totalBytes = refreshedFiles.sumOf { it.sizeBytes },
                                detectedProjectName = desiredName.ifBlank { zip.detectedProjectName }
                            )
                        }
                    }
                    BuildMode.WEB_APP -> {
                        val appName = state.customProjectName.trim().ifBlank { repo.name }.ifBlank { "My Web App" }
                        val source = when (state.webSourceType) {
                            WebSourceType.WEB_LINK -> WebAppSource.WebLink(state.webUrl)
                            WebSourceType.HTML_FILE -> WebAppSource.HtmlBundle(
                                displayName = state.htmlFileName,
                                bytes = requireNotNull(state.htmlFileBytes),
                                isZip = state.htmlIsZip
                            )
                        }
                        val generated = WebAppProjectGenerator.generate(
                            context = container.appContext,
                            config = WebAppConfig(
                                appName = appName,
                                packageName = state.packageName,
                                versionName = cleanVersionName,
                                versionCode = cleanVersionCode,
                                source = source,
                                enableJavaScript = state.webJsEnabled,
                                allowZoom = state.webAllowZoom,
                                fullscreen = state.webFullscreen,
                                openExternalInBrowser = state.webExternalLinks,
                                enablePullToRefresh = state.webPullToRefresh
                            )
                        )
                        val logoBmp = state.customLogoBitmap
                        if (logoBmp != null) {
                            withContext(Dispatchers.IO) {
                                AppBrandingPatcher.applyCustomLogo(generated.extractedDir, logoBmp)
                                val refreshed = AppBrandingPatcher.rebuildFileList(generated.extractedDir)
                                generated.copy(
                                    files = refreshed,
                                    totalBytes = refreshed.sumOf { it.sizeBytes }
                                )
                            }
                        } else {
                            generated
                        }
                    }
                }
            }

            val finalZip = prepareResult.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        isStartingBuild = false,
                        startingTarget = null,
                        errorMessage = err.message ?: "Failed to prepare project."
                    )
                }
                return@launch
            }

            val existing = container.projectRepository.getProjectByRepo(repo.fullName)
            val now = System.currentTimeMillis()
            val projectName = state.customProjectName.trim().ifBlank { finalZip.detectedProjectName }

            val projectId = if (existing != null) {
                container.projectRepository.updateProject(
                    existing.copy(
                        name = projectName,
                        isPrivate = repo.isPrivate,
                        defaultBranch = repo.defaultBranch,
                        lastStatus = BuildStatus.PUSHING.name,
                        lastVersionName = cleanVersionName,
                        lastVersionCode = cleanVersionCode,
                        updatedAt = now
                    )
                )
                existing.id
            } else {
                container.projectRepository.saveProject(
                    ProjectEntity(
                        name = projectName,
                        repoOwner = repo.owner.login,
                        repoName = repo.name,
                        repoFullName = repo.fullName,
                        isPrivate = repo.isPrivate,
                        defaultBranch = repo.defaultBranch,
                        lastStatus = BuildStatus.PUSHING.name,
                        lastVersionName = cleanVersionName,
                        lastVersionCode = cleanVersionCode,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }

            val manualKeystore = if (!state.autoKeystoreEnabled) {
                val safeAlias = state.manualKeystoreAlias.trim().ifBlank { "mohasin_release" }
                when (state.manualKeystoreMode) {
                    ManualKeystoreMode.CUSTOM_GENERATE -> {
                        withContext(Dispatchers.Default) {
                            KeystoreGenerator.generate(
                                appLabel = projectName,
                                alias = safeAlias,
                                customPassword = state.manualStorePassword.trim()
                            )
                        }
                    }
                    ManualKeystoreMode.IMPORT_FILE -> {
                        val storePw = state.manualStorePassword
                        val keyPw = state.manualKeyPassword.ifBlank { storePw }
                        StoredKeystore(
                            keystoreBytes = requireNotNull(state.importedKeystoreBytes),
                            storePassword = storePw,
                            keyAlias = safeAlias,
                            keyPassword = keyPw
                        )
                    }
                }
            } else {
                null
            }

            if (manualKeystore != null) {
                container.securePreferences.saveProjectKeystore(projectId, manualKeystore)
            }

            val buildId = container.projectRepository.saveBuild(
                BuildEntity(
                    projectId = projectId,
                    status = BuildStatus.PUSHING.name,
                    buildTarget = target.name,
                    versionName = cleanVersionName,
                    versionCode = cleanVersionCode,
                    stepIndex = 1,
                    stepMessage = "Starting file push for ${target.labelBn} (v$cleanVersionName)…",
                    startedAt = now
                )
            )

            container.projectRepository.getProject(projectId)?.let { proj ->
                container.projectRepository.updateProject(
                    proj.copy(
                        lastBuildId = buildId,
                        keystoreGenerated = if (manualKeystore != null) true else proj.keystoreGenerated,
                        keystoreAlias = manualKeystore?.keyAlias ?: proj.keystoreAlias,
                        updatedAt = now
                    )
                )
            }

            PendingBuildCache.put(buildId, finalZip)
            _uiState.update { it.copy(isStartingBuild = false, startingTarget = null) }
            onReady(projectId, buildId)
        }
    }

    private fun filterList(list: List<GitHubRepo>, query: String): List<GitHubRepo> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return list
        return list.filter {
            it.fullName.lowercase().contains(q) ||
                it.description.orEmpty().lowercase().contains(q)
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        return try {
            container.appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx).orEmpty() else ""
            }.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
