package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.ManualKeystoreMode

@Composable
fun KeystoreConfigCard(
    autoKeystoreEnabled: Boolean,
    manualMode: ManualKeystoreMode,
    keyAlias: String,
    storePassword: String,
    keyPassword: String,
    importedFileName: String,
    hasImportedFile: Boolean,
    isLoadingFile: Boolean,
    onAutoToggle: (Boolean) -> Unit,
    onSelectManualMode: (ManualKeystoreMode) -> Unit,
    onKeyAliasChange: (String) -> Unit,
    onStorePasswordChange: (String) -> Unit,
    onKeyPasswordChange: (String) -> Unit,
    onPickKeystoreFile: () -> Unit,
    onClearKeystoreFile: () -> Unit
) {
    var showStorePassword by remember { mutableStateOf(false) }
    var showKeyPassword by remember { mutableStateOf(false) }

    MohasinCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Signing Keystore",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (autoKeystoreEnabled) "Automatic (recommended)" else "Manual (custom keystore)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (autoKeystoreEnabled) {
                            MohasinTheme.extended.success
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }
                Switch(
                    checked = autoKeystoreEnabled,
                    onCheckedChange = onAutoToggle,
                    modifier = Modifier.testTag("keystore_auto_switch")
                )
            }

            if (autoKeystoreEnabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ) {
                    Text(
                        text = "A unique keystore.jks is generated automatically for this project and saved securely.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            AnimatedVisibility(visible = !autoKeystoreEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = manualMode == ManualKeystoreMode.CUSTOM_GENERATE,
                            onClick = { onSelectManualMode(ManualKeystoreMode.CUSTOM_GENERATE) },
                            label = { Text("Custom Generate") },
                            modifier = Modifier.testTag("keystore_mode_custom_chip")
                        )
                        FilterChip(
                            selected = manualMode == ManualKeystoreMode.IMPORT_FILE,
                            onClick = { onSelectManualMode(ManualKeystoreMode.IMPORT_FILE) },
                            label = { Text("Import .jks File") },
                            modifier = Modifier.testTag("keystore_mode_import_chip")
                        )
                    }

                    if (manualMode == ManualKeystoreMode.IMPORT_FILE) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onPickKeystoreFile,
                                enabled = !isLoadingFile,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("import_keystore_file_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                if (isLoadingFile) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Reading…")
                                } else {
                                    Icon(
                                        imageVector = if (hasImportedFile) Icons.Rounded.CheckCircle else Icons.Rounded.UploadFile,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = if (hasImportedFile) MohasinTheme.extended.success else MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (hasImportedFile) importedFileName.ifBlank { "Keystore selected" } else "Choose .jks / .keystore",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (hasImportedFile) {
                                IconButton(
                                    onClick = onClearKeystoreFile,
                                    modifier = Modifier.testTag("clear_keystore_file_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove keystore file"
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = keyAlias,
                        onValueChange = onKeyAliasChange,
                        label = { Text("Key Alias") },
                        placeholder = { Text("mohasin_release") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_keystore_alias_input"),
                        shape = RoundedCornerShape(12.dp)
                    )

                    OutlinedTextField(
                        value = storePassword,
                        onValueChange = onStorePasswordChange,
                        label = {
                            Text(
                                if (manualMode == ManualKeystoreMode.CUSTOM_GENERATE) {
                                    "Keystore Password (min 6 chars)"
                                } else {
                                    "Store Password"
                                }
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                        visualTransformation = if (showStorePassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showStorePassword = !showStorePassword }) {
                                Icon(
                                    imageVector = if (showStorePassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = "Toggle password visibility"
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_store_password_input"),
                        shape = RoundedCornerShape(12.dp)
                    )

                    if (manualMode == ManualKeystoreMode.IMPORT_FILE) {
                        OutlinedTextField(
                            value = keyPassword,
                            onValueChange = onKeyPasswordChange,
                            label = { Text("Key Password (optional if same)") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                            visualTransformation = if (showKeyPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showKeyPassword = !showKeyPassword }) {
                                    Icon(
                                        imageVector = if (showKeyPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Toggle key password visibility"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_key_password_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                    } else {
                        Text(
                            text = "Generates a new RSA-2048 keystore.jks with your exact alias and password.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
