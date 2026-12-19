package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Classifies an AppOps entry under PermGrant's three-tier safety policy.
 */
@Serializable
enum class AppOpSafetyTier {
    /** Never set to MODE_ALLOWED (inverted auto-revoke op, empty slot, deprecated or test slot). */
    HARD_BLOCKED,

    /** Standard normal/runtime op whose default mode is already MODE_ALLOWED. */
    NORMAL_DEFAULT_ALLOW,

    /** Declared special op or safe non-declared op eligible for default granting. */
    DECLARED_OR_SAFE_UNDECLARED,

    /** Stability-, anti-fraud-, or security-altering op gated behind explicit user opt-in. */
    HAZARDOUS_OPT_IN,
}
