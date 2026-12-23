package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import android.Manifest
import android.content.ClipData
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.FormatUtils
import com.example.data.local.BuildStatus
import com.example.ui.components.BuildStepRow
import com.example.ui.components.BuildTargetBadge
import com.example.ui.components.BuildTargetButtonsCard
import com.example.ui.components.MessageBanner
import com.example.ui.components.MohasinCard
import com.example.ui.components.StatusPill
import com.example.ui.components.StepVisualState
import com.example.ui.components.rememberReducedMotion
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TerminalBorder
import com.example.ui.theme.TerminalErrorText
import com.example.ui.theme.TerminalText
import com.example.ui.viewmodel.BuildStatusViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildStatusScreen(
    viewModel: BuildStatusViewModel,
    onBack: () -> Unit,
    onOpenResult: (projectId: Long, buildId: Long) -> Unit,
    onOpenFileEditor: (projectId: Long) -> Unit,
    onRepushZip: (projectId: Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val reducedMotion = rememberReducedMotion()
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Ongoing notification works gracefully once granted */ }

    LaunchedEffect(state.isPipelineRunning) {
        if (state.isPipelineRunning && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val build = state.build
    val project = state.project
    val status = runCatching { BuildStatus.valueOf(build?.status ?: BuildStatus.IDLE.name) }
        .getOrDefault(BuildStatus.IDLE)
    val isFailed = status == BuildStatus.FAILED
    val isCancelled = status == BuildStatus.CANCELLED
    val isSuccess = status == BuildStatus.SUCCESS
    val isActiveWorkflow = state.isPipelineRunning || status in setOf(
        BuildStatus.EXTRACTING,
        BuildStatus.PUSHING,
        BuildStatus.SETTING_SECRETS,
        BuildStatus.ADDING_WORKFLOW,
        BuildStatus.BUILDING,
        BuildStatus.COLLECTING_ARTIFACTS
    )
    var showCancelConfirm by remember { mutableStateOf(false) }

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
                        modifier = Modifier.testTag("build_status_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.build_status_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    if (project != null && !state.isPipelineRunning) {
                        IconButton(
                            onClick = { onOpenFileEditor(project.id) },
                            modifier = Modifier.testTag("build_status_edit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.EditNote,
                                contentDescription = "Edit & Rebuild App"
                            )
                        }
                    }
                    IconButton(
                        onClick = viewModel::refreshStatus,
                        modifier = Modifier.testTag("build_status_refresh_button")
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Project Header Card
                MohasinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = project?.name ?: "Loading project…",
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = project?.repoFullName.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = JetBrainsMono
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                StatusPill(statusName = status.name)
                                if (build != null) {
                                    BuildTargetBadge(targetName = build.buildTarget)
                                }
                            }
                        }

                        if (build != null && build.stepMessage.isNotBlank()) {
                            Text(
                                text = build.stepMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isFailed) {
                                    MaterialTheme.colorScheme.error
                                } else if (isSuccess) {
                                    MohasinTheme.extended.success
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }

                        if (build != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "v${build.versionName} (${build.versionCode})",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMono
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                build.commitSha?.take(7)?.let { shortSha ->
                                    Text(
                                        text = "Commit: $shortSha",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMono
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                build.runId?.let { rid ->
                                    Text(
                                        text = "Run: #$rid",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMono
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                if (isActiveWorkflow) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("background_protection_banner"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Background protection active · Stops automatically when build finishes",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { showCancelConfirm = true },
                        enabled = !state.isCancelling,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("cancel_workflow_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
                    ) {
                        if (state.isCancelling) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Cancelling Workflow…", color = MaterialTheme.colorScheme.error)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Cancel,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Cancel Workflow",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                state.errorMessage?.let { MessageBanner(text = it, isError = true) }
                state.infoMessage?.let { MessageBanner(text = it, isError = false) }

                // Step-by-step live build card
                MohasinCard {
                    Column {
                        Text(
                            text = "Build Steps",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        val stepIndex = build?.stepIndex ?: 0

                        fun stepState(idx: Int): StepVisualState = when {
                            isSuccess -> StepVisualState.DONE
                            (isFailed || isCancelled) && idx == stepIndex -> StepVisualState.FAILED
                            (isFailed || isCancelled) && idx < stepIndex -> StepVisualState.DONE
                            isFailed || isCancelled -> StepVisualState.PENDING
                            idx < stepIndex -> StepVisualState.DONE
                            idx == stepIndex && status != BuildStatus.IDLE -> StepVisualState.RUNNING
                            else -> StepVisualState.PENDING
                        }

                        BuildStepRow(
                            title = "Extract & Validate ZIP",
                            subtitle = "Verified settings.gradle & app/build.gradle",
                            state = if (stepIndex >= 1) StepVisualState.DONE else stepState(0),
                            reducedMotion = reducedMotion
                        )
                        BuildStepRow(
                            title = "Push Files to GitHub",
                            subtitle = if (status == BuildStatus.PUSHING && state.pushTotal > 0) {
                                "${state.pushDone}/${state.pushTotal} · ${state.pushCurrentFile}"
                            } else {
                                "Commit source files to repository"
                            },
                            state = stepState(1),
                            reducedMotion = reducedMotion
                        )
                        if (status == BuildStatus.PUSHING && state.pushTotal > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (state.pushDone.toFloat() / state.pushTotal.toFloat()).coerceIn(0f, 1f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 44.dp, bottom = 6.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        }
                        BuildStepRow(
                            title = "Keystore & GitHub Secrets",
                            subtitle = "Encrypted unique RSA signing keystore",
                            state = stepState(2),
                            reducedMotion = reducedMotion
                        )
                        BuildStepRow(
                            title = "Add GitHub Actions Workflow",
                            subtitle = ".github/workflows/mohasin-build.yml",
                            state = stepState(3),
                            reducedMotion = reducedMotion
                        )
                        BuildStepRow(
                            title = "Build Run & Live Monitor",
                            subtitle = "Compiling Debug APK, Release APK & AAB",
                            state = stepState(4),
                            reducedMotion = reducedMotion
                        )
                        BuildStepRow(
                            title = "Collect Artifacts",
                            subtitle = "Preparing files for download",
                            state = stepState(5),
                            reducedMotion = reducedMotion
                        )
                    }
                }

                // Live GitHub Actions job steps when available
                val jobSteps = state.jobs.flatMap { it.steps }
                if (jobSteps.isNotEmpty() && !isFailed) {
                    MohasinCard {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "GitHub Actions Live Steps",
                                style = MaterialTheme.typography.titleSmall
                            )
                            jobSteps.forEach { step ->
                                val st = when {
                                    step.status == "completed" && step.conclusion == "success" ->
                                        StepVisualState.DONE
                                    step.status == "completed" && step.conclusion == "failure" ->
                                        StepVisualState.FAILED
                                    step.status == "in_progress" -> StepVisualState.RUNNING
                                    else -> StepVisualState.PENDING
                                }
                                BuildStepRow(
                                    title = step.name,
                                    subtitle = "",
                                    state = st,
                                    reducedMotion = reducedMotion
                                )
                            }
                        }
                    }
                }

                // Success CTA to Result & Downloads
                if (isSuccess && project != null && build != null) {
                    Button(
                        onClick = { onOpenResult(project.id, build.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("open_downloads_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MohasinTheme.extended.success,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Download APK, AAB & Keystore",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Start Workflow CTA when build is IDLE (all 3 Release/Build buttons)
                if (status == BuildStatus.IDLE && project != null) {
                    BuildTargetButtonsCard(
                        title = "Start Release & Build",
                        subtitle = "Choose Debug APK, Release APK, or Play Store AAB",
                        enabled = !state.isPipelineRunning,
                        onSelectTarget = { target -> viewModel.retryBuild(target) }
                    )
                }

                // Recovery options after workflow cancellation
                if (isCancelled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.retryBuild() },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("retry_cancelled_build_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Retry Build", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { project?.let { onOpenFileEditor(it.id) } },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("edit_cancelled_build_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.EditNote,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Edit & Rebuild", maxLines = 1)
                        }
                    }
                }

                // Failure Log Box + Exact 3 Buttons specified in the plan (+ Re-push ZIP)
                if (isFailed) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = TerminalBackground,
                        border = BorderStroke(1.dp, TerminalBorder)
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(TerminalBorder.copy(alpha = 0.4f))
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Build Log (Error)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TerminalErrorText
                                )
                                IconButton(
                                    onClick = {
                                        val logToCopy = build?.logText.orEmpty()
                                        scope.launch {
                                            clipboard.setClipEntry(
                                                ClipEntry(ClipData.newPlainText("build_log", logToCopy))
                                            )
                                        }
                                    },
                                    modifier = Modifier.testTag("copy_log_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = stringResource(R.string.cd_copy),
                                        tint = TerminalText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 140.dp, max = 280.dp)
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = build?.logText.orEmpty().ifBlank { "No log available." },
                                    fontFamily = JetBrainsMono,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                    color = TerminalText
                                )
                            }
                        }
                    }

                    // Three recovery buttons exactly matching the plan
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.retryBuild() },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("retry_build_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Retry Build", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { project?.let { onOpenFileEditor(it.id) } },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("replace_file_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.EditNote,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Edit & Rebuild", maxLines = 1)
                        }
                    }

                    if (state.geminiConfigured) {
                        Button(
                            onClick = { viewModel.analyzeWithGemini() },
                            enabled = !state.isAnalyzingWithGemini,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("gemini_fix_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            if (state.isAnalyzingWithGemini) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.2.dp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Analyzing log with Gemini…")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Fix with Gemini",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { project?.let { onRepushZip(it.id) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("repush_zip_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderZip,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Re-push ZIP")
                    }

                    BuildTargetButtonsCard(
                        title = "Build Another Variant",
                        subtitle = "Run any target using the same repository",
                        enabled = !state.isPipelineRunning,
                        onSelectTarget = { target -> viewModel.retryBuild(target) }
                    )
                }

                // Local Build History
                if (state.buildHistory.size > 1) {
                    MohasinCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Build History",
                                style = MaterialTheme.typography.titleMedium
                            )
                            state.buildHistory.forEachIndexed { idx, historyItem ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (historyItem.status == BuildStatus.SUCCESS.name && project != null) {
                                                onOpenResult(project.id, historyItem.id)
                                            } else {
                                                viewModel.selectHistoryBuild(historyItem.id)
                                            }
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (historyItem.runId != null) {
                                                "Build #${historyItem.runId}"
                                            } else {
                                                "Build #${historyItem.id}"
                                            },
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = FormatUtils.formatRelativeTime(historyItem.startedAt),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    StatusPill(statusName = historyItem.status)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Gemini Proposed Fix Approval Dialog
    state.geminiProposal?.let { proposal ->
        AlertDialog(
            onDismissRequest = viewModel::dismissGeminiProposal,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("Gemini Fix Ready")
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "File: ${proposal.filePath}",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMono
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Cause: ${proposal.errorCauseBn}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "Fix: ${proposal.summaryBn}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = TerminalBackground,
                        border = BorderStroke(1.dp, TerminalBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Text(
                                text = proposal.fixedContent.take(3500),
                                fontFamily = JetBrainsMono,
                                fontSize = 10.5.sp,
                                lineHeight = 15.sp,
                                color = TerminalText
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = viewModel::approveAndApplyGeminiFix,
                    enabled = !state.isApplyingGeminiFix,
                    modifier = Modifier.testTag("approve_gemini_fix_button")
                ) {
                    if (state.isApplyingGeminiFix) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(6.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Approve & Build")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissGeminiProposal) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Cancel,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Cancel workflow?") },
            text = {
                Text("This stops the running build workflow and saves the project so you can retry or edit it anytime.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirm = false
                        viewModel.cancelActiveBuild()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_cancel_workflow_button")
                ) {
                    Text("Cancel Workflow")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCancelConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Keep Running")
                }
            }
        )
    }
}
