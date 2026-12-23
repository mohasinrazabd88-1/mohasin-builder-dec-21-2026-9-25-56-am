package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.ApkManifestPatch
import com.example.core.AppUpdateHelper
import com.example.core.DirectApkEditorService
import com.example.core.LoadedApkInfo
import com.example.core.ManifestPermissionPatcher
import com.example.core.OfflineApkBuildRequest
import com.example.core.OfflineBuildEngine
import com.example.core.OfflineBuildKind
import com.example.core.OfflineBuildLogEntry
import com.example.core.OfflineBuildRecord
import com.example.core.OfflineKeystoreChoice
import com.example.core.OfflineProjectZipRequest
import com.example.core.OfflineWebAssetBundle
import com.example.core.SplitApkInstaller
import com.example.core.WebAppConfig
import com.example.core.WebAppProjectGenerator
import com.example.core.WebAppSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class OfflineTab(val label: String) {
    BUILD_APK("Build APK"),
    PROJECT_ZIP("Project ZIP"),
    SAVED_BUILDS("Saved")
}

data class OfflineBuilderUiState(
    val selectedTab: OfflineTab = OfflineTab.BUILD_APK,
    // APK Rebuild & Sign tab
    val isImportingApk: Boolean = false,
    val loadedApk: LoadedApkInfo? = null,
    val appLabelInput: String = "",
    val packageNameInput: String = "",
    val versionNameInput: String = "",
    val versionCodeInput: String = "",
    val debuggableEnabled: Boolean = false,
    val permissions: List<String> = emptyList(),
    val showPermissionsEditor: Boolean = false,
    val permSearchQuery: String = "",
    val permSelectedCategory: String = "All",
    val customPermInput: String = "",
    val replacementIcon: Bitmap? = null,
    val replacementIconName: String = "",
    val apkWebAsset: OfflineWebAssetBundle? = null,
    val isLoadingApkAsset: Boolean = false,
    // Keystore config (shared with both tabs)
    val autoKeystoreEnabled: Boolean = true,
    val manualKeystoreMode: ManualKeystoreMode = ManualKeystoreMode.CUSTOM_GENERATE,
    val manualKeystoreAlias: String = "mohasin_offline",
    val manualStorePassword: String = "",
    val manualKeyPassword: String = "",
    val importedKeystoreName: String = "",
    val importedKeystoreBytes: ByteArray? = null,
    val isLoadingKeystore: Boolean = false,
    // Offline Project ZIP tab
    val zipAppName: String = "",
    val zipPackageName: String = "",
    val zipVersionName: String = "1.0.0",
    val zipVersionCode: String = "1",
    val zipSourceType: WebSourceType = WebSourceType.HTML_FILE,
    val zipWebUrl: String = "",
    val zipHtmlAsset: OfflineWebAssetBundle? = null,
    val isLoadingZipHtml: Boolean = false,
    val zipJsEnabled: Boolean = true,
    val zipAllowZoom: Boolean = false,
    val zipFullscreen: Boolean = false,
    val zipPullToRefresh: Boolean = true,
    val zipExternalLinks: Boolean = true,
    val zipIcon: Bitmap? = null,
    val zipIconName: String = "",
    val zipIncludeKeystore: Boolean = true,
    // Build execution & output
    val isBuilding: Boolean = false,
    val progressStep: String = "",
    val progressFraction: Float = 0f,
    val buildLogs: List<OfflineBuildLogEntry> = emptyList(),
    val lastResult: OfflineBuildRecord? = null,
    // Saved history
    val savedBuilds: List<OfflineBuildRecord> = emptyList(),
    val isLoadingHistory: Boolean = false,
    val pendingExportRecord: OfflineBuildRecord? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null
) {
    val isKeystoreValid: Boolean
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

    val canBuildApk: Boolean
        get() = loadedApk != null && !isBuilding && isKeystoreValid

    val canGenerateProjectZip: Boolean
        get() {
            if (isBuilding) return false
            if (zipAppName.trim().isBlank() || zipVersionName.trim().isBlank()) return false
            if ((zipVersionCode.toIntOrNull() ?: 0) < 1) return false
            if (zipIncludeKeystore && !isKeystoreValid) return false
            return when (zipSourceType) {
                WebSourceType.HTML_FILE -> zipHtmlAsset != null
                WebSourceType.WEB_LINK -> WebAppProjectGenerator.isValidUrl(zipWebUrl)
            }
        }
}

