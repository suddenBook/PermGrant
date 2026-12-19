package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction for flushing modified AppOps settings to persistent storage so changes survive reboot.
 */
interface AppOpsPersistenceGateway {
    /**
     * Flushes in-memory SystemServer AppOps state immediately to disk.
     *
     * @return True when the persistence command exited with status 0 (shape: scalar Boolean, units: flag).
     */
    fun flushAppOpsSettings(): Boolean
}
