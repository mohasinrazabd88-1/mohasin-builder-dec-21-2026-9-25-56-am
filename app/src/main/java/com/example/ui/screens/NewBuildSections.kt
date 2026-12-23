package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.UploadFile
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
import com.example.core.WebAppProjectGenerator
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.BuildMode
import com.example.ui.viewmodel.NewBuildUiState
import com.example.ui.viewmodel.WebSourceType

@Composable
internal fun BuildModeSelectorCard(
    selectedMode: BuildMode,
    onSelectMode: (BuildMode) -> Unit
) {
    MohasinCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Select Project Type",
                style = MaterialTheme.typography.titleMedium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ModeOptionTile(
                    title = "Android ZIP",
                    subtitle = "Gradle Project",
                    icon = Icons.Outlined.FolderZip,
                    selected = selectedMode == BuildMode.ANDROID_ZIP,
                    testTag = "mode_android_zip",
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectMode(BuildMode.ANDROID_ZIP) }
                )
                ModeOptionTile(
                    title = "Web App / Link",
                    subtitle = "HTML or URL → APK",
                    icon = Icons.Outlined.Language,
                    selected = selectedMode == BuildMode.WEB_APP,
                    testTag = "mode_web_app",
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectMode(BuildMode.WEB_APP) }
                )
            }
        }
    }
}

