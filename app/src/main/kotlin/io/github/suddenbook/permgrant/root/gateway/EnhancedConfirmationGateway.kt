package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over Android 15+ Enhanced Confirmation Mode (ecm_enhanced_confirmation).
 */
interface EnhancedConfirmationGateway {
    /** Indicates whether the Android 15+ Enhanced Confirmation service is present on this device. */
    fun isSupported(): Boolean

    /** Checks whether a package is restricted by Enhanced Confirmation Mode for a setting identifier. */
    fun isRestricted(packageName: String, settingIdentifier: String, userId: Int): Boolean

    /** Clears Enhanced Confirmation restrictions for a package in a user profile. */
    fun clearRestriction(packageName: String, userId: Int)
}
