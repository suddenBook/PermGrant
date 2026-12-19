package io.github.suddenbook.permgrant.root.binder.common

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Resolves overloaded hidden framework methods dynamically across Android API versions and unwraps exceptions.
 */
object ReflectionMethodResolver {
    /**
     * Finds a public method with an exact name and parameter-type signature, or returns null when absent.
     *
     * @param targetClass Runtime class to inspect (shape: scalar Class<*>, units: JVM type).
     * @param methodName Method name to search for (shape: scalar String, units: symbol name).
     * @param parameterTypes Expected parameter classes in order (shape: [K] Class<*>, units: JVM types).
     * @return Matching Method handle or null if not present on this Android build (shape: nullable scalar Method, units: reflection handle).
     */
    fun findMethodOrNull(
        targetClass: Class<*>,
        methodName: String,
        vararg parameterTypes: Class<*>,
    ): Method? = runCatching {
        targetClass.getMethod(methodName, *parameterTypes).apply { isAccessible = true }
    }.getOrNull() ?: runCatching {
        targetClass.getDeclaredMethod(methodName, *parameterTypes).apply { isAccessible = true }
    }.getOrNull()

    /**
     * Scans all accessible methods matching a name and parameter-type predicate.
     *
     * @param targetClass Runtime class to inspect (shape: scalar Class<*>, units: JVM type).
     * @param methodName Method name to match (shape: scalar String, units: symbol name).
     * @param predicate Matcher evaluated against candidate parameter arrays (shape: function Array<Class<*>> -> Boolean, units: predicate).
     * @return First matching Method or null when none matches (shape: nullable scalar Method, units: reflection handle).
     */
    fun findMatchingMethod(
        targetClass: Class<*>,
        methodName: String,
        predicate: (Array<Class<*>>) -> Boolean,
    ): Method? = targetClass.methods.firstOrNull { method ->
        method.name == methodName && predicate(method.parameterTypes)
    }?.apply { isAccessible = true }

    /**
     * Invokes a reflective method and rethrows the underlying cause instead of InvocationTargetException.
     *
     * @param method Reflective method handle to execute (shape: scalar Method, units: reflection handle).
     * @param receiver Instance receiver or null for static calls (shape: nullable scalar Any, units: target object).
     * @param args Positional arguments passed to the method (shape: [K] Any?, units: invocation arguments).
     * @return Raw return value from the invoked method (shape: nullable scalar Any, units: return value).
     */
    fun invokeUnwrapped(method: Method, receiver: Any?, vararg args: Any?): Any? = try {
        method.invoke(receiver, *args)
    } catch (ite: InvocationTargetException) {
        throw ite.targetException ?: ite
    }
}
