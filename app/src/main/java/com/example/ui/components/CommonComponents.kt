package com.example.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.BuildStatus
import com.example.data.local.BuildTarget
import com.example.ui.theme.MohasinTheme

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { isReducedMotionEnabled(context) }
}

private fun isReducedMotionEnabled(context: Context): Boolean {
    return try {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        scale == 0f
    } catch (_: Exception) {
        false
    }
}

@Composable
fun MohasinLogoBadge(
    size: Dp,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(id = R.drawable.mohasin_icon_v2_1797962088546),
        contentDescription = stringResource(R.string.cd_app_logo),
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.24f))
    )
}

@Composable
fun MohasinCard(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (MohasinTheme.extended.isDark) 0.dp else 1.dp
        )
    ) {
        Box(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
fun StatusPill(
    statusName: String,
    modifier: Modifier = Modifier
) {
    val status = runCatching { BuildStatus.valueOf(statusName) }.getOrDefault(BuildStatus.IDLE)
    val ext = MohasinTheme.extended
    val (label, bg, fg) = when (status) {
        BuildStatus.SUCCESS -> Triple("Success", ext.successContainer, ext.success)
        BuildStatus.FAILED -> Triple(
            "Failed",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error
        )
        BuildStatus.EXTRACTING,
        BuildStatus.PUSHING,
        BuildStatus.SETTING_SECRETS,
        BuildStatus.ADDING_WORKFLOW,
        BuildStatus.BUILDING,
        BuildStatus.COLLECTING_ARTIFACTS -> Triple(
            "Running",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary
        )
        BuildStatus.CANCELLED -> Triple(
            "Cancelled",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        BuildStatus.IDLE -> Triple(
            "Ready",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

enum class StepVisualState {
    PENDING,
    RUNNING,
    DONE,
    FAILED
}

@Composable
fun BuildStepRow(
    title: String,
    subtitle: String,
    state: StepVisualState,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val ext = MohasinTheme.extended
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center
        ) {
            when (state) {
                StepVisualState.RUNNING -> {
                    if (reducedMotion) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.8.dp,
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    }
                }
                StepVisualState.DONE -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Done",
                        tint = ext.success,
                        modifier = Modifier.size(26.dp)
                    )
                }
                StepVisualState.FAILED -> {
                    Icon(
                        imageVector = Icons.Rounded.Error,
                        contentDescription = "Failed",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(26.dp)
                    )
                }
                StepVisualState.PENDING -> {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = "Pending",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (state == StepVisualState.RUNNING) FontWeight.Bold else FontWeight.Medium,
                color = when (state) {
                    StepVisualState.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
                    StepVisualState.FAILED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun MessageBanner(
    text: String,
    isError: Boolean,
    modifier: Modifier = Modifier
) {
    val ext = MohasinTheme.extended
    val bg = if (isError) MaterialTheme.colorScheme.errorContainer else ext.successContainer
    val fg = if (isError) MaterialTheme.colorScheme.error else ext.success
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isError) Icons.Rounded.Error else Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = fg,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun BuildTargetBadge(
    targetName: String?,
    modifier: Modifier = Modifier
) {
    val target = BuildTarget.fromStored(targetName)
    val (bg, fg) = when (target) {
        BuildTarget.DEBUG_APK ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        BuildTarget.RELEASE_APK ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        BuildTarget.RELEASE_AAB ->
            MohasinTheme.extended.successContainer to MohasinTheme.extended.success
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = bg
    ) {
        Text(
            text = target.labelBn,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun BuildTargetButtonsCard(
    title: String,
    subtitle: String,
    enabled: Boolean,
    loadingTarget: BuildTarget? = null,
    onSelectTarget: (BuildTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = MohasinTheme.extended
    MohasinCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 1. Debug APK Button
            OutlinedButton(
                onClick = { onSelectTarget(BuildTarget.DEBUG_APK) },
                enabled = enabled && loadingTarget == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("build_debug_apk_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    1.2.dp,
                    if (enabled) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                BuildTargetButtonContent(
                    target = BuildTarget.DEBUG_APK,
                    isLoading = loadingTarget == BuildTarget.DEBUG_APK,
                    tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                )
            }

            // 2. Release APK Button
            Button(
                onClick = { onSelectTarget(BuildTarget.RELEASE_APK) },
                enabled = enabled && loadingTarget == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("build_release_apk_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                BuildTargetButtonContent(
                    target = BuildTarget.RELEASE_APK,
                    isLoading = loadingTarget == BuildTarget.RELEASE_APK,
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }

            // 3. AAB (Play Store Bundle) Button
            Button(
                onClick = { onSelectTarget(BuildTarget.RELEASE_AAB) },
                enabled = enabled && loadingTarget == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("build_release_aab_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ext.success,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                )
            ) {
                BuildTargetButtonContent(
                    target = BuildTarget.RELEASE_AAB,
                    isLoading = loadingTarget == BuildTarget.RELEASE_AAB,
                    tint = MaterialTheme.colorScheme.onSecondary
                )
            }
        }
    }
}

@Composable
private fun BuildTargetButtonContent(
    target: BuildTarget,
    isLoading: Boolean,
    tint: Color
) {
    val icon = when (target) {
        BuildTarget.DEBUG_APK -> Icons.Outlined.Android
        BuildTarget.RELEASE_APK -> Icons.Outlined.Verified
        BuildTarget.RELEASE_AAB -> Icons.Outlined.Inventory2
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.4.dp,
                color = tint
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = target.labelBn,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = target.subtitleBn,
                style = MaterialTheme.typography.labelSmall,
                color = tint.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

