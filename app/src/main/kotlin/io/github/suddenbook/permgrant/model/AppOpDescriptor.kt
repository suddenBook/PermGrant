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
)
