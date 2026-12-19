package io.github.suddenbook.permgrant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.suddenbook.permgrant.data.LibsuRootSessionRepository
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageToggleConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Live-device strictly read-only Audit test verifying all 9 SystemServer Binder services at uid=0.
 *
 * Never mutates device permissions (dryRun = true); skips cleanly when root access is absent.
 */
@RunWith(AndroidJUnit4::class)
class RootAuditLiveTest {
    @Test
    fun bindsRootServiceAndCompletesReadOnlyAuditAcrossAllEightStagesWithZeroBinderErrors() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = LibsuRootSessionRepository(context)
        try {
            val envResult = repository.connectAndInspect()
            assumeTrue("Skipping live root test: ${envResult.exceptionOrNull()?.message}", envResult.isSuccess)
            val env = envResult.getOrThrow()
            assumeTrue("Skipping live root test: RootService did not run as uid 0", env.isRootAvailable)

            assertEquals(0, env.uid)
            assertTrue("Expected at least one active user", env.activeUserIds.isNotEmpty())

            val candidates = repository.listExclusionCandidates().getOrThrow()
            assertTrue("Expected installed packages across device", candidates.isNotEmpty())

            val auditReport = repository.executeRun(
                config = RunConfiguration(
                    scope = GrantScopeConfig(
                        includeThirdParty = true,
                        includeSystem = true,
                        allRunningUsers = true,
                    ),
                    stages = StageToggleConfig(
                        runtimePermissions = true,
                        appOps = true,
                        includeUndeclaredAppOps = true,
                        includeHazardousAppOps = false,
                        notifications = true,
                        notificationAccess = true,
                        backgroundData = true,
                        autoRevokeHibernation = true,
                        restrictedSettings = true,
                        batteryWhitelist = true,
                    ),
                    dryRun = true,
                ),
                onProgress = {},
            ).getOrThrow()

            assertTrue(auditReport.dryRun)
            assertFalse(auditReport.cancelled)
            assertFalse(auditReport.appOpsFlushed)
            assertEquals(8, auditReport.stageResults.size)
            assertTrue(
                "Expected zero engine warnings during live audit, got: ${auditReport.warnings}",
                auditReport.warnings.isEmpty(),
            )
            for (stageResult in auditReport.stageResults) {
                val failures = stageResult.perUserMetrics.flatMap { it.errorSamples }
                assertEquals(
                    "Stage ${stageResult.stageId} reported audit failures: $failures",
                    0,
                    stageResult.totalFailed(),
                )
            }
        } finally {
            repository.disconnect()
        }
    }
}
