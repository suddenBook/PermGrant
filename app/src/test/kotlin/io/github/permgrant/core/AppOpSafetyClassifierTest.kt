package io.github.permgrant.core

import io.github.permgrant.fakes.FakeDeviceGateways
import io.github.permgrant.model.AppOpSafetyTier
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
    fun classifiesStorageMockLocationAndComputerControlAsHazardousOptIn() {
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(58), byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(87), byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(99), byCode))
        assertEquals(AppOpSafetyTier.HAZARDOUS_OPT_IN, AppOpSafetyClassifier.classify(byCode.getValue(167), byCode))
    }

    @Test
    fun classifiesAllFilesUsageStatsOverlaysAndQueryPackagesAsDefaultEligible() {
        assertEquals(AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED, AppOpSafetyClassifier.classify(byCode.getValue(92), byCode))
        assertEquals(AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED, AppOpSafetyClassifier.classify(byCode.getValue(43), byCode))
        assertEquals(AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED, AppOpSafetyClassifier.classify(byCode.getValue(24), byCode))
        assertEquals(AppOpSafetyTier.DECLARED_OR_SAFE_UNDECLARED, AppOpSafetyClassifier.classify(byCode.getValue(91), byCode))
    }

    @Test
    fun identifiesDedicatedStageOwnedOpsCorrectly() {
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("POST_NOTIFICATION"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("RUN_IN_BACKGROUND"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("RUN_ANY_IN_BACKGROUND"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("ACCESS_RESTRICTED_SETTINGS"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("SYSTEM_EXEMPT_FROM_HIBERNATION"))
        assertTrue(AppOpSafetyClassifier.isOwnedByDedicatedStage("SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS"))
        assertFalse(AppOpSafetyClassifier.isOwnedByDedicatedStage("MANAGE_EXTERNAL_STORAGE"))
    }
}
