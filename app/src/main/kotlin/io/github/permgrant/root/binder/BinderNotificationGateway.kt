package io.github.permgrant.root.binder

import android.content.ComponentName
import io.github.permgrant.model.ServiceComponentDescriptor
import io.github.permgrant.root.binder.common.BinderServiceLookup
import io.github.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.permgrant.root.gateway.NotificationGateway

/**
 * Adaptive Binder adapter over INotificationManager ("notification") for notifications, listeners, and DND.
 */
class BinderNotificationGateway(
    private val notificationService: Any = BinderServiceLookup.requireService(
        serviceName = "notification",
        interfaceClassName = "android.app.INotificationManager",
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

    private val isPolicyForUserMethod = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "isNotificationPolicyAccessGrantedForPackage",
        String::class.java,
    )

    private val getEnabledZenPackagesMethod = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "getEnabledZenPackages",
    )

    private val setPolicyForUserMethod = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "setNotificationPolicyAccessGrantedForUser",
        String::class.java,
        intType,
        boolType,
    )

    private val setPolicyLegacyMethod = ReflectionMethodResolver.findMethodOrNull(
        notificationService.javaClass,
        "setNotificationPolicyAccessGranted",
        String::class.java,
        boolType,
    )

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
     * Checks whether a package holds Do Not Disturb / Notification Policy access.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when policy access is granted (shape: scalar Boolean, units: flag).
     */
    override fun isNotificationPolicyAccessGranted(packageName: String, userId: Int): Boolean {
        val zenMethod = getEnabledZenPackagesMethod
        if (userId == 0 && zenMethod != null) {
            val zenPackages = runCatching {
                ReflectionMethodResolver.invokeUnwrapped(zenMethod, notificationService) as? List<*>
            }.getOrNull()
            if (zenPackages != null) {
                return zenPackages.any { it == packageName }
            }
        }
        val fallbackMethod = isPolicyForUserMethod ?: return false
        return runCatching {
            ReflectionMethodResolver.invokeUnwrapped(fallbackMethod, notificationService, packageName) as? Boolean
        }.getOrNull() ?: false
    }

    /**
     * Grants or revokes Do Not Disturb / Notification Policy access for a package and user.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @param granted Desired grant state (shape: scalar Boolean, units: flag).
     */
    override fun setNotificationPolicyAccessGranted(packageName: String, userId: Int, granted: Boolean) {
        when {
            setPolicyForUserMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                setPolicyForUserMethod,
                notificationService,
                packageName,
                userId,
                granted,
            )
            setPolicyLegacyMethod != null && userId == 0 -> ReflectionMethodResolver.invokeUnwrapped(
                setPolicyLegacyMethod,
                notificationService,
                packageName,
                granted,
            )
            else -> error("No compatible INotificationManager DND policy grant overload available for user $userId")
        }
    }
}
