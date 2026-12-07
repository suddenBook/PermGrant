package io.github.permgrant.ui.control

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * Prompts for explicit confirmation before enabling hazardous system-altering AppOps overrides.
 *
 * @param onConfirm Callback enabling hazardous AppOps override (shape: function () -> Unit, units: UI callback).
 * @param onDismiss Callback cancelling without changing the switch (shape: function () -> Unit, units: UI callback).
 */
@Composable
fun HazardousOpsDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
            )
        },
        title = {
            Text(text = "Enable hazardous AppOps?")
        },
        text = {
            Text(
                text = "This override includes system-altering ops such as LEGACY_STORAGE, " +
                    "NO_ISOLATED_STORAGE, MOCK_LOCATION, ACTIVATE_VPN, WRITE_SMS, " +
                    "PROJECT_MEDIA, audio-focus overrides, and COMPUTER_CONTROL.\n\n" +
                    "Granting these globally can trigger banking or anti-fraud checks, disrupt " +
                    "active VPNs or audio playback, or change scoped-storage behavior. " +
                    "Inverted auto-revoke and deprecated ops remain strictly blocked.",
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(text = "Enable override")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Keep protected")
            }
        },
    )
}
