package io.github.suddenbook.permgrant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins which permissions of HyperOS's own do nothing without the op of a switch. */
class HyperOsRuntimePermissionsTest {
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
