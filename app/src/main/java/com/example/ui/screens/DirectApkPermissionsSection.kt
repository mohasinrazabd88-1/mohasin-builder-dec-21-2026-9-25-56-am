package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ManifestPermissionPatcher
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme

/**
 * Reusable searchable, categorized Android permissions editor with ON/OFF switches
 * and a quick custom-permission adder. Shared by both Direct APK Editor and Project Editor.
 */
@Composable
internal fun PermissionsCatalogCards(
    activePermissions: List<String>,
    searchQuery: String,
    selectedCategory: String,
    customPermissionInput: String,
    enabled: Boolean,
    onSearchChange: (String) -> Unit,
    onCategoryChange: (String) -> Unit,
    onTogglePermission: (permissionName: String, turnOn: Boolean) -> Unit,
    onCustomPermissionChange: (String) -> Unit,
    onAddCustomPermission: () -> Unit
) {
    val ext = MohasinTheme.extended

    val filteredCatalog = remember(searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        ManifestPermissionPatcher.COMMON_PERMISSIONS.filter { item ->
            val catMatch = selectedCategory == "All" || item.category == selectedCategory
            val qMatch = q.isEmpty() ||
                item.labelBn.lowercase().contains(q) ||
                item.descriptionBn.lowercase().contains(q) ||
                item.name.lowercase().contains(q)
            catMatch && qMatch
        }
    }

    val customActive = remember(activePermissions) {
        activePermissions.filter { perm ->
            ManifestPermissionPatcher.COMMON_PERMISSIONS.none { it.name == perm }
        }
    }

    // Add New / Custom Permission card at the top for instant access
    MohasinCard(
        containerColor = MaterialTheme.colorScheme.surface,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Add New Permission",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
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
            Text(
                text = "Type a short name like NFC or a full Android permission name to add it immediately.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = customPermissionInput,
                    onValueChange = onCustomPermissionChange,
                    label = { Text("e.g. NFC or android.permission.NFC") },
                    singleLine = true,
                    enabled = enabled,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("custom_permission_input"),
                    shape = RoundedCornerShape(14.dp)
                )
                Button(
                    onClick = onAddCustomPermission,
                    enabled = enabled && customPermissionInput.isNotBlank(),
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .height(54.dp)
                        .testTag("add_custom_permission_button"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            }
        }
    }

    // Active custom/extra permissions not in the standard catalog
    if (customActive.isNotEmpty()) {
        MohasinCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Custom & App Permissions (${customActive.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                customActive.forEachIndexed { idx, perm ->
                    if (idx > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    val slug = perm.substringAfterLast('.').lowercase()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ManifestPermissionPatcher.shortLabel(perm),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = perm,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "ON",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            fontWeight = FontWeight.Bold,
                            color = ext.success
                        )
                        Switch(
                            checked = true,
                            onCheckedChange = { onTogglePermission(perm, false) },
                            enabled = enabled,
                            modifier = Modifier.testTag("custom_perm_switch_$slug")
                        )
                    }
                }
            }
        }
    }

    // Search + Category Filter + Standard Catalog Toggles
    MohasinCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Android Permission Catalog (${filteredCatalog.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search permissions…") },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("permission_search_input"),
                shape = RoundedCornerShape(14.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ManifestPermissionPatcher.PERMISSION_CATEGORIES.forEach { cat ->
                    FilterChip(
                        selected = cat == selectedCategory,
                        onClick = { onCategoryChange(cat) },
                        label = { Text(cat, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.testTag("perm_cat_${cat.lowercase().replace(" ", "_")}")
                    )
                }
            }

            if (filteredCatalog.isEmpty()) {
                Text(
                    text = "No permissions match \"$searchQuery\". Use \"Add New Permission\" above to add any custom name.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                filteredCatalog.forEachIndexed { idx, item ->
                    if (idx > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    val isOn = item.name in activePermissions
                    val slug = item.name.substringAfterLast('.').lowercase()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.labelBn,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.descriptionBn,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (isOn) "ON" else "OFF",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            fontWeight = FontWeight.Bold,
                            color = if (isOn) ext.success else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Switch(
                            checked = isOn,
                            onCheckedChange = { turnOn -> onTogglePermission(item.name, turnOn) },
                            enabled = enabled,
                            modifier = Modifier.testTag("perm_switch_$slug")
                        )
                    }
                }
            }
        }
    }
}
