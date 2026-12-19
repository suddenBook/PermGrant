package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** User settings kept across launches: which apps a run targets and which stages it applies. */
@Serializable
data class PersistedAppSettings(
    val scope: GrantScopeConfig = GrantScopeConfig(),
    val stages: StageToggleConfig = StageToggleConfig(),
) {
    /** True when a run with these settings has at least one app category and one stage to work on. */
    val isRunnable: Boolean
        get() = scope.includesAnyCategory && stages.anyStageEnabled
}
