package io.github.suddenbook.permgrant.ui.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.R
import io.github.suddenbook.permgrant.model.GrantScopeConfig

/** Displays Material 3 filter chips controlling package and multi-user scope for batch runs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScopeFilterRow(
    scope: GrantScopeConfig,
    enabled: Boolean,
    onToggleThirdParty: () -> Unit,
    onToggleSystem: () -> Unit,
    onToggleAllUsers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Scope",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ScopeChip(
                label = "Third-party apps",
                selected = scope.includeThirdParty,
                enabled = enabled,
                onClick = onToggleThirdParty,
            )
            ScopeChip(
                label = "System apps",
                selected = scope.includeSystem,
                enabled = enabled,
                onClick = onToggleSystem,
            )
            ScopeChip(
                label = "All running users",
                selected = scope.allRunningUsers,
                enabled = enabled,
                onClick = onToggleAllUsers,
            )
        }

        val excludedCount = scope.excludedPackages.size
        if (excludedCount > 0) {
            Text(
                text = pluralStringResource(R.plurals.excluded_packages, excludedCount, excludedCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ScopeChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label) },
        leadingIcon = if (selected) {
            {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else {
            null
        },
    )
}
