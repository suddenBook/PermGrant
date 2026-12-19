package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.gateway.EnhancedConfirmationGateway

/**
 * Graceful Binder adapter over Android 15+ IEnhancedConfirmationManager ("ecm_enhanced_confirmation").
 *
 * Returns isSupported() = false cleanly on Android 13-14 (API 33-34) where ECM does not exist.
 */
class BinderEnhancedConfirmationGateway(
    private val ecmService: Any? = BinderServiceLookup.getServiceOrNull(
        serviceName = "ecm_enhanced_confirmation",
        interfaceClassName = "android.app.ecm.IEnhancedConfirmationManager",
    ),
) : EnhancedConfirmationGateway {
    private val intType = Int::class.javaPrimitiveType!!

    private val isRestrictedMethod = ecmService?.let {
        ReflectionMethodResolver.findMethodOrNull(
            it.javaClass,
            "isRestricted",
            String::class.java,
            String::class.java,
            intType,
        )
    }

    private val setClearRestrictionAllowedMethod = ecmService?.let {
        ReflectionMethodResolver.findMethodOrNull(
            it.javaClass,
            "setClearRestrictionAllowed",
            String::class.java,
            intType,
        )
    }

    private val clearRestrictionMethod = ecmService?.let {
        ReflectionMethodResolver.findMethodOrNull(
            it.javaClass,
            "clearRestriction",
            String::class.java,
            intType,
        )
    }

    /** Checks whether the Android 15+ Enhanced Confirmation Binder service is available. */
    override fun isSupported(): Boolean =
        ecmService != null && isRestrictedMethod != null && clearRestrictionMethod != null

    /** Checks whether Enhanced Confirmation Mode restricts a package for a setting identifier. */
    override fun isRestricted(packageName: String, settingIdentifier: String, userId: Int): Boolean {
        val service = ecmService ?: return false
        val method = isRestrictedMethod ?: return false
        return ReflectionMethodResolver.invokeUnwrapped(
            method,
            service,
            packageName,
            settingIdentifier,
            userId,
        ) as Boolean
    }

    /** Clears Enhanced Confirmation restrictions for a package after marking clear allowed best-effort. */
    override fun clearRestriction(packageName: String, userId: Int) {
        val service = ecmService ?: return
        setClearRestrictionAllowedMethod?.let { allowMethod ->
            try {
                ReflectionMethodResolver.invokeUnwrapped(allowMethod, service, packageName, userId)
            } catch (_: Exception) {
                // Best effort: the clear below is the call that counts, and it reports its own failure.
            }
        }
        val clearMethod = clearRestrictionMethod ?: return
        ReflectionMethodResolver.invokeUnwrapped(clearMethod, service, packageName, userId)
    }
}
