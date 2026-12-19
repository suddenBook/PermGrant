package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over INetworkPolicyManager for reading and updating metered background data policies.
 */
interface NetworkPolicyGateway {
    /**
     * Reads the current NetworkPolicyManager UID policy bitmask for an application UID.
     *
     * @param uid Application Linux UID with appId >= 10000 (shape: scalar Int, units: Android UID).
     * @return Current policy bitmask (shape: scalar Int, units: bitmask).
     */
    fun getUidPolicy(uid: Int): Int

    /**
     * Writes an updated NetworkPolicyManager policy bitmask for an application UID.
     *
     * @param uid Application Linux UID with appId >= 10000 (shape: scalar Int, units: Android UID).
     * @param policy Target policy bitmask (shape: scalar Int, units: bitmask).
     */
    fun setUidPolicy(uid: Int, policy: Int)
}
