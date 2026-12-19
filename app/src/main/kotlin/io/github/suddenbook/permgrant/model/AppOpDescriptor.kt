package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Describes a single Android AppOpsManager operation discovered dynamically at runtime.
 *
 * @property opCode Numeric AppOpsManager operation code (shape: scalar Int, units: AppOp code).
 * @property opName Internal canonical operation name from opToName (shape: scalar String, units: op identifier).
 * @property publicName Public operation string from opToPublicName (shape: scalar String, units: public op string).
 * @property permission Backing Android permission name or null when non-permission-backed (shape: nullable scalar String, units: Android permission name).
 * @property defaultMode Default AppOps mode constant from opToDefaultMode (shape: scalar Int, units: AppOps mode enum).
 * @property switchOp Canonical switch operation code from opToSwitch (shape: scalar Int, units: AppOp code).
 */
@Serializable
data class AppOpDescriptor(
    val opCode: Int,
    val opName: String,
    val publicName: String,
    val permission: String?,
    val defaultMode: Int,
    val switchOp: Int,
)
