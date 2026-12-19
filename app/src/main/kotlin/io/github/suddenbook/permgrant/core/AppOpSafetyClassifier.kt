package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.AppOpSafetyTier
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor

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
        "RECEIVE_SENSITIVE_NOTIFICATIONS",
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
        "READ_DEVICE_IDENTIFIERS",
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
        "START_ACTIVITIES_ON_LOGIN_SCREEN",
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

    /**
     * Determines whether an AppOp may be granted in Stage 2's undeclared (permission-less) pass.
     *
     * Permission-backed special AppOps (where [AppOpDescriptor.permission] is non-null, such as
     * MANAGE_EXTERNAL_STORAGE, SYSTEM_ALERT_WINDOW, WRITE_SETTINGS, GET_USAGE_STATS, or ACCESS_HID)
     * are strictly restricted to packages that declare the backing permission in their manifest.
     * On Android 16-17, setting undeclared permission-backed AppOps either stays MODE_DEFAULT or
     * triggers StorageManagerService killUid (crashing PermGrant or NetworkStack/SystemServer).
     *
     * @param descriptor Candidate AppOp descriptor (shape: scalar AppOpDescriptor, units: op metadata).
     * @param tier Previously computed safety tier for the descriptor (shape: scalar AppOpSafetyTier, units: safety tier enum).
     * @param includeUndeclared Whether safe permission-less AppOps are enabled (shape: scalar Boolean, units: flag).
     * @param includeHazardous Whether opt-in hazardous permission-less AppOps are enabled (shape: scalar Boolean, units: flag).
     * @return True only when the op is permission-less, not owned by another stage, and permitted by the active toggles (shape: scalar Boolean, units: flag).
     */
    fun isEligibleForUndeclaredGrant(
        descriptor: AppOpDescriptor,
        tier: AppOpSafetyTier,
        includeUndeclared: Boolean,
        includeHazardous: Boolean,
    ): Boolean {
        if (!descriptor.permission.isNullOrBlank()) return false
        if (isOwnedByDedicatedStage(descriptor.opName)) return false
        return when (tier) {
            AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED -> includeUndeclared
            AppOpSafetyTier.HAZARDOUS_OPT_IN -> includeHazardous
            AppOpSafetyTier.HARD_BLOCKED,
            AppOpSafetyTier.NORMAL_DEFAULT_ALLOW,
            -> false
        }
    }

    /**
     * Checks whether an AppOp is semantically applicable to a specific target package.
     *
     * On Android 11+ (API 30+), OP_LEGACY_STORAGE only applies to apps targeting SDK <= 29;
     * apps targeting SDK 30+ are unconditionally governed by scoped storage and Android 17 locks
     * their UID mode to MODE_IGNORED.
     *
     * @param descriptor Candidate AppOp descriptor (shape: scalar AppOpDescriptor, units: op metadata).
     * @param app Target installed package descriptor (shape: scalar InstalledAppDescriptor, units: package metadata).
     * @return True when the op can meaningfully apply to this package (shape: scalar Boolean, units: flag).
     */
    fun isApplicableToPackage(
        descriptor: AppOpDescriptor,
        app: InstalledAppDescriptor,
    ): Boolean {
        if (descriptor.opName == "LEGACY_STORAGE" && app.targetSdkVersion >= 30) {
            return false
        }
        return true
    }
}
