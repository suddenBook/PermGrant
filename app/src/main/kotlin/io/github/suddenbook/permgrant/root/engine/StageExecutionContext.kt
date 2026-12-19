package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.root.gateway.PackageGateway

/**
 * Holds immutable preloaded device state and shared caches reused across all stages of one run.
 *
 * @property config User-selected scope, stage toggles, and dry-run flag (shape: scalar RunConfiguration, units: configuration record).
 * @property userIds Active user profile IDs targeted by this run (shape: [U] Ints, units: Android user IDs).
 * @property packagesByUser Scoped packages per user profile (shape: map of Int -> [N] InstalledAppDescriptor, units: packages by user).
 * @property appOpsCatalog Dynamically discovered AppOps table (shape: [M] AppOpDescriptor, units: op catalog).
 * @property isCancelled Cancellation probe checked between packages and stages (shape: function () -> Boolean, units: predicate).
 * @property nowMs Wall-clock time source for stage timing (shape: function () -> Long, units: milliseconds).
 */
class StageExecutionContext(
    val config: RunConfiguration,
    val userIds: List<Int>,
    val packagesByUser: Map<Int, List<InstalledAppDescriptor>>,
    val appOpsCatalog: List<AppOpDescriptor>,
    val isCancelled: () -> Boolean = { false },
    val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    /** AppOp lookup indexed by numeric opCode (shape: map of Int -> AppOpDescriptor, units: op lookup). */
    val appOpsByCode: Map<Int, AppOpDescriptor> = appOpsCatalog.associateBy { it.opCode }

    /** AppOp lookup indexed by canonical internal opName (shape: map of String -> AppOpDescriptor, units: op lookup). */
    val appOpsByName: Map<String, AppOpDescriptor> =
        appOpsCatalog.filter { it.opName.isNotEmpty() }.associateBy { it.opName }

    private val dedicatedUidCache = HashMap<Int, Boolean>()

    /**
     * Resolves an AppOp's numeric opCode by canonical internal name without hardcoding indices.
     *
     * @param opName Canonical AppOpsManager op name such as "POST_NOTIFICATION" (shape: scalar String, units: op identifier).
     * @return Numeric opCode or null if unavailable on this Android version (shape: nullable scalar Int, units: AppOp code).
     */
    fun findOpCodeByName(opName: String): Int? = appOpsByName[opName]?.opCode

    /**
     * Checks and caches whether a Linux UID belongs exclusively to a single package.
     *
     * @param uid Effective Android Linux UID (shape: scalar Int, units: Android UID).
     * @param packageGateway Package gateway queried on cache miss (shape: scalar PackageGateway, units: gateway).
     * @return True when exactly one package owns the UID (shape: scalar Boolean, units: flag).
     */
    fun isDedicatedUid(uid: Int, packageGateway: PackageGateway): Boolean =
        dedicatedUidCache.getOrPut(uid) {
            runCatching { packageGateway.getPackagesForUid(uid).size == 1 }.getOrDefault(false)
        }
}
