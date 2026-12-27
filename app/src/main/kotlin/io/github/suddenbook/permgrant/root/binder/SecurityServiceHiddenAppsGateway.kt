package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.binder.common.SecureSettings
import io.github.suddenbook.permgrant.root.gateway.HiddenAppsGateway

/**
 * Reads the switch "Hide notifications" of the Security app from the secure settings and, where it is on, the hidden
 * apps from the system service behind the Security app.
 */
class SecurityServiceHiddenAppsGateway(
    private val secureSettings: SecureSettings = SecureSettings(),
    private val openSecurityService: () -> Any = {
        BinderServiceLookup.requireService(
            serviceName = "security",
            interfaceClassName = "miui.security.ISecurityManager",
        )
    },
) : HiddenAppsGateway {
    override fun listPackagesWithHiddenNotifications(userId: Int): Set<String> {
        // The Security app of the main user looks after dual apps too and goes by its own switch. It also has the
        // notifications of a dual app follow those of the original: While those are off, it turns them off again.
        val listOwners = if (userId == HyperOsUsers.DUAL_APPS) listOf(HyperOsUsers.MAIN, userId) else listOf(userId)
        if (secureSettings.read(HIDE_NOTIFICATIONS_SETTING, listOwners.first()) != SWITCH_ON) return emptySet()

        val service = openSecurityService()
        val listHiddenApps =
            ReflectionMethodResolver.requireMethod(service, "getAllPrivacyApps", Int::class.javaPrimitiveType!!)
        return listOwners.flatMapTo(HashSet()) { listOwner ->
            val packages = ReflectionMethodResolver.invokeUnwrapped(listHiddenApps, service, listOwner) as List<*>?
                ?: error("ISecurityManager.getAllPrivacyApps returned no list")
            packages.filterIsInstance<String>()
        }
    }

    private companion object {
        /** Off as long as nobody has touched it. */
        const val HIDE_NOTIFICATIONS_SETTING = "privacy_apps_shield_message_enable"
        const val SWITCH_ON = "1"
    }
}
