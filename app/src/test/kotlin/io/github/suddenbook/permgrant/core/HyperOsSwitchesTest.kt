package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the decisions behind the catalog of HyperOS's own switches: what is in it, on what terms, and what is not. */
class HyperOsSwitchesTest {
    private val everySwitch = HyperOsSwitches.PERMISSIONS +
        listOf(HyperOsSwitches.AUTO_START, HyperOsSwitches.AUTO_START_DISPLAY, HyperOsSwitches.BOOT_COMPLETED)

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
        val leftOut = protective.keys + enforcedByNobody + keptElsewhere
        val listed = everySwitch.map { it.opCode }

        assertEquals(emptySet<Int>(), listed intersect leftOut)
        assertEquals((10_001..10_055).toList(), (listed + leftOut).sorted())
        assertEquals(listed.size, everySwitch.map { it.name }.toSet().size)
    }

    @Test
    fun numbersTheRecordsTheWayThePermissionManagerDoes() {
        // Each op with the id of its record in the table of HyperOS 3, where an id is a power of two.
        val idsByOp = mapOf(
            10001 to 2_097_152L,
            10002 to 4_194_304L,
            10004 to 524_288L,
            10008 to 16_384L,
            10017 to 4_503_599_627_370_496L,
            10018 to 9_007_199_254_740_992L,
            10020 to 36_028_797_018_963_968L,
            10021 to 72_057_594_037_927_936L,
            10022 to 144_115_188_075_855_872L,
            10028 to 1_099_511_627_776L,
            10029 to 2_199_023_255_552L,
            10030 to 4_398_046_511_104L,
            10031 to 8_796_093_022_208L,
            10032 to 17_592_186_044_416L,
            10034 to 68_719_476_736L,
            10035 to 34_359_738_368L,
            10036 to 8_589_934_592L,
            10044 to 576_460_752_303_423_488L,
            10045 to 67_108_864L,
        )
        val recorded = everySwitch.filter { it.recordNumber != null }

        assertEquals(idsByOp, recorded.associate { it.opCode to (1L shl checkNotNull(it.recordNumber)) })
        assertEquals(
            mapOf(
                "READ_CLIPBOARD" to 274_877_906_944L,
                "WRITE_CLIPBOARD" to 4_611_686_018_427_387_904L,
                "AUDIO_MEDIA_VOLUME" to 549_755_813_888L,
            ),
            HyperOsSwitches.NARROWED_OPS.associate { it.opName to (1L shl it.recordNumber) },
        )
        assertEquals(
            mapOf("WRITE_SETTINGS" to 8_192L, "SYSTEM_ALERT_WINDOW" to 33_554_432L),
            HyperOsSwitches.SPECIAL_ACCESS_RECORDS.mapValues { (_, number) -> 1L shl number },
        )
    }

    @Test
    fun asksForNoRecordThatIsBeyondReachOrWouldNeverBeKept() {
        // The first two have ids above 62, which in a sum of powers of two would come out as a different record. The
        // permission manager keeps no record of the others.
        assertEquals(
            setOf(
                "START_OTHER_APPS",
                "GET_OAID",
                "POST_LOCAL_NOTIFICATION",
                "ANDROID_LOCATION_REAL",
                "AUTO_START_SWITCH",
                "BOOT_COMPLETED",
            ),
            everySwitch.filter { it.recordNumber == null }.map { it.name }.toSet(),
        )
        assertTrue(everyRecordNumber().all { it in 0..62 })
        assertEquals(everyRecordNumber().size, everyRecordNumber().toSet().size)
    }

    @Test
    fun expectsOfAnInternationalBuildOnlyTheRecordsItsPermissionManagerLists() {
        val listedThere = setOf(9, 13, 14, 21, 22, 25, 27, 52, 53, 54, 55, 56, 58, 60, 62)

        assertEquals(everyRecordNumber() intersect listedThere, HyperOsSwitches.INTERNATIONAL_RECORDS)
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

    private fun everyRecordNumber(): List<Int> = everySwitch.mapNotNull { it.recordNumber } +
        HyperOsSwitches.SPECIAL_ACCESS_RECORDS.values + HyperOsSwitches.NARROWED_OPS.map { it.recordNumber }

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
