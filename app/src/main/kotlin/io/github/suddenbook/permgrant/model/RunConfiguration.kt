package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Bundles scope filters, stage toggles, and execution mode for a single root engine invocation.
 *
 * @property scope Target package and user-profile filter (shape: scalar GrantScopeConfig, units: configuration record).
 * @property stages Per-stage and AppOps-tier enablement switches (shape: scalar StageToggleConfig, units: configuration record).
 * @property dryRun True to run a read-only audit without mutating system state (shape: scalar Boolean, units: flag).
 */
@Serializable
data class RunConfiguration(
    val scope: GrantScopeConfig = GrantScopeConfig(),
    val stages: StageToggleConfig = StageToggleConfig(),
    val dryRun: Boolean = true,
)
