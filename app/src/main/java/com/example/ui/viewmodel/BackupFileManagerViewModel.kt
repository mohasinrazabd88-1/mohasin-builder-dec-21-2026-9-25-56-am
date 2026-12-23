package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.AppBackupManager
import com.example.core.FileRootLocation
import com.example.core.FileSortOrder
import com.example.core.InstalledAppItem
import com.example.core.ManagedFileItem
import com.example.core.PackageBundleInfo
import com.example.core.PackageInstallEvent
import com.example.core.SplitApkInstaller
import com.example.core.WorkspaceFileManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class BackupManagerTab(val label: String) {
    APPS("App Backup"),
    INSTALL("XAPK / APKS"),
    FILES("File Manager")
}

enum class AppListFilter(val label: String) {
    USER("User Apps"),
    ALL("All"),
    SYSTEM("System")
}

data class FolderBreadcrumb(
    val title: String,
    val localDir: File? = null,
    val safDocId: String? = null
)

data class BackupFileManagerUiState(
    val selectedTab: BackupManagerTab = BackupManagerTab.APPS,
    // Installed Apps tab
    val isLoadingApps: Boolean = false,
    val installedApps: List<InstalledAppItem> = emptyList(),
    val appSearch: String = "",
    val appFilter: AppListFilter = AppListFilter.USER,
    val backingUpPackage: String? = null,
    val pendingExportApp: InstalledAppItem? = null,
    // XAPK / APKS / APK Installer tab
    val isInspectingBundle: Boolean = false,
    val loadedBundle: PackageBundleInfo? = null,
    val installEvent: PackageInstallEvent = PackageInstallEvent.Idle,
    // Built-in File Manager tab
    val selectedRoot: FileRootLocation = FileRootLocation.BACKUPS,
    val sortOrder: FileSortOrder = FileSortOrder.NEWEST,
    val fileSearch: String = "",
    val isLoadingFiles: Boolean = false,
    val files: List<ManagedFileItem> = emptyList(),
    val breadcrumbs: List<FolderBreadcrumb> = emptyList(),
    val linkedFolderUri: Uri? = null,
    val pendingExportFile: ManagedFileItem? = null,
    // Shared feedback
    val errorMessage: String? = null,
    val successMessage: String? = null
) {
    val filteredApps: List<InstalledAppItem>
        get() {
            val q = appSearch.trim().lowercase()
            return installedApps.filter { app ->
                val filterOk = when (appFilter) {
                    AppListFilter.USER -> !app.isSystemApp
                    AppListFilter.SYSTEM -> app.isSystemApp
                    AppListFilter.ALL -> true
                }
                val qOk = q.isEmpty() ||
                    app.appName.lowercase().contains(q) ||
                    app.packageName.lowercase().contains(q)
                filterOk && qOk
            }
        }

    val filteredFiles: List<ManagedFileItem>
        get() {
            val q = fileSearch.trim().lowercase()
            return if (q.isEmpty()) files else files.filter { it.name.lowercase().contains(q) }
        }
}

