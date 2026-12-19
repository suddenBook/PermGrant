package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.core.AppOpSafetyClassifier
import io.github.suddenbook.permgrant.model.AppOpSafetyTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies that an op whose table entry cannot be read ends up blocked instead of in a tier that grants it. */
class AppOpDescriptionTest {
    @Test
    fun describesAnOpFromTheTables() {
        val descriptor = describe(opCode = 24)

        assertEquals("SYSTEM_ALERT_WINDOW", descriptor.opName)
        assertEquals("android:system_alert_window", descriptor.publicName)
        assertEquals("android.permission.SYSTEM_ALERT_WINDOW", descriptor.permission)
        assertEquals(3, descriptor.defaultMode)
        assertEquals(24, descriptor.switchOp)
        assertTrue(descriptor.isCanonicalForPermission)
    }

    @Test
    fun aMissingPublicNameOrPermissionIsNotAFailure() {
        val descriptor = describe(opCode = 91, publicName = { null }, permission = { null })

        assertEquals("SYSTEM_ALERT_WINDOW", descriptor.opName)
        assertEquals("", descriptor.publicName)
        assertEquals(null, descriptor.permission)
        assertFalse(descriptor.isCanonicalForPermission)
    }

    @Test
    fun anyFailedLookupLeavesTheOpBlockedInEveryTier() {
        val failures = listOf(
            describe(24, name = { error("no name") }),
            describe(24, permission = { error("no permission") }),
            describe(24, defaultMode = { error("no default") }),
            describe(24, switchOp = { error("no switch") }),
            describe(24, canonicalOpOf = { error("no mapping") }),
        )

        for (descriptor in failures) {
            assertEquals(24, descriptor.opCode)
            val tier = AppOpSafetyClassifier.classify(descriptor, mapOf(24 to descriptor))
            assertEquals(AppOpSafetyTier.HARD_BLOCKED, tier)
            assertFalse(
                AppOpSafetyClassifier.isEligibleForUndeclaredGrant(
                    descriptor = descriptor,
                    tier = tier,
                    includeUndeclared = true,
                    includeHazardous = true,
                ),
            )
            assertFalse(
                AppOpSafetyClassifier.isAuditedByAnyStage(
                    descriptor = descriptor,
                    tier = tier,
                    includeUndeclared = true,
                    includeHazardous = true,
                ),
            )
        }
    }

    private fun describe(
        opCode: Int,
        name: (Int) -> String = { "SYSTEM_ALERT_WINDOW" },
        publicName: (Int) -> String? = { "android:system_alert_window" },
        permission: (Int) -> String? = { "android.permission.SYSTEM_ALERT_WINDOW" },
        defaultMode: (Int) -> Int = { 3 },
        switchOp: (Int) -> Int = { it },
        canonicalOpOf: (String) -> Int = { 24 },
    ) = describeAppOp(opCode, name, publicName, permission, defaultMode, switchOp, canonicalOpOf)
}
