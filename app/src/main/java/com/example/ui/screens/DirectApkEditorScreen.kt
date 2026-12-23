package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.FormatUtils
import com.example.ui.components.MessageBanner
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.DirectApkEditorViewModel
import com.example.ui.viewmodel.DirectApkTab

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectApkEditorScreen(
    viewModel: DirectApkEditorViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ext = MohasinTheme.extended

    val apkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importApk(uri)
        }
    }

    val iconPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.pickReplacementIcon(uri)
        }
    }

    val saveApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        if (uri != null) {
            viewModel.exportPatchedApk(uri)
        }
    }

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
                        modifier = Modifier.testTag("direct_apk_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.direct_apk_editor_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = state.loadedApk?.displayName ?: "Edit & re-sign phone .apk offline",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            apkPicker.launch(
                                arrayOf(
                                    "application/vnd.android.package-archive",
                                    "application/octet-stream",
                                    "*/*"
                                )
                            )
                        },
                        enabled = !state.isLoadingApk && !state.isBuilding,
                        modifier = Modifier.testTag("direct_apk_pick_action")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileOpen,
                            contentDescription = stringResource(R.string.cd_import_apk),
                            tint = MaterialTheme.colorScheme.primary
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
            ) {
                val loaded = state.loadedApk
                if (loaded == null) {
                    // Empty state: prominent Import APK hero card
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        state.errorMessage?.let { MessageBanner(text = it, isError = true) }

                        MohasinCard(
                            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 20.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(22.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    modifier = Modifier.size(72.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.Android,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(38.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "Import APK from Phone",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Pick any .apk file stored on your device. Edit app name, version, package ID, icon, and permissions — then re-sign (v1 + v2) and install directly, completely offline.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = {
                                        apkPicker.launch(
                                            arrayOf(
                                                "application/vnd.android.package-archive",
                                                "application/octet-stream",
                                                "*/*"
                                            )
                                        )
                                    },
                                    enabled = !state.isLoadingApk,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .testTag("direct_apk_import_button"),
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    if (state.isLoadingApk) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.4.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text("Reading APK…")
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.FileOpen,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Select .apk File")
                                    }
                                }
                            }
                        }

                        MohasinCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "What you can edit directly",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                FeatureBullet("Add new or custom Android permissions (46+ catalog)")
                                FeatureBullet("Toggle existing APK permissions ON / OFF")
                                FeatureBullet("Change App Name, Version Name, Version Code & Debuggable")
                                FeatureBullet("Optional Package Name rename (clone mode)")
                                FeatureBullet("Replace raster launcher icons when available")
                                FeatureBullet("Zipaligns & signs with APK Signature Scheme v1 + v2")
                            }
                        }
                    }
                } else {
                    // Tabs when APK is loaded
                    PrimaryTabRow(
                        selectedTabIndex = state.selectedTab.ordinal,
                        containerColor = MaterialTheme.colorScheme.background
                    ) {
                        DirectApkTab.entries.forEach { tab ->
                            val icon = when (tab) {
                                DirectApkTab.INFO -> Icons.Rounded.Tune
                                DirectApkTab.PERMISSIONS -> Icons.Rounded.Security
                            }
                            val title = if (tab == DirectApkTab.PERMISSIONS) {
                                "${tab.label} (${state.permissions.size})"
                            } else {
                                tab.label
                            }
                            Tab(
                                selected = state.selectedTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                modifier = Modifier.testTag("direct_apk_tab_${tab.name.lowercase()}")
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        state.errorMessage?.let { MessageBanner(text = it, isError = true) }
                        state.successMessage?.let { MessageBanner(text = it, isError = false) }

                        if (state.isBuilding) {
                            MohasinCard(
                                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = state.buildStatusText.ifBlank { "Rebuilding APK…" },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    LinearProgressIndicator(
                                        progress = { state.buildProgress.coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                    )
                                }
                            }
                        }

                        if (state.selectedTab == DirectApkTab.INFO) {
                            // Summary Header Card
                            MohasinCard {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    val previewBmp = state.replacementIconBitmap ?: loaded.iconPreview
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.size(56.dp)
                                    ) {
                                        if (previewBmp != null) {
                                            Image(
                                                bitmap = previewBmp.asImageBitmap(),
                                                contentDescription = "APK launcher icon",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Android,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(30.dp)
                                                )
                                            }
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = state.appLabelInput.ifBlank { loaded.displayName },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = loaded.manifestInfo.packageName.ifBlank { "Unknown package" },
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${FormatUtils.formatBytes(loaded.fileSizeBytes)} · ${loaded.entryCount} files · SDK ${loaded.manifestInfo.minSdkVersion ?: "?"}/${loaded.manifestInfo.targetSdkVersion ?: "?"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // App Details Card
                            MohasinCard {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        text = "Manifest Properties",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    OutlinedTextField(
                                        value = state.appLabelInput,
                                        onValueChange = viewModel::updateAppLabel,
                                        label = { Text("App Name (Label)") },
                                        placeholder = {
                                            Text(
                                                if (loaded.manifestInfo.appLabelIsResourceRef) {
                                                    "Currently @string resource — type to override"
                                                } else {
                                                    "Enter new app name"
                                                }
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("direct_apk_label_input"),
                                        shape = RoundedCornerShape(14.dp)
                                    )

                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(
                                            value = state.versionNameInput,
                                            onValueChange = viewModel::updateVersionName,
                                            label = { Text("Version Name") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("direct_apk_version_name_input"),
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        OutlinedTextField(
                                            value = state.versionCodeInput,
                                            onValueChange = viewModel::updateVersionCode,
                                            label = { Text("Version Code") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            trailingIcon = {
                                                IconButton(onClick = viewModel::incrementVersionCode) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Add,
                                                        contentDescription = "Increment version code"
                                                    )
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("direct_apk_version_code_input"),
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                    }

                                    OutlinedTextField(
                                        value = state.packageNameInput,
                                        onValueChange = viewModel::updatePackageName,
                                        label = { Text("Package Name (Optional clone)") },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("direct_apk_package_input"),
                                        shape = RoundedCornerShape(14.dp)
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Debuggable",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "Allow USB debugging & inspection on this APK",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = state.debuggable,
                                            onCheckedChange = viewModel::updateDebuggable,
                                            modifier = Modifier.testTag("direct_apk_debuggable_switch")
                                        )
                                    }
                                }
                            }

                            // Launcher Icon Replacement Card
                            MohasinCard {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Launcher Icon",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (loaded.rasterIconPaths.isEmpty()) {
                                        Text(
                                            text = "This APK uses adaptive XML vector icons only. PNG/WebP icon replacement is not available for it.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Text(
                                            text = "Found ${loaded.rasterIconPaths.size} raster icon files (PNG/WebP). Pick an image to replace them.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    iconPicker.launch(
                                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                    )
                                                },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("direct_apk_pick_icon_button"),
                                                shape = RoundedCornerShape(14.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Image,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(if (state.replacementIconBitmap != null) "Change Icon" else "Pick New Icon")
                                            }
                                            if (state.replacementIconBitmap != null) {
                                                TextButton(onClick = viewModel::clearReplacementIcon) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = "Remove replacement icon",
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Reset")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // Permissions Tab: full searchable catalog + custom adder + ON/OFF switches
                            PermissionsCatalogCards(
                                activePermissions = state.permissions,
                                searchQuery = state.permissionSearch,
                                selectedCategory = state.permissionCategory,
                                customPermissionInput = state.customPermissionInput,
                                enabled = !state.isBuilding,
                                onSearchChange = viewModel::updatePermissionSearch,
                                onCategoryChange = viewModel::updatePermissionCategory,
                                onTogglePermission = viewModel::togglePermission,
                                onCustomPermissionChange = viewModel::updateCustomPermissionInput,
                                onAddCustomPermission = viewModel::addCustomPermission
                            )
                        }

                        // Build & Sign primary action
                        Button(
                            onClick = viewModel::buildAndSignApk,
                            enabled = state.canBuild,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("direct_apk_build_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Build,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (state.isBuilding) "Rebuilding & Signing…" else "Save & Sign APK (v1 + v2)")
                        }

                        // Post-build Install + Save As actions
                        state.patchedApkFile?.let { outFile ->
                            MohasinCard(
                                containerColor = ext.successContainer,
                                borderColor = ext.success.copy(alpha = 0.45f)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = ext.success
                                        )
                                        Text(
                                            text = "Signed APK Ready (${FormatUtils.formatBytes(outFile.length())})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = ext.success
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = viewModel::installPatchedApk,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 50.dp)
                                                .testTag("direct_apk_install_button"),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = ext.success,
                                                contentColor = MaterialTheme.colorScheme.onSecondary
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.InstallMobile,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Install", maxLines = 1)
                                        }
                                        OutlinedButton(
                                            onClick = { saveApkLauncher.launch(state.suggestedOutputName) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 50.dp)
                                                .testTag("direct_apk_export_button"),
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, ext.success),
                                            contentPadding = PaddingValues(horizontal = 10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                                tint = ext.success
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Save As", color = ext.success, maxLines = 1)
                                        }
                                    }
                                    Text(
                                        text = "Note: If the original app is already installed with a different developer signature, uninstall it first before installing this re-signed copy.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureBullet(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
