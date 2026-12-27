package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the decisions behind the catalog of HyperOS's own switches: what is in it, on what terms, and what is not. */
class HyperOsSwitchesTest {
    private val everySwitch = HyperOsSwitches.PERMISSIONS

    @Test
    fun accountsForEveryOpHyperOsHasAndListsNoneThatProtectsOrDoesNothing() {
        val protective = mapOf(
            10041 to "CAN_BE_RECORDED",
            10042 to "MEDIA_PROJECTION",
            10047 to "INDEPENDENT_STORAGE",
            10048 to "GUIDE_INSTALL",
            10054 to "AI_GET_SCREEN_CONTENT",
            10055 to "AI_CTL_SCREEN_APP",
        )
        val enforcedByNobody = setOf(10003, 10005, 10006, 10019, 10023, 10024, 10025, 10027) +
            (10009..10016) + (10038..10040) + setOf(10046, 10050, 10051, 10052)
        // System UI keeps the switch for permanent notifications itself and no more than glances at the op.
        val keptElsewhere = setOf(10026)
        // Autostart decides when an app runs and not what it may do.
        val autostart = setOf(10007, 10008, 10053)
        val leftOut = protective.keys + enforcedByNobody + keptElsewhere + autostart
        val listed = everySwitch.map { it.opCode }

        assertEquals(emptySet<Int>(), listed intersect leftOut)
        assertEquals((10_001..10_055).toList(), (listed + leftOut).sorted())
        assertEquals(listed.size, everySwitch.map { it.name }.toSet().size)
    }

    @Test
    fun switchesWifiAndBluetoothOnlyForAppsThatAndroidStillLetsDoIt() {
        fun targetsConcerned(name: String, permission: String): List<Int> =
            (21..37).filter { sdk -> switchNamed(name).concerns(app(permission, targetSdk = sdk)) }

        assertEquals((23..28).toList(), targetsConcerned("WIFI_CHANGE", "android.permission.CHANGE_WIFI_STATE"))
        // For newer apps HyperOS asks the user, which works. Allowed for good, they are refused without a word.
        assertEquals((23..32).toList(), targetsConcerned("BLUETOOTH_CHANGE", "android.permission.BLUETOOTH_CONNECT"))
        assertEquals((23..32).toList(), targetsConcerned("BLUETOOTH_CHANGE", "android.permission.BLUETOOTH_ADMIN"))
        assertEquals(emptyList<Int>(), targetsConcerned("BLUETOOTH_CHANGE", "android.permission.BLUETOOTH_SCAN"))
    }

    @Test
    fun looksForHiddenFoldersInEveryAppBecauseTheyOutlastTheStoragePermission() {
        val hiding = everySwitch.filter { it.hidesFolders }

        assertEquals(setOf("ACCESS_GALLERY", "ACCESS_SOCIALITY"), hiding.map { it.name }.toSet())
        assertTrue(hiding.all { it.concerns(app()) })
    }

    @Test
    fun countsWhatRevealsCodesCostsMoneyOrIdentifiesThePersonAsSensitive() {
        assertEquals(
            setOf("READ_NOTIFICATION_SMS", "SEND_MMS", "GET_OAID"),
            everySwitch.filter { it.isSensitive }.map { it.name }.toSet(),
        )
    }

    private fun switchNamed(name: String): HyperOsSwitch = everySwitch.single { it.name == name }

    private fun app(vararg permissions: String, targetSdk: Int = 36) = InstalledAppDescriptor(
        packageName = "com.example.app",
        userId = 0,
        uid = 10_100,
        isSystemApp = false,
        targetSdkVersion = targetSdk,
        requestedPermissions = permissions.toList(),
    )
}
