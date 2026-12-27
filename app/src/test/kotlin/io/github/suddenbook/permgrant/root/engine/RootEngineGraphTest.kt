package io.github.suddenbook.permgrant.root.engine

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.IInterface
import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.HyperOsSwitch
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.HyperOsInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageToggleConfig
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowServiceManager
import java.lang.reflect.Proxy

/** Wires the engine out of the real gateways the way the root process does. The services behind them know one app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RootEngineGraphTest {
    @Before
    fun addServices() {
        addService("package", "android.content.pm.IPackageManager") { method ->
            when (method) {
                "getInstalledPackages" -> parceled(installedApp())
                "checkPermission" -> PackageManager.PERMISSION_DENIED
                else -> null
            }
        }
        addService("notification", "android.app.INotificationManager") { method ->
            when (method) {
                "areNotificationsEnabledForPackage" -> true
                "getEnabledNotificationListeners" -> emptyList<Any>()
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
        }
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
        packageName = "com.example.watch"
        applicationInfo = ApplicationInfo().apply {
            packageName = "com.example.watch"
            uid = 10_300
            targetSdkVersion = 35
        }
    }

    private fun parceled(vararg items: Any): Any = Class.forName("android.content.pm.ParceledListSlice")
        .getConstructor(List::class.java)
        .newInstance(items.toList())

    private fun addService(name: String, interfaceName: String, answer: (method: String) -> Any?) {
        val type = Class.forName(interfaceName)
        val service = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ -> answer(method.name) }
        ShadowServiceManager.addBinderService(name, type.asSubclass(IInterface::class.java), service as IInterface)
    }

    private companion object {
        val CHINA_BUILD = HyperOsInfo("HyperOS 3.0", isInternational = false)
    }
}
