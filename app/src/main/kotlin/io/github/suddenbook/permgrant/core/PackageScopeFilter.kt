package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor

/**
 * Filters installed packages against the user's scope toggles, exclusion set, and self-protection guard.
 *
 * @param packages Unfiltered packages installed in a user profile (shape: [N] InstalledAppDescriptor, units: packages).
 * @param scope Active scope configuration specifying third-party, system, and exclusion rules (shape: scalar GrantScopeConfig, units: configuration record).
 * @param protectedSelfPackageName Optional PermGrant package name always skipped to prevent self-SIGKILL mid-run (shape: nullable scalar String, units: package name).
 * @return Scoped packages eligible for audit or permission granting (shape: [M] InstalledAppDescriptor where M <= N, units: packages).
 */
fun filterPackagesByScope(
    packages: List<InstalledAppDescriptor>,
    scope: GrantScopeConfig,
    protectedSelfPackageName: String? = null,
): List<InstalledAppDescriptor> = packages.filter { pkg ->
    val categoryAllowed = if (pkg.isSystemApp) scope.includeSystem else scope.includeThirdParty
    categoryAllowed &&
        pkg.packageName !in scope.excludedPackages &&
        !ProtectedProcessGuard.isSelfPackage(pkg.packageName, protectedSelfPackageName)
}
