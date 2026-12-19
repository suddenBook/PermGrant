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

    /** Checks whether a package is hibernating for the given user profile. */
    override fun isHibernatingForUser(packageName: String, userId: Int): Boolean {
        val service = hibernationService ?: return false
        val method = isHibernatingForUserMethod ?: return false
        return ReflectionMethodResolver.invokeUnwrapped(method, service, packageName, userId) as Boolean
    }

    /** Sets the per-user hibernation state of a package, or throws when the platform has no setter for it. */
    override fun setHibernatingForUser(packageName: String, userId: Int, hibernating: Boolean) {
        val service = hibernationService
        val method = setHibernatingForUserMethod
        if (service == null || method == null) {
            throw UnsupportedOperationException("IAppHibernationService.setHibernatingForUser is unavailable")
        }
        ReflectionMethodResolver.invokeUnwrapped(method, service, packageName, userId, hibernating)
    }

    /** Checks whether a package is hibernating globally. */
    override fun isHibernatingGlobally(packageName: String): Boolean {
        val service = hibernationService ?: return false
        val method = isHibernatingGloballyMethod ?: return false
        return ReflectionMethodResolver.invokeUnwrapped(method, service, packageName) as Boolean
    }

    /** Sets the global hibernation state of a package, or throws when the platform has no setter for it. */
    override fun setHibernatingGlobally(packageName: String, hibernating: Boolean) {
        val service = hibernationService
        val method = setHibernatingGloballyMethod
        if (service == null || method == null) {
            throw UnsupportedOperationException("IAppHibernationService.setHibernatingGlobally is unavailable")
        }
        ReflectionMethodResolver.invokeUnwrapped(method, service, packageName, hibernating)
    }
}
