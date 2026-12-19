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

    /**
     * Checks whether the Android 15+ Enhanced Confirmation Binder service is available.
     *
     * @return True when ECM probing and clearing methods are present (shape: scalar Boolean, units: flag).
     */
    override fun isSupported(): Boolean =
        ecmService != null && isRestrictedMethod != null && clearRestrictionMethod != null

    /**
     * Checks whether Enhanced Confirmation Mode restricts a package for a setting identifier.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param settingIdentifier Restricted setting key (shape: scalar String, units: ECM setting key).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when restricted; false if unrestricted or ECM is unsupported (shape: scalar Boolean, units: flag).
     */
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

    /**
     * Clears Enhanced Confirmation restrictions for a package after marking clear allowed best-effort.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     */
    override fun clearRestriction(packageName: String, userId: Int) {
        val service = ecmService ?: return
        setClearRestrictionAllowedMethod?.let { allowMethod ->
            runCatching {
                ReflectionMethodResolver.invokeUnwrapped(allowMethod, service, packageName, userId)
            }
        }
        val clearMethod = clearRestrictionMethod ?: return
        ReflectionMethodResolver.invokeUnwrapped(clearMethod, service, packageName, userId)
    }
}
