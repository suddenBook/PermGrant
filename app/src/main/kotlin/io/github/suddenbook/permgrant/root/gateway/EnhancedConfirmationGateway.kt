package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over Android 15+ Enhanced Confirmation Mode (ecm_enhanced_confirmation).
 */
interface EnhancedConfirmationGateway {
    /**
     * Indicates whether the Android 15+ Enhanced Confirmation service is present on this device.
     *
     * @return True when IEnhancedConfirmationManager is bound and usable (shape: scalar Boolean, units: flag).
     */
    fun isSupported(): Boolean

    /**
     * Checks whether a package is restricted by Enhanced Confirmation Mode for a setting identifier.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param settingIdentifier Restricted setting key such as "android:bind_accessibility_service" (shape: scalar String, units: ECM setting key).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when the package is currently restricted (shape: scalar Boolean, units: flag).
     */
    fun isRestricted(packageName: String, settingIdentifier: String, userId: Int): Boolean

    /**
     * Clears Enhanced Confirmation restrictions for a package in a user profile.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     */
    fun clearRestriction(packageName: String, userId: Int)
}
