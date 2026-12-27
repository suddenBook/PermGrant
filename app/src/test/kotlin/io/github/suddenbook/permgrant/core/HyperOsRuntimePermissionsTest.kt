package io.github.suddenbook.permgrant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins which records keep Android's runtime permissions granted on HyperOS builds for China. */
class HyperOsRuntimePermissionsTest {
    @Test
    fun numbersTheRecordsTheWayThePermissionManagerDoes() {
        // The ids of the records in the table of HyperOS 3, where an id is a power of two, with what each one covers.
        val permissionsById = mapOf(
            1L to listOf("SEND_SMS"),
            2L to listOf("CALL_PHONE", "ACCEPT_HANDOVER"),
            8L to listOf("WRITE_CONTACTS"),
            16L to listOf("WRITE_CALL_LOG"),
            32L to listOf("ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION"),
            64L to listOf("READ_PHONE_STATE", "READ_PHONE_NUMBERS"),
            128L to listOf("RECEIVE_SMS", "RECEIVE_MMS"),
            4_096L to listOf("CAMERA"),
            32_768L to listOf("POST_NOTIFICATIONS"),
            131_072L to listOf("RECORD_AUDIO"),
            8_388_608L to listOf("WRITE_CALENDAR"),
            16_777_216L to listOf("READ_CALENDAR"),
            268_435_456L to listOf("READ_SMS"),
            1_073_741_824L to listOf("READ_CALL_LOG"),
            2_147_483_648L to listOf("READ_CONTACTS"),
            4_294_967_296L to listOf(
                "BLUETOOTH_ADVERTISE",
                "BLUETOOTH_CONNECT",
                "BLUETOOTH_SCAN",
                "UWB_RANGING",
                "NEARBY_WIFI_DEVICES",
            ),
            137_438_953_472L to listOf("ACTIVITY_RECOGNITION"),
            35_184_372_088_832L to listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE"),
            70_368_744_177_664L to listOf("BODY_SENSORS"),
            140_737_488_355_328L to listOf("GET_ACCOUNTS"),
            562_949_953_421_312L to listOf("USE_SIP"),
            1_125_899_906_842_624L to listOf("PROCESS_OUTGOING_CALLS", "ANSWER_PHONE_CALLS"),
        )
        val expected = permissionsById.flatMap { (id, names) -> names.map { "android.permission.$it" to id } }.toMap() +
            mapOf(
                "com.android.voicemail.permission.ADD_VOICEMAIL" to 281_474_976_710_656L,
                "com.android.permission.GET_INSTALLED_APPS" to 144_115_188_075_855_872L,
                "com.android.permission.SHAKE" to 576_460_752_303_423_488L,
                "com.hyperos.permission.READ_NOTE" to 1_024L,
                "com.hyperos.permission.READ_RECORD" to 2_048L,
            )

        assertEquals(expected, HyperOsRuntimePermissions.RECORD_NUMBERS.mapValues { (_, number) -> 1L shl number })
    }

    @Test
    fun opensTheOpOfASwitchForEachPermissionThatDoesNothingWithoutIt() {
        val opCodes = HyperOsRuntimePermissions.ENFORCING_OPS.mapValues { (_, switch) -> switch.opCode }

        assertEquals(
            mapOf("com.android.permission.GET_INSTALLED_APPS" to 10022, "com.android.permission.SHAKE" to 10044),
            opCodes,
        )
        // Both stages that open these ops have to work from the same switch.
        assertTrue(HyperOsSwitches.PERMISSIONS.containsAll(HyperOsRuntimePermissions.ENFORCING_OPS.values))
    }
}
