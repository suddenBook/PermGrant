package io.github.suddenbook.permgrant.debug

import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageToggleConfig
import io.github.suddenbook.permgrant.root.engine.RootEngineGraph
import org.lsposed.hiddenapibypass.HiddenApiBypass
import kotlin.system.exitProcess

/**
 * Bare app_process entry point that audits the device through the real gateways and prints the result as JSON.
 *
 * It lets the engine run as uid 0 where adb offers a root shell but no root manager is installed, which is how
 * the gateways are checked against each Android release on emulators. The configuration is fixed to a dry run,
 * so starting it can never change the device. Debug builds only.
 *
 * Usage: CLASSPATH=<debug apk> app_process / io.github.suddenbook.permgrant.debug.DryRunCli [--defaults]
 */
object DryRunCli {
    private const val APP_PACKAGE = "io.github.suddenbook.permgrant"

    /** Prints one line with the environment and one with the report; --defaults keeps the opt-in stages off. */
    @JvmStatic
    fun main(args: Array<String>) {
        val exitCode = try {
            liftHiddenApiRestrictions()
            val graph = RootEngineGraph(APP_PACKAGE)
            println(PermGrantJson.codec.encodeToString(graph.environmentInfo()))
            val report = graph.execute(
                config = RunConfiguration(scope = GrantScopeConfig(), stages = stagesFor(args), dryRun = true),
                isCancelled = { false },
                onProgress = {},
            )
            println(PermGrantJson.codec.encodeToString(report))
            0
        } catch (error: Exception) {
            error.printStackTrace()
            1
        }
        exitProcess(exitCode)
    }

    /** Every stage is audited, with every switch below it on, unless the defaults are asked for. */
    private fun stagesFor(args: Array<String>): StageToggleConfig {
        if ("--defaults" in args) return StageToggleConfig()
        val withEverySwitch = StageToggleConfig(
            includeUndeclaredAppOps = true,
            includeHazardousAppOps = true,
            includeSensitiveHyperOsSwitches = true,
            includeNotificationSounds = true,
        )
        return StageId.entries.fold(withEverySwitch) { stages, stageId -> stages.withStage(stageId, true) }
    }

    private fun liftHiddenApiRestrictions() {
        try {
            HiddenApiBypass.addHiddenApiExemptions("")
        } catch (_: RuntimeException) {
            // A process started by app_process is usually exempt already; the audit reports any call that is not.
        } catch (_: LinkageError) {
            // Same as above, for a runtime the bypass cannot initialize on.
        }
    }
}
