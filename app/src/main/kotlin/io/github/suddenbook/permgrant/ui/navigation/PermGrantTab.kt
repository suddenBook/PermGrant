package io.github.suddenbook.permgrant.ui.navigation

import androidx.annotation.DrawableRes
import io.github.suddenbook.permgrant.R

/** The three top-level screens, in the order the navigation bar or rail lists them. */
enum class PermGrantTab(
    val title: String,
    val label: String,
    @DrawableRes val icon: Int,
) {
    /** Root status, the run actions, the scope and the stage switches; the tab the app starts on. */
    Control(title = "PermGrant", label = "Control", icon = R.drawable.ic_tune),

    /** The packages every run skips. */
    Exclusions(title = "Exclusions", label = "Exclusions", icon = R.drawable.ic_block),

    /** The result of the latest audit or grant. */
    Report(title = "Report", label = "Report", icon = R.drawable.ic_analytics),
}
