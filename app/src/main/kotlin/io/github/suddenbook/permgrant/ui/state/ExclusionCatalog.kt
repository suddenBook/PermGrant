package io.github.suddenbook.permgrant.ui.state

import io.github.suddenbook.permgrant.model.ExclusionAppCandidate

/**
 * The installed apps, prepared for the Exclusions screen once per load.
 *
 * Lowercase search keys and the order by label are worked out here, so a keystroke or a filter change only has to
 * walk the list instead of lowercasing and sorting it again.
 */
internal class ExclusionCatalog private constructor(
    private val entries: List<Entry>,
) {
    val size: Int
        get() = entries.size

    val isEmpty: Boolean
        get() = entries.isEmpty()

    /**
     * Returns the apps that match the filter chip and the search text: excluded apps first, then by label
     * regardless of case, then by package name.
     */
    fun filter(query: String, mode: ExclusionsFilterMode, excludedPackages: Set<String>): List<ExclusionAppItem> {
        val needle = query.trim().lowercase()
        val excluded = ArrayList<ExclusionAppItem>()
        val others = ArrayList<ExclusionAppItem>()
        for (entry in entries) {
            val candidate = entry.candidate
            val isExcluded = candidate.packageName in excludedPackages
            val inCategory = when (mode) {
                ExclusionsFilterMode.ALL -> true
                ExclusionsFilterMode.THIRD_PARTY -> !candidate.isSystemApp
                ExclusionsFilterMode.SYSTEM -> candidate.isSystemApp
                ExclusionsFilterMode.EXCLUDED -> isExcluded
            }
            if (!inCategory) continue
            if (needle.isNotEmpty() && needle !in entry.labelKey && needle !in entry.packageKey) continue
            val item = ExclusionAppItem(
                packageName = candidate.packageName,
                displayLabel = entry.label,
                isSystemApp = candidate.isSystemApp,
                userIds = candidate.userIds,
                isExcluded = isExcluded,
            )
            if (isExcluded) excluded.add(item) else others.add(item)
        }
        // The entries are already in label order, so putting the excluded ones in front is the whole sort.
        return excluded + others
    }

    private class Entry(
        val candidate: ExclusionAppCandidate,
        val label: String,
    ) {
        val labelKey: String = label.lowercase()
        val packageKey: String = candidate.packageName.lowercase()
    }

    companion object {
        val Empty = ExclusionCatalog(emptyList())

        /** Builds the catalog; a package without a resolved label is shown under its package name. */
        fun of(candidates: List<ExclusionAppCandidate>, labels: Map<String, String>): ExclusionCatalog =
            ExclusionCatalog(
                candidates
                    .map { candidate -> Entry(candidate, labels[candidate.packageName] ?: candidate.packageName) }
                    .sortedWith(compareBy<Entry> { it.labelKey }.thenBy { it.candidate.packageName }),
            )
    }
}
