package io.github.suddenbook.permgrant.ui.exclusions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.R
import io.github.suddenbook.permgrant.ui.layout.ContentMaxWidth
import io.github.suddenbook.permgrant.ui.layout.contentColumnWidth
import io.github.suddenbook.permgrant.ui.state.ExclusionsFilterMode
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState

// Keys of the rows above the apps. A package name cannot contain a colon, so they never collide with an app's key.
private const val FILTERS_KEY = "header:filters"
private const val SUMMARY_KEY = "header:summary"
private const val STATUS_KEY = "header:status"

/**
 * Searchable Exclusions tab allowing users to skip specific packages across all batch runs.
 *
 * Only the search field stays in place. The filter chips and the count row scroll away with the apps, which leaves
 * room for the list when the keyboard is open on a short window.
 */
@Composable
fun ExclusionsScreen(
    uiState: PermGrantUiState,
    queryState: TextFieldState,
    contentPadding: PaddingValues,
    onFilterChange: (ExclusionsFilterMode) -> Unit,
    onToggleExclusion: (String) -> Unit,
    onClearAllExclusions: () -> Unit,
    onReloadApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val excludedCount = uiState.settings.scope.excludedPackages.size
    val layoutDirection = LocalLayoutDirection.current
    val startInset = contentPadding.calculateStartPadding(layoutDirection)
    val endInset = contentPadding.calculateEndPadding(layoutDirection)

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OutlinedTextField(
            state = queryState,
            modifier = Modifier
                .padding(
                    start = startInset,
                    top = contentPadding.calculateTopPadding() + 12.dp,
                    end = endInset,
                    bottom = 12.dp,
                )
                .contentColumnWidth()
                .padding(horizontal = 16.dp),
            lineLimits = TextFieldLineLimits.SingleLine,
            placeholder = { Text("Search app name or package") },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = null,
                )
            },
            trailingIcon = {
                if (queryState.text.isNotEmpty()) {
                    IconButton(onClick = { queryState.clearText() }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = "Clear search",
                        )
                    }
                }
            },
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = startInset,
                top = 8.dp,
                end = endInset,
                bottom = contentPadding.calculateBottomPadding() + 16.dp,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = FILTERS_KEY, contentType = "filters") {
                FilterChips(
                    selected = uiState.exclusionFilter,
                    excludedCount = excludedCount,
                    onFilterChange = onFilterChange,
                    modifier = Modifier
                        .contentColumnWidth()
                        .padding(horizontal = 16.dp),
                )
            }

            item(key = SUMMARY_KEY, contentType = "summary") {
                ListSummary(
                    shownCount = uiState.filteredExclusionApps.size,
                    totalCount = uiState.totalInstalledAppsCount,
                    showClearAll = excludedCount > 0,
                    reloadEnabled = !uiState.isLoadingApps,
                    onClearAllExclusions = onClearAllExclusions,
                    onReloadApps = onReloadApps,
                    modifier = Modifier
                        .contentColumnWidth()
                        .padding(horizontal = 16.dp),
                )
            }

            when {
                uiState.isLoadingApps -> item(key = STATUS_KEY, contentType = "loading") {
                    CircularProgressIndicator(modifier = Modifier.padding(vertical = 48.dp))
                }

                uiState.filteredExclusionApps.isEmpty() -> item(key = STATUS_KEY, contentType = "empty") {
                    EmptyListMessage(
                        nothingLoaded = uiState.totalInstalledAppsCount == 0,
                        modifier = Modifier
                            .widthIn(max = ContentMaxWidth)
                            .padding(horizontal = 24.dp, vertical = 48.dp),
                    )
                }

                else -> items(
                    items = uiState.filteredExclusionApps,
                    key = { it.packageName },
                    contentType = { "exclusion_app" },
                ) { appItem ->
                    ExclusionAppRow(
                        item = appItem,
                        onToggle = { onToggleExclusion(appItem.packageName) },
                        modifier = Modifier.contentColumnWidth(),
                    )
                    HorizontalDivider(
                        modifier = Modifier.contentColumnWidth(),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChips(
    selected: ExclusionsFilterMode,
    excludedCount: Int,
    onFilterChange: (ExclusionsFilterMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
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
                selected = selected == mode,
                onClick = { onFilterChange(mode) },
                label = { Text(chipText) },
            )
        }
    }
}

@Composable
private fun ListSummary(
    shownCount: Int,
    totalCount: Int,
    showClearAll: Boolean,
    reloadEnabled: Boolean,
    onClearAllExclusions: () -> Unit,
    onReloadApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Showing $shownCount of $totalCount packages · PermGrant auto-protected",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (showClearAll) {
                TextButton(onClick = onClearAllExclusions) {
                    Text("Clear all")
                }
            }
            IconButton(onClick = onReloadApps, enabled = reloadEnabled) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = "Reload installed packages",
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyListMessage(
    nothingLoaded: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = if (nothingLoaded) "No packages loaded yet" else "No matching packages",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = if (nothingLoaded) {
                "Connect root access and reload to browse installed apps across active users."
            } else {
                "Try adjusting your search query or category filter."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