/**
 * Completely standalone offline ViewModel with ZERO network / GitHub / API calls.
 */
class OfflineBuilderViewModel(
    private val container: AppContainer,
    initialTab: OfflineTab = OfflineTab.BUILD_APK
) : ViewModel() {

    private val _uiState = MutableStateFlow(OfflineBuilderUiState(selectedTab = initialTab))
    val uiState: StateFlow<OfflineBuilderUiState> = _uiState.asStateFlow()

    init {
        refreshHistory()
    }

    fun selectTab(tab: OfflineTab) {
        _uiState.update { it.copy(selectedTab = tab, errorMessage = null, infoMessage = null) }
        if (tab == OfflineTab.SAVED_BUILDS) {
            refreshHistory()
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun refreshHistory() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingHistory = true) }
            val list = OfflineBuildEngine.loadHistory(container.appContext)
            _uiState.update { it.copy(savedBuilds = list, isLoadingHistory = false) }
        }
    }

    // ---- Base APK import & manifest editing ----

    fun importBaseApk(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingApk = true, errorMessage = null, infoMessage = null, lastResult = null) }
            try {
                val info = DirectApkEditorService.importApk(container.appContext, uri)
                val m = info.manifestInfo
                _uiState.update {
                    it.copy(
                        isImportingApk = false,
                        loadedApk = info,
                        appLabelInput = m.appLabel.orEmpty(),
                        packageNameInput = m.packageName,
                        versionNameInput = m.versionName.takeIf { v -> !v.startsWith("@res/") }.orEmpty(),
                        versionCodeInput = m.versionCode.takeIf { c -> c > 0 }?.toString().orEmpty(),
                        debuggableEnabled = m.debuggable,
                        permissions = m.permissions,
                        replacementIcon = null,
                        replacementIconName = "",
                        infoMessage = "Loaded ${info.displayName} offline — ready to customize & sign."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isImportingApk = false,
                        errorMessage = e.message ?: "Failed to read the selected APK file."
                    )
                }
            }
        }
    }

    fun clearLoadedApk() {
        _uiState.update {
            it.copy(
                loadedApk = null,
                appLabelInput = "",
                packageNameInput = "",
                versionNameInput = "",
                versionCodeInput = "",
                debuggableEnabled = false,
                permissions = emptyList(),
                replacementIcon = null,
                replacementIconName = "",
                apkWebAsset = null,
                showPermissionsEditor = false,
                lastResult = null
            )
        }
    }

    fun updateAppLabel(v: String) = _uiState.update { it.copy(appLabelInput = v) }
    fun updatePackageName(v: String) = _uiState.update { it.copy(packageNameInput = v) }
    fun updateVersionName(v: String) = _uiState.update { it.copy(versionNameInput = v) }
    fun updateVersionCode(v: String) = _uiState.update { it.copy(versionCodeInput = v.filter(Char::isDigit)) }
    fun updateDebuggable(v: Boolean) = _uiState.update { it.copy(debuggableEnabled = v) }
    fun togglePermissionsEditor() = _uiState.update { it.copy(showPermissionsEditor = !it.showPermissionsEditor) }
    fun updatePermSearch(v: String) = _uiState.update { it.copy(permSearchQuery = v) }
    fun updatePermCategory(v: String) = _uiState.update { it.copy(permSelectedCategory = v) }
    fun updateCustomPermInput(v: String) = _uiState.update { it.copy(customPermInput = v) }

    fun togglePermission(permissionName: String, turnOn: Boolean) {
        _uiState.update { state ->
            val updated = if (turnOn) {
                (state.permissions + permissionName).distinct()
            } else {
                state.permissions.filterNot { it == permissionName }
            }
            state.copy(permissions = updated)
        }
    }

    fun addCustomPermission() {
        val normalized = ManifestPermissionPatcher.normalizePermissionName(_uiState.value.customPermInput)
        if (!ManifestPermissionPatcher.isValidPermissionName(normalized)) {
            _uiState.update { it.copy(errorMessage = "Enter a valid permission name, e.g. NFC or android.permission.NFC.") }
            return
        }
        _uiState.update {
            it.copy(
                permissions = (it.permissions + normalized).distinct(),
                customPermInput = "",
                errorMessage = null,
                infoMessage = "Added $normalized"
            )
        }
    }

    fun onApkIconSelected(uri: Uri) {
        viewModelScope.launch {
            val bmp = DirectApkEditorService.decodeBitmap(container.appContext, uri)
            val name = resolveDisplayName(uri) ?: "icon.png"
            if (bmp != null) {
                _uiState.update { it.copy(replacementIcon = bmp, replacementIconName = name, errorMessage = null) }
            } else {
                _uiState.update { it.copy(errorMessage = "Could not load selected icon image.") }
            }
        }
    }

    fun clearApkIcon() = _uiState.update { it.copy(replacementIcon = null, replacementIconName = "") }

    fun onApkWebAssetSelected(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingApkAsset = true, errorMessage = null) }
            try {
                val bundle = readWebAssetBundle(uri)
                _uiState.update {
                    it.copy(
                        isLoadingApkAsset = false,
                        apkWebAsset = bundle,
                        infoMessage = "Web asset ready: ${bundle.displayName}"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingApkAsset = false,
                        errorMessage = e.message ?: "Could not read web asset file."
                    )
                }
            }
        }
    }

    fun clearApkWebAsset() = _uiState.update { it.copy(apkWebAsset = null) }

    // ---- Shared Keystore Controls ----

    fun updateAutoKeystoreEnabled(enabled: Boolean) =
        _uiState.update { it.copy(autoKeystoreEnabled = enabled, errorMessage = null) }

    fun updateManualKeystoreMode(mode: ManualKeystoreMode) =
        _uiState.update { it.copy(manualKeystoreMode = mode, errorMessage = null) }

    fun updateManualKeystoreAlias(alias: String) =
        _uiState.update { it.copy(manualKeystoreAlias = alias) }

    fun updateManualStorePassword(password: String) =
        _uiState.update { it.copy(manualStorePassword = password) }

    fun updateManualKeyPassword(password: String) =
        _uiState.update { it.copy(manualKeyPassword = password) }

    fun clearImportedKeystore() =
        _uiState.update { it.copy(importedKeystoreName = "", importedKeystoreBytes = null) }

    fun onKeystoreFileSelected(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingKeystore = true, errorMessage = null) }
            try {
                val (name, bytes) = withContext(Dispatchers.IO) {
                    val fileName = resolveDisplayName(uri) ?: "custom.jks"
                    val data = container.appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Could not read keystore file.")
                    require(data.isNotEmpty()) { "Keystore file is empty." }
                    require(data.size <= MAX_KEYSTORE_BYTES) { "Keystore file is too large (max 2 MB)." }
                    fileName to data
                }
                _uiState.update {
                    it.copy(
                        isLoadingKeystore = false,
                        importedKeystoreName = name,
                        importedKeystoreBytes = bytes,
                        manualKeystoreMode = ManualKeystoreMode.IMPORT_FILE,
                        autoKeystoreEnabled = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingKeystore = false,
                        errorMessage = e.message ?: "Failed to load keystore file."
                    )
                }
            }
        }
    }

    // ---- Offline Project ZIP Controls ----

    fun updateZipAppName(v: String) = _uiState.update { it.copy(zipAppName = v) }
    fun updateZipPackageName(v: String) = _uiState.update { it.copy(zipPackageName = v) }
    fun updateZipVersionName(v: String) = _uiState.update { it.copy(zipVersionName = v) }
    fun updateZipVersionCode(v: String) = _uiState.update { it.copy(zipVersionCode = v.filter(Char::isDigit)) }
    fun updateZipSourceType(type: WebSourceType) = _uiState.update { it.copy(zipSourceType = type) }
    fun updateZipWebUrl(v: String) = _uiState.update { it.copy(zipWebUrl = v) }
    fun updateZipJsEnabled(v: Boolean) = _uiState.update { it.copy(zipJsEnabled = v) }
    fun updateZipAllowZoom(v: Boolean) = _uiState.update { it.copy(zipAllowZoom = v) }
    fun updateZipFullscreen(v: Boolean) = _uiState.update { it.copy(zipFullscreen = v) }
    fun updateZipPullToRefresh(v: Boolean) = _uiState.update { it.copy(zipPullToRefresh = v) }
    fun updateZipExternalLinks(v: Boolean) = _uiState.update { it.copy(zipExternalLinks = v) }
    fun updateZipIncludeKeystore(v: Boolean) = _uiState.update { it.copy(zipIncludeKeystore = v) }

    fun onZipHtmlSelected(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingZipHtml = true, errorMessage = null) }
            try {
                val bundle = readWebAssetBundle(uri)
                _uiState.update {
                    it.copy(
                        isLoadingZipHtml = false,
                        zipHtmlAsset = bundle,
                        zipAppName = it.zipAppName.ifBlank { bundle.displayName.substringBeforeLast('.') }
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingZipHtml = false,
                        errorMessage = e.message ?: "Could not load HTML or website ZIP."
                    )
                }
            }
        }
    }

    fun clearZipHtml() = _uiState.update { it.copy(zipHtmlAsset = null) }

    fun onZipIconSelected(uri: Uri) {
        viewModelScope.launch {
            val bmp = DirectApkEditorService.decodeBitmap(container.appContext, uri)
            val name = resolveDisplayName(uri) ?: "icon.png"
            if (bmp != null) {
                _uiState.update { it.copy(zipIcon = bmp, zipIconName = name) }
            } else {
                _uiState.update { it.copy(errorMessage = "Could not decode selected icon image.") }
            }
        }
    }

    fun clearZipIcon() = _uiState.update { it.copy(zipIcon = null, zipIconName = "") }

    // ---- Build Actions (100% Offline) ----

    fun startOfflineApkBuild() {
        val state = _uiState.value
        val loaded = state.loadedApk ?: return
        if (state.isBuilding) return
        val ksChoice = resolveKeystoreChoice(state) ?: return

        val patch = ApkManifestPatch(
            appLabel = state.appLabelInput.trim().takeIf { it.isNotBlank() },
            versionName = state.versionNameInput.trim().takeIf { it.isNotBlank() },
            versionCode = state.versionCodeInput.toIntOrNull()?.takeIf { it > 0 },
            packageName = state.packageNameInput.trim().takeIf { it.isNotBlank() },
            debuggable = state.debuggableEnabled,
            permissions = state.permissions
        )

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBuilding = true,
                    progressStep = "Starting offline APK build…",
                    progressFraction = 0.04f,
                    buildLogs = emptyList(),
                    lastResult = null,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            try {
                val result = OfflineBuildEngine.buildOfflineApk(
                    context = container.appContext,
                    securePreferences = container.securePreferences,
                    request = OfflineApkBuildRequest(
                        loadedApk = loaded,
                        manifestPatch = patch,
                        replacementIcon = state.replacementIcon,
                        webAssetBundle = state.apkWebAsset,
                        keystoreChoice = ksChoice
                    ),
                    onProgress = { step, frac, log ->
                        _uiState.update { cur ->
                            cur.copy(
                                progressStep = step,
                                progressFraction = frac,
                                buildLogs = (cur.buildLogs + log).takeLast(120)
                            )
                        }
                    }
                )
                val updatedHistory = OfflineBuildEngine.loadHistory(container.appContext)
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        progressFraction = 1f,
                        progressStep = "Build complete!",
                        lastResult = result.record,
                        savedBuilds = updatedHistory,
                        infoMessage = "Offline signed APK built and saved: ${result.record.fileName}"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        progressStep = "Build failed",
                        errorMessage = e.message ?: "Offline APK build failed."
                    )
                }
            }
        }
    }

    fun startOfflineProjectZipBuild() {
        val state = _uiState.value
        if (state.isBuilding) return
        val ksChoice = if (state.zipIncludeKeystore) {
            resolveKeystoreChoice(state) ?: return
        } else {
            OfflineKeystoreChoice.Automatic
        }

        val source: WebAppSource = when (state.zipSourceType) {
            WebSourceType.HTML_FILE -> {
                val asset = state.zipHtmlAsset ?: run {
                    _uiState.update { it.copy(errorMessage = "Choose an HTML file or website ZIP first.") }
                    return
                }
                WebAppSource.HtmlBundle(asset.displayName, asset.bytes, asset.isZip)
            }
            WebSourceType.WEB_LINK -> {
                if (!WebAppProjectGenerator.isValidUrl(state.zipWebUrl)) {
                    _uiState.update { it.copy(errorMessage = "Enter a valid website URL.") }
                    return
                }
                WebAppSource.WebLink(state.zipWebUrl)
            }
        }

        val config = WebAppConfig(
            appName = state.zipAppName.trim().ifBlank { "My Offline App" },
            packageName = state.zipPackageName.trim(),
            versionName = state.zipVersionName.trim().ifBlank { "1.0.0" },
            versionCode = state.zipVersionCode.toIntOrNull()?.coerceAtLeast(1) ?: 1,
            source = source,
            enableJavaScript = state.zipJsEnabled,
            allowZoom = state.zipAllowZoom,
            fullscreen = state.zipFullscreen,
            openExternalInBrowser = state.zipExternalLinks,
            enablePullToRefresh = state.zipPullToRefresh
        )

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBuilding = true,
                    progressStep = "Generating offline project…",
                    progressFraction = 0.08f,
                    buildLogs = emptyList(),
                    lastResult = null,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            try {
                val result = OfflineBuildEngine.buildOfflineProjectZip(
                    context = container.appContext,
                    request = OfflineProjectZipRequest(
                        webAppConfig = config,
                        customIcon = state.zipIcon,
                        includeKeystore = state.zipIncludeKeystore,
                        keystoreChoice = ksChoice
                    ),
                    onProgress = { step, frac, log ->
                        _uiState.update { cur ->
                            cur.copy(
                                progressStep = step,
                                progressFraction = frac,
                                buildLogs = (cur.buildLogs + log).takeLast(120)
                            )
                        }
                    }
                )
                val updatedHistory = OfflineBuildEngine.loadHistory(container.appContext)
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        progressFraction = 1f,
                        progressStep = "Project ZIP ready!",
                        lastResult = result.record,
                        savedBuilds = updatedHistory,
                        infoMessage = "Offline project ZIP saved: ${result.record.fileName}"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        progressStep = "Packaging failed",
                        errorMessage = e.message ?: "Failed to generate offline project ZIP."
                    )
                }
            }
        }
    }

    // ---- Output Actions ----

    fun installRecord(record: OfflineBuildRecord) {
        if (record.kind != OfflineBuildKind.APK) return
        val file = File(record.filePath)
        if (!file.exists()) {
            _uiState.update { it.copy(errorMessage = "File not found. Refresh saved builds.") }
            return
        }
        val launched = AppUpdateHelper.launchApkInstaller(container.appContext, file)
        if (!launched) {
            _uiState.update { it.copy(errorMessage = "Could not open Android package installer.") }
        }
    }

    fun shareRecord(record: OfflineBuildRecord) {
        val file = File(record.filePath)
        if (!file.exists()) {
            _uiState.update { it.copy(errorMessage = "File not found on disk.") }
            return
        }
        if (!SplitApkInstaller.shareLocalFile(container.appContext, file)) {
            _uiState.update { it.copy(errorMessage = "Could not share ${record.fileName}.") }
        }
    }

    fun markRecordForExport(record: OfflineBuildRecord) {
        _uiState.update { it.copy(pendingExportRecord = record) }
    }

    fun exportPendingRecord(destUri: Uri) {
        val rec = _uiState.value.pendingExportRecord ?: return
        _uiState.update { it.copy(pendingExportRecord = null) }
        viewModelScope.launch {
            try {
                DirectApkEditorService.copyFileToUri(container.appContext, File(rec.filePath), destUri)
                _uiState.update { it.copy(infoMessage = "Saved ${rec.fileName} successfully.") }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Failed to export file.") }
            }
        }
    }

    fun deleteRecord(record: OfflineBuildRecord) {
        viewModelScope.launch {
            OfflineBuildEngine.deleteRecord(container.appContext, record)
            val list = OfflineBuildEngine.loadHistory(container.appContext)
            _uiState.update {
                it.copy(
                    savedBuilds = list,
                    lastResult = if (it.lastResult?.id == record.id) null else it.lastResult,
                    infoMessage = "Deleted ${record.fileName}"
                )
            }
        }
    }

    // ---- Helpers ----

    private fun resolveKeystoreChoice(state: OfflineBuilderUiState): OfflineKeystoreChoice? {
        if (state.autoKeystoreEnabled) return OfflineKeystoreChoice.Automatic
        return when (state.manualKeystoreMode) {
            ManualKeystoreMode.CUSTOM_GENERATE -> {
                if (state.manualKeystoreAlias.trim().isBlank()) {
                    _uiState.update { it.copy(errorMessage = "Enter a Key Alias for manual keystore generation.") }
                    null
                } else if (state.manualStorePassword.trim().length < 6) {
                    _uiState.update { it.copy(errorMessage = "Keystore password must be at least 6 characters.") }
                    null
                } else {
                    OfflineKeystoreChoice.CustomGenerate(
                        alias = state.manualKeystoreAlias.trim(),
                        password = state.manualStorePassword.trim()
                    )
                }
            }
            ManualKeystoreMode.IMPORT_FILE -> {
                val bytes = state.importedKeystoreBytes
                if (bytes == null || bytes.isEmpty()) {
                    _uiState.update { it.copy(errorMessage = "Select a .jks or .keystore file first.") }
                    null
                } else if (state.manualKeystoreAlias.trim().isBlank() || state.manualStorePassword.isBlank()) {
                    _uiState.update { it.copy(errorMessage = "Enter Key Alias and Store Password for the imported keystore.") }
                    null
                } else {
                    OfflineKeystoreChoice.ImportedFile(
                        bytes = bytes,
                        alias = state.manualKeystoreAlias.trim(),
                        storePassword = state.manualStorePassword,
                        keyPassword = state.manualKeyPassword.ifBlank { state.manualStorePassword }
                    )
                }
            }
        }
    }

    private suspend fun readWebAssetBundle(uri: Uri): OfflineWebAssetBundle = withContext(Dispatchers.IO) {
        val name = resolveDisplayName(uri) ?: "index.html"
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in setOf("apk", "apks", "xapk", "apkm", "aab")) {
            throw IllegalArgumentException(
                "\"$name\" is an app package (.${ext}), not an HTML file or website ZIP. Switch to the \"Build APK\" tab to rebuild & sign an APK offline."
            )
        }
        val bytes = container.appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Could not open selected file.")
        require(bytes.isNotEmpty()) { "Selected file is empty." }
        require(bytes.size <= MAX_ASSET_FILE_BYTES) { "File is too large (max 60 MB)." }
        val looksLikeZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
        if (ext !in setOf("html", "htm", "zip") && !looksLikeZip) {
            throw IllegalArgumentException("Please select an index.html file or a valid website .zip archive.")
        }
        val isZip = ext == "zip" || looksLikeZip
        OfflineWebAssetBundle(displayName = name, bytes = bytes, isZip = isZip)
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        container.appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    companion object {
        private const val MAX_KEYSTORE_BYTES = 2 * 1024 * 1024
        private const val MAX_ASSET_FILE_BYTES = 60 * 1024 * 1024
    }
}
