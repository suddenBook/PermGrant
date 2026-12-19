package io.github.suddenbook.permgrant.root.binder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Verifies that the batch allowlist add reaches IDeviceIdleController in one call and reports its accepted count.
 */
class BinderDeviceIdleGatewayTest {
    @Suppress("unused")
    private class SyntheticDeviceIdleController(private val installed: Set<String>) {
        val allowlist = LinkedHashSet<String>()
        val batches = ArrayList<List<String>>()

        fun getFullPowerWhitelist(): Array<String> = allowlist.toTypedArray()
        fun addPowerSaveWhitelistApp(name: String) {
            addPowerSaveWhitelistApps(listOf(name))
        }
        fun addPowerSaveWhitelistApps(names: List<String>): Int {
            batches.add(names)
            val accepted = names.filter { it in installed }
            allowlist.addAll(accepted)
            return accepted.size
        }
    }

    @Suppress("unused")
    private class SyntheticSilentDeviceIdleController {
        fun getFullPowerWhitelist(): Array<String>? = null
        fun addPowerSaveWhitelistApp(name: String) = Unit
        fun addPowerSaveWhitelistApps(names: List<String>): Int = 0
    }

    @Test
    fun refusesToReadAMissingWhitelistAsAnEmptyOne() {
        val gateway = BinderDeviceIdleGateway(SyntheticSilentDeviceIdleController())

        assertThrows(IllegalStateException::class.java) { gateway.getFullPowerWhitelist() }
    }

    @Test
    fun returnsHowManyNamesThePlatformAcceptedFromOneBatchCall() {
        val controller = SyntheticDeviceIdleController(installed = setOf("com.a", "com.b"))
        val gateway = BinderDeviceIdleGateway(controller)

        assertEquals(2, gateway.addPowerSaveWhitelistApps(listOf("com.a", "com.gone", "com.b")))
        assertEquals(listOf(listOf("com.a", "com.gone", "com.b")), controller.batches)
        assertEquals(setOf("com.a", "com.b"), gateway.getFullPowerWhitelist())

        assertEquals(2, gateway.addPowerSaveWhitelistApps(listOf("com.a", "com.b")))
        assertEquals(0, gateway.addPowerSaveWhitelistApps(emptyList()))
        assertEquals(2, controller.batches.size)
    }
}
