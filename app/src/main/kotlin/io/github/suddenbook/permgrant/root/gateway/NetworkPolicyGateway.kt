package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over INetworkPolicyManager for reading and updating metered background data policies.
 */
interface NetworkPolicyGateway {
    /** Reads the current NetworkPolicyManager UID policy bitmask for an application UID. */
    fun getUidPolicy(uid: Int): Int

    /** Writes an updated NetworkPolicyManager policy bitmask for an application UID. */
    fun setUidPolicy(uid: Int, policy: Int)
}
