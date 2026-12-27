package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over HyperOS's battery saver, which assigns every app one strategy for its time in the background.
 *
 * The entries of the main user count. They hold for the clones of an app as well, and the freezer acts on no other
 * user. The Doze exemption covers an app id for every user, provided that the main user has the app.
 */
interface BatteryStrategyGateway {
    /** Reads the strategy of each package the battery saver manages; null on a device without that battery saver. */
    fun readStrategies(): Map<String, String>?

    /** Asks for the strategy without restrictions. The battery saver does not say whether it complied. */
    fun setUnrestricted(packageName: String)

    companion object {
        /** The strategy people see as "No restrictions". */
        const val UNRESTRICTED: String = "noRestrict"

        /** The strategies that limit or forbid background activity. People choose them, HyperOS never does. */
        val SET_BY_HAND: Set<String> = setOf("restrictBg", "noBg")
    }
}
