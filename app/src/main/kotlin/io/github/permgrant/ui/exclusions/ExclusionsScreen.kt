package io.github.permgrant.ui.exclusions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.permgrant.ui.state.ExclusionsFilterMode
import io.github.permgrant.ui.state.PermGrantUiState

/**
 * Searchable Exclusions tab allowing users to skip specific packages across all batch runs.
 *
 * @param uiState Current immutable PermGrant UI state snapshot (shape: scalar PermGrantUiState, units: UI state).
 * @param contentPadding Scaffold inner padding applied without double insets (shape: scalar PaddingValues, units: dp).
 * @param onQueryChange Callback updating the live search filter (shape: function (String) -> Unit, units: UI callback).
 * @param onFilterChange Callback selecting an exclusion category chip (shape: function (ExclusionsFilterMode) -> Unit, units: UI callback).
 * @param onToggleExclusion Callback toggling exclusion for one packageName (shape: function (String) -> Unit, units: UI callback).
 * @param onClearAllExclusions Callback clearing all saved exclusions (shape: function () -> Unit, units: UI callback).
 * @param onReloadApps Callback refreshing the installed app catalog from RootService (shape: function () -> Unit, units: UI callback).
 * @param modifier Optional Compose modifier (shape: scalar Modifier, units: layout modifier).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExclusionsScreen(
    uiState: PermGrantUiState,
    contentPadding: PaddingValues,
    onQueryChange: (String) -> Unit,
    onFilterChange: (ExclusionsFilterMode) -> Unit,
    onToggleExclusion: (String) -> Unit,
    onClearAllExclusions: () -> Unit,
    onReloadApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val excludedCount = uiState.settings.scope.excludedPackages.size

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = uiState.exclusionQuery,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Search app name or package") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    if (uiState.exclusionQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Outlined.Clear,
                                contentDescription = "Clear search",
                            )
                        }
                    }
                },
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (mode in ExclusionsFilterMode.entries) {
                    val chipText = if (mode == ExclusionsFilterMode.EXCLUDED && excludedCount > 0) {
                        "${mode.label} ($excludedCount)"
                    } else {
                        mode.label
                    }
                    FilterChip(
                        selected = uiState.exclusionFilter == mode,
                        onClick = { onFilterChange(mode) },
                        label = { Text(chipText) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Showing ${uiState.filteredExclusionApps.size} of ${uiState.totalInstalledAppsCount} packages",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (excludedCount > 0) {
                        TextButton(onClick = onClearAllExclusions) {
                            Text("Clear all")
                        }
                    }
                    IconButton(onClick = onReloadApps, enabled = !uiState.isLoadingApps) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Reload installed packages",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        when {
            uiState.isLoadingApps -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = contentPadding.calculateBottomPadding()),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            uiState.filteredExclusionApps.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            start = 24.dp,
                            end = 24.dp,
                            bottom = contentPadding.calculateBottomPadding(),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (uiState.totalInstalledAppsCount == 0) {
                                "No packages loaded yet"
                            } else {
                                "No matching packages"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (uiState.totalInstalledAppsCount == 0) {
                                "Connect root access and reload to browse installed apps across active users."
                            } else {
                                "Try adjusting your search query or category filter."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        bottom = contentPadding.calculateBottomPadding() + 16.dp,
                    ),
                ) {
                    items(
                        items = uiState.filteredExclusionApps,
                        key = { it.packageName },
                        contentType = { "exclusion_app" },
                    ) { appItem ->
                        ExclusionAppRow(
                            item = appItem,
                            onToggle = { onToggleExclusion(appItem.packageName) },
                            modifier = Modifier.clickable { onToggleExclusion(appItem.packageName) },
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        )
                    }
                }
            }
        }
    }
}
