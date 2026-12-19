package io.github.suddenbook.permgrant.root.service

import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Process
import com.topjohnwu.superuser.ipc.RootService
import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.ipc.IPermGrantProgressCallback
import io.github.suddenbook.permgrant.ipc.IPermGrantRootService
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.root.binder.BinderAppOpsGateway
import io.github.suddenbook.permgrant.root.binder.BinderDeviceIdleGateway
import io.github.suddenbook.permgrant.root.binder.BinderEnhancedConfirmationGateway
import io.github.suddenbook.permgrant.root.binder.BinderHibernationGateway
import io.github.suddenbook.permgrant.root.binder.BinderNetworkPolicyGateway
import io.github.suddenbook.permgrant.root.binder.BinderNotificationGateway
import io.github.suddenbook.permgrant.root.binder.BinderPackageGateway
import io.github.suddenbook.permgrant.root.binder.BinderPermissionGateway
import io.github.suddenbook.permgrant.root.binder.BinderUserGateway
import io.github.suddenbook.permgrant.root.binder.ShellAppOpsPersistenceGateway
import io.github.suddenbook.permgrant.root.engine.AppOpsStage
import io.github.suddenbook.permgrant.root.engine.AutoRevokeHibernationStage
import io.github.suddenbook.permgrant.root.engine.BackgroundDataStage
import io.github.suddenbook.permgrant.root.engine.BatchPermissionEngine
import io.github.suddenbook.permgrant.root.engine.BatteryWhitelistStage
import io.github.suddenbook.permgrant.root.engine.NotificationAccessStage
import io.github.suddenbook.permgrant.root.engine.NotificationStage
import io.github.suddenbook.permgrant.root.engine.RestrictedSettingsStage
import io.github.suddenbook.permgrant.root.engine.RuntimePermissionStage
import kotlinx.serialization.encodeToString
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Privileged uid=0 RootService hosted by libsu that executes direct SystemServer Binder calls.
 */
class PermGrantRootService : RootService() {
    private val activeCancelled = AtomicBoolean(false)
    private val executionLock = Any()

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

    private val batchEngine by lazy {
        BatchPermissionEngine(
            userGateway = userGateway,
            packageGateway = packageGateway,
            appOpsGateway = appOpsGateway,
            appOpsPersistenceGateway = persistenceGateway,
            stages = listOf(
                RuntimePermissionStage(packageGateway, permissionGateway),
                AppOpsStage(packageGateway, appOpsGateway),
                NotificationStage(packageGateway, notificationGateway, appOpsGateway),
                NotificationAccessStage(packageGateway, notificationGateway, appOpsGateway),
                BackgroundDataStage(packageGateway, networkPolicyGateway, appOpsGateway),
                AutoRevokeHibernationStage(
                    packageGateway = packageGateway,
                    permissionGateway = permissionGateway,
                    appOpsGateway = appOpsGateway,
                    hibernationGateway = hibernationGateway,
                ),
                RestrictedSettingsStage(packageGateway, appOpsGateway, enhancedConfirmationGateway),
                BatteryWhitelistStage(packageGateway, deviceIdleGateway, appOpsGateway),
            ),
            selfPackageName = packageName,
        )
    }

    /**
     * Lifts Android hidden-API restrictions immediately upon root service startup.
     */
    override fun onCreate() {
        super.onCreate()
        runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
    }

    /**
     * Returns the AIDL Binder interface for the owning unprivileged UI process.
     *
     * @param intent Binding intent created by RootService.bind (shape: scalar Intent, units: Android Intent).
     * @return Bound IPermGrantRootService IBinder stub (shape: scalar IBinder, units: Binder token).
     */
    override fun onBind(intent: Intent): IBinder = binderStub

    private val binderStub = object : IPermGrantRootService.Stub() {
        override fun getEnvironmentInfoJson(): String {
            val uid = Process.myUid()
            val users = runCatching { userGateway.getActiveUserIds() }.getOrDefault(listOf(0))
            val info = RootEnvironmentInfo(
                isRootAvailable = uid == 0,
                uid = uid,
                rootBackendName = RootBackendDetector.detectRootBackendName(),
                sdkInt = Build.VERSION.SDK_INT,
                androidRelease = Build.VERSION.RELEASE.orEmpty(),
                activeUserIds = users,
                ecmSupported = runCatching { enhancedConfirmationGateway.isSupported() }.getOrDefault(false),
            )
            return PermGrantJson.codec.encodeToString(info)
        }

        override fun listExclusionCandidatesJson(): String {
            val userIds = runCatching { userGateway.getActiveUserIds() }.getOrDefault(listOf(0))
            val usersByPackage = LinkedHashMap<String, MutableSet<Int>>()
            val systemFlagByPackage = HashMap<String, Boolean>()

            for (userId in userIds) {
                val installed = runCatching { packageGateway.getInstalledPackages(userId) }.getOrDefault(emptyList())
                for (app in installed) {
                    if (app.packageName == packageName) continue
                    usersByPackage.getOrPut(app.packageName) { LinkedHashSet() }.add(userId)
                    systemFlagByPackage[app.packageName] =
                        (systemFlagByPackage[app.packageName] ?: false) || app.isSystemApp
                }
            }

            val candidates = usersByPackage.entries
                .map { (pkg, users) ->
                    ExclusionAppCandidate(
                        packageName = pkg,
                        isSystemApp = systemFlagByPackage[pkg] ?: false,
                        userIds = users.sorted(),
                    )
                }
                .sortedBy { it.packageName }

            return PermGrantJson.codec.encodeToString(candidates)
        }

        override fun executeRunJson(configJson: String, callback: IPermGrantProgressCallback?): String =
            synchronized(executionLock) {
                activeCancelled.set(false)
                val config = PermGrantJson.codec.decodeFromString<RunConfiguration>(configJson)
                val report = batchEngine.execute(
                    config = config,
                    isCancelled = { activeCancelled.get() },
                    onProgress = { progress ->
                        callback?.let { listener ->
                            runCatching {
                                listener.onProgressJson(PermGrantJson.codec.encodeToString(progress))
                            }
                        }
                    },
                )
                PermGrantJson.codec.encodeToString(report)
            }

        override fun cancelActiveRun() {
            activeCancelled.set(true)
        }
    }
}
