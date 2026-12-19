package io.github.suddenbook.permgrant.root.binder.common

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Resolves overloaded hidden framework methods dynamically across Android API versions and unwraps exceptions.
 */
object ReflectionMethodResolver {
    /** Finds a public method with an exact name and parameter-type signature, or returns null when absent. */
    fun findMethodOrNull(
        targetClass: Class<*>,
        methodName: String,
        vararg parameterTypes: Class<*>,
    ): Method? = runCatching {
        targetClass.getMethod(methodName, *parameterTypes).apply { isAccessible = true }
    }.getOrNull() ?: runCatching {
        targetClass.getDeclaredMethod(methodName, *parameterTypes).apply { isAccessible = true }
    }.getOrNull()

    /** Scans all accessible methods matching a name and parameter-type predicate. */
    fun findMatchingMethod(
        targetClass: Class<*>,
        methodName: String,
        predicate: (Array<Class<*>>) -> Boolean,
    ): Method? = targetClass.methods.firstOrNull { method ->
        method.name == methodName && predicate(method.parameterTypes)
    }?.apply { isAccessible = true }

    /** Invokes a reflective method and rethrows the underlying cause instead of InvocationTargetException. */
    fun invokeUnwrapped(method: Method, receiver: Any?, vararg args: Any?): Any? = try {
        method.invoke(receiver, *args)
    } catch (ite: InvocationTargetException) {
        throw ite.targetException ?: ite
    }
}
