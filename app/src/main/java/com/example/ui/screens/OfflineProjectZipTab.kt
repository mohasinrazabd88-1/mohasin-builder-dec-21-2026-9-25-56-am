package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.example.ui.components.KeystoreConfigCard
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.OfflineBuilderUiState
import com.example.ui.viewmodel.OfflineBuilderViewModel
import com.example.ui.viewmodel.WebSourceType

@Composable
internal fun OfflineProjectZipTab(
    state: OfflineBuilderUiState,
    viewModel: OfflineBuilderViewModel,
    onPickHtmlOrZip: () -> Unit,
    onPickIcon: () -> Unit,
    onPickKeystore: () -> Unit
) {
    val ext = MohasinTheme.extended

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MohasinCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Offline Android Project Packager",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Creates a complete Kotlin WebView Gradle project ZIP (with optional icons & keystore) without internet. Build the ZIP on GitHub or Android Studio anytime later.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.zipSourceType == WebSourceType.HTML_FILE,
                        onClick = { viewModel.updateZipSourceType(WebSourceType.HTML_FILE) },
                        leadingIcon = {
                            Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("HTML / ZIP") },
                        modifier = Modifier.testTag("offline_zip_source_html_chip")
                    )
                    FilterChip(
                        selected = state.zipSourceType == WebSourceType.WEB_LINK,
                        onClick = { viewModel.updateZipSourceType(WebSourceType.WEB_LINK) },
                        leadingIcon = {
                            Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Website URL") },
                        modifier = Modifier.testTag("offline_zip_source_url_chip")
                    )
                }

                if (state.zipSourceType == WebSourceType.HTML_FILE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickHtmlOrZip,
                            enabled = !state.isLoadingZipHtml && !state.isBuilding,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("offline_zip_pick_html_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (state.isLoadingZipHtml) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Reading…")
                            } else {
                                Icon(
                                    imageVector = if (state.zipHtmlAsset != null) Icons.Rounded.CheckCircle else Icons.Outlined.Code,
                                    contentDescription = null,
                                    tint = if (state.zipHtmlAsset != null) ext.success else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = state.zipHtmlAsset?.displayName ?: "Choose index.html or website .zip",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (state.zipHtmlAsset != null) {
                            IconButton(onClick = viewModel::clearZipHtml) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove HTML file")
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = state.zipWebUrl,
                        onValueChange = viewModel::updateZipWebUrl,
                        label = { Text("Website URL") },
                        placeholder = { Text("https://example.com") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("offline_zip_url_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }
        }

        MohasinCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "App Details",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = state.zipAppName,
                    onValueChange = viewModel::updateZipAppName,
                    label = { Text("App Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("offline_zip_app_name_input"),
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = state.zipPackageName,
                    onValueChange = viewModel::updateZipPackageName,
                    label = { Text("Package Name (optional)") },
                    placeholder = { Text("com.mohasin.myapp") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("offline_zip_package_input"),
                    shape = RoundedCornerShape(12.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = state.zipVersionName,
                        onValueChange = viewModel::updateZipVersionName,
                        label = { Text("Version Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = state.zipVersionCode,
                        onValueChange = viewModel::updateZipVersionCode,
                        label = { Text("Version Code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.zipIcon?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Selected logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                    OutlinedButton(
                        onClick = onPickIcon,
                        enabled = !state.isBuilding,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("offline_zip_pick_icon_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (state.zipIcon != null) Icons.Rounded.CheckCircle else Icons.Outlined.Image,
                            contentDescription = null,
                            tint = if (state.zipIcon != null) ext.success else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = state.zipIconName.ifBlank { "Add Custom App Icon (Optional)" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (state.zipIcon != null) {
                        IconButton(onClick = viewModel::clearZipIcon) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove logo")
                        }
                    }
                }
            }
        }

        MohasinCard {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "WebView & Signing Options",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                OfflineToggleRow("JavaScript Enabled", state.zipJsEnabled, viewModel::updateZipJsEnabled)
                OfflineToggleRow("Pull to Refresh", state.zipPullToRefresh, viewModel::updateZipPullToRefresh)
                OfflineToggleRow("Pinch to Zoom", state.zipAllowZoom, viewModel::updateZipAllowZoom)
                OfflineToggleRow("Fullscreen Mode", state.zipFullscreen, viewModel::updateZipFullscreen)
                OfflineToggleRow("Open External Links in Browser", state.zipExternalLinks, viewModel::updateZipExternalLinks)
                OfflineToggleRow("Bundle Signing Keystore (.jks)", state.zipIncludeKeystore, viewModel::updateZipIncludeKeystore)
            }
        }

        AnimatedVisibility(visible = state.zipIncludeKeystore) {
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
        }

        Button(
            onClick = viewModel::startOfflineProjectZipBuild,
            enabled = state.canGenerateProjectZip,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("offline_generate_zip_button"),
            shape = RoundedCornerShape(16.dp)
        ) {
            if (state.isBuilding) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(10.dp))
                Text("Packaging ZIP…", fontWeight = FontWeight.Bold)
            } else {
                Icon(
                    imageVector = Icons.Outlined.FolderZip,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Generate Offline Project ZIP", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun OfflineToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
