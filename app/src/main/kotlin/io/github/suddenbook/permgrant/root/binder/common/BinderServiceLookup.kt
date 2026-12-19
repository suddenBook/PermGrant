package io.github.suddenbook.permgrant.root.binder.common

import android.annotation.SuppressLint
import android.os.IBinder

/**
 * Resolves hidden Android SystemServer Binder interfaces via android.os.ServiceManager reflection.
 */
object BinderServiceLookup {
    /** Looks up a SystemServer service and wraps its Binder in the requested AIDL proxy, or returns null when absent. */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    fun getServiceOrNull(serviceName: String, interfaceClassName: String): Any? = runCatching {
        val serviceManagerClass = Class.forName("android.os.ServiceManager")
        val getServiceMethod = serviceManagerClass.getDeclaredMethod("getService", String::class.java)
        val binder = getServiceMethod.invoke(null, serviceName) ?: return null
        val stubClass = Class.forName("$interfaceClassName\$Stub")
        val asInterfaceMethod = stubClass.getDeclaredMethod("asInterface", IBinder::class.java)
        asInterfaceMethod.invoke(null, binder)
    }.getOrNull()

    /** Looks up a required SystemServer Binder interface and throws IllegalStateException if unavailable. */
    fun requireService(serviceName: String, interfaceClassName: String): Any =
        getServiceOrNull(serviceName, interfaceClassName)
            ?: error("Required SystemServer Binder service '$serviceName' ($interfaceClassName) is unavailable")
}
