package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.ApkManifestPatch
import com.example.core.AppUpdateHelper
import com.example.core.DirectApkEditorService
import com.example.core.LoadedApkInfo
import com.example.core.ManifestPermissionPatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class DirectApkTab(val label: String) {
    INFO("Info & Icon"),
    PERMISSIONS("Permissions")
}

data class DirectApkEditorUiState(
    val selectedTab: DirectApkTab = DirectApkTab.INFO,
    val isLoadingApk: Boolean = false,
    val loadedApk: LoadedApkInfo? = null,
    val appLabelInput: String = "",
    val versionNameInput: String = "",
    val versionCodeInput: String = "",
    val packageNameInput: String = "",
    val debuggable: Boolean = false,
    val permissions: List<String> = emptyList(),
    val permissionSearch: String = "",
    val permissionCategory: String = "All",
    val customPermissionInput: String = "",
    val replacementIconBitmap: Bitmap? = null,
    val isBuilding: Boolean = false,
    val buildProgress: Float = 0f,
    val buildStatusText: String = "",
    val patchedApkFile: File? = null,
    val errorMessage: String? = null,
    val successMessage: String? = null
) {
    val hasLoadedApk: Boolean get() = loadedApk != null
    val canBuild: Boolean get() = loadedApk != null && !isLoadingApk && !isBuilding
    val suggestedOutputName: String
        get() {
            val base = (appLabelInput.ifBlank { loadedApk?.displayName?.substringBeforeLast('.') ?: "edited_app" })
                .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
                .trim('_')
                .ifBlank { "edited_app" }
            return "${base}_edited.apk"
        }
}

