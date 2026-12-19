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
    fun anyStageEnabledIsFalseOnlyWhenEveryStageIsOff() {
        val allOff = StageId.entries.fold(StageToggleConfig()) { config, stageId -> config.withStage(stageId, false) }

        assertFalse(allOff.anyStageEnabled)
        for (stageId in StageId.entries) {
            assertTrue("$stageId", allOff.withStage(stageId, true).anyStageEnabled)
        }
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

        assertTrue(PersistedAppSettings().isRunnable)
        assertTrue(PersistedAppSettings(scope = GrantScopeConfig(includeThirdParty = false)).isRunnable)
        assertFalse(PersistedAppSettings(scope = noCategories).isRunnable)
        assertFalse(PersistedAppSettings(stages = noStages).isRunnable)
    }
}
