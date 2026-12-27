package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.AppOpSafetyTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the three-tier AppOps safety classification rules and switch-alias trap detection.
 */
class AppOpSafetyClassifierTest {
    private val catalog = FakeDeviceGateways.defaultRealisticAppOpsCatalog()
    private val byCode = catalog.associateBy { it.opCode }

    @Test
    fun hardBlocksInvertedAutoRevokeEmptyDeprecatedAndTestSlots() {
        assertEquals(AppOpSafetyTier.HARD_BLOCKED, AppOpSafetyClassifier.classify(byCode.getValue(97), byCode))
        assertEquals(AppOpSafetyTier.HARD_BLOCKED, AppOpSafetyClassifier.classify(byCode.getValue(96), byCode))
        assertEquals(AppOpSafetyTier.HARD_BLOCKED, AppOpSafetyClassifier.classify(byCode.getValue(132), byCode))
        assertEquals(AppOpSafetyTier.HARD_BLOCKED, AppOpSafetyClassifier.classify(byCode.getValue(141), byCode))
    }

    @Test
    fun catchesWriteIccSmsToWriteSmsSwitchAliasTrapAsHazardous() {
        val writeSms = byCode.getValue(15)
        val writeIccSms = byCode.getValue(22)
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(writeSms, byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(writeIccSms, byCode))
    }

