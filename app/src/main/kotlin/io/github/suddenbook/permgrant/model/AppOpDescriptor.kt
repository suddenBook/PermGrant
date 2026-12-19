package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Describes a single Android AppOpsManager operation discovered dynamically at runtime. */
@Serializable
data class AppOpDescriptor(
    val opCode: Int,
    val opName: String,
    val publicName: String,
    val permission: String?,
    val defaultMode: Int,
    val switchOp: Int,
    /** True when the platform maps [permission] back to this very op, the one that mirrors the permission state. */
    val isCanonicalForPermission: Boolean = false,
)
