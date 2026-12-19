package io.github.suddenbook.permgrant.ui.control

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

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
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "This override includes system-altering permission-less ops such as " +
                        "LEGACY_STORAGE, NO_ISOLATED_STORAGE, MOCK_LOCATION, ACTIVATE_VPN, " +
                        "WRITE_SMS, PROJECT_MEDIA, audio-focus overrides, READ_DEVICE_IDENTIFIERS, " +
                        "and COMPUTER_CONTROL for non-persistent app UIDs.\n\n" +
                        "Granting these globally can trigger banking or anti-fraud checks, disrupt " +
                        "active VPNs or audio playback, or change scoped-storage behavior.\n\n" +
                        "PermGrant itself, core OS UIDs, persistent system processes, undeclared " +
                        "permission-backed ops, and inverted auto-revoke slots remain strictly protected.",
                )
            }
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
