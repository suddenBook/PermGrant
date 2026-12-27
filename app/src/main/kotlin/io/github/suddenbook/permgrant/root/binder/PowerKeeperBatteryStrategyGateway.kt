package io.github.suddenbook.permgrant.root.binder

import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.gateway.BatteryStrategyGateway

/**
 * Reads and sets battery strategies through the content provider of PowerKeeper, the way the system itself does it.
 *
 * Only rows that exist are changed: PowerKeeper creates one for each package it manages and drops those it does not
 * recognize.
 */
class PowerKeeperBatteryStrategyGateway(
    private val provider: ExternalContentProvider = ExternalContentProvider(AUTHORITY, HyperOsUsers.MAIN),
) : BatteryStrategyGateway, AutoCloseable {
    override fun readStrategies(): Map<String, String>? {
        if (!provider.isPublished()) return null
        val rows = provider.query(STRATEGIES_URI, arrayOf(COLUMN_USER, COLUMN_PACKAGE, COLUMN_STRATEGY)) { row ->
            Triple(
                row.getInt(row.getColumnIndexOrThrow(COLUMN_USER)),
                row.getString(row.getColumnIndexOrThrow(COLUMN_PACKAGE)),
                row.getString(row.getColumnIndexOrThrow(COLUMN_STRATEGY)),
            )
        }
        return rows.filter { (userId) -> userId == HyperOsUsers.MAIN }
            .associate { (_, packageName, strategy) -> packageName to strategy.orEmpty() }
    }

    override fun setUnrestricted(packageName: String) {
        provider.call(
            method = METHOD_SET_STRATEGY,
            extras = Bundle().apply {
                putInt(COLUMN_USER, HyperOsUsers.MAIN)
                putString(COLUMN_PACKAGE, packageName)
                putString(COLUMN_STRATEGY, BatteryStrategyGateway.UNRESTRICTED)
            },
        )
    }

    /** Lets go of the provider. */
    override fun close() = provider.close()

    private companion object {
        const val AUTHORITY = "com.miui.powerkeeper.configure"
        const val METHOD_SET_STRATEGY = "userTableupdate"
        const val COLUMN_USER = "userId"
        const val COLUMN_PACKAGE = "pkgName"
        const val COLUMN_STRATEGY = "bgControl"
        val STRATEGIES_URI: Uri = "content://$AUTHORITY/userTable".toUri()
    }
}
