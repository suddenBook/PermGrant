package io.github.suddenbook.permgrant.root.binder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies the questions to the static helpers in HyperOS's framework, and the answers where a version lacks them. */
class ReflectedHyperOsPlatformGatewayTest {
    @Suppress("unused")
    private object AppOpsUtils {
        @JvmStatic
        fun isXOptMode(): Boolean = true
    }

    @Suppress("unused")
    private object AppOpsManagerInjector {
        @JvmStatic
        fun isAutoStartRestriction(packageName: String): Boolean = packageName == "com.android.browser"
    }

    private val helpers = mapOf(
        "android.miui.AppOpsUtils" to AppOpsUtils::class.java,
        "android.app.AppOpsManagerInjector" to AppOpsManagerInjector::class.java,
    )

    @Test
    fun asksTheHelpersByTheNamesHyperOsGivesThem() {
        val gateway = ReflectedHyperOsPlatformGateway(isInternational = false) { name -> helpers.getValue(name) }

        assertTrue(gateway.isPermissionLayerSuspended())
        assertEquals(
            listOf(true, false),
            listOf("com.android.browser", "com.android.deskclock").map(gateway::restrictsAutostart),
        )
    }

    @Test
    fun assumesTheOrdinaryCaseWhereAVersionLacksAHelper() {
        val withoutClasses = ReflectedHyperOsPlatformGateway(isInternational = true)
        val withoutMethods = ReflectedHyperOsPlatformGateway(isInternational = true) { String::class.java }

        for (gateway in listOf(withoutClasses, withoutMethods)) {
            assertFalse(gateway.isPermissionLayerSuspended())
            assertFalse(gateway.restrictsAutostart("com.android.browser"))
        }
    }
}