class DirectApkEditorViewModel(
    private val container: AppContainer,
    initialTab: DirectApkTab = DirectApkTab.INFO
) : ViewModel() {

    private val _uiState = MutableStateFlow(DirectApkEditorUiState(selectedTab = initialTab))
    val uiState: StateFlow<DirectApkEditorUiState> = _uiState.asStateFlow()

    fun selectTab(tab: DirectApkTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun importApk(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingApk = true,
                    errorMessage = null,
                    successMessage = null,
                    patchedApkFile = null,
                    replacementIconBitmap = null
                )
            }
            runCatching {
                DirectApkEditorService.importApk(container.appContext, uri)
            }.onSuccess { info ->
                val mf = info.manifestInfo
                _uiState.update {
                    it.copy(
                        isLoadingApk = false,
                        loadedApk = info,
                        appLabelInput = mf.appLabel.orEmpty(),
                        versionNameInput = mf.versionName,
                        versionCodeInput = if (mf.versionCode > 0) mf.versionCode.toString() else "1",
                        packageNameInput = mf.packageName,
                        debuggable = mf.debuggable,
                        permissions = mf.permissions,
                        successMessage = "Loaded ${info.displayName} (${mf.permissions.size} permissions found)."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingApk = false,
                        errorMessage = err.message ?: "Failed to read the selected APK file."
                    )
                }
            }
        }
    }

    fun importApkFromPath(path: String) {
        if (path.isBlank() || _uiState.value.loadedApk != null) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingApk = true,
                    errorMessage = null,
                    successMessage = null,
                    patchedApkFile = null,
                    replacementIconBitmap = null
                )
            }
            runCatching {
                val f = File(path)
                DirectApkEditorService.importApkFromFile(container.appContext, f, f.name)
            }.onSuccess { info ->
                val mf = info.manifestInfo
                _uiState.update {
                    it.copy(
                        isLoadingApk = false,
                        loadedApk = info,
                        appLabelInput = mf.appLabel.orEmpty(),
                        versionNameInput = mf.versionName,
                        versionCodeInput = if (mf.versionCode > 0) mf.versionCode.toString() else "1",
                        packageNameInput = mf.packageName,
                        debuggable = mf.debuggable,
                        permissions = mf.permissions,
                        successMessage = "Loaded ${info.displayName} (${mf.permissions.size} permissions found)."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingApk = false,
                        errorMessage = err.message ?: "Failed to read the selected APK file."
                    )
                }
            }
        }
    }

    fun updateAppLabel(value: String) {
        _uiState.update { it.copy(appLabelInput = value, errorMessage = null, patchedApkFile = null) }
    }

    fun updateVersionName(value: String) {
        _uiState.update { it.copy(versionNameInput = value, errorMessage = null, patchedApkFile = null) }
    }

    fun updateVersionCode(value: String) {
        val digitsOnly = value.filter { it.isDigit() }
        _uiState.update { it.copy(versionCodeInput = digitsOnly, errorMessage = null, patchedApkFile = null) }
    }

    fun incrementVersionCode() {
        val current = _uiState.value.versionCodeInput.toIntOrNull() ?: 1
        _uiState.update { it.copy(versionCodeInput = (current + 1).toString(), patchedApkFile = null) }
    }

    fun updatePackageName(value: String) {
        _uiState.update { it.copy(packageNameInput = value.trim(), errorMessage = null, patchedApkFile = null) }
    }

    fun updateDebuggable(enabled: Boolean) {
        _uiState.update { it.copy(debuggable = enabled, patchedApkFile = null) }
    }

    fun updatePermissionSearch(query: String) {
        _uiState.update { it.copy(permissionSearch = query) }
    }

    fun updatePermissionCategory(category: String) {
        _uiState.update { it.copy(permissionCategory = category) }
    }

    fun updateCustomPermissionInput(value: String) {
        _uiState.update { it.copy(customPermissionInput = value, errorMessage = null) }
    }

    fun togglePermission(permissionName: String, turnOn: Boolean) {
        val normalized = ManifestPermissionPatcher.normalizePermissionName(permissionName)
        if (!ManifestPermissionPatcher.isValidPermissionName(normalized)) return
        _uiState.update { state ->
            val updated = if (turnOn) {
                (state.permissions + normalized).distinct()
            } else {
                state.permissions.filterNot { it == normalized }
            }
            state.copy(
                permissions = updated,
                patchedApkFile = null,
                errorMessage = null,
                successMessage = if (turnOn) {
                    "Added ${ManifestPermissionPatcher.shortLabel(normalized)}."
                } else {
                    "Turned off ${ManifestPermissionPatcher.shortLabel(normalized)}."
                }
            )
        }
    }

    fun addCustomPermission() {
        val raw = _uiState.value.customPermissionInput
        val normalized = ManifestPermissionPatcher.normalizePermissionName(raw)
        if (!ManifestPermissionPatcher.isValidPermissionName(normalized)) {
            _uiState.update {
                it.copy(errorMessage = "Enter a valid permission like NFC or android.permission.NFC.")
            }
            return
        }
        val already = normalized in _uiState.value.permissions
        if (already) {
            _uiState.update {
                it.copy(
                    customPermissionInput = "",
                    successMessage = "$normalized is already enabled."
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                permissions = it.permissions + normalized,
                customPermissionInput = "",
                patchedApkFile = null,
                errorMessage = null,
                successMessage = "Added new permission: $normalized"
            )
        }
    }

    fun pickReplacementIcon(uri: Uri) {
        viewModelScope.launch {
            val bitmap = DirectApkEditorService.decodeBitmap(container.appContext, uri)
            if (bitmap == null) {
                _uiState.update { it.copy(errorMessage = "Could not load the selected image.") }
            } else {
                _uiState.update {
                    it.copy(
                        replacementIconBitmap = bitmap,
                        patchedApkFile = null,
                        errorMessage = null,
                        successMessage = "New icon ready. Save & Sign APK to apply it."
                    )
                }
            }
        }
    }

    fun clearReplacementIcon() {
        _uiState.update { it.copy(replacementIconBitmap = null, patchedApkFile = null) }
    }

    fun buildAndSignApk() {
        val snapshot = _uiState.value
        val loaded = snapshot.loadedApk ?: return
        val versionCode = snapshot.versionCodeInput.toIntOrNull()?.takeIf { it > 0 }
        if (snapshot.versionCodeInput.isNotBlank() && versionCode == null) {
            _uiState.update { it.copy(errorMessage = "Version code must be a positive number.") }
            return
        }
        val pkgTrimmed = snapshot.packageNameInput.trim()
        if (pkgTrimmed.isNotBlank() && !ManifestPermissionPatcher.isValidPermissionName(pkgTrimmed)) {
            _uiState.update { it.copy(errorMessage = "Package name format is invalid (e.g. com.example.app).") }
            return
        }

        val patch = ApkManifestPatch(
            appLabel = snapshot.appLabelInput.trim().takeIf { it.isNotBlank() },
            versionName = snapshot.versionNameInput.trim().takeIf { it.isNotBlank() },
            versionCode = versionCode,
            packageName = pkgTrimmed.takeIf { it.isNotBlank() && it != loaded.manifestInfo.packageName },
            debuggable = snapshot.debuggable,
            permissions = snapshot.permissions
        )

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBuilding = true,
                    buildProgress = 0.05f,
                    buildStatusText = "Starting APK patch…",
                    errorMessage = null,
                    successMessage = null
                )
            }
            runCatching {
                DirectApkEditorService.patchAndSignApk(
                    context = container.appContext,
                    securePreferences = container.securePreferences,
                    loaded = loaded,
                    patch = patch,
                    replacementIcon = snapshot.replacementIconBitmap,
                    onProgress = { text, progress ->
                        _uiState.update {
                            it.copy(buildStatusText = text, buildProgress = progress)
                        }
                    }
                )
            }.onSuccess { outFile ->
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        buildProgress = 1f,
                        buildStatusText = "Done",
                        patchedApkFile = outFile,
                        successMessage = "APK patched & signed (v1 + v2)! Tap Install or Save As below."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        buildProgress = 0f,
                        errorMessage = err.message ?: "Failed to rebuild and sign the APK."
                    )
                }
            }
        }
    }

    fun exportPatchedApk(destUri: Uri) {
        val file = _uiState.value.patchedApkFile ?: return
        viewModelScope.launch {
            runCatching {
                DirectApkEditorService.copyFileToUri(container.appContext, file, destUri)
            }.onSuccess {
                _uiState.update {
                    it.copy(successMessage = "Saved signed APK successfully!")
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Could not save APK to the selected folder.")
                }
            }
        }
    }

    fun installPatchedApk() {
        val file = _uiState.value.patchedApkFile ?: return
        val launched = AppUpdateHelper.launchApkInstaller(container.appContext, file)
        if (!launched) {
            _uiState.update {
                it.copy(errorMessage = "Allow \"Install unknown apps\" for Mohasin Builder to install the edited APK.")
            }
        }
    }
}