    @Test
    fun classifiesStorageMockLocationIdentifiersLoginScreenAndComputerControlAsHazardousOptIn() {
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(58), byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(87), byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(89), byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(99), byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(167), byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(178), byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(182), byCode))
    }

    @Test
    fun classifiesAllFilesUsageStatsOverlaysAndQueryPackagesAsDefaultEligible() {
        assertEquals(AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED, AppOpSafetyClassifier.classify(byCode.getValue(92), byCode))
        assertEquals(AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED, AppOpSafetyClassifier.classify(byCode.getValue(43), byCode))
        assertEquals(AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED, AppOpSafetyClassifier.classify(byCode.getValue(24), byCode))
        assertEquals(AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED, AppOpSafetyClassifier.classify(byCode.getValue(91), byCode))
    }

    @Test
    fun restrictsUndeclaredGrantStrictlyToPermissionlessNonStageOwnedOps() {
        // Permission-backed ops MUST NEVER be eligible for undeclared grant even with hazardous enabled
        for (code in listOf(23, 24, 43, 92, 178)) {
            val desc = byCode.getValue(code)
            val tier = AppOpSafetyClassifier.classify(desc, byCode)
            assertFalse(
                "Permission-backed op ${desc.opName} must never enter undeclared pass",
                AppOpSafetyClassifier.isEligibleForUndeclaredGrant(
                    descriptor = desc,
                    tier = tier,
                    includeUndeclared = true,
                    includeHazardous = true,
                ),
            )
        }
        // Safe permission-less op QUERY_ALL_PACKAGES (91) IS eligible when includeUndeclared = true
        val queryAll = byCode.getValue(91)
        assertTrue(
            AppOpSafetyClassifier.isEligibleForUndeclaredGrant(
                descriptor = queryAll,
                tier = AppOpSafetyClassifier.classify(queryAll, byCode),
                includeUndeclared = true,
                includeHazardous = false,
            ),
        )
        // Stage-4-owned RECEIVE_SENSITIVE_NOTIFICATIONS (148) MUST NOT enter Stage 2 undeclared pass
        val receiveSensitive = byCode.getValue(148)
        assertFalse(
            AppOpSafetyClassifier.isEligibleForUndeclaredGrant(
                descriptor = receiveSensitive,
                tier = AppOpSafetyClassifier.classify(receiveSensitive, byCode),
                includeUndeclared = true,
                includeHazardous = true,
            ),
        )
    }

    @Test
    fun blocksThePhoneCallOpsWhichChangesNothingWhereAndroidAllowsThemByDefault() {
        fun entry(name: String, defaultMode: Int) =
            AppOpDescriptor(100, name, "android:${name.lowercase()}", permission = null, defaultMode, switchOp = 100)

        /** What any stage does with an op, under every combination of the two toggles. */
        fun treatment(descriptor: AppOpDescriptor): List<Boolean> {
            val tier = AppOpSafetyClassifier.classify(descriptor, mapOf(descriptor.opCode to descriptor))
            return listOf(false, true).flatMap { undeclared ->
                listOf(false, true).flatMap { hazardous ->
                    listOf(
                        AppOpSafetyClassifier.isEligibleForUndeclaredGrant(descriptor, tier, undeclared, hazardous),
                        AppOpSafetyClassifier.isAuditedByAnyStage(descriptor, tier, undeclared, hazardous),
                    )
                }
            }
        }

        for (name in listOf("PHONE_CALL_MICROPHONE", "PHONE_CALL_CAMERA")) {
            val deniedByDefault = entry(name, PermissionFlagConstants.MODE_IGNORED)
            assertEquals(AppOpSafetyTier.HARD_BLOCKED, AppOpSafetyClassifier.classify(deniedByDefault, emptyMap()))
            assertTrue(treatment(deniedByDefault).none { it })

            // An op of another name with the same table entry shows what would happen without the block.
            val allowedByDefault = entry(name, PermissionFlagConstants.MODE_ALLOWED)
            assertEquals(treatment(allowedByDefault.copy(opName = "UNLISTED")), treatment(allowedByDefault))
        }
        // The comparison means something only if the block does change the treatment of an op denied by default.
        assertTrue(treatment(entry("UNLISTED", PermissionFlagConstants.MODE_IGNORED)).any { it })
    }

    @Test
    fun identifiesDedicatedStageOwnedOpsCorrectly() {
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("POST_NOTIFICATION"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("RECEIVE_SENSITIVE_NOTIFICATIONS"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("RUN_IN_BACKGROUND"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("RUN_ANY_IN_BACKGROUND"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("ACCESS_RESTRICTED_SETTINGS"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("SYSTEM_EXEMPT_FROM_HIBERNATION"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS"))
        assertFalse(AppOpSafetyClassifier.isOwnedByDedicatedStage("MANAGE_EXTERNAL_STORAGE"))
    }

    @Test
    fun namesTheOpsAStageMayReadUnderEachCombinationOfToggles() {
        fun audited(includeUndeclared: Boolean, includeHazardous: Boolean): Set<Int> = catalog
            .filter { descriptor ->
                AppOpSafetyClassifier.isAuditedByAnyStage(
                    descriptor = descriptor,
                    tier = AppOpSafetyClassifier.classify(descriptor, byCode),
                    includeUndeclared = includeUndeclared,
                    includeHazardous = includeHazardous,
                )
            }
            .map { it.opCode }
            .toSet()

        // Ops of dedicated stages and permission-backed ops are read whatever the toggles say.
        val always = setOf(0, 10, 11, 23, 24, 26, 40, 43, 63, 70, 92, 119, 128, 129, 148)
        assertEquals(always, audited(includeUndeclared = false, includeHazardous = false))
        // The safe permission-less op joins with the undeclared pass.
        assertEquals(always + 91, audited(includeUndeclared = true, includeHazardous = false))
        // The hazardous ops, permission-backed or not, join only on opt-in.
        assertEquals(
            always + setOf(15, 22, 58, 87, 89, 99, 167, 178, 182),
            audited(includeUndeclared = false, includeHazardous = true),
        )
        // Empty, deprecated, test and inverted slots are never read.
        assertTrue(audited(includeUndeclared = true, includeHazardous = true).none { it in setOf(96, 97, 132, 141) })
    }

    @Test
    fun restrictsLegacyStorageApplicabilityToTargetSdk29AndBelow() {
        val legacyStorage = byCode.getValue(87)
        val modernApp = io.github.suddenbook.permgrant.model.InstalledAppDescriptor("com.modern", 0, 10200, false, targetSdkVersion = 36)
        val legacyApp = io.github.suddenbook.permgrant.model.InstalledAppDescriptor("com.legacy", 0, 10201, false, targetSdkVersion = 29)
        assertFalse(AppOpSafetyClassifier.isApplicableToPackage(legacyStorage, modernApp))
        assertTrue(AppOpSafetyClassifier.isApplicableToPackage(legacyStorage, legacyApp))
    }
}
