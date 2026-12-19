package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.gateway.HibernationGateway

/**
 * Adaptive Binder adapter over IAppHibernationService ("app_hibernation").
 */
class BinderHibernationGateway(
    private val hibernationService: Any? = BinderServiceLookup.getServiceOrNull(
        serviceName = "app_hibernation",
        interfaceClassName = "android.apphibernation.IAppHibernationService",
    ),
) : HibernationGateway {
    private val intType = Int::class.javaPrimitiveType!!
    private val boolType = Boolean::class.javaPrimitiveType!!

    private val isHibernatingForUserMethod = hibernationService?.let {
        ReflectionMethodResolver.findMethodOrNull(it.javaClass, "isHibernatingForUser", String::class.java, intType)
    }

    private val setHibernatingForUserMethod = hibernationService?.let {
        ReflectionMethodResolver.findMethodOrNull(
            it.javaClass,
            "setHibernatingForUser",
            String::class.java,
            intType,
            boolType,
        )
    }

    private val isHibernatingGloballyMethod = hibernationService?.let {
        ReflectionMethodResolver.findMethodOrNull(it.javaClass, "isHibernatingGlobally", String::class.java)
    }

    private val setHibernatingGloballyMethod = hibernationService?.let {
        ReflectionMethodResolver.findMethodOrNull(
            it.javaClass,
            "setHibernatingGlobally",
            String::class.java,
            boolType,
        )
    }

    /**
     * Checks whether a package is hibernating for the given user profile.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when hibernating for the user (shape: scalar Boolean, units: flag).
     */
    override fun isHibernatingForUser(packageName: String, userId: Int): Boolean {
        val service = hibernationService ?: return false
        val method = isHibernatingForUserMethod ?: return false
        return ReflectionMethodResolver.invokeUnwrapped(method, service, packageName, userId) as Boolean
    }

    /**
     * Sets the per-user hibernation state of a package.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @param hibernating Desired hibernation flag (shape: scalar Boolean, units: flag).
     */
    override fun setHibernatingForUser(packageName: String, userId: Int, hibernating: Boolean) {
        val service = hibernationService ?: return
        val method = setHibernatingForUserMethod ?: return
        ReflectionMethodResolver.invokeUnwrapped(method, service, packageName, userId, hibernating)
    }

    /**
     * Checks whether a package is hibernating globally.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @return True when hibernating globally (shape: scalar Boolean, units: flag).
     */
    override fun isHibernatingGlobally(packageName: String): Boolean {
        val service = hibernationService ?: return false
        val method = isHibernatingGloballyMethod ?: return false
        return ReflectionMethodResolver.invokeUnwrapped(method, service, packageName) as Boolean
    }

    /**
     * Sets the global hibernation state of a package.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param hibernating Desired global hibernation flag (shape: scalar Boolean, units: flag).
     */
    override fun setHibernatingGlobally(packageName: String, hibernating: Boolean) {
        val service = hibernationService ?: return
        val method = setHibernatingGloballyMethod ?: return
        ReflectionMethodResolver.invokeUnwrapped(method, service, packageName, hibernating)
    }
}
