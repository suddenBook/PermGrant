package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.AppOpDescriptor

/**
 * Finds the ops whose mode the platform derives from a runtime permission: the canonical op of a dangerous
 * permission. Writing such an op is ignored or overwritten from the permission state, so they are settled by
 * granting the permission and never through AppOps.
 */
fun resolvePermissionDerivedOps(
    catalog: List<AppOpDescriptor>,
    isRuntimePermission: (permissionName: String) -> Boolean,
): Set<Int> {
    val derived = HashSet<Int>()
    for (descriptor in catalog) {
        val permission = descriptor.permission ?: continue
        if (descriptor.isCanonicalForPermission && isRuntimePermission(permission)) derived.add(descriptor.opCode)
    }
    return derived
}
