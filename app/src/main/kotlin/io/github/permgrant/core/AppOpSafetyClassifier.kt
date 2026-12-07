package io.github.permgrant.core

import io.github.permgrant.model.AppOpDescriptor
import io.github.permgrant.model.AppOpSafetyTier

/**
 * Evaluates each dynamically discovered AppOp against PermGrant's three-tier safety policy.
 */
object AppOpSafetyClassifier {
    /**
     * Ops that must never be set to MODE_ALLOWED by Stage 2 (inverted semantics, dead/test slots,
     * or policy/telemetry ops not representing grantable user capabilities).
     */
    private val HARD_BLOCKED_OP_NAMES: Set<String> = setOf(
        "AUTO_REVOKE_PERMISSIONS_IF_UNUSED",
        "AUTO_REVOKE_MANAGED_BY_INSTALLER",
        "OP_RESERVED_FOR_TESTING",
        "RESERVED_FOR_TESTING",
        "RAPID_CLEAR_NOTIFICATIONS_BY_LISTENER",
    )

    /**
     * Ops owned by dedicated later stages so toggling those stages off is strictly honored.
     */
    private val STAGE_OWNED_OP_NAMES: Set<String> = setOf(
        "POST_NOTIFICATION",
        "RUN_IN_BACKGROUND",
        "RUN_ANY_IN_BACKGROUND",
        "ACCESS_RESTRICTED_SETTINGS",
        "SYSTEM_EXEMPT_FROM_HIBERNATION",
        "SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS",
    )

    /**
     * Ops with high OS stability, anti-fraud, VPN/audio disruption, or silent-takeover risk
     * when applied globally; gated behind explicit user opt-in.
     */
    private val HAZARDOUS_OP_NAMES: Set<String> = setOf(
        "WRITE_SMS",
        "WRITE_ICC_SMS",
        "TAKE_AUDIO_FOCUS",
        "CONTROL_AUDIO",
        "CONTROL_AUDIO_PARTIAL",
        "PROJECT_MEDIA",
        "ACTIVATE_VPN",
        "ACTIVATE_PLATFORM_VPN",
        "MOCK_LOCATION",
        "LEGACY_STORAGE",
        "NO_ISOLATED_STORAGE",
        "MANAGE_CREDENTIALS",
        "SYSTEM_EXEMPT_FROM_DISMISSIBLE_NOTIFICATIONS",
        "SYSTEM_EXEMPT_FROM_ACTIVITY_BG_START_RESTRICTION",
        "COMPUTER_CONTROL",
        "READ_OTP_SMS",
        "READ_SCREEN_CONTEXT",
        "READ_RESTRICTED_MESSAGES",
        "WRITE_RESTRICTED_MESSAGES",
        "ACCESS_HID",
    )

    /**
     * Classifies a single AppOp descriptor into its safety tier while resolving switch-op aliases.
     *
     * @param descriptor Target AppOp metadata entry (shape: scalar AppOpDescriptor, units: op metadata).
     * @param catalogByCode Lookup map of all discovered AppOps keyed by opCode (shape: map of [N] Int -> AppOpDescriptor, units: op catalog).
     * @return Safety tier controlling whether and how Stage 2 may touch the op (shape: scalar AppOpSafetyTier, units: safety tier enum).
     */
    fun classify(
        descriptor: AppOpDescriptor,
        catalogByCode: Map<Int, AppOpDescriptor>,
    ): AppOpSafetyTier {
        val canonicalName = descriptor.opName.trim()
        if (canonicalName.isEmpty() || descriptor.switchOp < 0) {
            return AppOpSafetyTier.HARD_BLOCKED
        }
        if (canonicalName.startsWith("DEPRECATED_") || canonicalName in HARD_BLOCKED_OP_NAMES) {
            return AppOpSafetyTier.HARD_BLOCKED
        }

        val switchDescriptor = catalogByCode[descriptor.switchOp]
        val switchName = switchDescriptor?.opName?.trim().orEmpty()
        if (switchName.startsWith("DEPRECATED_") || switchName in HARD_BLOCKED_OP_NAMES) {
            return AppOpSafetyTier.HARD_BLOCKED
        }
        if (canonicalName in HAZARDOUS_OP_NAMES || switchName in HAZARDOUS_OP_NAMES) {
            return AppOpSafetyTier.HAZARDOUS_OPT_IN
        }
        if (descriptor.defaultMode == PermissionFlagConstants.MODE_ALLOWED) {
            return AppOpSafetyTier.NORMAL_DEFAULT_ALLOW
        }
        return AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED
    }

    /**
     * Checks whether a given AppOp is managed exclusively by a dedicated stage outside Stage 2.
     *
     * @param opName Canonical AppOps operation name (shape: scalar String, units: op identifier).
     * @return True when another dedicated stage owns this op (shape: scalar Boolean, units: flag).
     */
    fun isOwnedByDedicatedStage(opName: String): Boolean = opName.trim() in STAGE_OWNED_OP_NAMES
}
