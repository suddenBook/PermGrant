package io.github.suddenbook.permgrant.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies the small rules the settings carry themselves: stage switches, exclusion toggling and runnability. */
class PersistedAppSettingsTest {
    @Test
    fun switchingAStageChangesThatStageAndNoOther() {
        for (stageId in StageId.entries) {
            for (enabled in listOf(true, false)) {
                val before = StageToggleConfig()
                val after = before.withStage(stageId, enabled)

                assertEquals("$stageId", enabled, after.isStageEnabled(stageId))
                for (other in StageId.entries - stageId) {
                    assertEquals("$other after $stageId", before.isStageEnabled(other), after.isStageEnabled(other))
                }
                assertEquals(before.includeUndeclaredAppOps, after.includeUndeclaredAppOps)
                assertEquals(before.includeHazardousAppOps, after.includeHazardousAppOps)
            }
        }
    }

    @Test
    fun hyperOsStagesAreAvailableOnlyOnHyperOs() {
        val everywhere = StageId.availableOn(isHyperOs = false)

        assertEquals(8, everywhere.size)
        assertTrue(everywhere.none { it.isHyperOsOnly })
        assertEquals(StageId.entries, StageId.availableOn(isHyperOs = true))
    }

    @Test
    fun togglingAnExclusionAddsThenRemovesThePackageAndLeavesTheRestAlone() {
        val scope = GrantScopeConfig(includeSystem = false, excludedPackages = setOf("com.example.kept"))

        val excluded = scope.withExclusionToggled("com.example.bank")
        assertEquals(setOf("com.example.kept", "com.example.bank"), excluded.excludedPackages)
        assertFalse(excluded.includeSystem)

        assertEquals(scope, excluded.withExclusionToggled("com.example.bank"))
    }

    @Test
    fun settingsAreRunnableOnlyWithAnAppCategoryAndAStage() {
        val noStages = StageId.entries.fold(StageToggleConfig()) { config, stageId -> config.withStage(stageId, false) }
        val noCategories = GrantScopeConfig(includeThirdParty = false, includeSystem = false)

        assertTrue(PersistedAppSettings().isRunnableWith(StageId.entries))
        assertTrue(
            PersistedAppSettings(scope = GrantScopeConfig(includeThirdParty = false)).isRunnableWith(StageId.entries),
        )
        assertFalse(PersistedAppSettings(scope = noCategories).isRunnableWith(StageId.entries))
        assertFalse(PersistedAppSettings(stages = noStages).isRunnableWith(StageId.entries))
        for (stageId in StageId.entries) {
            val onlyThisStage = PersistedAppSettings(stages = noStages.withStage(stageId, true))
            assertTrue("$stageId", onlyThisStage.isRunnableWith(StageId.entries))
            // A stage the device does not have is no reason to start a run.
            assertFalse("$stageId", onlyThisStage.isRunnableWith(StageId.entries - stageId))
        }
    }
}
