package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor

/**
 * Abstraction over the switches in HyperOS's Security app that cut a single app off from the network.
 *
 * The Security app answers through a service it has to start first. Until then it knows nothing about any app, which is
 * easily mistaken for an app that is not cut off. A question it cannot answer yet is therefore answered with null.
 */
interface NetworkAccessGateway {
    /** Lists the networks an app can be cut off from: none without the Security app, null while it is starting. */
    fun findNetworks(): List<Network>?

    /** Tells whether an app is cut off from a network; null while the Security app is starting. */
    fun isCutOff(app: InstalledAppDescriptor, network: Network): Boolean?

    /**
     * Asks to connect an app again and returns whether the Security app agreed. That alone settles nothing, because it
     * also refuses when only another package of the same uid stays cut off. What counts is a later [isCutOff].
     */
    fun reconnect(app: InstalledAppDescriptor, network: Network): Boolean

    /** The networks that have a switch per app. The switch for mobile data belongs to the SIM card in the slot. */
    enum class Network {
        WIFI,
        MOBILE_DATA_SIM_1,
        MOBILE_DATA_SIM_2,
    }
}
