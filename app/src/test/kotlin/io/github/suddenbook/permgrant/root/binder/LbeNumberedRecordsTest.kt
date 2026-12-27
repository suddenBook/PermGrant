package io.github.suddenbook.permgrant.root.binder

import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.gateway.GrantRecordGateway
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies the contract with the permission manager from Android 16 on: how a record is asked for and made, which
 * user's permission manager is asked, and that reading never uses a method that writes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LbeNumberedRecordsTest {
    private val device = FakeDeviceGateways().apply {
        manifestFlags["com.lbe.security.miui"] = setOf("supportNewArchitectureVersion")
    }
    private val permissionManager = PermissionManagerStub(device)
    private val host = FakeProviderHost { _, userId -> permissionManager.takeUnless { userId == LOCKED_USER } }
    private val gateway = LbeGrantRecordGateway(device, device, device) { userId ->
        ExternalContentProvider("com.lbe.security.miui.permmgr", userId, host.activityManager)
    }

    @Test
    fun setsAFlagForPermissionsAndSendsOneRequestForAllSwitches() {
        val app = app("com.example.chat", COARSE_LOCATION, FINE_LOCATION, CAMERA)
        hold(app, COARSE_LOCATION, FINE_LOCATION)

        gateway.record(app, setOf(5, 12, 14, 56, 62))

        // The flag on a permission the app does not hold would say that the user denied it.
        assertEquals(
            listOf(COARSE_LOCATION, FINE_LOCATION).map { "updatePermissionFlags(com.example.chat, $it, 1, 1, 0)" },
            device.mutatingCalls,
        )
        val (uri, values) = permissionManager.updates.single()
        assertEquals("content://com.lbe.security.miui.permmgr/active/com.example.chat", uri.toString())
        assertEquals(setOf("userAccept", "userId"), values.keySet())
        // The permission manager casts what it finds, so the types matter as much as the values.
        assertEquals((1L shl 14) or (1L shl 56) or (1L shl 62), values.get("userAccept"))
        assertEquals(0, values.get("userId"))
        assertEquals(setOf(12), gateway.findMissing(app, setOf(5, 12, 14, 56, 62)))
    }

    @Test
    fun recordsTheAppListByItsPermissionWhereTheAppHasItAndAsASwitchElsewhere() {
        val requesting = app("com.example.requesting", APP_LIST)
        hold(requesting, APP_LIST)
        val silent = app("com.example.silent")

        gateway.record(requesting, setOf(57))
        gateway.record(silent, setOf(57))

        assertEquals(
            listOf("updatePermissionFlags(com.example.requesting, $APP_LIST, 1, 1, 0)"),
            device.mutatingCalls,
        )
        val (uri, values) = permissionManager.updates.single()
        assertEquals("com.example.silent", uri.lastPathSegment)
        assertEquals(1L shl 57, values.getAsLong("userAccept"))
    }

    @Test
    fun asksForEachNumberAndSendsNothingAgainThatIsOnRecord() {
        val app = app("com.example.chat")
        permissionManager.records += listOf(Triple(0, app.packageName, 14L))

        assertEquals(setOf(56), gateway.findMissing(app, setOf(14, 56)))
        gateway.record(app, setOf(14, 56))

        assertEquals(setOf("23"), permissionManager.methods.toSet())
        assertEquals(1L shl 56, permissionManager.updates.single().second.getAsLong("userAccept"))
    }

    @Test
    fun neverAsksForRecordsThatSomeVersionsDoNotKnow() {
        val app = app("com.example.gallery")

        // The permission manager would say no to these for ever, so an audit would never come out clean.
        assertEquals(emptySet<Int>(), gateway.findMissing(app, setOf(33, 35, 36)))
        assertEquals(emptyList<String>(), permissionManager.methods)

        // Real instead of blank data has a record in every version.
        assertEquals(setOf(40, 44), gateway.findMissing(app, setOf(33, 35, 36, 40, 44)))
        gateway.record(app, setOf(33, 35, 36, 40, 44))
        assertEquals((1L shl 40) or (1L shl 44), permissionManager.updates.single().second.getAsLong("userAccept"))
    }

    @Test
    fun findsOutWhatAnAppHasNoUseForOnlyWhenARequestHadNoEffect() {
        val app = app("com.example.chat")
        permissionManager.uselessNumbers += 26L

        gateway.record(app, setOf(14, 26))
        assertEquals(setOf(26), gateway.findMissing(app, setOf(14, 26)))
        assertTrue("24" !in permissionManager.methods)

        gateway.record(app, setOf(14, 26))
        assertEquals(1, permissionManager.methods.count { it == "24" })
        assertEquals(emptySet<Int>(), gateway.findMissing(app, setOf(14, 26)))
        // That holds for this app alone.
        assertEquals(setOf(26), gateway.findMissing(app("com.example.other"), setOf(26)))
    }

    @Test
    fun treatsAMissingAnswerAsAFailureAndNotAsAMissingRecord() {
        permissionManager.isMute = true

        val error = assertThrows(IllegalStateException::class.java) {
            gateway.findMissing(app("com.example.chat"), setOf(14))
        }
        assertEquals("The permission manager does not answer method 23", error.message)
    }

    @Test
    fun asksTheMainUsersPermissionManagerAboutDualAppsAndEachOtherUsersOwn() {
        val original = app("com.example.chat")
        device.packagesByUser[0] = mutableListOf(original)
        val copy = original.copy(userId = 999, uid = 99_910_300)
        val withoutOriginal = app("com.example.single").copy(userId = 999, uid = 99_910_301)

        gateway.record(copy, setOf(14))
        gateway.record(original.copy(userId = 10, uid = 1_010_300), setOf(14))

        assertNull(gateway.findMissing(withoutOriginal, setOf(14)))
        assertEquals(listOf(999, 10), permissionManager.updates.map { it.second.getAsInteger("userId") })
        assertEquals(
            listOf("get com.lbe.security.miui.permmgr 0", "get com.lbe.security.miui.permmgr 10"),
            host.calls,
        )
    }

    @Test
    fun tellsAMissingPermissionManagerFromOneThatCannotBeReachedAndLetsGoOfTheOthers() {
        device.packagesByUser[LOCKED_USER] = mutableListOf(app("com.example.chat"))
        assertEquals(GrantRecordGateway.Availability.READY, gateway.availability(0))
        assertEquals(GrantRecordGateway.Availability.NOT_INSTALLED, gateway.availability(LOCKED_USER))

        device.packagesByUser[LOCKED_USER] = mutableListOf(app("com.lbe.security.miui"))
        assertEquals(GrantRecordGateway.Availability.UNREACHABLE, gateway.availability(LOCKED_USER))

        gateway.close()
        assertEquals(listOf("remove com.lbe.security.miui.permmgr 0"), host.calls.filter { it.startsWith("remove") })
    }

    private fun hold(app: InstalledAppDescriptor, vararg permissions: String) {
        permissions.mapTo(device.grantedPermissions) { Triple(app.userId, app.packageName, it) }
    }

    private fun app(packageName: String, vararg permissions: String) = InstalledAppDescriptor(
        packageName = packageName,
        userId = 0,
        uid = 10_300,
        isSystemApp = false,
        targetSdkVersion = 36,
        requestedPermissions = permissions.toList(),
        hasDedicatedUid = true,
    )

    /** Keeps records the way the permission manager does: its own, and Android's flag for runtime permissions. */
    private class PermissionManagerStub(private val device: FakeDeviceGateways) : FakeRemoteProvider() {
        val methods = ArrayList<String>()
        val updates = ArrayList<Pair<Uri, ContentValues>>()
        val records = HashSet<Triple<Int, String, Long>>()
        val uselessNumbers = HashSet<Long>()
        var isMute = false

        override fun onCall(authority: String, method: String, extras: Bundle): Bundle? {
            methods.add(method)
            if (isMute) return null
            val userId = extras.getInt("extra_user_id", -1)
            val packageName = checkNotNull(extras.getString("extra_package"))
            val number = extras.getLong("extra_permissionId", -1)
            val answer = when (method) {
                "23" -> Triple(userId, packageName, number) in records || PERMISSIONS[number].orEmpty().any {
                    val flags = device.permissionFlags[Triple(userId, packageName, it)] ?: 0
                    flags and PermissionFlagConstants.FLAG_PERMISSION_USER_SET != 0
                }
                "24" -> number !in uselessNumbers
                else -> error("no method $method")
            }
            // The permission manager stores its answer as a serializable object.
            return Bundle().apply { putSerializable("extra_data", answer) }
        }

        override fun onUpdate(uri: Uri, values: ContentValues): Int {
            updates.add(uri to values)
            val userId = values.getAsInteger("userId")
            for (number in 0L until Long.SIZE_BITS) {
                val isWanted = values.getAsLong("userAccept") and (1L shl number.toInt()) != 0L
                if (isWanted && number !in uselessNumbers) records.add(Triple(userId, uri.lastPathSegment!!, number))
            }
            return 1
        }
    }

    private companion object {
        const val LOCKED_USER = 11
        const val CAMERA = "android.permission.CAMERA"
        const val COARSE_LOCATION = "android.permission.ACCESS_COARSE_LOCATION"
        const val FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
        const val APP_LIST = "com.android.permission.GET_INSTALLED_APPS"
        val PERMISSIONS: Map<Long, List<String>> = mapOf(
            5L to listOf(COARSE_LOCATION, FINE_LOCATION),
            12L to listOf(CAMERA),
            57L to listOf(APP_LIST),
        )
    }
}
