package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.FormatUtils
import com.example.ui.components.KeystoreConfigCard
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.OfflineBuilderUiState
import com.example.ui.viewmodel.OfflineBuilderViewModel

@Composable
internal fun OfflineApkBuildTab(
    state: OfflineBuilderUiState,
    viewModel: OfflineBuilderViewModel,
    onPickBaseApk: () -> Unit,
    onPickIcon: () -> Unit,
    onPickWebAsset: () -> Unit,
    onPickKeystore: () -> Unit
) {
    val ext = MohasinTheme.extended
    val loaded = state.loadedApk

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Step 1: Select Base APK
        MohasinCard(
            borderColor = if (loaded != null) ext.success.copy(alpha = 0.45f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val previewBmp = state.replacementIcon ?: loaded?.iconPreview
                    if (previewBmp != null) {
                        Image(
                            bitmap = previewBmp.asImageBitmap(),
                            contentDescription = "App icon preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Android,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = loaded?.displayName ?: "1. Select Base APK",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (loaded != null) {
                                "${loaded.manifestInfo.packageName} · ${FormatUtils.formatBytes(loaded.fileSizeBytes)}"
                            } else {
                                "Pick any .apk from phone storage to rebuild & sign offline"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (loaded != null) {
                        IconButton(
                            onClick = viewModel::clearLoadedApk,
                            modifier = Modifier.testTag("offline_clear_apk_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Remove selected APK"
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = onPickBaseApk,
                    enabled = !state.isImportingApk && !state.isBuilding,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("offline_pick_apk_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (state.isImportingApk) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Inspecting APK…")
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.FileOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (loaded != null) "Change Base APK" else "Choose .apk File")
                    }
                }
            }
        }

        if (loaded != null) {
            // Step 2: App Identity & Manifest Patch
            MohasinCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "2. App Identity & Version",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = state.appLabelInput,
                        onValueChange = viewModel::updateAppLabel,
                        label = { Text("App Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("offline_app_label_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = state.packageNameInput,
                        onValueChange = viewModel::updatePackageName,
                        label = { Text("Package Name") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("offline_package_name_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = state.versionNameInput,
                            onValueChange = viewModel::updateVersionName,
                            label = { Text("Version Name") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("offline_version_name_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = state.versionCodeInput,
                            onValueChange = viewModel::updateVersionCode,
                            label = { Text("Version Code") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("offline_version_code_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Debuggable Build",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Enable android:debuggable in manifest",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.debuggableEnabled,
                            onCheckedChange = viewModel::updateDebuggable,
                            modifier = Modifier.testTag("offline_debuggable_switch")
                        )
                    }
                }
            }

            // Step 3: Icon & Optional Offline Web Assets Injection
            MohasinCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "3. Icon & Web Assets (Optional)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickIcon,
                            enabled = !state.isBuilding,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("offline_pick_apk_icon_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = if (state.replacementIcon != null) Icons.Rounded.CheckCircle else Icons.Outlined.Image,
                                contentDescription = null,
                                tint = if (state.replacementIcon != null) ext.success else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = state.replacementIconName.ifBlank { "Replace App Icon" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (state.replacementIcon != null) {
                            IconButton(onClick = viewModel::clearApkIcon) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove replacement icon")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickWebAsset,
                            enabled = !state.isLoadingApkAsset && !state.isBuilding,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("offline_pick_apk_asset_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (state.isLoadingApkAsset) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Reading…")
                            } else {
                                Icon(
                                    imageVector = if (state.apkWebAsset != null) Icons.Rounded.CheckCircle else Icons.Outlined.Code,
                                    contentDescription = null,
                                    tint = if (state.apkWebAsset != null) ext.success else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = state.apkWebAsset?.displayName ?: "Inject HTML / Web ZIP into assets/www/",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (state.apkWebAsset != null) {
                            IconButton(onClick = viewModel::clearApkWebAsset) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove web asset bundle")
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = viewModel::togglePermissionsEditor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("offline_toggle_permissions_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (state.showPermissionsEditor) {
                                "Hide Permissions (${state.permissions.size} ON)"
                            } else {
                                "Edit Permissions (${state.permissions.size} ON)"
                            }
                        )
                    }
                }
            }

            AnimatedVisibility(visible = state.showPermissionsEditor) {
                PermissionsCatalogCards(
                    activePermissions = state.permissions,
                    searchQuery = state.permSearchQuery,
                    selectedCategory = state.permSelectedCategory,
                    customPermissionInput = state.customPermInput,
                    enabled = !state.isBuilding,
                    onSearchChange = viewModel::updatePermSearch,
                    onCategoryChange = viewModel::updatePermCategory,
                    onTogglePermission = viewModel::togglePermission,
                    onCustomPermissionChange = viewModel::updateCustomPermInput,
                    onAddCustomPermission = viewModel::addCustomPermission
                )
            }

            // Step 4: Signing Keystore (Auto / Manual Switch)
            KeystoreConfigCard(
                autoKeystoreEnabled = state.autoKeystoreEnabled,
                manualMode = state.manualKeystoreMode,
                keyAlias = state.manualKeystoreAlias,
                storePassword = state.manualStorePassword,
                keyPassword = state.manualKeyPassword,
                importedFileName = state.importedKeystoreName,
                hasImportedFile = state.importedKeystoreBytes != null,
                isLoadingFile = state.isLoadingKeystore,
                onAutoToggle = viewModel::updateAutoKeystoreEnabled,
                onSelectManualMode = viewModel::updateManualKeystoreMode,
                onKeyAliasChange = viewModel::updateManualKeystoreAlias,
                onStorePasswordChange = viewModel::updateManualStorePassword,
                onKeyPasswordChange = viewModel::updateManualKeyPassword,
                onPickKeystoreFile = onPickKeystore,
                onClearKeystoreFile = viewModel::clearImportedKeystore
            )

            // Build Button
            Button(
                onClick = viewModel::startOfflineApkBuild,
                enabled = state.canBuildApk,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("offline_build_apk_button"),
                shape = RoundedCornerShape(16.dp)
            ) {
                if (state.isBuilding) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Building Offline…", fontWeight = FontWeight.Bold)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Build & Sign APK Offline", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