class BackupFileManagerViewModel(
    private val container: AppContainer,
    initialTab: BackupManagerTab = BackupManagerTab.APPS
) : ViewModel() {

    private val _uiState = MutableStateFlow(BackupFileManagerUiState(selectedTab = initialTab))
    val uiState: StateFlow<BackupFileManagerUiState> = _uiState.asStateFlow()

    init {
        val savedTree = container.securePreferences.getLinkedFolderUri()
        if (savedTree.isNotBlank()) {
            _uiState.update { it.copy(linkedFolderUri = runCatching { Uri.parse(savedTree) }.getOrNull()) }
        }
        viewModelScope.launch {
            SplitApkInstaller.events.collect { event ->
                _uiState.update { it.copy(installEvent = event) }
            }
        }
        loadInstalledApps()
        selectFileRoot(FileRootLocation.BACKUPS)
    }

    fun selectTab(tab: BackupManagerTab) {
        _uiState.update { it.copy(selectedTab = tab, errorMessage = null) }
        if (tab == BackupManagerTab.FILES) refreshCurrentFolder()
    }

    fun clearBanners() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
        SplitApkInstaller.clearEvent()
    }

    // ---- Installed Apps Backup ----

    fun loadInstalledApps() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingApps = true, errorMessage = null) }
            runCatching {
                AppBackupManager.loadInstalledApps(container.appContext)
            }.onSuccess { apps ->
                _uiState.update { it.copy(isLoadingApps = false, installedApps = apps) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingApps = false,
                        errorMessage = err.message ?: "Failed to load installed apps."
                    )
                }
            }
        }
    }

    fun updateAppSearch(query: String) {
        _uiState.update { it.copy(appSearch = query) }
    }

    fun updateAppFilter(filter: AppListFilter) {
        _uiState.update { it.copy(appFilter = filter) }
    }

    fun backupAppToVault(app: InstalledAppItem) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(backingUpPackage = app.packageName, errorMessage = null, successMessage = null)
            }
            runCatching {
                AppBackupManager.backupToVault(container.appContext, app)
            }.onSuccess { outFile ->
                _uiState.update {
                    it.copy(
                        backingUpPackage = null,
                        successMessage = "Backed up ${app.appName} → Backups/${outFile.name}"
                    )
                }
                if (_uiState.value.selectedRoot == FileRootLocation.BACKUPS) {
                    refreshCurrentFolder()
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        backingUpPackage = null,
                        errorMessage = err.message ?: "Backup failed for ${app.appName}."
                    )
                }
            }
        }
    }

    fun prepareExportApp(app: InstalledAppItem) {
        _uiState.update { it.copy(pendingExportApp = app) }
    }

    fun exportAppToUri(destUri: Uri) {
        val app = _uiState.value.pendingExportApp ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(backingUpPackage = app.packageName, pendingExportApp = null) }
            runCatching {
                AppBackupManager.backupToUri(container.appContext, app, destUri)
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        backingUpPackage = null,
                        successMessage = "Saved ${app.suggestedBackupFileName} to your phone!"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        backingUpPackage = null,
                        errorMessage = err.message ?: "Could not export ${app.appName}."
                    )
                }
            }
        }
    }

    // ---- XAPK / APKS / APK Installer ----

    fun loadBundleFromUri(uri: Uri, displayName: String) {
        viewModelScope.launch {
            SplitApkInstaller.clearEvent()
            _uiState.update {
                it.copy(
                    isInspectingBundle = true,
                    errorMessage = null,
                    successMessage = null,
                    loadedBundle = null
                )
            }
            runCatching {
                SplitApkInstaller.copyUriAndInspect(container.appContext, uri, displayName)
            }.onSuccess { bundle ->
                _uiState.update {
                    it.copy(
                        isInspectingBundle = false,
                        loadedBundle = bundle,
                        selectedTab = BackupManagerTab.INSTALL
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isInspectingBundle = false,
                        errorMessage = err.message ?: "Could not read package archive."
                    )
                }
            }
        }
    }

    fun inspectAndOpenFileInInstaller(item: ManagedFileItem) {
        viewModelScope.launch {
            SplitApkInstaller.clearEvent()
            _uiState.update {
                it.copy(
                    isInspectingBundle = true,
                    selectedTab = BackupManagerTab.INSTALL,
                    errorMessage = null,
                    successMessage = null
                )
            }
            runCatching {
                when {
                    item.localFile != null -> withContext(Dispatchers.IO) {
                        SplitApkInstaller.inspectBundleFile(item.localFile, item.name)
                    }
                    item.safUri != null -> SplitApkInstaller.copyUriAndInspect(
                        container.appContext,
                        item.safUri,
                        item.name
                    )
                    else -> throw IllegalStateException("File source unavailable.")
                }
            }.onSuccess { bundle ->
                _uiState.update { it.copy(isInspectingBundle = false, loadedBundle = bundle) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isInspectingBundle = false,
                        errorMessage = err.message ?: "Failed to inspect ${item.name}."
                    )
                }
            }
        }
    }

    fun installLoadedBundle() {
        val bundle = _uiState.value.loadedBundle ?: return
        viewModelScope.launch {
            SplitApkInstaller.installBundle(container.appContext, bundle)
        }
    }

    // ---- Built-in File Manager ----

    fun selectFileRoot(root: FileRootLocation) {
        val crumb = when (root) {
            FileRootLocation.PHONE_FOLDER -> FolderBreadcrumb(title = "Phone Folder", safDocId = null)
            else -> FolderBreadcrumb(
                title = root.label,
                localDir = WorkspaceFileManager.getRootDir(container.appContext, root)
            )
        }
        _uiState.update {
            it.copy(
                selectedRoot = root,
                breadcrumbs = listOf(crumb),
                fileSearch = "",
                errorMessage = null
            )
        }
        refreshCurrentFolder()
    }

    fun linkPhoneFolder(treeUri: Uri) {
        WorkspaceFileManager.takePersistableFolderPermission(container.appContext, treeUri)
        container.securePreferences.setLinkedFolderUri(treeUri.toString())
        _uiState.update {
            it.copy(
                linkedFolderUri = treeUri,
                selectedRoot = FileRootLocation.PHONE_FOLDER,
                breadcrumbs = listOf(FolderBreadcrumb(title = "Phone Folder", safDocId = null)),
                successMessage = "Linked phone folder successfully!"
            )
        }
        refreshCurrentFolder()
    }

    fun updateFileSearch(query: String) {
        _uiState.update { it.copy(fileSearch = query) }
    }

    fun updateSortOrder(sort: FileSortOrder) {
        _uiState.update { it.copy(sortOrder = sort) }
        refreshCurrentFolder()
    }

    fun openFolder(item: ManagedFileItem) {
        if (!item.isDirectory) return
        val newCrumb = FolderBreadcrumb(
            title = item.name,
            localDir = item.localFile,
            safDocId = if (item.safUri != null) item.id else null
        )
        _uiState.update { it.copy(breadcrumbs = it.breadcrumbs + newCrumb, fileSearch = "") }
        refreshCurrentFolder()
    }

    fun navigateBreadcrumb(index: Int) {
        val crumbs = _uiState.value.breadcrumbs
        if (index !in crumbs.indices) return
        _uiState.update { it.copy(breadcrumbs = crumbs.take(index + 1), fileSearch = "") }
        refreshCurrentFolder()
    }

    fun refreshCurrentFolder() {
        val state = _uiState.value
        val current = state.breadcrumbs.lastOrNull() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingFiles = true) }
            runCatching {
                when (state.selectedRoot) {
                    FileRootLocation.PHONE_FOLDER -> {
                        val tree = state.linkedFolderUri ?: return@runCatching emptyList()
                        WorkspaceFileManager.listSafFolder(
                            container.appContext,
                            tree,
                            current.safDocId,
                            state.sortOrder
                        )
                    }
                    else -> withContext(Dispatchers.IO) {
                        val dir = current.localDir
                            ?: WorkspaceFileManager.getRootDir(container.appContext, state.selectedRoot)
                            ?: return@withContext emptyList()
                        WorkspaceFileManager.listLocalFolder(dir, state.sortOrder)
                    }
                }
            }.onSuccess { list ->
                _uiState.update { it.copy(isLoadingFiles = false, files = list) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingFiles = false,
                        errorMessage = err.message ?: "Could not list folder contents."
                    )
                }
            }
        }
    }

    fun createFolder(name: String) {
        val state = _uiState.value
        val current = state.breadcrumbs.lastOrNull() ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                when (state.selectedRoot) {
                    FileRootLocation.PHONE_FOLDER -> {
                        val tree = state.linkedFolderUri ?: return@withContext false
                        WorkspaceFileManager.createSafFolder(container.appContext, tree, current.safDocId, name)
                    }
                    else -> {
                        val dir = current.localDir ?: return@withContext false
                        WorkspaceFileManager.createLocalFolder(dir, name)
                    }
                }
            }
            if (ok) {
                _uiState.update { it.copy(successMessage = "Folder created: $name") }
                refreshCurrentFolder()
            } else {
                _uiState.update { it.copy(errorMessage = "Could not create folder \"$name\".") }
            }
        }
    }

    fun renameFile(item: ManagedFileItem, newName: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                WorkspaceFileManager.renameItem(container.appContext, item, newName)
            }
            if (ok) {
                _uiState.update { it.copy(successMessage = "Renamed to $newName") }
                refreshCurrentFolder()
            } else {
                _uiState.update { it.copy(errorMessage = "Could not rename \"${item.name}\".") }
            }
        }
    }

    fun deleteFile(item: ManagedFileItem) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                WorkspaceFileManager.deleteItem(container.appContext, item)
            }
            if (ok) {
                _uiState.update { it.copy(successMessage = "Deleted ${item.name}") }
                refreshCurrentFolder()
            } else {
                _uiState.update { it.copy(errorMessage = "Could not delete \"${item.name}\".") }
            }
        }
    }

    fun shareFile(item: ManagedFileItem) {
        val file = item.localFile
        if (file == null) {
            _uiState.update { it.copy(errorMessage = "Use Save As to export files from the linked phone folder.") }
            return
        }
        val ok = SplitApkInstaller.shareLocalFile(container.appContext, file)
        if (!ok) {
            _uiState.update { it.copy(errorMessage = "Could not share ${item.name}.") }
        }
    }

    fun prepareExportFile(item: ManagedFileItem) {
        _uiState.update { it.copy(pendingExportFile = item) }
    }

    fun exportFileToUri(destUri: Uri) {
        val item = _uiState.value.pendingExportFile ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(pendingExportFile = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val input = WorkspaceFileManager.openInputStream(container.appContext, item)
                        ?: throw IllegalStateException("Could not read ${item.name}.")
                    val output = container.appContext.contentResolver.openOutputStream(destUri)
                        ?: throw IllegalStateException("Could not open destination file.")
                    input.use { src -> output.use { dst -> src.copyTo(dst, bufferSize = 64 * 1024) } }
                }
            }.onSuccess {
                _uiState.update { it.copy(successMessage = "Saved ${item.name} successfully!") }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Export failed for ${item.name}.")
                }
            }
        }
    }

    /**
     * Stages a ManagedFileItem (local or SAF) to cacheDir so DirectApkEditorScreen can open it.
     */
    suspend fun stageApkForDirectEditor(item: ManagedFileItem): String? = withContext(Dispatchers.IO) {
        if (!item.isSingleApk) return@withContext null
        runCatching {
            val dir = File(container.appContext.cacheDir, "edited_apks").apply { mkdirs() }
            val safe = WorkspaceFileManager.sanitizeFileName(item.name).ifBlank { "picked.apk" }
            val target = File(dir, "stage_$safe")
            if (item.localFile != null) {
                item.localFile.copyTo(target, overwrite = true)
            } else {
                val input = WorkspaceFileManager.openInputStream(container.appContext, item) ?: return@withContext null
                input.use { src -> target.outputStream().use { dst -> src.copyTo(dst) } }
            }
            target.absolutePath
        }.getOrNull()
    }
}
