package io.github.suddenbook.permgrant.root.binder

import android.content.ContentValues
import android.net.Uri
import androidx.core.net.toUri
import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.gateway.NetworkAccessGateway
import io.github.suddenbook.permgrant.root.gateway.NetworkAccessGateway.Network

/**
 * Reads and lifts the network rules of apps through the content provider of the Security app, the way its own switches
 * do it. The provider of the main user holds the rules of every user.
 */
class SecurityAppNetworkAccessGateway(
    private val provider: ExternalContentProvider = ExternalContentProvider(AUTHORITY, HyperOsUsers.MAIN),
) : NetworkAccessGateway, AutoCloseable {
    override fun findNetworks(): List<Network>? {
        if (!provider.isPublished()) return emptyList()
        readRule(ANY_PACKAGE, Network.WIFI) ?: return null
        val hasSecondSlot = try {
            readRule(ANY_PACKAGE, Network.MOBILE_DATA_SIM_2) ?: return null
            true
        } catch (_: NullPointerException) {
            // The Security app keeps no rules for a slot the device does not have and trips over the question.
            false
        }
        return if (hasSecondSlot) Network.entries else Network.entries - Network.MOBILE_DATA_SIM_2
    }

    override fun isCutOff(app: InstalledAppDescriptor, network: Network): Boolean? =
        readRule(keyOf(app), network)?.let { rule -> rule == RULE_CUT_OFF }

    /** Leaves out the name of the caller, which the provider takes for nothing but its usage statistics. */
    override fun reconnect(app: InstalledAppDescriptor, network: Network): Boolean {
        val values = ContentValues().apply {
            put(ruleColumnOf(network), false)
            // An update goes by the slot among the values and not by the one in the uri.
            slotOf(network)?.let { slot -> put(COLUMN_SLOT, slot) }
        }
        return provider.update(uriOf(keyOf(app), network), values) == 1
    }

    /** Lets go of the provider. */
    override fun close() = provider.close()

    /**
     * Reads the rule for one key. No row, and with it null, means that the service behind the provider is not running
     * yet. A key it does not know the provider answers with a rule that blocks nothing, so a garbled key would pass for
     * an app that is not cut off. The name in the row tells which key the provider has understood.
     */
    private fun readRule(key: String, network: Network): Int? = provider.query(uriOf(key, network)) { row ->
        val answeredFor = row.getString(row.getColumnIndexOrThrow(COLUMN_PACKAGE))
        check(answeredFor == key) { "Asked for the network rule of '$key', got the one of '$answeredFor'" }
        row.getInt(row.getColumnIndexOrThrow(ruleColumnOf(network)))
    }.firstOrNull()

    /** Dual apps have rules of their own, under their name and full uid. All other users go by the plain name. */
    private fun keyOf(app: InstalledAppDescriptor): String =
        if (app.userId == HyperOsUsers.DUAL_APPS) "${app.packageName}&#${app.uid}" else app.packageName

    /** Builds the uri piece by piece, because the key of a dual app contains characters that have a meaning in one. */
    private fun uriOf(key: String, network: Network): Uri {
        val builder = PROVIDER_URI.buildUpon()
        val slot = slotOf(network)
        if (slot == null) {
            builder.appendPath("wifi_firewall")
        } else {
            builder.appendPath("mobile_firewall").appendPath(slot.toString())
        }
        return builder.appendPath(key).build()
    }

    private fun slotOf(network: Network): Int? = when (network) {
        Network.WIFI -> null
        Network.MOBILE_DATA_SIM_1 -> 0
        Network.MOBILE_DATA_SIM_2 -> 1
    }

    private fun ruleColumnOf(network: Network): String =
        if (network == Network.WIFI) "wifi_rule" else "mobile_rule"

    private companion object {
        const val AUTHORITY = "com.miui.networkassistant.provider"
        const val COLUMN_PACKAGE = "package_name"
        const val COLUMN_SLOT = "mobile_rule_slot"

        /** The one rule that blocks. All other values the provider knows let traffic through. */
        const val RULE_CUT_OFF = 1

        /** Stands for any package in questions that are about the Security app itself. */
        const val ANY_PACKAGE = "android"
        val PROVIDER_URI: Uri = "content://$AUTHORITY".toUri()
    }
}
