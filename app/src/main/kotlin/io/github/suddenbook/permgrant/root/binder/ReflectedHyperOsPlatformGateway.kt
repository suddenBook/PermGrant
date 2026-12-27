package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.root.gateway.HyperOsPlatformGateway

/**
 * Asks the static helpers HyperOS's own permission manager relies on. They are part of the framework in every process,
 * so no call leaves this one. A helper that a version does not have answers with the ordinary case.
 */
class ReflectedHyperOsPlatformGateway(
    override val isInternational: Boolean,
    private val findClass: (name: String) -> Class<*> = { name -> Class.forName(name) },
) : HyperOsPlatformGateway {
    private val suspensionCheck by lazy {
        runCatching { findClass("android.miui.AppOpsUtils").getMethod("isXOptMode") }.getOrNull()
    }

    private val autostartCheck by lazy {
        runCatching {
            findClass("android.app.AppOpsManagerInjector").getMethod("isAutoStartRestriction", String::class.java)
        }.getOrNull()
    }

    override fun isPermissionLayerSuspended(): Boolean =
        runCatching { suspensionCheck?.invoke(null) as Boolean? }.getOrNull() ?: false

    override fun restrictsAutostart(packageName: String): Boolean =
        runCatching { autostartCheck?.invoke(null, packageName) as Boolean? }.getOrNull() ?: false
}
