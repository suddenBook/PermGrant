package io.github.suddenbook.permgrant.root.binder

import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Verifies which rows of HyperOS's battery saver are read and how a strategy is changed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PowerKeeperBatteryStrategyGatewayTest {
    private val batterySaver = BatterySaverStub()

    @Test
    fun readsTheStrategiesOfTheMainUserOnly() {
        batterySaver.rows += listOf(
            arrayOf<Any?>(0, "com.example.chat", "miuiAuto"),
            arrayOf<Any?>(0, "com.example.sync", "noRestrict"),
            arrayOf<Any?>(10, "com.example.chat", "noRestrict"),
            arrayOf<Any?>(0, "com.example.broken", null),
        )

        assertEquals(
            mapOf("com.example.chat" to "miuiAuto", "com.example.sync" to "noRestrict", "com.example.broken" to ""),
            gatewayTo(batterySaver).readStrategies(),
        )
        assertEquals(listOf("content://com.miui.powerkeeper.configure/userTable"), batterySaver.queried)
    }

    @Test
    fun hasNoStrategiesOnADeviceWithoutTheBatterySaver() {
        assertNull(gatewayTo(null).readStrategies())
    }

    @Test
    fun asksForTheStrategyWithoutRestrictionsForThePackageOfTheMainUser() {
        gatewayTo(batterySaver).setUnrestricted("com.example.chat")

        val (method, extras) = batterySaver.changes.single()
        assertEquals("userTableupdate", method)
        assertEquals(setOf("userId", "pkgName", "bgControl"), extras.keySet())
        assertEquals(0, extras.getInt("userId", -1))
        assertEquals("com.example.chat", extras.getString("pkgName"))
        assertEquals("noRestrict", extras.getString("bgControl"))
    }

    private fun gatewayTo(provider: FakeRemoteProvider?): PowerKeeperBatteryStrategyGateway {
        val host = FakeProviderHost { _, _ -> provider }
        return PowerKeeperBatteryStrategyGateway(
            ExternalContentProvider("com.miui.powerkeeper.configure", 0, host.activityManager),
        )
    }

    private class BatterySaverStub : FakeRemoteProvider() {
        val rows = ArrayList<Array<Any?>>()
        val queried = ArrayList<String>()
        val changes = ArrayList<Pair<String, Bundle>>()

        override fun onQuery(uri: Uri, columns: List<String>): Cursor {
            queried.add(uri.toString())
            assertEquals(listOf("userId", "pkgName", "bgControl"), columns)
            // No provider promises to keep to the columns and the order it was asked for.
            return MatrixCursor(arrayOf("_id", "bgControl", "pkgName", "userId")).also { cursor ->
                rows.forEachIndexed { id, (userId, packageName, strategy) ->
                    cursor.addRow(arrayOf(id, strategy, packageName, userId))
                }
            }
        }

        override fun onCall(authority: String, method: String, extras: Bundle): Bundle? {
            changes.add(method to extras)
            return null
        }
    }
}
