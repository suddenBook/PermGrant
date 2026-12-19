package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over IAppHibernationService for per-user and global app un-hibernation.
 */
interface HibernationGateway {
    /**
     * Checks whether a package is currently hibernating for a specific user profile.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when the package is hibernating for that user (shape: scalar Boolean, units: flag).
     */
    fun isHibernatingForUser(packageName: String, userId: Int): Boolean

    /**
     * Updates the per-user hibernation state of a package.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @param hibernating Desired hibernation flag (shape: scalar Boolean, units: flag).
     */
    fun setHibernatingForUser(packageName: String, userId: Int, hibernating: Boolean)

    /**
     * Checks whether a package is currently hibernating globally across the device.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @return True when globally hibernating (shape: scalar Boolean, units: flag).
     */
    fun isHibernatingGlobally(packageName: String): Boolean

    /**
     * Updates the global hibernation state of a package.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param hibernating Desired global hibernation flag (shape: scalar Boolean, units: flag).
     */
    fun setHibernatingGlobally(packageName: String, hibernating: Boolean)
}
