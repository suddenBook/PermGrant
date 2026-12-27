package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.HyperOsInfo
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.binder.BinderUserGateway
import io.github.suddenbook.permgrant.root.engine.RootBackendDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies deterministic behavior of shared permission ordering, UID classification, scope filtering,
 * user-list parsing, backend formatting, and report formatting utilities.
 */
class CoreUtilitiesTest {
    @Test
    fun ordersVisualMediaAndForegroundBeforeBackgroundPermissions() {
        val unsorted = listOf(
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.BODY_SENSORS_BACKGROUND",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.BODY_SENSORS",
            "android.permission.ACCESS_COARSE_LOCATION",
        )
        val sorted = unsorted.sortedBy(::computePermissionGrantOrder)
        assertTrue(
            sorted.indexOf("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") <
                sorted.indexOf("android.permission.READ_MEDIA_IMAGES"),
        )
        assertTrue(
            sorted.indexOf("android.permission.ACCESS_FINE_LOCATION") <
                sorted.indexOf("android.permission.ACCESS_BACKGROUND_LOCATION"),
        )
        assertTrue(
            sorted.indexOf("android.permission.BODY_SENSORS") <
                sorted.indexOf("android.permission.BODY_SENSORS_BACKGROUND"),
        )
    }

    @Test
    fun classifiesAppUidsVsCoreSystemUidsAcrossUsers() {
        assertEquals(1000, UidClassifier.extractAppId(1000))
        assertEquals(1000, UidClassifier.extractAppId(1_001_000))
        assertEquals(10234, UidClassifier.extractAppId(1_010_234))
        assertFalse(UidClassifier.isAppUid(1000))
        assertFalse(UidClassifier.isAppUid(9_501_000))
        assertTrue(UidClassifier.isAppUid(10_234))
        assertTrue(UidClassifier.isAppUid(15_010_234))
    }

    @Test
    fun filtersPackagesByThirdPartySystemExclusionListAndSelfProtection() {
        val packages = listOf(
            InstalledAppDescriptor("com.third.keep", 0, 10100, isSystemApp = false, targetSdkVersion = 35),
            InstalledAppDescriptor("com.third.skip", 0, 10101, isSystemApp = false, targetSdkVersion = 35),
            InstalledAppDescriptor("io.github.suddenbook.permgrant", 0, 10102, isSystemApp = false, targetSdkVersion = 37),
            InstalledAppDescriptor("com.sys.keep", 0, 1000, isSystemApp = true, targetSdkVersion = 36),
        )
        val filtered = filterPackagesByScope(
            packages = packages,
            scope = GrantScopeConfig(
                includeThirdParty = true,
                includeSystem = false,
                excludedPackages = setOf("com.third.skip"),
            ),
            protectedSelfPackageName = "io.github.suddenbook.permgrant",
        )
        assertEquals(listOf("com.third.keep"), filtered.map { it.packageName })
    }

    @Test
    fun protectedProcessGuardBlocksCoreAndPersistentProcessesFromUndeclaredOps() {
        val regularApp = InstalledAppDescriptor("com.example.app", 0, 10200, isSystemApp = false, targetSdkVersion = 36)
        val networkStack = InstalledAppDescriptor(
            "com.google.android.networkstack",
            0,
            1073,
            isSystemApp = true,
            targetSdkVersion = 37,
            isPersistent = true,
        )
        val systemUi = InstalledAppDescriptor(
            "com.android.systemui",
            0,
            10195,
            isSystemApp = true,
            targetSdkVersion = 37,
            isPersistent = true,
        )
        assertTrue(ProtectedProcessGuard.canReceiveUndeclaredOrHazardousAppOps(regularApp))
        assertFalse(ProtectedProcessGuard.canReceiveUndeclaredOrHazardousAppOps(networkStack))
        assertFalse(ProtectedProcessGuard.canReceiveUndeclaredOrHazardousAppOps(systemUi))
        assertTrue(ProtectedProcessGuard.isSelfPackage("io.github.suddenbook.permgrant", "io.github.suddenbook.permgrant"))
        assertFalse(ProtectedProcessGuard.isSelfPackage("com.example.app", "io.github.suddenbook.permgrant"))
    }

    @Test
    fun parsesPmListUsersAndFormatsSuVersionCleanly() {
        val pmOut = """
            Users:
            	UserInfo{0:Owner:4c13} running
            	UserInfo{10:Work profile:1030} running
            	UserInfo{11:Stopped user:1030}
            	UserInfo{150:Private:10001030} running
        """.trimIndent()
        assertEquals(listOf(0, 10, 150), BinderUserGateway.parseRunningUserIdsFromPmOutput(pmOut))
        assertEquals("KernelSU 3.4.2", RootBackendDetector.formatSuVersionOutput("3.4.2:KernelSU"))
        assertEquals("Magisk 28.0", RootBackendDetector.formatSuVersionOutput("28.0:Magisk"))
        assertEquals("Root (uid 0)", RootBackendDetector.formatSuVersionOutput(""))
    }

