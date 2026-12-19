package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.root.binder.common.ProcessCommandRunner
import io.github.suddenbook.permgrant.root.gateway.AppOpsPersistenceGateway

/**
 * Flushes SystemServer in-memory AppOps changes immediately to disk via `cmd appops write-settings`.
 */
class ShellAppOpsPersistenceGateway : AppOpsPersistenceGateway {
    /** Invokes `cmd appops write-settings` in the privileged root process so AppOps edits survive reboot. */
    override fun flushAppOpsSettings(): Boolean = runCatching {
        val result = ProcessCommandRunner.run("cmd", "appops", "write-settings")
        !result.timedOut && result.exitCode == 0
    }.getOrDefault(false)
}
