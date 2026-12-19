package io.github.suddenbook.permgrant.root.binder

import android.content.ComponentName
import android.os.DeadObjectException
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ProcessCommandRunner
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.binder.common.SystemToolPaths
import io.github.suddenbook.permgrant.root.gateway.NotificationGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationPolicyAccess
import java.lang.reflect.Method

/**
 * Adaptive Binder adapter over INotificationManager ("notification") and Android 17+
 * IContextualModeManager ("contextual_mode") for notifications, listener services, and DND policy access.
 *
 * The Binder interfaces answer DND access questions for the calling user only, so the per-user picture comes from
 * the service's own state dump.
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
    private val readNotificationDump: () -> String? = ::dumpNotificationService,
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

    /** Checks whether notification posting is enabled for a package instance. */
    override fun areNotificationsEnabledForPackage(packageName: String, uid: Int): Boolean =
        ReflectionMethodResolver.invokeUnwrapped(
            areEnabledMethod,
            notificationService,
            packageName,
            uid,
        ) as Boolean

    /** Enables or disables notification posting for a package instance. */
    override fun setNotificationsEnabledForPackage(packageName: String, uid: Int, enabled: Boolean) {
        ReflectionMethodResolver.invokeUnwrapped(
            setEnabledMethod,
            notificationService,
            packageName,
            uid,
            enabled,
        )
    }

    /** Returns all currently enabled NotificationListenerService components for one user profile. */
    override fun getEnabledNotificationListeners(userId: Int): Set<ServiceComponentDescriptor> {
        val method = getEnabledListenersMethod
            ?: throw UnsupportedOperationException("INotificationManager.getEnabledNotificationListeners not found")
        val rawList = ReflectionMethodResolver.invokeUnwrapped(method, notificationService, userId) as List<*>?
            ?: error("INotificationManager.getEnabledNotificationListeners returned no list")
        return rawList.mapNotNull { item ->
            val component = item as? ComponentName ?: return@mapNotNull null
            ServiceComponentDescriptor(
                packageName = component.packageName,
                className = component.className,
            )
        }.toSet()
    }

    /** Grants or revokes NotificationListenerService access across API 33-37+ method overloads. */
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
     * Reads DND access for every user from the service dump. When the dump cannot be used, only the calling user
     * stays answerable, through the Binder backends, and every other user reads as unknown.
     */
    override fun readNotificationPolicyAccess(): NotificationPolicyAccess {
        val approvedByUser = readNotificationDump()?.let(::parseNotificationPolicyAccessDump)
        if (approvedByUser != null) {
            return NotificationPolicyAccess { packageName, userId -> packageName in approvedByUser[userId].orEmpty() }
        }

        val callingUserPackages = policyBackends.firstNotNullOfOrNull { it.enabledZenPackagesOrNull() }
        return NotificationPolicyAccess { packageName, userId ->
            when {
                userId != CALLING_USER_ID -> null
                callingUserPackages != null -> packageName in callingUserPackages
                else -> isGrantedForCallingUser(packageName)
            }
        }
    }

    /**
     * Asks the backends in turn about one package of the calling user. That user always has an answer, so when no
     * backend gives one the last failure is thrown instead of being passed off as "unknown".
     */
    private fun isGrantedForCallingUser(packageName: String): Boolean {
        var lastError: Exception? = null
        for (backend in policyBackends) {
            try {
                backend.isGrantedForCallingUserOrNull(packageName)?.let { return it }
            } catch (error: Exception) {
                if (error is DeadObjectException) throw error
                lastError = error
            }
        }
        throw lastError ?: UnsupportedOperationException("No DND policy access query exists for the calling user")
    }

    /** Grants or revokes Do Not Disturb / Notification Policy access for a package and user across API 33-37+. */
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

        /**
         * Lists the calling user's approved packages in one call, or null when this backend cannot. A failure
         * here is not final, because each package can still be asked about on its own.
         */
        fun enabledZenPackagesOrNull(): Set<String>? {
            val method = getEnabledZenPackagesMethod ?: return null
            return try {
                val packages = ReflectionMethodResolver.invokeUnwrapped(method, service) as? List<*>
                packages?.filterIsInstance<String>()?.toSet()
            } catch (error: Exception) {
                if (error is DeadObjectException) throw error
                null
            }
        }

        /** Asks about one package for the calling user; null when this backend has no such query. */
        fun isGrantedForCallingUserOrNull(packageName: String): Boolean? {
            val method = isPolicyForPackageMethod ?: isPolicyMethod ?: return null
            return ReflectionMethodResolver.invokeUnwrapped(method, service, packageName) as? Boolean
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
        /** The root process always calls as the system user, the only one the Binder queries can describe. */
        private const val CALLING_USER_ID: Int = 0

        private fun isModesRefactorDisabledError(error: Throwable?): Boolean =
            error is IllegalStateException &&
                error.message?.contains("refactor_modes_code", ignoreCase = true) == true

        /** Dumps the notification service unfiltered, because the filtered variants leave the approval lists out. */
        private fun dumpNotificationService(): String? = try {
            val result = ProcessCommandRunner.run(SystemToolPaths.DUMPSYS, "notification")
            result.output.takeIf { !result.timedOut && result.exitCode == 0 && !result.outputTruncated }
        } catch (_: Exception) {
            null
        }
    }
}