@Composable
private fun ModeOptionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier
            .heightIn(min = 68.dp)
            .testTag(testTag)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun WebAppSourceCard(
    state: NewBuildUiState,
    onSelectSourceType: (WebSourceType) -> Unit,
    onUrlChange: (String) -> Unit,
    onPickHtmlFile: () -> Unit,
    onAppNameChange: (String) -> Unit,
    onPackageNameChange: (String) -> Unit,
    onToggleJs: (Boolean) -> Unit,
    onTogglePullToRefresh: (Boolean) -> Unit,
    onToggleZoom: (Boolean) -> Unit,
    onToggleFullscreen: (Boolean) -> Unit,
    onToggleExternalLinks: (Boolean) -> Unit
) {
    val sourceReady = when (state.webSourceType) {
        WebSourceType.WEB_LINK -> WebAppProjectGenerator.isValidUrl(state.webUrl)
        WebSourceType.HTML_FILE -> state.htmlFileBytes != null && state.htmlFileBytes.isNotEmpty()
    }
    val urlInvalid = state.webSourceType == WebSourceType.WEB_LINK &&
        state.webUrl.isNotBlank() &&
        !WebAppProjectGenerator.isValidUrl(state.webUrl)

    MohasinCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StepHeaderBadge(
                stepNumber = "2",
                title = "Enter Web Link or HTML",
                subtitle = "Builds a complete WebView Android app with AndroidX libraries",
                isDone = sourceReady
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SourceTypePill(
                    label = "Web Link (URL)",
                    icon = Icons.Outlined.Link,
                    selected = state.webSourceType == WebSourceType.WEB_LINK,
                    testTag = "web_source_link_tab",
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectSourceType(WebSourceType.WEB_LINK) }
                )
                SourceTypePill(
                    label = "HTML / ZIP File",
                    icon = Icons.Outlined.Code,
                    selected = state.webSourceType == WebSourceType.HTML_FILE,
                    testTag = "web_source_html_tab",
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectSourceType(WebSourceType.HTML_FILE) }
                )
            }

            if (state.webSourceType == WebSourceType.WEB_LINK) {
                OutlinedTextField(
                    value = state.webUrl,
                    onValueChange = onUrlChange,
                    label = { Text("Website URL") },
                    placeholder = { Text("https://example.com") },
                    singleLine = true,
                    isError = urlInvalid,
                    supportingText = {
                        Text(
                            text = if (urlInvalid) {
                                "Enter a valid URL, e.g., https://example.com"
                            } else {
                                "https:// is added automatically if omitted"
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("web_url_input"),
                    shape = RoundedCornerShape(12.dp)
                )
            } else {
                OutlinedButton(
                    onClick = onPickHtmlFile,
                    enabled = !state.isLoadingHtmlFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .testTag("pick_html_file_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.5.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                    )
                ) {
                    if (state.isLoadingHtmlFile) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Loading file…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.UploadFile,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = state.htmlFileName.ifBlank { "Pick HTML or Website ZIP" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                state.htmlFileBytes?.let { bytes ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MohasinTheme.extended.successContainer.copy(alpha = 0.6f)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MohasinTheme.extended.success,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "${if (state.htmlIsZip) "ZIP Website Bundle" else "HTML File"} · ${FormatUtils.formatBytes(bytes.size.toLong())}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = state.customProjectName,
                onValueChange = onAppNameChange,
                label = { Text("App Name") },
                placeholder = { Text("My Web App") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("web_app_name_input"),
                shape = RoundedCornerShape(12.dp)
            )

            val resolvedPkg = remember(state.packageName, state.customProjectName) {
                WebAppProjectGenerator.sanitizePackageName(
                    state.packageName,
                    state.customProjectName.ifBlank { "webapp" }
                )
            }
            OutlinedTextField(
                value = state.packageName,
                onValueChange = onPackageNameChange,
                label = { Text("Package Name (Optional)") },
                placeholder = { Text("com.mohasin.myapp") },
                supportingText = {
                    Text(
                        text = "Resolved: $resolvedPkg",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono)
                    )
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("web_package_name_input"),
                shape = RoundedCornerShape(12.dp)
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "WebView Settings",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    CompactToggleRow("Enable JavaScript", state.webJsEnabled, onToggleJs)
                    CompactToggleRow("Pull-to-Refresh", state.webPullToRefresh, onTogglePullToRefresh)
                    CompactToggleRow("Pinch to Zoom", state.webAllowZoom, onToggleZoom)
                    CompactToggleRow("Fullscreen Mode", state.webFullscreen, onToggleFullscreen)
                    CompactToggleRow("Open External Links in Browser", state.webExternalLinks, onToggleExternalLinks)
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            ) {
                Text(
                    text = "Includes AndroidX WebKit, SwipeRefreshLayout, AppCompat, Material, Core KTX, file upload chooser, back button handling, and offline retry screen.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
private fun SourceTypePill(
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
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun BrandingAndVersionCard(
    versionName: String,
    versionCodeText: String,
    detectedVersionLabel: String?,
    customLogoName: String,
    customLogoBitmap: Bitmap?,
    isLoadingLogo: Boolean,
    onVersionNameChange: (String) -> Unit,
    onVersionCodeChange: (String) -> Unit,
    onIncrementVersionCode: () -> Unit,
    onPickLogo: () -> Unit,
    onClearLogo: () -> Unit
) {
    val logoImageBitmap = remember(customLogoBitmap) { customLogoBitmap?.asImageBitmap() }

    MohasinCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            StepHeaderBadge(
                stepNumber = "3",
                title = "Logo & Update Version",
                subtitle = "Change the app icon and set Play Store version info",
                isDone = versionName.isNotBlank() && (versionCodeText.toIntOrNull() ?: 0) >= 1
            )

            // Custom App Logo Row
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(56.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isLoadingLogo) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp
                                )
                            } else if (logoImageBitmap != null) {
                                Image(
                                    bitmap = logoImageBitmap,
                                    contentDescription = "Selected app logo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(14.dp))
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.AddPhotoAlternate,
                                    contentDescription = "Choose app logo",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (customLogoName.isNotBlank()) customLogoName else "App Logo (Optional)",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (logoImageBitmap != null) {
                                "All adaptive icon sizes will be generated automatically"
                            } else {
                                "Pick a PNG/JPG image from your gallery"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (logoImageBitmap != null) {
                        IconButton(
                            onClick = onClearLogo,
                            modifier = Modifier.testTag("clear_logo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Remove logo",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onPickLogo,
                        enabled = !isLoadingLogo,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("pick_logo_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (logoImageBitmap != null) "Change" else "Pick")
                    }
                }
            }

            // Version Name & Code Update Inputs
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    OutlinedTextField(
                        value = versionName,
                        onValueChange = onVersionNameChange,
                        label = { Text("Version Name") },
                        placeholder = { Text("1.0.0") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("version_name_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = versionCodeText,
                        onValueChange = onVersionCodeChange,
                        label = { Text("Version Code") },
                        placeholder = { Text("1") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                        modifier = Modifier
                            .weight(0.85f)
                            .testTag("version_code_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedButton(
                        onClick = onIncrementVersionCode,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .height(54.dp)
                            .testTag("increment_version_code_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Increment Version Code by 1",
                            modifier = Modifier.size(16.dp)
                        )
                        Text("1")
                    }
                }
                Text(
                    text = if (detectedVersionLabel != null) {
                        "Detected from ZIP: $detectedVersionLabel · Increase Version Code for an update."
                    } else {
                        "Version Code must increase on every update for Play Store."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun StepHeaderBadge(
    stepNumber: String,
    title: String,
    subtitle: String,
    isDone: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = if (isDone) MohasinTheme.extended.success else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isDone) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = stepNumber,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun ValidationCheckItem(label: String, passed: Boolean) {
    val ext = MohasinTheme.extended
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (passed) Icons.Rounded.CheckCircle else Icons.Rounded.Close,
            contentDescription = null,
            tint = if (passed) ext.success else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (passed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
        )
    }
}
