package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor

/** Filters installed packages against the user's scope toggles, exclusion set, and self-protection guard. */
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
