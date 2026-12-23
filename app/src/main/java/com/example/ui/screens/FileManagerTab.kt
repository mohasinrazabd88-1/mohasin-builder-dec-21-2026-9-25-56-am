package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.FileRootLocation
import com.example.core.FileSortOrder
import com.example.core.FormatUtils
import com.example.core.ManagedFileItem
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.BackupFileManagerUiState

@Composable
internal fun FileManagerTabContent(
    state: BackupFileManagerUiState,
    onSelectRoot: (FileRootLocation) -> Unit,
    onLinkFolder: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSortChange: (FileSortOrder) -> Unit,
    onBreadcrumbClick: (Int) -> Unit,
    onOpenFolder: (ManagedFileItem) -> Unit,
    onInstallPackage: (ManagedFileItem) -> Unit,
    onEditApk: (ManagedFileItem) -> Unit,
    onShareFile: (ManagedFileItem) -> Unit,
    onExportFile: (ManagedFileItem) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameItem: (ManagedFileItem, String) -> Unit,
    onDeleteItem: (ManagedFileItem) -> Unit
) {
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ManagedFileItem?>(null) }
    var deleteTarget by remember { mutableStateOf<ManagedFileItem?>(null) }
    val needsFolderLink = state.selectedRoot == FileRootLocation.PHONE_FOLDER && state.linkedFolderUri == null
    val files = state.filteredFiles

    Column(modifier = Modifier.fillMaxSize()) {
        // Root selector strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FileRootLocation.entries.forEach { root ->
                FilterChip(
                    selected = state.selectedRoot == root,
                    onClick = { onSelectRoot(root) },
                    label = { Text(root.label) },
                    modifier = Modifier.testTag("fm_root_${root.name.lowercase()}")
                )
            }
        }

        if (needsFolderLink) {
            Box(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                MohasinCard(
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "Link Any Phone Folder",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Pick a folder like Download or Backups using Android's secure folder picker — no broad storage permissions needed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onLinkFolder,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("fm_link_folder_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Choose Phone Folder")
                        }
                    }
                }
            }
        } else {
            // Search + Actions row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = state.fileSearch,
                        onValueChange = onSearchChange,
                        placeholder = { Text("Search files…") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.fileSearch.isNotEmpty()) {
                                IconButton(onClick = { onSearchChange("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("fm_search_input"),
                        shape = RoundedCornerShape(14.dp)
                    )
                    IconButton(
                        onClick = { showNewFolderDialog = true },
                        modifier = Modifier.testTag("fm_new_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = "New folder",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (state.selectedRoot == FileRootLocation.PHONE_FOLDER) {
                        IconButton(
                            onClick = onLinkFolder,
                            modifier = Modifier.testTag("fm_change_folder_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FolderOpen,
                                contentDescription = "Change linked folder"
                            )
                        }
                    }
                }

                // Breadcrumbs + Sort chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        state.breadcrumbs.forEachIndexed { idx, crumb ->
                            if (idx > 0) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(
                                onClick = { onBreadcrumbClick(idx) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = crumb.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (idx == state.breadcrumbs.lastIndex) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FileSortOrder.entries.forEach { sort ->
                            FilterChip(
                                selected = state.sortOrder == sort,
                                onClick = { onSortChange(sort) },
                                label = { Text(sort.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            if (state.isLoadingFiles) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (files.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = if (state.fileSearch.isNotBlank()) "No files match your search." else "This folder is empty.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(files, key = { it.id }) { item ->
                        FileRowCard(
                            item = item,
                            onClick = {
                                when {
                                    item.isDirectory -> onOpenFolder(item)
                                    item.isInstallablePackage -> onInstallPackage(item)
                                    else -> onShareFile(item)
                                }
                            },
                            onInstall = { onInstallPackage(item) },
                            onEditApk = { onEditApk(item) },
                            onShare = { onShareFile(item) },
                            onExport = { onExportFile(item) },
                            onRename = { renameTarget = item },
                            onDelete = { deleteTarget = item }
                        )
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Create New Folder") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) onCreateFolder(name)
                        showNewFolderDialog = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newName.isNotBlank()) onRenameItem(target, newName)
                        renameTarget = null
                    }
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${if (target.isDirectory) "folder" else "file"}?") },
            text = { Text("\"${target.name}\" will be permanently removed.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteItem(target)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun FileRowCard(
    item: ManagedFileItem,
    onClick: () -> Unit,
    onInstall: () -> Unit,
    onEditApk: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = MohasinTheme.extended
    var menuExpanded by remember { mutableStateOf(false) }

    val iconVector = when {
        item.isDirectory -> Icons.Outlined.Folder
        item.extension == "apk" -> Icons.Outlined.Android
        item.extension in setOf("apks", "xapk", "apkm", "zip") -> Icons.Outlined.Inventory2
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
    val iconTint = when {
        item.isDirectory -> MaterialTheme.colorScheme.primary
        item.extension == "apk" -> ext.success
        item.extension in setOf("apks", "xapk", "apkm") -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("fm_item_${item.name}"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = iconTint.copy(alpha = 0.14f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(iconVector, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (item.isDirectory) {
                        "${item.sizeBytes} item(s)"
                    } else {
                        "${item.extension.uppercase().ifBlank { "FILE" }} · ${FormatUtils.formatBytes(item.sizeBytes)}"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.isInstallablePackage) {
                OutlinedButton(
                    onClick = onInstall,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Install", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "More actions")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (item.isInstallablePackage) {
                        DropdownMenuItem(
                            text = { Text("Install") },
                            leadingIcon = { Icon(Icons.Rounded.InstallMobile, contentDescription = null) },
                            onClick = { menuExpanded = false; onInstall() }
                        )
                    }
                    if (item.isSingleApk) {
                        DropdownMenuItem(
                            text = { Text("Edit in APK Editor") },
                            leadingIcon = { Icon(Icons.Outlined.Android, contentDescription = null) },
                            onClick = { menuExpanded = false; onEditApk() }
                        )
                    }
                    if (!item.isDirectory && item.localFile != null) {
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                            onClick = { menuExpanded = false; onShare() }
                        )
                    }
                    if (!item.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Save As…") },
                            leadingIcon = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
                            onClick = { menuExpanded = false; onExport() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = null) },
                        onClick = { menuExpanded = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}
