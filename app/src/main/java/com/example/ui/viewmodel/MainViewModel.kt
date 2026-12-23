package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.AppStorageManager
import com.example.core.BuildMonitorService
import com.example.core.FormatUtils
import com.example.core.StorageSummary
import com.example.data.local.BuildEntity
import com.example.data.local.BuildStatus
import com.example.data.local.ProjectEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val projects: List<ProjectEntity> = emptyList(),
    val totalProjects: Int = 0,
    val successfulBuilds: Int = 0,
    val activeBuilds: Int = 0,
    val tokenConnected: Boolean = false,
    val githubUsername: String = "",
    val geminiConfigured: Boolean = false,
    val savedProjectIds: Set<Long> = emptySet()
)

data class CacheDialogUiState(
    val visible: Boolean = false,
    val summary: StorageSummary? = null,
    val isClearing: Boolean = false,
    val message: String? = null
)

class MainViewModel(private val container: AppContainer) : ViewModel() {

    private val _cacheDialog = MutableStateFlow(CacheDialogUiState())
    val cacheDialog: StateFlow<CacheDialogUiState> = _cacheDialog.asStateFlow()

    val uiState: StateFlow<HomeUiState> = combine(
        container.projectRepository.allProjects,
        container.projectRepository.allBuilds,
        container.securePreferences.tokenPresent,
        container.securePreferences.githubUsername,
        container.securePreferences.geminiConfigured
    ) { projects, builds, tokenConnected, username, geminiReady ->
        val successCount = builds.count { it.status == BuildStatus.SUCCESS.name }
        val activeCount = builds.count { b -> b.status in ACTIVE_STATUSES }
        val savedIds = projects.filter { proj ->
            proj.lastStatus == BuildStatus.SUCCESS.name ||
                AppStorageManager.hasSavedProjectSnapshot(container.appContext, proj.id)
        }.map { it.id }.toSet()

        HomeUiState(
            projects = projects,
            totalProjects = projects.size,
            successfulBuilds = successCount,
            activeBuilds = activeCount,
            tokenConnected = tokenConnected,
            githubUsername = username,
            geminiConfigured = geminiReady,
            savedProjectIds = savedIds
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    fun deleteProject(projectId: Long) {
        viewModelScope.launch {
            container.projectRepository.deleteProject(projectId)
            container.securePreferences.deleteProjectKeystore(projectId)
            AppStorageManager.deleteSavedProject(container.appContext, projectId)
        }
    }

    fun openCacheDialog() {
        _cacheDialog.value = CacheDialogUiState(visible = true, summary = null, isClearing = false, message = null)
        viewModelScope.launch {
            val summary = AppStorageManager.computeStorageSummary(container.appContext)
            _cacheDialog.update { it.copy(summary = summary) }
        }
    }

    fun dismissCacheDialog() {
        if (_cacheDialog.value.isClearing) return
        _cacheDialog.update { it.copy(visible = false, message = null) }
    }

    fun clearAppCache() {
        if (_cacheDialog.value.isClearing) return
        viewModelScope.launch {
            _cacheDialog.update { it.copy(isClearing = true, message = null) }
            val skipActive = BuildMonitorService.activeState.value.isActive
            val freed = AppStorageManager.clearAppCache(container.appContext, skipActiveExtractions = skipActive)
            val updated = AppStorageManager.computeStorageSummary(container.appContext)
            val note = buildString {
                append(
                    if (freed > 0L) "Cleared ${FormatUtils.formatBytes(freed)} of app cache."
                    else "App cache is already clean."
                )
                if (skipActive) {
                    append(" Active build files were kept safe.")
                }
            }
            _cacheDialog.update {
                it.copy(
                    summary = updated,
                    isClearing = false,
                    message = note
                )
            }
        }
    }

    suspend fun getOrCreateLatestBuild(projectId: Long): BuildEntity? {
        return container.projectRepository.getLatestBuild(projectId)
    }

    companion object {
        private val ACTIVE_STATUSES = setOf(
            BuildStatus.EXTRACTING.name,
            BuildStatus.PUSHING.name,
            BuildStatus.SETTING_SECRETS.name,
            BuildStatus.ADDING_WORKFLOW.name,
            BuildStatus.BUILDING.name,
            BuildStatus.COLLECTING_ARTIFACTS.name
        )
    }
}
