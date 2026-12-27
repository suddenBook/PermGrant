package io.github.suddenbook.permgrant.root.engine

import android.Manifest
import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.IInterface
import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.HyperOsSwitch
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.HyperOsInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageToggleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowServiceManager
import java.lang.reflect.Proxy

/**
 * Wires the engine out of the real gateways the way the root process does. The services behind them know one app, whose
 * notification listener was approved long ago, and every content provider is there but has no answers.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RootEngineGraphTest {
    private val host = FakeProviderHost { _, _ -> object : FakeRemoteProvider() {} }
    private val grantedListeners = ArrayList<Any?>()

    @Before
    fun addServices() {
        addService("activity", "android.app.IActivityManager", host.activityManager)
        addService("package", "android.content.pm.IPackageManager") { method ->
            when (method) {
                "getInstalledPackages" -> parceled(installedApp())
                "queryIntentServices" -> parceled(listenerService())
                "checkPermission" -> PackageManager.PERMISSION_DENIED
                "getPackageUid" -> -1
                else -> null
            }
        }
        addService("notification", "android.app.INotificationManager") { method, args ->
            when (method) {
                "areNotificationsEnabledForPackage" -> true
                "getEnabledNotificationListeners" -> listOf(LISTENER)
                "setNotificationListenerAccessGrantedForUser" -> null.also { grantedListeners.add(args.first()) }
                else -> null
            }
        }
        addService("deviceidle", "android.os.IDeviceIdleController") { method ->
            if (method == "getFullPowerWhitelist") emptyArray<String>() else null
        }
    }

    @Test
    fun runsEveryStageOfTheDeviceAndNamesABuildOfHyperOs() {
        for (hyperOs in listOf(null, CHINA_BUILD, CHINA_BUILD.copy(isInternational = true))) {
            val report = run(hyperOs, dryRun = true, stages = StageId.entries)

            assertEquals(
                StageRunOrder.ALL.filter { hyperOs != null || !it.isHyperOsOnly },
                report.stageResults.map { it.stageId },
            )
            assertEquals(hyperOs?.let { "${it.description}, Android 15" }, report.hyperOsBuild)
            // The settings have no answer either, which shows on HyperOS alone, where hidden apps are asked about.
            assertEquals(hyperOs != null, report.warnings.any { it.startsWith("User 0 hidden apps query failed") })
        }
    }

    @Test
    fun hasApprovedListenersConnectedAgainOnHyperOsAlone() {
        run(hyperOs = null, dryRun = false, stages = listOf(StageId.NOTIFICATION_ACCESS))
        assertEquals(emptyList<Any?>(), grantedListeners)

        run(CHINA_BUILD, dryRun = false, stages = listOf(StageId.NOTIFICATION_ACCESS))
        assertEquals(listOf(LISTENER), grantedListeners)
    }

    @Test
    fun letsGoOfEveryContentProviderAtTheEndOfARun() {
        run(CHINA_BUILD, dryRun = true, stages = StageId.entries)

        val taken = host.calls.filter { it.startsWith("get ") }.map { it.removePrefix("get ") }
        val released = host.calls.filter { it.startsWith("remove ") }.map { it.removePrefix("remove ") }
        assertTrue("$taken", taken.containsAll(listOf(PERMISSION_MANAGER, BATTERY_SAVER, SYSTEM_UI)))
        assertEquals(taken.sorted(), released.sorted())
    }

    @Test
    fun opensOpsAlongWithTheirPermissionsOnBuildsForChinaAlone() {
        val device = FakeDeviceGateways()
        val none = emptyMap<String, HyperOsSwitch>()
        fun enforcingOps(isInternational: Boolean) =
            HyperOsGraph(isInternational, device, device, device).enforcingOps

        assertEquals("a build without the ops", none, enforcingOps(isInternational = false))
        device.becomeHyperOs()
        assertEquals(HyperOsRuntimePermissions.ENFORCING_OPS, enforcingOps(isInternational = false))
        assertEquals(none, enforcingOps(isInternational = true))
    }

    private fun run(hyperOs: HyperOsInfo?, dryRun: Boolean, stages: List<StageId>): BatchRunReport {
        val toggles = StageId.entries.fold(StageToggleConfig()) { config, id -> config.withStage(id, id in stages) }
        return RootEngineGraph("io.github.suddenbook.permgrant", detectHyperOs = { hyperOs })
            .execute(RunConfiguration(stages = toggles, dryRun = dryRun), isCancelled = { false }, onProgress = {})
    }

    private fun installedApp() = PackageInfo().apply {
        packageName = LISTENER.packageName
        applicationInfo = ApplicationInfo().apply {
            packageName = LISTENER.packageName
            uid = 10_300
            targetSdkVersion = 35
        }
    }

    private fun listenerService() = ResolveInfo().apply {
        serviceInfo = ServiceInfo().apply {
            packageName = LISTENER.packageName
            name = LISTENER.className
            permission = Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE
        }
    }

    private fun parceled(vararg items: Any): Any = Class.forName("android.content.pm.ParceledListSlice")
        .getConstructor(List::class.java)
        .newInstance(items.toList())

    private fun addService(name: String, interfaceName: String, answer: (method: String) -> Any?) =
        addService(name, interfaceName) { method, _ -> answer(method) }

    private fun addService(name: String, interfaceName: String, answer: (method: String, args: Array<Any?>) -> Any?) {
        val type = Class.forName(interfaceName)
        val service = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            answer(method.name, args ?: emptyArray())
        }
        addService(name, interfaceName, service)
    }

    private fun addService(name: String, interfaceName: String, service: Any) = ShadowServiceManager.addBinderService(
        name,
        Class.forName(interfaceName).asSubclass(IInterface::class.java),
        service as IInterface,
    )

    private companion object {
        val CHINA_BUILD = HyperOsInfo("HyperOS 3.0", isInternational = false)
        val LISTENER = ComponentName("com.example.watch", "com.example.watch.Listener")
        const val PERMISSION_MANAGER = "com.lbe.security.miui.permmgr 0"
        const val BATTERY_SAVER = "com.miui.powerkeeper.configure 0"
        const val SYSTEM_UI = "statusbar.notification 0"
    }
}
