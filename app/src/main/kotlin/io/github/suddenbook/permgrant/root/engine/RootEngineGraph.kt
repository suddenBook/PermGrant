package io.github.suddenbook.permgrant.root.engine

import android.os.Build
import android.os.Process
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.HyperOsInfo
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.root.binder.BinderAppOpsGateway
import io.github.suddenbook.permgrant.root.binder.BinderDeviceIdleGateway
import io.github.suddenbook.permgrant.root.binder.BinderEnhancedConfirmationGateway
import io.github.suddenbook.permgrant.root.binder.BinderHibernationGateway
import io.github.suddenbook.permgrant.root.binder.BinderNetworkPolicyGateway
import io.github.suddenbook.permgrant.root.binder.BinderNotificationGateway
import io.github.suddenbook.permgrant.root.binder.BinderPackageGateway
import io.github.suddenbook.permgrant.root.binder.BinderPermissionGateway
import io.github.suddenbook.permgrant.root.binder.BinderUserGateway
import io.github.suddenbook.permgrant.root.binder.HyperOsDetector
import io.github.suddenbook.permgrant.root.binder.ShellAppOpsPersistenceGateway

/**
 * Wires the SystemServer gateways and the batch engine for one root process.
 *
 * It needs no Context, so the root service and a bare app_process entry point can both drive it.
 */
class RootEngineGraph(
    private val selfPackageName: String,
    detectHyperOs: () -> HyperOsInfo? = HyperOsDetector::detect,
) {
    private val userGateway by lazy { BinderUserGateway() }
    private val packageGateway by lazy { BinderPackageGateway() }
    private val permissionGateway by lazy { BinderPermissionGateway() }
    private val appOpsGateway by lazy { BinderAppOpsGateway() }
    private val notificationGateway by lazy { BinderNotificationGateway() }
    private val hibernationGateway by lazy { BinderHibernationGateway() }
    private val enhancedConfirmationGateway by lazy { BinderEnhancedConfirmationGateway() }
    private val networkPolicyGateway by lazy { BinderNetworkPolicyGateway() }
    private val deviceIdleGateway by lazy { BinderDeviceIdleGateway() }
    private val persistenceGateway by lazy { ShellAppOpsPersistenceGateway() }

    /** Null on every device but one with HyperOS or MIUI, and with it everything that is particular to them. */
    private val hyperOsInfo by lazy(detectHyperOs)
    private val hyperOs by lazy {
        hyperOsInfo?.let { HyperOsGraph(it.isInternational, packageGateway, permissionGateway, appOpsGateway) }
    }

    private val engine by lazy {
        BatchPermissionEngine(
            userGateway = userGateway,
            packageGateway = packageGateway,
            permissionGateway = permissionGateway,
            appOpsGateway = appOpsGateway,
            appOpsPersistenceGateway = persistenceGateway,
            stages = createStages(),
            selfPackageName = selfPackageName,
            hiddenAppsGateway = hyperOs?.hiddenAppsGateway,
        )
    }

    /** Builds the stages every device has and those of HyperOS where it is there. */
    private fun createStages(): List<PermissionStage> {
        val androidStages = listOf(
            RuntimePermissionStage(packageGateway, permissionGateway, hyperOs?.enforcingOps.orEmpty()),
            AppOpsStage(packageGateway),
            NotificationStage(notificationGateway),
            NotificationAccessStage(packageGateway, notificationGateway, reconnectsListeners = hyperOs != null),
            BackgroundDataStage(networkPolicyGateway),
            AutoRevokeHibernationStage(permissionGateway, hibernationGateway),
            RestrictedSettingsStage(enhancedConfirmationGateway),
            BatteryWhitelistStage(deviceIdleGateway),
        )
        return StageRunOrder.arrange(androidStages + hyperOs?.createStages().orEmpty(), isHyperOs = hyperOs != null)
    }

    /** Describes the process identity and the device facts the UI shows in its status banner. */
    fun environmentInfo(): RootEnvironmentInfo {
        val uid = Process.myUid()
        return RootEnvironmentInfo(
            isRootAvailable = uid == 0,
            uid = uid,
            rootBackendName = RootBackendDetector.detectRootBackendName(),
            sdkInt = Build.VERSION.SDK_INT,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            activeUserIds = runCatching { userGateway.getActiveUserIds() }.getOrDefault(listOf(0)),
            ecmSupported = runCatching { enhancedConfirmationGateway.isSupported() }.getOrDefault(false),
            hyperOs = hyperOsInfo,
        )
    }

    /**
     * Lists every installed package once, with the users that have it, for the exclusions picker. A package query
     * that fails is thrown to the caller: a silently shorter list would hide apps the user wants to exclude.
     */
    fun listExclusionCandidates(): List<ExclusionAppCandidate> {
        val userIds = runCatching { userGateway.getActiveUserIds() }.getOrDefault(listOf(0))
        val usersByPackage = LinkedHashMap<String, MutableSet<Int>>()
        val systemFlagByPackage = HashMap<String, Boolean>()

        for (userId in userIds) {
            for (app in packageGateway.getInstalledPackages(userId)) {
                if (app.packageName == selfPackageName) continue
                usersByPackage.getOrPut(app.packageName) { LinkedHashSet() }.add(userId)
                systemFlagByPackage[app.packageName] =
                    (systemFlagByPackage[app.packageName] ?: false) || app.isSystemApp
            }
        }

        return usersByPackage.entries
            .map { (pkg, users) ->
                ExclusionAppCandidate(
                    packageName = pkg,
                    isSystemApp = systemFlagByPackage[pkg] ?: false,
                    userIds = users.sorted(),
                )
            }
            .sortedBy { it.packageName }
    }

    /** Runs an audit or a grant pass over the stages the configuration enables. */
    fun execute(
        config: RunConfiguration,
        isCancelled: () -> Boolean,
        onProgress: (StageProgressUpdate) -> Unit,
    ): BatchRunReport = try {
        engine.execute(config = config, isCancelled = isCancelled, onProgress = onProgress)
            .copy(hyperOsBuild = hyperOsInfo?.let { "${it.description}, Android ${Build.VERSION.RELEASE}" })
    } finally {
        hyperOs?.close()
    }
}
