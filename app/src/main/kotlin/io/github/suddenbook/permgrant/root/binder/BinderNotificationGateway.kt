package io.github.suddenbook.permgrant.root.binder

import android.content.ComponentName
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.gateway.NotificationGateway
import java.lang.reflect.Method

/**
 * Adaptive Binder adapter over INotificationManager ("notification") and Android 17+
 * IContextualModeManager ("contextual_mode") for notifications, listener services, and DND policy access.
 */
class BinderNotificationGateway(
    private val notificationService: Any = BinderServiceLookup.requireService(
        serviceName = "notification",
        interfaceClassName = "android.app.INotificationManager",
    ),
    private val contextualModeService: Any? = BinderServiceLookup.getServiceOrNull(
        serviceName = "contextual_mode",
        interfaceClassName = "android.app.modes.IContextualModeManager",
    ),
) : NotificationGateway {
    private val intType = Int::class.javaPrimitiveType!!
    private val boolType = Boolean::class.javaPrimitiveType!!

    private val areEnabledMethod = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "areNotificationsEnabledForPackage",
        String::class.java,
        intType,
    ) ?: error("INotificationManager.areNotificationsEnabledForPackage not found")

    private val setEnabledMethod = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "setNotificationsEnabledForPackage",
        String::class.java,
        intType,
        boolType,
    ) ?: error("INotificationManager.setNotificationsEnabledForPackage not found")

    private val getEnabledListenersMethod = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "getEnabledNotificationListeners",
        intType,
    )

    private val setListenerForUser4Method = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "setNotificationListenerAccessGrantedForUser",
        ComponentName::class.java,
        intType,
        boolType,
        boolType,
    )

    private val setListenerForUser3Method = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "setNotificationListenerAccessGrantedForUser",
        ComponentName::class.java,
        intType,
        boolType,
    )

    private val setListener3Method = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "setNotificationListenerAccessGranted",
        ComponentName::class.java,
        boolType,
        boolType,
    )

    private val setListener2Method = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "setNotificationListenerAccessGranted",
        ComponentName::class.java,
        boolType,
    )

    // Android 17 (API 37+) migrated Zen/DND policy APIs to IContextualModeManager ("contextual_mode").
    // Prefer contextualModeService when present and fall back cleanly to INotificationManager on API 33-36.
    private val policyBackends: List<PolicyBackend> = buildList {
        contextualModeService?.let { add(PolicyBackend(it)) }
        add(PolicyBackend(notificationService))
    }

    /**
     * Checks whether notification posting is enabled for a package instance.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param uid Effective multi-user Linux UID (shape: scalar Int, units: Android UID).
     * @return True when notifications are enabled (shape: scalar Boolean, units: flag).
     */
    override fun areNotificationsEnabledForPackage(packageName: String, uid: Int): Boolean =
        ReflectionMethodResolver.invokeUnwrapped(
            areEnabledMethod,
            notificationService,
            packageName,
            uid,
        ) as Boolean

    /**
     * Enables or disables notification posting for a package instance.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param uid Effective multi-user Linux UID (shape: scalar Int, units: Android UID).
     * @param enabled Desired enabled state (shape: scalar Boolean, units: flag).
     */
    override fun setNotificationsEnabledForPackage(packageName: String, uid: Int, enabled: Boolean) {
        ReflectionMethodResolver.invokeUnwrapped(
            setEnabledMethod,
            notificationService,
            packageName,
            uid,
            enabled,
        )
    }

    /**
     * Returns all currently enabled NotificationListenerService components for one user profile.
     *
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return Set of enabled listener components (shape: set of [K] ServiceComponentDescriptor, units: service components).
     */
    override fun getEnabledNotificationListeners(userId: Int): Set<ServiceComponentDescriptor> {
        val method = getEnabledListenersMethod ?: return emptySet()
        val rawList = ReflectionMethodResolver.invokeUnwrapped(method, notificationService, userId) as? List<*>
            ?: return emptySet()
        return rawList.mapNotNull { item ->
            val component = item as? ComponentName ?: return@mapNotNull null
            ServiceComponentDescriptor(
                packageName = component.packageName,
                className = component.className,
            )
        }.toSet()
    }

    /**
     * Grants or revokes NotificationListenerService access across API 33-37+ method overloads.
     *
     * @param component Target listener component (shape: scalar ServiceComponentDescriptor, units: service component).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @param granted Desired grant state (shape: scalar Boolean, units: flag).
     */
    override fun setNotificationListenerAccessGranted(
        component: ServiceComponentDescriptor,
        userId: Int,
        granted: Boolean,
    ) {
        val androidComponent = ComponentName(component.packageName, component.className)
        when {
            setListenerForUser4Method != null -> ReflectionMethodResolver.invokeUnwrapped(
                setListenerForUser4Method,
                notificationService,
                androidComponent,
                userId,
                granted,
                true,
            )
            setListenerForUser3Method != null -> ReflectionMethodResolver.invokeUnwrapped(
                setListenerForUser3Method,
                notificationService,
                androidComponent,
                userId,
                granted,
            )
            setListener3Method != null && userId == 0 -> ReflectionMethodResolver.invokeUnwrapped(
                setListener3Method,
                notificationService,
                androidComponent,
                granted,
                true,
            )
            setListener2Method != null && userId == 0 -> ReflectionMethodResolver.invokeUnwrapped(
                setListener2Method,
                notificationService,
                androidComponent,
                granted,
            )
            else -> error("No compatible INotificationManager listener grant overload available for user $userId")
        }
    }

    /**
     * Checks whether a package holds Do Not Disturb / Notification Policy access across API 33-37+.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when policy access is granted (shape: scalar Boolean, units: flag).
     */
    override fun isNotificationPolicyAccessGranted(packageName: String, userId: Int): Boolean {
        for (backend in policyBackends) {
            val result = backend.queryPolicyAccessOrNull(packageName, userId)
            if (result != null) return result
        }
        return false
    }

    /**
     * Grants or revokes Do Not Disturb / Notification Policy access for a package and user across API 33-37+.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @param granted Desired grant state (shape: scalar Boolean, units: flag).
     */
    override fun setNotificationPolicyAccessGranted(packageName: String, userId: Int, granted: Boolean) {
        var lastError: Throwable? = null
        for (backend in policyBackends) {
            val attempted = runCatching {
                backend.setPolicyAccess(packageName, userId, granted)
            }
            if (attempted.isSuccess) return
            val err = attempted.exceptionOrNull()
            lastError = err
            if (err !is UnsupportedOperationException && !isModesRefactorDisabledError(err)) {
                throw err ?: IllegalStateException("DND policy grant failed")
            }
        }
        throw lastError ?: IllegalStateException(
            "No compatible DND policy grant overload available for user $userId",
        )
    }

    private inner class PolicyBackend(private val service: Any) {
        private val getEnabledZenPackagesMethod: Method? = ReflectionMethodResolver.findMethodOrNull(
            service.javaClass,
            "getEnabledZenPackages",
        )
        private val isPolicyForPackageMethod: Method? = ReflectionMethodResolver.findMethodOrNull(
            service.javaClass,
            "isNotificationPolicyAccessGrantedForPackage",
            String::class.java,
        )
        private val isPolicyMethod: Method? = ReflectionMethodResolver.findMethodOrNull(
            service.javaClass,
            "isNotificationPolicyAccessGranted",
            String::class.java,
        )
        private val setPolicyForUserMethod: Method? = ReflectionMethodResolver.findMethodOrNull(
            service.javaClass,
            "setNotificationPolicyAccessGrantedForUser",
            String::class.java,
            intType,
            boolType,
        )
        private val setPolicyLegacyMethod: Method? = ReflectionMethodResolver.findMethodOrNull(
            service.javaClass,
            "setNotificationPolicyAccessGranted",
            String::class.java,
            boolType,
        )

        fun queryPolicyAccessOrNull(packageName: String, userId: Int): Boolean? {
            val zenMethod = getEnabledZenPackagesMethod
            if (userId == 0 && zenMethod != null) {
                val zenPackages = runCatching {
                    ReflectionMethodResolver.invokeUnwrapped(zenMethod, service) as? List<*>
                }.getOrNull()
                if (zenPackages != null) {
                    return zenPackages.any { it == packageName }
                }
            }
            val method = isPolicyForPackageMethod ?: isPolicyMethod ?: return null
            if (userId != 0) {
                // Single-arg policy queries inspect the calling user (0), so avoid false positives on secondary users.
                return null
            }
            return runCatching {
                ReflectionMethodResolver.invokeUnwrapped(method, service, packageName) as? Boolean
            }.getOrNull()
        }

        fun setPolicyAccess(packageName: String, userId: Int, granted: Boolean) {
            when {
                setPolicyForUserMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                    setPolicyForUserMethod,
                    service,
                    packageName,
                    userId,
                    granted,
                )
                setPolicyLegacyMethod != null && userId == 0 -> ReflectionMethodResolver.invokeUnwrapped(
                    setPolicyLegacyMethod,
                    service,
                    packageName,
                    granted,
                )
                else -> throw UnsupportedOperationException(
                    "No compatible DND policy grant overload on ${service.javaClass.name} for user $userId",
                )
            }
        }
    }

    companion object {
        private fun isModesRefactorDisabledError(error: Throwable?): Boolean =
            error is IllegalStateException &&
                error.message?.contains("refactor_modes_code", ignoreCase = true) == true
    }
}
