package io.github.suddenbook.permgrant.ui.state

/**
 * UI display row model for one installed application on the Exclusions screen.
 *
 * @property packageName Unique Android package identifier (shape: scalar String, units: package name).
 * @property displayLabel Human-readable app label or packageName fallback (shape: scalar String, units: display text).
 * @property isSystemApp True when FLAG_SYSTEM is set on the package (shape: scalar Boolean, units: flag).
 * @property userIds Active user profiles containing this package (shape: [U] Ints, units: Android user IDs).
 * @property isExcluded True when currently excluded from batch runs (shape: scalar Boolean, units: flag).
 */
data class ExclusionAppItem(
    val packageName: String,
    val displayLabel: String,
    val isSystemApp: Boolean,
    val userIds: List<Int>,
    val isExcluded: Boolean,
)
