package io.github.suddenbook.permgrant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.data.RunState
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageToggleConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
        val application =
            InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PermGrantApplication
        val session = application.container.rootSession
        // The session belongs to the main thread; this test runs on the instrumentation thread.
        withContext(Dispatchers.Main) {
            session.attach()
            session.connect()
        }
        try {
            val connection = withTimeout(CONNECT_TIMEOUT_MS) {
                session.connection.first { it !is RootConnectionState.Checking }
            }
            assumeTrue(
                "Skipping live root test: ${(connection as? RootConnectionState.Unavailable)?.reason}",
                connection is RootConnectionState.Connected,
            )
            val env = (connection as RootConnectionState.Connected).info

            assertEquals(0, env.uid)
            assertTrue("Expected at least one active user", env.activeUserIds.isNotEmpty())

            val candidates = session.loadExclusionCandidates().getOrThrow()
            assertTrue("Expected installed packages across device", candidates.isNotEmpty())

            withContext(Dispatchers.Main) {
                session.startRun(
                    RunConfiguration(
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
                )
            }
            val outcome = withTimeout(RUN_TIMEOUT_MS) {
                session.run.first { it is RunState.Finished || it is RunState.Failed }
            }
            assertTrue("Audit ended without a report: $outcome", outcome is RunState.Finished)
            val auditReport = (outcome as RunState.Finished).report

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
            withContext(Dispatchers.Main) { session.detach() }
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 60_000L
        const val RUN_TIMEOUT_MS = 300_000L
    }
}
