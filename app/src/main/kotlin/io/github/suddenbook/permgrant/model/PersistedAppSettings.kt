package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** User settings kept across launches: which apps a run targets and which stages it applies. */
@Serializable
data class PersistedAppSettings(
    val scope: GrantScopeConfig = GrantScopeConfig(),
    val stages: StageToggleConfig = StageToggleConfig(),
) {
    /** Whether a run with these settings has an app category and one of the device's stages to work on. */
    fun isRunnableWith(availableStages: List<StageId>): Boolean =
        scope.includesAnyCategory && availableStages.any(stages::isStageEnabled)
}
