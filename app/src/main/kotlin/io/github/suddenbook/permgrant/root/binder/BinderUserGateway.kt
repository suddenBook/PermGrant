package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ProcessCommandRunner
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.binder.common.SystemToolPaths
import io.github.suddenbook.permgrant.root.gateway.UserGateway

/**
 * Discovers active Android user profiles using IUserManager reflection with a pm-list-users fallback.
 */
class BinderUserGateway(
    private val userManagerService: Any? = BinderServiceLookup.getServiceOrNull(
        serviceName = "user",
        interfaceClassName = "android.os.IUserManager",
    ),
) : UserGateway {
    /** Resolves all currently running Android user IDs across primary, work, private, and OEM clone profiles. */
    override fun getActiveUserIds(): List<Int> {
        val fromBinder = runCatching { queryRunningUsersFromBinder() }.getOrDefault(emptyList())
        if (fromBinder.isNotEmpty()) {
            return fromBinder.distinct().sorted()
        }
        val fromShell = runCatching { queryRunningUsersFromPmList() }.getOrDefault(emptyList())
        if (fromShell.isNotEmpty()) {
            return fromShell.distinct().sorted()
        }
        return listOf(0)
    }

    /** Queries IUserManager dynamically across API 33-37+ overload changes and filters to running users. */
    private fun queryRunningUsersFromBinder(): List<Int> {
        val service = userManagerService ?: return emptyList()
        val rawUsers = invokeGetUsersAdaptive(service)
        if (rawUsers.isEmpty()) return emptyList()

        val isRunningMethod = ReflectionMethodResolver.findMethodOrNull(
            service.javaClass,
            "isUserRunning",
            Int::class.javaPrimitiveType!!,
        )

        val runningIds = mutableListOf<Int>()
        for (userInfo in rawUsers) {
            val id = runCatching { userInfo.javaClass.getField("id").getInt(userInfo) }.getOrNull()
                ?: continue
            val isRunning = if (isRunningMethod != null) {
                runCatching {
                    ReflectionMethodResolver.invokeUnwrapped(isRunningMethod, service, id) as? Boolean
                }.getOrNull() ?: true
            } else {
                true
            }
            if (isRunning) {
                runningIds.add(id)
            }
        }
        return runningIds
    }

    /** Invokes whichever getAliveUsers or getUsers overload exists on the target IUserManager proxy. */
    private fun invokeGetUsersAdaptive(service: Any): List<Any> {
        val clazz = service.javaClass
        val getAlive = ReflectionMethodResolver.findMethodOrNull(clazz, "getAliveUsers")
        if (getAlive != null) {
            return (ReflectionMethodResolver.invokeUnwrapped(getAlive, service) as? List<*>)
                ?.filterNotNull()
                .orEmpty()
        }

        val getUsers3 = ReflectionMethodResolver.findMethodOrNull(
            clazz,
            "getUsers",
            Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
        )
        if (getUsers3 != null) {
            return (ReflectionMethodResolver.invokeUnwrapped(getUsers3, service, true, true, true) as? List<*>)
                ?.filterNotNull()
                .orEmpty()
        }

        val getUsers1 = ReflectionMethodResolver.findMethodOrNull(
            clazz,
            "getUsers",
            Boolean::class.javaPrimitiveType!!,
        )
        if (getUsers1 != null) {
            return (ReflectionMethodResolver.invokeUnwrapped(getUsers1, service, true) as? List<*>)
                ?.filterNotNull()
                .orEmpty()
        }

        val getUsers0 = ReflectionMethodResolver.findMethodOrNull(clazz, "getUsers")
        if (getUsers0 != null) {
            return (ReflectionMethodResolver.invokeUnwrapped(getUsers0, service) as? List<*>)
                ?.filterNotNull()
                .orEmpty()
        }
        return emptyList()
    }

    /** Parses `pm list users` stdout as a resilient fallback when IUserManager signatures drift. */
    private fun queryRunningUsersFromPmList(): List<Int> {
        val result = ProcessCommandRunner.run(SystemToolPaths.PM, "list", "users")
        if (result.timedOut) return emptyList()
        return parseRunningUserIdsFromPmOutput(result.output)
    }

    companion object {
        private val RUNNING_USER_REGEX = Regex("""UserInfo\{(\d+):[^}]*\}.*running""")

        /** Extracts running Android user IDs from `pm list users` text output. */
        internal fun parseRunningUserIdsFromPmOutput(stdout: String): List<Int> =
            RUNNING_USER_REGEX.findAll(stdout)
                .mapNotNull { match -> match.groupValues.getOrNull(1)?.toIntOrNull() }
                .distinct()
                .sorted()
                .toList()
    }
}