    @Test
    fun probesTheKnownSuLocationsInOrderAndReportsNoneWhenAllAreMissing() {
        assertEquals("/system/bin/su", RootBackendDetector.findSuBinary { true })
        assertEquals("/system/xbin/su", RootBackendDetector.findSuBinary { it != "/system/bin/su" })
        assertEquals("/debug_ramdisk/su", RootBackendDetector.findSuBinary { it == "/debug_ramdisk/su" })
        assertEquals(null, RootBackendDetector.findSuBinary { false })
    }

    @Test
    fun formatsBatchRunReportWithAllMetricsAndErrors() {
        val report = BatchRunReport(
            timestampEpochMs = 1_700_000_000_000L,
            dryRun = false,
            cancelled = false,
            totalElapsedMs = 950L,
            userIds = listOf(0, 10),
            stageResults = listOf(
                StageExecutionResult(
                    stageId = StageId.RUNTIME_PERMISSIONS,
                    dryRun = false,
                    elapsedMs = 300L,
                    perUserMetrics = listOf(
                        StageUserMetrics(
                            userId = 0,
                            packagesEvaluated = 12,
                            actionableCount = 4,
                            alreadyCleanCount = 8,
                            allowlistedCount = 1,
                            flagsClearedCount = 2,
                            failedCount = 1,
                            errorSamples = listOf("com.bad | perm -> SecurityException"),
                        ),
                    ),
                ),
            ),
            appOpsFlushed = true,
        )
        val text = formatBatchRunReportText(report)
        assertTrue(text.contains("GRANT EXECUTION"))
        assertTrue(text.contains("AppOps persisted: yes"))
        assertTrue(text.contains("allowlisted=1"))
        assertTrue(text.contains("flagsCleared=2"))
        assertTrue(text.contains("ERR: com.bad | perm -> SecurityException"))
        assertFalse(text.contains("Status:"))
    }

    @Test
    fun namesTheBuildInTheReportTextOnlyWhereTheRunWasOnHyperOs() {
        val report = BatchRunReport(
            timestampEpochMs = 0L,
            dryRun = true,
            cancelled = false,
            totalElapsedMs = 1L,
            userIds = listOf(0),
            stageResults = emptyList(),
            appOpsFlushed = false,
        )
        val build = HyperOsInfo(versionName = "HyperOS 3.0", isInternational = false).description

        assertFalse(formatBatchRunReportText(report).contains("System:"))
        assertTrue(
            formatBatchRunReportText(report.copy(hyperOsBuild = "$build, Android 16"))
                .contains("System: HyperOS 3.0 (China build), Android 16"),
        )
    }

    @Test
    fun marksAnAbortedOrCancelledRunInTheReportText() {
        val finished = BatchRunReport(
            timestampEpochMs = 1_700_000_000_000L,
            dryRun = false,
            cancelled = false,
            totalElapsedMs = 10L,
            userIds = listOf(0),
            stageResults = emptyList(),
            appOpsFlushed = false,
        )

        val aborted = formatBatchRunReportText(finished.copy(aborted = true))
        assertTrue(aborted.lines().any { it.startsWith("Status: ABORTED") })
        assertFalse(aborted.contains("Status: CANCELLED"))

        val cancelled = formatBatchRunReportText(finished.copy(cancelled = true))
        assertTrue(cancelled.lines().contains("Status: CANCELLED"))
        assertFalse(cancelled.contains("ABORTED"))
    }

    @Test
    fun derivesFromAPermissionOnlyTheCanonicalOpOfARuntimePermission() {
        val catalog = listOf(
            AppOpDescriptor(0, "COARSE_LOCATION", "", "android.permission.ACCESS_COARSE_LOCATION", 0, 0, true),
            AppOpDescriptor(10, "WIFI_SCAN", "", "android.permission.ACCESS_WIFI_STATE", 0, 0, false),
            AppOpDescriptor(14, "READ_SMS", "", "android.permission.READ_SMS", 0, 14, true),
            AppOpDescriptor(21, "READ_ICC_SMS", "", "android.permission.READ_SMS", 0, 14, false),
            AppOpDescriptor(24, "SYSTEM_ALERT_WINDOW", "", "android.permission.SYSTEM_ALERT_WINDOW", 3, 24, true),
            AppOpDescriptor(63, "RUN_IN_BACKGROUND", "", null, 0, 63, false),
        )
        val runtimePermissions = setOf("android.permission.ACCESS_COARSE_LOCATION", "android.permission.READ_SMS")
        val asked = ArrayList<String>()

        val derived = resolvePermissionDerivedOps(catalog) { permission ->
            asked.add(permission)
            permission in runtimePermissions
        }

        assertEquals(setOf(0, 14), derived)
        // Only canonical ops are worth a lookup.
        assertEquals(
            listOf(
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.READ_SMS",
                "android.permission.SYSTEM_ALERT_WINDOW",
            ),
            asked,
        )
    }
}
