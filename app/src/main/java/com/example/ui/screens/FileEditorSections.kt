package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AppSettingsAlt
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.FormatUtils
import com.example.data.local.BuildTarget
import com.example.data.remote.GitTreeEntry
import com.example.ui.components.BuildTargetButtonsCard
import com.example.ui.components.MessageBanner
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.EditTab
import com.example.ui.viewmodel.FileCategoryFilter
import com.example.ui.viewmodel.FileEditorUiState

@Composable
internal fun EditModeTabBar(
    activeTab: EditTab,
    onSelectTab: (EditTab) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            EditTabPill(
                label = "Quick Edit",
                icon = Icons.Outlined.AppSettingsAlt,
                selected = activeTab == EditTab.QUICK_EDIT,
                testTag = "edit_tab_quick",
                modifier = Modifier.weight(1f),
                onClick = { onSelectTab(EditTab.QUICK_EDIT) }
            )
            EditTabPill(
                label = "Permissions",
                icon = Icons.Rounded.Security,
                selected = activeTab == EditTab.PERMISSIONS,
                testTag = "edit_tab_permissions",
                modifier = Modifier.weight(1f),
                onClick = { onSelectTab(EditTab.PERMISSIONS) }
            )
            EditTabPill(
                label = "Code Files",
                icon = Icons.Outlined.Code,
                selected = activeTab == EditTab.CODE_FILES,
                testTag = "edit_tab_code",
                modifier = Modifier.weight(1f),
                onClick = { onSelectTab(EditTab.CODE_FILES) }
            )
        }
    }
}

@Composable
private fun EditTabPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent,
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun QuickAppEditContent(
    state: FileEditorUiState,
    onAppNameChange: (String) -> Unit,
    onVersionNameChange: (String) -> Unit,
    onVersionCodeChange: (String) -> Unit,
    onIncrementVersionCode: () -> Unit,
    onPickLogo: () -> Unit,
    onClearLogo: () -> Unit,
    onSaveOnly: () -> Unit,
    onSaveAndRebuild: (BuildTarget) -> Unit,
    onOpenCodeTab: () -> Unit
) {
    val logoBitmap = remember(state.quickLogoBitmap) { state.quickLogoBitmap?.asImageBitmap() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Project header banner
        state.project?.let { proj ->
            MohasinCard(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = proj.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = proj.repoFullName,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (state.isLoadingQuickMeta) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
            )
        }

        state.errorMessage?.let { MessageBanner(text = it, isError = true) }
        state.successMessage?.let { MessageBanner(text = it, isError = false) }

        if (state.isCommitting && !state.commitProgressText.isNullOrBlank()) {
            MohasinCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.4.dp)
                    Text(
                        text = state.commitProgressText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // App Name & Version card
        MohasinCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "App Name & Version",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    value = state.quickAppName,
                    onValueChange = onAppNameChange,
                    label = { Text("App Name (app_name)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_edit_app_name"),
                    shape = RoundedCornerShape(14.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    OutlinedTextField(
                        value = state.quickVersionName,
                        onValueChange = onVersionNameChange,
                        label = { Text("Version Name") },
                        placeholder = { Text("1.0.1") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("quick_edit_version_name"),
                        shape = RoundedCornerShape(14.dp)
                    )
                    OutlinedTextField(
                        value = state.quickVersionCodeText,
                        onValueChange = onVersionCodeChange,
                        label = { Text("Code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                        modifier = Modifier
                            .weight(0.8f)
                            .testTag("quick_edit_version_code"),
                        shape = RoundedCornerShape(14.dp)
                    )
                    OutlinedButton(
                        onClick = onIncrementVersionCode,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .height(54.dp)
                            .testTag("quick_edit_bump_version"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Increment Version Code by 1",
                            modifier = Modifier.size(16.dp)
                        )
                        Text("1")
                    }
                }
            }
        }

        // Custom App Logo card
        MohasinCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "App Logo (Icon)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(60.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (state.isLoadingLogo) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            } else if (logoBitmap != null) {
                                Image(
                                    bitmap = logoBitmap,
                                    contentDescription = "Selected new app logo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(16.dp))
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.AddPhotoAlternate,
                                    contentDescription = "Choose logo",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.quickLogoName.ifBlank { "Choose a new logo" },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (logoBitmap != null) {
                                "All icon sizes will be updated together in the repository"
                            } else {
                                "Pick a PNG/JPG from your gallery (optional)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (logoBitmap != null) {
                        IconButton(onClick = onClearLogo) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Remove logo",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onPickLogo,
                        enabled = !state.isLoadingLogo,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quick_edit_pick_logo"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (logoBitmap != null) "Change" else "Pick")
                    }
                }
            }
        }

        // Save-only button & jump to code editor
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSaveOnly,
                enabled = state.canSaveQuickEdit,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 50.dp)
                    .testTag("quick_edit_save_only"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Save,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Save Only", maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenCodeTab,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Code,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Code Files", maxLines = 1)
            }
        }

        // Three Release / Build buttons to save & rebuild right away
        BuildTargetButtonsCard(
            title = "Save Edits & Rebuild",
            subtitle = "Saves changes to GitHub and starts compiling your selected target",
            enabled = state.canSaveQuickEdit,
            loadingTarget = if (state.isCommitting) state.quickSavingTarget else null,
            onSelectTarget = onSaveAndRebuild
        )

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun FileCategoryChipsRow(
    selected: FileCategoryFilter,
    onSelect: (FileCategoryFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FileCategoryFilter.entries.forEach { cat ->
            FilterChip(
                selected = selected == cat,
                onClick = { onSelect(cat) },
                label = { Text(cat.labelBn, style = MaterialTheme.typography.labelMedium) }
            )
        }
    }
}

@Composable
internal fun CodeFileListRow(
    entry: GitTreeEntry,
    onClick: () -> Unit
) {
    val ext = entry.path.substringAfterLast('.', "").uppercase().take(6).ifBlank { "FILE" }
    val chipColor = when (ext) {
        "KT", "JAVA" -> MaterialTheme.colorScheme.primaryContainer
        "XML" -> MohasinTheme.extended.successContainer
        "KTS", "GRADLE" -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val chipText = when (ext) {
        "KT", "JAVA" -> MaterialTheme.colorScheme.primary
        "XML" -> MohasinTheme.extended.success
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val fileName = entry.path.substringAfterLast('/')
    val folderPath = entry.path.substringBeforeLast('/', "")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = chipColor
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (ext == "FILE") {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = chipText,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Text(
                            text = ext,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            fontWeight = FontWeight.Bold,
                            color = chipText
                        )
                    }
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (folderPath.isNotBlank()) {
                    Text(
                        text = folderPath,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            entry.size?.takeIf { it > 0L }?.let { size ->
                Text(
                    text = FormatUtils.formatBytes(size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
