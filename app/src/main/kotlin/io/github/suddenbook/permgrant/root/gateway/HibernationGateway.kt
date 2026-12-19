package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over IAppHibernationService for per-user and global app un-hibernation.
 */
interface HibernationGateway {
    /** Checks whether a package is currently hibernating for a specific user profile. */
    fun isHibernatingForUser(packageName: String, userId: Int): Boolean

    /** Updates the per-user hibernation state of a package; throws UnsupportedOperationException without a setter. */
    fun setHibernatingForUser(packageName: String, userId: Int, hibernating: Boolean)

    /** Checks whether a package is currently hibernating globally across the device. */
    fun isHibernatingGlobally(packageName: String): Boolean

    /** Updates the global hibernation state of a package; throws UnsupportedOperationException without a setter. */
    fun setHibernatingGlobally(packageName: String, hibernating: Boolean)
}
