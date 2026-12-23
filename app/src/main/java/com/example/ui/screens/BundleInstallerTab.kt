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
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.FormatUtils
import com.example.core.PackageBundleInfo
import com.example.core.PackageInstallEvent
import com.example.ui.components.MessageBanner
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.BackupFileManagerUiState

@Composable
internal fun BundleInstallerTabContent(
    state: BackupFileManagerUiState,
    onPickBundle: () -> Unit,
    onInstallNow: () -> Unit,
    onEditInApkEditor: (PackageBundleInfo) -> Unit
) {
    val ext = MohasinTheme.extended
    val bundle = state.loadedBundle
    val isInstalling = state.installEvent is PackageInstallEvent.Installing

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Picker card
        MohasinCard(
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Inventory2,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
                Text(
                    text = "APK · APKS · XAPK Installer",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Install standalone .apk files or multi-part split bundles (.apks, .xapk, .apkm) using Android's native PackageInstaller session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onPickBundle,
                    enabled = !state.isInspectingBundle && !isInstalling,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("bundle_pick_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (state.isInspectingBundle) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.4.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Inspecting Archive…")
                    } else {
                        Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Select APK / APKS / XAPK")
                    }
                }
            }
        }

        // Live PackageInstaller status banner
        when (val ev = state.installEvent) {
            is PackageInstallEvent.Idle -> Unit
            is PackageInstallEvent.Installing -> {
                MohasinCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = ev.message,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        LinearProgressIndicator(
                            progress = { ev.progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                        )
                    }
                }
            }
            is PackageInstallEvent.ConfirmationLaunched -> {
                MessageBanner(
                    text = "Installer dialog opened for ${ev.label}. Confirm installation to finish.",
                    isError = false
                )
            }
            is PackageInstallEvent.Success -> {
                MessageBanner(text = ev.message, isError = false)
            }
            is PackageInstallEvent.Error -> {
                MessageBanner(text = ev.message, isError = true)
            }
        }

        // Loaded bundle details & Install actions
        if (bundle != null) {
            MohasinCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = bundle.appLabel ?: bundle.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = bundle.packageName ?: bundle.displayName,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (bundle.isSplitBundle) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                ext.successContainer
                            }
                        ) {
                            Text(
                                text = bundle.bundleType.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                fontWeight = FontWeight.Bold,
                                color = if (bundle.isSplitBundle) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    ext.success
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Size", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(FormatUtils.formatBytes(bundle.totalSizeBytes), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    if (!bundle.versionName.isNullOrBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Version", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = "${bundle.versionName}${bundle.versionCode?.let { " ($it)" }.orEmpty()}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (bundle.isSplitBundle) {
                        Text(
                            text = "Included split APKs (${bundle.apkEntries.size}):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                bundle.apkEntries.take(8).forEach { entry ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = ext.success,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = entry,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (bundle.apkEntries.size > 8) {
                                    Text(
                                        text = "+${bundle.apkEntries.size - 8} more splits…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (bundle.obbEntries.isNotEmpty()) {
                        MessageBanner(
                            text = "Found ${bundle.obbEntries.size} OBB data file(s) inside this XAPK. APKs will install automatically; copy OBB files manually if required by the game.",
                            isError = false
                        )
                    }

                    Button(
                        onClick = onInstallNow,
                        enabled = !isInstalling,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("bundle_install_now_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (isInstalling) "Installing…" else "Install ${bundle.bundleType.label} Now")
                    }

                    if (!bundle.isSplitBundle) {
                        OutlinedButton(
                            onClick = { onEditInApkEditor(bundle) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("bundle_edit_apk_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Edit in Direct APK Editor")
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
