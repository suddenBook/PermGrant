package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.gateway.NetworkPolicyGateway

/**
 * Adaptive Binder adapter over INetworkPolicyManager ("netpolicy") for metered background data access.
 */
class BinderNetworkPolicyGateway(
    private val netPolicyService: Any = BinderServiceLookup.requireService(
        serviceName = "netpolicy",
        interfaceClassName = "android.net.INetworkPolicyManager",
    ),
) : NetworkPolicyGateway {
    private val intType = Int::class.javaPrimitiveType!!

    private val getUidPolicyMethod = ReflectionMethodResolver.findMethodOrNull(
        netPolicyService.javaClass,
        "getUidPolicy",
        intType,
    ) ?: error("INetworkPolicyManager.getUidPolicy(int) not found")

    private val setUidPolicyMethod = ReflectionMethodResolver.findMethodOrNull(
        netPolicyService.javaClass,
        "setUidPolicy",
        intType,
        intType,
    ) ?: error("INetworkPolicyManager.setUidPolicy(int, int) not found")

    /**
     * Reads the current metered network policy bitmask for an application UID.
     *
     * @param uid Application Linux UID with appId >= 10000 (shape: scalar Int, units: Android UID).
     * @return Current policy bitmask (shape: scalar Int, units: bitmask).
     */
    override fun getUidPolicy(uid: Int): Int =
        ReflectionMethodResolver.invokeUnwrapped(getUidPolicyMethod, netPolicyService, uid) as Int

    /**
     * Writes an updated metered network policy bitmask for an application UID.
     *
     * @param uid Application Linux UID with appId >= 10000 (shape: scalar Int, units: Android UID).
     * @param policy Target policy bitmask (shape: scalar Int, units: bitmask).
     */
    override fun setUidPolicy(uid: Int, policy: Int) {
        ReflectionMethodResolver.invokeUnwrapped(setUidPolicyMethod, netPolicyService, uid, policy)
    }
}
