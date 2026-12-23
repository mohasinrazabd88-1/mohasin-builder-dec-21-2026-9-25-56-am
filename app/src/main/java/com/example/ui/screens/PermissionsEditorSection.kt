package com.example.ui.screens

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.BuildTarget
import com.example.ui.components.BuildTargetButtonsCard
import com.example.ui.components.MessageBanner
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.FileEditorUiState

@Composable
internal fun PermissionsEditorContent(
    state: FileEditorUiState,
    onAddPermission: (String) -> Unit,
    onRemovePermission: (String) -> Unit,
    onCustomPermissionChange: (String) -> Unit,
    onAddCustomPermission: () -> Unit,
    onSaveOnly: () -> Unit,
    onSaveAndRebuild: (BuildTarget) -> Unit
) {
    val ext = MohasinTheme.extended
    val activePermissions = state.manifestPermissions
    val manifestReady = state.manifestPathDetected != null && state.manifestOriginalContent != null
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header card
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
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "App Permissions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (manifestReady) {
                            "${activePermissions.size} enabled · AndroidManifest.xml"
                        } else if (state.isLoadingQuickMeta) {
                            "Loading AndroidManifest.xml…"
                        } else {
                            "AndroidManifest.xml not found"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ext.successContainer
                ) {
                    Text(
                        text = "${activePermissions.size} ON",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        fontWeight = FontWeight.Bold,
                        color = ext.success,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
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

        // Shared searchable, categorized 46-permission catalog + custom adder
        PermissionsCatalogCards(
            activePermissions = activePermissions,
            searchQuery = searchQuery,
            selectedCategory = selectedCategory,
            customPermissionInput = state.customPermissionInput,
            enabled = manifestReady && !state.isCommitting,
            onSearchChange = { searchQuery = it },
            onCategoryChange = { selectedCategory = it },
            onTogglePermission = { perm, turnOn ->
                if (turnOn) onAddPermission(perm) else onRemovePermission(perm)
            },
            onCustomPermissionChange = onCustomPermissionChange,
            onAddCustomPermission = onAddCustomPermission
        )

        // Save-only button
        OutlinedButton(
            onClick = onSaveOnly,
            enabled = state.canSaveQuickEdit && manifestReady,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("permissions_save_only"),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Save,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text("Save Permissions Only")
        }

        // Rebuild options
        BuildTargetButtonsCard(
            title = "Save & Rebuild",
            subtitle = "Rebuild your APK or Play Store AAB with updated permissions",
            enabled = state.canSaveQuickEdit && manifestReady,
            loadingTarget = if (state.isCommitting) state.quickSavingTarget else null,
            onSelectTarget = onSaveAndRebuild
        )

        Spacer(Modifier.height(16.dp))
    }
}
