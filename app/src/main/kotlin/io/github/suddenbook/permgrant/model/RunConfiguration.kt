package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Bundles scope filters, stage toggles, and execution mode for a single root engine invocation. */
@Serializable
data class RunConfiguration(
    val scope: GrantScopeConfig = GrantScopeConfig(),
    val stages: StageToggleConfig = StageToggleConfig(),
    val dryRun: Boolean = true,
)
