package io.github.permgrant.root.binder

import io.github.permgrant.root.gateway.AppOpsPersistenceGateway

/**
 * Flushes SystemServer in-memory AppOps changes immediately to disk via `cmd appops write-settings`.
 */
class ShellAppOpsPersistenceGateway : AppOpsPersistenceGateway {
    /**
     * Invokes `cmd appops write-settings` in the privileged root process so AppOps edits survive reboot.
     *
     * @return True when the command exits cleanly with status 0 (shape: scalar Boolean, units: flag).
     */
    override fun flushAppOpsSettings(): Boolean = runCatching {
        val process = ProcessBuilder("cmd", "appops", "write-settings")
            .redirectErrorStream(true)
            .start()
        process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor() == 0
    }.getOrDefault(false)
}
