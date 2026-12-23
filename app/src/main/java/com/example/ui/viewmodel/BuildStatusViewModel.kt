package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.AppStorageManager
import com.example.core.BuildMonitorService
import com.example.core.KeystoreGenerator
import com.example.core.PendingBuildCache
import com.example.core.WorkflowTemplates
import com.example.data.local.BuildEntity
import com.example.data.local.BuildStatus
import com.example.data.local.BuildTarget
import com.example.data.local.ProjectEntity
import com.example.data.local.StoredKeystore
import com.example.data.remote.GeminiFixProposal
import com.example.data.remote.WorkflowJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BuildStatusUiState(
    val project: ProjectEntity? = null,
    val build: BuildEntity? = null,
    val buildHistory: List<BuildEntity> = emptyList(),
    val jobs: List<WorkflowJob> = emptyList(),
    val isPipelineRunning: Boolean = false,
    val isCancelling: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val pushCurrentFile: String = "",
    val pushDone: Int = 0,
    val pushTotal: Int = 0,
    val isAnalyzingWithGemini: Boolean = false,
    val geminiProposal: GeminiFixProposal? = null,
    val isApplyingGeminiFix: Boolean = false,
    val downloadInProgressKey: String? = null,
    val downloadBytesDone: Long = 0L,
    val downloadBytesTotal: Long = 0L,
    val keystoreInfo: StoredKeystore? = null,
    val geminiConfigured: Boolean = false
) {
    val downloadProgress: Float?
        get() = if (downloadBytesTotal > 0L) {
            (downloadBytesDone.toFloat() / downloadBytesTotal.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

class BuildStatusViewModel(
    private val container: AppContainer,
    private val projectId: Long,
    private val initialBuildId: Long
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BuildStatusUiState(
            geminiConfigured = container.securePreferences.getGeminiApiKey().isNotBlank(),
            keystoreInfo = container.securePreferences.getProjectKeystore(projectId)
        )
    )
    val uiState: StateFlow<BuildStatusUiState> = _uiState.asStateFlow()

    private var activeBuildId: Long = initialBuildId
    private var monitorJob: Job? = null
    private var pipelineStartedForId: Long = -1L

    init {
        observeData()
    }

    private fun observeData() {
        viewModelScope.launch {
            container.projectRepository.observeProject(projectId).collect { project ->
                _uiState.update {
                    it.copy(
                        project = project,
                        keystoreInfo = container.securePreferences.getProjectKeystore(projectId),
                        geminiConfigured = container.securePreferences.getGeminiApiKey().isNotBlank()
                    )
                }
            }
        }
        viewModelScope.launch {
            container.projectRepository.observeBuildsForProject(projectId).collect { builds ->
                _uiState.update { it.copy(buildHistory = builds) }
                val target = if (activeBuildId > 0L) {
                    builds.firstOrNull { it.id == activeBuildId } ?: builds.firstOrNull()
                } else {
                    builds.firstOrNull()
                }
                if (target != null) {
                    activeBuildId = target.id
                    _uiState.update { it.copy(build = target) }
                    maybeStartOrResume(target)
                }
            }
        }
    }

    private fun maybeStartOrResume(build: BuildEntity) {
        if (pipelineStartedForId == build.id) return
        val pendingZip = PendingBuildCache.consume(build.id)
        if (pendingZip != null) {
            pipelineStartedForId = build.id
            monitorJob?.cancel()
            monitorJob = viewModelScope.launch {
                runFullPipeline(build.id, pendingZip)
            }
            return
        }

        if (PendingBuildCache.consumeNeedsDispatch(build.id)) {
            pipelineStartedForId = build.id
            monitorJob?.cancel()
            monitorJob = viewModelScope.launch {
                val project = container.projectRepository.getProject(projectId) ?: return@launch
                dispatchAndPollExistingBuild(project, build.id)
            }
            return
        }

        // If build is actively running on GitHub Actions, resume live polling
        if (build.status == BuildStatus.BUILDING.name && build.runId != null) {
            pipelineStartedForId = build.id
            monitorJob?.cancel()
            monitorJob = viewModelScope.launch {
                val project = container.projectRepository.getProject(projectId) ?: return@launch
                pollRunUntilDone(project, build.id, build.runId)
            }
        }
    }

    private suspend fun dispatchAndPollExistingBuild(project: ProjectEntity, buildId: Long) {
        _uiState.update { it.copy(isPipelineRunning = true, errorMessage = null, infoMessage = null) }
        val target = BuildTarget.fromStored(container.projectRepository.getBuild(buildId)?.buildTarget)
        BuildMonitorService.start(
            context = container.appContext,
            projectId = project.id,
            buildId = buildId,
            projectName = project.name,
            message = "Starting ${target.labelBn} build…"
        )
        try {
            val prevIds = container.gitHubClient
                .listWorkflowRuns(project.repoOwner, project.repoName)
                .getOrDefault(emptyList())
                .map { it.id }
                .toSet()

            container.gitHubClient.dispatchBuildWorkflow(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = project.defaultBranch,
                target = target
            ).getOrThrow()

            val runId = waitForNewRunId(project, prevIds)
            if (runId == null) {
                failBuild(buildId, "Could not find the new workflow run.")
                return
            }
            updateBuildRecord(buildId) {
                it.copy(
                    runId = runId,
                    stepMessage = "Building ${target.labelBn}… (#$runId)"
                )
            }
            container.projectRepository.getProject(projectId)?.let { latest ->
                container.projectRepository.updateProject(
                    latest.copy(lastRunId = runId, updatedAt = System.currentTimeMillis())
                )
            }
            pollRunUntilDone(project, buildId, runId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            failBuild(buildId, e.message ?: "Failed to start build.")
        } finally {
            _uiState.update { it.copy(isPipelineRunning = false) }
        }
    }

    fun enqueueRebuild(target: BuildTarget, onReady: (Long) -> Unit) {
        val project = _uiState.value.project ?: return
        val currentBuild = _uiState.value.build
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val newBuildId = container.projectRepository.saveBuild(
                BuildEntity(
                    projectId = project.id,
                    commitSha = currentBuild?.commitSha ?: project.lastCommitSha,
                    status = BuildStatus.BUILDING.name,
                    buildTarget = target.name,
                    versionName = currentBuild?.versionName ?: project.lastVersionName,
                    versionCode = currentBuild?.versionCode ?: project.lastVersionCode,
                    stepIndex = 4,
                    stepMessage = "Starting ${target.labelBn} build…",
                    startedAt = now
                )
            )
            container.projectRepository.updateProject(
                project.copy(
                    lastStatus = BuildStatus.BUILDING.name,
                    lastBuildId = newBuildId,
                    updatedAt = now
                )
            )
            PendingBuildCache.markNeedsDispatch(newBuildId)
            onReady(newBuildId)
        }
    }

    private suspend fun runFullPipeline(
        buildId: Long,
        zip: com.example.core.ZipValidationResult
    ) {
        _uiState.update { it.copy(isPipelineRunning = true, errorMessage = null, infoMessage = null) }
        val project = container.projectRepository.getProject(projectId)
        if (project == null) {
            _uiState.update { it.copy(isPipelineRunning = false, errorMessage = "Project not found.") }
            return
        }

        BuildMonitorService.start(
            context = container.appContext,
            projectId = project.id,
            buildId = buildId,
            projectName = project.name,
            message = "Starting file push to GitHub…"
        )

        try {
            // Persist a durable local snapshot so the built project stays saved even after clearing cache
            AppStorageManager.saveProjectSnapshot(container.appContext, projectId, zip.extractedDir)

            // Step 2: Push all extracted files to GitHub atomically
            updateStatus(buildId, BuildStatus.PUSHING, 1, "Pushing files to GitHub…")
            val activeBuild = container.projectRepository.getBuild(buildId)
            val versionTag = activeBuild?.let { " v${it.versionName} (${it.versionCode})" }.orEmpty()
            val pushResult = container.gitHubClient.pushProjectFiles(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = project.defaultBranch,
                files = zip.files,
                commitMessage = "Upload Android project$versionTag via Mohasin Builder (${zip.files.size} files)"
            ) { pushed, total, currentFile ->
                _uiState.update {
                    it.copy(
                        pushDone = pushed,
                        pushTotal = total,
                        pushCurrentFile = currentFile
                    )
                }
                if (pushed == 1 || pushed == total || pushed % 5 == 0) {
                    BuildMonitorService.updateProgress(
                        context = container.appContext,
                        projectName = project.name,
                        message = "Pushing files ($pushed/$total): $currentFile",
                        done = pushed,
                        total = total
                    )
                }
            }.getOrThrow()

            val activeBranch = pushResult.branch
            updateBuildRecord(buildId) { it.copy(commitSha = pushResult.commitSha) }
            container.projectRepository.updateProject(
                project.copy(
                    defaultBranch = activeBranch,
                    lastCommitSha = pushResult.commitSha,
                    updatedAt = System.currentTimeMillis()
                )
            )

            // Step 3: Auto-generate unique Keystore (once per project) & push GitHub Secrets
            updateStatus(
                buildId,
                BuildStatus.SETTING_SECRETS,
                2,
                "Generating keystore & configuring GitHub Secrets…"
            )
            BuildMonitorService.updateProgress(
                context = container.appContext,
                projectName = project.name,
                message = "Generating keystore & configuring GitHub Secrets…"
            )
            var keystore = container.securePreferences.getProjectKeystore(projectId)
            if (keystore == null) {
                keystore = KeystoreGenerator.generate(
                    appLabel = project.name,
                    alias = project.keystoreAlias.ifBlank { "mohasin_release" }
                )
                container.securePreferences.saveProjectKeystore(projectId, keystore)
                _uiState.update { it.copy(keystoreInfo = keystore) }
            }
            container.gitHubClient.uploadKeystoreSecrets(
                owner = project.repoOwner,
                repo = project.repoName,
                keystore = keystore
            ).getOrThrow()

            container.projectRepository.getProject(projectId)?.let { latest ->
                container.projectRepository.updateProject(
                    latest.copy(
                        keystoreGenerated = true,
                        keystoreAlias = keystore.keyAlias,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }

            // Step 4: Add GitHub Actions workflow file
            updateStatus(
                buildId,
                BuildStatus.ADDING_WORKFLOW,
                3,
                "Adding GitHub Actions workflow…"
            )
            container.gitHubClient.putWorkflowFile(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = activeBranch
            ).getOrThrow()

            // Brief delay so GitHub indexes the workflow before dispatch
            delay(2_500L)

            // Step 5: Dispatch workflow & monitor live status
            val target = BuildTarget.fromStored(container.projectRepository.getBuild(buildId)?.buildTarget)
            updateStatus(buildId, BuildStatus.BUILDING, 4, "Starting ${target.labelBn} build…")
            val previousRunIds = container.gitHubClient
                .listWorkflowRuns(project.repoOwner, project.repoName)
                .getOrDefault(emptyList())
                .map { it.id }
                .toSet()

            container.gitHubClient.dispatchBuildWorkflow(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = activeBranch,
                target = target
            ).getOrThrow()

            val newRunId = waitForNewRunId(project, previousRunIds)
            if (newRunId == null) {
                failBuild(
                    buildId,
                    "GitHub Actions build did not start. Check that Actions are enabled in your repository."
                )
                return
            }

            updateBuildRecord(buildId) {
                it.copy(
                    runId = newRunId,
                    stepMessage = "Building… (#$newRunId)"
                )
            }
            container.projectRepository.getProject(projectId)?.let { latest ->
                container.projectRepository.updateProject(
                    latest.copy(lastRunId = newRunId, updatedAt = System.currentTimeMillis())
                )
            }

            pollRunUntilDone(project, buildId, newRunId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            failBuild(buildId, e.message ?: "Build failed due to an unexpected error.")
        } finally {
            _uiState.update { it.copy(isPipelineRunning = false) }
        }
    }

    private suspend fun waitForNewRunId(
        project: ProjectEntity,
        previousIds: Set<Long>
    ): Long? {
        repeat(15) {
            delay(3_000L)
            val runs = container.gitHubClient
                .listWorkflowRuns(project.repoOwner, project.repoName)
                .getOrDefault(emptyList())
            val found = runs.firstOrNull { it.id !in previousIds }
            if (found != null) return found.id
        }
        return null
    }

    private suspend fun pollRunUntilDone(
        project: ProjectEntity,
        buildId: Long,
        runId: Long
    ) {
        _uiState.update { it.copy(isPipelineRunning = true) }
        if (!BuildMonitorService.activeState.value.isActive) {
            BuildMonitorService.start(
                context = container.appContext,
                projectId = project.id,
                buildId = buildId,
                projectName = project.name,
                message = "Monitoring GitHub Actions build (#$runId)…"
            )
        }
        try {
            while (true) {
                val run = container.gitHubClient
                    .getWorkflowRun(project.repoOwner, project.repoName, runId)
                    .getOrNull()

                if (run != null) {
                    val jobs = container.gitHubClient
                        .listWorkflowJobs(project.repoOwner, project.repoName, runId)
                        .getOrDefault(emptyList())
                    _uiState.update { it.copy(jobs = jobs) }

                    val activeStepName = jobs.flatMap { it.steps }
                        .firstOrNull { it.status == "in_progress" }
                        ?.name

                    val msg = when (run.status) {
                        "queued" -> "Waiting in queue…"
                        "in_progress" -> activeStepName?.let { "Running: $it" } ?: "Building…"
                        else -> "Build finished"
                    }

                    BuildMonitorService.updateProgress(
                        context = container.appContext,
                        projectName = project.name,
                        message = "$msg (#$runId)"
                    )

                    updateBuildRecord(buildId) {
                        it.copy(
                            status = BuildStatus.BUILDING.name,
                            stepIndex = 4,
                            stepMessage = msg,
                            htmlUrl = run.htmlUrl
                        )
                    }

                    if (run.status == "completed") {
                        when (run.conclusion) {
                            "success" -> collectArtifactsAndFinish(project, buildId, runId, run.htmlUrl)
                            "cancelled" -> markBuildCancelled(
                                buildId = buildId,
                                message = "Workflow was cancelled.",
                                htmlUrl = run.htmlUrl
                            )
                            else -> {
                                val logs = container.gitHubClient
                                    .fetchRunFailureLogs(project.repoOwner, project.repoName, runId)
                                    .getOrDefault("Could not load build logs.")
                                failBuild(
                                    buildId = buildId,
                                    message = "Build failed (${run.conclusion ?: "failure"}).",
                                    logText = logs,
                                    htmlUrl = run.htmlUrl
                                )
                            }
                        }
                        break
                    }
                }
                delay(6_000L)
            }
        } finally {
            _uiState.update { it.copy(isPipelineRunning = false) }
        }
    }

    private suspend fun collectArtifactsAndFinish(
        project: ProjectEntity,
        buildId: Long,
        runId: Long,
        htmlUrl: String
    ) {
        updateStatus(buildId, BuildStatus.COLLECTING_ARTIFACTS, 5, "Collecting APK & AAB artifacts…")
        val artifacts = container.gitHubClient
            .listArtifacts(project.repoOwner, project.repoName, runId)
            .getOrDefault(emptyList())

        val debugArt = artifacts.firstOrNull { it.name == WorkflowTemplates.ARTIFACT_DEBUG_APK }
        val releaseArt = artifacts.firstOrNull { it.name == WorkflowTemplates.ARTIFACT_RELEASE_APK }
        val aabArt = artifacts.firstOrNull { it.name == WorkflowTemplates.ARTIFACT_RELEASE_AAB }

        val now = System.currentTimeMillis()
        updateBuildRecord(buildId) {
            it.copy(
                status = BuildStatus.SUCCESS.name,
                stepIndex = 6,
                stepMessage = "All files are ready to download!",
                finishedAt = now,
                htmlUrl = htmlUrl,
                debugApkArtifactId = debugArt?.id,
                debugApkSize = debugArt?.sizeInBytes ?: 0L,
                releaseApkArtifactId = releaseArt?.id,
                releaseApkSize = releaseArt?.sizeInBytes ?: 0L,
                releaseAabArtifactId = aabArt?.id,
                releaseAabSize = aabArt?.sizeInBytes ?: 0L
            )
        }
        container.projectRepository.getProject(projectId)?.let { latest ->
            container.projectRepository.updateProject(
                latest.copy(
                    lastStatus = BuildStatus.SUCCESS.name,
                    lastBuildId = buildId,
                    lastRunId = runId,
                    updatedAt = now
                )
            )
        }
        BuildMonitorService.finish(
            context = container.appContext,
            projectName = project.name,
            success = true,
            message = "All files are ready to download!"
        )
    }

    fun retryBuild(targetOverride: BuildTarget? = null) {
        val project = _uiState.value.project ?: return
        val currentBuild = _uiState.value.build
        val target = targetOverride ?: BuildTarget.fromStored(currentBuild?.buildTarget)
        monitorJob?.cancel()
        monitorJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPipelineRunning = true,
                    errorMessage = null,
                    infoMessage = "Starting ${target.labelBn} build…",
                    geminiProposal = null
                )
            }
            try {
                val now = System.currentTimeMillis()
                val newBuildId = container.projectRepository.saveBuild(
                    BuildEntity(
                        projectId = project.id,
                        commitSha = currentBuild?.commitSha ?: project.lastCommitSha,
                        status = BuildStatus.BUILDING.name,
                        buildTarget = target.name,
                        versionName = currentBuild?.versionName ?: project.lastVersionName,
                        versionCode = currentBuild?.versionCode ?: project.lastVersionCode,
                        stepIndex = 4,
                        stepMessage = "Starting ${target.labelBn} build…",
                        startedAt = now
                    )
                )
                activeBuildId = newBuildId
                pipelineStartedForId = newBuildId
                container.projectRepository.updateProject(
                    project.copy(
                        lastStatus = BuildStatus.BUILDING.name,
                        lastBuildId = newBuildId,
                        updatedAt = now
                    )
                )

                val prevIds = container.gitHubClient
                    .listWorkflowRuns(project.repoOwner, project.repoName)
                    .getOrDefault(emptyList())
                    .map { it.id }
                    .toSet()

                container.gitHubClient.dispatchBuildWorkflow(
                    owner = project.repoOwner,
                    repo = project.repoName,
                    branch = project.defaultBranch,
                    target = target
                ).getOrThrow()

                val runId = waitForNewRunId(project, prevIds)
                if (runId == null) {
                    failBuild(newBuildId, "Could not find the new workflow run.")
                    return@launch
                }
                updateBuildRecord(newBuildId) { it.copy(runId = runId) }
                container.projectRepository.getProject(projectId)?.let { latest ->
                    container.projectRepository.updateProject(
                        latest.copy(lastRunId = runId, updatedAt = System.currentTimeMillis())
                    )
                }
                pollRunUntilDone(project, newBuildId, runId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val errMsg = e.message ?: "Failed to restart build."
                BuildMonitorService.finish(
                    context = container.appContext,
                    projectName = project.name,
                    success = false,
                    message = errMsg
                )
                _uiState.update {
                    it.copy(
                        isPipelineRunning = false,
                        errorMessage = errMsg
                    )
                }
            }
        }
    }

    fun cancelActiveBuild() {
        val state = _uiState.value
        val build = state.build ?: return
        if (state.isCancelling) return

        val project = state.project
        val runId = build.runId ?: project?.lastRunId
        val buildId = build.id

        _uiState.update {
            it.copy(
                isCancelling = true,
                errorMessage = null,
                infoMessage = "Cancelling workflow…"
            )
        }
        monitorJob?.cancel()
        monitorJob = null

        viewModelScope.launch {
            val remoteNote = if (project != null && runId != null) {
                val res = container.gitHubClient.cancelWorkflow(project.repoOwner, project.repoName, runId)
                if (res.isSuccess) {
                    "Workflow #$runId cancelled."
                } else {
                    "Stopped monitoring workflow #$runId."
                }
            } else {
                "Workflow cancelled by user."
            }
            markBuildCancelled(buildId = buildId, message = remoteNote)
            _uiState.update {
                it.copy(
                    isCancelling = false,
                    isPipelineRunning = false,
                    infoMessage = remoteNote
                )
            }
        }
    }

    fun refreshStatus() {
        val project = _uiState.value.project ?: return
        val build = _uiState.value.build ?: return
        val runId = build.runId ?: project.lastRunId ?: return
        if (_uiState.value.isPipelineRunning) return
        monitorJob?.cancel()
        monitorJob = viewModelScope.launch {
            pollRunUntilDone(project, build.id, runId)
        }
    }

    fun analyzeWithGemini() {
        val project = _uiState.value.project ?: return
        val logs = _uiState.value.build?.logText.orEmpty()
        if (logs.isBlank()) {
            _uiState.update { it.copy(errorMessage = "No build log found for analysis.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzingWithGemini = true,
                    errorMessage = null,
                    geminiProposal = null
                )
            }
            val result = container.geminiFixService.analyzeAndProposeFix(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = project.defaultBranch,
                buildLog = logs
            )
            result.onSuccess { proposal ->
                _uiState.update {
                    it.copy(
                        isAnalyzingWithGemini = false,
                        geminiProposal = proposal
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isAnalyzingWithGemini = false,
                        errorMessage = err.message ?: "Gemini analysis failed."
                    )
                }
            }
        }
    }

    fun dismissGeminiProposal() {
        _uiState.update { it.copy(geminiProposal = null) }
    }

    fun approveAndApplyGeminiFix() {
        val project = _uiState.value.project ?: return
        val proposal = _uiState.value.geminiProposal ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingGeminiFix = true, errorMessage = null) }
            val commitRes = container.gitHubClient.commitSingleFile(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = project.defaultBranch,
                path = proposal.filePath,
                contentBytes = proposal.fixedContent.toByteArray(Charsets.UTF_8),
                commitMessage = "Gemini fix: ${proposal.filePath}"
            )
            commitRes.onSuccess { newSha ->
                _uiState.update {
                    it.copy(
                        isApplyingGeminiFix = false,
                        geminiProposal = null,
                        infoMessage = "${proposal.filePath} committed! Restarting build…"
                    )
                }
                container.projectRepository.getProject(projectId)?.let { latest ->
                    container.projectRepository.updateProject(
                        latest.copy(lastCommitSha = newSha, updatedAt = System.currentTimeMillis())
                    )
                }
                retryBuild()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isApplyingGeminiFix = false,
                        errorMessage = err.message ?: "Could not commit file."
                    )
                }
            }
        }
    }

    fun downloadArtifact(
        artifactKey: String,
        artifactId: Long,
        targetUri: Uri,
        expectedExtension: String
    ) {
        val project = _uiState.value.project ?: return
        val build = _uiState.value.build
        val expectedSize = when (artifactKey) {
            "debug" -> build?.debugApkSize ?: 0L
            "release" -> build?.releaseApkSize ?: 0L
            "aab" -> build?.releaseAabSize ?: 0L
            else -> 0L
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    downloadInProgressKey = artifactKey,
                    downloadBytesDone = 0L,
                    downloadBytesTotal = expectedSize,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            val result = container.gitHubClient.downloadArtifactToUri(
                context = container.appContext,
                owner = project.repoOwner,
                repo = project.repoName,
                artifactId = artifactId,
                targetUri = targetUri,
                expectedExtension = expectedExtension,
                expectedTotalBytes = expectedSize,
                onProgress = { done, total ->
                    _uiState.update {
                        it.copy(
                            downloadBytesDone = done,
                            downloadBytesTotal = total.coerceAtLeast(if (total > 0L) done else 0L)
                        )
                    }
                }
            )
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        downloadInProgressKey = null,
                        downloadBytesDone = 0L,
                        downloadBytesTotal = 0L,
                        infoMessage = "Saved successfully!"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        downloadInProgressKey = null,
                        downloadBytesDone = 0L,
                        downloadBytesTotal = 0L,
                        errorMessage = err.message ?: "Download failed."
                    )
                }
            }
        }
    }

    fun saveKeystoreToUri(targetUri: Uri) {
        val ks = _uiState.value.keystoreInfo
        if (ks == null) {
            _uiState.update { it.copy(errorMessage = "Keystore not found.") }
            return
        }
        viewModelScope.launch {
            runCatching {
                container.appContext.contentResolver.openOutputStream(targetUri)?.use { out ->
                    out.write(ks.keystoreBytes)
                } ?: throw IllegalStateException("Could not write file")
            }.onSuccess {
                _uiState.update { it.copy(infoMessage = "keystore.jks saved successfully!") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Failed to save keystore.") }
            }
        }
    }

    fun selectHistoryBuild(buildId: Long) {
        activeBuildId = buildId
        val found = _uiState.value.buildHistory.firstOrNull { it.id == buildId }
        if (found != null) {
            _uiState.update { it.copy(build = found, geminiProposal = null) }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private suspend fun updateStatus(
        buildId: Long,
        status: BuildStatus,
        stepIndex: Int,
        message: String
    ) {
        updateBuildRecord(buildId) {
            it.copy(
                status = status.name,
                stepIndex = stepIndex,
                stepMessage = message
            )
        }
        container.projectRepository.getProject(projectId)?.let { latest ->
            container.projectRepository.updateProject(
                latest.copy(
                    lastStatus = status.name,
                    lastBuildId = buildId,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun failBuild(
        buildId: Long,
        message: String,
        logText: String? = null,
        htmlUrl: String = ""
    ) {
        val now = System.currentTimeMillis()
        updateBuildRecord(buildId) {
            it.copy(
                status = BuildStatus.FAILED.name,
                stepMessage = message,
                finishedAt = now,
                logText = logText ?: it.logText.ifBlank { message },
                htmlUrl = htmlUrl.ifBlank { it.htmlUrl }
            )
        }
        container.projectRepository.getProject(projectId)?.let { latest ->
            container.projectRepository.updateProject(
                latest.copy(
                    lastStatus = BuildStatus.FAILED.name,
                    lastBuildId = buildId,
                    updatedAt = now
                )
            )
        }
        BuildMonitorService.finish(
            context = container.appContext,
            projectName = _uiState.value.project?.name.orEmpty().ifBlank { "Android App" },
            success = false,
            message = message
        )
        _uiState.update { it.copy(errorMessage = message) }
    }

    private suspend fun markBuildCancelled(
        buildId: Long,
        message: String,
        htmlUrl: String = ""
    ) {
        val now = System.currentTimeMillis()
        updateBuildRecord(buildId) {
            it.copy(
                status = BuildStatus.CANCELLED.name,
                stepMessage = message,
                finishedAt = now,
                htmlUrl = htmlUrl.ifBlank { it.htmlUrl }
            )
        }
        container.projectRepository.getProject(projectId)?.let { latest ->
            container.projectRepository.updateProject(
                latest.copy(
                    lastStatus = BuildStatus.CANCELLED.name,
                    lastBuildId = buildId,
                    updatedAt = now
                )
            )
        }
        BuildMonitorService.finish(
            context = container.appContext,
            projectName = _uiState.value.project?.name.orEmpty().ifBlank { "Android App" },
            success = false,
            message = message,
            postResultNotification = false
        )
    }

    private suspend fun updateBuildRecord(
        buildId: Long,
        transform: (BuildEntity) -> BuildEntity
    ) {
        val current = container.projectRepository.getBuild(buildId) ?: return
        val updated = transform(current)
        container.projectRepository.updateBuild(updated)
    }

    override fun onCleared() {
        val wasRunning = _uiState.value.isPipelineRunning
        monitorJob?.cancel()
        if (wasRunning) {
            BuildMonitorService.finish(
                context = container.appContext,
                projectName = _uiState.value.project?.name.orEmpty(),
                success = false,
                message = "Build monitoring stopped.",
                postResultNotification = false
            )
        }
        super.onCleared()
    }
}
