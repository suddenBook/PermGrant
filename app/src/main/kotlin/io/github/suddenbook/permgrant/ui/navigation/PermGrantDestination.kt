package io.github.suddenbook.permgrant.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Defines type-safe Navigation 3 top-level destinations corresponding to the three bottom tabs.
 */
@Serializable
sealed interface PermGrantDestination : NavKey {
    /** Primary Control dashboard for auditing, toggling stages, and running batch grants. */
    @Serializable
    data object Control : PermGrantDestination

    /** Searchable Exclusions catalog allowing specific packages to be skipped across runs. */
    @Serializable
    data object Exclusions : PermGrantDestination

    /** Structured per-user and per-stage Report viewer with Copy and Share actions. */
    @Serializable
    data object Report : PermGrantDestination
}
