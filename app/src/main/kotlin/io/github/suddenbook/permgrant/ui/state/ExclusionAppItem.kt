package io.github.suddenbook.permgrant.ui.state

/** UI display row model for one installed application on the Exclusions screen. */
data class ExclusionAppItem(
    val packageName: String,
    val displayLabel: String,
    val isSystemApp: Boolean,
    val userIds: List<Int>,
    val isExcluded: Boolean,
)
