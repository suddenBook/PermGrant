package io.github.suddenbook.permgrant.root.binder

import android.os.Build
import io.github.suddenbook.permgrant.root.binder.common.ProcessCommandRunner
import io.github.suddenbook.permgrant.root.binder.common.SystemToolPaths
import io.github.suddenbook.permgrant.root.gateway.AppOpsPersistenceGateway

/**
 * Makes AppOps changes survive a reboot. Android 15 and later write app-op modes to disk by themselves within
 * seconds; earlier releases need `cmd appops write-settings` to do it right away.
 */
class ShellAppOpsPersistenceGateway(
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val writeSettings: () -> ProcessCommandRunner.CommandResult = {
        ProcessCommandRunner.run(SystemToolPaths.CMD, "appops", "write-settings")
    },
) : AppOpsPersistenceGateway {
    /** Reports success without doing anything where the platform persists modes itself, else forces the write. */
    override fun flushAppOpsSettings(): Boolean {
        if (sdkInt >= Build.VERSION_CODES.VANILLA_ICE_CREAM) return true
        return try {
            val result = writeSettings()
            !result.timedOut && result.exitCode == 0
        } catch (_: Exception) {
            false
        }
    }
}
