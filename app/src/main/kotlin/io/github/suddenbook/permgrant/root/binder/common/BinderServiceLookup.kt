package io.github.suddenbook.permgrant.root.binder.common

import android.annotation.SuppressLint
import android.os.IBinder

/**
 * Resolves hidden Android SystemServer Binder interfaces via android.os.ServiceManager reflection.
 */
object BinderServiceLookup {
    /**
     * Looks up a SystemServer service and wraps its Binder in the requested AIDL proxy, or returns null when absent.
     *
     * @param serviceName Registered ServiceManager key such as "package" or "appops" (shape: scalar String, units: service name).
     * @param interfaceClassName Fully qualified AIDL interface name without "$Stub" (shape: scalar String, units: class name).
     * @return Bound AIDL proxy object or null if the service or class does not exist on this Android version (shape: nullable scalar Any, units: Binder proxy).
     */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    fun getServiceOrNull(serviceName: String, interfaceClassName: String): Any? = runCatching {
        val serviceManagerClass = Class.forName("android.os.ServiceManager")
        val getServiceMethod = serviceManagerClass.getDeclaredMethod("getService", String::class.java)
        val binder = getServiceMethod.invoke(null, serviceName) ?: return null
        val stubClass = Class.forName("$interfaceClassName\$Stub")
        val asInterfaceMethod = stubClass.getDeclaredMethod("asInterface", IBinder::class.java)
        asInterfaceMethod.invoke(null, binder)
    }.getOrNull()

    /**
     * Looks up a required SystemServer Binder interface and throws IllegalStateException if unavailable.
     *
     * @param serviceName Registered ServiceManager key (shape: scalar String, units: service name).
     * @param interfaceClassName Fully qualified AIDL interface name without "$Stub" (shape: scalar String, units: class name).
     * @return Non-null bound AIDL proxy object (shape: scalar Any, units: Binder proxy).
     */
    fun requireService(serviceName: String, interfaceClassName: String): Any =
        getServiceOrNull(serviceName, interfaceClassName)
            ?: error("Required SystemServer Binder service '$serviceName' ($interfaceClassName) is unavailable")
}
