package io.github.suddenbook.permgrant.ui.exclusions

import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.suddenbook.permgrant.ui.state.ExclusionAppItem

/**
 * Renders one installed package row with a merged Checkbox controlling batch exclusion.
 *
 * @param item Display model for the installed package (shape: scalar ExclusionAppItem, units: UI row).
 * @param onToggle Callback toggling exclusion for this package (shape: function () -> Unit, units: UI callback).
 * @param modifier Optional Compose modifier (shape: scalar Modifier, units: layout modifier).
 */
@Composable
fun ExclusionAppRow(
    item: ExclusionAppItem,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val categoryTag = if (item.isSystemApp) "System" else "Third-party"
    val userSummary = if (item.userIds.size > 1) {
        "Users ${item.userIds.joinToString(", ")}"
    } else {
        "User ${item.userIds.firstOrNull() ?: 0}"
    }

    ListItem(
        modifier = modifier.toggleable(
            value = item.isExcluded,
            role = Role.Checkbox,
            onValueChange = { onToggle() },
        ),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        supportingContent = {
            Text(
                text = "${item.packageName} · $categoryTag · $userSummary",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Checkbox(
                checked = item.isExcluded,
                onCheckedChange = null,
            )
        },
    ) {
        Text(
            text = item.displayLabel,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
