package io.github.suddenbook.permgrant.ui.state

/**
 * Filter categories available on the Exclusions screen.
 */
enum class ExclusionsFilterMode(val label: String) {
    ALL("All"),
    THIRD_PARTY("Third-party"),
    SYSTEM("System"),
    EXCLUDED("Excluded"),
}
