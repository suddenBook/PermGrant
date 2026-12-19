package io.github.suddenbook.permgrant.data

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Resolves human-readable application labels for package names off the main thread.
 */
class AppDisplayLabelResolver(
    context: Context,
) {
    private val packageManager: PackageManager = context.applicationContext.packageManager

    /**
     * Resolves display labels for a batch of package names on Dispatchers.IO, falling back to packageName.
     *
     * @param packageNames Target package identifiers to resolve (shape: [N] Strings, units: package names).
     * @return Map from packageName to resolved display label (shape: map of [N] String -> String, units: label lookup).
     */
    suspend fun resolveLabels(packageNames: List<String>): Map<String, String> =
        withContext(Dispatchers.IO) {
            val labels = HashMap<String, String>(packageNames.size)
            for (pkg in packageNames) {
                val label = runCatching {
                    val info = packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
                    packageManager.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
                }.getOrNull()
                labels[pkg] = label ?: pkg
            }
            labels
        }
}
